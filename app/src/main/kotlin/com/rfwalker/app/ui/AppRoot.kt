package com.rfwalker.app.ui

import androidx.compose.material3.TextButton
import androidx.compose.material3.AlertDialog
import com.rfwalker.core.quality.ThresholdSet
import com.rfwalker.app.ui.settings.ThresholdsScreen
import com.rfwalker.app.ui.settings.ListsScreen
import com.rfwalker.app.ui.settings.BatteryScreen
import com.rfwalker.app.ui.settings.AboutScreen
import com.rfwalker.app.ui.settings.RatesScreen
import androidx.compose.animation.EnterExitState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.ExitToApp
import androidx.compose.material.icons.filled.Bluetooth
import androidx.compose.material.icons.filled.Checklist
import androidx.compose.material.icons.filled.GpsFixed
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.SignalCellularAlt
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material.icons.filled.Wifi
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalView
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavGraph.Companion.findStartDestination
import android.net.Uri
import androidx.navigation.NamedNavArgument
import androidx.navigation.NavController
import androidx.navigation.NavGraphBuilder
import com.rfwalker.core.track.TrackTarget
import com.rfwalker.app.ui.screens.TrackScreen
import com.rfwalker.app.ui.screens.LocalOpenTrack
import androidx.compose.runtime.CompositionLocalProvider
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.NavType
import androidx.navigation.navArgument
import com.rfwalker.app.ui.screens.SessionScreen
import com.rfwalker.app.ui.screens.CompareScreen
import com.rfwalker.app.ui.screens.ExportScreen
import com.rfwalker.app.ui.screens.RecordScreen
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import com.rfwalker.app.ui.screens.BluetoothScreen
import com.rfwalker.app.ui.screens.CellularScreen
import com.rfwalker.app.ui.screens.DebugLogScreen
import com.rfwalker.app.ui.screens.GnssScreen
import com.rfwalker.app.ui.screens.RawDumpScreen
import com.rfwalker.app.ui.screens.SettingsScreen
import com.rfwalker.app.ui.capability.PhoneCapabilitiesScreen
import com.rfwalker.app.ui.capability.LocalFeatureGate
import com.rfwalker.app.settings.LocalThresholds
import com.rfwalker.app.ui.capability.LocalOpenCapabilities
import com.rfwalker.core.capability.Feature
import com.rfwalker.core.capability.FeatureGate
import com.rfwalker.core.format.neighbour
import com.rfwalker.app.ui.screens.SurveyScreen
import com.rfwalker.app.ui.screens.WifiScreen
import com.rfwalker.app.ui.screens.RecordingIndicator
import com.rfwalker.app.recording.RecordingState
import androidx.compose.runtime.LaunchedEffect
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import androidx.compose.foundation.layout.Column
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.produceState
import com.rfwalker.app.debug.appTimeLabel
import com.rfwalker.app.debug.sinceAppStartMs

/** [feature] = the capability that shows the tab (null = always shown). */
private enum class Tab(val route: String, val label: String, val icon: ImageVector, val isLive: Boolean, val feature: Feature?) {
    CELLULAR("cellular", "Cellular", Icons.Default.SignalCellularAlt, true, Feature.CELLULAR),
    WIFI("wifi", "Wi-Fi", Icons.Default.Wifi, true, Feature.WIFI),
    BLUETOOTH("bluetooth", "Bluetooth", Icons.Default.Bluetooth, true, Feature.BLUETOOTH),
    GNSS("gnss", "GNSS", Icons.Default.GpsFixed, true, Feature.GNSS),
    SURVEY("survey", "Survey", Icons.Default.Checklist, false, null),
}

/** The tabs this run shows: a tab whose feature the gate cut is hidden; Survey is always shown. */
private fun shownTabs(gate: FeatureGate): List<Tab> = Tab.entries.filter { t -> t.feature?.let { gate.isOn(it) } ?: true }

private const val SETTINGS = "settings"
private const val DEBUG_LOG = "debuglog"
private const val RAW_DUMP = "rawdump"
private const val SESSION = "session/{id}"
private const val COMPARE = "compare/{ids}"
private const val RECORD = "record"
private const val TRACK = "track/{target}"
private const val EXPORT = "export/{ids}"
private const val CAPABILITIES = "capabilities"
private const val SETTINGS_RATES = "settings/rates"
private const val SETTINGS_THRESHOLDS = "settings/thresholds"
private const val SETTINGS_LISTS = "settings/lists"
private const val SETTINGS_BATTERY = "settings/battery"
private const val ABOUT = "about"

