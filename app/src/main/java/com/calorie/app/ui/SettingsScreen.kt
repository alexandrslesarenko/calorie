package com.calorie.app.ui

import android.app.LocaleManager
import android.os.Build
import android.os.LocaleList
import androidx.activity.compose.BackHandler
import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.outlined.Info
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.PressInteraction
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.DisplayMode
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.SelectableDates
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.material3.RadioButton
import androidx.compose.ui.semantics.Role
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.calorie.app.R
import com.calorie.app.ai.AiException
import com.calorie.app.ai.AiFailure
import com.calorie.app.ai.FoodRecognizer
import com.calorie.app.data.AiKeys
import com.calorie.app.data.ApiKeyStore
import com.calorie.app.logic.Provider
import com.calorie.app.logic.Recognizer
import com.calorie.app.data.BackupStore
import com.calorie.app.data.Meal
import com.calorie.app.logic.BackupData
import com.calorie.app.logic.BackupError
import com.calorie.app.logic.BackupException
import com.calorie.app.data.FoodDb
import com.calorie.app.data.Prefs
import com.calorie.app.data.ActivityData
import com.calorie.app.data.HcStatus
import com.calorie.app.data.PulsarStatus
import com.calorie.app.logic.ActivitySource
import com.calorie.app.logic.Burn
import com.calorie.app.logic.Calibration
import com.calorie.app.logic.Expenditure
import com.calorie.app.logic.TrendShort
import kotlin.math.roundToInt
import com.calorie.app.data.WeightMark
import com.calorie.app.logic.Activity
import com.calorie.app.logic.Goals
import com.calorie.app.logic.Pace
import com.calorie.app.logic.Pricing
import com.calorie.app.logic.Sex
import com.calorie.app.logic.gramsText
import com.calorie.app.logic.shortText
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.util.Date
import java.util.Locale

private const val LANGUAGE_EN = "Language"

/**
 * App languages: tag and native name. Native names are not translated - one's own language
 * must be easy to find whatever language the app is open in.
 */
private val APP_LANGUAGES = listOf(
    "en" to "English", "ru" to "Русский", "de" to "Deutsch", "fr" to "Français",
    "es" to "Español", "it" to "Italiano", "ja" to "日本語", "ko" to "한국어", "zh-CN" to "简体中文",
)

/** Settings pages in tile order: who I am -> what I want -> how to recognize -> how it looks -> my data. */
enum class SettingsPage(@StringRes val title: Int, @DrawableRes val icon: Int, val color: Color) {
    PROFILE(R.string.profile_title, R.drawable.ic_set_person, Color(0xFF26A69A)),
    GOAL(R.string.goal_title, R.drawable.ic_set_flag, Color(0xFF3BA55C)),
    CLAUDE(R.string.recognizer_title, R.drawable.ic_set_key, Color(0xFFD97757)),
    THEME(R.string.theme_title, R.drawable.ic_set_palette, Color(0xFF00A5B8)),
    LANGUAGE(R.string.lang_title, R.drawable.ic_set_language, Color(0xFF5C6BC0)),
    /** Not a page: the tile opens the "My dishes" screen. */
    DISHES(R.string.my_dishes, R.drawable.ic_set_dish, Color(0xFFE0A030)),
    DATA(R.string.data_title, R.drawable.ic_set_data, Color(0xFF8D6E63)),
}

/** Not null - the card is open as a separate page with a back button. */
private val LocalSettingsBack = compositionLocalOf<(() -> Unit)?> { null }

@Composable
fun SettingsScreen(a: MainActivity) {
    val page = a.settingsPage
    if (page == null) {
        SettingsGrid(a)
        return
    }
    BackHandler { a.settingsPage = null }
    CompositionLocalProvider(LocalSettingsBack provides { a.settingsPage = null }) {
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            when (page) {
                SettingsPage.PROFILE -> ProfileSettings(a)
                SettingsPage.GOAL -> GoalSettings(a)
                SettingsPage.CLAUDE -> ClaudeSettings(a)
                SettingsPage.THEME -> ThemeSettings(a)
                SettingsPage.LANGUAGE -> LanguageSettings()
                SettingsPage.DATA -> DataSettings(a)
                SettingsPage.DISHES -> {}
            }
        }
    }
}

@Composable
private fun SettingsGrid(a: MainActivity) {
    val ctx = LocalContext.current
    val lastWeight by remember { FoodDb.get(ctx).dao().lastWeight() }.collectAsState(null)
    val entryCount by remember { FoodDb.get(ctx).dao().entryCount() }.collectAsState(0)
    val dishCount by remember { FoodDb.get(ctx).dao().dishCount() }.collectAsState(0)
    Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        // The per-app language setting exists only since Android 13.
        val pages = SettingsPage.entries.filter { it != SettingsPage.LANGUAGE || Build.VERSION.SDK_INT >= 33 }
        pages.chunked(2).forEach { pair ->
            Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                pair.forEach { p -> SettingsTile(a, p, tileStatus(a, p, lastWeight?.kg, entryCount, dishCount), Modifier.weight(1f).fillMaxHeight()) }
                if (pair.size == 1) Spacer(Modifier.weight(1f))
            }
        }
    }
}

@Composable
private fun SettingsTile(a: MainActivity, p: SettingsPage, status: String, modifier: Modifier) {
    Card(onClick = { if (p == SettingsPage.DISHES) a.openLibrary() else a.settingsPage = p }, modifier = modifier) {
        Box {
            // In the top right corner of the tile: something inside needs a tap.
            if ((p == SettingsPage.PROFILE && a.activityNeedsAccess) || (p == SettingsPage.DATA && a.exportNeedsAccess)) Box(Modifier.align(Alignment.TopEnd).padding(8.dp)) { AlertDot() }
            Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Box(Modifier.size(32.dp).background(p.color.copy(alpha = 0.18f), CircleShape), contentAlignment = Alignment.Center) {
                        Icon(painterResource(p.icon), null, tint = p.color, modifier = Modifier.size(20.dp))
                    }
                    CompositionLocalProvider(LocalTextStyle provides MaterialTheme.typography.titleSmall) {
                        TileTitle(if (p == SettingsPage.LANGUAGE) LANGUAGE_EN else stringResource(p.title), Modifier.weight(1f))
                    }
                }
                Text(status, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2)
            }
        }
    }
}

