package com.example.ui.components

import android.view.View
import android.view.ViewGroup
import android.webkit.WebView
import android.widget.FrameLayout
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items as lazyItems
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.PlayArrow
import com.example.ui.theme.VaultIcons
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import kotlinx.coroutines.delay
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import com.example.R
import com.example.browser.AuthFlowState
import com.example.browser.AuthStep
import com.example.browser.FlowMilestone
import com.example.browser.IsolatedWebViewPool
import com.example.browser.StepBadgeStatus
import com.example.data.local.BrowserTabEntity
import com.example.ui.theme.JetBrainsMono
import kotlin.math.roundToInt

/**
 * Multi-tab live workspace rendering isolated VMOS WebView instances simultaneously inside
 * scaled mini tiles so automation runs in parallel across all tabs.
 * When a tab hits CAPTCHA, its live WebView is reparented out into CaptchaFocusStage.
 */
@Composable
fun MultiTabWorkspace(
    tabs: List<BrowserTabEntity>,
    activeTabId: String?,
    authFlows: Map<String, AuthFlowState>,
    tabProgress: Map<String, Int>,
    captchaQueue: List<String>,
    pendingStartQueue: List<String>,
    focusedCaptchaTabId: String?,
    maxConcurrentFlows: Int,
    globalCooldownUntilMs: Long = 0L,
    isMultiProfileSupported: Boolean,
    notificationsEnabled: Boolean,
    isCompactMode: Boolean = true,
    webViewPool: IsolatedWebViewPool,
    webViewResetCounter: Int,
    darkTheme: Boolean,
    isExpandedScreen: Boolean,
    isSelectionMode: Boolean = false,
    selectedTabIds: Set<String> = emptySet(),
    onExitMultiTab: () -> Unit,
    onStartAll: () -> Unit,
    onStopAll: () -> Unit,
    onSkipCooldown: () -> Unit = {},
    onCycleConcurrency: () -> Unit,
    onToggleCompactMode: () -> Unit = {},
    onToggleSelectionMode: () -> Unit = {},
    onToggleTabSelected: (String) -> Unit = {},
    onSelectAllFiltered: (List<String>) -> Unit = {},
    onClearSelection: () -> Unit = {},
    onBatchStartFlows: () -> Unit = {},
    onBatchStopFlows: () -> Unit = {},
    onBatchHideTabs: () -> Unit = {},
    onBatchUnhideTabs: () -> Unit = {},
    onBatchWipeWebOnly: () -> Unit = {},
    onRequestBatchDelete: () -> Unit = {},
    onOpenBatchCreate: () -> Unit,
    onOpenAccountsSummary: () -> Unit,
    onToggleNotifications: () -> Unit,
    onCreateNewTab: () -> Unit,
    onOpenTabFull: (String) -> Unit,
    onOpenTabProfile: (String) -> Unit = {},
    onOpenInboxForTab: (String) -> Unit,
    onToggleTabFlow: (String) -> Unit,
    onToggleTabDesktop: (BrowserTabEntity) -> Unit,
    onToggleTabPinned: (BrowserTabEntity) -> Unit = {},
    onToggleTabCompleted: (BrowserTabEntity) -> Unit,
    onToggleTabHidden: (BrowserTabEntity) -> Unit = {},
    onHideCompletedTabs: () -> Unit = {},
    onFreeIdleRam: () -> Unit = {},
    onWipeCompletedTabs: () -> Unit = {},
    onUnhideAllHidden: () -> Unit = {},
    onQuickWipeWebOnly: (BrowserTabEntity) -> Unit = {},
    onRenameTab: (BrowserTabEntity) -> Unit,
    onResetTabSession: (BrowserTabEntity) -> Unit,
    onCopyOtp: (String) -> Unit,
    onFocusCaptcha: (String) -> Unit,
    onCloseTab: (BrowserTabEntity) -> Unit,
    modifier: Modifier = Modifier,
) {
    var searchOpen by remember { mutableStateOf(false) }
    var searchQuery by remember { mutableStateOf("") }
    var selectedFilter by remember { mutableStateOf("ALL") }
    var batchMenuOpen by remember { mutableStateOf(false) }

    val runningCount = authFlows.values.count { it.isRunning }
    val completedCount = tabs.count { it.isCompleted }
    val hiddenCount = tabs.count { it.isHidden }
    val pinnedCount = tabs.count { it.isPinned }
    val loadedRamCount = remember(tabs.size, webViewResetCounter, isCompactMode) {
        webViewPool.loadedWebViewIds().size
    }
    val anyRunning = runningCount > 0 || pendingStartQueue.isNotEmpty()
    val distinctGroups = remember(tabs) {
        tabs.mapNotNull { it.groupTag.takeIf(String::isNotBlank) }.distinct().sorted()
    }

    val filteredTabs = remember(tabs, searchQuery, selectedFilter, authFlows, captchaQueue) {
        val q = searchQuery.trim().lowercase()
        tabs.filter { tab ->
            val flow = authFlows[tab.id]
            val matchesFilter = when {
                selectedFilter == "ALL" -> true
                selectedFilter == "PINNED" -> tab.isPinned
                selectedFilter == "RUNNING" -> flow?.isRunning == true || pendingStartQueue.contains(tab.id)
                selectedFilter == "CAPTCHA" -> captchaQueue.contains(tab.id)
                selectedFilter == "DONE" -> tab.isCompleted || flow?.currentStep == AuthStep.COMPLETED
                selectedFilter == "HIDDEN" -> tab.isHidden
                selectedFilter.startsWith("GRP:") -> tab.groupTag == selectedFilter.removePrefix("GRP:")
                else -> true
            }
            val matchesQuery = q.isEmpty() ||
                tab.label.lowercase().contains(q) ||
                tab.emailAddress.orEmpty().lowercase().contains(q) ||
                tab.groupTag.lowercase().contains(q) ||
                (flow?.detectedOtp ?: tab.lastOtp).orEmpty().contains(q)
            matchesFilter && matchesQuery
        }.sortedWith(compareByDescending<BrowserTabEntity> { it.isPinned }.thenBy { it.createdAt })
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background),
    ) {
        // Compact Orchestrator Header + Slim Utility Strip
        Surface(
            color = MaterialTheme.colorScheme.surfaceContainer,
            tonalElevation = 2.dp,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(modifier = Modifier.statusBarsPadding()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(50.dp)
                        .padding(start = 12.dp, end = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = stringResource(R.string.multi_tab_title, tabs.size),
                            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            text = buildString {
                                append("$runningCount chạy")
                                if (pendingStartQueue.isNotEmpty()) append(" · ${pendingStartQueue.size} lượt")
                                if (captchaQueue.isNotEmpty()) append(" · ${captchaQueue.size} CAP")
                                append(" · ${loadedRamCount} RAM")
                            },
                            style = MaterialTheme.typography.labelSmall.copy(
                                fontFamily = JetBrainsMono,
                                fontSize = 9.5.sp,
                            ),
                            color = if (captchaQueue.isNotEmpty()) {
                                MaterialTheme.colorScheme.secondary
                            } else {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            },
                            maxLines = 1,
                        )
                    }

                    Button(
                        onClick = if (anyRunning) onStopAll else onStartAll,
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 0.dp),
                        shape = RoundedCornerShape(10.dp),
                        colors = if (anyRunning) {
                            ButtonDefaults.buttonColors(
                                containerColor = MaterialTheme.colorScheme.error,
                                contentColor = MaterialTheme.colorScheme.onError,
                            )
                        } else {
                            ButtonDefaults.buttonColors(
                                containerColor = MaterialTheme.colorScheme.primary,
                                contentColor = MaterialTheme.colorScheme.onPrimary,
                            )
                        },
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .height(34.dp)
                            .testTag("multi_tab_run_all_button"),
                    ) {
                        Icon(
                            imageVector = if (anyRunning) VaultIcons.Stop else VaultIcons.AutoAwesome,
                            contentDescription = null,
                            modifier = Modifier.size(15.dp),
                        )
                        Spacer(Modifier.width(4.dp))
                        Text(
                            text = if (anyRunning) {
                                stringResource(R.string.action_stop_all)
                            } else {
                                stringResource(R.string.action_run_all)
                            },
                            style = MaterialTheme.typography.labelLarge.copy(fontSize = 11.5.sp),
                        )
                    }

                    IconButton(
                        onClick = onToggleSelectionMode,
                        modifier = Modifier.testTag("multi_tab_select_mode_button"),
                    ) {
                        Icon(
                            imageVector = if (isSelectionMode) VaultIcons.CheckBox else VaultIcons.SelectAll,
                            contentDescription = stringResource(R.string.action_select_tabs),
                            tint = if (isSelectionMode) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.size(20.dp),
                        )
                    }

                    IconButton(
                        onClick = {
                            searchOpen = !searchOpen
                            if (!searchOpen) searchQuery = ""
                        },
                        modifier = Modifier.testTag("multi_tab_search_button"),
                    ) {
                        Icon(
                            imageVector = VaultIcons.Search,
                            contentDescription = stringResource(R.string.action_search_tabs),
                            tint = if (searchOpen || searchQuery.isNotBlank()) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.size(20.dp),
                        )
                    }

                    IconButton(
                        onClick = onCreateNewTab,
                        modifier = Modifier.testTag("multi_tab_add_button"),
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Add,
                            contentDescription = stringResource(R.string.action_new_tab),
                            tint = MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.size(20.dp),
                        )
                    }

                    Box {
                        IconButton(
                            onClick = { batchMenuOpen = true },
                            modifier = Modifier.testTag("multi_tab_batch_menu_button"),
                        ) {
                            Icon(
                                imageVector = Icons.Filled.MoreVert,
                                contentDescription = stringResource(R.string.action_more),
                                tint = MaterialTheme.colorScheme.onSurface,
                                modifier = Modifier.size(20.dp),
                            )
                        }
                        DropdownMenu(
                            expanded = batchMenuOpen,
                            onDismissRequest = { batchMenuOpen = false },
                        ) {
                            DropdownMenuItem(
                                text = { Text(stringResource(R.string.action_free_ram)) },
                                leadingIcon = { Icon(VaultIcons.Memory, null, modifier = Modifier.size(18.dp)) },
                                onClick = { batchMenuOpen = false; onFreeIdleRam() },
                            )
                            DropdownMenuItem(
                                text = { Text("${stringResource(R.string.action_hide_completed)} ($completedCount)") },
                                leadingIcon = { Icon(VaultIcons.VisibilityOff, null, modifier = Modifier.size(18.dp)) },
                                onClick = { batchMenuOpen = false; onHideCompletedTabs() },
                            )
                            DropdownMenuItem(
                                text = { Text("${stringResource(R.string.action_wipe_completed)} ($completedCount)") },
                                leadingIcon = { Icon(VaultIcons.CleaningServices, null, modifier = Modifier.size(18.dp)) },
                                onClick = { batchMenuOpen = false; onWipeCompletedTabs() },
                            )
                            if (hiddenCount > 0) {
                                DropdownMenuItem(
                                    text = { Text("${stringResource(R.string.action_unhide_all)} ($hiddenCount)") },
                                    leadingIcon = { Icon(VaultIcons.Visibility, null, modifier = Modifier.size(18.dp)) },
                                    onClick = { batchMenuOpen = false; onUnhideAllHidden() },
                                )
                            }
                            HorizontalDivider()
                            DropdownMenuItem(
                                text = { Text(stringResource(R.string.action_single_tab)) },
                                leadingIcon = { Icon(VaultIcons.ViewAgenda, null, modifier = Modifier.size(18.dp)) },
                                onClick = { batchMenuOpen = false; onExitMultiTab() },
                            )
                        }
                    }
                }

                // Collapsible Search Input
                if (searchOpen) {
                    OutlinedTextField(
                        value = searchQuery,
                        onValueChange = { searchQuery = it },
                        singleLine = true,
                        placeholder = {
                            Text(
                                text = stringResource(R.string.search_tabs_placeholder),
                                style = MaterialTheme.typography.bodySmall,
                            )
                        },
                        leadingIcon = {
                            Icon(VaultIcons.Search, null, modifier = Modifier.size(18.dp))
                        },
                        trailingIcon = if (searchQuery.isNotEmpty()) {
                            {
                                IconButton(onClick = { searchQuery = "" }) {
                                    Icon(Icons.Filled.Close, "Xóa tìm kiếm", modifier = Modifier.size(16.dp))
                                }
                            }
                        } else null,
                        shape = RoundedCornerShape(10.dp),
                        colors = OutlinedTextFieldDefaults.colors(
                            unfocusedBorderColor = MaterialTheme.colorScheme.outlineVariant,
                            focusedBorderColor = MaterialTheme.colorScheme.primary,
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 10.dp, vertical = 4.dp)
                            .testTag("multi_tab_search_input"),
                    )
                }

                if (isSelectionMode) {
                    val selectedCount = selectedTabIds.size
                    val filteredIds = filteredTabs.map { it.id }
                    val allFilteredSelected = filteredIds.isNotEmpty() && filteredIds.all { it in selectedTabIds }
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState())
                            .padding(start = 10.dp, end = 6.dp, bottom = 5.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        CompactUtilityChip(
                            icon = if (allFilteredSelected) VaultIcons.CheckBox else VaultIcons.SelectAll,
                            label = if (allFilteredSelected) {
                                stringResource(R.string.action_clear_selection)
                            } else {
                                "${stringResource(R.string.action_select_all)} (${filteredIds.size})"
                            },
                            highlighted = allFilteredSelected,
                            onClick = { onSelectAllFiltered(filteredIds) },
                            modifier = Modifier.testTag("batch_select_all_chip"),
                        )
                        Surface(
                            shape = RoundedCornerShape(9.dp),
                            color = MaterialTheme.colorScheme.secondaryContainer,
                        ) {
                            Text(
                                text = stringResource(R.string.selected_count_label, selectedCount),
                                style = MaterialTheme.typography.labelSmall.copy(
                                    fontWeight = FontWeight.Bold,
                                    fontFamily = JetBrainsMono,
                                    fontSize = 10.sp,
                                ),
                                color = MaterialTheme.colorScheme.onSecondaryContainer,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp),
                            )
                        }
                        if (selectedCount > 0) {
                            CompactUtilityChip(
                                icon = Icons.Filled.PlayArrow,
                                label = stringResource(R.string.action_batch_run),
                                highlighted = true,
                                onClick = onBatchStartFlows,
                                modifier = Modifier.testTag("batch_run_selected_chip"),
                            )
                            CompactUtilityChip(
                                icon = VaultIcons.Stop,
                                label = stringResource(R.string.action_batch_stop),
                                highlighted = false,
                                onClick = onBatchStopFlows,
                                modifier = Modifier.testTag("batch_stop_selected_chip"),
                            )
                            CompactUtilityChip(
                                icon = VaultIcons.VisibilityOff,
                                label = stringResource(R.string.action_batch_hide),
                                highlighted = false,
                                onClick = onBatchHideTabs,
                                modifier = Modifier.testTag("batch_hide_selected_chip"),
                            )
                            CompactUtilityChip(
                                icon = VaultIcons.Visibility,
                                label = stringResource(R.string.action_batch_unhide),
                                highlighted = false,
                                onClick = onBatchUnhideTabs,
                                modifier = Modifier.testTag("batch_unhide_selected_chip"),
                            )
                            CompactUtilityChip(
                                icon = VaultIcons.CleaningServices,
                                label = stringResource(R.string.action_batch_wipe),
                                highlighted = false,
                                onClick = onBatchWipeWebOnly,
                                modifier = Modifier.testTag("batch_wipe_selected_chip"),
                            )
                            CompactUtilityChip(
                                icon = VaultIcons.DeleteOutline,
                                label = "${stringResource(R.string.action_batch_delete)} ($selectedCount)",
                                highlighted = false,
                                onClick = onRequestBatchDelete,
                                isDestructive = true,
                                modifier = Modifier.testTag("batch_delete_selected_chip"),
                            )
                        }
                        CompactUtilityChip(
                            icon = Icons.Filled.Close,
                            label = stringResource(R.string.action_cancel),
                            highlighted = false,
                            onClick = onClearSelection,
                            modifier = Modifier.testTag("batch_cancel_selection_chip"),
                        )
                    }
                } else {
                    // Slim utility chip strip (view toggle, concurrency, accounts, batch, bell)
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState())
                            .padding(start = 10.dp, end = 6.dp, bottom = 5.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        CompactUtilityChip(
                            icon = if (isCompactMode) VaultIcons.ViewList else VaultIcons.GridView,
                            label = if (isCompactMode) {
                                stringResource(R.string.action_view_compact)
                            } else {
                                stringResource(R.string.action_view_grid)
                            },
                            highlighted = isCompactMode,
                            onClick = onToggleCompactMode,
                            modifier = Modifier.testTag("view_density_toggle_chip"),
                        )
                        CompactUtilityChip(
                            icon = VaultIcons.Speed,
                            label = stringResource(R.string.concurrency_limit_label, maxConcurrentFlows),
                            highlighted = false,
                            onClick = onCycleConcurrency,
                            modifier = Modifier.testTag("concurrency_limit_chip"),
                        )
                        CompactUtilityChip(
                            icon = VaultIcons.TaskAlt,
                            label = "${stringResource(R.string.action_accounts_summary)} ($completedCount/${tabs.size})",
                            highlighted = completedCount > 0,
                            onClick = onOpenAccountsSummary,
                            modifier = Modifier.testTag("accounts_summary_chip"),
                        )
                        CompactUtilityChip(
                            icon = VaultIcons.GroupAdd,
                            label = stringResource(R.string.action_batch_create),
                            highlighted = false,
                            onClick = onOpenBatchCreate,
                            modifier = Modifier.testTag("batch_create_chip"),
                        )
                        CompactUtilityChip(
                            icon = if (notificationsEnabled) VaultIcons.NotificationsActive else VaultIcons.NotificationsOff,
                            label = if (notificationsEnabled) "Báo bật" else "Báo tắt",
                            highlighted = notificationsEnabled,
                            onClick = onToggleNotifications,
                            modifier = Modifier.testTag("notifications_toggle_chip"),
                        )
                        CompactUtilityChip(
                            icon = VaultIcons.ViewAgenda,
                            label = stringResource(R.string.action_single_tab),
                            highlighted = false,
                            onClick = onExitMultiTab,
                            modifier = Modifier.testTag("multi_tab_exit_button"),
                        )
                    }
                }

                // Compact status & group filter strip
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState())
                        .padding(start = 10.dp, end = 6.dp, bottom = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                ) {
                    FilterTabChip(
                        label = "${stringResource(R.string.filter_all)} (${tabs.size})",
                        selected = selectedFilter == "ALL",
                        onClick = { selectedFilter = "ALL" },
                    )
                    if (pinnedCount > 0) {
                        FilterTabChip(
                            label = "${stringResource(R.string.filter_pinned)} ($pinnedCount)",
                            selected = selectedFilter == "PINNED",
                            onClick = { selectedFilter = "PINNED" },
                        )
                    }
                    FilterTabChip(
                        label = "${stringResource(R.string.filter_running)} ($runningCount)",
                        selected = selectedFilter == "RUNNING",
                        onClick = { selectedFilter = "RUNNING" },
                    )
                    if (captchaQueue.isNotEmpty() || selectedFilter == "CAPTCHA") {
                        FilterTabChip(
                            label = "${stringResource(R.string.filter_captcha)} (${captchaQueue.size})",
                            selected = selectedFilter == "CAPTCHA",
                            onClick = { selectedFilter = "CAPTCHA" },
                        )
                    }
                    FilterTabChip(
                        label = "${stringResource(R.string.filter_done)} ($completedCount)",
                        selected = selectedFilter == "DONE",
                        onClick = { selectedFilter = "DONE" },
                    )
                    if (hiddenCount > 0 || selectedFilter == "HIDDEN") {
                        FilterTabChip(
                            label = "${stringResource(R.string.filter_hidden)} ($hiddenCount)",
                            selected = selectedFilter == "HIDDEN",
                            onClick = { selectedFilter = "HIDDEN" },
                        )
                    }
                    distinctGroups.forEach { grp ->
                        FilterTabChip(
                            label = grp,
                            selected = selectedFilter == "GRP:$grp",
                            onClick = { selectedFilter = "GRP:$grp" },
                        )
                    }
                }

                HorizontalDivider(thickness = 1.dp, color = MaterialTheme.colorScheme.outlineVariant)
                NetworkCooldownBanner(
                    cooldownUntilMs = globalCooldownUntilMs,
                    onSkipCooldown = onSkipCooldown,
                )
            }
        }

        if (filteredTabs.isEmpty()) {
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .padding(32.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = "Không có tab nào khớp bộ lọc hiện tại.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        } else if (isCompactMode) {
            // Ultra-compact low-RAM list view
            LazyColumn(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .navigationBarsPadding(),
                contentPadding = PaddingValues(10.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                lazyItems(filteredTabs, key = { it.id }) { tab ->
                    val flow = authFlows[tab.id] ?: AuthFlowState(tabId = tab.id)
                    val queueIndex = captchaQueue.indexOf(tab.id)
                    val pendingIndex = pendingStartQueue.indexOf(tab.id)
                    CompactTabListRow(
                        tab = tab,
                        isActiveTab = tab.id == activeTabId,
                        isLoadedInRam = webViewPool.getExistingWebView(tab.id) != null,
                        isSelectionMode = isSelectionMode,
                        isSelected = tab.id in selectedTabIds,
                        flow = flow,
                        queuePosition = if (queueIndex >= 0) queueIndex + 1 else 0,
                        pendingPosition = if (pendingIndex >= 0) pendingIndex + 1 else 0,
                        onCardTap = {
                            if (isSelectionMode) {
                                onToggleTabSelected(tab.id)
                            } else if (queueIndex >= 0) {
                                onFocusCaptcha(tab.id)
                            } else {
                                onOpenTabFull(tab.id)
                            }
                        },
                        onLongClick = { onToggleTabSelected(tab.id) },
                        onToggleFlow = { onToggleTabFlow(tab.id) },
                        onOpenProfile = { onOpenTabProfile(tab.id) },
                        onOpenInbox = { onOpenInboxForTab(tab.id) },
                        onTogglePinned = { onToggleTabPinned(tab) },
                        onToggleHidden = { onToggleTabHidden(tab) },
                        onToggleCompleted = { onToggleTabCompleted(tab) },
                        onRename = { onRenameTab(tab) },
                        onQuickWipeWebOnly = { onQuickWipeWebOnly(tab) },
                        onResetSession = { onResetTabSession(tab) },
                        onCopyOtp = onCopyOtp,
                        onClose = { onCloseTab(tab) },
                    )
                }
            }
        } else {
            // Responsive Grid of Live Miniature WebView Tiles
            LazyVerticalGrid(
                columns = GridCells.Fixed(if (isExpandedScreen) 3 else 2),
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .navigationBarsPadding(),
                contentPadding = PaddingValues(10.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                items(filteredTabs, key = { it.id }) { tab ->
                    val flow = authFlows[tab.id] ?: AuthFlowState(tabId = tab.id)
                    val progress = tabProgress[tab.id] ?: 100
                    val queueIndex = captchaQueue.indexOf(tab.id)
                    val pendingIndex = pendingStartQueue.indexOf(tab.id)
                    val isHoisted = focusedCaptchaTabId == tab.id
                    MultiTabTileCard(
                        tab = tab,
                        isActiveTab = tab.id == activeTabId,
                        isSelectionMode = isSelectionMode,
                        isSelected = tab.id in selectedTabIds,
                        flow = flow,
                        progress = progress,
                        queuePosition = if (queueIndex >= 0) queueIndex + 1 else 0,
                        pendingPosition = if (pendingIndex >= 0) pendingIndex + 1 else 0,
                        isMultiProfileSupported = isMultiProfileSupported,
                        isHoistedToStage = isHoisted,
                        webViewPool = webViewPool,
                        webViewResetCounter = webViewResetCounter,
                        darkTheme = darkTheme,
                        onCardTap = {
                            if (isSelectionMode) {
                                onToggleTabSelected(tab.id)
                            } else if (queueIndex >= 0) {
                                onFocusCaptcha(tab.id)
                            } else {
                                onOpenTabFull(tab.id)
                            }
                        },
                        onLongClick = { onToggleTabSelected(tab.id) },
                        onToggleFlow = { onToggleTabFlow(tab.id) },
                        onOpenProfile = { onOpenTabProfile(tab.id) },
                        onOpenInbox = { onOpenInboxForTab(tab.id) },
                        onTogglePinned = { onToggleTabPinned(tab) },
                        onRename = { onRenameTab(tab) },
                        onToggleDesktop = { onToggleTabDesktop(tab) },
                        onToggleCompleted = { onToggleTabCompleted(tab) },
                        onToggleHidden = { onToggleTabHidden(tab) },
                        onQuickWipeWebOnly = { onQuickWipeWebOnly(tab) },
                        onResetSession = { onResetTabSession(tab) },
                        onCopyOtp = onCopyOtp,
                        onClose = { onCloseTab(tab) },
                    )
                }
            }
        }
    }
}

@Composable
private fun NetworkCooldownBanner(
    cooldownUntilMs: Long,
    onSkipCooldown: () -> Unit,
) {
    var nowMs by remember(cooldownUntilMs) { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(cooldownUntilMs) {
        if (cooldownUntilMs <= 0L) return@LaunchedEffect
        while (true) {
            val current = System.currentTimeMillis()
            nowMs = current
            if (current >= cooldownUntilMs) break
            delay(500L)
        }
    }
    val remainingSec = ((cooldownUntilMs - nowMs + 999L) / 1000L).toInt()
    if (remainingSec <= 0) return

    Surface(
        color = MaterialTheme.colorScheme.tertiaryContainer,
        modifier = Modifier
            .fillMaxWidth()
            .testTag("network_cooldown_banner"),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Icon(
                imageVector = VaultIcons.Speed,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onTertiaryContainer,
                modifier = Modifier.size(16.dp),
            )
            Text(
                text = stringResource(R.string.network_cooldown_banner, remainingSec),
                style = MaterialTheme.typography.labelSmall.copy(
                    fontWeight = FontWeight.SemiBold,
                    fontSize = 11.sp,
                ),
                color = MaterialTheme.colorScheme.onTertiaryContainer,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            Surface(
                shape = RoundedCornerShape(8.dp),
                color = MaterialTheme.colorScheme.surface.copy(alpha = 0.85f),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.4f)),
                modifier = Modifier
                    .minimumInteractiveComponentSize()
                    .height(28.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .clickable(onClick = onSkipCooldown)
                    .testTag("action_skip_cooldown"),
            ) {
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier.padding(horizontal = 10.dp),
                ) {
                    Text(
                        text = stringResource(R.string.action_skip_cooldown),
                        style = MaterialTheme.typography.labelSmall.copy(
                            fontWeight = FontWeight.Bold,
                            fontSize = 10.5.sp,
                        ),
                        color = MaterialTheme.colorScheme.primary,
                    )
                }
            }
        }
    }
}

