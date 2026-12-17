package com.calorie.app.logic

import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.net.URI
import java.security.GeneralSecurityException
import java.security.SecureRandom
import java.util.Base64
import java.util.zip.GZIPInputStream
import java.util.zip.GZIPOutputStream
import javax.crypto.Cipher
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

/** Parts of the data the receiving phone chooses to take. */
enum class TransferPart { JOURNAL, DISHES, PROFILE, AI, SETTINGS }

enum class TransferError {
    /** Not a transfer of this app, or broken on the way. */
    NOT_OURS,
    /** The data does not open with the key from the QR code. */
    BAD_KEY,
    /** Sent by a newer app version with a format this one does not know. */
    TOO_NEW,
}

class TransferException(val error: TransferError, message: String? = null, cause: Throwable? = null) : Exception(message, cause)

/**
 * Where the sending phone waits and the key of this one transfer. The QR code holds it as
 * http://<ip>:<port>/<token>#<key>: the system camera opens it as a web page served by the
 * sending phone, and the browser never sends the part after '#', so the key stays off the network.
 */
class TransferLink(val host: String, val port: Int, val token: String, val key: ByteArray) {
    val base: String get() = "http://$host:$port/$token"
    val url: String get() = base + "#" + Base64.getUrlEncoder().withoutPadding().encodeToString(key)
}

/**
 * Everything one phone gives another: the backup (diary, weights, day targets, dishes with
 * thumbnails, profile), all settings as stored, the API keys and the app language. Not in it:
 * the retry queue (requests already paid for, the old phone sends them itself), the answer and
 * barcode caches, what was sent to Health Connect (that belongs to the phone's Health Connect).
 */
class TransferPayload(
    val version: String,
    val created: Long,
    val backup: BackupData,
    /** The "calorie" SharedPreferences as they are: String, Int, Long, Float, Boolean, Set<String>. */
    val prefs: Map<String, Any>,
    val keys: Map<Provider, String>,
    /** LocaleManager language tags; empty - the system language. */
    val language: String,
)

/** What to change in SharedPreferences: keys to drop, then values to put. */
data class PrefsPlan(val remove: Set<String>, val put: Map<String, Any>)

object Transfer {
    const val APP = "calorie"
    const val FORMAT = 1
    /** A diary of years with dish photos takes a few megabytes; more than this is not ours. */
    const val MAX_BYTES = 200 * 1024 * 1024
    const val KEY_BYTES = 32
    private const val IV_BYTES = 12
    private val AAD = "calorie-transfer".toByteArray()
    private val TOKEN = Regex("[0-9a-f]{16}")
    const val RELEASES = "https://github.com/alexandrslesarenko/calorie/releases/latest"

    private val random = SecureRandom()

    fun newLink(host: String, port: Int): TransferLink {
        val token = ByteArray(8).also(random::nextBytes).joinToString("") { "%02x".format(it) }
        return TransferLink(host, port, token, ByteArray(KEY_BYTES).also(random::nextBytes))
    }

    /** The link from a QR code; null - not ours or not on a local network. */
    fun parseLink(text: String): TransferLink? {
        val uri = runCatching { URI(text.trim()) }.getOrNull() ?: return null
        if (uri.scheme != "http") return null
        val host = uri.host?.takeIf(::isPrivateIpv4) ?: return null
        val port = uri.port.takeIf { it in 1..65535 } ?: return null
        val token = uri.rawPath?.trim('/')?.takeIf { TOKEN.matches(it) } ?: return null
        val key = uri.rawFragment?.let { runCatching { Base64.getUrlDecoder().decode(it) }.getOrNull() } ?: return null
        if (key.size != KEY_BYTES) return null
        return TransferLink(host, port, token, key)
    }

    /**
     * Only home network addresses: a link from a web page could otherwise make the app fetch
     * from anywhere. Phone hotspots hand out 192.168.x.x, 10.x.x.x or 172.16-31.x.x.
     */
    fun isPrivateIpv4(host: String): Boolean {
        val p = host.split('.')
        if (p.size != 4) return false
        val n = p.map { s -> s.toIntOrNull()?.takeIf { it in 0..255 && s == it.toString() } ?: return false }
        return n[0] == 10 || (n[0] == 172 && n[1] in 16..31) || (n[0] == 192 && n[1] == 168)
    }

    /** host is in the IPv4 subnet net/prefix (a network's own address and its prefix length). */
    fun inSubnet(host: String, net: String, prefix: Int): Boolean {
        fun bits(a: String): Long? {
            val p = a.split('.')
            if (p.size != 4) return null
            return p.fold(0L) { acc, s -> (acc shl 8) or (s.toLongOrNull()?.takeIf { it in 0..255 } ?: return null) }
        }
        val h = bits(host) ?: return false
        val n = bits(net) ?: return false
        if (prefix !in 0..32) return false
        val mask = if (prefix == 0) 0L else (0xFFFFFFFFL shl (32 - prefix)) and 0xFFFFFFFFL
        return (h and mask) == (n and mask)
    }

