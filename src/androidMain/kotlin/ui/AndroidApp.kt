package ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Archive
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.CloudSync
import androidx.compose.material.icons.filled.FormatListBulleted
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.ShoppingCart
import androidx.compose.material.icons.filled.Storefront
import androidx.compose.material.icons.filled.Sync
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import co.za.zarchive.R
import data.BuildInfo
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import monitor.MonitorCheckBus
import monitor.MonitorHitBus
import monitor.MonitorScheduler
import monitor.PendingMonitorNav
import ui.theme.Cinzel
import ui.theme.ErrorColor
import ui.theme.HeaderBg
import ui.theme.OnPrimary
import ui.theme.OnSurface
import ui.theme.OnSurfaceVariant
import ui.theme.OutlineVariant
import ui.theme.Primary
import ui.theme.Surface
import ui.theme.Tertiary
import ui.theme.ZArchiveTheme

// Fixed LazyColumn item index where the RESULTS tab's per-card sections start: SearchInputScreen,
// StatusRow slot, LuckshackLinks slot, a Spacer, and the CardSummaryPanel slot (5 leading items,
// each always present as a slot even when its content conditionally renders nothing) -- see the
// RESULTS branch below.
private const val RESULTS_CARD_ITEMS_START_INDEX = 5

private enum class ResultsTab(val label: String, val icon: ImageVector, val hidden: Boolean = false) {
    RESULTS("Search Results", Icons.Default.Storefront),
    ORDERS("Order Lists", Icons.Default.ShoppingCart),
    MONITORS("Search Monitors", Icons.Default.Notifications),
}

