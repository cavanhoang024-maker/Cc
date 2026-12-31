package com.example.ui

import android.app.Application
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.R
import com.example.browser.AuthDomSnapshot
import com.example.browser.AuthFlowState
import com.example.browser.AuthStep
import com.example.browser.CaptchaPhase
import com.example.browser.CaptchaQueuePolicy
import com.example.browser.CaptchaSignalComparator
import com.example.browser.CaptchaSignalReport
import com.example.browser.DomBaseline
import com.example.browser.FillEmailResult
import com.example.browser.FillOtpResult
import com.example.browser.FlowLogEntry
import com.example.browser.FlowMilestone
import com.example.browser.StepBadgeStatus
import com.example.data.BrowserMailRepository
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import com.example.data.SyncResult
import com.example.data.local.AppDatabase
import com.example.data.local.BrowserTabEntity
import com.example.data.local.MailMessageEntity
import com.example.data.remote.MailDomainDto
import com.example.data.remote.ProviderHealthSnapshot
import com.example.data.remote.TempMailHttpClient
import com.example.data.remote.TempMailService
import com.example.domain.DomainLockPolicy
import com.example.domain.SmartMailComparator
import com.example.notifications.VaultNotificationHelper
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

data class BrowserUiState(
    val tabs: List<BrowserTabEntity> = emptyList(),
    val activeTabId: String? = null,
    val messages: List<MailMessageEntity> = emptyList(),
    val selectedMessage: MailMessageEntity? = null,
    val availableDomains: List<MailDomainDto> = emptyList(),
    val providerHealth: List<ProviderHealthSnapshot> = emptyList(),
    val loadProgress: Int = 0,
    val isPageLoading: Boolean = false,
    val currentUrl: String = DomainLockPolicy.HOME_URL,
    val canGoBack: Boolean = false,
    val canGoForward: Boolean = false,
    val isMultiProfileSupported: Boolean = true,
    val isInboxOpen: Boolean = false,
    val isTabSwitcherOpen: Boolean = false,
    val isProvisioningMail: Boolean = false,
    val isSyncingMail: Boolean = false,
    val mailErrorMessage: String? = null,
    val autoCopyOtp: Boolean = true,
    val lastCopiedOtp: String? = null,
    val snackbarMessage: String? = null,
    val webViewResetCounter: Int = 0,
    val lastResetTabId: String? = null,
    val renameTargetTab: BrowserTabEntity? = null,
    val closeConfirmTab: BrowserTabEntity? = null,
    val resetConfirmTab: BrowserTabEntity? = null,
    val authFlows: Map<String, AuthFlowState> = emptyMap(),
    // Multi-tab workspace & FIFO CAPTCHA Focus Stage state
    val isMultiTabMode: Boolean = false,
    val captchaQueue: List<String> = emptyList(),
    val focusedCaptchaTabId: String? = null,
    val isCaptchaStageMinimized: Boolean = false,
    val priorityReopenTabIds: Set<String> = emptySet(),
    val stageTransitionNotice: String? = null,
    val tabMessages: Map<String, List<MailMessageEntity>> = emptyMap(),
    val tabProgress: Map<String, Int> = emptyMap(),
    val tabUrls: Map<String, String> = emptyMap(),
    // Concurrency limiter, batch creation, accounts summary, and alerts
    val maxConcurrentFlows: Int = 2,
    val flowPollIntervalMs: Long = 1_000L,
    val minSubmitGapMs: Long = 3_500L,
    val globalCooldownUntilMs: Long = 0L,
    val autoStartOnHide: Boolean = true,
    val autoPopupCaptchaFromHidden: Boolean = true,
    val isFlowConfigDialogOpen: Boolean = false,
    val pendingStartQueue: List<String> = emptyList(),
    val notificationsEnabled: Boolean = true,
    val isBatchDialogOpen: Boolean = false,
    val isAccountsSummaryOpen: Boolean = false,
    val isHiddenTabsSheetOpen: Boolean = false,
    val isCompactMultiTabMode: Boolean = true,
    val profileInspectTabId: String? = null,
    // Multi-select & batch operations
    val isSelectionMode: Boolean = false,
    val selectedTabIds: Set<String> = emptySet(),
    val showBatchDeleteConfirm: Boolean = false,
) {
    val visibleTabs: List<BrowserTabEntity>
        get() = tabs.filter { !it.isHidden }

    val hiddenTabs: List<BrowserTabEntity>
        get() = tabs.filter { it.isHidden }

    val hiddenRunningCount: Int
        get() = tabs.count { it.isHidden && (authFlows[it.id]?.isRunning == true || pendingStartQueue.contains(it.id)) }

    val activeTab: BrowserTabEntity?
        get() = visibleTabs.firstOrNull { it.id == activeTabId }
            ?: tabs.firstOrNull { it.id == activeTabId && !it.isHidden }
            ?: visibleTabs.firstOrNull()

    val activeAuthFlow: AuthFlowState
        get() {
            val id = activeTab?.id ?: return AuthFlowState()
            return authFlows[id] ?: AuthFlowState(tabId = id)
        }

    val runningFlowsCount: Int
        get() = authFlows.values.count { it.isRunning }

    val completedTabsCount: Int
        get() = tabs.count { it.isCompleted }

    val latestOtp: String?
        get() = SmartMailComparator.rankMessages(messages)
            .firstOrNull { !it.message.extractedOtp.isNullOrBlank() }
            ?.message?.extractedOtp

    fun queuePositionOf(tabId: String): Int {
        val idx = captchaQueue.indexOf(tabId)
        return if (idx >= 0) idx + 1 else 0
    }

    fun pendingPositionOf(tabId: String): Int {
        val idx = pendingStartQueue.indexOf(tabId)
        return if (idx >= 0) idx + 1 else 0
    }
}

class MainBrowserViewModel(application: Application) : AndroidViewModel(application) {

    private val repository = BrowserMailRepository(
        context = application.applicationContext,
        dao = AppDatabase.getInstance(application.applicationContext).browserDao(),
        mailService = TempMailService(TempMailHttpClient.httpClient),
    )

    private val _uiState = MutableStateFlow(
        BrowserUiState(
            autoCopyOtp = repository.isAutoCopyOtpEnabled(),
            maxConcurrentFlows = repository.getMaxConcurrentFlows(),
            flowPollIntervalMs = repository.getFlowPollIntervalMs().coerceAtLeast(750L),
            minSubmitGapMs = repository.getMinSubmitGapMs(),
            autoStartOnHide = repository.isAutoStartOnHideEnabled(),
            autoPopupCaptchaFromHidden = repository.isAutoPopupCaptchaFromHiddenEnabled(),
            notificationsEnabled = repository.isNotificationsEnabled(),
            isCompactMultiTabMode = repository.isCompactMultiTabEnabled(),
        )
    )
    val uiState: StateFlow<BrowserUiState> = _uiState.asStateFlow()

    private var messagesJob: Job? = null
    private var pollingJob: Job? = null
    private val pendingDequeueJobs: MutableMap<String, Job> = mutableMapOf()
    private val manualCaptchaTabIds: MutableSet<String> = mutableSetOf()
    private var lastAutoCopiedOtp: String? = null
    private var isAppInForeground: Boolean = true
    private var lastGlobalSubmitAtMs: Long = 0L

    init {
        observeTabs()
        observeAllMessages()
        viewModelScope.launch {
            val initial = repository.createInitialTabIfNeeded()
            activateTab(initial.id)
            ensureMailProvisioned(initial.id)
            loadAvailableDomains()
        }
    }

    fun setMultiProfileSupported(supported: Boolean) {
        _uiState.update { it.copy(isMultiProfileSupported = supported) }
    }

    fun setForeground(foreground: Boolean) {
        isAppInForeground = foreground
        if (foreground) {
            startPollingForActiveTab()
        } else {
            pollingJob?.cancel()
        }
    }

    private fun observeTabs() {
        viewModelScope.launch {
            repository.tabsFlow.collect { tabs ->
                _uiState.update { state ->
                    val visible = tabs.filter { !it.isHidden }
                    val resolvedActiveId = when {
                        state.activeTabId != null && visible.any { it.id == state.activeTabId } -> state.activeTabId
                        visible.isNotEmpty() -> visible.first().id
                        else -> null
                    }
                    val validIds = tabs.map { it.id }.toSet()
                    val prunedSelection = state.selectedTabIds.filterTo(linkedSetOf()) { it in validIds }
                    state.copy(
                        tabs = tabs,
                        activeTabId = resolvedActiveId,
                        selectedTabIds = prunedSelection,
                    )
                }
            }
        }
    }

    private fun activateTab(tabId: String) {
        _uiState.update { state ->
            val tab = state.tabs.firstOrNull { it.id == tabId }
            state.copy(
                activeTabId = tabId,
                selectedMessage = null,
                mailErrorMessage = null,
                currentUrl = tab?.lastKnownUrl ?: DomainLockPolicy.HOME_URL,
                loadProgress = 0,
                isPageLoading = false,
            )
        }
        viewModelScope.launch { repository.touchTab(tabId) }
        observeMessagesForTab(tabId)
        startPollingForActiveTab()
    }

    private fun observeAllMessages() {
        viewModelScope.launch {
            repository.allMessagesFlow.collect { all ->
                val grouped = all.groupBy { it.tabId }
                _uiState.update { state ->
                    val activeList = state.activeTabId?.let { grouped[it] }.orEmpty()
                    val refreshedSelected = state.selectedMessage?.let { sel ->
                        activeList.firstOrNull { it.id == sel.id } ?: sel
                    }
                    state.copy(
                        tabMessages = grouped,
                        messages = activeList,
                        selectedMessage = refreshedSelected,
                    )
                }
            }
        }
    }

    private fun observeMessagesForTab(tabId: String) {
        messagesJob?.cancel()
        // All messages are continuously observed in observeAllMessages(); just sync slice immediately.
        _uiState.update { state ->
            state.copy(
                messages = state.tabMessages[tabId].orEmpty(),
                selectedMessage = null,
            )
        }
    }

    private fun startPollingForActiveTab() {
        pollingJob?.cancel()
        if (!isAppInForeground) return

        pollingJob = viewModelScope.launch {
            delay(POLL_INTERVAL_MS)
            while (isActive && isAppInForeground) {
                val snap = _uiState.value
                val targets = linkedSetOf<String>()
                snap.activeTabId?.let { targets.add(it) }
                snap.authFlows.forEach { (id, flow) ->
                    if (flow.isRunning && (
                            flow.currentStep == AuthStep.WAITING_OTP_MAIL ||
                                flow.currentStep == AuthStep.WAITING_USER_CAPTCHA ||
                                flow.currentStep == AuthStep.RETRYING_SEND_CODE
                            )
                    ) {
                        targets.add(id)
                    }
                }
                val hasWaitingOtp = snap.authFlows.values.any {
                    it.isRunning && it.currentStep == AuthStep.WAITING_OTP_MAIL
                }

                for (targetId in targets) {
                    if (!isActive || !isAppInForeground) break
                    val tab = repository.getTabById(targetId)
                    if (!tab?.mailToken.isNullOrBlank()) {
                        if (targetId == _uiState.value.activeTabId) {
                            syncActiveTabInbox(showSpinner = false)
                        } else {
                            repository.syncMessages(targetId)
                        }
                    }
                    if (targets.size > 1) delay(1_100L)
                }
                delay(if (hasWaitingOtp) FAST_OTP_POLL_INTERVAL_MS else POLL_INTERVAL_MS)
            }
        }
    }