/** Opens the shared Track screen for [t]; the target text is URI-encoded into the route. */
fun NavController.openTrack(t: TrackTarget) = navigate("track/${Uri.encode(t.text)}") { launchSingleTop = true }

/** "Removed X" with Undo; true when Undo was tapped. A bar with an action stays forever unless it gets a duration. */
internal suspend fun SnackbarHostState.showRemoved(label: String): Boolean =
    showSnackbar("Removed $label", actionLabel = "Undo", duration = SnackbarDuration.Long) == SnackbarResult.ActionPerformed

/** "T+N s" since the app process started; the same stamp is in the debug log and raw dumps. Ticks once a second. */
@Composable
private fun AppTimeCounter() {
    val label by produceState(appTimeLabel()) {
        while (true) {
            value = appTimeLabel()
            delay(1000 - sinceAppStartMs() % 1000) // tick on the whole second
        }
    }
    Text(label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

/** A destination that ignores touches while it fades out: a tap meant for the next screen must not act on the old one. */
private fun NavGraphBuilder.screen(route: String, arguments: List<NamedNavArgument> = emptyList(), content: @Composable () -> Unit) =
    composable(route, arguments) {
        val leaving = transition.targetState == EnterExitState.PostExit
        Box(if (leaving) Modifier.ignoreTouches() else Modifier, propagateMinConstraints = true) { content() }
    }

private fun Modifier.ignoreTouches() = pointerInput(Unit) {
    awaitPointerEventScope {
        while (true) awaitPointerEvent(PointerEventPass.Initial).changes.forEach { it.consume() }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AppRoot(
    vm: MainViewModel,
    onExit: () -> Unit = {},
    openSurvey: StateFlow<Long> = MutableStateFlow(0L),
    gateFlow: StateFlow<FeatureGate> = MutableStateFlow(FeatureGate.ALL_ON),
) {
    val nav = rememberNavController()
    val route = nav.currentBackStackEntryAsState().value?.destination?.route
    val tab = Tab.entries.firstOrNull { it.route == route }
    val demo by vm.demoMode.collectAsStateWithLifecycle()
    val runGate by gateFlow.collectAsStateWithLifecycle()
    val gate = runGate.withDemo(demo)
    val tabs = remember(runGate, demo) { shownTabs(gate) }
    // Fixed for the run (the gate is frozen per process); demo mode only adds tabs, so the start tab stays valid.
    val startRoute = remember { shownTabs(runGate).first().route }
    val keepOn by vm.keepScreenOn.collectAsStateWithLifecycle()
    val thresholds by vm.thresholds.collectAsStateWithLifecycle()
    val snackbar = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    var menuOpen by remember { mutableStateOf(false) }
    val keepLog by vm.keepDebugLog.collectAsStateWithLifecycle()
    val savedLogBytes by vm.savedLogBytes.collectAsStateWithLifecycle()
    LaunchedEffect(menuOpen) { if (menuOpen) vm.refreshSavedLog() }
    var confirmResetAll by remember { mutableStateOf(false) }
    val recording by vm.recording.collectAsStateWithLifecycle()
    val openRequest by openSurvey.collectAsStateWithLifecycle()
    fun goTab(t: Tab) = nav.navigate(t.route) {
        popUpTo(nav.graph.findStartDestination().id) { saveState = true }
        launchSingleTop = true
        restoreState = true
    }
    fun goSurvey() = goTab(Tab.SURVEY)
    val tabEntry = remember { TabEntry() }
    // Demo mode turned off while on a tab the gate cuts: go to the first shown tab.
    LaunchedEffect(tab, tabs) {
        if (tab != null && tab !in tabs) nav.navigate(tabs.first().route) {
            popUpTo(nav.graph.findStartDestination().id) { saveState = true }
            launchSingleTop = true
        }
    }
    // The recording notification opens the Survey tab (live card or result card).
    LaunchedEffect(openRequest) { if (openRequest > 0) goSurvey() }

    val view = LocalView.current
    // Track is live too: walking around with it is the point.
    val liveScreen = tab?.isLive == true || route == TRACK
    val keepScreenOnNow = keepOn && liveScreen
    SideEffect { view.keepScreenOn = keepScreenOnNow }

    if (confirmResetAll) {
        AlertDialog(
            onDismissRequest = { confirmResetAll = false },
            text = { Text("Reset all 12 thresholds to their defaults?") },
            confirmButton = {
                TextButton(onClick = { confirmResetAll = false; vm.setThresholds(ThresholdSet.DEFAULTS) }) { Text("Reset all") }
            },
            dismissButton = { TextButton(onClick = { confirmResetAll = false }) { Text("Cancel") } },
        )
    }

    Scaffold(
        snackbarHost = { SnackbarHost(snackbar) },
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text(tab?.label ?: when (route) {
                            DEBUG_LOG -> "Debug log"; RAW_DUMP -> "Raw dump"; SESSION -> "Session"; COMPARE -> "Compare"; RECORD -> "Record"; TRACK -> "Track"; EXPORT -> "Export"; CAPABILITIES -> "Phone capabilities"; SETTINGS_RATES -> "Rates & sources"; SETTINGS_THRESHOLDS -> "Quality thresholds"; SETTINGS_LISTS -> "Watched & starred"; SETTINGS_BATTERY -> "Battery & power"; ABOUT -> "About"; else -> "Settings"
                        })
                        AppTimeCounter()
                    }
                },
                navigationIcon = {
                    if (tab == null) {
                        IconButton(onClick = { nav.popBackStack() }) {
                            Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                        }
                    }
                },
                actions = {
                    (recording as? RecordingState.Active)?.let { RecordingIndicator(it, onClick = ::goSurvey) }
                    if (liveScreen) {
                        IconButton(onClick = {
                            val next = !keepOn
                            vm.setKeepScreenOn(next)
                            scope.launch {
                                snackbar.currentSnackbarData?.dismiss()
                                snackbar.showSnackbar(
                                    if (next) "Keep screen on: the screen stays on while a live tab is open."
                                    else "Keep screen on is off: the screen turns off as usual.",
                                )
                            }
                        }) {
                            Icon(
                                if (keepOn) Icons.Default.Visibility else Icons.Default.VisibilityOff,
                                contentDescription = if (keepOn) "Keep screen on: on" else "Keep screen on: off",
                            )
                        }
                    }
                    IconButton(onClick = { menuOpen = true }) {
                        Icon(Icons.Default.MoreVert, contentDescription = "More")
                    }
                    DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                        if (route == SETTINGS_THRESHOLDS) {
                            DropdownMenuItem(
                                text = { Text("Reset all") },
                                enabled = thresholds.edited().isNotEmpty(),
                                onClick = { menuOpen = false; confirmResetAll = true },
                            )
                            HorizontalDivider()
                        }
                        DropdownMenuItem(text = { Text("Settings") }, onClick = {
                            menuOpen = false
                            if (route != SETTINGS) nav.navigate(SETTINGS) { launchSingleTop = true }
                        })
                        DropdownMenuItem(
                            text = { Text("Demo mode") },
                            trailingIcon = { Switch(checked = demo, onCheckedChange = null) },
                            onClick = { vm.setDemoMode(!demo) },
                        )
                        if (keepLog || (savedLogBytes ?: 0L) > 0L) {
                            DropdownMenuItem(text = { Text("Debug log") }, onClick = {
                                menuOpen = false
                                if (route != DEBUG_LOG) nav.navigate(DEBUG_LOG) { launchSingleTop = true }
                            })
                        }
                        DropdownMenuItem(text = { Text("Raw dump") }, onClick = {
                            menuOpen = false
                            if (route != RAW_DUMP) nav.navigate(RAW_DUMP) { launchSingleTop = true }
                        })
                        DropdownMenuItem(text = { Text("About") }, onClick = {
                            menuOpen = false
                            if (route != ABOUT) nav.navigate(ABOUT) { launchSingleTop = true }
                        })
                        HorizontalDivider()
                        DropdownMenuItem(
                            text = { Text("Exit") },
                            leadingIcon = { Icon(Icons.AutoMirrored.Filled.ExitToApp, contentDescription = null) },
                            onClick = { menuOpen = false; onExit() },
                        )
                    }
                },
            )
        },
        bottomBar = {
            if (tab != null) {
                NavigationBar {
                    tabs.forEach { t ->
                        NavigationBarItem(
                            selected = t == tab,
                            onClick = { tabEntry.clear(); goTab(t) },
                            icon = { Icon(t.icon, contentDescription = null) },
                            label = { Text(t.label) },
                        )
                    }
                }
            }
        },
    ) { padding ->
        CompositionLocalProvider(
            LocalOpenTrack provides { t -> nav.openTrack(t) },
            LocalFeatureGate provides gate,
            LocalThresholds provides thresholds,
            LocalTabEntry provides tabEntry,
            LocalTabSwipe provides { step ->
                tab?.let { neighbour(tabs, it, step) }?.let { next -> tabEntry.request(next.route, step); goTab(next) }
            },
            LocalOpenCapabilities provides { nav.navigate(CAPABILITIES) { launchSingleTop = true } },
        ) {
        NavHost(nav, startDestination = startRoute, modifier = Modifier.padding(padding)) {
            screen(Tab.CELLULAR.route) { CellularScreen() }
            screen(Tab.WIFI.route) { WifiScreen() }
            screen(Tab.BLUETOOTH.route) { BluetoothScreen() }
            screen(Tab.GNSS.route) { GnssScreen() }
            screen(Tab.SURVEY.route) {
                SurveyScreen(
                    onOpenSession = { id -> nav.navigate("session/$id") { launchSingleTop = true } },
                    onCompare = { ids -> nav.navigate("compare/${ids.joinToString(",")}") { launchSingleTop = true } },
                    onExport = { ids -> nav.navigate("export/${ids.joinToString(",")}") { launchSingleTop = true } },
                    onRecord = { nav.navigate(RECORD) { launchSingleTop = true } },
                )
            }
            // After Start: back to Survey, where the live card shows.
            screen(RECORD) { RecordScreen(onStarted = { nav.popBackStack(Tab.SURVEY.route, inclusive = false) }) }
            screen(SESSION, arguments = listOf(navArgument("id") { type = NavType.LongType })) {
                SessionScreen(
                    onBack = { nav.popBackStack() },
                    onExport = { id -> nav.navigate("export/$id") { launchSingleTop = true } },
                )
            }
            screen(COMPARE, arguments = listOf(navArgument("ids") { type = NavType.StringType })) { CompareScreen() }
            screen(EXPORT, arguments = listOf(navArgument("ids") { type = NavType.StringType })) { ExportScreen() }
            screen(TRACK, arguments = listOf(navArgument("target") { type = NavType.StringType })) { TrackScreen() }
            screen(SETTINGS) {
                SettingsScreen(
                    vm,
                    onOpenCapabilities = { nav.navigate(CAPABILITIES) { launchSingleTop = true } },
                    onOpenRates = { nav.navigate(SETTINGS_RATES) { launchSingleTop = true } },
                    onOpenThresholds = { nav.navigate(SETTINGS_THRESHOLDS) { launchSingleTop = true } },
                    onOpenLists = { nav.navigate(SETTINGS_LISTS) { launchSingleTop = true } },
                    onOpenBattery = { nav.navigate(SETTINGS_BATTERY) { launchSingleTop = true } },
                    onOpenAbout = { nav.navigate(ABOUT) { launchSingleTop = true } },
                )
            }
            screen(SETTINGS_RATES) { RatesScreen(vm) }
            screen(SETTINGS_THRESHOLDS) { ThresholdsScreen(vm) }
            screen(SETTINGS_LISTS) {
                ListsScreen(vm, onRemoved = { label, undo ->
                    scope.launch {
                        snackbar.currentSnackbarData?.dismiss()
                        if (snackbar.showRemoved(label)) undo()
                    }
                })
            }
            screen(SETTINGS_BATTERY) { BatteryScreen() }
            screen(ABOUT) { AboutScreen() }
            screen(CAPABILITIES) {
                PhoneCapabilitiesScreen(demo = demo, recording = recording is RecordingState.Active)
            }
            screen(RAW_DUMP) {
                RawDumpScreen(onMessage = { msg -> scope.launch { snackbar.showSnackbar(msg) } })
            }
            screen(DEBUG_LOG) {
                DebugLogScreen(onMessage = { msg -> scope.launch { snackbar.showSnackbar(msg) } })
            }
        }
        }
    }
}
