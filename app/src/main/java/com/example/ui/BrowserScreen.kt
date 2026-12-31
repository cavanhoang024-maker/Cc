package com.example.ui

import android.Manifest
import android.os.Build
import android.view.ViewGroup
import android.widget.FrameLayout
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.VerticalDivider
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.R
import com.example.browser.AuthFlowState
import com.example.browser.AuthStep
import com.example.browser.IsolatedWebViewPool
import com.example.browser.VmosAuthAutomationScript
import com.example.browser.WebTabCallbacks
import com.example.notifications.VaultNotificationHelper
import com.example.ui.components.AccountsSummaryContent
import com.example.ui.components.AllTabsHiddenCommandCard
import com.example.ui.components.BatchCreateTabsDialog
import com.example.ui.components.BrowserBottomDock
import com.example.ui.components.CaptchaFocusStage
import com.example.ui.components.ConfirmBatchDeleteDialog
import com.example.ui.components.ConfirmCloseTabDialog
import com.example.ui.components.ConfirmResetSessionDialog
import com.example.ui.components.FloatingCaptchaQueueBanner
import com.example.ui.components.FloatingOtpChip
import com.example.ui.components.FlowConfigDialog
import com.example.ui.components.HiddenTabsSheetContent
import com.example.ui.components.IntegratedProgressStrip
import com.example.ui.components.LockedAddressTopBar
import com.example.ui.components.MultiTabWorkspace
import com.example.ui.components.QuickTabControlStrip
import com.example.ui.components.RenameTabDialog
import com.example.ui.components.TabProfileSheetContent
import com.example.ui.components.TabSwitcherContent
import com.example.ui.components.TempMailDrawerContent
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BrowserScreen(
    viewModel: MainBrowserViewModel,
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val darkTheme = isSystemInDarkTheme()
    val snackbarHostState = remember { SnackbarHostState() }
    val lifecycleOwner = LocalLifecycleOwner.current
    val lockInfoMessage = stringResource(R.string.domain_lock_info)

    val notificationPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission(),
    ) { granted ->
        viewModel.setNotificationsEnabled(granted)
        if (granted) VaultNotificationHelper.ensureChannel(context)
    }

    // Keep one isolated multi-profile WebView instance per tab across recompositions
    val webViewPool = remember(context) {
        IsolatedWebViewPool(
            context = context,
            callbacks = WebTabCallbacks(
                onPageStarted = { tabId, url -> viewModel.onPageStarted(tabId, url) },
                onPageFinished = { tabId, url, back, fwd ->
                    viewModel.onPageFinished(tabId, url, back, fwd)
                },
                onProgressChanged = { tabId, progress ->
                    viewModel.onProgressChanged(tabId, progress)
                },
                onDomainBlocked = { _ -> viewModel.onDomainBlocked() },
                onRendererCrashed = { tabId -> viewModel.onRendererCrashed(tabId) },
            ),
        )
    }

    LaunchedEffect(webViewPool.isMultiProfileSupported) {
        viewModel.setMultiProfileSupported(webViewPool.isMultiProfileSupported)
    }

    // Pause/resume temp mail polling with Activity lifecycle
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_RESUME -> viewModel.setForeground(true)
                Lifecycle.Event.ON_PAUSE -> viewModel.setForeground(false)
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            webViewPool.destroyAllWithoutDeletingData()
        }
    }

    // Display one-shot Snackbar notifications
    LaunchedEffect(state.snackbarMessage) {
        val msg = state.snackbarMessage ?: return@LaunchedEffect
        snackbarHostState.showSnackbar(msg)
        viewModel.clearSnackbar()
    }

    // Auto-dismiss inline Focus Stage transition notice after 2.2s
    LaunchedEffect(state.stageTransitionNotice) {
        if (state.stageTransitionNotice.isNullOrBlank()) return@LaunchedEffect
        delay(2_200L)
        viewModel.clearStageTransitionNotice()
    }

    // Smart Back navigation inside focus stage / sheets / multi-tab / sub-views / WebView
    BackHandler(
        enabled = state.focusedCaptchaTabId != null ||
            state.selectedMessage != null ||
            state.isInboxOpen ||
            state.isHiddenTabsSheetOpen ||
            state.isAccountsSummaryOpen ||
            state.isTabSwitcherOpen ||
            state.isMultiTabMode ||
            state.canGoBack,
    ) {
        when {
            state.focusedCaptchaTabId != null -> viewModel.minimizeCaptchaStage()
            state.selectedMessage != null -> viewModel.closeMessageDetail()
            state.isInboxOpen -> viewModel.closeInbox()
            state.isHiddenTabsSheetOpen -> viewModel.closeHiddenTabsSheet()
            state.isAccountsSummaryOpen -> viewModel.closeAccountsSummary()
            state.isTabSwitcherOpen -> viewModel.closeTabSwitcher()
            state.isMultiTabMode && state.isSelectionMode -> viewModel.clearSelection()
            state.isMultiTabMode -> viewModel.toggleMultiTabMode()
            activeTabIdForBack(state) != null && state.canGoBack -> {
                webViewPool.goBack(activeTabIdForBack(state)!!)
            }
        }
    }

    val activeTab = state.activeTab
    val activeFlow = state.activeAuthFlow
    val hasAnyRunningFlow = state.runningFlowsCount > 0

    // Parallel Smart Auth Flow DOM controller loop (staggered round-robin to prevent lag & rate-limit spikes)
    LaunchedEffect(hasAnyRunningFlow) {
        if (!hasAnyRunningFlow) return@LaunchedEffect
        val lastDomCheckAt = mutableMapOf<String, Long>()

        while (isActive) {
            val latestState = viewModel.uiState.value
            val runningEntries = latestState.authFlows.entries.filter { it.value.isRunning }
            if (runningEntries.isEmpty()) break

            val pollInterval = latestState.flowPollIntervalMs.coerceIn(750L, 3000L)
            val staggerDelayMs = if (runningEntries.size > 1) {
                (pollInterval / runningEntries.size).coerceIn(180L, 650L)
            } else {
                0L
            }
            var processedAny = false

            for ((tabId, flow) in runningEntries) {
                if (!isActive) break
                val tab = latestState.tabs.firstOrNull { it.id == tabId } ?: continue
                val now = System.currentTimeMillis()
                if (flow.cooldownUntilMs > now) continue

                val webView = webViewPool.getExistingWebView(tab.id)
                    ?: webViewPool.getOrCreateWebView(tab, darkTheme)

                when (flow.currentStep) {
                    AuthStep.FILLING_EMAIL -> {
                        val email = tab.emailAddress
                        if (!email.isNullOrBlank()) {
                            processedAny = true
                            lastDomCheckAt[tabId] = now
                            VmosAuthAutomationScript.fillEmailAndVerify(webView, email) { ok, actual ->
                                viewModel.onFlowEmailFilled(tabId, ok, actual)
                            }
                        }
                    }
                    AuthStep.SUBMITTING_LOGIN -> {
                        if (!flow.didClickLoginOnce && viewModel.canPerformSubmitAction()) {
                            processedAny = true
                            lastDomCheckAt[tabId] = now
                            viewModel.markSubmitActionPerformed()
                            VmosAuthAutomationScript.clickPrimaryLoginButton(webView) { clicked ->
                                viewModel.onFlowLoginClicked(tabId, clicked)
                            }
                        }
                    }
                    AuthStep.CHECKING_CAPTCHA,
                    AuthStep.WAITING_USER_CAPTCHA,
                    AuthStep.RETRYING_SEND_CODE,
                    AuthStep.WAITING_OTP_MAIL -> {
                        val freshOtp = viewModel.findFreshOtpForActiveFlow(tabId)
                        if (freshOtp != null) {
                            processedAny = true
                            lastDomCheckAt[tabId] = now
                            viewModel.beginFillingOtp(tabId, freshOtp)
                            VmosAuthAutomationScript.fillOtpIntoCodeCells(webView, freshOtp) { result ->
                                viewModel.onFlowOtpFilled(tabId, freshOtp, result)
                            }
                        } else {
                            val minDomGapMs = if (flow.currentStep == AuthStep.WAITING_OTP_MAIL) 2_500L else 0L
                            if (now - (lastDomCheckAt[tabId] ?: 0L) >= minDomGapMs) {
                                processedAny = true
                                lastDomCheckAt[tabId] = now
                                VmosAuthAutomationScript.inspectDom(webView) { snapshot ->
                                    viewModel.evaluateFlowDomSnapshot(tabId, snapshot) { isRetry, isReopen ->
                                        VmosAuthAutomationScript.clickSendCodeLink(webView) { clicked ->
                                            viewModel.onFlowSendCodeClicked(tabId, clicked, isRetry, snapshot, isReopen)
                                        }
                                    }
                                }
                            }
                        }
                    }
                    else -> Unit
                }
                if (staggerDelayMs > 0L) {
                    delay(staggerDelayMs)
                }
            }

            if (runningEntries.size <= 1) {
                delay(pollInterval)
            } else if (!processedAny) {
                delay(400L)
            } else {
                delay(120L)
            }
        }
    }

    val triggerFillEmail: () -> Unit = {
        val tab = activeTab
        val email = tab?.emailAddress
        if (tab == null || email.isNullOrBlank()) {
            viewModel.notifyEmailNotReady()
        } else {
            if (state.isInboxOpen) viewModel.closeInbox()
            webViewPool.fillEmailIntoActiveForm(tab.id, email) { result ->
                viewModel.onFillEmailResult(result)
            }
        }
    }

    val triggerAutoFlow: () -> Unit = {
        val tab = activeTab
        if (tab != null) {
            if (activeFlow.isRunning) {
                viewModel.stopAutoFlow(tab.id)
            } else {
                if (state.isInboxOpen) viewModel.closeInbox()
                viewModel.startAutoFlow(tab.id)
            }
        }
    }

    BoxWithConstraints(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background),
    ) {
        val isExpanded = maxWidth >= 840.dp

        Box(modifier = Modifier.fillMaxSize()) {
            // Invisible background keep-alive host: keeps only actively running/queued WebViews
            // attached and executing JS/timers while leaving idle hidden tabs unloaded to save RAM.
            if (!state.isMultiTabMode || state.isCompactMultiTabMode) {
                val keepAliveTabs = state.tabs.filter { tab ->
                    val isShownInSingleMode = !state.isMultiTabMode && tab.id == activeTab?.id
                    !isShownInSingleMode &&
                        tab.id != state.focusedCaptchaTabId &&
                        (state.authFlows[tab.id]?.isRunning == true || state.captchaQueue.contains(tab.id))
                }
                if (keepAliveTabs.isNotEmpty()) {
                    Box(modifier = Modifier.width(390.dp).fillMaxHeight().alpha(0f)) {
                        keepAliveTabs.forEach { bgTab ->
                            androidx.compose.runtime.key(bgTab.id) {
                                AndroidView(
                                    modifier = Modifier.fillMaxSize(),
                                    factory = { ctx ->
                                        FrameLayout(ctx).apply {
                                            layoutParams = ViewGroup.LayoutParams(
                                                ViewGroup.LayoutParams.MATCH_PARENT,
                                                ViewGroup.LayoutParams.MATCH_PARENT,
                                            )
                                            descendantFocusability = ViewGroup.FOCUS_BLOCK_DESCENDANTS
                                        }
                                    },
                                    update = { container ->
                                        val _resetVersion = state.webViewResetCounter
                                        if (_resetVersion < 0) return@AndroidView
                                        val bgWebView = webViewPool.getOrCreateWebView(bgTab, darkTheme)
                                        bgWebView.descendantFocusability = ViewGroup.FOCUS_BLOCK_DESCENDANTS
                                        bgWebView.clearFocus()
                                        if (container.childCount != 1 || container.getChildAt(0) !== bgWebView) {
                                            (bgWebView.parent as? ViewGroup)?.removeView(bgWebView)
                                            container.removeAllViews()
                                            bgWebView.scaleX = 1f
                                            bgWebView.scaleY = 1f
                                            bgWebView.translationX = 0f
                                            bgWebView.translationY = 0f
                                            container.addView(
                                                bgWebView,
                                                FrameLayout.LayoutParams(
                                                    ViewGroup.LayoutParams.MATCH_PARENT,
                                                    ViewGroup.LayoutParams.MATCH_PARENT,
                                                ),
                                            )
                                        }
                                        bgWebView.onResume()
                                        bgWebView.resumeTimers()
                                    },
                                )
                            }
                        }
                    }
                }
            }

            if (state.isMultiTabMode) {
                MultiTabWorkspace(
                    tabs = state.tabs,
                    activeTabId = state.activeTabId,
                    authFlows = state.authFlows,
                    tabProgress = state.tabProgress,
                    captchaQueue = state.captchaQueue,
                    pendingStartQueue = state.pendingStartQueue,
                    focusedCaptchaTabId = state.focusedCaptchaTabId,
                    maxConcurrentFlows = state.maxConcurrentFlows,
                    globalCooldownUntilMs = state.globalCooldownUntilMs,
                    isMultiProfileSupported = state.isMultiProfileSupported,
                    notificationsEnabled = state.notificationsEnabled,
                    isCompactMode = state.isCompactMultiTabMode,
                    webViewPool = webViewPool,
                    webViewResetCounter = state.webViewResetCounter,
                    darkTheme = darkTheme,
                    isExpandedScreen = isExpanded,
                    isSelectionMode = state.isSelectionMode,
                    selectedTabIds = state.selectedTabIds,
                    onExitMultiTab = { viewModel.toggleMultiTabMode() },
                    onStartAll = { viewModel.startAllAutoFlows() },
                    onStopAll = { viewModel.stopAllAutoFlows() },
                    onSkipCooldown = { viewModel.skipGlobalCooldown() },
                    onCycleConcurrency = { viewModel.openFlowConfigDialog() },
                    onToggleCompactMode = { viewModel.toggleCompactMultiTabMode() },
                    onToggleSelectionMode = { viewModel.toggleSelectionMode() },
                    onToggleTabSelected = { viewModel.toggleTabSelected(it) },
                    onSelectAllFiltered = { viewModel.selectAllTabs(it) },
                    onClearSelection = { viewModel.clearSelection() },
                    onBatchStartFlows = { viewModel.batchStartSelectedFlows() },
                    onBatchStopFlows = { viewModel.batchStopSelectedFlows() },
                    onBatchHideTabs = { viewModel.batchHideSelectedTabs() },
                    onBatchUnhideTabs = { viewModel.batchUnhideSelectedTabs() },
                    onBatchWipeWebOnly = {
                        viewModel.batchWipeSelectedWebOnly { resetTab ->
                            webViewPool.clearTabCacheAndStorage(resetTab, darkTheme)
                        }
                    },
                    onRequestBatchDelete = { viewModel.requestBatchDeleteSelected() },
                    onOpenBatchCreate = { viewModel.openBatchCreateDialog() },
                    onOpenAccountsSummary = { viewModel.openAccountsSummary() },
                    onToggleNotifications = {
                        if (state.notificationsEnabled) {
                            viewModel.setNotificationsEnabled(false)
                        } else if (
                            Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                            !VaultNotificationHelper.hasPermission(context)
                        ) {
                            notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                        } else {
                            VaultNotificationHelper.ensureChannel(context)
                            viewModel.setNotificationsEnabled(true)
                        }
                    },
                    onCreateNewTab = { viewModel.createNewTab() },
                    onOpenTabFull = { viewModel.openTabFromGrid(it) },
                    onOpenTabProfile = { viewModel.openTabProfileSheet(it) },
                    onOpenInboxForTab = { viewModel.openInboxForTab(it) },
                    onToggleTabFlow = { tabId ->
                        val isActiveOrQueued = state.authFlows[tabId]?.isRunning == true ||
                            state.pendingStartQueue.contains(tabId)
                        if (isActiveOrQueued) viewModel.stopAutoFlow(tabId) else viewModel.startAutoFlow(tabId)
                    },
                    onToggleTabDesktop = { tab ->
                        val next = !tab.isDesktopMode
                        viewModel.toggleDesktopMode(tab.id, next)
                        webViewPool.applyDesktopMode(tab.id, next)
                    },
                    onToggleTabPinned = { tab -> viewModel.toggleTabPinned(tab) },
                    onToggleTabCompleted = { tab ->
                        viewModel.toggleTabCompleted(tab.id, !tab.isCompleted)
                    },
                    onToggleTabHidden = { tab ->
                        if (tab.isHidden) viewModel.unhideTab(tab.id, focusNow = false)
                        else viewModel.hideTab(tab.id, startAutoIfIdle = false)
                    },
                    onHideCompletedTabs = { viewModel.hideCompletedTabs() },
                    onFreeIdleRam = {
                        val keepIds = buildSet {
                            state.activeTabId?.let { add(it) }
                            state.focusedCaptchaTabId?.let { add(it) }
                            state.authFlows.filterValues { it.isRunning }.keys.forEach { add(it) }
                        }
                        val freed = webViewPool.unloadIdleWebViews(keepIds)
                        viewModel.notifyFreedRam(freed)
                    },
                    onWipeCompletedTabs = {
                        viewModel.wipeCompletedTabsWebOnly { resetTab ->
                            webViewPool.clearTabCacheAndStorage(resetTab, darkTheme)
                        }
                    },
                    onUnhideAllHidden = { viewModel.unhideAllTabs() },
                    onQuickWipeWebOnly = { tab ->
                        viewModel.quickWipeTabWebOnly(tab) { resetTab ->
                            webViewPool.clearTabCacheAndStorage(resetTab, darkTheme)
                        }
                    },
                    onRenameTab = { viewModel.requestRenameTab(it) },
                    onResetTabSession = { viewModel.requestResetSession(it) },
                    onCopyOtp = { viewModel.copyOtp(it) },
                    onFocusCaptcha = { viewModel.focusCaptchaTab(it) },
                    onCloseTab = { viewModel.requestCloseTab(it) },
                )
            } else {
            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .background(MaterialTheme.colorScheme.background),
            ) {
                // Main locked browser column
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .imePadding(),
                ) {
                    LockedAddressTopBar(
                        tabLabel = activeTab?.label ?: "Đang ẩn (${state.hiddenTabs.size})",
                        currentUrl = state.currentUrl,
                        isLoading = state.isPageLoading,
                        progress = state.loadProgress,
                        captchaQueueCount = state.captchaQueue.size,
                        onGoHome = { activeTab?.let { webViewPool.goHome(it.id) } },
                        onReload = { activeTab?.let { webViewPool.reload(it.id) } },
                        onToggleMultiTab = { viewModel.toggleMultiTabMode() },
                        onTapLockPill = {
                            viewModel.onDomainInfoRequested(lockInfoMessage)
                        },
                    )

                    // Direct Quick Tab Strip: switch tabs, hide active tab to auto-run silently, view hidden, quick wipe
                    QuickTabControlStrip(
                        visibleTabs = state.visibleTabs,
                        hiddenTabs = state.hiddenTabs,
                        hiddenRunningCount = state.hiddenRunningCount,
                        activeTab = activeTab,
                        authFlows = state.authFlows,
                        captchaQueue = state.captchaQueue,
                        pendingStartQueue = state.pendingStartQueue,
                        completedTabsCount = state.completedTabsCount,
                        onSelectTab = { viewModel.selectTab(it) },
                        onCreateTab = { viewModel.createNewTab() },
                        onOpenCaptchaStage = { activeTab?.let { viewModel.focusCaptchaTab(it.id) } },
                        onHideActiveTab = { activeTab?.let { viewModel.hideTab(it.id, startAutoIfIdle = false) } },
                        onOpenHiddenTabs = { viewModel.openHiddenTabsSheet() },
                        onQuickWipeWebOnly = {
                            activeTab?.let { tab ->
                                viewModel.quickWipeTabWebOnly(tab) { resetTab ->
                                    webViewPool.clearTabWebOnly(resetTab, darkTheme)
                                }
                            }
                        },
                        onResetWithNewMail = { activeTab?.let { viewModel.requestResetSession(it) } },
                        onWipeCompletedTabs = {
                            viewModel.wipeCompletedTabsWebOnly { resetTab ->
                                webViewPool.clearTabWebOnly(resetTab, darkTheme)
                            }
                        },
                    )

                    // Sleek integrated 6-segment progress strip directly below top bar (never blocks CAPTCHA!)
                    if (activeTab != null) {
                        IntegratedProgressStrip(
                            flowState = activeFlow,
                            onToggleExpand = { viewModel.toggleFlowHudExpanded(activeTab.id) },
                            onStop = { viewModel.stopAutoFlow(activeTab.id) },
                            onRestart = { viewModel.startAutoFlow(activeTab.id) },
                            onDismiss = { viewModel.dismissFlowHud(activeTab.id) },
                            onCopyOtp = { viewModel.copyOtp(it) },
                        )
                    }

                    // Isolated WebView viewport (releases ownership cleanly when hoisted to CaptchaFocusStage)
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxWidth()
                            .background(MaterialTheme.colorScheme.surface),
                    ) {
                        val activeIsHoisted = activeTab != null && state.focusedCaptchaTabId == activeTab.id
                        if (activeTab == null && state.hiddenTabs.isNotEmpty()) {
                            AllTabsHiddenCommandCard(
                                hiddenTabs = state.hiddenTabs,
                                authFlows = state.authFlows,
                                captchaQueue = state.captchaQueue,
                                pendingStartQueue = state.pendingStartQueue,
                                onUnhideTab = { viewModel.unhideTab(it, focusNow = true) },
                                onUnhideAll = { viewModel.unhideAllTabs() },
                                onToggleFlow = { tabId ->
                                    val isActiveOrQueued = state.authFlows[tabId]?.isRunning == true ||
                                        state.pendingStartQueue.contains(tabId)
                                    if (isActiveOrQueued) viewModel.stopAutoFlow(tabId) else viewModel.startAutoFlow(tabId)
                                },
                                onStartAll = { viewModel.startAllAutoFlows() },
                                onStopAll = { viewModel.stopAllAutoFlows() },
                                onCreateNewTab = { viewModel.createNewTabAndFocus() },
                                onQuickWipeTab = { tab ->
                                    viewModel.quickWipeTabWebOnly(tab) { resetTab ->
                                        webViewPool.clearTabWebOnly(resetTab, darkTheme)
                                    }
                                },
                                onCopyOtp = { viewModel.copyOtp(it) },
                                onFocusCaptcha = { viewModel.focusCaptchaTab(it) },
                            )
                        } else if (activeTab == null || activeIsHoisted) {
                            CircularProgressIndicator(
                                modifier = Modifier.align(Alignment.Center),
                                color = MaterialTheme.colorScheme.primary,
                            )
                        } else {
                            AndroidView(
                                modifier = Modifier.fillMaxSize(),
                                factory = { ctx ->
                                    FrameLayout(ctx).apply {
                                        layoutParams = ViewGroup.LayoutParams(
                                            ViewGroup.LayoutParams.MATCH_PARENT,
                                            ViewGroup.LayoutParams.MATCH_PARENT,
                                        )
                                    }
                                },
                                update = { container ->
                                    // Reading reset counter ensures AndroidView reattaches newly recreated WebView after reset/crash
                                    val _resetVersion = state.webViewResetCounter
                                    if (_resetVersion < 0) return@AndroidView
                                    val targetWebView = webViewPool.getOrCreateWebView(activeTab, darkTheme)
                                    targetWebView.descendantFocusability = ViewGroup.FOCUS_AFTER_DESCENDANTS
                                    targetWebView.visibility = android.view.View.VISIBLE
                                    if (container.childCount != 1 || container.getChildAt(0) !== targetWebView) {
                                        (targetWebView.parent as? ViewGroup)?.removeView(targetWebView)
                                        container.removeAllViews()
                                        // Reset any mini-grid scale back to crisp 1:1 native scale
                                        targetWebView.scaleX = 1f
                                        targetWebView.scaleY = 1f
                                        targetWebView.pivotX = 0f
                                        targetWebView.pivotY = 0f
                                        targetWebView.translationX = 0f
                                        targetWebView.translationY = 0f
                                        container.addView(
                                            targetWebView,
                                            FrameLayout.LayoutParams(
                                                ViewGroup.LayoutParams.MATCH_PARENT,
                                                ViewGroup.LayoutParams.MATCH_PARENT,
                                            ),
                                        )
                                        targetWebView.onResume()
                                        targetWebView.requestLayout()
                                    } else {
                                        val lp = targetWebView.layoutParams
                                        if (lp == null || lp.width != ViewGroup.LayoutParams.MATCH_PARENT || lp.height != ViewGroup.LayoutParams.MATCH_PARENT) {
                                            targetWebView.layoutParams = FrameLayout.LayoutParams(
                                                ViewGroup.LayoutParams.MATCH_PARENT,
                                                ViewGroup.LayoutParams.MATCH_PARENT,
                                            )
                                        }
                                        targetWebView.scaleX = 1f
                                        targetWebView.scaleY = 1f
                                        targetWebView.translationX = 0f
                                        targetWebView.translationY = 0f
                                        targetWebView.onResume()
                                    }
                                },
                            )
                        }

                        // Compact floating OTP copy pill when a code arrives outside active flow
                        FloatingOtpChip(
                            visible = !state.isInboxOpen &&
                                !isExpanded &&
                                !activeFlow.showHud &&
                                state.messages.any { !it.isRead && !it.extractedOtp.isNullOrBlank() },
                            otpCode = state.latestOtp,
                            onCopyOtp = { viewModel.copyOtp(it) },
                            modifier = Modifier
                                .align(Alignment.BottomCenter)
                                .padding(bottom = 14.dp),
                        )
                    }

                    BrowserBottomDock(
                        tabCount = state.tabs.size,
                        hiddenTabCount = state.hiddenTabs.size,
                        runningFlowsCount = state.runningFlowsCount,
                        unreadMailCount = activeTab?.unreadCount ?: 0,
                        isInboxOpen = state.isInboxOpen || isExpanded,
                        isAutoFlowRunning = activeFlow.isRunning,
                        hasEmailReady = !activeTab?.emailAddress.isNullOrBlank(),
                        hasActiveTab = activeTab != null,
                        canGoBack = state.canGoBack,
                        canGoForward = state.canGoForward,
                        isDesktopMode = activeTab?.isDesktopMode == true,
                        onStartAutoFlow = triggerAutoFlow,
                        onToggleAutoAll = {
                            if (state.runningFlowsCount > 0 || state.pendingStartQueue.isNotEmpty()) {
                                viewModel.stopAllAutoFlows()
                            } else {
                                viewModel.startAllAutoFlows()
                            }
                        },
                        onOpenInbox = {
                            if (isExpanded) {
                                viewModel.refreshInbox()
                            } else {
                                viewModel.openInbox()
                            }
                        },
                        onOpenTabs = { viewModel.openTabSwitcher() },
                        onGoBack = { activeTab?.let { webViewPool.goBack(it.id) } },
                        onGoForward = { activeTab?.let { webViewPool.goForward(it.id) } },
                        onToggleDesktopMode = {
                            activeTab?.let { tab ->
                                val next = !tab.isDesktopMode
                                viewModel.toggleDesktopMode(tab.id, next)
                                webViewPool.applyDesktopMode(tab.id, next)
                            }
                        },
                        onHideActiveTab = {
                            activeTab?.let { viewModel.hideTab(it.id, startAutoIfIdle = false) }
                        },
                        onUnhideAllTabs = { viewModel.unhideAllTabs() },
                        onQuickWipeWebOnly = {
                            activeTab?.let { tab ->
                                viewModel.quickWipeTabWebOnly(tab) { resetTab ->
                                    webViewPool.clearTabWebOnly(resetTab, darkTheme)
                                }
                            }
                        },
                        onRenameTab = { activeTab?.let { viewModel.requestRenameTab(it) } },
                        onResetSession = { activeTab?.let { viewModel.requestResetSession(it) } },
                        onShowLockInfo = { viewModel.onDomainInfoRequested(lockInfoMessage) },
                    )
                }

                // Expanded / Tablet Supporting Pane keeps Temp Mail visible alongside WebView
                if (isExpanded) {
                    VerticalDivider(
                        thickness = 1.dp,
                        color = MaterialTheme.colorScheme.outlineVariant,
                    )
                    Surface(
                        modifier = Modifier
                            .width(380.dp)
                            .fillMaxHeight(),
                        color = MaterialTheme.colorScheme.surface,
                    ) {
                        TempMailDrawerContent(
                            activeTab = activeTab,
                            tabs = state.tabs,
                            tabMessages = state.tabMessages,
                            messages = state.messages,
                            selectedMessage = state.selectedMessage,
                            availableDomains = state.availableDomains,
                            providerHealth = state.providerHealth,
                            isProvisioning = state.isProvisioningMail,
                            isSyncing = state.isSyncingMail,
                            errorMessage = state.mailErrorMessage,
                            autoCopyOtp = state.autoCopyOtp,
                            showCloseButton = false,
                            onClose = {},
                            onSelectTab = { viewModel.switchInboxToTab(it) },
                            onCopyEmail = { viewModel.copyEmail(it) },
                            onFillEmail = { _ -> triggerFillEmail() },
                            onFillOtp = { otp ->
                                activeTab?.let { tab ->
                                    webViewPool.getExistingWebView(tab.id)?.let { wv ->
                                        VmosAuthAutomationScript.fillOtpIntoCodeCells(wv, otp) { res ->
                                            viewModel.onManualOtpFillResult(otp, res)
                                        }
                                    } ?: viewModel.copyOtp(otp)
                                }
                            },
                            onCreateNewMail = { viewModel.createNewMailForActiveTab(it) },
                            onRefresh = { viewModel.refreshInbox() },
                            onClearAllMessages = { viewModel.clearActiveTabMessages() },
                            onToggleAutoCopyOtp = { viewModel.toggleAutoCopyOtp(it) },
                            onOpenMessage = { viewModel.openMessage(it) },
                            onCloseMessageDetail = { viewModel.closeMessageDetail() },
                            onDeleteMessage = { viewModel.deleteMessage(it) },
                            onCopyOtp = { viewModel.copyOtp(it) },
                        )
                    }
                }
            }
            }

            // Floating CAPTCHA Queue restore banner when stage is minimized
            if (state.isCaptchaStageMinimized && state.captchaQueue.isNotEmpty()) {
                val nextTabLabel = state.tabs.firstOrNull { it.id == state.captchaQueue.firstOrNull() }?.label
                FloatingCaptchaQueueBanner(
                    queueCount = state.captchaQueue.size,
                    nextTabLabel = nextTabLabel,
                    onRestore = { viewModel.restoreCaptchaStage() },
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .padding(bottom = if (state.isMultiTabMode) 22.dp else 72.dp),
                )
            }

            // True 1:1 Reparented Interactive CAPTCHA Focus Stage overlay
            val focusedCaptchaTab = state.tabs.firstOrNull { it.id == state.focusedCaptchaTabId }
            val focusedCaptchaFlow = state.focusedCaptchaTabId?.let { state.authFlows[it] ?: AuthFlowState(tabId = it) }
            val queuedTabs = state.captchaQueue.mapNotNull { qId -> state.tabs.firstOrNull { it.id == qId } }
            CaptchaFocusStage(
                focusedTab = focusedCaptchaTab,
                focusedFlow = focusedCaptchaFlow,
                queueTabs = queuedTabs,
                allFlows = state.authFlows,
                transitionNotice = state.stageTransitionNotice,
                webViewPool = webViewPool,
                darkTheme = darkTheme,
                onSelectQueueTab = { viewModel.focusCaptchaTab(it) },
                onScrollToCaptcha = { tabId, showFeedbackIfMissing ->
                    val wv = webViewPool.getExistingWebView(tabId)
                    if (wv != null) {
                        VmosAuthAutomationScript.scrollToCaptcha(wv) { found ->
                            if (!found && showFeedbackIfMissing) viewModel.notifyCaptchaScrollNotFound()
                        }
                    } else if (showFeedbackIfMissing) {
                        viewModel.notifyCaptchaScrollNotFound()
                    }
                },
                onResend = { tabId ->
                    val wv = webViewPool.getExistingWebView(tabId)
                    if (wv != null) {
                        VmosAuthAutomationScript.clickCaptchaRefresh(wv) { refreshed ->
                            if (!refreshed) {
                                VmosAuthAutomationScript.clickSendCodeLink(wv) { clicked ->
                                    if (state.authFlows[tabId]?.isRunning == true) {
                                        viewModel.onFlowSendCodeClicked(tabId, clicked, isRetry = true, baselineSnapshot = null, isReopen = true)
                                    }
                                }
                            }
                        }
                    }
                },
                onDefer = { viewModel.deferCurrentCaptcha() },
                onSkipDone = { viewModel.skipOrDoneCurrentCaptcha() },
                onMinimize = { viewModel.minimizeCaptchaStage() },
            )

            // Snackbar overlay floating cleanly above bottom dock
            SnackbarHost(
                hostState = snackbarHostState,
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(bottom = 74.dp, start = 16.dp, end = 16.dp),
            )
        }
    }

    // Compact / Medium Temp Mail Modal Bottom Sheet drawer
    if (state.isInboxOpen) {
        val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        ModalBottomSheet(
            onDismissRequest = { viewModel.closeInbox() },
            sheetState = sheetState,
            containerColor = MaterialTheme.colorScheme.surface,
        ) {
            TempMailDrawerContent(
                activeTab = activeTab,
                tabs = state.tabs,
                tabMessages = state.tabMessages,
                messages = state.messages,
                selectedMessage = state.selectedMessage,
                availableDomains = state.availableDomains,
                providerHealth = state.providerHealth,
                isProvisioning = state.isProvisioningMail,
                isSyncing = state.isSyncingMail,
                errorMessage = state.mailErrorMessage,
                autoCopyOtp = state.autoCopyOtp,
                showCloseButton = true,
                onClose = { viewModel.closeInbox() },
                onSelectTab = { viewModel.switchInboxToTab(it) },
                onCopyEmail = { viewModel.copyEmail(it) },
                onFillEmail = { _ -> triggerFillEmail() },
                onFillOtp = { otp ->
                    activeTab?.let { tab ->
                        webViewPool.getExistingWebView(tab.id)?.let { wv ->
                            VmosAuthAutomationScript.fillOtpIntoCodeCells(wv, otp) { res ->
                                viewModel.onManualOtpFillResult(otp, res)
                            }
                        } ?: viewModel.copyOtp(otp)
                    }
                },
                onCreateNewMail = { viewModel.createNewMailForActiveTab(it) },
                onRefresh = { viewModel.refreshInbox() },
                onClearAllMessages = { viewModel.clearActiveTabMessages() },
                onToggleAutoCopyOtp = { viewModel.toggleAutoCopyOtp(it) },
                onOpenMessage = { viewModel.openMessage(it) },
                onCloseMessageDetail = { viewModel.closeMessageDetail() },
                onDeleteMessage = { viewModel.deleteMessage(it) },
                onCopyOtp = { viewModel.copyOtp(it) },
                modifier = Modifier.heightIn(min = 420.dp, max = 640.dp),
            )
        }
    }

    // Tab Switcher Modal Bottom Sheet
    if (state.isTabSwitcherOpen) {
        val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        ModalBottomSheet(
            onDismissRequest = { viewModel.closeTabSwitcher() },
            sheetState = sheetState,
            containerColor = MaterialTheme.colorScheme.surface,
        ) {
            TabSwitcherContent(
                tabs = state.tabs,
                activeTabId = state.activeTabId,
                authFlows = state.authFlows,
                captchaQueue = state.captchaQueue,
                pendingStartQueue = state.pendingStartQueue,
                isMultiProfileSupported = state.isMultiProfileSupported,
                onSelectTab = { tabId ->
                    val target = state.tabs.firstOrNull { it.id == tabId }
                    if (target?.isHidden == true) {
                        viewModel.unhideTab(tabId, focusNow = true)
                    } else {
                        viewModel.selectTab(tabId)
                    }
                },
                onCreateNewTab = { viewModel.createNewTab() },
                onOpenMultiTab = {
                    viewModel.closeTabSwitcher()
                    viewModel.toggleMultiTabMode()
                },
                onOpenInboxForTab = {
                    viewModel.closeTabSwitcher()
                    viewModel.openInboxForTab(it)
                },
                onOpenProfile = {
                    viewModel.closeTabSwitcher()
                    viewModel.openTabProfileSheet(it)
                },
                onTogglePinned = { viewModel.toggleTabPinned(it) },
                onCopyOtp = { viewModel.copyOtp(it) },
                onToggleTabFlow = { tabId ->
                    val isActiveOrQueued = state.authFlows[tabId]?.isRunning == true ||
                        state.pendingStartQueue.contains(tabId)
                    if (isActiveOrQueued) viewModel.stopAutoFlow(tabId) else viewModel.startAutoFlow(tabId)
                },
                onToggleTabHidden = { tab ->
                    if (tab.isHidden) viewModel.unhideTab(tab.id, focusNow = false)
                    else viewModel.hideTab(tab.id, startAutoIfIdle = false)
                },
                onUnhideAll = { viewModel.unhideAllTabs() },
                onStartAll = { viewModel.startAllAutoFlows() },
                onStopAll = { viewModel.stopAllAutoFlows() },
                onQuickWipeWebOnly = { tab ->
                    viewModel.quickWipeTabWebOnly(tab) { resetTab ->
                        webViewPool.clearTabWebOnly(resetTab, darkTheme)
                    }
                },
                onWipeCompleted = {
                    viewModel.wipeCompletedTabsWebOnly { resetTab ->
                        webViewPool.clearTabWebOnly(resetTab, darkTheme)
                    }
                },
                onRenameTab = { viewModel.requestRenameTab(it) },
                onResetSession = { viewModel.requestResetSession(it) },
                onCloseTab = { viewModel.requestCloseTab(it) },
                onDismiss = { viewModel.closeTabSwitcher() },
            )
        }
    }

    // Hidden Background Tabs Modal Bottom Sheet
    if (state.isHiddenTabsSheetOpen) {
        val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        ModalBottomSheet(
            onDismissRequest = { viewModel.closeHiddenTabsSheet() },
            sheetState = sheetState,
            containerColor = MaterialTheme.colorScheme.surface,
        ) {
            HiddenTabsSheetContent(
                hiddenTabs = state.hiddenTabs,
                authFlows = state.authFlows,
                captchaQueue = state.captchaQueue,
                pendingStartQueue = state.pendingStartQueue,
                onUnhideTab = { viewModel.unhideTab(it, focusNow = true) },
                onUnhideAll = { viewModel.unhideAllTabs() },
                onToggleFlow = { tabId ->
                    val isActiveOrQueued = state.authFlows[tabId]?.isRunning == true ||
                        state.pendingStartQueue.contains(tabId)
                    if (isActiveOrQueued) viewModel.stopAutoFlow(tabId) else viewModel.startAutoFlow(tabId)
                },
                onQuickWipeTab = { tab ->
                    viewModel.quickWipeTabWebOnly(tab) { resetTab ->
                        webViewPool.clearTabWebOnly(resetTab, darkTheme)
                    }
                },
                onCopyOtp = { viewModel.copyOtp(it) },
                onFocusCaptcha = {
                    viewModel.closeHiddenTabsSheet()
                    viewModel.focusCaptchaTab(it)
                },
                onDismiss = { viewModel.closeHiddenTabsSheet() },
            )
        }
    }

    // Completed Accounts Manager Modal Bottom Sheet
    if (state.isAccountsSummaryOpen) {
        val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        ModalBottomSheet(
            onDismissRequest = { viewModel.closeAccountsSummary() },
            sheetState = sheetState,
            containerColor = MaterialTheme.colorScheme.surface,
        ) {
            AccountsSummaryContent(
                tabs = state.tabs,
                onToggleCompleted = { tabId, completed -> viewModel.toggleTabCompleted(tabId, completed) },
                onCopyEmail = { viewModel.copyEmail(it) },
                onCopyAllEmails = { viewModel.copyAllEmails() },
                onCopyFullList = { viewModel.copyFullAccountsList() },
                onOpenTab = { tabId ->
                    viewModel.closeAccountsSummary()
                    viewModel.openTabFromGrid(tabId)
                },
                onClose = { viewModel.closeAccountsSummary() },
            )
        }
    }

    // Per-Tab Isolated Profile & Granular Storage Sheet
    val inspectTab = state.profileInspectTabId?.let { id -> state.tabs.firstOrNull { it.id == id } }
    if (inspectTab != null) {
        val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        val stats = remember(inspectTab, state.webViewResetCounter) {
            webViewPool.inspectProfileStats(inspectTab)
        }
        ModalBottomSheet(
            onDismissRequest = { viewModel.closeTabProfileSheet() },
            sheetState = sheetState,
            containerColor = MaterialTheme.colorScheme.surface,
        ) {
            TabProfileSheetContent(
                tab = inspectTab,
                stats = stats,
                onTogglePinned = { viewModel.toggleTabPinned(inspectTab) },
                onSelectGroup = { grp -> viewModel.setTabGroup(inspectTab.id, grp) },
                onSelectViewport = { preset ->
                    viewModel.setTabViewportPreset(inspectTab.id, preset) { applied ->
                        webViewPool.applyViewportPreset(inspectTab.id, applied)
                    }
                },
                onClearCookiesOnly = {
                    viewModel.clearTabCookiesOnly(inspectTab) { t ->
                        webViewPool.clearTabCookiesOnly(t)
                    }
                },
                onClearCacheAndStorage = {
                    viewModel.quickWipeTabWebOnly(inspectTab) { resetTab ->
                        webViewPool.clearTabCacheAndStorage(resetTab, darkTheme)
                    }
                    viewModel.closeTabProfileSheet()
                },
                onFullResetNewMail = {
                    viewModel.closeTabProfileSheet()
                    viewModel.requestResetSession(inspectTab)
                },
                onDismiss = { viewModel.closeTabProfileSheet() },
            )
        }
    }

    // Batch Create Isolated Tabs Dialog
    if (state.isBatchDialogOpen) {
        BatchCreateTabsDialog(
            onDismiss = { viewModel.closeBatchCreateDialog() },
            onConfirm = { count, prefix, autoStart ->
                viewModel.createBatchTabs(count, prefix, autoStart)
            },
        )
    }

    // Custom Flow & Hidden-Tab Automation Config Dialog
    if (state.isFlowConfigDialogOpen) {
        FlowConfigDialog(
            currentMaxConcurrent = state.maxConcurrentFlows,
            currentPollIntervalMs = state.flowPollIntervalMs,
            currentMinSubmitGapMs = state.minSubmitGapMs,
            currentAutoStartOnHide = state.autoStartOnHide,
            currentAutoPopupCaptchaFromHidden = state.autoPopupCaptchaFromHidden,
            onDismiss = { viewModel.closeFlowConfigDialog() },
            onSave = { maxConcurrent, pollMs, submitGapMs, autoStartOnHide, autoPopup ->
                viewModel.saveFlowConfig(maxConcurrent, pollMs, submitGapMs, autoStartOnHide, autoPopup)
            },
        )
    }

    // Multi-Select Batch Delete Confirmation Dialog
    if (state.showBatchDeleteConfirm && state.selectedTabIds.isNotEmpty()) {
        ConfirmBatchDeleteDialog(
            selectedCount = state.selectedTabIds.size,
            onDismiss = { viewModel.dismissBatchDeleteDialog() },
            onConfirm = {
                viewModel.confirmBatchDeleteSelected { destroyed ->
                    webViewPool.destroyAndDeleteTab(destroyed)
                }
            },
        )
    }

    // Dialogs
    state.renameTargetTab?.let { target ->
        RenameTabDialog(
            tab = target,
            onDismiss = { viewModel.dismissRenameDialog() },
            onConfirm = { newName -> viewModel.confirmRenameTab(target.id, newName) },
        )
    }

    state.closeConfirmTab?.let { target ->
        ConfirmCloseTabDialog(
            tab = target,
            onDismiss = { viewModel.dismissCloseTabDialog() },
            onConfirm = {
                viewModel.confirmCloseTab(target) { destroyed ->
                    webViewPool.destroyAndDeleteTab(destroyed)
                }
            },
        )
    }

    state.resetConfirmTab?.let { target ->
        ConfirmResetSessionDialog(
            tab = target,
            onDismiss = { viewModel.dismissResetSessionDialog() },
            onConfirm = {
                viewModel.confirmResetSession(target) { resetTab ->
                    webViewPool.resetTabProfile(resetTab, darkTheme)
                }
            },
        )
    }
}

private fun activeTabIdForBack(state: BrowserUiState): String? =
    state.activeTab?.id