    fun selectTab(tabId: String) {
        if (tabId == _uiState.value.activeTabId) {
            _uiState.update { it.copy(isTabSwitcherOpen = false) }
            return
        }
        activateTab(tabId)
        _uiState.update { it.copy(isTabSwitcherOpen = false) }
        viewModelScope.launch {
            ensureMailProvisioned(tabId)
        }
    }

    fun createNewTab() {
        viewModelScope.launch {
            val newTab = repository.createNewTab()
            activateTab(newTab.id)
            _uiState.update { it.copy(isTabSwitcherOpen = false) }
            ensureMailProvisioned(newTab.id)
        }
    }

    fun requestCloseTab(tab: BrowserTabEntity) {
        _uiState.update { it.copy(closeConfirmTab = tab) }
    }

    fun dismissCloseTabDialog() {
        _uiState.update { it.copy(closeConfirmTab = null) }
    }

    fun confirmCloseTab(tab: BrowserTabEntity, onDestroyWebView: (BrowserTabEntity) -> Unit) {
        dequeueCaptchaTab(tab.id)
        _uiState.update { state ->
            state.copy(
                closeConfirmTab = null,
                authFlows = state.authFlows - tab.id,
                tabProgress = state.tabProgress - tab.id,
                tabUrls = state.tabUrls - tab.id,
                pendingStartQueue = state.pendingStartQueue - tab.id,
            )
        }
        viewModelScope.launch {
            onDestroyWebView(tab)
            repository.deleteTab(tab.id)
            val remaining = repository.getAllTabsOnce()
            if (remaining.isEmpty()) {
                val replacement = repository.createNewTab(displayIndex = 1)
                activateTab(replacement.id)
                ensureMailProvisioned(replacement.id)
            } else if (_uiState.value.activeTabId == tab.id) {
                activateTab(remaining.last().id)
            }
            promotePendingFlowIfSlotAvailable()
            showSnackbar(getApplication<Application>().getString(R.string.tab_deleted_toast))
        }
    }

    fun toggleMultiTabMode() {
        _uiState.update {
            it.copy(
                isMultiTabMode = !it.isMultiTabMode,
                isInboxOpen = false,
                isTabSwitcherOpen = false,
            )
        }
    }

    fun openTabFromGrid(tabId: String) {
        activateTab(tabId)
        _uiState.update { it.copy(isMultiTabMode = false) }
        viewModelScope.launch { ensureMailProvisioned(tabId) }
    }

    fun openInboxForTab(tabId: String) {
        activateTab(tabId)
        openInbox()
    }

    fun openBatchCreateDialog() {
        _uiState.update { it.copy(isBatchDialogOpen = true) }
    }

    fun closeBatchCreateDialog() {
        _uiState.update { it.copy(isBatchDialogOpen = false) }
    }

    fun createBatchTabs(count: Int, prefix: String, autoStart: Boolean) {
        _uiState.update { it.copy(isBatchDialogOpen = false) }
        viewModelScope.launch {
            val created = repository.createBatchTabs(count, prefix)
            showSnackbar("Đã tạo ${created.size} tab cô lập mới")
            if (autoStart) {
                created.forEach { tab -> enqueueFlowWithConcurrencyLimit(tab.id) }
            }
            // Provision emails sequentially via mutex so providers never hit 429
            created.forEach { tab ->
                ensureMailProvisioned(tab.id)
            }
        }
    }

    fun openAccountsSummary() {
        _uiState.update { it.copy(isAccountsSummaryOpen = true) }
    }

    fun closeAccountsSummary() {
        _uiState.update { it.copy(isAccountsSummaryOpen = false) }
    }

    fun toggleTabCompleted(tabId: String, completed: Boolean) {
        viewModelScope.launch { repository.toggleTabCompleted(tabId, completed) }
    }

    fun openHiddenTabsSheet() {
        _uiState.update { it.copy(isHiddenTabsSheetOpen = true, isInboxOpen = false, isTabSwitcherOpen = false) }
    }

    fun closeHiddenTabsSheet() {
        _uiState.update { it.copy(isHiddenTabsSheetOpen = false) }
    }

    /**
     * Hides a tab into the background without stopping its Auto-Registration flow.
     * Its WebView stays mounted in the invisible keep-alive host so timers & DOM automation keep running.
     */
    fun hideTab(tabId: String, startAutoIfIdle: Boolean = false) {
        val target = _uiState.value.tabs.firstOrNull { it.id == tabId } ?: return
        val nextVisible = _uiState.value.visibleTabs.firstOrNull { it.id != tabId }
        val shouldAutoStart = startAutoIfIdle || _uiState.value.autoStartOnHide
        viewModelScope.launch {
            repository.setTabHidden(tabId, true)
            val flowRunning = _uiState.value.authFlows[tabId]?.isRunning == true
            val isQueued = _uiState.value.pendingStartQueue.contains(tabId)
            if (shouldAutoStart && !target.isCompleted && !flowRunning && !isQueued) {
                enqueueFlowWithConcurrencyLimit(tabId)
            }
            if (_uiState.value.activeTabId == tabId) {
                if (nextVisible != null) {
                    activateTab(nextVisible.id)
                } else {
                    _uiState.update {
                        it.copy(
                            activeTabId = null,
                            selectedMessage = null,
                            isInboxOpen = false,
                        )
                    }
                }
            }
            val msg = if (shouldAutoStart && !target.isCompleted) {
                "Đã ẩn \"${target.label}\" — đang tự động chạy nền."
            } else {
                getApplication<Application>().getString(R.string.tab_hidden_toast, target.label)
            }
            showSnackbar(msg)
        }
    }

    fun unhideTab(tabId: String, focusNow: Boolean = true) {
        viewModelScope.launch {
            repository.setTabHidden(tabId, false)
            if (focusNow) {
                activateTab(tabId)
                _uiState.update { it.copy(isHiddenTabsSheetOpen = false, isTabSwitcherOpen = false) }
                ensureMailProvisioned(tabId)
            }
        }
    }

    fun unhideAllTabs() {
        viewModelScope.launch {
            val firstHidden = _uiState.value.hiddenTabs.firstOrNull()
            repository.unhideAllTabs()
            _uiState.update { it.copy(isHiddenTabsSheetOpen = false) }
            if (_uiState.value.activeTabId == null && firstHidden != null) {
                activateTab(firstHidden.id)
            }
            showSnackbar("Đã hiện lại tất cả các tab ẩn")
        }
    }

    fun createNewTabAndFocus() {
        viewModelScope.launch {
            val newTab = repository.createNewTab()
            activateTab(newTab.id)
            _uiState.update { it.copy(isTabSwitcherOpen = false, isHiddenTabsSheetOpen = false) }
            ensureMailProvisioned(newTab.id)
        }
    }

    fun quickWipeTabWebOnly(
        tab: BrowserTabEntity,
        onClearWebView: (BrowserTabEntity) -> Unit,
    ) {
        dequeueCaptchaTab(tab.id)
        _uiState.update { state ->
            state.copy(
                pendingStartQueue = state.pendingStartQueue - tab.id,
                authFlows = state.authFlows - tab.id,
            )
        }
        viewModelScope.launch {
            onClearWebView(tab)
            repository.resetTabWebOnly(tab.id)
            _uiState.update { state ->
                state.copy(
                    currentUrl = if (state.activeTabId == tab.id) DomainLockPolicy.HOME_URL else state.currentUrl,
                    tabUrls = state.tabUrls + (tab.id to DomainLockPolicy.HOME_URL),
                    tabProgress = state.tabProgress + (tab.id to 0),
                    webViewResetCounter = state.webViewResetCounter + 1,
                    lastResetTabId = tab.id,
                )
            }
            showSnackbar(getApplication<Application>().getString(R.string.wipe_web_done_toast))
        }
    }

    fun wipeCompletedTabsWebOnly(
        onClearWebView: (BrowserTabEntity) -> Unit,
    ) {
        val targets = _uiState.value.tabs.filter { it.isCompleted }
        if (targets.isEmpty()) {
            showSnackbar("Chưa có tab nào đánh dấu xong để dọn.")
            return
        }
        viewModelScope.launch {
            targets.forEach { tab ->
                dequeueCaptchaTab(tab.id)
                onClearWebView(tab)
                repository.resetTabWebOnly(tab.id)
            }
            _uiState.update { state ->
                val clearedIds = targets.map { it.id }.toSet()
                state.copy(
                    authFlows = state.authFlows - clearedIds,
                    pendingStartQueue = state.pendingStartQueue.filterNot { it in clearedIds },
                    webViewResetCounter = state.webViewResetCounter + 1,
                    lastResetTabId = targets.last().id,
                )
            }
            showSnackbar(
                getApplication<Application>().getString(R.string.wipe_completed_toast, targets.size)
            )
        }
    }

    fun toggleCompactMultiTabMode() {
        val next = !_uiState.value.isCompactMultiTabMode
        repository.setCompactMultiTabEnabled(next)
        _uiState.update { it.copy(isCompactMultiTabMode = next) }
    }

    fun openTabProfileSheet(tabId: String) {
        _uiState.update { it.copy(profileInspectTabId = tabId) }
    }

    fun closeTabProfileSheet() {
        _uiState.update { it.copy(profileInspectTabId = null) }
    }

    fun toggleTabPinned(tab: BrowserTabEntity) {
        val next = !tab.isPinned
        viewModelScope.launch {
            repository.setTabPinned(tab.id, next)
            showSnackbar(if (next) "Đã ghim \"${tab.label}\"" else "Đã bỏ ghim \"${tab.label}\"")
        }
    }

    fun setTabGroup(tabId: String, groupTag: String) {
        viewModelScope.launch {
            repository.setTabGroup(tabId, groupTag)
        }
    }

    fun setTabViewportPreset(tabId: String, preset: String, onApply: (String) -> Unit) {
        viewModelScope.launch {
            repository.setViewportPreset(tabId, preset)
            onApply(preset)
            val label = when (preset) {
                BrowserTabEntity.VIEWPORT_TABLET -> "Bảng"
                BrowserTabEntity.VIEWPORT_DESKTOP -> "Máy tính"
                else -> "Di động"
            }
            showSnackbar("Đã chuyển bố cục: $label")
        }
    }

    fun clearTabCookiesOnly(tab: BrowserTabEntity, onClearCookies: (BrowserTabEntity) -> Unit) {
        viewModelScope.launch {
            onClearCookies(tab)
            repository.markTabWiped(tab.id)
            showSnackbar(getApplication<Application>().getString(R.string.clear_cookies_toast, tab.label))
        }
    }

