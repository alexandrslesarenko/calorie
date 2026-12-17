package com.calorie.app.data

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.util.Log
import com.calorie.app.BuildConfig
import com.calorie.app.R
import com.calorie.app.logic.Transfer
import com.calorie.app.logic.TransferLink
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import java.io.BufferedInputStream
import java.io.File
import java.io.InputStream
import java.io.OutputStream
import java.net.Inet4Address
import java.net.InetSocketAddress
import java.net.NetworkInterface
import java.net.ServerSocket
import java.net.Socket
import java.net.SocketTimeoutException

/**
 * The old phone's side of a transfer: a tiny web server on the local network, alive while the
 * QR code is on screen. It serves the page the new phone's camera opens, this app's own APK
 * (same version and signature) and the data sealed with the key of the QR code. Plain sockets,
 * not an HTTP library: the client side has to be one too (cleartext HTTP is off for the app).
 */
class TransferServer(private val ctx: Context, private val withKeys: Boolean) {
    enum class Stage { STARTING, NO_NETWORK, WAITING, PAGE, APK, DATA, DONE, EXPIRED, FAILED }

    data class State(val stage: Stage, val link: TransferLink? = null, val error: String? = null)

    private val _state = MutableStateFlow(State(Stage.STARTING))
    val state: StateFlow<State> = _state

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var socket: ServerSocket? = null
    @Volatile private var sealed: ByteArray? = null

    fun start(): Job = scope.launch {
        try {
            val host = localAddress()
            if (host == null) {
                _state.value = State(Stage.NO_NETWORK)
                return@launch
            }
            val server = ServerSocket()
            server.reuseAddress = true
            server.bind(InetSocketAddress(0))
            socket = server
            val link = Transfer.newLink(host, server.localPort)
            sealed = Transfer.seal(TransferStore.pack(ctx, withKeys), link.key)
            _state.value = State(Stage.WAITING, link)
            launch {
                delay(LIFETIME_MS)
                if (_state.value.stage != Stage.DONE) _state.value = _state.value.copy(stage = Stage.EXPIRED)
                stop()
            }
            while (!server.isClosed) {
                val s = try {
                    server.accept()
                } catch (e: java.io.IOException) {
                    break
                }
                launch { serve(s, link) }
            }
        } catch (e: Exception) {
            Log.w(TAG, "server", e)
            if (_state.value.stage != Stage.DONE && _state.value.stage != Stage.EXPIRED) {
                _state.value = State(Stage.FAILED, error = e.message ?: e.javaClass.simpleName)
            }
        }
    }

    fun stop() {
        runCatching { socket?.close() }
        socket = null
        sealed = null
        scope.cancel()
    }

    private fun serve(s: Socket, link: TransferLink) {
        s.use { handle(it, link) }
    }

    private fun handle(sock: Socket, link: TransferLink) {
        try {
            sock.soTimeout = READ_TIMEOUT_MS
            val input = BufferedInputStream(sock.getInputStream())
            val request = readLine(input) ?: return
            // Headers are not needed; read them so the client is not cut off mid-request.
            while (!readLine(input).isNullOrEmpty()) Unit
            val parts = request.split(' ')
            if (parts.size < 2 || parts[0] != "GET") return respond(sock.getOutputStream(), 405, "text/plain", "no".toByteArray())
            val path = parts[1].substringBefore('?')
            val out = sock.getOutputStream()
            val base = "/" + link.token
            when (path) {
                base, "$base/" -> {
                    advance(Stage.PAGE)
                    respond(out, 200, "text/html; charset=utf-8", page().toByteArray(Charsets.UTF_8))
                }
                "$base/calorie.apk" -> {
                    advance(Stage.APK)
                    sendApk(out)
                }
                "$base/data" -> {
                    val data = sealed ?: return respond(out, 410, "text/plain", "gone".toByteArray())
                    respond(out, 200, "application/octet-stream", data)
                    advance(Stage.DATA)
                }
                "$base/done" -> {
                    respond(out, 200, "text/plain", "ok".toByteArray())
                    _state.value = _state.value.copy(stage = Stage.DONE)
                    scope.launch {
                        delay(1_000)
                        stop()
                    }
                }
                else -> respond(out, 404, "text/plain", "not found".toByteArray())
            }
        } catch (e: SocketTimeoutException) {
            Log.i(TAG, "client timed out")
        } catch (e: java.io.IOException) {
            Log.i(TAG, "client: ${e.message}")
        }
    }

