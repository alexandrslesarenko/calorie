package com.calorie.app.ui

import android.content.ClipboardManager
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.browser.customtabs.CustomTabsIntent
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.PrimaryTabRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import androidx.lifecycle.lifecycleScope
import com.calorie.app.R
import com.calorie.app.ai.AiException
import com.calorie.app.ai.AiFailure
import com.calorie.app.ai.AiQueue
import com.calorie.app.ai.AiRequest
import com.calorie.app.ai.Photo
import com.calorie.app.data.AiKeys
import com.calorie.app.data.DishExtra
import com.calorie.app.data.Entry
import com.calorie.app.data.WeightMark
import com.calorie.app.data.DayTarget
import com.calorie.app.data.FoodDb
import com.calorie.app.data.Meal
import com.calorie.app.data.OffApi
import com.calorie.app.data.Pending
import com.calorie.app.data.ActivityData
import com.calorie.app.data.HcData
import com.calorie.app.data.HcStatus
import com.calorie.app.data.HealthConnectSource
import com.calorie.app.data.HealthConnectExport
import com.calorie.app.data.HcExportStatus
import com.calorie.app.data.PulsarSource
import com.calorie.app.data.PulsarStatus
import com.calorie.app.data.TransferStore
import com.calorie.app.logic.Transfer
import com.calorie.app.logic.ActivityMerge
import com.calorie.app.logic.ActivitySource
import androidx.health.connect.client.HealthConnectClient
import androidx.health.connect.client.PermissionController
import com.calorie.app.logic.Burn
import com.calorie.app.logic.CookKind
import com.calorie.app.logic.CookedGuess
import com.calorie.app.logic.CookedValue
import com.calorie.app.logic.Calibration
import com.calorie.app.data.Prefs
import com.calorie.app.data.Source
import com.calorie.app.logic.AiParser
import com.calorie.app.logic.Body
import com.calorie.app.logic.Keys
import com.calorie.app.logic.Fallback
import com.calorie.app.logic.Recognizer
import com.calorie.app.logic.Confidence
import com.calorie.app.logic.FoodDraft
import com.calorie.app.logic.Cooking
import com.calorie.app.logic.Nutrients
import com.calorie.app.logic.Expenditure
import com.calorie.app.logic.Goals
import com.calorie.app.logic.TrendStatus
import com.calorie.app.logic.Target
import com.google.mlkit.vision.barcode.common.Barcode
import com.google.mlkit.vision.codescanner.GmsBarcodeScannerOptions
import com.google.mlkit.vision.codescanner.GmsBarcodeScanning
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.time.LocalDate
import java.time.ZoneId
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import java.time.LocalTime
import java.util.Locale

private const val STATE_DAY = "day"
private const val STATE_SETTINGS_PAGE = "settings_page"
/** How long after an install the clipboard may hold a transfer link from the other phone's page. */
private const val CLIP_WINDOW_MS = 30 * 60_000L
/** Settings of this install only, never moved to another phone (Prefs moves everything). */
private const val LOCAL_PREFS = "local"
private const val CLIP_CHECKED = "clip_checked"
/** Background time after which the diary returns to today. */
private const val RETURN_TO_TODAY_MS = 10 * 60_000L
/** Health Connect has read quotas; a resume within this reuses the last read. */
private const val HC_READ_MS = 5 * 60_000L
/** Edits come in bursts (a meal of several items, an import): one pass after them. */
private const val HC_EXPORT_DELAY_MS = 2_000L

/**
 * Draft row on the review screen; confidence is set only for Claude results. raw - weighed
 * after cooking: the values as sold, which draft.per100 is recomputed from by the cooked weight
 * (null while it is not typed, then the draft keeps raw and cannot be saved).
 */
/** cookKind - from the Open Food Facts category, for guessing the weight after cooking. */
data class ReviewItem(
    val draft: FoodDraft, val confidence: Confidence? = null, val raw: Nutrients? = null, val cooked: Double? = null,
    val cookKind: CookKind? = null,
) {
    val ready: Boolean get() = raw == null || cooked != null

    fun afterCooking(on: Boolean): ReviewItem = when {
        on -> copy(raw = raw ?: draft.per100)
        raw == null -> this
        else -> copy(draft = draft.copy(per100 = raw), raw = null, cooked = null)
    }

    fun withCooked(c: Double?): ReviewItem {
        val r = raw ?: return this
        val ok = c?.takeIf { Cooking.valid(it) }
        return copy(draft = draft.copy(per100 = if (ok != null) Cooking.per100(r, ok) else r), cooked = ok)
    }
}