    fun hideCompletedTabs() {
        viewModelScope.launch {
            val count = repository.hideCompletedTabs()
            if (count > 0) {
                showSnackbar(getApplication<Application>().getString(R.string.hide_completed_toast, count))
            } else {
                showSnackbar("Chưa có tab nào hoàn tất để ẩn.")
            }
        }
    }

    fun notifyFreedRam(count: Int) {
        if (count > 0) {
            _uiState.update { it.copy(webViewResetCounter = it.webViewResetCounter + 1) }
        }
        val msg = if (count > 0) {
            getApplication<Application>().getString(R.string.free_ram_toast, count)
        } else {
            getApplication<Application>().getString(R.string.free_ram_none_toast)
        }
        showSnackbar(msg)
    }

    fun copyAllEmails() {
        val emails = _uiState.value.tabs.mapNotNull { it.emailAddress?.takeIf(String::isNotBlank) }
        if (emails.isEmpty()) {
            showSnackbar("Chưa có email nào để sao chép")
            return
        }
        copyToClipboard("VMOS Emails", emails.joinToString("\n"))
        showSnackbar("Đã chép ${emails.size} email")
    }

    fun copyFullAccountsList() {
        val lines = _uiState.value.tabs.map { tab ->
            val status = if (tab.isCompleted) "XONG" else "CHƯA"
            val mail = tab.emailAddress.orEmpty().ifBlank { "(chưa có mail)" }
            val otp = tab.lastOtp.orEmpty().ifBlank { "-" }
            "${tab.label} | $mail | OTP: $otp | $status"
        }
        if (lines.isEmpty()) return
        copyToClipboard("VMOS Accounts", lines.joinToString("\n"))
        showSnackbar("Đã chép danh sách ${lines.size} tài khoản")
    }

    fun openFlowConfigDialog() {
        _uiState.update { it.copy(isFlowConfigDialogOpen = true) }
    }

    fun closeFlowConfigDialog() {
        _uiState.update { it.copy(isFlowConfigDialogOpen = false) }
    }

    fun saveFlowConfig(
        maxConcurrent: Int,
        pollIntervalMs: Long,
        minSubmitGapMs: Long,
        autoStartOnHide: Boolean,
        autoPopupCaptchaFromHidden: Boolean,
    ) {
        val safeMax = maxConcurrent.coerceIn(1, 20)
        val safePoll = pollIntervalMs.coerceIn(500L, 3000L)
        val safeGap = minSubmitGapMs.coerceIn(1_000L, 15_000L)
        repository.setMaxConcurrentFlows(safeMax)
        repository.setFlowPollIntervalMs(safePoll)
        repository.setMinSubmitGapMs(safeGap)
        repository.setAutoStartOnHideEnabled(autoStartOnHide)
        repository.setAutoPopupCaptchaFromHiddenEnabled(autoPopupCaptchaFromHidden)
        _uiState.update {
            it.copy(
                maxConcurrentFlows = safeMax,
                flowPollIntervalMs = safePoll,
                minSubmitGapMs = safeGap,
                autoStartOnHide = autoStartOnHide,
                autoPopupCaptchaFromHidden = autoPopupCaptchaFromHidden,
                isFlowConfigDialogOpen = false,
            )
        }
        promotePendingFlowIfSlotAvailable()
        showSnackbar(
            getApplication<Application>().getString(R.string.flow_config_saved_toast, safeMax, safePoll)
        )
    }

    fun canPerformSubmitAction(): Boolean {
        val now = System.currentTimeMillis()
        val state = _uiState.value
        if (now < state.globalCooldownUntilMs) return false
        return (now - lastGlobalSubmitAtMs) >= state.minSubmitGapMs
    }

    fun markSubmitActionPerformed() {
        lastGlobalSubmitAtMs = System.currentTimeMillis()
    }

    fun skipGlobalCooldown() {
        _uiState.update { it.copy(globalCooldownUntilMs = 0L) }
        showSnackbar("Đã bỏ qua thời gian chờ mạng.")
    }

    fun cycleMaxConcurrentFlows() {
        openFlowConfigDialog()
    }

    // --- Multi-Select & Batch Tab Management ---

    fun toggleSelectionMode() {
        _uiState.update { state ->
            val next = !state.isSelectionMode
            state.copy(
                isSelectionMode = next,
                selectedTabIds = if (next) state.selectedTabIds else emptySet(),
            )
        }
    }

    fun toggleTabSelected(tabId: String) {
        _uiState.update { state ->
            val nextSelected = state.selectedTabIds.toMutableSet()
            if (!nextSelected.add(tabId)) {
                nextSelected.remove(tabId)
            }
            state.copy(
                isSelectionMode = true,
                selectedTabIds = nextSelected,
            )
        }
    }

    fun selectAllTabs(tabIds: List<String>) {
        _uiState.update { state ->
            val allAlreadySelected = tabIds.isNotEmpty() && tabIds.all { it in state.selectedTabIds }
            state.copy(
                isSelectionMode = true,
                selectedTabIds = if (allAlreadySelected) emptySet() else tabIds.toSet(),
            )
        }
    }

    fun clearSelection() {
        _uiState.update { it.copy(selectedTabIds = emptySet(), isSelectionMode = false) }
    }

    fun batchStartSelectedFlows() {
        val ids = _uiState.value.selectedTabIds.toList()
        if (ids.isEmpty()) return
        ids.forEach { enqueueFlowWithConcurrencyLimit(it) }
        showSnackbar(getApplication<Application>().getString(R.string.batch_started_toast, ids.size))
    }

    fun batchStopSelectedFlows() {
        val ids = _uiState.value.selectedTabIds.toSet()
        if (ids.isEmpty()) return
        _uiState.update { state ->
            state.copy(pendingStartQueue = state.pendingStartQueue.filterNot { it in ids })
        }
        ids.forEach { id ->
            if (_uiState.value.authFlows[id]?.isRunning == true) {
                stopAutoFlow(id)
            }
            dequeueCaptchaTab(id, announceNext = false)
        }
        showSnackbar(getApplication<Application>().getString(R.string.batch_stopped_toast, ids.size))
    }

    fun batchHideSelectedTabs() {
        val state = _uiState.value
        val targets = state.tabs.filter { it.id in state.selectedTabIds && !it.isHidden }
        if (targets.isEmpty()) return
        val shouldAutoStart = state.autoStartOnHide
        viewModelScope.launch {
            targets.forEach { tab ->
                repository.setTabHidden(tab.id, true)
                val flowRunning = _uiState.value.authFlows[tab.id]?.isRunning == true
                val isQueued = _uiState.value.pendingStartQueue.contains(tab.id)
                if (shouldAutoStart && !tab.isCompleted && !flowRunning && !isQueued) {
                    enqueueFlowWithConcurrencyLimit(tab.id)
                }
            }
            _uiState.update { it.copy(isSelectionMode = false, selectedTabIds = emptySet()) }
            showSnackbar(getApplication<Application>().getString(R.string.batch_hidden_toast, targets.size))
        }
    }

    fun batchUnhideSelectedTabs() {
        val state = _uiState.value
        val targets = state.tabs.filter { it.id in state.selectedTabIds && it.isHidden }
        if (targets.isEmpty()) return
        viewModelScope.launch {
            targets.forEach { repository.setTabHidden(it.id, false) }
            _uiState.update { it.copy(isSelectionMode = false, selectedTabIds = emptySet()) }
            showSnackbar(getApplication<Application>().getString(R.string.batch_unhidden_toast, targets.size))
        }
    }

    fun batchWipeSelectedWebOnly(onClearWebView: (BrowserTabEntity) -> Unit) {
        val state = _uiState.value
        val targets = state.tabs.filter { it.id in state.selectedTabIds }
        if (targets.isEmpty()) return
        val clearedIds = targets.map { it.id }.toSet()
        viewModelScope.launch {
            targets.forEach { tab ->
                dequeueCaptchaTab(tab.id, announceNext = false)
                onClearWebView(tab)
                repository.resetTabWebOnly(tab.id)
            }
            _uiState.update { s ->
                s.copy(
                    authFlows = s.authFlows - clearedIds,
                    pendingStartQueue = s.pendingStartQueue.filterNot { it in clearedIds },
                    webViewResetCounter = s.webViewResetCounter + 1,
                    lastResetTabId = targets.last().id,
                    isSelectionMode = false,
                    selectedTabIds = emptySet(),
                )
            }
            showSnackbar(getApplication<Application>().getString(R.string.batch_wiped_toast, targets.size))
        }
    }

    fun requestBatchDeleteSelected() {
        if (_uiState.value.selectedTabIds.isEmpty()) return
        _uiState.update { it.copy(showBatchDeleteConfirm = true) }
    }

    fun dismissBatchDeleteDialog() {
        _uiState.update { it.copy(showBatchDeleteConfirm = false) }
    }

    fun confirmBatchDeleteSelected(onDestroyWebView: (BrowserTabEntity) -> Unit) {
        val state = _uiState.value
        val targets = state.tabs.filter { it.id in state.selectedTabIds }
        if (targets.isEmpty()) {
            _uiState.update { it.copy(showBatchDeleteConfirm = false) }
            return
        }
        val deletedIds = targets.map { it.id }.toSet()
        deletedIds.forEach { id -> dequeueCaptchaTab(id, announceNext = false) }
        _uiState.update { s ->
            s.copy(
                showBatchDeleteConfirm = false,
                isSelectionMode = false,
                selectedTabIds = emptySet(),
                authFlows = s.authFlows - deletedIds,
                tabProgress = s.tabProgress - deletedIds,
                tabUrls = s.tabUrls - deletedIds,
                pendingStartQueue = s.pendingStartQueue.filterNot { it in deletedIds },
            )
        }
        viewModelScope.launch {
            targets.forEach { tab ->
                onDestroyWebView(tab)
                repository.deleteTab(tab.id)
            }
            val remaining = repository.getAllTabsOnce()
            if (remaining.isEmpty()) {
                val replacement = repository.createNewTab(displayIndex = 1)
                activateTab(replacement.id)
                ensureMailProvisioned(replacement.id)
            } else if (_uiState.value.activeTabId == null || _uiState.value.activeTabId in deletedIds) {
                val nextActive = remaining.firstOrNull { !it.isHidden } ?: remaining.first()
                activateTab(nextActive.id)
            }
            promotePendingFlowIfSlotAvailable()
            showSnackbar(getApplication<Application>().getString(R.string.batch_deleted_toast, targets.size))
        }
    }

    fun setNotificationsEnabled(enabled: Boolean) {
        repository.setNotificationsEnabled(enabled)
        _uiState.update { it.copy(notificationsEnabled = enabled) }
        showSnackbar(if (enabled) "Đã bật thông báo CAPTCHA & OTP" else "Đã tắt thông báo")
    }