/** Short tile status: the key value, so the page need not be opened just to see it. */
@Composable
private fun tileStatus(a: MainActivity, p: SettingsPage, weight: Double?, entryCount: Int, dishCount: Int): String = when (p) {
    SettingsPage.PROFILE -> {
        val prefs = a.prefs
        if (prefs.sex == null || prefs.birthDate == null || prefs.heightCm == 0 || weight == null) stringResource(R.string.tile_profile_empty)
        else stringResource(R.string.tile_profile, Goals.age(prefs.birthDate!!), prefs.heightCm, weight.gramsText())
    }
    SettingsPage.GOAL -> a.target(weight)?.let { stringResource(R.string.tile_goal, it.kcal) } ?: stringResource(R.string.tile_goal_empty)
    SettingsPage.CLAUDE -> when {
        !a.hasKey -> stringResource(R.string.tile_claude_none)
        a.prefs.keyStatus(a.prefs.recognizer.provider) == Prefs.KEY_BAD -> stringResource(R.string.tile_claude_bad)
        else -> a.prefs.recognizer.label
    }
    SettingsPage.THEME -> stringResource(themeLabel(a.themeMode))
    SettingsPage.LANGUAGE -> APP_LANGUAGES.firstOrNull { it.first == currentAppLanguage() }?.second ?: systemLanguageLabel()
    SettingsPage.DATA -> stringResource(R.string.tile_data, entryCount)
    SettingsPage.DISHES -> stringResource(R.string.tile_dishes, dishCount)
}

private fun themeLabel(mode: String) = when (mode) {
    Prefs.THEME_LIGHT -> R.string.theme_light
    Prefs.THEME_DARK -> R.string.theme_dark
    else -> R.string.theme_system
}

/**
 * Settings card. text - short status, always visible; help - explanation, hidden
 * and expanded by the icon next to the title, so it takes no space.
 */