    /** Status moves only forward: a page reload after the data must not show "waiting" again. */
    private fun advance(to: Stage) {
        val now = _state.value
        if (now.stage < to && now.stage < Stage.DONE) _state.value = now.copy(stage = to)
    }

    private fun page() = Transfer.page(
        title = ctx.getString(R.string.transfer_page_title),
        text = ctx.getString(R.string.transfer_page_text, BuildConfig.VERSION_NAME),
        open = ctx.getString(R.string.transfer_page_open),
        apk = ctx.getString(R.string.transfer_page_apk, apkSizeMb()),
        github = ctx.getString(R.string.transfer_page_github),
        packageName = ctx.packageName,
    )

    private fun apk(): File = File(ctx.applicationInfo.sourceDir)

    private fun apkSizeMb(): Int = ((apk().length() + 512 * 1024) / (1024 * 1024)).toInt()

    private fun sendApk(out: OutputStream) {
        val f = apk()
        head(
            out, 200, "application/vnd.android.package-archive", f.length(),
            "Content-Disposition: attachment; filename=\"calorie-${BuildConfig.VERSION_NAME}.apk\"\r\n",
        )
        f.inputStream().use { it.copyTo(out, 64 * 1024) }
        out.flush()
    }

    private fun respond(out: OutputStream, code: Int, type: String, body: ByteArray) {
        head(out, code, type, body.size.toLong())
        out.write(body)
        out.flush()
    }

    private fun head(out: OutputStream, code: Int, type: String, length: Long, extra: String = "") {
        val reason = when (code) {
            200 -> "OK"
            404 -> "Not Found"
            405 -> "Method Not Allowed"
            else -> "Gone"
        }
        val h = "HTTP/1.1 $code $reason\r\nContent-Type: $type\r\nContent-Length: $length\r\n" +
            "Cache-Control: no-store\r\nConnection: close\r\n$extra\r\n"
        out.write(h.toByteArray(Charsets.ISO_8859_1))
    }

    companion object {
        private const val TAG = "TransferServer"
        /** The code on screen stops working after this, even if left open. */
        const val LIFETIME_MS = 15 * 60_000L
        private const val READ_TIMEOUT_MS = 30_000

        /** One request line or header, ASCII; null - the client closed the connection. */
        fun readLine(input: InputStream): String? {
            val sb = StringBuilder()
            while (true) {
                val c = input.read()
                if (c < 0) return if (sb.isEmpty()) null else sb.toString()
                if (c == '\n'.code) return sb.toString().trimEnd('\r')
                sb.append(c.toChar())
                if (sb.length > 8192) throw java.io.IOException("line too long")
            }
        }

        /**
         * The phone's address on Wi-Fi or on its own hotspot. No permission is needed to list
         * interfaces (ConnectivityManager would want ACCESS_NETWORK_STATE). Mobile data
         * interfaces may carry private addresses too, so they are left out by name.
         */
        fun localAddress(): String? {
            val all = runCatching { NetworkInterface.getNetworkInterfaces()?.toList().orEmpty() }.getOrDefault(emptyList())
            val candidates = all.filter { i ->
                runCatching { i.isUp && !i.isLoopback }.getOrDefault(false) &&
                    MOBILE.none { i.name.startsWith(it) }
            }.flatMap { i ->
                i.inetAddresses.toList().filterIsInstance<Inet4Address>().filter { it.isSiteLocalAddress }.map { i.name to it.hostAddress }
            }
            val rank = { name: String -> PREFERRED.indexOfFirst { name.startsWith(it) }.let { if (it < 0) PREFERRED.size else it } }
            return candidates.sortedBy { rank(it.first) }.firstOrNull()?.second
        }

        private val PREFERRED = listOf("wlan", "swlan", "ap", "softap", "eth")
        private val MOBILE = listOf("rmnet", "ccmni", "v4-", "tun", "ppp", "dummy", "ipsec", "clat")
    }
}