    fun startAllAutoFlows() {
        val tabs = _uiState.value.tabs
        if (tabs.isEmpty()) return
        val incomplete = tabs.filter { !it.isCompleted }
        val targets = if (incomplete.isNotEmpty()) incomplete else tabs
        targets.forEach { tab -> enqueueFlowWithConcurrencyLimit(tab.id) }
        val limit = _uiState.value.maxConcurrentFlows
        val queued = _uiState.value.pendingStartQueue.size
        showSnackbar(
            if (queued > 0) {
                "Đang chạy $limit luồng, $queued tab chờ đến lượt"
            } else {
                "Đã chạy tự động trên ${targets.size} tab"
            }
        )
    }

    fun stopAllAutoFlows() {
        val runningIds = _uiState.value.authFlows.filterValues { it.isRunning }.keys.toList()
        _uiState.update {
            it.copy(
                pendingStartQueue = emptyList(),
                captchaQueue = emptyList(),
                focusedCaptchaTabId = null,
                isCaptchaStageMinimized = false,
            )
        }
        runningIds.forEach { stopAutoFlow(it) }
        showSnackbar("Đã dừng tất cả tiến trình")
    }

    private fun enqueueFlowWithConcurrencyLimit(tabId: String) {
        val snap = _uiState.value
        if (snap.authFlows[tabId]?.isRunning == true) return
        if (snap.runningFlowsCount < snap.maxConcurrentFlows) {
            _uiState.update { it.copy(pendingStartQueue = it.pendingStartQueue - tabId) }
            startAutoFlow(tabId)
        } else {
            _uiState.update { state ->
                if (state.pendingStartQueue.contains(tabId)) state
                else state.copy(pendingStartQueue = state.pendingStartQueue + tabId)
            }
        }
    }

    private fun promotePendingFlowIfSlotAvailable() {
        val toStart = mutableListOf<String>()
        _uiState.update { state ->
            val available = (state.maxConcurrentFlows - state.runningFlowsCount).coerceAtLeast(0)
            if (available == 0 || state.pendingStartQueue.isEmpty()) return@update state
            val validQueue = state.pendingStartQueue.filter { qId ->
                state.tabs.any { it.id == qId } && state.authFlows[qId]?.isRunning != true
            }
            val picked = validQueue.take(available)
            toStart.addAll(picked)
            state.copy(pendingStartQueue = validQueue.drop(picked.size))
        }
        toStart.forEach { startAutoFlow(it) }
    }

    fun clearStageTransitionNotice() {
        _uiState.update { it.copy(stageTransitionNotice = null) }
    }

    fun notifyCaptchaScrollNotFound() {
        showSnackbar(getApplication<Application>().getString(R.string.captcha_scroll_not_found))
    }

    fun focusCaptchaTab(tabId: String) {
        val currentFocused = _uiState.value.focusedCaptchaTabId
        if (currentFocused != null && currentFocused != tabId) {
            pendingDequeueJobs.remove(currentFocused)?.cancel()
            updateFlow(currentFocused) { it.copy(pendingPassTransitionAtMs = 0L) }
            // Drop previously focused manual-only tab so it doesn't linger as a ghost queue entry
            if (manualCaptchaTabIds.remove(currentFocused) &&
                _uiState.value.authFlows[currentFocused]?.isRunning != true
            ) {
                dequeueCaptchaTab(currentFocused, announceNext = false)
            }
        }
        _uiState.update { state ->
            val wasQueued = state.captchaQueue.contains(tabId)
            val isRunningFlow = state.authFlows[tabId]?.isRunning == true
            if (!wasQueued && !isRunningFlow) {
                manualCaptchaTabIds.add(tabId)
            }
            val upd = CaptchaQueuePolicy.focusSpecific(state.captchaQueue, tabId)
            val label = state.tabs.firstOrNull { it.id == tabId }?.label
            val ensuredFlows = if (state.authFlows.containsKey(tabId)) {
                state.authFlows
            } else {
                state.authFlows + (tabId to AuthFlowState(tabId = tabId))
            }
            state.copy(
                captchaQueue = upd.queue,
                focusedCaptchaTabId = upd.focusedTabId,
                isCaptchaStageMinimized = false,
                authFlows = ensuredFlows,
                stageTransitionNotice = if (currentFocused != tabId && label != null) {
                    "Chuyển sang: $label"
                } else {
                    state.stageTransitionNotice
                },
            )
        }
    }

    fun deferCurrentCaptcha() {
        val focusedId = _uiState.value.focusedCaptchaTabId ?: return
        pendingDequeueJobs.remove(focusedId)?.cancel()
        updateFlow(focusedId) { it.copy(pendingPassTransitionAtMs = 0L) }
        _uiState.update { state ->
            val upd = CaptchaQueuePolicy.deferToBack(state.captchaQueue, focusedId, focusedId)
            val nextLabel = upd.promotedTabId?.let { id -> state.tabs.firstOrNull { it.id == id }?.label }
            state.copy(
                captchaQueue = upd.queue,
                focusedCaptchaTabId = upd.focusedTabId,
                stageTransitionNotice = nextLabel?.let { "Hoãn → chuyển sang: $it" } ?: state.stageTransitionNotice,
            )
        }
    }

    /**
     * Manual "Xong / Bỏ qua" action inside CaptchaFocusStage:
     * - For running Auto Flow tabs: exits queue and advances flow to WAITING_OTP_MAIL.
     * - For manually opened idle tabs: closes cleanly without corrupting AuthFlowState.
     */
    fun skipOrDoneCurrentCaptcha() {
        val focusedId = _uiState.value.focusedCaptchaTabId ?: return
        pendingDequeueJobs.remove(focusedId)?.cancel()
        val wasManual = manualCaptchaTabIds.remove(focusedId)
        val flow = _uiState.value.authFlows[focusedId]
        if (flow?.isRunning == true && !wasManual) {
            updateFlow(focusedId) {
                it.copy(
                    captchaVisible = false,
                    challengeOpenedAtMs = 0L,
                    captchaLostAtMs = 0L,
                    queuedAtMs = 0L,
                    pendingPassTransitionAtMs = 0L,
                    isPriorityReopen = false,
                    currentStep = AuthStep.WAITING_OTP_MAIL,
                    milestones = it.milestones.toMutableMap().apply {
                        put(FlowMilestone.CAPTCHA_CHECKED, StepBadgeStatus.DONE)
                        put(FlowMilestone.OTP_RECEIVED, StepBadgeStatus.ACTIVE)
                    },
                    recentLogs = appendLog(it.recentLogs, "Xác nhận tay xong CAPTCHA → chờ OTP"),
                    statusDetail = "Đã bỏ qua khung CAPTCHA — đang chờ OTP…",
                )
            }
        } else if (flow != null) {
            updateFlow(focusedId) {
                it.copy(
                    queuedAtMs = 0L,
                    pendingPassTransitionAtMs = 0L,
                    isPriorityReopen = false,
                )
            }
        }
        dequeueCaptchaTab(focusedId, announceNext = true)
    }

    fun minimizeCaptchaStage() {
        val focusedId = _uiState.value.focusedCaptchaTabId
        if (focusedId != null && manualCaptchaTabIds.remove(focusedId) &&
            _uiState.value.authFlows[focusedId]?.isRunning != true
        ) {
            // Closing a manually opened idle tab should not leave a ghost "1 CAPTCHA chờ" pill
            dequeueCaptchaTab(focusedId, announceNext = false)
            _uiState.update { state ->
                val hasRealQueue = state.captchaQueue.isNotEmpty()
                state.copy(
                    isCaptchaStageMinimized = hasRealQueue,
                    focusedCaptchaTabId = null,
                )
            }
            return
        }
        _uiState.update {
            it.copy(
                isCaptchaStageMinimized = it.captchaQueue.isNotEmpty(),
                focusedCaptchaTabId = null,
            )
        }
    }

    fun restoreCaptchaStage() {
        _uiState.update { state ->
            val next = state.captchaQueue.firstOrNull()
            val label = next?.let { id -> state.tabs.firstOrNull { it.id == id }?.label }
            state.copy(
                isCaptchaStageMinimized = false,
                focusedCaptchaTabId = next,
                stageTransitionNotice = label?.let { "Tiếp tục: $it" },
            )
        }
    }

    private fun enqueueCaptchaTab(tabId: String) {
        var shouldNotify = false
        var notifyLabel = ""
        var notifyCount = 0
        val now = System.currentTimeMillis()
        _uiState.update { state ->
            val wasQueued = state.captchaQueue.contains(tabId)
            val isPriority = state.priorityReopenTabIds.contains(tabId)
            val isHiddenTab = state.tabs.firstOrNull { it.id == tabId }?.isHidden == true
            val allowAutoPopup = !isHiddenTab || state.autoPopupCaptchaFromHidden
            val upd = CaptchaQueuePolicy.enqueue(
                currentQueue = state.captchaQueue,
                currentFocusedId = state.focusedCaptchaTabId,
                tabId = tabId,
                isMinimized = state.isCaptchaStageMinimized,
                isPriority = isPriority,
                allowAutoPopup = allowAutoPopup,
            )
            val tabLabel = state.tabs.firstOrNull { it.id == tabId }?.label ?: "Tab"
            if (!wasQueued && !isAppInForeground && state.notificationsEnabled) {
                shouldNotify = true
                notifyLabel = tabLabel
                notifyCount = upd.queue.size
            }
            val updatedFlows = if (!wasQueued) {
                val flow = state.authFlows[tabId] ?: AuthFlowState(tabId = tabId)
                state.authFlows + (tabId to flow.copy(
                    queuedAtMs = now,
                    isPriorityReopen = isPriority,
                    pendingPassTransitionAtMs = 0L,
                ))
            } else {
                state.authFlows
            }
            val silentQueued = !allowAutoPopup && !wasQueued && upd.focusedTabId == null
            val notice = when {
                upd.autoUnminimized -> "Tab mới cần CAPTCHA: $tabLabel"
                upd.promotedTabId != null && state.focusedCaptchaTabId != upd.promotedTabId -> {
                    val pLabel = state.tabs.firstOrNull { it.id == upd.promotedTabId }?.label ?: tabLabel
                    "Tới lượt: $pLabel"
                }
                silentQueued -> "Tab ẩn cần CAPTCHA: $tabLabel"
                else -> state.stageTransitionNotice
            }
            state.copy(
                captchaQueue = upd.queue,
                focusedCaptchaTabId = upd.focusedTabId,
                isCaptchaStageMinimized = when {
                    upd.autoUnminimized -> false
                    silentQueued -> true
                    else -> state.isCaptchaStageMinimized
                },
                authFlows = updatedFlows,
                stageTransitionNotice = notice,
            )
        }
        if (shouldNotify) {
            VaultNotificationHelper.notifyCaptchaNeeded(getApplication(), notifyLabel, notifyCount)
        }
    }

    private fun scheduleDelayedDequeueAfterPass(tabId: String, passedAtMs: Long) {
        if (pendingDequeueJobs[tabId]?.isActive == true) return
        val job = viewModelScope.launch {
            delay(CAPTCHA_PASS_TRANSITION_DELAY_MS)
            val currentFlow = _uiState.value.authFlows[tabId]
            if (currentFlow?.pendingPassTransitionAtMs == passedAtMs) {
                dequeueCaptchaTab(tabId, announceNext = true)
            }
        }
        pendingDequeueJobs[tabId] = job
    }