@Composable
private fun FilterTabChip(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
) {
    Surface(
        shape = RoundedCornerShape(8.dp),
        color = if (selected) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.surfaceContainerLowest,
        border = BorderStroke(
            1.dp,
            if (selected) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.outlineVariant,
        ),
        modifier = Modifier
            .minimumInteractiveComponentSize()
            .height(26.dp)
            .clip(RoundedCornerShape(8.dp))
            .clickable(onClick = onClick),
    ) {
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier.padding(horizontal = 8.dp),
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall.copy(
                    fontSize = 10.sp,
                    fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                ),
                color = if (selected) MaterialTheme.colorScheme.onSecondaryContainer else MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
            )
        }
    }
}

@Composable
private fun CompactUtilityChip(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    highlighted: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    isDestructive: Boolean = false,
) {
    Surface(
        shape = RoundedCornerShape(9.dp),
        color = when {
            isDestructive -> MaterialTheme.colorScheme.errorContainer
            highlighted -> MaterialTheme.colorScheme.primaryContainer
            else -> MaterialTheme.colorScheme.surfaceContainerLowest
        },
        border = BorderStroke(
            1.dp,
            when {
                isDestructive -> MaterialTheme.colorScheme.error.copy(alpha = 0.6f)
                highlighted -> MaterialTheme.colorScheme.primary.copy(alpha = 0.45f)
                else -> MaterialTheme.colorScheme.outlineVariant
            },
        ),
        modifier = modifier
            .minimumInteractiveComponentSize()
            .height(30.dp)
            .clip(RoundedCornerShape(9.dp))
            .clickable(onClick = onClick),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = when {
                    isDestructive -> MaterialTheme.colorScheme.error
                    highlighted -> MaterialTheme.colorScheme.primary
                    else -> MaterialTheme.colorScheme.onSurfaceVariant
                },
                modifier = Modifier.size(13.dp),
            )
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall.copy(
                    fontSize = 10.5.sp,
                    fontWeight = if (highlighted || isDestructive) FontWeight.SemiBold else FontWeight.Medium,
                ),
                color = when {
                    isDestructive -> MaterialTheme.colorScheme.onErrorContainer
                    highlighted -> MaterialTheme.colorScheme.onPrimaryContainer
                    else -> MaterialTheme.colorScheme.onSurface
                },
                maxLines = 1,
            )
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun MultiTabTileCard(
    tab: BrowserTabEntity,
    isActiveTab: Boolean,
    isSelectionMode: Boolean = false,
    isSelected: Boolean = false,
    flow: AuthFlowState,
    progress: Int,
    queuePosition: Int,
    pendingPosition: Int,
    isMultiProfileSupported: Boolean,
    isHoistedToStage: Boolean,
    webViewPool: IsolatedWebViewPool,
    webViewResetCounter: Int,
    darkTheme: Boolean,
    onCardTap: () -> Unit,
    onLongClick: () -> Unit = {},
    onToggleFlow: () -> Unit,
    onOpenProfile: () -> Unit = {},
    onOpenInbox: () -> Unit,
    onTogglePinned: () -> Unit = {},
    onRename: () -> Unit,
    onToggleDesktop: () -> Unit,
    onToggleCompleted: () -> Unit,
    onToggleHidden: () -> Unit = {},
    onQuickWipeWebOnly: () -> Unit = {},
    onResetSession: () -> Unit,
    onCopyOtp: (String) -> Unit,
    onClose: () -> Unit,
) {
    var menuExpanded by remember { mutableStateOf(false) }

    val borderColor by animateColorAsState(
        targetValue = when {
            isSelected -> MaterialTheme.colorScheme.primary
            isHoistedToStage -> MaterialTheme.colorScheme.secondary
            queuePosition > 0 -> MaterialTheme.colorScheme.secondary.copy(alpha = 0.8f)
            tab.isCompleted || flow.currentStep == AuthStep.COMPLETED -> MaterialTheme.colorScheme.primary
            flow.currentStep == AuthStep.FAILED -> MaterialTheme.colorScheme.error.copy(alpha = 0.8f)
            isActiveTab -> MaterialTheme.colorScheme.primary.copy(alpha = 0.7f)
            else -> MaterialTheme.colorScheme.outlineVariant
        },
        label = "tile_border",
    )

    val orderedMilestones = listOf(
        FlowMilestone.EMAIL_FILLED,
        FlowMilestone.LOGIN_CLICKED,
        FlowMilestone.CAPTCHA_CHECKED,
        FlowMilestone.COUNTDOWN_ACTIVE,
        FlowMilestone.OTP_RECEIVED,
        FlowMilestone.OTP_FILLED,
    )

    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("mini_tab_card_${tab.id}"),
        shape = RoundedCornerShape(14.dp),
        color = if (isSelected) {
            MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.35f)
        } else {
            MaterialTheme.colorScheme.surfaceContainerLow
        },
        border = BorderStroke(if (isSelected || isHoistedToStage || queuePosition > 0) 2.dp else 1.dp, borderColor),
        tonalElevation = if (isHoistedToStage) 4.dp else 1.dp,
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            // Compact tile header with Play/Stop and Overflow Menu
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(MaterialTheme.colorScheme.surfaceContainer)
                    .padding(start = 8.dp, end = 2.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                TileStatusIcon(flow = flow, queuePosition = queuePosition, isCompleted = tab.isCompleted)
                Spacer(Modifier.width(5.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = tab.label,
                        style = MaterialTheme.typography.labelLarge.copy(fontSize = 11.5.sp),
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = tileSubtitle(flow, queuePosition, pendingPosition, tab.isCompleted, tab.lastOtp),
                        style = MaterialTheme.typography.labelSmall.copy(
                            fontSize = 9.5.sp,
                            fontFamily = JetBrainsMono,
                        ),
                        color = when {
                            queuePosition > 0 -> MaterialTheme.colorScheme.secondary
                            tab.isCompleted || flow.currentStep == AuthStep.COMPLETED -> MaterialTheme.colorScheme.primary
                            flow.currentStep == AuthStep.FAILED -> MaterialTheme.colorScheme.error
                            else -> MaterialTheme.colorScheme.onSurfaceVariant
                        },
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }

                // 1-tap flow toggle per tile
                Box(
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .size(30.dp)
                        .clip(CircleShape)
                        .clickable(onClick = onToggleFlow),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = if (flow.isRunning || pendingPosition > 0) VaultIcons.Stop else Icons.Filled.PlayArrow,
                        contentDescription = if (flow.isRunning || pendingPosition > 0) "Dừng" else "Chạy",
                        tint = if (flow.isRunning || pendingPosition > 0) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(16.dp),
                    )
                }

                // Quick actions menu per tile
                Box {
                    Box(
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .size(28.dp)
                            .clip(CircleShape)
                            .clickable { menuExpanded = true },
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            imageVector = Icons.Filled.MoreVert,
                            contentDescription = stringResource(R.string.action_more),
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(15.dp),
                        )
                    }
                    DropdownMenu(
                        expanded = menuExpanded,
                        onDismissRequest = { menuExpanded = false },
                    ) {
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.action_profile_data)) },
                            leadingIcon = { Icon(VaultIcons.Shield, null, modifier = Modifier.size(18.dp)) },
                            onClick = { menuExpanded = false; onOpenProfile() },
                        )
                        DropdownMenuItem(
                            text = {
                                Text(
                                    if (tab.isPinned) stringResource(R.string.action_unpin_tab)
                                    else stringResource(R.string.action_pin_tab)
                                )
                            },
                            leadingIcon = { Icon(VaultIcons.PushPin, null, modifier = Modifier.size(18.dp)) },
                            onClick = { menuExpanded = false; onTogglePinned() },
                        )
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.action_open_inbox)) },
                            leadingIcon = { Icon(VaultIcons.Mail, null, modifier = Modifier.size(18.dp)) },
                            onClick = { menuExpanded = false; onOpenInbox() },
                        )
                        DropdownMenuItem(
                            text = {
                                Text(
                                    if (tab.isCompleted) stringResource(R.string.action_unmark_done)
                                    else stringResource(R.string.action_mark_done)
                                )
                            },
                            leadingIcon = { Icon(Icons.Filled.CheckCircle, null, modifier = Modifier.size(18.dp)) },
                            onClick = { menuExpanded = false; onToggleCompleted() },
                        )
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.desktop_mode_label)) },
                            leadingIcon = { Icon(VaultIcons.DesktopWindows, null, modifier = Modifier.size(18.dp)) },
                            trailingIcon = if (tab.isDesktopMode) {
                                { Icon(Icons.Filled.CheckCircle, null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(16.dp)) }
                            } else null,
                            onClick = { menuExpanded = false; onToggleDesktop() },
                        )
                        DropdownMenuItem(
                            text = {
                                Text(
                                    if (tab.isHidden) stringResource(R.string.action_unhide_tab)
                                    else stringResource(R.string.action_hide_tab)
                                )
                            },
                            leadingIcon = {
                                Icon(
                                    if (tab.isHidden) VaultIcons.Visibility else VaultIcons.VisibilityOff,
                                    null,
                                    modifier = Modifier.size(18.dp),
                                )
                            },
                            onClick = { menuExpanded = false; onToggleHidden() },
                        )
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.action_rename_tab)) },
                            leadingIcon = { Icon(Icons.Filled.Edit, null, modifier = Modifier.size(18.dp)) },
                            onClick = { menuExpanded = false; onRename() },
                        )
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.action_wipe_web_keep_mail)) },
                            leadingIcon = { Icon(VaultIcons.CleaningServices, null, modifier = Modifier.size(18.dp)) },
                            onClick = { menuExpanded = false; onQuickWipeWebOnly() },
                        )
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.action_wipe_all_new_mail)) },
                            leadingIcon = { Icon(VaultIcons.DeleteSweep, null, modifier = Modifier.size(18.dp)) },
                            onClick = { menuExpanded = false; onResetSession() },
                        )
                        HorizontalDivider()
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.action_close_tab), color = MaterialTheme.colorScheme.error) },
                            leadingIcon = { Icon(Icons.Filled.Close, null, tint = MaterialTheme.colorScheme.error, modifier = Modifier.size(18.dp)) },
                            onClick = { menuExpanded = false; onClose() },
                        )
                    }
                }
            }

            // 6-segment mini progress line
            if (flow.currentStep != AuthStep.IDLE) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(3.dp),
                    horizontalArrangement = Arrangement.spacedBy(1.5.dp),
                ) {
                    orderedMilestones.forEach { m ->
                        val st = flow.milestones[m] ?: StepBadgeStatus.PENDING
                        val segColor = when (st) {
                            StepBadgeStatus.DONE -> MaterialTheme.colorScheme.primary
                            StepBadgeStatus.ACTIVE -> MaterialTheme.colorScheme.primary.copy(alpha = 0.6f)
                            StepBadgeStatus.WAITING_USER, StepBadgeStatus.RETRYING -> MaterialTheme.colorScheme.secondary
                            StepBadgeStatus.ERROR -> MaterialTheme.colorScheme.error
                            StepBadgeStatus.PENDING -> MaterialTheme.colorScheme.outlineVariant
                        }
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .height(3.dp)
                                .background(segColor),
                        )
                    }
                }
            } else if (progress in 1..99) {
                LinearProgressIndicator(
                    progress = { progress / 100f },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(2.5.dp),
                    color = MaterialTheme.colorScheme.primary,
                    trackColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                )
            } else {
                HorizontalDivider(thickness = 1.dp, color = MaterialTheme.colorScheme.outlineVariant)
            }

            // Scaled Live WebView Viewport OR Hoisted Placeholder
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(206.dp)
                    .background(MaterialTheme.colorScheme.surface),
            ) {
                if (isHoistedToStage) {
                    HoistedPlaceholder(queuePosition = queuePosition.coerceAtLeast(1))
                } else {
                    MiniWebViewSlot(
                        tab = tab,
                        webViewPool = webViewPool,
                        webViewResetCounter = webViewResetCounter,
                        darkTheme = darkTheme,
                        modifier = Modifier.fillMaxSize(),
                    )
                }

                // Touch-shield overlay so LazyVerticalGrid scrolls cleanly & tap focuses/opens tab (long-press multi-selects)
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(
                            if (isSelected) MaterialTheme.colorScheme.primary.copy(alpha = 0.14f)
                            else androidx.compose.ui.graphics.Color.Transparent
                        )
                        .combinedClickable(
                            onClick = onCardTap,
                            onLongClick = onLongClick,
                        ),
                )

                // Micro isolation status badge OR selection checkbox top-left
                if (isSelectionMode) {
                    Surface(
                        shape = CircleShape,
                        color = MaterialTheme.colorScheme.surface.copy(alpha = 0.92f),
                        modifier = Modifier
                            .align(Alignment.TopStart)
                            .padding(6.dp),
                    ) {
                        Icon(
                            imageVector = if (isSelected) VaultIcons.CheckBox else VaultIcons.CheckBoxOutlineBlank,
                            contentDescription = if (isSelected) "Đã chọn" else "Chưa chọn",
                            tint = if (isSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier
                                .padding(2.dp)
                                .size(18.dp),
                        )
                    }
                } else {
                    Surface(
                        shape = RoundedCornerShape(6.dp),
                        color = if (isMultiProfileSupported) {
                            MaterialTheme.colorScheme.surfaceContainerHighest.copy(alpha = 0.88f)
                        } else {
                            MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.92f)
                        },
                        modifier = Modifier
                            .align(Alignment.TopStart)
                            .padding(6.dp)
                            .minimumInteractiveComponentSize()
                            .clip(RoundedCornerShape(6.dp))
                            .clickable(onClick = onOpenProfile),
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 5.dp, vertical = 2.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Icon(
                                imageVector = VaultIcons.Shield,
                                contentDescription = null,
                                tint = if (isMultiProfileSupported) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error,
                                modifier = Modifier.size(10.dp),
                            )
                            Spacer(Modifier.width(3.dp))
                            Text(
                                text = if (isMultiProfileSupported) {
                                    stringResource(R.string.isolated_short_label)
                                } else {
                                    stringResource(R.string.shared_fallback_short_label)
                                },
                                style = MaterialTheme.typography.labelSmall.copy(fontSize = 8.5.sp, fontWeight = FontWeight.SemiBold),
                                color = if (isMultiProfileSupported) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onErrorContainer,
                            )
                        }
                    }
                }

                // Bottom-left contextual badge: CAPTCHA Queue > Concurrency Queue > Copyable OTP
                val otp = flow.detectedOtp ?: tab.lastOtp
                when {
                    queuePosition > 0 && !isHoistedToStage -> {
                        Surface(
                            shape = RoundedCornerShape(8.dp),
                            color = MaterialTheme.colorScheme.secondary,
                            modifier = Modifier
                                .align(Alignment.BottomStart)
                                .padding(6.dp),
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Icon(VaultIcons.PanTool, null, tint = MaterialTheme.colorScheme.onSecondary, modifier = Modifier.size(11.dp))
                                Spacer(Modifier.width(4.dp))
                                Text(
                                    text = "Chờ #$queuePosition",
                                    style = MaterialTheme.typography.labelSmall.copy(
                                        fontFamily = JetBrainsMono,
                                        fontWeight = FontWeight.Bold,
                                        fontSize = 10.sp,
                                    ),
                                    color = MaterialTheme.colorScheme.onSecondary,
                                )
                            }
                        }
                    }
                    pendingPosition > 0 -> {
                        Surface(
                            shape = RoundedCornerShape(8.dp),
                            color = MaterialTheme.colorScheme.tertiaryContainer,
                            modifier = Modifier
                                .align(Alignment.BottomStart)
                                .padding(6.dp),
                        ) {
                            Text(
                                text = "Lượt #$pendingPosition",
                                style = MaterialTheme.typography.labelSmall.copy(
                                    fontFamily = JetBrainsMono,
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 9.5.sp,
                                ),
                                color = MaterialTheme.colorScheme.onTertiaryContainer,
                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 3.dp),
                            )
                        }
                    }
                    !otp.isNullOrBlank() -> {
                        Surface(
                            shape = RoundedCornerShape(8.dp),
                            color = MaterialTheme.colorScheme.primaryContainer,
                            modifier = Modifier
                                .align(Alignment.BottomStart)
                                .padding(6.dp)
                                .clip(RoundedCornerShape(8.dp))
                                .clickable { onCopyOtp(otp) },
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 3.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(
                                    text = otp,
                                    style = MaterialTheme.typography.labelSmall.copy(
                                        fontFamily = JetBrainsMono,
                                        fontWeight = FontWeight.Bold,
                                        fontSize = 10.sp,
                                    ),
                                    color = MaterialTheme.colorScheme.primary,
                                )
                                Spacer(Modifier.width(3.dp))
                                Icon(VaultIcons.ContentCopy, null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(10.dp))
                            }
                        }
                    }
                }

                // Fullscreen corner hint chip
                Surface(
                    shape = RoundedCornerShape(6.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerHighest.copy(alpha = 0.85f),
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .padding(6.dp),
                ) {
                    Icon(
                        imageVector = VaultIcons.OpenInFull,
                        contentDescription = stringResource(R.string.action_single_tab),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier
                            .padding(4.dp)
                            .size(12.dp),
                    )
                }
            }
        }
    }
}