@Composable
fun SettingsCard(
    title: String,
    text: String? = null,
    help: String? = null,
    /** A further card on the same page: smaller title, no back arrow. */
    secondary: Boolean = false,
    actions: @Composable () -> Unit,
) {
    var showHelp by rememberSaveable(title) { mutableStateOf(false) }
    val back = LocalSettingsBack.current.takeUnless { secondary }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (back != null) IconButton(onClick = back) { Icon(Icons.AutoMirrored.Filled.ArrowBack, stringResource(R.string.back)) }
            Text(
                title,
                style = if (secondary) MaterialTheme.typography.titleMedium else MaterialTheme.typography.titleLarge,
                modifier = Modifier.weight(1f).padding(start = if (secondary) 4.dp else 0.dp),
            )
            if (help != null) {
                IconButton(onClick = { showHelp = !showHelp }, modifier = Modifier.size(32.dp)) {
                    Icon(
                        if (showHelp) Icons.Filled.Info else Icons.Outlined.Info,
                        stringResource(R.string.help_toggle),
                        tint = if (showHelp) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
        Card(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (text != null) Text(text, style = MaterialTheme.typography.bodyMedium)
                if (help != null && showHelp) {
                    Text(help, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                actions()
            }
        }
    }
}

/**
 * Outlined button with narrower side padding: three standard buttons do not fit in a
 * 360 dp wide card at font scale 1.15 even with the smallest FitRow labels.
 */
@Composable
private fun CompactButton(onClick: () -> Unit, enabled: Boolean = true, content: @Composable () -> Unit) {
    OutlinedButton(onClick = onClick, enabled = enabled, contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp)) { content() }
}

@Composable
private fun AboutLine(label: String, value: String) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(label, Modifier.weight(1f).padding(end = 8.dp), color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(value, style = MaterialTheme.typography.titleMedium)
    }
}

@Composable
private fun NumberField(label: String, value: String, onChange: (String) -> Unit, decimal: Boolean, modifier: Modifier = Modifier) {
    OutlinedTextField(
        value, onChange, modifier = modifier, singleLine = true,
        label = { Text(label, maxLines = 1) },
        keyboardOptions = KeyboardOptions(keyboardType = if (decimal) KeyboardType.Decimal else KeyboardType.Number),
    )
}

/** Birth date: a read-only field that opens a date picker; typing is the default mode there. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun BirthDateField(value: LocalDate?, onChange: (LocalDate) -> Unit, modifier: Modifier = Modifier) {
    var open by remember { mutableStateOf(false) }
    // A read-only text field consumes clicks, so the press is taken from its interaction source.
    val interaction = remember { MutableInteractionSource() }
    LaunchedEffect(interaction) {
        interaction.interactions.collect { if (it is PressInteraction.Release) open = true }
    }
    OutlinedTextField(
        value?.format(DateTimeFormatter.ofLocalizedDate(FormatStyle.SHORT)) ?: "", {}, modifier = modifier,
        readOnly = true, singleLine = true, interactionSource = interaction,
        label = { Text(stringResource(R.string.birth_date), maxLines = 1) },
    )
    if (!open) return
    val latest = LocalDate.now().minusYears(14)
    // The picker works in UTC midnights; any other zone shifts the day. floorDiv - dates before 1970 are negative.
    val state = rememberDatePickerState(
        initialSelectedDateMillis = value?.let { it.toEpochDay() * DAY_MS },
        initialDisplayedMonthMillis = (value ?: latest.minusYears(16)).toEpochDay() * DAY_MS,
        yearRange = 1920..latest.year,
        initialDisplayMode = DisplayMode.Input,
        selectableDates = object : SelectableDates {
            override fun isSelectableDate(utcTimeMillis: Long) = Math.floorDiv(utcTimeMillis, DAY_MS) <= latest.toEpochDay()
            override fun isSelectableYear(year: Int) = year <= latest.year
        },
    )
    DatePickerDialog(
        onDismissRequest = { open = false },
        confirmButton = {
            TextButton(enabled = state.selectedDateMillis != null, onClick = {
                state.selectedDateMillis?.let { onChange(LocalDate.ofEpochDay(Math.floorDiv(it, DAY_MS))) }
                open = false
            }) { Text(stringResource(R.string.done)) }
        },
        dismissButton = { TextButton(onClick = { open = false }) { Text(stringResource(R.string.cancel)) } },
    ) { DatePicker(state) }
}

private const val DAY_MS = 86_400_000L

@Composable
private fun activityLabel(x: Activity) = stringResource(
    when (x) {
        Activity.SEDENTARY -> R.string.activity_sedentary
        Activity.LIGHT -> R.string.activity_light
        Activity.MODERATE -> R.string.activity_moderate
        Activity.HIGH -> R.string.activity_high
    }
)

@Composable
private fun activityDesc(x: Activity) = stringResource(
    when (x) {
        Activity.SEDENTARY -> R.string.activity_sedentary_desc
        Activity.LIGHT -> R.string.activity_light_desc
        Activity.MODERATE -> R.string.activity_moderate_desc
        Activity.HIGH -> R.string.activity_high_desc
    }
)

@Composable
private fun ProfileSettings(a: MainActivity) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val prefs = a.prefs
    val lastWeight by remember { FoodDb.get(ctx).dao().lastWeight() }.collectAsState(null)
    // Fields are easy to touch while scrolling, so by default the data is only shown.
    var editing by remember { mutableStateOf(prefs.sex == null) }
    var sex by remember { mutableStateOf(prefs.sex) }
    // An old profile with only the year starts empty: a made-up July 1 must not be saved as a real date.
    var birth by remember { mutableStateOf(prefs.birthDate.takeIf { !prefs.birthYearOnly }) }
    var height by remember { mutableStateOf(prefs.heightCm.takeIf { it > 0 }?.toString() ?: "") }
    var weight by remember(lastWeight) { mutableStateOf(lastWeight?.kg?.gramsText() ?: "") }
    var activity by remember { mutableStateOf(prefs.activity) }
    val h = height.toIntOrNull()?.takeIf { it in 120..230 }
    val w = parseNumber(weight)?.takeIf { it in 30.0..300.0 }

    SettingsCard(
        stringResource(R.string.profile_title),
        help = stringResource(R.string.profile_help) + "\n\n" + stringResource(R.string.weight_trend_help) +
            "\n\n" + stringResource(R.string.activity_source_help),
    ) {
        if (!editing) {
            AboutLine(stringResource(R.string.sex), sex?.let { stringResource(if (it == Sex.MALE) R.string.sex_male else R.string.sex_female) } ?: "--")
            AboutLine(stringResource(R.string.birth_date), prefs.birthDate?.let { d ->
                val shown = if (prefs.birthYearOnly) d.year.toString() else d.format(DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM))
                "$shown (${Goals.age(d)})"
            } ?: "--")
            AboutLine(stringResource(R.string.height), prefs.heightCm.takeIf { it > 0 }?.let { stringResource(R.string.height_value, it) } ?: "--")
            AboutLine(stringResource(R.string.weight_title), lastWeight?.let { stringResource(R.string.kg_value, it.kg.gramsText()) } ?: "--")
            val byPulsar = remember(lastWeight, a.profileVersion, a.activityData) { a.pulsarFactor(lastWeight?.kg) != null }
            val byWeight = remember(lastWeight, a.profileVersion, a.trendData) { a.trendFactor(lastWeight?.kg) != null }
            AboutLine(
                stringResource(R.string.activity),
                when {
                    byWeight -> stringResource(R.string.activity_by_weight)
                    byPulsar -> stringResource(R.string.activity_by_pulsar, a.activityData.name)
                    else -> activityLabel(prefs.activity)
                },
            )
            OutlinedButton(onClick = { editing = true }) { Text(stringResource(R.string.edit)) }
            WeightTrendBlock(a, lastWeight?.kg)
            PulsarBlock(a, lastWeight?.kg)
            return@SettingsCard
        }
        Text(stringResource(R.string.sex), style = MaterialTheme.typography.titleSmall)
        FitRow { style ->
            listOf(Sex.FEMALE to R.string.sex_female, Sex.MALE to R.string.sex_male).forEach { (s, label) ->
                FilterChip(selected = sex == s, onClick = { sex = s }, label = { Text(stringResource(label), maxLines = 1, style = style) })
            }
        }
        // Two per row: three fields in a row cut their labels at 360 dp.
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            BirthDateField(birth, { birth = it }, Modifier.weight(1f))
            NumberField(stringResource(R.string.height_cm), height, { height = it }, false, Modifier.weight(1f))
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            NumberField(stringResource(R.string.weight_kg), weight, { weight = it }, true, Modifier.weight(1f))
            Spacer(Modifier.weight(1f))
        }
        Text(stringResource(R.string.activity), style = MaterialTheme.typography.titleSmall)
        // A list with descriptions, not chips: four chips do not fit in a row, and the
        // description is what tells the levels apart.
        Column(Modifier.selectableGroup()) {
            Activity.entries.forEach { x ->
                Row(
                    Modifier.fillMaxWidth()
                        .selectable(selected = activity == x, onClick = { activity = x }, role = Role.RadioButton)
                        .padding(vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    RadioButton(selected = activity == x, onClick = null)
                    Column(Modifier.padding(start = 12.dp)) {
                        Text(activityLabel(x), style = MaterialTheme.typography.bodyLarge)
                        Text(activityDesc(x), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
        }
        OutlinedButton(enabled = sex != null && birth != null && h != null && w != null, onClick = {
            prefs.sex = sex
            prefs.birthDate = birth
            prefs.heightCm = h!!
            prefs.activity = activity
            // Weight from the profile is today's weight log entry: the target uses the latest weight.
            if (lastWeight?.kg != w) {
                val today = LocalDate.now().toEpochDay()
                scope.launch { FoodDb.get(ctx).dao().putWeight(WeightMark(today, w!!)) }
            }
            a.profileVersion++
            editing = false
            // First fill: go straight on to the goal instead of silently using the default pace.
            if (!prefs.goalSeen) a.settingsPage = SettingsPage.GOAL
        }) { Text(stringResource(R.string.done)) }
    }
}

/**
 * Activity from walks and workouts: the switch, the source (Pulsar, Health Connect or automatic)
 * with its state, and what it gives now. When no source works or there are too few days, the
 * manual level stays in force and the text says why.
 */
@Composable
private fun PulsarBlock(a: MainActivity, weightKg: Double?) {
    val prefs = a.prefs
    val data = a.activityData
    var on by remember { mutableStateOf(prefs.activityFromPulsar) }
    var source by remember { mutableStateOf(prefs.activitySource) }
    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(stringResource(if (on) R.string.activity_pulsar_on else R.string.activity_pulsar_off), Modifier.weight(1f))
        Switch(checked = on, onCheckedChange = {
            on = it
            prefs.activityFromPulsar = it
            a.profileVersion++
        })
    }
    if (!on) return
    Text(stringResource(R.string.activity_source), style = MaterialTheme.typography.titleSmall)
    FitRow { style ->
        listOf(
            ActivitySource.AUTO to stringResource(R.string.source_auto),
            ActivitySource.PULSAR to ActivityData.PULSAR_NAME,
            ActivitySource.HEALTH_CONNECT to ActivityData.HC_NAME,
        ).forEach { (s, label) ->
            FilterChip(selected = source == s, onClick = {
                source = s
                prefs.activitySource = s
                a.reloadActivity(force = true)
                a.profileVersion++
            }, label = { Text(label, maxLines = 1, style = style) })
        }
    }
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    @Composable
    fun note(text: String) = Text(text, style = MaterialTheme.typography.bodySmall, color = muted)
    // Only the state of the sources in use; in the automatic mode a missing one is just a note.
    if (source != ActivitySource.HEALTH_CONNECT) when (data.pulsar.status) {
        PulsarStatus.NOT_INSTALLED -> note(stringResource(R.string.pulsar_not_installed))
        PulsarStatus.NO_ACCESS -> note(stringResource(R.string.pulsar_no_access))
        PulsarStatus.OK -> {}
    }
    // Health Connect is the only way to get activity when it is chosen, or in auto without Pulsar.
    val hcOnly = source == ActivitySource.HEALTH_CONNECT || data.pulsar.status != PulsarStatus.OK
    if (source != ActivitySource.PULSAR) HealthConnectState(a, data, strong = hcOnly)
    val text = when {
        !data.usable -> stringResource(R.string.activity_no_source)
        else -> pulsarText(a, weightKg) ?: stringResource(R.string.pulsar_few_days, Burn.MIN_DAYS)
    }
    note(text)
}