    private fun dequeueCaptchaTab(tabId: String, announceNext: Boolean = false) {
        pendingDequeueJobs.remove(tabId)?.cancel()
        manualCaptchaTabIds.remove(tabId)
        var nextPromotedLabel: String? = null
        var finishedLabel: String? = null
        _uiState.update { state ->
            val upd = CaptchaQueuePolicy.dequeue(
                currentQueue = state.captchaQueue,
                currentFocusedId = state.focusedCaptchaTabId,
                tabId = tabId,
                isMinimized = state.isCaptchaStageMinimized,
            )
            if (announceNext && upd.promotedTabId != null) {
                finishedLabel = state.tabs.firstOrNull { it.id == tabId }?.label
                nextPromotedLabel = state.tabs.firstOrNull { it.id == upd.promotedTabId }?.label
            }
            val flow = state.authFlows[tabId]
            val updatedFlows = if (flow != null) {
                state.authFlows + (tabId to flow.copy(
                    queuedAtMs = 0L,
                    pendingPassTransitionAtMs = 0L,
                    isPriorityReopen = false,
                ))
            } else {
                state.authFlows
            }
            val nextNotice = if (finishedLabel != null && nextPromotedLabel != null) {
                "Xong $finishedLabel → $nextPromotedLabel"
            } else {
                state.stageTransitionNotice
            }
            state.copy(
                captchaQueue = upd.queue,
                focusedCaptchaTabId = upd.focusedTabId,
                isCaptchaStageMinimized = if (upd.queue.isEmpty()) false else state.isCaptchaStageMinimized,
                priorityReopenTabIds = state.priorityReopenTabIds - tabId,
                authFlows = updatedFlows,
                stageTransitionNotice = nextNotice,
            )
        }
        if (finishedLabel != null && nextPromotedLabel != null) {
            showSnackbar("Xong $finishedLabel → chuyển sang $nextPromotedLabel")
        }
    }

    fun requestResetSession(tab: BrowserTabEntity) {
        _uiState.update { it.copy(resetConfirmTab = tab) }
    }

    fun dismissResetSessionDialog() {
        _uiState.update { it.copy(resetConfirmTab = null) }
    }

    fun confirmResetSession(tab: BrowserTabEntity, onResetWebViewProfile: (BrowserTabEntity) -> Unit) {
        dequeueCaptchaTab(tab.id)
        _uiState.update { state ->
            state.copy(
                resetConfirmTab = null,
                isProvisioningMail = true,
                selectedMessage = null,
                authFlows = state.authFlows - tab.id,
                pendingStartQueue = state.pendingStartQueue - tab.id,
            )
        }
        viewModelScope.launch {
            onResetWebViewProfile(tab)
            val result = repository.resetTabDataAndMail(tab.id)
            _uiState.update { state ->
                state.copy(
                    isProvisioningMail = false,
                    mailErrorMessage = if (result.isFailure) {
                        result.exceptionOrNull()?.message
                            ?: getApplication<Application>().getString(R.string.mail_error_retry_label)
                    } else null,
                    currentUrl = if (state.activeTabId == tab.id) DomainLockPolicy.HOME_URL else state.currentUrl,
                    tabUrls = state.tabUrls + (tab.id to DomainLockPolicy.HOME_URL),
                    webViewResetCounter = state.webViewResetCounter + 1,
                    lastResetTabId = tab.id,
                )
            }
            showSnackbar(getApplication<Application>().getString(R.string.clear_cache_toast))
        }
    }

    fun requestRenameTab(tab: BrowserTabEntity) {
        _uiState.update { it.copy(renameTargetTab = tab) }
    }

    fun dismissRenameDialog() {
        _uiState.update { it.copy(renameTargetTab = null) }
    }

    fun confirmRenameTab(tabId: String, newName: String) {
        _uiState.update { it.copy(renameTargetTab = null) }
        viewModelScope.launch {
            repository.renameTab(tabId, newName)
        }
    }

    fun toggleDesktopMode(tabId: String, enabled: Boolean) {
        viewModelScope.launch {
            repository.setDesktopMode(tabId, enabled)
        }
    }

    fun openInbox() {
        _uiState.update { it.copy(isInboxOpen = true, isTabSwitcherOpen = false) }
        val activeId = _uiState.value.activeTabId ?: return
        viewModelScope.launch {
            val tab = repository.getTabById(activeId)
            if (tab?.emailAddress.isNullOrBlank()) {
                ensureMailProvisioned(activeId)
            } else {
                syncActiveTabInbox(showSpinner = true)
            }
        }
    }

    fun closeInbox() {
        _uiState.update { it.copy(isInboxOpen = false, selectedMessage = null) }
    }

    fun openTabSwitcher() {
        _uiState.update { it.copy(isTabSwitcherOpen = true, isInboxOpen = false) }
    }

    fun closeTabSwitcher() {
        _uiState.update { it.copy(isTabSwitcherOpen = false) }
    }

    fun loadAvailableDomains() {
        viewModelScope.launch {
            repository.fetchActiveDomains().onSuccess { domains ->
                _uiState.update {
                    it.copy(
                        availableDomains = domains,
                        providerHealth = repository.getProviderHealthSnapshots(),
                    )
                }
            }
        }
    }

    private suspend fun ensureMailProvisioned(tabId: String) {
        val tab = repository.getTabById(tabId) ?: return
        if (!tab.emailAddress.isNullOrBlank() && !tab.mailToken.isNullOrBlank()) {
            syncActiveTabInbox(showSpinner = false)
            return
        }
        _uiState.update { it.copy(isProvisioningMail = true, mailErrorMessage = null) }
        val result = repository.provisionMailAccount(tabId)
        _uiState.update { state ->
            state.copy(
                isProvisioningMail = false,
                mailErrorMessage = if (result.isFailure) {
                    result.exceptionOrNull()?.message
                        ?: getApplication<Application>().getString(R.string.mail_error_retry_label)
                } else null,
            )
        }
        if (result.isSuccess) {
            syncActiveTabInbox(showSpinner = false)
        }
    }

    fun createNewMailForActiveTab(preferredDomain: String? = null) {
        val tabId = _uiState.value.activeTabId ?: return
        _uiState.update {
            it.copy(
                isProvisioningMail = true,
                mailErrorMessage = null,
                selectedMessage = null,
            )
        }
        viewModelScope.launch {
            val result = repository.provisionMailAccount(
                tabId = tabId,
                preferredDomain = preferredDomain,
                forceRotate = true,
            )
            result.onSuccess { updated ->
                lastAutoCopiedOtp = null
                _uiState.update { it.copy(isProvisioningMail = false) }
                showSnackbar(
                    getApplication<Application>().getString(
                        R.string.new_mail_created_toast,
                        updated.emailAddress.orEmpty(),
                    )
                )
            }.onFailure { err ->
                _uiState.update {
                    it.copy(
                        isProvisioningMail = false,
                        mailErrorMessage = err.message
                            ?: getApplication<Application>().getString(R.string.mail_error_retry_label),
                    )
                }
            }
        }
    }

    fun refreshInbox() {
        val tabId = _uiState.value.activeTabId ?: return
        viewModelScope.launch {
            val tab = repository.getTabById(tabId)
            if (tab?.mailToken.isNullOrBlank()) {
                ensureMailProvisioned(tabId)
            } else {
                syncActiveTabInbox(showSpinner = true)
            }
        }
    }

    private suspend fun syncActiveTabInbox(showSpinner: Boolean) {
        val tabId = _uiState.value.activeTabId ?: return
        if (showSpinner) {
            _uiState.update { it.copy(isSyncingMail = true, mailErrorMessage = null) }
        }
        when (val result = repository.syncMessages(tabId)) {
            is SyncResult.Success -> {
                _uiState.update {
                    it.copy(
                        isSyncingMail = false,
                        mailErrorMessage = null,
                        providerHealth = repository.getProviderHealthSnapshots(),
                    )
                }
                val otp = result.newlyFoundOtp
                if (!otp.isNullOrBlank() && otp != lastAutoCopiedOtp) {
                    if (_uiState.value.autoCopyOtp) {
                        lastAutoCopiedOtp = otp
                        copyToClipboard("VMOS OTP", otp)
                        _uiState.update { it.copy(lastCopiedOtp = otp) }
                        showSnackbar(
                            getApplication<Application>().getString(R.string.otp_copied_message, otp)
                        )
                    }
                }
            }
            is SyncResult.Error -> {
                if (showSpinner) {
                    _uiState.update {
                        it.copy(
                            isSyncingMail = false,
                            providerHealth = repository.getProviderHealthSnapshots(),
                            mailErrorMessage = result.message.ifBlank {
                                getApplication<Application>().getString(R.string.mail_error_retry_label)
                            },
                        )
                    }
                } else {
                    _uiState.update {
                        it.copy(providerHealth = repository.getProviderHealthSnapshots())
                    }
                }
            }
        }
    }

    fun openMessage(message: MailMessageEntity) {
        val tabId = _uiState.value.activeTabId ?: return
        _uiState.update { it.copy(selectedMessage = message) }
        viewModelScope.launch {
            val detailed = repository.loadMessageDetailAndMarkRead(tabId, message.id)
            if (detailed != null) {
                _uiState.update { it.copy(selectedMessage = detailed) }
            }
        }
    }

    fun closeMessageDetail() {
        _uiState.update { it.copy(selectedMessage = null) }
    }

    fun deleteMessage(messageId: String) {
        val tabId = _uiState.value.activeTabId ?: return
        viewModelScope.launch {
            repository.deleteMessage(tabId, messageId)
            _uiState.update { state ->
                if (state.selectedMessage?.id == messageId) {
                    state.copy(selectedMessage = null)
                } else state
            }
        }
    }

    fun clearActiveTabMessages() {
        val tabId = _uiState.value.activeTabId ?: return
        viewModelScope.launch {
            repository.clearMessagesForTab(tabId)
            _uiState.update { it.copy(selectedMessage = null) }
            showSnackbar("Đã xóa sạch thư của tab hiện tại.")
        }
    }

    fun switchInboxToTab(tabId: String) {
        if (tabId == _uiState.value.activeTabId) {
            refreshInbox()
            return
        }
        activateTab(tabId)
        viewModelScope.launch {
            ensureMailProvisioned(tabId)
        }
    }

    fun onManualOtpFillResult(otp: String, result: FillOtpResult) {
        copyToClipboard("VMOS OTP", otp)
        lastAutoCopiedOtp = otp
        _uiState.update { it.copy(lastCopiedOtp = otp) }
        val app = getApplication<Application>()
        if (result.ok) {
            showSnackbar(app.getString(R.string.inbox_otp_filled_toast, otp))
        } else {
            showSnackbar(app.getString(R.string.inbox_otp_fill_fallback, otp))
        }
    }

    fun toggleAutoCopyOtp(enabled: Boolean) {
        repository.setAutoCopyOtpEnabled(enabled)
        _uiState.update { it.copy(autoCopyOtp = enabled) }
    }