/**
 * Mounts the REAL isolated WebView at logical mobile width (390dp) and uniformly scales it down
 * via View scaleX/scaleY so the entire VMOS form renders crisply inside the miniature grid tile.
 * Automatically rescales whenever container bounds change without losing DOM/JS state.
 */
@Composable
private fun MiniWebViewSlot(
    tab: BrowserTabEntity,
    webViewPool: IsolatedWebViewPool,
    webViewResetCounter: Int,
    darkTheme: Boolean,
    modifier: Modifier = Modifier,
) {
    AndroidView(
        modifier = modifier,
        factory = { ctx ->
            FrameLayout(ctx).apply {
                clipChildren = true
                clipToPadding = true
                layoutParams = ViewGroup.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.MATCH_PARENT,
                )
                addOnLayoutChangeListener { view, _, _, _, _, _, _, _, _ ->
                    val host = view as FrameLayout
                    val child = if (host.childCount > 0) host.getChildAt(0) as? WebView else null
                    if (child != null) {
                        applyMiniScale(host, child)
                    }
                }
            }
        },
        update = { container ->
            // Read reset counter to trigger reattachment if WebView was recreated
            val ignored = webViewResetCounter
            if (ignored < 0) return@AndroidView
            val target = webViewPool.getOrCreateWebView(tab, darkTheme)
            if (container.childCount != 1 || container.getChildAt(0) !== target) {
                (target.parent as? ViewGroup)?.removeView(target)
                container.removeAllViews()
                container.addView(target)
                target.onResume()
                applyMiniScale(container, target)
            } else {
                applyMiniScale(container, target)
            }
        },
    )
}