/** Orange, not the theme color: the blue one was easy to pass by (user, 2026-11-02). */
@Composable
private fun AllowHealthConnect(a: MainActivity) =
    Button(
        onClick = { a.requestHealthConnect() },
        colors = ButtonDefaults.buttonColors(containerColor = CalColors.Warn, contentColor = Color.White),
    ) { Text(stringResource(R.string.hc_allow)) }

/**
 * Health Connect: what is missing and the button that fixes it. strong - it is the only source
 * left, so a missing access breaks the activity (a filled button); next to a working Pulsar it
 * is optional.
 */
@Composable
private fun HealthConnectState(a: MainActivity, data: ActivityData, strong: Boolean) {
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    @Composable
    fun action(label: Int, onClick: () -> Unit) =
        if (strong) Button(onClick = onClick) { Text(stringResource(label)) }
        else OutlinedButton(onClick = onClick) { Text(stringResource(label)) }
    when (data.hc.status) {
        HcStatus.UNAVAILABLE -> Text(stringResource(R.string.hc_unavailable), style = MaterialTheme.typography.bodySmall, color = muted)
        HcStatus.NEEDS_INSTALL -> {
            Text(stringResource(R.string.hc_install), style = MaterialTheme.typography.bodySmall, color = muted)
            action(R.string.hc_install_button) { a.installHealthConnect() }
        }
        HcStatus.NO_ACCESS -> {
            Text(stringResource(R.string.hc_no_access), style = MaterialTheme.typography.bodySmall, color = muted)
            FitRow { _ ->
                AllowHealthConnect(a)
                OutlinedButton(onClick = { a.openHealthConnect() }) { Text(ActivityData.HC_NAME) }
            }
        }
        HcStatus.OK -> {
            val zone = remember { ZoneId.systemDefault() }
            val days = remember(data) { data.hc.minutes.mapTo(HashSet()) { Burn.day(it.minute, zone) }.size }
            val parts = listOfNotNull(
                stringResource(R.string.hc_ok, days),
                if (data.hc.history) null else stringResource(R.string.hc_no_history),
                if (data.hc.calories) null else stringResource(R.string.hc_no_calories),
            )
            Text(parts.joinToString(" "), style = MaterialTheme.typography.bodySmall, color = muted)
            // Access given before kcal were asked for, or kcal refused: workouts without pulse are lost.
            if (!data.hc.calories) AllowHealthConnect(a)
        }
    }
}

/**
 * Expenditure from the weight trend: the switch, and either the estimate next to the formula's
 * or what is missing for it.
 */
@Composable
private fun WeightTrendBlock(a: MainActivity, weightKg: Double?) {
    val prefs = a.prefs
    var on by remember { mutableStateOf(prefs.activityFromWeight) }
    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(stringResource(if (on) R.string.weight_trend_on else R.string.weight_trend_off), Modifier.weight(1f))
        Switch(checked = on, onCheckedChange = {
            on = it
            prefs.activityFromWeight = it
            a.profileVersion++
        })
    }
    weightTrendText(a, weightKg)?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
}

/** The weight trend estimate compared with the formula, or what it still needs. */
@Composable
private fun weightTrendText(a: MainActivity, weightKg: Double?): String? {
    val status = remember(weightKg, a.profileVersion, a.trendData) { a.weightTrend(weightKg) } ?: return null
    val formula = remember(weightKg, a.profileVersion, a.activityData) { a.body(weightKg)?.let { Goals.bmr(it) * a.formulaFactor(weightKg) } }
    val held = remember(weightKg, a.profileVersion, a.activityData, a.trendData) { a.trendHeld(weightKg) }
    val t = status.trend
    return when {
        t != null -> stringResource(
            R.string.weight_trend_result, t.days, t.intake.roundToInt(), String.format(Locale.US, "%+.2f", t.kgPerWeek),
            t.tdee.roundToInt(), formula?.roundToInt() ?: 0,
        ) + if (held) " " + stringResource(R.string.weight_trend_held) else ""
        status.short == TrendShort.WEIGHINS -> stringResource(R.string.weight_trend_weighins, status.have, status.need, Expenditure.WINDOW_DAYS)
        status.short == TrendShort.SPAN -> stringResource(R.string.weight_trend_span, status.have, status.need)
        else -> stringResource(R.string.weight_trend_diary, status.have, status.need)
    }
}

/** What Pulsar measured and whether it sets the target; null - too few days. */
@Composable
private fun pulsarText(a: MainActivity, weightKg: Double?): String? {
    val calib = remember(weightKg, a.profileVersion, a.activityData) { a.calibration(weightKg) } ?: return null
    val byWeight = remember(weightKg, a.profileVersion, a.trendData) { a.trendFactor(weightKg) != null }
    val note = when {
        byWeight -> stringResource(R.string.pulsar_by_weight)
        a.pulsarFactor(weightKg) == null -> stringResource(
            R.string.pulsar_capped, activityLabel(a.prefs.activity), a.prefs.activity.factor.toString(),
        )
        else -> null
    }
    return listOfNotNull(pulsarCalibratedText(calib), note).joinToString(" ")
}

@Composable
private fun pulsarCalibratedText(c: Calibration) =
    stringResource(R.string.pulsar_calibrated, c.days, c.kcalPerDay.roundToInt(), String.format(Locale.US, "%.2f", c.factor))