    fun copyEmail(email: String) {
        copyToClipboard("VMOS Temp Email", email)
        showSnackbar(getApplication<Application>().getString(R.string.email_copied_message, email))
    }

    fun copyOtp(otp: String) {
        lastAutoCopiedOtp = otp
        copyToClipboard("VMOS OTP", otp)
        _uiState.update { it.copy(lastCopiedOtp = otp) }
        showSnackbar(getApplication<Application>().getString(R.string.otp_copied_message, otp))
    }

    fun onFillEmailResult(result: FillEmailResult) {
        val app = getApplication<Application>()
        val msg = when (result) {
            FillEmailResult.FILLED -> app.getString(R.string.fill_email_success)
            FillEmailResult.NOT_FOUND -> app.getString(R.string.fill_email_not_found)
            FillEmailResult.BLOCKED_ORIGIN -> app.getString(R.string.fill_email_blocked_origin)
        }
        showSnackbar(msg)
    }

    fun onPageStarted(tabId: String, url: String) {
        _uiState.update { state ->
            val urls = state.tabUrls + (tabId to url)
            val progress = state.tabProgress + (tabId to 12)
            if (tabId == state.activeTabId) {
                state.copy(
                    currentUrl = url,
                    isPageLoading = true,
                    loadProgress = 12,
                    tabUrls = urls,
                    tabProgress = progress,
                )
            } else {
                state.copy(tabUrls = urls, tabProgress = progress)
            }
        }
    }

    fun onPageFinished(tabId: String, url: String, canGoBack: Boolean, canGoForward: Boolean) {
        viewModelScope.launch { repository.updateTabUrl(tabId, url) }
        _uiState.update { state ->
            val urls = state.tabUrls + (tabId to url)
            val progress = state.tabProgress + (tabId to 100)
            if (tabId == state.activeTabId) {
                state.copy(
                    currentUrl = url,
                    isPageLoading = false,
                    loadProgress = 100,
                    canGoBack = canGoBack,
                    canGoForward = canGoForward,
                    tabUrls = urls,
                    tabProgress = progress,
                )
            } else {
                state.copy(tabUrls = urls, tabProgress = progress)
            }
        }
    }

    fun onProgressChanged(tabId: String, progress: Int) {
        _uiState.update { state ->
            val progMap = state.tabProgress + (tabId to progress)
            if (tabId == state.activeTabId) {
                state.copy(
                    loadProgress = progress,
                    isPageLoading = progress < 100,
                    tabProgress = progMap,
                )
            } else {
                state.copy(tabProgress = progMap)
            }
        }
    }

    fun onDomainBlocked() {
        showSnackbar(getApplication<Application>().getString(R.string.domain_blocked_message))
    }

    fun onDomainInfoRequested(message: String) {
        showSnackbar(message)
    }

    fun onRendererCrashed(tabId: String) {
        if (tabId == _uiState.value.activeTabId) {
            _uiState.update { state ->
                state.copy(
                    webViewResetCounter = state.webViewResetCounter + 1,
                    lastResetTabId = tabId,
                )
            }
        }
    }

    fun notifyEmailNotReady() {
        showSnackbar(getApplication<Application>().getString(R.string.fill_email_not_ready))
    }

    fun clearSnackbar() {
        _uiState.update { it.copy(snackbarMessage = null) }
    }

    fun startAutoFlow(tabId: String) {
        val currentTab = _uiState.value.tabs.firstOrNull { it.id == tabId } ?: return
        pendingDequeueJobs.remove(tabId)?.cancel()
        manualCaptchaTabIds.remove(tabId)
        _uiState.update { it.copy(priorityReopenTabIds = it.priorityReopenTabIds - tabId) }
        val now = System.currentTimeMillis()
        updateFlow(tabId) {
            AuthFlowState(
                tabId = tabId,
                isRunning = true,
                isExpanded = false,
                currentStep = AuthStep.FILLING_EMAIL,
                milestones = AuthFlowState.defaultMilestones().toMutableMap().apply {
                    put(FlowMilestone.EMAIL_FILLED, StepBadgeStatus.ACTIVE)
                },
                recentLogs = listOf(makeLog("Bắt đầu quy trình tự động")),
                flowStartedAtMs = now,
                statusDetail = if (currentTab.emailAddress.isNullOrBlank()) {
                    "Đang chờ cấp email tạm…"
                } else {
                    "Tìm ô email & điền ${currentTab.emailAddress}"
                },
                showHud = true,
            )
        }
        if (currentTab.emailAddress.isNullOrBlank()) {
            viewModelScope.launch { ensureMailProvisioned(tabId) }
        }
    }

    fun stopAutoFlow(tabId: String, detail: String = "Đã dừng bởi người dùng") {
        dequeueCaptchaTab(tabId)
        _uiState.update { it.copy(pendingStartQueue = it.pendingStartQueue - tabId) }
        updateFlow(tabId) {
            it.copy(
                isRunning = false,
                currentStep = if (it.currentStep == AuthStep.COMPLETED) AuthStep.COMPLETED else AuthStep.FAILED,
                recentLogs = appendLog(it.recentLogs, detail, isError = false),
                statusDetail = detail,
            )
        }
        promotePendingFlowIfSlotAvailable()
    }

    fun dismissFlowHud(tabId: String) {
        dequeueCaptchaTab(tabId)
        _uiState.update { it.copy(pendingStartQueue = it.pendingStartQueue - tabId) }
        updateFlow(tabId) {
            it.copy(
                isRunning = false,
                showHud = false,
                currentStep = AuthStep.IDLE,
            )
        }
        promotePendingFlowIfSlotAvailable()
    }

    fun toggleFlowHudExpanded(tabId: String) {
        updateFlow(tabId) { it.copy(isExpanded = !it.isExpanded) }
    }

    fun onFlowEmailFilled(tabId: String, ok: Boolean, actualValue: String) {
        val flow = _uiState.value.authFlows[tabId] ?: return
        if (!flow.isRunning || flow.currentStep != AuthStep.FILLING_EMAIL) return
        if (ok) {
            updateFlow(tabId) {
                it.copy(
                    currentStep = AuthStep.SUBMITTING_LOGIN,
                    milestones = it.milestones.toMutableMap().apply {
                        put(FlowMilestone.EMAIL_FILLED, StepBadgeStatus.DONE)
                        put(FlowMilestone.LOGIN_CLICKED, StepBadgeStatus.ACTIVE)
                    },
                    recentLogs = appendLog(it.recentLogs, "Điền email khớp: $actualValue"),
                    statusDetail = "Đã xác nhận đúng email: $actualValue",
                )
            }
        } else {
            updateFlow(tabId) {
                it.copy(statusDetail = "Đang tìm lại ô nhập email…")
            }
        }
    }

    fun onFlowLoginClicked(tabId: String, clicked: Boolean) {
        val flow = _uiState.value.authFlows[tabId] ?: return
        if (!flow.isRunning || flow.currentStep != AuthStep.SUBMITTING_LOGIN) return
        updateFlow(tabId) {
            it.copy(
                didClickLoginOnce = it.didClickLoginOnce || clicked,
                currentStep = AuthStep.CHECKING_CAPTCHA,
                milestones = it.milestones.toMutableMap().apply {
                    put(FlowMilestone.LOGIN_CLICKED, StepBadgeStatus.DONE)
                    put(FlowMilestone.CAPTCHA_CHECKED, StepBadgeStatus.ACTIVE)
                },
                recentLogs = appendLog(
                    it.recentLogs,
                    if (clicked) "Đã nhấn Đăng nhập/Đăng ký (1x)" else "Bỏ qua nút đăng nhập, kiểm tra CAPTCHA"
                ),
                statusDetail = "Đang so sánh tín hiệu CAPTCHA…",
            )
        }
    }

    fun onFlowSendCodeClicked(
        tabId: String,
        clicked: Boolean,
        isRetry: Boolean,
        baselineSnapshot: AuthDomSnapshot?,
        isReopen: Boolean = false,
    ) {
        val flow = _uiState.value.authFlows[tabId] ?: return
        if (!flow.isRunning) return
        val now = System.currentTimeMillis()
        updateFlow(tabId) {
            val newBaseline = baselineSnapshot?.let { snap ->
                DomBaseline(
                    overlayCount = snap.highZOverlayCount,
                    errorKey = snap.visibleErrorKey,
                    countdownSeconds = snap.countdownSeconds,
                    capturedAtMs = now,
                )
            } ?: it.baseline

            it.copy(
                didClickSendCodeOnce = it.didClickSendCodeOnce || clicked,
                didTriggerRetryAtMs = if (isRetry) now else it.didTriggerRetryAtMs,
                lastSendCodeClickedAtMs = if (clicked) now else it.lastSendCodeClickedAtMs,
                baseline = newBaseline,
                challengeOpenedAtMs = 0L,
                captchaLostAtMs = 0L,
                captchaVisible = false,
                consecutiveOpenTicks = 0,
                currentStep = AuthStep.WAITING_USER_CAPTCHA,
                isExpanded = false,
                milestones = it.milestones.toMutableMap().apply {
                    put(FlowMilestone.CAPTCHA_CHECKED, StepBadgeStatus.WAITING_USER)
                },
                recentLogs = appendLog(
                    it.recentLogs,
                    when {
                        isReopen && clicked -> "Đã bấm lại mở CAPTCHA (${it.reopenCount}/${it.maxReopens})"
                        isRetry && clicked -> "Tự gửi lại lần ${it.retryCount}/${it.maxRetries}"
                        clicked -> "Đã nhấn Nhận mã — chờ CAPTCHA"
                        else -> "Đợi nút Nhận mã khả dụng"
                    }
                ),
                statusDetail = "Chờ bạn kéo CAPTCHA trên màn hình",
            )
        }
    }