/**
 * The new phone's side: the data from the old phone, then a word that it was taken.
 * Sockets go through the Wi-Fi network the old phone is on. Its hotspot has no internet, so
 * with mobile data on Android keeps mobile data as the default network, and a plain socket to
 * the hotspot's address would go there and time out.
 */
object TransferClient {
    private const val CONNECT_MS = 8_000
    private const val READ_MS = 30_000

    private const val DONE_MS = 3_000

    fun fetch(ctx: Context, link: TransferLink): ByteArray = get(ctx, link, "data", CONNECT_MS, READ_MS)

    /**
     * Best effort and not waited for: the old phone only shows that the new one is done, and it
     * may be gone by now (its screen closed, the process frozen in the background).
     */
    fun done(ctx: Context, link: TransferLink) {
        val app = ctx.applicationContext
        Thread { runCatching { get(app, link, "done", DONE_MS, DONE_MS) } }.start()
    }

    /**
     * The network whose subnet holds the host, when it is not the default one; null - the
     * default network reaches it by itself.
     */
    private fun networkOf(ctx: Context, host: String): Network? = runCatching {
        val cm = ctx.getSystemService(ConnectivityManager::class.java)
        val active = cm.activeNetwork
        @Suppress("DEPRECATION")
        cm.allNetworks.firstOrNull { n ->
            cm.getLinkProperties(n)?.linkAddresses.orEmpty().any { a ->
                val ip = a.address
                ip is Inet4Address && Transfer.inSubnet(host, ip.hostAddress ?: "", a.prefixLength)
            }
        }?.takeIf { it != active }
    }.getOrNull()

    /** A socket bound to that network; if Android refuses the binding, a plain one. */
    private fun socketFor(ctx: Context, host: String): Socket =
        networkOf(ctx, host)?.let { n -> runCatching { Socket().also { n.bindSocket(it) } }.getOrNull() } ?: Socket()

    private fun get(ctx: Context, link: TransferLink, what: String, connectMs: Int, readMs: Int): ByteArray =
        socketFor(ctx, link.host).use { s ->
        s.connect(InetSocketAddress(link.host, link.port), connectMs)
        s.soTimeout = readMs
        val out = s.getOutputStream()
        out.write("GET /${link.token}/$what HTTP/1.1\r\nHost: ${link.host}:${link.port}\r\nConnection: close\r\n\r\n".toByteArray(Charsets.ISO_8859_1))
        out.flush()
        val input = BufferedInputStream(s.getInputStream())
        val status = TransferServer.readLine(input) ?: throw java.io.IOException("no answer")
        val code = status.split(' ').getOrNull(1)?.toIntOrNull() ?: throw java.io.IOException("bad answer")
        var length = -1L
        while (true) {
            val h = TransferServer.readLine(input) ?: break
            if (h.isEmpty()) break
            if (h.startsWith("Content-Length:", ignoreCase = true)) length = h.substringAfter(':').trim().toLongOrNull() ?: -1
        }
        if (code != 200) throw java.io.IOException("HTTP $code")
        if (length > Transfer.MAX_BYTES) throw java.io.IOException("too big")
        if (length >= 0) {
            val body = ByteArray(length.toInt())
            var at = 0
            while (at < body.size) {
                val n = input.read(body, at, body.size - at)
                if (n < 0) throw java.io.IOException("cut off")
                at += n
            }
            body
        } else {
            input.readBytes()
        }
    }
}