@Composable
private fun GoalSettings(a: MainActivity) {
    val ctx = LocalContext.current
    val prefs = a.prefs
    LaunchedEffect(Unit) {
        if (!prefs.goalSeen) {
            prefs.goalSeen = true
            a.profileVersion++
        }
    }
    val lastWeight by remember { FoodDb.get(ctx).dao().lastWeight() }.collectAsState(null)
    var goal by remember { mutableStateOf(prefs.goalKg.takeIf { it > 0 }?.toDouble()?.gramsText() ?: "") }
    var pace by remember { mutableStateOf(prefs.pace) }
    var custom by remember { mutableStateOf(prefs.customKcal > 0) }
    var customText by remember { mutableStateOf(prefs.customKcal.takeIf { it > 0 }?.toString() ?: "") }
    val t = remember(lastWeight, a.profileVersion, a.activityData, a.trendData) { a.target(lastWeight?.kg) }
    val byWeight = remember(lastWeight, a.profileVersion, a.trendData) { a.trendFactor(lastWeight?.kg) != null }
    fun changed() { a.profileVersion++ }

    SettingsCard(
        stringResource(R.string.goal_title),
        help = stringResource(R.string.goal_help) + "\n\n" + stringResource(R.string.disclaimer_full),
    ) {
        if (t == null) {
            Text(stringResource(R.string.profile_needed))
            OutlinedButton(onClick = { a.settingsPage = SettingsPage.PROFILE }) { Text(stringResource(R.string.profile_fill)) }
            return@SettingsCard
        }
        NumberField(stringResource(R.string.goal_weight), goal, { s ->
            goal = s
            val v = parseNumber(s)
            if (s.isBlank()) { prefs.goalKg = 0f; changed() }
            else if (v != null && v in 30.0..300.0) { prefs.goalKg = v.toFloat(); changed() }
        }, true, Modifier.fillMaxWidth())
        // Units are in the heading: with them the "0.75" chip no longer fits in the row.
        Text(stringResource(R.string.pace), style = MaterialTheme.typography.titleSmall)
        FitRow { style ->
            Pace.entries.forEach { p ->
                FilterChip(
                    selected = pace == p,
                    onClick = { pace = p; prefs.pace = p; changed() },
                    label = { Text(p.kgPerWeek.shortText(), maxLines = 1, style = style) },
                )
            }
        }
        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
        AboutLine(stringResource(R.string.norm), stringResource(R.string.kcal_n, t.kcal.toString()))
        limitText(t)?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = CalColors.Warn) }
        Text(
            stringResource(R.string.norm_details, t.bmr, t.tdee, t.proteinG),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        // Where the expenditure comes from, so a changed target is not a mystery.
        val held = remember(lastWeight, a.profileVersion, a.activityData, a.trendData) { a.trendHeld(lastWeight?.kg) }
        val source = listOfNotNull(
            if (byWeight || held) weightTrendText(a, lastWeight?.kg) else null,
            if (byWeight) null else pulsarText(a, lastWeight?.kg),
        ).joinToString(" ").ifEmpty { null }
        source?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
        if (t.kgPerWeek > 0) {
            Text(
                if (t.weeksToGoal != null) stringResource(R.string.forecast_goal, t.kgPerWeek.shortText(), t.weeksToGoal)
                else stringResource(R.string.forecast, t.kgPerWeek.shortText()),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(stringResource(if (custom) R.string.custom_on else R.string.custom_off), Modifier.weight(1f))
            Switch(checked = custom, onCheckedChange = {
                custom = it
                if (!it) { prefs.customKcal = 0; changed() }
            })
        }
        if (custom) {
            NumberField(stringResource(R.string.custom_kcal), customText, { s ->
                customText = s
                s.toIntOrNull()?.takeIf { it in 800..6000 }?.let { prefs.customKcal = it; changed() }
            }, false, Modifier.fillMaxWidth())
        }
    }
}

/** Google page where a Gemini API key is created. */
private const val GEMINI_KEYS_URL = "https://aistudio.google.com/apikey"
/** Usage and rate limits of the project; Google's own short link ai.dev/usage leads here. */
private const val GEMINI_USAGE_URL = "https://aistudio.google.com/usage"