    fun evaluateFlowDomSnapshot(
        tabId: String,
        snapshot: AuthDomSnapshot,
        onClickSendCode: (isRetry: Boolean, isReopen: Boolean) -> Unit,
    ) {
        val flow = _uiState.value.authFlows[tabId] ?: return
        if (!flow.isRunning) return

        if (!snapshot.isVmosOrigin) {
            updateFlow(tabId) {
                it.copy(statusDetail = "Tạm chờ cloud.vmoscloud.com sẵn sàng…")
            }
            return
        }

        val now = System.currentTimeMillis()
        // Save initial baseline once before any send-code action
        val activeBaseline = flow.baseline ?: DomBaseline(
            overlayCount = snapshot.highZOverlayCount,
            errorKey = snapshot.visibleErrorKey,
            countdownSeconds = snapshot.countdownSeconds,
            capturedAtMs = now,
        )

        val report = CaptchaSignalComparator.evaluate(
            snapshot = snapshot,
            baseline = activeBaseline,
            previousCountdownSeconds = flow.previousCountdownSeconds,
            lastSeenErrorKey = flow.lastSeenErrorKey,
            challengeOpenedAtMs = flow.challengeOpenedAtMs,
            nowMs = now,
        )

        when (report.phase) {
            CaptchaPhase.PASSED -> {
                val secs = snapshot.countdownSeconds
                val stateNow = _uiState.value
                val isCurrentlyFocused = stateNow.focusedCaptchaTabId == tabId && !stateNow.isCaptchaStageMinimized
                val wasStillInQueue = stateNow.captchaQueue.contains(tabId)
                val existingPassAt = flow.pendingPassTransitionAtMs
                val passAtToUse = when {
                    !isCurrentlyFocused || !wasStillInQueue -> 0L
                    existingPassAt > 0L -> existingPassAt
                    else -> now
                }
                updateFlow(tabId) {
                    val justPassed = it.currentStep != AuthStep.WAITING_OTP_MAIL
                    it.copy(
                        baseline = activeBaseline,
                        captchaReport = report,
                        captchaVisible = false,
                        challengeOpenedAtMs = 0L,
                        captchaLostAtMs = 0L,
                        pendingPassTransitionAtMs = passAtToUse,
                        previousCountdownSeconds = secs ?: it.previousCountdownSeconds,
                        countdownSeconds = secs ?: it.countdownSeconds,
                        currentStep = AuthStep.WAITING_OTP_MAIL,
                        milestones = it.milestones.toMutableMap().apply {
                            put(FlowMilestone.CAPTCHA_CHECKED, StepBadgeStatus.DONE)
                            put(FlowMilestone.COUNTDOWN_ACTIVE, StepBadgeStatus.DONE)
                            put(FlowMilestone.OTP_RECEIVED, StepBadgeStatus.ACTIVE)
                        },
                        recentLogs = if (justPassed) {
                            appendLog(it.recentLogs, "Xác minh OK · Đếm ngược ${secs ?: 60}s")
                        } else it.recentLogs,
                        statusDetail = report.summary,
                    )
                }
                if (wasStillInQueue) {
                    if (isCurrentlyFocused && passAtToUse > 0L) {
                        scheduleDelayedDequeueAfterPass(tabId, passAtToUse)
                    } else {
                        dequeueCaptchaTab(tabId, announceNext = true)
                    }
                }
            }

            CaptchaPhase.RATE_LIMITED -> {
                dequeueCaptchaTab(tabId, announceNext = true)
                val nextRetry = flow.retryCount + 1
                val backoff = CaptchaSignalComparator.rateLimitBackoffMs(nextRetry)
                val cooldownUntil = now + backoff
                if (nextRetry <= flow.maxRetries) {
                    _uiState.update { state ->
                        state.copy(
                            priorityReopenTabIds = state.priorityReopenTabIds + tabId,
                            globalCooldownUntilMs = maxOf(state.globalCooldownUntilMs, cooldownUntil),
                        )
                    }
                    updateFlow(tabId) {
                        it.copy(
                            baseline = activeBaseline,
                            captchaReport = report,
                            retryCount = nextRetry,
                            challengeOpenedAtMs = 0L,
                            captchaLostAtMs = 0L,
                            cooldownUntilMs = cooldownUntil,
                            isPriorityReopen = true,
                            lastErrorText = snapshot.visibleErrorText,
                            lastSeenErrorKey = snapshot.visibleErrorKey,
                            currentStep = AuthStep.RETRYING_SEND_CODE,
                            milestones = it.milestones.toMutableMap().apply {
                                put(FlowMilestone.CAPTCHA_CHECKED, StepBadgeStatus.RETRYING)
                            },
                            recentLogs = appendLog(
                                it.recentLogs,
                                "Mạng bất thường → tạm nghỉ ${backoff / 1000L}s ($nextRetry/${it.maxRetries})",
                                isError = true,
                            ),
                            statusDetail = "Nghỉ chống lỗi mạng ${backoff / 1000L}s ($nextRetry/${it.maxRetries})…",
                        )
                    }
                } else {
                    _uiState.update { it.copy(priorityReopenTabIds = it.priorityReopenTabIds - tabId) }
                    updateFlow(tabId) {
                        it.copy(
                            isRunning = false,
                            isExpanded = true,
                            baseline = activeBaseline,
                            captchaReport = report,
                            isPriorityReopen = false,
                            lastErrorText = snapshot.visibleErrorText,
                            lastSeenErrorKey = snapshot.visibleErrorKey,
                            currentStep = AuthStep.FAILED,
                            milestones = it.milestones.toMutableMap().apply {
                                put(FlowMilestone.CAPTCHA_CHECKED, StepBadgeStatus.ERROR)
                            },
                            recentLogs = appendLog(it.recentLogs, "Lỗi mạng lặp lại ${it.maxRetries} lần — tạm dừng", isError = true),
                            statusDetail = "VMOS báo mạng bất thường. Tăng giãn cách gửi rồi thử lại.",
                        )
                    }
                }
            }

            CaptchaPhase.FAILED_SIGNATURE,
            CaptchaPhase.EXPIRED -> {
                dequeueCaptchaTab(tabId, announceNext = true)
                val nextRetry = flow.retryCount + 1
                val errorText = if (report.phase == CaptchaPhase.FAILED_SIGNATURE) {
                    snapshot.visibleErrorText
                } else {
                    report.summary
                }
                val errorKey = if (report.phase == CaptchaPhase.FAILED_SIGNATURE) {
                    snapshot.visibleErrorKey
                } else {
                    "expired|${flow.challengeOpenedAtMs}"
                }

                if (nextRetry <= flow.maxRetries) {
                    val backoff = CaptchaSignalComparator.retryBackoffMs(nextRetry)
                    _uiState.update { it.copy(priorityReopenTabIds = it.priorityReopenTabIds + tabId) }
                    updateFlow(tabId) {
                        it.copy(
                            baseline = activeBaseline,
                            captchaReport = report,
                            retryCount = nextRetry,
                            challengeOpenedAtMs = 0L,
                            captchaLostAtMs = 0L,
                            isPriorityReopen = true,
                            lastErrorText = errorText,
                            lastSeenErrorKey = errorKey,
                            currentStep = AuthStep.RETRYING_SEND_CODE,
                            milestones = it.milestones.toMutableMap().apply {
                                put(FlowMilestone.CAPTCHA_CHECKED, StepBadgeStatus.RETRYING)
                            },
                            recentLogs = appendLog(
                                it.recentLogs,
                                "${if (report.phase == CaptchaPhase.EXPIRED) "Hết hạn" else "Lỗi chữ ký"} → thử lại ưu tiên $nextRetry/${it.maxRetries}",
                                isError = true,
                            ),
                            statusDetail = "Đợi ${backoff / 1000.0}s rồi gửi lại ($nextRetry/${it.maxRetries})…",
                        )
                    }
                    if (snapshot.hasSendCodeLink && !snapshot.sendCodeDisabled &&
                        (now - flow.didTriggerRetryAtMs) > backoff &&
                        canPerformSubmitAction()
                    ) {
                        markSubmitActionPerformed()
                        updateFlow(tabId) { it.copy(didTriggerRetryAtMs = now, lastSendCodeClickedAtMs = now) }
                        onClickSendCode(true, false)
                    }
                } else {
                    _uiState.update { it.copy(priorityReopenTabIds = it.priorityReopenTabIds - tabId) }
                    updateFlow(tabId) {
                        it.copy(
                            isRunning = false,
                            isExpanded = true,
                            baseline = activeBaseline,
                            captchaReport = report,
                            isPriorityReopen = false,
                            lastErrorText = errorText,
                            lastSeenErrorKey = errorKey,
                            currentStep = AuthStep.FAILED,
                            milestones = it.milestones.toMutableMap().apply {
                                put(FlowMilestone.CAPTCHA_CHECKED, StepBadgeStatus.ERROR)
                            },
                            recentLogs = appendLog(it.recentLogs, "Hết lượt thử lại (${it.maxRetries})", isError = true),
                            statusDetail = "Đã thử đủ ${it.maxRetries} lần. Vui lòng tự bấm Nhận mã lại.",
                        )
                    }
                }
            }

            CaptchaPhase.OPEN_CHALLENGE -> {
                val stableTicks = flow.consecutiveOpenTicks + 1
                updateFlow(tabId) {
                    val justOpened = it.challengeOpenedAtMs == 0L
                    it.copy(
                        baseline = activeBaseline,
                        captchaReport = report,
                        captchaVisible = true,
                        consecutiveOpenTicks = stableTicks,
                        challengeOpenedAtMs = if (justOpened) now else it.challengeOpenedAtMs,
                        captchaLostAtMs = 0L,
                        currentStep = AuthStep.WAITING_USER_CAPTCHA,
                        isExpanded = if (justOpened) false else it.isExpanded,
                        milestones = it.milestones.toMutableMap().apply {
                            put(FlowMilestone.CAPTCHA_CHECKED, StepBadgeStatus.WAITING_USER)
                        },
                        recentLogs = if (justOpened) {
                            appendLog(it.recentLogs, "Phát hiện CAPTCHA (${report.confidenceScore}%)")
                        } else it.recentLogs,
                        statusDetail = "Chờ bạn kéo CAPTCHA (${report.confidenceScore}%)",
                    )
                }
                enqueueCaptchaTab(tabId)
            }

            CaptchaPhase.LOADING -> {
                updateFlow(tabId) {
                    it.copy(
                        baseline = activeBaseline,
                        captchaReport = report,
                        captchaLostAtMs = 0L,
                        statusDetail = report.summary,
                    )
                }
            }

            CaptchaPhase.NONE -> {
                val backoff = CaptchaSignalComparator.retryBackoffMs(flow.retryCount)
                val canClickSendCode = snapshot.hasSendCodeLink && !snapshot.sendCodeDisabled
                val noCountdownYet = !snapshot.countdownSentDetected && snapshot.countdownSeconds == null
                val wasChallengeOpen = flow.challengeOpenedAtMs > 0L || flow.captchaVisible
                val waitingForCaptcha = flow.currentStep == AuthStep.WAITING_USER_CAPTCHA &&
                    noCountdownYet && !snapshot.loadingSpinnerVisible

                val inCooldown = now < flow.cooldownUntilMs || now < _uiState.value.globalCooldownUntilMs
                val effectiveCooldownUntil = maxOf(flow.cooldownUntilMs, _uiState.value.globalCooldownUntilMs)
                if (flow.currentStep == AuthStep.RETRYING_SEND_CODE && inCooldown) {
                    val remainSec = ((effectiveCooldownUntil - now + 999L) / 1000L).coerceAtLeast(1L)
                    updateFlow(tabId) {
                        it.copy(statusDetail = "Nghỉ chống lỗi mạng VMOS · còn ${remainSec}s…")
                    }
                } else if (flow.currentStep == AuthStep.RETRYING_SEND_CODE &&
                    canClickSendCode &&
                    (now - flow.didTriggerRetryAtMs) > backoff &&
                    canPerformSubmitAction()
                ) {
                    markSubmitActionPerformed()
                    updateFlow(tabId) { it.copy(didTriggerRetryAtMs = now, lastSendCodeClickedAtMs = now, cooldownUntilMs = 0L) }
                    onClickSendCode(true, false)
                } else if (!flow.didClickSendCodeOnce &&
                    (flow.currentStep == AuthStep.CHECKING_CAPTCHA || flow.currentStep == AuthStep.WAITING_USER_CAPTCHA) &&
                    canClickSendCode &&
                    canPerformSubmitAction()
                ) {
                    markSubmitActionPerformed()
                    updateFlow(tabId) { it.copy(lastSendCodeClickedAtMs = now) }
                    onClickSendCode(false, false)
                } else if (!flow.didClickSendCodeOnce &&
                    (flow.currentStep == AuthStep.CHECKING_CAPTCHA || flow.currentStep == AuthStep.WAITING_USER_CAPTCHA) &&
                    canClickSendCode &&
                    !canPerformSubmitAction()
                ) {
                    updateFlow(tabId) { it.copy(statusDetail = "Chờ giãn cách gửi để tránh lỗi mạng…") }
                } else if (waitingForCaptcha && wasChallengeOpen && canClickSendCode) {
                    // CAPTCHA was visible on screen, then disappeared with no countdown and no error toast
                    if (flow.captchaLostAtMs == 0L) {
                        updateFlow(tabId) {
                            it.copy(
                                baseline = activeBaseline,
                                captchaReport = report,
                                captchaLostAtMs = now,
                                consecutiveOpenTicks = 0,
                                recentLogs = appendLog(it.recentLogs, "CAPTCHA vừa đóng — kiểm tra kết quả…"),
                                statusDetail = "CAPTCHA vừa đóng — kiểm tra kết quả…",
                            )
                        }
                    } else {
                        val elapsed = now - flow.captchaLostAtMs
                        if (elapsed < CAPTCHA_DISMISS_GRACE_MS) {
                            val remainSec = ((CAPTCHA_DISMISS_GRACE_MS - elapsed + 999L) / 1000L).coerceAtLeast(1L)
                            updateFlow(tabId) {
                                it.copy(
                                    baseline = activeBaseline,
                                    captchaReport = report,
                                    statusDetail = "CAPTCHA vừa đóng — tự bấm lại sau ${remainSec}s…",
                                )
                            }
                        } else {
                            triggerCaptchaReopen(
                                tabId = tabId,
                                flow = flow,
                                activeBaseline = activeBaseline,
                                report = report,
                                now = now,
                                reason = "CAPTCHA bị đóng nhầm",
                                onClickSendCode = onClickSendCode,
                            )
                        }
                    }
                } else if (waitingForCaptcha &&
                    flow.didClickSendCodeOnce &&
                    !wasChallengeOpen &&
                    canClickSendCode &&
                    flow.lastSendCodeClickedAtMs > 0L &&
                    (now - flow.lastSendCodeClickedAtMs) >= NO_CAPTCHA_APPEAR_TIMEOUT_MS
                ) {
                    triggerCaptchaReopen(
                        tabId = tabId,
                        flow = flow,
                        activeBaseline = activeBaseline,
                        report = report,
                        now = now,
                        reason = "Chưa hiện CAPTCHA sau 7s",
                        onClickSendCode = onClickSendCode,
                    )
                } else {
                    updateFlow(tabId) {
                        it.copy(
                            baseline = activeBaseline,
                            captchaReport = report,
                            consecutiveOpenTicks = 0,
                            statusDetail = if (flow.didClickSendCodeOnce) {
                                "Đang chờ khung CAPTCHA xuất hiện…"
                            } else {
                                "Đang kiểm tra trang xác minh…"
                            },
                        )
                    }
                }
            }
        }
    }