private fun applyMiniScale(container: FrameLayout, webView: WebView) {
    val tileW = container.width
    val tileH = container.height
    if (tileW <= 0 || tileH <= 0) return

    val density = container.resources.displayMetrics.density
    val logicalWidthPx = (390f * density).roundToInt().coerceAtLeast(tileW)
    val scale = tileW.toFloat() / logicalWidthPx.toFloat()
    val logicalHeightPx = (tileH / scale).roundToInt().coerceAtLeast(tileH)

    val lp = webView.layoutParams
    if (lp == null || lp.width != logicalWidthPx || lp.height != logicalHeightPx) {
        webView.layoutParams = FrameLayout.LayoutParams(logicalWidthPx, logicalHeightPx)
    }
    webView.pivotX = 0f
    webView.pivotY = 0f
    webView.scaleX = scale
    webView.scaleY = scale
    webView.translationX = 0f
    webView.translationY = 0f
    webView.visibility = View.VISIBLE
}

@Composable
private fun HoistedPlaceholder(queuePosition: Int) {
    val pulse = rememberInfiniteTransition(label = "hoisted_pulse")
    val alpha by pulse.animateFloat(
        initialValue = 0.45f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(900), RepeatMode.Reverse),
        label = "pulse_alpha",
    )

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.35f)),
        contentAlignment = Alignment.Center,
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            modifier = Modifier.padding(12.dp),
        ) {
            Icon(
                imageVector = VaultIcons.PanTool,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.secondary,
                modifier = Modifier
                    .size(28.dp)
                    .alpha(alpha),
            )
            Spacer(Modifier.height(6.dp))
            Text(
                text = "Đang tách ra #$queuePosition",
                style = MaterialTheme.typography.labelLarge.copy(fontSize = 11.5.sp),
                color = MaterialTheme.colorScheme.onSecondaryContainer,
            )
            Text(
                text = "Chạm để mở khung giải",
                style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun TileStatusIcon(flow: AuthFlowState, queuePosition: Int, isCompleted: Boolean) {
    when {
        queuePosition > 0 -> Icon(
            imageVector = VaultIcons.PanTool,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.secondary,
            modifier = Modifier.size(14.dp),
        )
        isCompleted || flow.currentStep == AuthStep.COMPLETED -> Icon(
            imageVector = Icons.Filled.CheckCircle,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.primary,
            modifier = Modifier.size(14.dp),
        )
        flow.currentStep == AuthStep.FAILED -> Icon(
            imageVector = VaultIcons.ErrorOutline,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.error,
            modifier = Modifier.size(14.dp),
        )
        flow.isRunning -> CircularProgressIndicator(
            modifier = Modifier.size(12.dp),
            strokeWidth = 1.8.dp,
            color = MaterialTheme.colorScheme.primary,
        )
        else -> Box(
            modifier = Modifier
                .size(8.dp)
                .clip(CircleShape)
                .background(MaterialTheme.colorScheme.outline),
        )
    }
}

private fun tileSubtitle(
    flow: AuthFlowState,
    queuePosition: Int,
    pendingPosition: Int,
    isCompleted: Boolean,
    lastOtp: String?,
): String = when {
    queuePosition > 0 -> "CAPTCHA #$queuePosition"
    pendingPosition > 0 -> "Chờ lượt #$pendingPosition"
    isCompleted && flow.currentStep == AuthStep.IDLE -> lastOtp?.let { "Xong · $it" } ?: "Đã xong"
    flow.currentStep == AuthStep.IDLE -> "Sẵn sàng"
    flow.currentStep == AuthStep.FILLING_EMAIL -> "Điền mail…"
    flow.currentStep == AuthStep.SUBMITTING_LOGIN -> "Đăng nhập…"
    flow.currentStep == AuthStep.CHECKING_CAPTCHA -> "So sánh CAPTCHA"
    flow.currentStep == AuthStep.WAITING_USER_CAPTCHA -> if (flow.captchaLostAtMs > 0L) "Bấm lại…" else "Chờ kéo"
    flow.currentStep == AuthStep.RETRYING_SEND_CODE -> "Tự gửi lại…"
    flow.currentStep == AuthStep.WAITING_OTP_MAIL -> flow.countdownSeconds?.let { "Đợi OTP · ${it}s" } ?: "Đợi OTP…"
    flow.currentStep == AuthStep.FILLING_OTP -> "Điền OTP…"
    flow.currentStep == AuthStep.COMPLETED -> (flow.detectedOtp ?: lastOtp)?.let { "Xong · $it" } ?: "Hoàn tất!"
    flow.currentStep == AuthStep.FAILED -> "Tạm dừng"
    else -> ""
}