@Composable
private fun ClaudeSettings(a: MainActivity) {
    val ctx = LocalContext.current
    // Bumped when a key is saved or removed: the recognizer choice depends on which keys exist.
    var keysTick by remember { mutableIntStateOf(0) }
    val keys = remember(keysTick) { AiKeys.load(ctx) }

    RecognizerCard(a, keys)

    // Everything of one provider together: its key, then what only it has.
    ProviderHeader("Claude", "Anthropic")
    KeyCard(a, Provider.CLAUDE) { keysTick++ }

    SettingsCard(stringResource(R.string.console_title), help = stringResource(R.string.console_help), secondary = true) {
        Text(stringResource(R.string.console_desc), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        FitRow { style ->
            CompactButton(onClick = { a.openConsole(Console.KEYS) }) { Text(stringResource(R.string.console_keys), maxLines = 1, style = style) }
            CompactButton(onClick = { a.openConsole(Console.BILLING) }) { Text(stringResource(R.string.console_billing), maxLines = 1, style = style) }
            CompactButton(onClick = { a.openConsole(Console.USAGE) }) { Text(stringResource(R.string.console_usage), maxLines = 1, style = style) }
        }
    }
    SpendCard(a, Provider.CLAUDE)

    ProviderHeader("Gemini", "Google")
    KeyCard(a, Provider.GEMINI) { keysTick++ }
    SettingsCard("Google AI Studio", help = stringResource(R.string.studio_help), secondary = true) {
        Text(stringResource(R.string.studio_desc), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        FitRow { style ->
            CompactButton(onClick = { a.openConsole(GEMINI_KEYS_URL) }) { Text(stringResource(R.string.console_keys), maxLines = 1, style = style) }
            CompactButton(onClick = { a.openConsole(GEMINI_USAGE_URL) }) { Text(stringResource(R.string.studio_usage), maxLines = 1, style = style) }
        }
    }
    // Shared: the spending card shows the cost by the tier chosen here.
    var paid by remember { mutableStateOf(a.prefs.geminiPaid) }
    TierCard(paid) { paid = it; a.prefs.geminiPaid = it }
    SpendCard(a, Provider.GEMINI, paid)
}

/** Free or paid Gemini tier: the API does not say which, so the user tells the app. */
@Composable
private fun TierCard(paid: Boolean, onChange: (Boolean) -> Unit) {
    SettingsCard(stringResource(R.string.tier_title), help = stringResource(R.string.tier_help), secondary = true) {
        FitRow { style ->
            listOf(false to R.string.tier_free, true to R.string.tier_paid).forEach { (v, label) ->
                FilterChip(
                    selected = paid == v,
                    onClick = { onChange(v) },
                    label = { Text(stringResource(label), maxLines = 1, style = style) },
                )
            }
        }
    }
}

/**
 * What the app spent with one provider. A regular key cannot read the balance or usage, so the
 * app counts it itself from the usage in answers. Gemini: today's requests against Google's
 * daily limit, and on the free tier (paid = false) what the requests would cost on the paid one.
 */
@Composable
private fun SpendCard(a: MainActivity, p: Provider, paid: Boolean = true) {
    val prefs = a.prefs
    var tick by remember { mutableIntStateOf(0) }
    val u = remember(tick) { prefs.usage(p) }
    val gemini = p == Provider.GEMINI
    val usd = Pricing.usd(u.nanoUsd)
    val since = u.since.takeIf { it > 0 }?.let { SimpleDateFormat(dayMonthPattern(), Locale.getDefault()).format(Date(it)) }
    SettingsCard(stringResource(R.string.spend_title), help = stringResource(if (gemini) R.string.spend_help_gemini else R.string.spend_help), secondary = true) {
        if (u.requests == 0) {
            Text(stringResource(R.string.spend_none), style = MaterialTheme.typography.bodyMedium)
        } else {
            AboutLine(stringResource(R.string.spend_requests, since ?: "--"), u.requests.toString())
            if (gemini) AboutLine(stringResource(R.string.spend_today_google), u.today.toString())
            AboutLine(stringResource(R.string.spend_tokens), stringResource(R.string.spend_tokens_value, u.input, u.output))
            if (gemini && !paid) {
                AboutLine(stringResource(R.string.spend_cost_free), "$0")
                AboutLine(stringResource(R.string.spend_cost_paid), "$" + String.format(Locale.US, "%.3f", usd))
            } else {
                AboutLine(stringResource(R.string.spend_cost), "$" + String.format(Locale.US, "%.3f", usd))
                AboutLine(stringResource(R.string.spend_avg), "$" + String.format(Locale.US, "%.4f", usd / u.requests))
            }
            OutlinedButton(onClick = { prefs.resetUsage(p); tick++ }) { Text(stringResource(R.string.spend_reset)) }
        }
    }
}

/** Start of one provider's group of cards; names are brands, not translated. */
@Composable
private fun ProviderHeader(name: String, company: String) {
    Column(Modifier.padding(top = 8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        HorizontalDivider()
        Text("$name ($company)", style = MaterialTheme.typography.titleLarge, color = MaterialTheme.colorScheme.primary, modifier = Modifier.padding(top = 4.dp))
    }
}

/**
 * Which recognizer is asked first. One without a key cannot be chosen; a model that answered
 * "not found" is marked with the date, the next one with a key answers in its place.
 */
@Composable
private fun RecognizerCard(a: MainActivity, keys: AiKeys) {
    // Keyed by the keys: removing one may move the choice to another recognizer.
    var chosen by remember(keys) { mutableStateOf(a.prefs.recognizer) }
    val dateFormat = remember { SimpleDateFormat(dayMonthPattern(), Locale.getDefault()) }
    SettingsCard(stringResource(R.string.recognizer_title), chosen.label, help = stringResource(R.string.recognizer_help)) {
        Recognizer.entries.forEach { r ->
            val usable = keys.has(r.provider)
            Row(verticalAlignment = Alignment.CenterVertically) {
                FilterChip(
                    selected = chosen == r,
                    enabled = usable,
                    onClick = { chosen = r; a.prefs.recognizer = r },
                    label = { Text(r.label, maxLines = 1) },
                )
                if (!usable) {
                    Text(
                        stringResource(R.string.recognizer_no_key), Modifier.padding(start = 8.dp),
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
        val gone = a.prefs.goneAt(chosen)
        if (gone > 0) {
            Text(
                stringResource(R.string.recognizer_gone, chosen.label, dateFormat.format(Date(gone))),
                style = MaterialTheme.typography.bodySmall, color = CalColors.Warn,
            )
        }
        if (chosen.provider == Provider.GEMINI) {
            Text(stringResource(if (a.prefs.geminiPaid) R.string.privacy_note_gemini_paid else R.string.privacy_note_gemini), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

/** API key of one provider: enter, check (costs nothing), replace, delete. */
@Composable
private fun KeyCard(a: MainActivity, p: Provider, onKeysChanged: () -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val prefs = a.prefs
    @Suppress("DEPRECATION")
    val clipboard = LocalClipboardManager.current
    var saved by remember { mutableStateOf(ApiKeyStore.load(ctx, p)) }
    var editing by remember { mutableStateOf(saved == null && p == Provider.CLAUDE) }
    var input by remember { mutableStateOf("") }
    var status by remember { mutableStateOf(prefs.keyStatus(p)) }
    var checking by remember { mutableStateOf(false) }
    var checkError by remember { mutableStateOf<String?>(null) }
    val claude = p == Provider.CLAUDE
    // The model the check asks about: the chosen one if it is of this provider.
    val model = prefs.recognizer.takeIf { it.provider == p } ?: Recognizer.entries.first { it.provider == p }

    fun check(key: String) {
        checking = true
        checkError = null
        scope.launch {
            try {
                withContext(Dispatchers.IO) { FoodRecognizer.create(model, key).use { it.checkKey() } }
                status = Prefs.KEY_OK
            } catch (e: AiException) {
                // No network - nothing learned about the key, keep the previous status.
                if (e.failure == AiFailure.BAD_KEY) status = Prefs.KEY_BAD
                checkError = when (e.failure) {
                    AiFailure.BAD_KEY -> ctx.getString(R.string.key_rejected)
                    AiFailure.MODEL_GONE -> ctx.getString(R.string.err_model_gone, model.label)
                    AiFailure.NETWORK -> ctx.getString(R.string.err_network)
                    else -> e.message
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                checkError = e.message
            } finally {
                prefs.setKeyStatus(p, status)
                checking = false
            }
        }
    }

    fun keysChanged() {
        val keys = AiKeys.load(ctx)
        a.hasKey = keys.any
        // The chosen recognizer lost its key: fall back to one that has a key.
        if (!keys.has(prefs.recognizer.provider)) Recognizer.order(prefs.recognizer) { keys.has(it) }.firstOrNull()?.let { prefs.recognizer = it }
        onKeysChanged()
    }

    val statusText = when {
        saved == null -> stringResource(R.string.key_none)
        checking -> stringResource(R.string.key_checking)
        status == Prefs.KEY_OK -> stringResource(R.string.key_ok, ApiKeyStore.masked(saved!!))
        status == Prefs.KEY_BAD -> stringResource(R.string.key_bad, ApiKeyStore.masked(saved!!))
        else -> stringResource(R.string.key_unchecked, ApiKeyStore.masked(saved!!))
    }
    val inputOk = if (claude) input.startsWith("sk-ant-") && input.length > 20 else input.length > 20 && input.none { it.isWhitespace() }
    SettingsCard(
        stringResource(R.string.api_key_title), statusText,
        help = stringResource(if (claude) R.string.claude_help else R.string.gemini_help), secondary = true,
    ) {
        checkError?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = CalColors.Over) }
        if (editing) {
            OutlinedTextField(
                input, { input = it.trim() },
                modifier = Modifier.fillMaxWidth(),
                singleLine = true,
                label = { Text(stringResource(R.string.key_field)) },
                placeholder = { Text(if (claude) "sk-ant-..." else "AIza...") },
                visualTransformation = PasswordVisualTransformation(),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
            )
            FitRow { style ->
                OutlinedButton(onClick = { clipboard.getText()?.text?.trim()?.let { input = it } }) {
                    Text(stringResource(R.string.paste), maxLines = 1, style = style)
                }
                if (saved != null || !claude) {
                    OutlinedButton(onClick = { editing = false; input = "" }) { Text(stringResource(R.string.cancel), maxLines = 1, style = style) }
                }
                OutlinedButton(enabled = inputOk, onClick = {
                    ApiKeyStore.save(ctx, input, p)
                    saved = input
                    status = Prefs.KEY_UNKNOWN
                    input = ""
                    editing = false
                    keysChanged()
                    check(saved!!)
                }) { Text(stringResource(R.string.key_save), maxLines = 1, style = style) }
            }
            if (claude && input.isNotEmpty() && !input.startsWith("sk-ant-")) {
                Text(stringResource(R.string.key_format), style = MaterialTheme.typography.bodySmall, color = CalColors.Warn)
            }
        } else if (saved == null) {
            // Gemini is optional: no empty field on the page until it is wanted.
            FitRow { style ->
                CompactButton(onClick = { a.openConsole(GEMINI_KEYS_URL) }) { Text(stringResource(R.string.gemini_open), maxLines = 1, style = style) }
                CompactButton(onClick = { editing = true }) { Text(stringResource(R.string.gemini_add), maxLines = 1, style = style) }
            }
        } else {
            FitRow { style ->
                CompactButton(enabled = !checking, onClick = { check(saved!!) }) { Text(stringResource(R.string.key_check), maxLines = 1, style = style) }
                CompactButton(onClick = { editing = true }) { Text(stringResource(R.string.key_replace), maxLines = 1, style = style) }
                CompactButton(onClick = {
                    ApiKeyStore.clear(ctx, p)
                    saved = null
                    status = Prefs.KEY_UNKNOWN
                    prefs.setKeyStatus(p, status)
                    editing = claude
                    keysChanged()
                }) { Text(stringResource(R.string.delete), maxLines = 1, style = style) }
            }
        }
    }
}

@Composable
private fun ThemeSettings(a: MainActivity) {
    SettingsCard(stringResource(R.string.theme_title)) {
        FitRow { style ->
            listOf(Prefs.THEME_SYSTEM, Prefs.THEME_LIGHT, Prefs.THEME_DARK).forEach { mode ->
                FilterChip(
                    selected = a.themeMode == mode,
                    onClick = { a.themeMode = mode; a.prefs.theme = mode },
                    label = { Text(stringResource(themeLabel(mode)), maxLines = 1, style = style) },
                )
            }
        }
    }
    SettingsCard(stringResource(R.string.colors_title), help = stringResource(R.string.colors_help), secondary = true) {
        FitRow { style ->
            listOf(Prefs.COLORS_APP to R.string.colors_app, Prefs.COLORS_SYSTEM to R.string.colors_system).forEach { (mode, label) ->
                FilterChip(
                    selected = a.colorsMode == mode,
                    onClick = { a.colorsMode = mode; a.prefs.colors = mode },
                    label = { Text(stringResource(label), maxLines = 1, style = style) },
                )
            }
        }
    }
}

/** The system stores the language (LocaleManager): the same choice shows in Android settings. */
@Composable
private fun currentAppLanguage(): String {
    if (Build.VERSION.SDK_INT < 33) return ""
    val list = LocalContext.current.getSystemService(LocaleManager::class.java).applicationLocales
    return if (list.isEmpty) "" else list[0].toLanguageTag()
}

/** "System (Русский)": the system language by its native name, so anyone recognizes it. */
@Composable
private fun systemLanguageLabel(): String {
    val word = stringResource(R.string.lang_system)
    if (Build.VERSION.SDK_INT < 33) return word
    val sys = LocalContext.current.getSystemService(LocaleManager::class.java).systemLocales
    if (sys.isEmpty) return word
    val own = sys[0].getDisplayLanguage(sys[0]).replaceFirstChar { it.titlecase(sys[0]) }
    return "$word ($own)"
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun LanguageSettings() {
    val ctx = LocalContext.current
    var current by remember { mutableStateOf("") }
    current = currentAppLanguage()
    SettingsCard(stringResource(R.string.lang_title)) {
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            (listOf("" to systemLanguageLabel()) + APP_LANGUAGES).forEach { (tag, name) ->
                FilterChip(
                    selected = current == tag,
                    onClick = {
                        if (current == tag || Build.VERSION.SDK_INT < 33) return@FilterChip
                        current = tag
                        // The system recreates the activity in the new language by itself.
                        ctx.getSystemService(LocaleManager::class.java).applicationLocales =
                            if (tag.isEmpty()) LocaleList.getEmptyLocaleList() else LocaleList.forLanguageTags(tag)
                    },
                    label = { Text(name, maxLines = 1) },
                )
            }
        }
    }
}

/**
 * Backup to a file and back. Export: a JSON backup for this app or a CSV of the diary for
 * spreadsheets. Import: add what is missing, or replace everything - the file is read first
 * and its contents shown in the confirmation, since replacing cannot be undone.
 */
@Composable
private fun DataSettings(a: MainActivity) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val count by remember { FoodDb.get(ctx).dao().entryCount() }.collectAsState(0)
    var message by remember { mutableStateOf<String?>(null) }
    var failed by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var toReplace by remember { mutableStateOf<BackupData?>(null) }
    var replace by rememberSaveable { mutableStateOf(false) }

    /** Runs a file operation; block returns the message to show, null - no message. */
    fun run(block: suspend () -> String?) {
        busy = true
        message = null
        scope.launch {
            try {
                message = block()
                failed = false
            } catch (e: CancellationException) {
                throw e
            } catch (e: BackupException) {
                message = ctx.getString(if (e.error == BackupError.TOO_NEW) R.string.data_err_too_new else R.string.data_err_not_backup)
                failed = true
            } catch (e: Exception) {
                message = ctx.getString(R.string.data_err_io, e.message ?: e.javaClass.simpleName)
                failed = true
            } finally {
                busy = false
            }
        }
    }

    suspend fun importData(data: BackupData, replace: Boolean): String {
        val r = BackupStore.import(ctx, data, replace)
        // The profile, goal and theme may have come from the file.
        a.themeMode = a.prefs.theme
        a.profileVersion++
        return listOfNotNull(
            ctx.getString(R.string.data_imported, r.entries, r.weights, r.dishes),
            if (r.skipped > 0) ctx.getString(R.string.data_skipped, r.skipped) else null,
            if (r.profile) ctx.getString(R.string.data_profile) else null,
        ).joinToString(" ")
    }

    val saveJson = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        if (uri != null) run {
            BackupStore.exportJson(ctx, uri)
            ctx.getString(R.string.data_exported, count)
        }
    }
    val saveCsv = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/csv")) { uri ->
        if (uri != null) run {
            BackupStore.exportCsv(ctx, uri) { key -> ctx.getString(Meal.byKey(key).label) }
            ctx.getString(R.string.data_exported, count)
        }
    }
    val open = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) run {
            val data = BackupStore.read(ctx, uri)
            if (replace) {
                toReplace = data
                null
            } else {
                importData(data, replace = false)
            }
        }
    }
    val today = LocalDate.now().toString()
    // Any type: file managers and Drive label JSON differently; the content is checked instead.
    fun pick(replaceAll: Boolean) {
        replace = replaceAll
        open.launch(arrayOf("*/*"))
    }

    SettingsCard(stringResource(R.string.data_title), stringResource(R.string.tile_data, count), help = stringResource(R.string.data_export_help)) {
        FitRow { style ->
            CompactButton(enabled = !busy, onClick = { saveJson.launch("calorie-$today.json") }) {
                Text(stringResource(R.string.data_export_json), maxLines = 1, style = style)
            }
            CompactButton(enabled = !busy && count > 0, onClick = { saveCsv.launch("calorie-diary-$today.csv") }) {
                Text(stringResource(R.string.data_export_csv), maxLines = 1, style = style)
            }
        }
    }
    SettingsCard(stringResource(R.string.data_import_title), help = stringResource(R.string.data_import_help), secondary = true) {
        FitRow { style ->
            CompactButton(enabled = !busy, onClick = { pick(replaceAll = false) }) {
                Text(stringResource(R.string.data_import_add), maxLines = 1, style = style)
            }
            CompactButton(enabled = !busy, onClick = { pick(replaceAll = true) }) {
                Text(stringResource(R.string.data_import_replace), maxLines = 1, style = style)
            }
        }
    }
    message?.let { Text(it, style = MaterialTheme.typography.bodyMedium, color = if (failed) CalColors.Over else MaterialTheme.colorScheme.onSurface) }
    SettingsCard(stringResource(R.string.transfer_title), help = stringResource(R.string.transfer_help), secondary = true) {
        FitRow { style ->
            CompactButton(enabled = !busy, onClick = { a.overlay = Overlay.TransferSend }) {
                Text(stringResource(R.string.transfer_send), maxLines = 1, style = style)
            }
            CompactButton(enabled = !busy, onClick = { a.scanTransfer() }) {
                Text(stringResource(R.string.transfer_receive), maxLines = 1, style = style)
            }
        }
    }
    HealthConnectExportCard(a)

    toReplace?.let { data ->
        val fmt = remember { DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM) }
        val days = data.entries.map { it.day }
        val range = if (days.isEmpty()) "-"
        else LocalDate.ofEpochDay(days.min()).format(fmt) + " - " + LocalDate.ofEpochDay(days.max()).format(fmt)
        AlertDialog(
            onDismissRequest = { toReplace = null },
            title = { Text(stringResource(R.string.data_replace_title)) },
            text = { Text(stringResource(R.string.data_replace_text, data.entries.size, range, count)) },
            confirmButton = {
                TextButton(onClick = {
                    toReplace = null
                    run { importData(data, replace = true) }
                }) { Text(stringResource(R.string.data_replace_ok)) }
            },
            dismissButton = { TextButton(onClick = { toReplace = null }) { Text(stringResource(R.string.cancel)) } },
        )
    }
}

/** Diary and weight log to Health Connect: the switch and how the sending goes. */
@Composable
private fun HealthConnectExportCard(a: MainActivity) {
    val on = a.hcExportOn
    val st = a.hcExportStatus
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    SettingsCard(ActivityData.HC_NAME, help = stringResource(R.string.hc_export_help), secondary = true) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(stringResource(if (on) R.string.hc_export_on else R.string.hc_export_off), Modifier.weight(1f))
            Switch(checked = on, onCheckedChange = { a.setHcExport(it) })
        }
        if (!on) return@SettingsCard
        when {
            st.hc == HcStatus.UNAVAILABLE -> Text(stringResource(R.string.hc_unavailable), style = MaterialTheme.typography.bodySmall, color = muted)
            st.hc == HcStatus.NEEDS_INSTALL -> {
                Text(stringResource(R.string.hc_install), style = MaterialTheme.typography.bodySmall, color = muted)
                Button(onClick = { a.installHealthConnect() }) { Text(stringResource(R.string.hc_install_button)) }
            }
            st.access == false -> {
                Text(stringResource(R.string.hc_export_no_access), style = MaterialTheme.typography.bodySmall, color = muted)
                FitRow { style ->
                    Button(
                        onClick = { a.requestHcExport() },
                        colors = ButtonDefaults.buttonColors(containerColor = CalColors.Warn, contentColor = Color.White),
                    ) { Text(stringResource(R.string.hc_allow), maxLines = 1, style = style) }
                    OutlinedButton(onClick = { a.openHealthConnect() }) { Text(ActivityData.HC_NAME, maxLines = 1, style = style) }
                }
            }
            st.failed -> Text(stringResource(R.string.hc_export_failed), style = MaterialTheme.typography.bodySmall, color = CalColors.Over)
            st.at > 0 -> Text(stringResource(R.string.hc_export_sent, st.food, st.weights), style = MaterialTheme.typography.bodySmall, color = muted)
        }
    }
}
