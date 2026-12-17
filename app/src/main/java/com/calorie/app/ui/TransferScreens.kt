package com.calorie.app.ui

import android.graphics.Bitmap
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.calorie.app.R
import com.calorie.app.data.FoodDb
import com.calorie.app.data.TransferClient
import com.calorie.app.data.TransferResult
import com.calorie.app.data.TransferServer
import com.calorie.app.data.TransferServer.Stage
import com.calorie.app.data.TransferStore
import com.calorie.app.logic.ActivitySource
import com.calorie.app.logic.Provider
import com.calorie.app.logic.Transfer
import com.calorie.app.logic.TransferError
import com.calorie.app.logic.TransferException
import com.calorie.app.logic.TransferLink
import com.calorie.app.logic.TransferPart
import com.calorie.app.logic.TransferPayload
import com.google.zxing.BarcodeFormat
import com.google.zxing.EncodeHintType
import com.google.zxing.qrcode.QRCodeWriter
import com.google.zxing.qrcode.decoder.ErrorCorrectionLevel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** QR code as a bitmap, one pixel per module: the Image scales it without smoothing. */
private fun qrBitmap(text: String): Bitmap {
    val m = QRCodeWriter().encode(
        text, BarcodeFormat.QR_CODE, 0, 0,
        mapOf(EncodeHintType.ERROR_CORRECTION to ErrorCorrectionLevel.M, EncodeHintType.MARGIN to 2),
    )
    val px = IntArray(m.width * m.height) { i -> if (m.get(i % m.width, i / m.width)) 0xFF000000.toInt() else 0xFFFFFFFF.toInt() }
    return Bitmap.createBitmap(px, m.width, m.height, Bitmap.Config.ARGB_8888)
}

/** The old phone: the QR code and how far the new one has got. */
@Composable
fun TransferSendScreen(a: MainActivity) {
    val keys = remember { TransferStore.keys(a).keys }
    // The keys spend the owner's money: they go only when the owner says so. Null - not asked yet.
    var withKeys by remember { mutableStateOf<Boolean?>(if (keys.isEmpty()) false else null) }
    val decided = withKeys
    if (decided == null) {
        Header(stringResource(R.string.transfer_send_title)) { a.closeOverlay() }
        val names = Provider.entries.filter { it in keys }.joinToString(", ") { if (it == Provider.GEMINI) "Gemini" else "Claude" }
        AlertDialog(
            onDismissRequest = { a.closeOverlay() },
            title = { Text(stringResource(R.string.transfer_keys_title)) },
            text = { Text(stringResource(R.string.transfer_keys_text, names)) },
            confirmButton = { TextButton(onClick = { withKeys = true }) { Text(stringResource(R.string.transfer_keys_yes)) } },
            dismissButton = { TextButton(onClick = { withKeys = false }) { Text(stringResource(R.string.transfer_keys_no)) } },
        )
        return
    }
    TransferSending(a, decided)
}

@Composable
private fun TransferSending(a: MainActivity, withKeys: Boolean) {
    val server = remember { TransferServer(a.applicationContext, withKeys) }
    val view = LocalView.current
    DisposableEffect(Unit) {
        server.start()
        // The camera of the other phone needs time; the screen must not go dark meanwhile.
        view.keepScreenOn = true
        onDispose {
            view.keepScreenOn = false
            server.stop()
        }
    }
    val st by server.state.collectAsState()
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    Header(stringResource(R.string.transfer_send_title)) { a.closeOverlay() }
    Column(Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 4.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        val link = st.link
        if (link != null && st.stage < Stage.DONE) {
            val qr = remember(link.url) { qrBitmap(link.url).asImageBitmap() }
            // White behind the code in the dark theme too: cameras read dark on light.
            Box(Modifier.fillMaxWidth().aspectRatio(1f).background(Color.White).padding(8.dp)) {
                Image(qr, null, Modifier.fillMaxWidth().aspectRatio(1f), filterQuality = FilterQuality.None)
            }
        }
        val status = when (st.stage) {
            Stage.STARTING -> stringResource(R.string.transfer_preparing)
            Stage.NO_NETWORK -> stringResource(R.string.transfer_no_network)
            Stage.WAITING -> stringResource(R.string.transfer_waiting)
            Stage.PAGE -> stringResource(R.string.transfer_page_opened)
            Stage.APK -> stringResource(R.string.transfer_apk_sending)
            Stage.DATA -> stringResource(R.string.transfer_data_sent)
            Stage.DONE -> stringResource(R.string.transfer_sent_done)
            Stage.EXPIRED -> stringResource(R.string.transfer_expired)
            Stage.FAILED -> stringResource(R.string.transfer_failed, st.error ?: "")
        }
        val bad = st.stage == Stage.NO_NETWORK || st.stage == Stage.FAILED || st.stage == Stage.EXPIRED
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (st.stage == Stage.STARTING) CircularProgressIndicator(Modifier.padding(end = 12.dp))
            Text(status, style = MaterialTheme.typography.titleMedium, color = if (bad) CalColors.Over else MaterialTheme.colorScheme.onSurface)
        }
        if (st.stage < Stage.DONE) {
            Text(stringResource(R.string.transfer_send_text), style = MaterialTheme.typography.bodyMedium)
            Text(stringResource(R.string.transfer_send_github, Transfer.RELEASES), style = MaterialTheme.typography.bodySmall, color = muted)
        }
        if (st.stage >= Stage.DONE) OutlinedButton(onClick = { a.closeOverlay() }) { Text(stringResource(R.string.done)) }
    }
}