    /** gzip, then AES-GCM with the key from the QR code: IV followed by ciphertext and tag. */
    fun seal(plain: ByteArray, key: ByteArray): ByteArray {
        val zipped = ByteArrayOutputStream().also { out -> GZIPOutputStream(out).use { it.write(plain) } }.toByteArray()
        val iv = ByteArray(IV_BYTES).also(random::nextBytes)
        val c = Cipher.getInstance("AES/GCM/NoPadding")
        c.init(Cipher.ENCRYPT_MODE, SecretKeySpec(key, "AES"), GCMParameterSpec(128, iv))
        c.updateAAD(AAD)
        return iv + c.doFinal(zipped)
    }

    fun open(sealed: ByteArray, key: ByteArray): ByteArray {
        if (sealed.size <= IV_BYTES + 16) throw TransferException(TransferError.NOT_OURS, "short")
        val zipped = try {
            val c = Cipher.getInstance("AES/GCM/NoPadding")
            c.init(Cipher.DECRYPT_MODE, SecretKeySpec(key, "AES"), GCMParameterSpec(128, sealed, 0, IV_BYTES))
            c.updateAAD(AAD)
            c.doFinal(sealed, IV_BYTES, sealed.size - IV_BYTES)
        } catch (e: GeneralSecurityException) {
            throw TransferException(TransferError.BAD_KEY, e.message, e)
        }
        return try {
            GZIPInputStream(ByteArrayInputStream(zipped)).use { input ->
                val out = ByteArrayOutputStream()
                val buf = ByteArray(64 * 1024)
                while (true) {
                    val n = input.read(buf)
                    if (n < 0) break
                    out.write(buf, 0, n)
                    if (out.size() > MAX_BYTES) throw TransferException(TransferError.NOT_OURS, "too big")
                }
                out.toByteArray()
            }
        } catch (e: java.io.IOException) {
            throw TransferException(TransferError.NOT_OURS, e.message, e)
        }
    }

    fun toJson(p: TransferPayload): String = JSONObject()
        .put("app", APP)
        .put("transfer", FORMAT)
        .put("version", p.version)
        .put("created", p.created)
        .put("backup", JSONObject(Backup.toJson(p.backup)))
        .put("prefs", encodePrefs(p.prefs))
        .put("keys", JSONObject().apply { p.keys.forEach { (k, v) -> put(k.name.lowercase(), v) } })
        .put("language", p.language)
        .toString()

    fun parse(json: String): TransferPayload {
        val root = try {
            JSONObject(json)
        } catch (e: JSONException) {
            throw TransferException(TransferError.NOT_OURS, e.message, e)
        }
        if (root.optString("app") != APP) throw TransferException(TransferError.NOT_OURS, "app")
        val format = root.optInt("transfer", 0)
        if (format < 1) throw TransferException(TransferError.NOT_OURS, "format")
        if (format > FORMAT) throw TransferException(TransferError.TOO_NEW, "format $format")
        val backup = try {
            Backup.parse(root.optJSONObject("backup")?.toString() ?: throw TransferException(TransferError.NOT_OURS, "backup"))
        } catch (e: BackupException) {
            throw TransferException(if (e.error == BackupError.TOO_NEW) TransferError.TOO_NEW else TransferError.NOT_OURS, e.message, e)
        }
        val keys = root.optJSONObject("keys")
        return TransferPayload(
            version = root.optString("version"),
            created = root.optLong("created"),
            backup = backup,
            prefs = decodePrefs(root.optJSONObject("prefs") ?: JSONObject()),
            keys = Provider.entries.mapNotNull { p ->
                keys?.optString(p.name.lowercase())?.trim()?.takeIf { it.isNotEmpty() }?.let { p to it }
            }.toMap(),
            language = root.optString("language"),
        )
    }

    /** Each value with its type: SharedPreferences tell an Int from a Long, JSON does not. */
    fun encodePrefs(prefs: Map<String, Any?>): JSONObject {
        val o = JSONObject()
        prefs.forEach { (k, v) ->
            val (t, value) = when (v) {
                is String -> "s" to v
                is Int -> "i" to v
                is Long -> "l" to v
                is Float -> "f" to v.toDouble()
                is Boolean -> "b" to v
                is Set<*> -> "ss" to JSONArray(v.filterIsInstance<String>())
                else -> return@forEach
            }
            o.put(k, JSONObject().put("t", t).put("v", value))
        }
        return o
    }