/**
 * Android app shell (Phase 6) — a Scaffold + TopAppBar replacing desktop's custom draggable
 * TitleBar (window chrome concepts don't apply on Android). The 3 top-level sections are a bottom
 * `NavigationBar` (native Android/Material3 convention, added in Phase 8), not desktop's top
 * `FolderTabs` row — desktop is unaffected, this only changes `AndroidApp`.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AndroidApp(
    vm: SearchViewModel,
    pendingCrash: String? = null,
    pendingMonitorNav: PendingMonitorNav? = null,
    onMonitorNavConsumed: () -> Unit = {},
) {
    var tab by remember { mutableStateOf(ResultsTab.RESULTS) }
    var summaryExpanded by remember { mutableStateOf(true) }
    var summaryFilter by remember { mutableStateOf("") }
    var expandedImagePath by remember { mutableStateOf<String?>(null) }
    var detailResult by remember { mutableStateOf<data.SearchResult?>(null) }
    // Order-list rows already are the chosen listing for that card, so their detail modal skips
    // the "Use this version" pin toggle -- only the search-results tab's taps allow pinning.
    var detailResultAllowPin by remember { mutableStateOf(true) }
    var showListsDialog by remember { mutableStateOf(false) }
    var showResultsDialog by remember { mutableStateOf(false) }
    var showSearchOptionsDialog by remember { mutableStateOf(false) }
    val ownedCards by vm.ownedCardNames.collectAsState()
    var showCrashDialog by remember { mutableStateOf(pendingCrash != null) }
    val platformActions = remember { PlatformActions() }
    val resultsListState = rememberLazyListState()
    val resultsScope = rememberCoroutineScope()
    val context = LocalContext.current

    LaunchedEffect(Unit) { vm.restoreSessionIfAny() }
    LaunchedEffect(Unit) { vm.checkForUpdates() }
    LaunchedEffect(Unit) { vm.syncOnLaunch() }
    // Gates the interval/query-edit effects below so their initial firing (every LaunchedEffect
    // fires once on first composition, same as Unit-keyed ones) is a no-op instead of an extra
    // redundant reschedule; the cold-start sync below already covers that first firing. Flips true
    // synchronously (no suspension before it) within the same composition pass that declares the
    // effects below, so it's already true by the time their bodies run.
    var monitorEffectsArmed by remember { mutableStateOf(false) }
    // Cold-start-only: MonitorWorker runs out-of-process and writes straight to SettingsStore, so
    // this ViewModel instance otherwise has no live view into checks a background Worker ran while
    // the app was closed. Also ensures the periodic job is still scheduled (WorkManager `KEEP`
    // policy -- a no-op if it already is) and, if a check is actually overdue, fires one immediately
    // -- a safety net for e.g. Doze delaying WorkManager's own schedule. Deliberately does NOT
    // unconditionally reschedule+checkNow the way explicit user actions (switch/interval/query edit,
    // handled where they happen) do: Android can recreate the Activity -- and re-run this whole
    // LaunchedEffect(Unit) -- far more often than the app is genuinely (re)launched (screen
    // rotation, memory pressure, simply backgrounding and foregrounding). Doing an unconditional
    // restartAnchor=true reschedule+checkNow here was resetting the periodic timer's anchor on every
    // one of those events, so the monitor could go a full day without ever completing one real
    // interval if the app was opened more often than that -- visible in the history trail as checks
    // seconds/minutes apart instead of the configured interval.
    LaunchedEffect(Unit) {
        vm.refreshMonitorStatusFromSettings()
        if (vm.monitorEnabled) {
            MonitorScheduler.reschedule(context, true, vm.monitorIntervalHours, restartAnchor = false)
            val intervalMs = vm.monitorIntervalHours.coerceAtLeast(1) * 3_600_000L
            val overdue = vm.monitorLastCheckedAt == 0L ||
                System.currentTimeMillis() - vm.monitorLastCheckedAt >= intervalMs
            if (overdue) MonitorScheduler.checkNow(context)
        }
        monitorEffectsArmed = true
    }
    // Warm resume (ON_RESUME -- same process/Activity, so LaunchedEffect(Unit) above doesn't refire)
    // only re-syncs status/history from SettingsStore, deliberately NOT repeating the cold-start
    // overdue-check logic above. Firing a check here too raced against one the switch itself had
    // just kicked off: vm.monitorLastCheckedAt still held the *old* stale timestamp until that
    // in-flight check completed, so anything that triggered ON_RESUME in that window (e.g. the
    // notification-permission dialog opening/closing right after flipping the switch on) saw a
    // falsely-"overdue" timestamp and fired a redundant duplicate check. A check completing
    // elsewhere while the app is open is already picked up live via MonitorCheckBus below, so no
    // check-triggering logic belongs here at all.
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) vm.refreshMonitorStatusFromSettings()
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }
    LaunchedEffect(vm.updateCheckState) {
        if (vm.updateCheckState == UpdateCheckState.UP_TO_DATE ||
            vm.updateCheckState == UpdateCheckState.UPDATE_FOUND ||
            vm.updateCheckState == UpdateCheckState.CHECK_FAILED
        ) {
            delay(5_000)
            vm.dismissUpdateStatus()
        }
    }
    LaunchedEffect(vm.syncStatus) {
        if (vm.syncStatus == SyncStatus.SYNCED || vm.syncStatus == SyncStatus.ERROR) {
            delay(5_000)
            vm.dismissSyncStatus()
        }
    }
    // Android's sole monitor execution path is MonitorWorker (see monitor/MonitorPlatform.android.kt).
    // Turning the monitor on/off is handled directly in SearchMonitorsScreen's Switch callback (an
    // explicit user action, not something to react to via LaunchedEffect -- see
    // syncMonitorOnForeground above for why). These two remain LaunchedEffects since debouncing
    // (query) and "only reschedule if it actually changed" (interval) both need to reactively watch
    // a value over the composable's lifetime, but are gated on monitorEffectsArmed so their guaranteed
    // first-composition firing doesn't also perform a redundant reschedule.
    LaunchedEffect(vm.monitorIntervalHours) {
        if (monitorEffectsArmed && vm.monitorEnabled) MonitorScheduler.reschedule(context, true, vm.monitorIntervalHours)
    }
    //  - editing the card list debounces 10s (same as desktop), then checks immediately and
    //    restarts the periodic countdown from that point.
    LaunchedEffect(vm.monitorQuery) {
        if (monitorEffectsArmed && vm.monitorEnabled) {
            delay(10_000)
            MonitorScheduler.reschedule(context, true, vm.monitorIntervalHours)
            MonitorScheduler.checkNow(context)
        }
    }
    // Bridges MonitorWorker's hits back into the live UI (in addition to the system notification
    // it always posts) so the alerts modal below still pops immediately if the app happens to be
    // open when a scheduled check finds something. MonitorWorker itself never resolves card art
    // (it's a headless check, not a full search), so also kick off image resolution here.
    LaunchedEffect(Unit) {
        MonitorHitBus.hits.collect { hits ->
            vm.monitorAlerts.addAll(hits)
            vm.resolveImagesForMonitorHits(hits)
        }
    }
    // Keeps the "last checked" status line (and history trail) live while the app sits open in the
    // foreground for a whole check interval -- syncMonitorOnForeground only re-syncs at launch/
    // resume, so without this a check that completed with the app already open and never
    // backgrounded left the status line stuck on stale data indefinitely.
    LaunchedEffect(Unit) {
        MonitorCheckBus.checked.collect { vm.refreshMonitorStatusFromSettings() }
    }
    // A tapped notification's payload -- single hit opens its detail modal directly, a multi-hit
    // batch just relies on monitorAlerts (already populated via MonitorHitBus above, or about to be
    // once its own collector catches the replayed value) to show the alerts modal below.
    LaunchedEffect(pendingMonitorNav) {
        when (val nav = pendingMonitorNav) {
            is PendingMonitorNav.SingleHit -> {
                detailResultAllowPin = false
                detailResult = nav.result
                vm.resolveImagesForMonitorHits(listOf(nav.result))
                onMonitorNavConsumed()
            }
            PendingMonitorNav.OpenAlerts -> onMonitorNavConsumed()
            null -> {}
        }
    }

    ZArchiveTheme {
        Box(Modifier.fillMaxSize()) {
        Scaffold(
            topBar = {
                TopAppBar(
                    title = {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Image(
                                painter = painterResource(id = R.drawable.zarchive_logo),
                                contentDescription = null,
                                modifier = Modifier.size(28.dp).clip(RoundedCornerShape(6.dp)),
                            )
                            Spacer(Modifier.width(8.dp))
                            Text(
                                "ZArchive",
                                color = Primary,
                                fontFamily = Cinzel,
                                fontWeight = FontWeight.Bold,
                                fontSize = 20.sp,
                            )
                            if (BuildInfo.VERSION.contains('-')) {
                                Spacer(Modifier.width(8.dp))
                                Text(
                                    "PRE-RELEASE",
                                    color = OnSurfaceVariant,
                                    fontSize = 10.sp,
                                    fontWeight = FontWeight.SemiBold,
                                )
                            }
                        }
                    },
                    actions = {
                        IconButton(onClick = { showListsDialog = true }) {
                            Icon(Icons.Default.FormatListBulleted, "Saved lists", tint = OnSurfaceVariant)
                        }
                        IconButton(onClick = { showResultsDialog = true }) {
                            Icon(Icons.Default.Archive, "Saved results", tint = OnSurfaceVariant)
                        }
                        // Low-friction, always-visible entry point to (re)connect/sync -- distinct
                        // from the same actions buried in the Settings menu. Always rendered; the
                        // icon itself communicates progress/outcome (spinning/check/cross) instead
                        // of a bottom toast.
                        SyncIconButton(vm)
                        SettingsMenu(vm, onOpenUrl = platformActions::openUrl)
                    },
                    colors = TopAppBarDefaults.topAppBarColors(containerColor = HeaderBg),
                )
            },
            bottomBar = {
                Column {
                    AnimatedVisibility(visible = vm.updateCheckState != UpdateCheckState.IDLE) {
                        UpdateStatusFooter(vm.updateCheckState, vm.updateCheckError)
                    }
                    NavigationBar(containerColor = HeaderBg) {
                        ResultsTab.entries.filter { !it.hidden }.forEach { t ->
                            val active = t == tab
                            NavigationBarItem(
                                selected = active,
                                onClick = { tab = t },
                                icon = { Icon(t.icon, null) },
                                label = { Text(t.label, fontSize = 11.sp, maxLines = 1) },
                                colors = NavigationBarItemDefaults.colors(
                                    selectedIconColor = Primary,
                                    selectedTextColor = Primary,
                                    unselectedIconColor = OnSurfaceVariant.copy(alpha = 0.7f),
                                    unselectedTextColor = OnSurfaceVariant.copy(alpha = 0.7f),
                                    indicatorColor = Primary.copy(alpha = 0.15f),
                                ),
                            )
                        }
                    }
                }
            },
            containerColor = Surface,
        ) { padding ->
            Box(Modifier.fillMaxSize().padding(padding)) {
                Column(Modifier.fillMaxSize()) {
                    when (tab) {
                    ResultsTab.RESULTS -> {
                        // LazyColumn (Compose's built-in recycled/virtualized list -- the KMP
                        // equivalent of e.g. React Native's FlashList) instead of a plain Column +
                        // verticalScroll: a saved result with many searched cards was composing/
                        // laying out every card's entire results section simultaneously with zero
                        // recycling, which was extremely laggy. Only on-screen (+ a small buffer
                        // of) items are ever composed now.
                        //
                        // Fixed slot indices (used by the summary panel's "scroll to this card"
                        // click, see onCardClick below) -- each slot always occupies its index
                        // regardless of whether its content conditionally renders anything, so the
                        // card region always starts at a constant offset instead of a shifting one.
                        val summaryCards = vm.searchedCards.ifEmpty { vm.results.map { it.card }.distinct() }
                        val hasResults = vm.results.map { it.card }.toSet()
                        val resultCards = summaryCards.filter { it in hasResults || vm.refreshingCards.containsKey(it) }

                        LazyColumn(state = resultsListState, modifier = Modifier.fillMaxSize().padding(16.dp)) {
                            item { SearchInputScreen(vm, onOpenSearchOptions = { showSearchOptionsDialog = true }) }
                            item {
                                if (vm.isSearching || vm.statusText.isNotEmpty()) {
                                    Spacer(Modifier.height(12.dp))
                                    StatusRow(vm)
                                }
                            }
                            item {
                                if (vm.searchedCards.isNotEmpty()) {
                                    Spacer(Modifier.height(12.dp))
                                    LuckshackLinks(vm.searchedCards, onOpenUrl = platformActions::openUrl)
                                }
                            }
                            item { Spacer(Modifier.height(16.dp)) }
                            item {
                                if (summaryCards.size > 1) {
                                    CardSummaryPanel(
                                        cards = summaryCards,
                                        results = vm.results.toList(),
                                        images = vm.images,
                                        isSearching = vm.isSearching,
                                        onCardClick = { card ->
                                            val idx = resultCards.indexOf(card)
                                            if (idx >= 0) {
                                                resultsScope.launch { resultsListState.scrollToItem(RESULTS_CARD_ITEMS_START_INDEX + idx) }
                                            }
                                        },
                                        onImageTap = { expandedImagePath = it },
                                        includePartialMatches = vm.includePartialMatches,
                                        expanded = summaryExpanded,
                                        onExpandedChange = { summaryExpanded = it },
                                        filter = summaryFilter,
                                        onFilterChange = { summaryFilter = it },
                                        ownedCards = ownedCards,
                                    )
                                    Spacer(Modifier.height(10.dp))
                                }
                            }
                            items(resultCards, key = { it }) { card ->
                                CardSection(
                                    card = card,
                                    results = vm.results.filter { it.card == card },
                                    images = vm.images,
                                    isSearching = vm.isSearching,
                                    isRefreshing = card in vm.refreshingCards,
                                    pinnedUrls = vm.pinnedListings[card].orEmpty().toSet(),
                                    // A card you want four copies of can lock in four versions, one copy each.
                                    pinCapReached = vm.pinnedCount(card) >= (vm.cardQuantities[card] ?: 1),
                                    onTogglePin = { url -> vm.togglePin(card, url, vm.cardQuantities[card] ?: 1) },
                                    excludedUrls = vm.excludedListings.keys,
                                    onToggleExcludeListing = { listing ->
                                        vm.setListingExcluded(listing, listing.url !in vm.excludedListings)
                                    },
                                    includePartialMatches = vm.includePartialMatches,
                                    excludedFromOrder = vm.excludedCards.containsKey(card),
                                    onToggleExcludeFromOrder = { if (vm.excludedCards.containsKey(card)) vm.excludedCards.remove(card) else vm.excludedCards[card] = Unit },
                                    onRefresh = { vm.refreshCard(card) },
                                    onOpenUrl = platformActions::openUrl,
                                    onCardTap = { detailResultAllowPin = true; detailResult = it },
                                    owned = ownedCards.ownsCard(card),
                                    wantedQty = vm.cardQuantities[card] ?: 1,
                                )
                                Spacer(Modifier.height(12.dp))
                            }
                        }
                    }
                    ResultsTab.ORDERS -> Column(
                        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
                    ) {
                        OrderListsScreen(
                            vm = vm,
                            onOpenUrl = platformActions::openUrl,
                            onImageTap = { expandedImagePath = it },
                            onCardTap = { detailResultAllowPin = false; detailResult = it },
                        )
                    }
                    ResultsTab.MONITORS -> SearchMonitorsScreen(vm)
                }
                }
                val showScrollToTop by remember {
                    derivedStateOf { tab == ResultsTab.RESULTS && resultsListState.canScrollBackward }
                }
                AnimatedVisibility(
                    visible = showScrollToTop,
                    modifier = Modifier.align(Alignment.BottomEnd).padding(end = 16.dp, bottom = 32.dp),
                    enter = fadeIn() + scaleIn(),
                    exit = fadeOut() + scaleOut(),
                ) {
                    FloatingActionButton(
                        onClick = { resultsScope.launch { resultsListState.scrollToItem(0) } },
                        containerColor = Primary,
                        contentColor = OnPrimary,
                    ) {
                        Icon(Icons.Default.KeyboardArrowUp, contentDescription = "Scroll to top")
                    }
                }
            }
        }
        if (expandedImagePath != null) {
            ModalScrim(onDismiss = { expandedImagePath = null }) {
                EnlargedCardPreview(expandedImagePath!!, onDismiss = { expandedImagePath = null })
            }
        }
        detailResult?.let { result ->
            ModalScrim(onDismiss = { detailResult = null }) {
                CardDetailModal(
                    result = result,
                    imagePath = (result.title?.let { vm.images[it] }) ?: vm.images[result.card],
                    isPinned = vm.isPinned(result.card, result.url),
                    pinBlocked = !vm.isPinned(result.card, result.url) &&
                        vm.pinnedCount(result.card) >= (vm.cardQuantities[result.card] ?: 1),
                    onTogglePin = if (detailResultAllowPin) {
                        { vm.togglePin(result.card, result.url, vm.cardQuantities[result.card] ?: 1) }
                    } else null,
                    isExcluded = result.url in vm.excludedListings,
                    // Gated on the same flag as the pin: both are "which version should the plan
                    // use" decisions, and the order-list sheet deliberately doesn't offer them.
                    onToggleExclude = if (detailResultAllowPin) {
                        { vm.setListingExcluded(result, result.url !in vm.excludedListings) }
                    } else null,
                    onOpenUrl = platformActions::openUrl,
                    onDismiss = { detailResult = null },
                )
            }
        }
        if (vm.monitorAlerts.isNotEmpty()) {
            ModalScrim(onDismiss = { vm.dismissAllMonitorAlerts() }) {
                MonitorAlertsModal(
                    hits = vm.monitorAlerts,
                    images = vm.images,
                    onOpenUrl = platformActions::openUrl,
                    onDismiss = { vm.dismissAllMonitorAlerts() },
                )
            }
        }
        }
        if (showListsDialog) {
            SavedListsDialog(vm, onDismiss = { showListsDialog = false })
        }
        if (showResultsDialog) {
            SavedResultsDialog(vm, onDismiss = { showResultsDialog = false })
        }
        if (showSearchOptionsDialog) {
            SearchOptionsDialog(vm, onDismiss = { showSearchOptionsDialog = false })
        }
        if (showCrashDialog && pendingCrash != null) {
            CrashReportDialog(
                crashLog = pendingCrash,
                onCopyToClipboard = platformActions::copyToClipboard,
                onOpenUrl = platformActions::openUrl,
                onDismiss = { showCrashDialog = false },
            )
        }
        if (vm.showWhatsNew) {
            WhatsNewDialog(entries = vm.whatsNewEntries, onDismiss = { vm.dismissWhatsNew() })
        }
        if (vm.showDiagnostics) {
            DiagnosticsDialog(
                vm = vm,
                onCopyToClipboard = platformActions::copyToClipboard,
                onOpenUrl = platformActions::openUrl,
                onDismiss = { vm.dismissDiagnostics() },
            )
        }
        if (vm.downloadProgress != null) {
            DownloadProgressDialog(
                phase = vm.downloadPhase,
                progress = vm.downloadProgress!!,
                error = vm.downloadError,
                onCancel = { vm.cancelDownload() },
            )
        } else if (vm.updateInfo != null) {
            UpdateDialog(
                info = vm.updateInfo!!,
                canAutoInstall = vm.updateInfo!!.downloadUrl != null && vm.canInstallUpdate,
                onOpenUrl = platformActions::openUrl,
                onInstall = { vm.startDownload(vm.updateInfo!!) {} },
                onDismiss = { vm.updateInfo = null },
            )
        }
        if (vm.showGovernanceExplainer) {
            GovernanceExplainerDialog(
                category = vm.governanceCategory,
                storeCount = vm.governanceStoreCount,
                onProceed = { dontShowAgain -> vm.confirmGovernanceExplainer(dontShowAgain) },
                onDismiss = { vm.dismissGovernanceExplainer() },
            )
        }
        when (vm.dracotiDialog) {
            DracotiDialog.PROMPT -> DracotiPromptDialog(vm)
            DracotiDialog.SIGN_IN -> DracotiSignInDialog(vm)
            DracotiDialog.NONE -> {}
        }
        if (vm.showAddToSearchDialog) {
            AddToSearchDialog(
                newCount = vm.pendingAddCount,
                totalCount = vm.pendingTotalCount,
                unavailableCount = vm.pendingUnavailableCount,
                onAddNew = { vm.confirmAddToSearch() },
                onAddNewAndRefresh = { vm.confirmAddNewAndRefreshUnavailable() },
                onSearchAll = { vm.declineAddToSearch() },
                onDismiss = { vm.showAddToSearchDialog = false },
            )
        }
        if (vm.showAllAlreadySearchedDialog) {
            AllAlreadySearchedDialog(
                count = vm.alreadySearchedCount,
                unavailableCount = vm.alreadySearchedUnavailableCount,
                onRefreshUnavailable = { vm.confirmRefreshUnavailable() },
                onResearch = { vm.confirmResearchAll() },
                onDismiss = { vm.dismissAllAlreadySearched() },
            )
        }
        if (vm.showSearchSummary) {
            SearchSummaryDialog(vm)
        }
        if (vm.showFirstListSyncPrompt) {
            FirstListSyncPromptDialog(
                onConnect = { vm.acceptFirstListSyncPrompt() },
                onDismiss = { vm.dismissFirstListSyncPrompt() },
            )
        }
    }
}

// Icon-only sync affordance: spins while syncing, then briefly shows a check/cross for the
// outcome before settling back to the idle cloud icon (vm.dismissSyncStatus, driven by the
// LaunchedEffect(vm.syncStatus) timer in AndroidApp()) -- no separate toast/footer needed.
@Composable
private fun SyncIconButton(vm: SearchViewModel) {
    val angle by rememberInfiniteTransition(label = "syncSpin").animateFloat(
        initialValue = 0f,
        targetValue = 360f,
        animationSpec = infiniteRepeatable(animation = tween(900, easing = LinearEasing)),
        label = "syncAngle",
    )
    val (icon, tint) = when (vm.syncStatus) {
        SyncStatus.SYNCING -> Icons.Default.Sync to OnSurfaceVariant
        SyncStatus.SYNCED  -> Icons.Default.Check to Tertiary
        SyncStatus.ERROR   -> Icons.Default.Close to ErrorColor
        else               -> Icons.Default.CloudSync to OnSurfaceVariant
    }
    IconButton(onClick = {
        if (vm.syncStatus != SyncStatus.SYNCING) {
            if (vm.syncStatus == SyncStatus.DISCONNECTED) vm.connectGoogleDrive {} else vm.syncNow()
        }
    }) {
        Icon(
            icon, "Sync now",
            tint = tint,
            modifier = Modifier.rotate(if (vm.syncStatus == SyncStatus.SYNCING) angle else 0f),
        )
    }
}