/** Screen on top of the tabs: adding food step by step. */
sealed interface Overlay {
    data object AddMenu : Overlay
    data class TextInput(val text: String = "") : Overlay
    data class Manual(val name: String = "") : Overlay
    class PhotoHint(val jpeg: ByteArray, val hint: String = "") : Overlay
    /** back - where Cancel leads: the input screen with what was typed, not an empty menu. */
    data class Busy(val text: Int, val back: Overlay? = null, val arg: String? = null) : Overlay
    class Review(
        val items: List<ReviewItem>,
        val source: Source,
        val note: String? = null,
        val jpeg: ByteArray? = null,
        /** Editing an existing entry: save over it instead of adding. */
        val editing: Entry? = null,
        /** The answer came from the cache; askAgain - ask Claude again, bypassing the cache. */
        val fromCache: Boolean = false,
        val askAgain: (() -> Unit)? = null,
        /** Answer from the retry queue: its row goes away once saved; day and meal are the request's. */
        val pendingId: Long? = null,
        val day: Long? = null,
        val meal: Meal? = null,
        /** Scanned barcode of this product: saved with the dish, the next scan finds it in the library. */
        val barcode: String? = null,
        /** Answered by a fallback recognizer: which one and why, in words. */
        val fallbackNote: String? = null,
    ) : Overlay
    data class NotFound(val barcode: String) : Overlay
    /** back - the input screen to return to; retry - send the same request again; by - who failed. */
    class Failed(
        val failure: AiFailure?, val detail: String?, val back: Overlay? = null, val retry: (() -> Unit)? = null, val by: Recognizer? = null,
    ) : Overlay
    /** A request in the retry queue: waiting for Claude or failed for good. */
    data class Queued(val id: Long) : Overlay
    /** "My dishes": the whole library, prepared and eaten. */
    data object Library : Overlay
    /** Editing a library dish; form - what was typed before leaving for a photo. */
    data class DishEdit(val id: String, val form: DishForm? = null) : Overlay
    /** The QR code for moving everything to a new phone. */
    data object TransferSend : Overlay
    /** Taking everything from another phone; url - the link from its QR code. */
    data class TransferReceive(val url: String) : Overlay
}

/** Claude Console pages, opened in an in-app browser tab. */
object Console {
    const val KEYS = "https://platform.claude.com/settings/keys"
    const val BILLING = "https://platform.claude.com/settings/billing"
    const val USAGE = "https://platform.claude.com/usage"
}

class MainActivity : ComponentActivity() {
    lateinit var prefs: Prefs
        private set

    /** Selected diary day (LocalDate.toEpochDay). */
    var day by mutableLongStateOf(LocalDate.now().toEpochDay())
    private var shownOverlay by mutableStateOf<Overlay?>(null)
    /** Leaving the add screens by any path also leaves "My dishes": the next add is for the diary. */
    var overlay: Overlay?
        get() = shownOverlay
        set(v) {
            if (v == null) libraryMode = false
            shownOverlay = v
        }
    var settingsPage by mutableStateOf<SettingsPage?>(null)
    var themeMode by mutableStateOf(Prefs.THEME_SYSTEM)
    var colorsMode by mutableStateOf(Prefs.COLORS_APP)
    /** Some recognizer has an API key: photo and text recognition can be offered. */
    var hasKey by mutableStateOf(false)
    /** Bumped on any profile or goal change so screens recalculate the target. */
    var profileVersion by mutableIntStateOf(0)
    /** Walks and workouts from Pulsar and/or Health Connect (HISTORY_DAYS); refreshed on resume. */
    var activityData by mutableStateOf(ActivityData.NONE)
    /** Last full Health Connect read: it costs a read per workout, so not on every resume. */
    private var hcReadAt = 0L
    private var activityJob: Job? = null
    /**
     * A full Health Connect read is owed (source switched, access granted). Kept until a read
     * succeeds: the access dialog returns right before onResume, whose reload cancels the forced
     * one, and a plain force flag would die with it.
     */
    private var hcStale = false

    /** Diary and weight log mirrored to Health Connect (Prefs.hcExport) and how the last pass went. */
    var hcExportOn by mutableStateOf(false)
    var hcExportStatus by mutableStateOf(HcExportStatus())

    /** Diary and weight log for the weight trend; refreshed when the day changes. */
    var trendData by mutableStateOf(TrendData(LocalDate.now().toEpochDay(), emptyMap(), emptyList()))
    private var trendDay by mutableLongStateOf(LocalDate.now().toEpochDay())

    /** Requested tab (from the diary - "go to day"); -1 - no request. */
    var tabRequest by mutableIntStateOf(-1)

    /** Which day was today when last shown: if it was being viewed, move to the new today. */
    private var shownToday = LocalDate.now().toEpochDay()
    /** When the app went to the background; 0 - it is in the foreground. */
    private var stoppedAt = 0L
    private var work: Job? = null
    private var shotUri: Uri? = null
    /** Hint for the next photo (prefilled for a nutrition label). */
    private var pendingHint = ""
    /**
     * Adding to "My dishes" rather than to the diary: the add screens lead back to the library
     * and the review saves there.
     */
    var libraryMode by mutableStateOf(false)
    /** Barcode that was scanned and not found: a label photo or manual entry then gets it. */
    var scanCode: String? = null
    /** Day the "no weigh-in yet" reminder was shown: once is enough, even if dismissed. */
    var weightAskedDay = -1L
    /** The next photo is the thumbnail of this library dish, not food to recognize. */
    private var photoFor: Overlay.DishEdit? = null

    private val takePicture = registerForActivityResult(ActivityResultContracts.TakePicture()) { ok ->
        val uri = shotUri
        if (ok && uri != null) loadPhoto(uri) else photoCancelled()
    }