    private fun triggerCaptchaReopen(
        tabId: String,
        flow: AuthFlowState,
        activeBaseline: DomBaseline,
        report: CaptchaSignalReport,
        now: Long,
        reason: String,
        onClickSendCode: (isRetry: Boolean, isReopen: Boolean) -> Unit,
    ) {
        dequeueCaptchaTab(tabId)
        val nextReopen = flow.reopenCount + 1
        if (nextReopen <= flow.maxReopens) {
            _uiState.update { it.copy(priorityReopenTabIds = it.priorityReopenTabIds + tabId) }
            updateFlow(tabId) {
                it.copy(
                    baseline = activeBaseline,
                    captchaReport = report,
                    reopenCount = nextReopen,
                    challengeOpenedAtMs = 0L,
                    captchaLostAtMs = 0L,
                    captchaVisible = false,
                    isPriorityReopen = true,
                    consecutiveOpenTicks = 0,
                    didTriggerRetryAtMs = now,
                    lastSendCodeClickedAtMs = now,
                    currentStep = AuthStep.RETRYING_SEND_CODE,
                    milestones = it.milestones.toMutableMap().apply {
                        put(FlowMilestone.CAPTCHA_CHECKED, StepBadgeStatus.RETRYING)
                    },
                    recentLogs = appendLog(it.recentLogs, "$reason → tự bật lại ưu tiên ($nextReopen/${it.maxReopens})"),
                    statusDetail = "Đang tự bấm lại mở CAPTCHA ($nextReopen/${it.maxReopens})…",
                )
            }
            onClickSendCode(false, true)
        } else {
            _uiState.update { it.copy(priorityReopenTabIds = it.priorityReopenTabIds - tabId) }
            updateFlow(tabId) {
                it.copy(
                    isRunning = false,
                    isExpanded = true,
                    baseline = activeBaseline,
                    captchaReport = report,
                    challengeOpenedAtMs = 0L,
                    captchaLostAtMs = 0L,
                    captchaVisible = false,
                    isPriorityReopen = false,
                    currentStep = AuthStep.FAILED,
                    milestones = it.milestones.toMutableMap().apply {
                        put(FlowMilestone.CAPTCHA_CHECKED, StepBadgeStatus.ERROR)
                    },
                    recentLogs = appendLog(it.recentLogs, "$reason (${it.maxReopens} lần) — tạm dừng", isError = true),
                    statusDetail = "$reason đủ ${it.maxReopens} lần. Nhấn Chạy lại để mở CAPTCHA.",
                )
            }
            promotePendingFlowIfSlotAvailable()
        }
    }

    fun findFreshOtpForActiveFlow(tabId: String): String? {
        val flow = _uiState.value.authFlows[tabId] ?: return null
        if (!flow.isRunning) return null
        if (flow.currentStep != AuthStep.WAITING_OTP_MAIL && flow.currentStep != AuthStep.WAITING_USER_CAPTCHA) {
            return null
        }
        val messages = _uiState.value.tabMessages[tabId].orEmpty()
        val best = SmartMailComparator.selectBestOtpMessage(
            messages = messages,
            flowStartedAtMs = flow.flowStartedAtMs,
            previousOtp = flow.detectedOtp,
            graceMs = FRESH_OTP_GRACE_MS,
        )
        return best?.message?.extractedOtp?.filter(Char::isDigit)
    }

    fun beginFillingOtp(tabId: String, otp: String) {
        if (!isAppInForeground && _uiState.value.notificationsEnabled) {
            val label = _uiState.value.tabs.firstOrNull { it.id == tabId }?.label ?: "Tab"
            VaultNotificationHelper.notifyOtpReceived(getApplication(), label, otp)
        }
        updateFlow(tabId) {
            it.copy(
                detectedOtp = otp,
                currentStep = AuthStep.FILLING_OTP,
                milestones = it.milestones.toMutableMap().apply {
                    put(FlowMilestone.CAPTCHA_CHECKED, StepBadgeStatus.DONE)
                    put(FlowMilestone.COUNTDOWN_ACTIVE, StepBadgeStatus.DONE)
                    put(FlowMilestone.OTP_RECEIVED, StepBadgeStatus.DONE)
                    put(FlowMilestone.OTP_FILLED, StepBadgeStatus.ACTIVE)
                },
                recentLogs = appendLog(it.recentLogs, "Nhận OTP mới: $otp"),
                statusDetail = "Đang tự điền $otp vào code-cells…",
            )
        }
    }

    fun onFlowOtpFilled(tabId: String, otp: String, result: FillOtpResult) {
        dequeueCaptchaTab(tabId)
        lastAutoCopiedOtp = otp
        copyToClipboard("VMOS OTP", otp)
        if (result.ok) {
            viewModelScope.launch { repository.markTabOtpCompleted(tabId, otp) }
            updateFlow(tabId) {
                it.copy(
                    isRunning = false,
                    isExpanded = false,
                    currentStep = AuthStep.COMPLETED,
                    filledOtpText = result.actualText.ifBlank { otp },
                    milestones = it.milestones.toMutableMap().apply {
                        put(FlowMilestone.OTP_FILLED, StepBadgeStatus.DONE)
                    },
                    recentLogs = appendLog(it.recentLogs, "Điền khớp $otp (${result.strategyUsed})"),
                    statusDetail = "Đã điền khớp $otp. Chờ trang tự xác nhận!",
                )
            }
            showSnackbar("Đã tự điền khớp mã OTP $otp!")
        } else {
            updateFlow(tabId) {
                it.copy(
                    isRunning = false,
                    isExpanded = true,
                    currentStep = AuthStep.FAILED,
                    filledOtpText = result.actualText,
                    milestones = it.milestones.toMutableMap().apply {
                        put(FlowMilestone.OTP_FILLED, StepBadgeStatus.ERROR)
                    },
                    recentLogs = appendLog(it.recentLogs, "Không khớp tự động — đã chép $otp", isError = true),
                    statusDetail = "Đã chép sẵn $otp — chạm vào ô để dán.",
                )
            }
            showSnackbar("Đã sao chép sẵn OTP $otp.")
        }
        promotePendingFlowIfSlotAvailable()
    }

    private fun makeLog(message: String, isError: Boolean = false): FlowLogEntry {
        val fmt = SimpleDateFormat("HH:mm:ss", Locale.getDefault())
        return FlowLogEntry(timeText = fmt.format(Date()), message = message, isError = isError)
    }

    private fun appendLog(current: List<FlowLogEntry>, message: String, isError: Boolean = false): List<FlowLogEntry> {
        return (current + makeLog(message, isError)).takeLast(4)
    }

    private fun updateFlow(tabId: String, transform: (AuthFlowState) -> AuthFlowState) {
        _uiState.update { state ->
            val current = state.authFlows[tabId] ?: AuthFlowState(tabId = tabId)
            val updated = transform(current)
            state.copy(authFlows = state.authFlows + (tabId to updated))
        }
    }

    private fun showSnackbar(message: String) {
        _uiState.update { it.copy(snackbarMessage = message) }
    }

    private fun copyToClipboard(label: String, text: String) {
        val cm = getApplication<Application>()
            .getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
        cm?.setPrimaryClip(ClipData.newPlainText(label, text))
    }

    companion object {
        private const val POLL_INTERVAL_MS = 6_000L
        private const val FAST_OTP_POLL_INTERVAL_MS = 4_000L
        private const val FRESH_OTP_GRACE_MS = 15_000L
        private const val CAPTCHA_DISMISS_GRACE_MS = 2_500L
        private const val NO_CAPTCHA_APPEAR_TIMEOUT_MS = 7_000L
        const val CAPTCHA_PASS_TRANSITION_DELAY_MS = 800L
    }
}