    /** A value of an unknown type or a broken one is skipped, not the whole transfer. */
    fun decodePrefs(o: JSONObject): Map<String, Any> {
        val out = LinkedHashMap<String, Any>()
        o.keys().forEach { k ->
            val e = o.optJSONObject(k) ?: return@forEach
            val v: Any = runCatching {
                when (e.optString("t")) {
                    "s" -> e.getString("v")
                    "i" -> e.getInt("v")
                    "l" -> e.getLong("v")
                    "f" -> e.getDouble("v").toFloat()
                    "b" -> e.getBoolean("v")
                    "ss" -> e.getJSONArray("v").let { a -> (0 until a.length()).map { a.getString(it) }.toSet() }
                    else -> null
                }
            }.getOrNull() ?: return@forEach
            out[k] = v
        }
        return out
    }

    private val PROFILE_KEYS = setOf(
        "sex", "birth_date", "birth_year", "height_cm", "activity", "pace", "activity_from_pulsar",
        "activity_from_weight", "goal_kg", "custom_kcal", "goal_seen", "disclaimer_accepted",
    )
    private val AI_KEYS = setOf("recognizer", "gemini_paid", "usage_since")

    /** Status of the key check: moves only together with the key itself. */
    fun keyStatusPref(p: Provider) = if (p == Provider.GEMINI) "gemini_key_status" else "key_status"

    /** Which part a setting belongs to; null - it goes with something else (key status). */
    fun partOf(key: String): TransferPart? = when {
        key in PROFILE_KEYS -> TransferPart.PROFILE
        key == "cooked_mine" -> TransferPart.DISHES
        Provider.entries.any { keyStatusPref(it) == key } -> null
        key in AI_KEYS || key.startsWith("ai_") || key.startsWith("gem_") || key.startsWith("gone_") -> TransferPart.AI
        // Theme, colors, activity source, Health Connect export and whatever a newer version adds.
        else -> TransferPart.SETTINGS
    }

    /**
     * A chosen part takes the sender's settings as they are: its keys here go away first, so a
     * value the sender never set does not stay behind (an old birth year next to a full date).
     * Key statuses come with the keys that were sent.
     */
    fun prefsPlan(have: Set<String>, incoming: Map<String, Any>, parts: Set<TransferPart>, keys: Set<Provider>): PrefsPlan {
        val remove = have.filter { partOf(it) in parts }.toSet()
        val put = incoming.filterKeys { partOf(it) in parts }.toMutableMap()
        if (TransferPart.AI in parts) keys.forEach { p ->
            val k = keyStatusPref(p)
            incoming[k]?.let { put[k] = it }
        }
        return PrefsPlan(remove - put.keys, put)
    }

    private fun html(s: String) = s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;")

    /**
     * The page the system camera opens on the new phone. The button opens the app with the full
     * link (key included) or, without the app, downloads the APK from this phone; GitHub is the
     * way out when the download does not go.
     */
    fun page(title: String, text: String, open: String, apk: String, github: String, packageName: String): String = """
        <!DOCTYPE html>
        <html><head><meta charset="utf-8"><meta name="viewport" content="width=device-width, initial-scale=1">
        <title>${html(title)}</title>
        <style>
        body{font-family:sans-serif;margin:24px;line-height:1.45;color:#1d1d20;background:#fafafa}
        @media (prefers-color-scheme:dark){body{color:#eee;background:#1d1d20}a.l{color:#9cc3ff}}
        a.b{display:block;text-align:center;padding:14px;margin:18px 0;border-radius:24px;background:#2f6fde;color:#fff;text-decoration:none;font-size:18px}
        a.s{background:transparent;border:1px solid #888;color:inherit}
        </style></head><body>
        <h2>${html(title)}</h2>
        <p>${html(text)}</p>
        <a class="b" id="open" href="#">${html(open)}</a>
        <a class="b s" id="apk" href="calorie.apk">${html(apk)}</a>
        <p><a class="l" id="gh" href="$RELEASES">${html(github)}</a></p>
        <script>
        var here = location.href;
        var base = location.origin + location.pathname.replace(/\/+${'$'}/, '');
        var apk = base + '/calorie.apk';
        document.getElementById('apk').href = apk;
        document.getElementById('open').href = 'intent://transfer?u=' + encodeURIComponent(here) +
            '#Intent;scheme=calorie;package=$packageName;S.browser_fallback_url=' + encodeURIComponent(apk) + ';end';
        // An app installed from here starts without the link: it finds it in the clipboard.
        // Plain http is not a secure context, so no navigator.clipboard; the old copy command
        // still works inside a tap.
        function copy() {
            var t = document.createElement('textarea');
            t.value = here;
            t.style.position = 'fixed';
            t.style.opacity = '0';
            document.body.appendChild(t);
            t.select();
            try { document.execCommand('copy'); } catch (e) {}
            document.body.removeChild(t);
        }
        ['open', 'apk', 'gh'].forEach(function (id) { document.getElementById(id).addEventListener('click', copy); });
        </script>
        </body></html>
    """.trimIndent()
}