    private val pickPhoto = registerForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) loadPhoto(uri) else photoCancelled()
    }

    private val hcPermission = registerForActivityResult(PermissionController.createRequestPermissionResultContract()) {
        reloadActivity(force = true)
    }

    /**
     * Health Connect access is missing where it matters: it is the only source left (chosen,
     * or auto without Pulsar), or access was given but without the kcal. With a working Pulsar
     * in auto Health Connect is optional, and a dot there would nag Pulsar-only users forever.
     */
    val activityNeedsAccess: Boolean
        get() {
            val d = activityData
            if (!prefs.activityFromPulsar || d.source == ActivitySource.PULSAR) return false
            val only = d.source == ActivitySource.HEALTH_CONNECT || d.pulsar.status != PulsarStatus.OK
            return when (d.hc.status) {
                HcStatus.NO_ACCESS, HcStatus.NEEDS_INSTALL -> only
                HcStatus.OK -> !d.hc.calories
                HcStatus.UNAVAILABLE -> false
            }
        }

    private val hcExportPermission = registerForActivityResult(PermissionController.createRequestPermissionResultContract()) {
        // Owed in the file, not in a flag here: the pass is not tied to this activity.
        HealthConnectExport.owe(this)
        HealthConnectExport.request(this)
        if (hcReadNext) {
            hcReadNext = false
            requestHealthConnect()
        }
    }

    /** After a transfer: read access is asked right after the write access dialog closes. */
    private var hcReadNext = false

    /**
     * Settings from another phone may switch on what needs Health Connect access here: the
     * export, or activity read from it (chosen, or auto without Pulsar). Asked at once, so the
     * new phone does not wait for the user to find the red dot.
     */
    fun askHealthConnectAfterTransfer() {
        lifecycleScope.launch {
            if (HealthConnectSource.sdkStatus(this@MainActivity) != HcStatus.OK) return@launch
            val granted = runCatching {
                HealthConnectClient.getOrCreate(this@MainActivity).permissionController.getGrantedPermissions()
            }.getOrNull() ?: return@launch
            val pulsar = runCatching { packageManager.getPackageInfo(PulsarSource.PACKAGE, 0) }.isSuccess &&
                checkSelfPermission(PulsarSource.PERMISSION) == PackageManager.PERMISSION_GRANTED
            val read = prefs.activityFromPulsar && when (prefs.activitySource) {
                ActivitySource.PULSAR -> false
                ActivitySource.HEALTH_CONNECT -> true
                ActivitySource.AUTO -> !pulsar
            } && !granted.containsAll(HealthConnectSource.READ)
            val export = prefs.hcExport && !granted.containsAll(HealthConnectExport.PERMISSIONS)
            when {
                export -> {
                    hcReadNext = read
                    requestHcExport()
                }
                read -> requestHealthConnect()
            }
        }
    }

    /** Export needs a tap: it is on, but write access is missing. */
    val exportNeedsAccess: Boolean
        get() = hcExportOn && hcExportStatus.access == false

    /** Switching on asks for write access; what is already in Health Connect stays when switched off. */
    fun setHcExport(on: Boolean) {
        prefs.hcExport = on
        hcExportOn = on
        if (on) {
            HealthConnectExport.owe(this)
            // The answer (also an immediate one, when access is already there) starts the pass.
            requestHcExport()
        } else {
            HealthConnectExport.forget(this)
        }
    }

    fun requestHcExport() {
        runCatching { hcExportPermission.launch(HealthConnectExport.PERMISSIONS) }
            .onFailure { Toast.makeText(this, R.string.hc_open_failed, Toast.LENGTH_SHORT).show() }
    }

    fun requestHealthConnect() {
        runCatching { hcPermission.launch(HealthConnectSource.permissions(this)) }
            .onFailure { Toast.makeText(this, R.string.hc_open_failed, Toast.LENGTH_SHORT).show() }
    }

    /** Health Connect's page for this app: there access is given again after the dialog was refused twice. */
    fun openHealthConnect() {
        runCatching { startActivity(HealthConnectClient.getHealthConnectManageDataIntent(this)) }
            .onFailure { Toast.makeText(this, R.string.hc_open_failed, Toast.LENGTH_SHORT).show() }
    }

    /** Android 12-13: Health Connect is an app from Google Play. */
    fun installHealthConnect() {
        val uri = Uri.parse("market://details?id=${HealthConnectSource.PROVIDER}&url=healthconnect%3A%2F%2Fonboarding")
        runCatching { startActivity(Intent(Intent.ACTION_VIEW, uri).setPackage("com.android.vending")) }
            .recoverCatching { startActivity(Intent(Intent.ACTION_VIEW, uri)) }
            .onFailure { Toast.makeText(this, R.string.hc_open_failed, Toast.LENGTH_SHORT).show() }
    }

    /**
     * Reads both sources and merges them by the chosen mode. Pulsar is a cheap provider query
     * and is always read, so its state can be shown; Health Connect is read only when it is
     * in use, and at most every HC_READ_MS unless forced (source switched, access granted).
     */
    fun reloadActivity(force: Boolean = false) {
        // A slower load started before a source switch must not land after it.
        if (force) hcStale = true
        activityJob?.cancel()
        activityJob = lifecycleScope.launch {
            val source = prefs.activitySource
            val old = activityData
            val pulsar = withContext(Dispatchers.IO) { PulsarSource.load(this@MainActivity) }
            val now = System.currentTimeMillis()
            val fresh = !hcStale && old.hc.status == HcStatus.OK && now - hcReadAt < HC_READ_MS
            val hc = when {
                // Not in use: nothing is read and nothing about it is shown.
                source == ActivitySource.PULSAR -> HcData(HcStatus.UNAVAILABLE)
                fresh -> old.hc
                else -> withContext(Dispatchers.IO) { HealthConnectSource.load(this@MainActivity) }
                    ?.also {
                        if (it.status == HcStatus.OK) hcReadAt = now
                        hcStale = false
                    } ?: old.hc
            }
            val minutes = ActivityMerge.merge(
                source,
                if (pulsar.status == PulsarStatus.OK) pulsar.minutes else emptyList(),
                if (hc.status == HcStatus.OK && source != ActivitySource.PULSAR) hc.minutes else emptyList(),
            )
            activityData = ActivityData(source, pulsar, hc, minutes)
        }
    }

    private fun photoCancelled() {
        overlay = photoFor ?: Overlay.AddMenu
        photoFor = null
    }

    @OptIn(ExperimentalCoroutinesApi::class, FlowPreview::class)
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        prefs = Prefs(this)
        themeMode = prefs.theme
        colorsMode = prefs.colors
        // A language change recreates the activity: keep the same day and settings page.
        savedInstanceState?.let { st ->
            day = st.getLong(STATE_DAY, day)
            settingsPage = st.getString(STATE_SETTINGS_PAGE)?.let { n -> SettingsPage.entries.firstOrNull { it.name == n } }
        }
        hasKey = AiKeys.load(this).any
        hcExportOn = prefs.hcExport
        val dao = FoodDb.get(this).dao()
        lifecycleScope.launch {
            snapshotFlow { trendDay }.flatMapLatest { today ->
                combine(dao.totals(today - Expenditure.WINDOW_DAYS, today - 1), dao.weights()) { totals, weights ->
                    TrendData(today, totals.associate { it.day to it.kcal }, weights)
                }
            }.collect { trendData = it }
        }
        // Keep today's target saved: once the day is over it stays the one the day is measured against.
        lifecycleScope.launch {
            combine(dao.lastWeight(), snapshotFlow { Triple(profileVersion, activityData, trendData) }) { w, _ -> w }.collectLatest { w ->
                target(w?.kg)?.let { dao.putDayTargets(listOf(DayTarget(LocalDate.now().toEpochDay(), it.kcal))) }
            }
        }
        lifecycleScope.launch { HealthConnectExport.status.collect { hcExportStatus = it } }
        // Any change of the diary or the weight log (save, edit, delete, import) makes a pass:
        // Room re-emits on every write to the table, the count is only the cheapest query.
        lifecycleScope.launch {
            combine(dao.entryCount(), dao.weights()) { _, _ -> }.debounce(HC_EXPORT_DELAY_MS).collect {
                if (prefs.hcExport) HealthConnectExport.request(this@MainActivity)
            }
        }
        if (savedInstanceState == null) openTransferLink(intent)
        setContent {
            val dark = when (themeMode) {
                Prefs.THEME_LIGHT -> false
                Prefs.THEME_DARK -> true
                else -> isSystemInDarkTheme()
            }
            // Status bar icons follow the app theme, not the system one.
            DisposableEffect(dark) {
                val style = SystemBarStyle.auto(android.graphics.Color.TRANSPARENT, android.graphics.Color.TRANSPARENT) { dark }
                enableEdgeToEdge(statusBarStyle = style, navigationBarStyle = style)
                onDispose {}
            }
            AppTheme(dark, systemColors = colorsMode == Prefs.COLORS_SYSTEM) { Surface(Modifier.fillMaxSize()) { Root() } }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        openTransferLink(intent)
    }

    /** calorie://transfer?u=<link>: the page the camera opened on the other phone's QR code. */
    private fun openTransferLink(intent: Intent?) {
        val data = intent?.data ?: return
        if (data.scheme != "calorie" || data.host != "transfer") return
        val url = data.getQueryParameter("u") ?: return
        // Not twice from the same intent (the activity recreated by a language change).
        intent.data = null
        settingsPage = SettingsPage.DATA
        tabRequest = 2
        overlay = Overlay.TransferReceive(url)
    }

    /**
     * Installed from the other phone's page (or from GitHub), the app starts without the link;
     * the page put it into the clipboard. Looked at once per install or update, and only soon
     * after it: Android tells the user every time an app reads the clipboard.
     */
    private fun transferLinkFromClipboard() {
        if (overlay != null) return
        val installed = runCatching { packageManager.getPackageInfo(packageName, 0).lastUpdateTime }.getOrNull() ?: return
        if (System.currentTimeMillis() - installed > CLIP_WINDOW_MS) return
        val local = getSharedPreferences(LOCAL_PREFS, MODE_PRIVATE)
        if (local.getLong(CLIP_CHECKED, 0) == installed) return
        local.edit().putLong(CLIP_CHECKED, installed).apply()
        val cm = getSystemService(ClipboardManager::class.java) ?: return
        val clip = runCatching { cm.primaryClip }.getOrNull() ?: return
        val text = clip.takeIf { it.itemCount > 0 }?.getItemAt(0)?.text?.toString()?.trim() ?: return
        if (Transfer.parseLink(text) == null) return
        // The key of the transfer has done its job there.
        runCatching { cm.clearPrimaryClip() }
        settingsPage = SettingsPage.DATA
        tabRequest = 2
        overlay = Overlay.TransferReceive(text)
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        // The clipboard is readable only with the input focus, not yet in onResume.
        if (hasFocus) transferLinkFromClipboard()
    }

    /** The receiving side from inside the app: scan the other phone's code with the Google scanner. */
    fun scanTransfer() {
        GmsBarcodeScanning.getClient(
            this,
            GmsBarcodeScannerOptions.Builder().setBarcodeFormats(Barcode.FORMAT_QR_CODE).build(),
        ).startScan()
            .addOnSuccessListener { b ->
                val url = b.rawValue ?: return@addOnSuccessListener
                if (Transfer.parseLink(url) == null) Toast.makeText(this, R.string.transfer_err_not_ours, Toast.LENGTH_LONG).show()
                else overlay = Overlay.TransferReceive(url)
            }
            .addOnFailureListener { e -> Toast.makeText(this, getString(R.string.scan_failed, e.message ?: ""), Toast.LENGTH_LONG).show() }
    }

    /**
     * After a transfer every screen state read from the settings is stale (theme, keys, profile,
     * Health Connect export): recreate. A new language recreates the activity by itself.
     */
    fun finishTransfer(language: String?) {
        overlay = null
        settingsPage = null
        tabRequest = 0
        if (language == null || !TransferStore.setLanguage(this, language)) recreate()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putLong(STATE_DAY, day)
        settingsPage?.let { outState.putString(STATE_SETTINGS_PAGE, it.name) }
    }

    override fun onStop() {
        super.onStop()
        stoppedAt = System.currentTimeMillis()
    }

    override fun onStart() {
        super.onStart()
        // Back after a while with no food being added: show today, not the day looked at
        // earlier - otherwise the next meal quietly lands on that old day. The camera and
        // the photo picker also stop the activity, but then an overlay is open.
        val away = System.currentTimeMillis() - stoppedAt
        if (stoppedAt > 0 && away > RETURN_TO_TODAY_MS && overlay == null) day = LocalDate.now().toEpochDay()
        stoppedAt = 0
    }

    override fun onResume() {
        super.onResume()
        // Opened on the next day: if "today" was shown, show the new today.
        val today = LocalDate.now().toEpochDay()
        if (today != shownToday) {
            if (day == shownToday) day = today
            shownToday = today
        }
        trendDay = today
        reloadActivity()
        // Access may have been given or taken in the Health Connect app meanwhile.
        if (prefs.hcExport) HealthConnectExport.request(this)
        // A delayed retry may be held back by Doze: the app is open, so try now if due.
        lifecycleScope.launch { AiQueue.schedule(this@MainActivity) }
    }

    @OptIn(ExperimentalMaterial3Api::class)
    @Composable
    private fun Root() {
        val pager = rememberPagerState { 3 }
        val scope = rememberCoroutineScope()
        LaunchedEffect(tabRequest) {
            if (tabRequest >= 0) {
                pager.animateScrollToPage(tabRequest)
                tabRequest = -1
            }
        }
        Column(Modifier.fillMaxSize().safeDrawingPadding()) {
            val o = overlay
            if (o != null) {
                BackHandler { closeOverlay() }
                Column(Modifier.fillMaxSize().padding(16.dp)) { OverlayScreen(this@MainActivity, o) }
                return@Column
            }
            PrimaryTabRow(selectedTabIndex = pager.currentPage) {
                listOf(R.string.tab_today, R.string.tab_diary, R.string.tab_settings).forEachIndexed { i, title ->
                    Tab(
                        selected = pager.currentPage == i,
                        onClick = { scope.launch { pager.animateScrollToPage(i) } },
                        text = {
                            // The dot leads from any tab to what needs a tap (see activityNeedsAccess).
                            // Beside the word, not over its last letter; the word shrinks if the tab is narrow.
                            if (i == 2 && (activityNeedsAccess || exportNeedsAccess)) Row(verticalAlignment = Alignment.Top) {
                                OneLineText(stringResource(title), Modifier.weight(1f, fill = false))
                                Spacer(Modifier.width(4.dp))
                                AlertDot()
                            } else OneLineText(stringResource(title))
                        },
                    )
                }
            }
            HorizontalPager(state = pager, modifier = Modifier.fillMaxSize()) { page ->
                Column(Modifier.fillMaxSize().padding(16.dp)) {
                    when (page) {
                        0 -> TodayScreen(this@MainActivity)
                        1 -> DiaryScreen(this@MainActivity)
                        else -> SettingsScreen(this@MainActivity)
                    }
                }
            }
        }
    }

    /** Profile as a Body for the formulas; null - the profile is incomplete. */
    fun body(lastWeightKg: Double?): Body? {
        val sex = prefs.sex ?: return null
        val w = lastWeightKg ?: return null
        val birth = prefs.birthDate ?: return null
        if (prefs.heightCm == 0) return null
        return Body(sex, Goals.age(birth), prefs.heightCm, w)
    }

    /** Activity level measured from walks and workouts, if it is switched on and there are enough days. */
    fun calibration(lastWeightKg: Double?): Calibration? {
        if (!prefs.activityFromPulsar || !activityData.usable) return null
        val b = body(lastWeightKg) ?: return null
        return Burn.calibrate(activityData.minutes, b, LocalDate.now())
    }

    /** Expenditure from the weight trend or why there is none yet; null - the profile is incomplete. */
    fun weightTrend(lastWeightKg: Double?): TrendStatus? {
        val b = body(lastWeightKg) ?: return null
        return Expenditure.estimate(trendData.intake, trendData.weights, Goals.bmr(b), trendData.today)
    }

    /** Activity multiplier from the weight trend, if it is on, has enough data and is lower (Expenditure.factor). */
    fun trendFactor(lastWeightKg: Double?): Double? {
        if (!prefs.activityFromWeight) return null
        val b = body(lastWeightKg) ?: return null
        val t = weightTrend(lastWeightKg)?.trend ?: return null
        return Expenditure.factor(t, Goals.bmr(b), formulaFactor(lastWeightKg))
    }

    /** The trend is there but would raise the target, so it is not used. */
    fun trendHeld(lastWeightKg: Double?): Boolean =
        prefs.activityFromWeight && weightTrend(lastWeightKg)?.trend != null && trendFactor(lastWeightKg) == null

    /**
     * Pulsar multiplier when it is below the manual level. Above it Pulsar is not trusted: heart
     * rate formulas tend to overstate walking, and a higher target eats the deficit. Walks above
     * the manual level then add to the deficit.
     */
    fun pulsarFactor(lastWeightKg: Double?): Double? = calibration(lastWeightKg)?.factor?.takeIf { it < prefs.activity.factor }

    /** Multiplier without the weight trend: Pulsar (only to lower it) or the manual level. */
    fun formulaFactor(lastWeightKg: Double?): Double = pulsarFactor(lastWeightKg) ?: prefs.activity.factor

    /** Target from the profile and the latest weight; null - the profile is incomplete. */
    fun target(lastWeightKg: Double?): Target? {
        val body = body(lastWeightKg) ?: return null
        val factor = trendFactor(lastWeightKg) ?: formulaFactor(lastWeightKg)
        val t = Goals.target(body, factor, prefs.pace, prefs.goalKg.takeIf { it > 0 }?.toDouble())
        return if (prefs.customKcal > 0) t.copy(kcal = prefs.customKcal) else t
    }

    fun openSettings(page: SettingsPage) {
        overlay = null
        settingsPage = page
        tabRequest = 2
    }

    fun openConsole(url: String) {
        runCatching { CustomTabsIntent.Builder().setShowTitle(true).build().launchUrl(this, Uri.parse(url)) }
    }

    fun closeOverlay() {
        work?.cancel()
        overlay = when (val o = overlay) {
            null, is Overlay.Queued, Overlay.TransferSend, is Overlay.TransferReceive -> null
            Overlay.AddMenu -> if (libraryMode) Overlay.Library else null
            Overlay.Library -> null
            is Overlay.DishEdit -> Overlay.Library
            // A queued answer stays on Today until it is saved or deleted.
            is Overlay.Review -> if (o.editing != null || o.pendingId != null) null else Overlay.AddMenu
            is Overlay.Busy -> o.back ?: Overlay.AddMenu
            is Overlay.Failed -> o.back ?: Overlay.AddMenu
            else -> Overlay.AddMenu
        }
    }

    /** "My dishes" from the add menu or the settings tile. */
    fun openLibrary() {
        libraryMode = true
        overlay = Overlay.Library
    }

    /** New thumbnail of a library dish: from the camera or the gallery, the typed form is kept. */
    fun takeDishPhoto(edit: Overlay.DishEdit, camera: Boolean) {
        photoFor = edit
        if (camera) takePhoto() else pickFromGallery()
    }

    fun takePhoto(hint: String = "") {
        pendingHint = hint
        val dir = File(cacheDir, "photos").apply { mkdirs() }
        val uri = FileProvider.getUriForFile(this, "$packageName.files", File(dir, "shot.jpg"))
        shotUri = uri
        takePicture.launch(uri)
    }

    fun pickFromGallery() {
        pendingHint = ""
        pickPhoto.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
    }

    private fun loadPhoto(uri: Uri) {
        val dishEdit = photoFor
        photoFor = null
        overlay = Overlay.Busy(R.string.busy_photo, dishEdit)
        work = lifecycleScope.launch {
            val jpeg = runCatching { withContext(Dispatchers.IO) { Photo.prepare(this@MainActivity, uri) } }.getOrNull()
            // The camera shot is no longer needed: only what went into the diary stays on the phone.
            withContext(Dispatchers.IO) { File(cacheDir, "photos/shot.jpg").delete() }
            if (dishEdit != null) {
                val thumb = jpeg?.let { withContext(Dispatchers.Default) { Photo.thumb(it) } }
                if (thumb != null) FoodDb.get(this@MainActivity).dao().putDishPhoto(com.calorie.app.data.DishPhoto(dishEdit.id, thumb))
                overlay = dishEdit
                return@launch
            }
            overlay = if (jpeg != null) Overlay.PhotoHint(jpeg, pendingHint) else Overlay.Failed(null, getString(R.string.photo_unreadable))
        }
    }

    /** The model answers in the app language, named in English (unambiguous for the model). */
    private fun aiLanguage(): String = Locale.getDefault().getDisplayLanguage(Locale.ENGLISH).ifEmpty { "English" }

    fun recognizePhoto(jpeg: ByteArray, hint: String, useCache: Boolean = true) {
        val h = hint.trim()
        val lang = aiLanguage()
        val req = AiRequest(Source.PHOTO, h, lang, jpeg, Keys.photo(jpeg, h.ifEmpty { null }, lang), useCache)
        runAi(req, Overlay.PhotoHint(jpeg, hint)) { recognizePhoto(jpeg, hint, useCache = false) }
    }

    fun recognizeText(text: String, useCache: Boolean = true) {
        val lang = aiLanguage()
        val req = AiRequest(Source.TEXT, text.trim(), lang, null, Keys.description(text, lang), useCache)
        runAi(req, Overlay.TextInput(text)) { recognizeText(text, useCache = false) }
    }

    /**
     * Recognition request with a cache: the same photo or the same description with the same hint
     * is answered from the database for free. A temporary failure puts the request into the
     * retry queue instead of an error screen. back - the input screen with what was entered;
     * askAgain - the same request bypassing the cache.
     */
    private fun runAi(req: AiRequest, back: Overlay, askAgain: () -> Unit) {
        val keys = AiKeys.load(this)
        // Named by the chosen recognizer: a fallback, if one is needed, is shown on the review.
        overlay = Overlay.Busy(R.string.busy_ai, back, prefs.recognizer.label)
        work = lifecycleScope.launch {
            try {
                if (!keys.any && (!req.useCache || FoodDb.get(this@MainActivity).dao().aiCached(req.cacheKey) == null)) {
                    overlay = Overlay.Failed(AiFailure.BAD_KEY, null, back, by = prefs.recognizer)
                    return@launch
                }
                // No key but a cached answer: ask() returns it without a request.
                val a = AiQueue.ask(this@MainActivity, keys, req)
                val fallbackNote = a.by?.let { by ->
                    a.skipped.firstOrNull()?.let { s -> fallbackNote(by, s.by, (s.error as? AiException)?.failure) }
                }
                overlay = if (a.result.items.isEmpty()) {
                    Overlay.Failed(null, a.result.note ?: getString(R.string.ai_nothing), back)
                } else {
                    Overlay.Review(
                        a.result.items.map { ReviewItem(it.draft, it.confidence) }, req.source, a.result.note, req.jpeg,
                        fromCache = a.fromCache, askAgain = askAgain,
                        // A label of a product scanned and not found: one item is that product.
                        barcode = scanCode?.takeIf { a.result.items.size == 1 },
                        fallbackNote = fallbackNote,
                    )
                }
            } catch (e: AiException) {
                if (e.failure == AiFailure.BAD_KEY) e.by?.let { prefs.setKeyStatus(it.provider, Prefs.KEY_BAD) }
                overlay = if (e.failure.retryable) {
                    Overlay.Queued(AiQueue.enqueue(this@MainActivity, req, day, defaultMeal().key, e.failure, e.message))
                } else {
                    val retry = if (e.failure == AiFailure.BAD_ANSWER) ({ runAi(req, back, askAgain) }) else null
                    Overlay.Failed(e.failure, e.message, back, retry, e.by ?: prefs.recognizer)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                overlay = Overlay.Failed(null, e.message ?: e.javaClass.simpleName, back)
            }
        }
    }

    /** Opens the answer of a queued request on the review screen. */
    /** Why another recognizer answered, in words for the review. */
    private fun fallbackNote(by: Recognizer, from: Recognizer, why: AiFailure?): String = getString(
        when (why) {
            AiFailure.QUOTA_DAY -> R.string.answered_by_quota
            AiFailure.OVERLOADED -> R.string.answered_by_busy
            else -> R.string.answered_by_fallback
        },
        by.label, from.label,
    )

    fun openPendingReview(p: Pending) {
        val json = p.json ?: return
        work = lifecycleScope.launch {
            val result = runCatching { AiParser.parse(json) }.getOrNull()
            if (result == null || result.items.isEmpty()) {
                FoodDb.get(this@MainActivity).dao().pendingFailed(p.id, AiFailure.BAD_ANSWER.name, null)
                overlay = Overlay.Queued(p.id)
                return@launch
            }
            overlay = Overlay.Review(
                result.items.map { ReviewItem(it.draft, it.confidence) }, Source.byKey(p.source), result.note,
                AiQueue.jpeg(this@MainActivity, p), pendingId = p.id, day = p.day, meal = Meal.byKey(p.meal),
                fallbackNote = Fallback.decode(p.detail)?.let { fallbackNote(it.by, it.from, AiFailure.byName(it.why)) },
            )
        }
    }

    private fun scanner() = GmsBarcodeScanning.getClient(
        this,
        GmsBarcodeScannerOptions.Builder()
            .setBarcodeFormats(Barcode.FORMAT_EAN_13, Barcode.FORMAT_EAN_8, Barcode.FORMAT_UPC_A, Barcode.FORMAT_UPC_E)
            .enableAutoZoom()
            .build(),
    )

    fun scanBarcode() {
        scanner().startScan()
            .addOnSuccessListener { b -> b.rawValue?.let(::lookupBarcode) }
            .addOnFailureListener { e -> overlay = Overlay.Failed(null, getString(R.string.scan_failed, e.message ?: "")) }
    }

    /** Scan only to fill a field: a failure is a toast, so the form being edited stays. */
    fun scanInto(onCode: (String) -> Unit) {
        scanner().startScan()
            .addOnSuccessListener { b -> b.rawValue?.let(onCode) }
            .addOnFailureListener { e -> Toast.makeText(this, getString(R.string.scan_failed, e.message ?: ""), Toast.LENGTH_LONG).show() }
    }

    private fun lookupBarcode(code: String) {
        scanCode = code
        overlay = Overlay.Busy(R.string.busy_barcode)
        work = lifecycleScope.launch {
            try {
                // Own library first: products missing from Open Food Facts are prepared there from a label.
                FoodDb.get(this@MainActivity).dao().dishByBarcode(code)?.let { d ->
                    overlay = Overlay.Review(listOf(ReviewItem(d.toDraft())), Source.BARCODE, barcode = code)
                    return@launch
                }
                val p = OffApi.find(this@MainActivity, code)
                overlay = if (p == null) {
                    Overlay.NotFound(code)
                } else {
                    val name = listOfNotNull(p.name, p.brand?.takeIf { !p.name.contains(it, ignoreCase = true) }).joinToString(", ")
                    Overlay.Review(listOf(ReviewItem(FoodDraft(name, p.servingG ?: 100.0, p.per100), cookKind = p.cookKind)), Source.BARCODE, barcode = code)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                overlay = Overlay.Failed(AiFailure.NETWORK, e.message)
            }
        }
    }

    fun defaultMeal(): Meal = Meal.byHour(LocalTime.now().hour)

    /** What 100 g as sold of [name] probably weigh cooked; kcalAsSold - per 100 g before cooking. */
    fun guessCooked(name: String, kcalAsSold: Double, kind: CookKind? = null): CookedValue? =
        CookedGuess.guess(name, kcalAsSold, kind, prefs.cookedMine)

    /** A saved number becomes the next guess for this dish and, if not the table one, for its kind. */
    fun rememberCooked(name: String, kcalAsSold: Double, kind: CookKind?, cooked: Double) {
        prefs.cookedMine = CookedGuess.remember(prefs.cookedMine, name, kcalAsSold, kind, cooked)
    }

    fun rememberCooked(items: List<ReviewItem>) = items.forEach { i ->
        if (i.raw != null && i.cooked != null) rememberCooked(i.draft.name, i.raw.kcal, i.cookKind, i.cooked)
    }

    /** Thumbnail and barcode a review gives its dishes; the barcode only to a single product. */
    private suspend fun extra(items: List<FoodDraft>, jpeg: ByteArray?, barcode: String?): DishExtra =
        DishExtra(jpeg?.let { withContext(Dispatchers.Default) { Photo.thumb(it) } }, barcode?.takeIf { items.size == 1 })

    fun save(
        items: List<FoodDraft>, meal: Meal, source: Source, editing: Entry?, day: Long = this.day, pendingId: Long? = null,
        jpeg: ByteArray? = null, barcode: String? = null,
    ) {
        val dao = FoodDb.get(this).dao()
        val now = System.currentTimeMillis()
        lifecycleScope.launch {
            dao.rememberDishes(items, now, extra(items, jpeg, barcode))
            if (editing != null) {
                val d = items.first()
                val t = d.total
                dao.update(editing.copy(meal = meal.key, name = d.name, grams = d.grams, kcal = t.kcal, protein = t.protein, fat = t.fat, carbs = t.carbs))
            } else {
                dao.insert(
                    items.mapIndexed { i, d ->
                        val t = d.total
                        Entry(0, now + i, day, meal.key, d.name, d.grams, t.kcal, t.protein, t.fat, t.carbs, source.key)
                    }
                )
            }
            // After the insert: if the app dies in between, a duplicate is better than a lost meal.
            if (pendingId != null) AiQueue.delete(this@MainActivity, pendingId)
        }
        overlay = null
    }

    /** Save to "My dishes" without eating: a label prepared in advance. */
    fun saveToLibrary(items: List<FoodDraft>, jpeg: ByteArray?, barcode: String?, pendingId: Long?) {
        val dao = FoodDb.get(this).dao()
        val now = System.currentTimeMillis()
        lifecycleScope.launch {
            dao.prepareDishes(items, now, extra(items, jpeg, barcode))
            if (pendingId != null) AiQueue.delete(this@MainActivity, pendingId)
        }
        openLibrary()
    }

    fun delete(e: Entry) {
        lifecycleScope.launch { FoodDb.get(this@MainActivity).dao().delete(e) }
        overlay = null
    }
}

/** Input of the weight trend: kcal per full day of the window and the weight log. */
data class TrendData(val today: Long, val intake: Map<Long, Double>, val weights: List<WeightMark>)