private sealed interface Receive {
    data object Loading : Receive
    class Choose(val link: TransferLink, val p: TransferPayload, val entries: Int, val weights: Int, val dishes: Int) : Receive
    data object Applying : Receive
    class Done(val r: TransferResult, val p: TransferPayload) : Receive
    class Failed(val text: String) : Receive
}

/** The new phone: get everything, let the user pick what to take, take it. */
@Composable
fun TransferReceiveScreen(a: MainActivity, o: Overlay.TransferReceive) {
    var state by remember(o.url) { mutableStateOf<Receive>(Receive.Loading) }
    val scope = rememberCoroutineScope()

    fun failure(e: Exception): String = when (e) {
        is TransferException -> a.getString(
            when (e.error) {
                TransferError.BAD_KEY -> R.string.transfer_err_key
                TransferError.TOO_NEW -> R.string.transfer_err_too_new
                TransferError.NOT_OURS -> R.string.transfer_err_not_ours
            }
        )
        is java.io.IOException -> a.getString(R.string.transfer_err_network, e.message ?: e.javaClass.simpleName)
        else -> a.getString(R.string.data_err_io, e.message ?: e.javaClass.simpleName)
    }

    LaunchedEffect(o.url) {
        val link = Transfer.parseLink(o.url)
        if (link == null) {
            state = Receive.Failed(a.getString(R.string.transfer_err_not_ours))
            return@LaunchedEffect
        }
        state = try {
            val p = withContext(Dispatchers.IO) {
                val sealed = TransferClient.fetch(a, link)
                Transfer.parse(String(Transfer.open(sealed, link.key), Charsets.UTF_8))
            }
            val dao = FoodDb.get(a).dao()
            Receive.Choose(link, p, dao.entryCount().first(), dao.weightCount(), dao.dishCount().first())
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Receive.Failed(failure(e))
        }
    }

    Header(stringResource(R.string.transfer_receive_title)) { a.closeOverlay() }
    Column(Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 4.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        when (val s = state) {
            Receive.Loading, Receive.Applying -> Row(verticalAlignment = Alignment.CenterVertically) {
                CircularProgressIndicator(Modifier.padding(end = 12.dp))
                Text(stringResource(if (s == Receive.Loading) R.string.transfer_loading else R.string.transfer_applying))
            }
            is Receive.Failed -> {
                Text(s.text, color = CalColors.Over)
                OutlinedButton(onClick = { a.closeOverlay() }) { Text(stringResource(R.string.back)) }
            }
            is Receive.Choose -> Choose(s) { parts, replace ->
                state = Receive.Applying
                scope.launch {
                    state = try {
                        val r = TransferStore.apply(a, s.p, parts, replace)
                        TransferClient.done(a, s.link)
                        Receive.Done(r, s.p)
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        Receive.Failed(failure(e))
                    }
                }
            }
            is Receive.Done -> {
                val r = s.r
                if (TransferPart.JOURNAL in r.parts || TransferPart.DISHES in r.parts) {
                    Text(stringResource(R.string.data_imported, r.entries, r.weights, r.dishes))
                    if (r.skipped > 0) Text(stringResource(R.string.data_skipped, r.skipped))
                }
                if (r.parts.any { it == TransferPart.PROFILE || it == TransferPart.AI || it == TransferPart.SETTINGS }) {
                    Text(stringResource(R.string.transfer_done_settings))
                }
                // Health Connect access belongs to the phone: the settings came, the access did not.
                // Ask for it at once, while the user is still here for the transfer.
                LaunchedEffect(s) { a.askHealthConnectAfterTransfer() }
                if (a.prefs.hcExport || a.prefs.activitySource != ActivitySource.AUTO) {
                    Text(stringResource(R.string.transfer_done_hc), color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                FilledTonalButton(onClick = { a.finishTransfer(r.language) }) { Text(stringResource(R.string.done)) }
            }
        }
    }
}

@Composable
private fun Choose(s: Receive.Choose, go: (Set<TransferPart>, Boolean) -> Unit) {
    val p = s.p
    val b = p.backup
    val available = remember(p) {
        TransferPart.entries.filter { part ->
            when (part) {
                TransferPart.JOURNAL -> b.entries.isNotEmpty() || b.weights.isNotEmpty()
                TransferPart.DISHES -> b.dishes.isNotEmpty() || p.prefs.keys.any { Transfer.partOf(it) == part }
                TransferPart.PROFILE -> p.prefs.keys.any { Transfer.partOf(it) == part }
                TransferPart.AI -> p.keys.isNotEmpty() || p.prefs.keys.any { Transfer.partOf(it) == part }
                TransferPart.SETTINGS -> true
            }
        }
    }
    var chosen by remember(p) { mutableStateOf(available.toSet()) }
    val hereData = s.entries > 0 || s.weights > 0 || s.dishes > 0
    // Adding never loses anything here: the safe choice when this phone already has a diary.
    var replace by remember(p) { mutableStateOf(!hereData) }
    val muted = MaterialTheme.colorScheme.onSurfaceVariant

    Text(stringResource(R.string.transfer_from, s.link.host, p.version), color = muted)
    Text(stringResource(R.string.transfer_choose), style = MaterialTheme.typography.titleMedium)
    available.forEach { part ->
        val label = when (part) {
            TransferPart.JOURNAL -> stringResource(R.string.transfer_part_journal, b.entries.size, b.weights.size)
            TransferPart.DISHES -> stringResource(R.string.transfer_part_dishes, b.dishes.size)
            TransferPart.PROFILE -> stringResource(R.string.transfer_part_profile)
            TransferPart.AI ->
                if (p.keys.isEmpty()) stringResource(R.string.transfer_part_ai_nokeys)
                else stringResource(R.string.transfer_part_ai, Provider.entries.filter { it in p.keys }.joinToString(", ") { if (it == Provider.GEMINI) "Gemini" else "Claude" })
            TransferPart.SETTINGS -> stringResource(R.string.transfer_part_settings)
        }
        val on = part in chosen
        Row(
            Modifier.fillMaxWidth().clickable { chosen = if (on) chosen - part else chosen + part },
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Checkbox(checked = on, onCheckedChange = { chosen = if (it) chosen + part else chosen - part })
            Text(label, Modifier.weight(1f))
        }
    }
    val diaryChosen = TransferPart.JOURNAL in chosen || TransferPart.DISHES in chosen
    if (hereData && diaryChosen) {
        Text(stringResource(R.string.transfer_here, s.entries, s.weights, s.dishes), color = muted)
        FitRow { style ->
            FilterChip(selected = !replace, onClick = { replace = false }, label = { Text(stringResource(R.string.transfer_mode_add), maxLines = 1, style = style) })
            FilterChip(selected = replace, onClick = { replace = true }, label = { Text(stringResource(R.string.transfer_mode_replace), maxLines = 1, style = style) })
        }
        Text(
            stringResource(if (replace) R.string.transfer_replace_note else R.string.transfer_add_note),
            style = MaterialTheme.typography.bodySmall, color = if (replace) CalColors.Over else muted,
        )
    }
    FilledTonalButton(enabled = chosen.isNotEmpty(), onClick = { go(chosen, replace) }) { Text(stringResource(R.string.transfer_go)) }
}
