package com.example.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.R
import com.example.browser.AuthFlowState
import com.example.browser.AuthStep
import com.example.browser.FlowMilestone
import com.example.browser.StepBadgeStatus
import com.example.data.local.BrowserTabEntity
import com.example.ui.theme.JetBrainsMono
import com.example.ui.theme.VaultIcons

/**
 * Slim direct-action strip under the top bar allowing instant tab switching, hiding the active
 * tab into background auto-run, inspecting hidden background tabs, and 1-tap tab data wiping
 * — all without opening the full Multi-Tab Manager.
 */
@Composable
fun QuickTabControlStrip(
    visibleTabs: List<BrowserTabEntity>,
    hiddenTabs: List<BrowserTabEntity>,
    hiddenRunningCount: Int,
    activeTab: BrowserTabEntity?,
    authFlows: Map<String, AuthFlowState>,
    captchaQueue: List<String>,
    pendingStartQueue: List<String>,
    completedTabsCount: Int,
    onSelectTab: (String) -> Unit,
    onCreateTab: () -> Unit,
    onOpenCaptchaStage: () -> Unit,
    onHideActiveTab: () -> Unit,
    onOpenHiddenTabs: () -> Unit,
    onQuickWipeWebOnly: () -> Unit,
    onResetWithNewMail: () -> Unit,
    onWipeCompletedTabs: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var wipeMenuExpanded by remember { mutableStateOf(false) }

    Surface(
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        modifier = modifier.fillMaxWidth(),
    ) {
        Column {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp)
                    .padding(start = 8.dp, end = 2.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(
                    modifier = Modifier
                        .weight(1f)
                        .horizontalScroll(rememberScrollState()),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    // Compact pill for hidden background tabs (always visible when >= 1 hidden)
                    if (hiddenTabs.isNotEmpty()) {
                        Surface(
                            shape = RoundedCornerShape(10.dp),
                            color = if (hiddenRunningCount > 0) {
                                MaterialTheme.colorScheme.tertiaryContainer
                            } else {
                                MaterialTheme.colorScheme.surfaceContainerHighest
                            },
                            border = BorderStroke(
                                1.dp,
                                if (hiddenRunningCount > 0) MaterialTheme.colorScheme.tertiary.copy(alpha = 0.65f)
                                else MaterialTheme.colorScheme.outlineVariant,
                            ),
                            modifier = Modifier
                                .minimumInteractiveComponentSize()
                                .height(32.dp)
                                .clip(RoundedCornerShape(10.dp))
                                .clickable(onClick = onOpenHiddenTabs)
                                .testTag("hidden_tabs_pill"),
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp),
                            ) {
                                Icon(
                                    imageVector = VaultIcons.VisibilityOff,
                                    contentDescription = null,
                                    tint = if (hiddenRunningCount > 0) {
                                        MaterialTheme.colorScheme.tertiary
                                    } else {
                                        MaterialTheme.colorScheme.onSurfaceVariant
                                    },
                                    modifier = Modifier.size(13.dp),
                                )
                                Text(
                                    text = buildString {
                                        append(stringResource(R.string.hidden_tabs_badge, hiddenTabs.size))
                                        if (hiddenRunningCount > 0) append(" · $hiddenRunningCount chạy")
                                    },
                                    style = MaterialTheme.typography.labelSmall.copy(
                                        fontWeight = FontWeight.Bold,
                                        fontSize = 10.5.sp,
                                    ),
                                    color = if (hiddenRunningCount > 0) {
                                        MaterialTheme.colorScheme.onTertiaryContainer
                                    } else {
                                        MaterialTheme.colorScheme.onSurface
                                    },
                                    maxLines = 1,
                                )
                            }
                        }
                    }

                    visibleTabs.forEach { tab ->
                        val isActive = tab.id == activeTab?.id
                        val flow = authFlows[tab.id]
                        val isWaitingCaptcha = captchaQueue.contains(tab.id)
                        val isRunning = flow?.isRunning == true
                        val isQueued = pendingStartQueue.contains(tab.id)
                        val dotColor = when {
                            isWaitingCaptcha -> MaterialTheme.colorScheme.secondary
                            tab.isCompleted || flow?.currentStep == AuthStep.COMPLETED -> MaterialTheme.colorScheme.primary
                            flow?.currentStep == AuthStep.FAILED -> MaterialTheme.colorScheme.error
                            isRunning || isQueued -> MaterialTheme.colorScheme.tertiary
                            isActive -> MaterialTheme.colorScheme.primary
                            else -> MaterialTheme.colorScheme.outline
                        }

                        Surface(
                            shape = RoundedCornerShape(10.dp),
                            color = when {
                                isActive -> MaterialTheme.colorScheme.primaryContainer
                                isWaitingCaptcha -> MaterialTheme.colorScheme.secondaryContainer
                                else -> MaterialTheme.colorScheme.surfaceContainerLowest
                            },
                            border = BorderStroke(
                                width = if (isActive || isWaitingCaptcha) 1.4.dp else 1.dp,
                                color = when {
                                    isActive -> MaterialTheme.colorScheme.primary
                                    isWaitingCaptcha -> MaterialTheme.colorScheme.secondary
                                    else -> MaterialTheme.colorScheme.outlineVariant
                                },
                            ),
                            modifier = Modifier
                                .minimumInteractiveComponentSize()
                                .height(32.dp)
                                .clip(RoundedCornerShape(10.dp))
                                .clickable { onSelectTab(tab.id) }
                                .testTag("quick_tab_pill_${tab.id}"),
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(5.dp),
                            ) {
                                if (isRunning) {
                                    CircularProgressIndicator(
                                        modifier = Modifier.size(10.dp),
                                        strokeWidth = 1.6.dp,
                                        color = dotColor,
                                    )
                                } else {
                                    Box(
                                        modifier = Modifier
                                            .size(7.dp)
                                            .clip(CircleShape)
                                            .background(dotColor),
                                    )
                                }
                                Text(
                                    text = tab.label,
                                    style = MaterialTheme.typography.labelSmall.copy(
                                        fontWeight = if (isActive) FontWeight.Bold else FontWeight.Medium,
                                        fontSize = 11.sp,
                                    ),
                                    color = if (isActive) {
                                        MaterialTheme.colorScheme.onPrimaryContainer
                                    } else {
                                        MaterialTheme.colorScheme.onSurface
                                    },
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                    }

                    // Instant + Tab pill
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = MaterialTheme.colorScheme.surfaceContainerLowest,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .size(32.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .clickable(onClick = onCreateTab)
                            .testTag("quick_new_tab_button"),
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = Icons.Filled.Add,
                                contentDescription = stringResource(R.string.action_new_tab),
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(16.dp),
                            )
                        }
                    }
                }

                // Direct 1-tap CAPTCHA-only spotlight button for the currently open tab
                if (activeTab != null) {
                    val activeNeedsCaptcha = captchaQueue.contains(activeTab.id)
                    IconButton(
                        onClick = onOpenCaptchaStage,
                        modifier = Modifier.testTag("quick_captcha_stage_button"),
                    ) {
                        Icon(
                            imageVector = VaultIcons.CropFree,
                            contentDescription = stringResource(R.string.captcha_mode_only),
                            tint = if (activeNeedsCaptcha) {
                                MaterialTheme.colorScheme.secondary
                            } else {
                                MaterialTheme.colorScheme.primary
                            },
                            modifier = Modifier.size(19.dp),
                        )
                    }
                }

                // Direct 1-tap Hide Active Tab button (keeps auto running silently in background)
                if (activeTab != null) {
                    IconButton(
                        onClick = onHideActiveTab,
                        modifier = Modifier.testTag("quick_hide_tab_button"),
                    ) {
                        Icon(
                            imageVector = VaultIcons.VisibilityOff,
                            contentDescription = stringResource(R.string.action_hide_tab),
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(18.dp),
                        )
                    }
                }

                // Direct Quick Wipe menu button (web-only keep mail / full reset / wipe completed)
                Box {
                    IconButton(
                        onClick = { wipeMenuExpanded = true },
                        modifier = Modifier.testTag("quick_wipe_data_button"),
                    ) {
                        Icon(
                            imageVector = VaultIcons.CleaningServices,
                            contentDescription = stringResource(R.string.action_wipe_web_keep_mail),
                            tint = if (activeTab != null) {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            } else {
                                MaterialTheme.colorScheme.outline
                            },
                            modifier = Modifier.size(18.dp),
                        )
                    }
                    DropdownMenu(
                        expanded = wipeMenuExpanded,
                        onDismissRequest = { wipeMenuExpanded = false },
                    ) {
                        if (activeTab != null) {
                            DropdownMenuItem(
                                text = { Text(stringResource(R.string.action_wipe_web_keep_mail)) },
                                leadingIcon = {
                                    Icon(VaultIcons.CleaningServices, null, modifier = Modifier.size(18.dp))
                                },
                                onClick = {
                                    wipeMenuExpanded = false
                                    onQuickWipeWebOnly()
                                },
                            )
                            DropdownMenuItem(
                                text = {
                                    Text(
                                        stringResource(R.string.action_wipe_all_new_mail),
                                        color = MaterialTheme.colorScheme.error,
                                    )
                                },
                                leadingIcon = {
                                    Icon(
                                        VaultIcons.DeleteSweep,
                                        null,
                                        tint = MaterialTheme.colorScheme.error,
                                        modifier = Modifier.size(18.dp),
                                    )
                                },
                                onClick = {
                                    wipeMenuExpanded = false
                                    onResetWithNewMail()
                                },
                            )
                        }
                        if (completedTabsCount > 0) {
                            if (activeTab != null) HorizontalDivider()
                            DropdownMenuItem(
                                text = {
                                    Text("${stringResource(R.string.action_wipe_completed)} ($completedTabsCount)")
                                },
                                leadingIcon = {
                                    Icon(VaultIcons.TaskAlt, null, modifier = Modifier.size(18.dp))
                                },
                                onClick = {
                                    wipeMenuExpanded = false
                                    onWipeCompletedTabs()
                                },
                            )
                        }
                    }
                }
            }
            HorizontalDivider(thickness = 1.dp, color = MaterialTheme.colorScheme.outlineVariant)
        }
    }
}

/**
 * Full-area live command card rendered when all tabs are hidden into background auto-run mode.
 */
@Composable
fun AllTabsHiddenCommandCard(
    hiddenTabs: List<BrowserTabEntity>,
    authFlows: Map<String, AuthFlowState>,
    captchaQueue: List<String>,
    pendingStartQueue: List<String>,
    onUnhideTab: (String) -> Unit,
    onUnhideAll: () -> Unit,
    onToggleFlow: (String) -> Unit,
    onStartAll: () -> Unit,
    onStopAll: () -> Unit,
    onCreateNewTab: () -> Unit,
    onQuickWipeTab: (BrowserTabEntity) -> Unit,
    onCopyOtp: (String) -> Unit,
    onFocusCaptcha: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val anyRunning = authFlows.values.any { it.isRunning } || pendingStartQueue.isNotEmpty()

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .padding(16.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Spacer(Modifier.height(12.dp))
        Surface(
            shape = CircleShape,
            color = MaterialTheme.colorScheme.tertiaryContainer,
            modifier = Modifier.size(56.dp),
        ) {
            Box(contentAlignment = Alignment.Center) {
                Icon(
                    imageVector = VaultIcons.VisibilityOff,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onTertiaryContainer,
                    modifier = Modifier.size(26.dp),
                )
            }
        }
        Spacer(Modifier.height(12.dp))
        Text(
            text = stringResource(R.string.hidden_tabs_sheet_title, hiddenTabs.size),
            style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
            color = MaterialTheme.colorScheme.onBackground,
            textAlign = TextAlign.Center,
        )
        Spacer(Modifier.height(4.dp))
        Text(
            text = "Các tab vẫn giữ kết nối & chạy tự động ngầm. Khi cần kéo CAPTCHA khung giải sẽ tự bật.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
        )
        Spacer(Modifier.height(14.dp))

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Button(
                onClick = if (anyRunning) onStopAll else onStartAll,
                colors = ButtonDefaults.buttonColors(
                    containerColor = if (anyRunning) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary,
                ),
                modifier = Modifier
                    .weight(1f)
                    .height(48.dp),
                shape = RoundedCornerShape(12.dp),
            ) {
                Icon(
                    imageVector = if (anyRunning) VaultIcons.Stop else VaultIcons.AutoAwesome,
                    contentDescription = null,
                    modifier = Modifier.size(16.dp),
                )
                Spacer(Modifier.width(5.dp))
                Text(
                    if (anyRunning) stringResource(R.string.action_stop_short)
                    else stringResource(R.string.action_auto_all),
                    maxLines = 1,
                )
            }
            OutlinedButton(
                onClick = onUnhideAll,
                modifier = Modifier
                    .weight(1f)
                    .height(48.dp),
                shape = RoundedCornerShape(12.dp),
            ) {
                Icon(VaultIcons.Visibility, null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(5.dp))
                Text(stringResource(R.string.action_unhide_all), maxLines = 1)
            }
        }
        Spacer(Modifier.height(8.dp))
        TextButton(onClick = onCreateNewTab, modifier = Modifier.height(48.dp)) {
            Icon(Icons.Filled.Add, null, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(4.dp))
            Text("Mở thêm tab mới")
        }

        Spacer(Modifier.height(6.dp))
        LazyColumn(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f),
            verticalArrangement = Arrangement.spacedBy(8.dp),
            contentPadding = PaddingValues(bottom = 16.dp),
        ) {
            items(hiddenTabs, key = { it.id }) { tab ->
                HiddenTabControlRow(
                    tab = tab,
                    flow = authFlows[tab.id] ?: AuthFlowState(tabId = tab.id),
                    captchaPos = captchaQueue.indexOf(tab.id).let { if (it >= 0) it + 1 else 0 },
                    pendingPos = pendingStartQueue.indexOf(tab.id).let { if (it >= 0) it + 1 else 0 },
                    onUnhide = { onUnhideTab(tab.id) },
                    onToggleFlow = { onToggleFlow(tab.id) },
                    onQuickWipe = { onQuickWipeTab(tab) },
                    onCopyOtp = onCopyOtp,
                    onFocusCaptcha = { onFocusCaptcha(tab.id) },
                )
            }
        }
    }
}

/**
 * Compact modal bottom sheet for managing hidden background tabs without entering Multi-Tab Grid.
 */
@Composable
fun HiddenTabsSheetContent(
    hiddenTabs: List<BrowserTabEntity>,
    authFlows: Map<String, AuthFlowState>,
    captchaQueue: List<String>,
    pendingStartQueue: List<String>,
    onUnhideTab: (String) -> Unit,
    onUnhideAll: () -> Unit,
    onToggleFlow: (String) -> Unit,
    onQuickWipeTab: (BrowserTabEntity) -> Unit,
    onCopyOtp: (String) -> Unit,
    onFocusCaptcha: (String) -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .heightIn(max = 520.dp),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = stringResource(R.string.hidden_tabs_sheet_title, hiddenTabs.size),
                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                color = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.weight(1f),
            )
            if (hiddenTabs.isNotEmpty()) {
                TextButton(
                    onClick = onUnhideAll,
                    modifier = Modifier.height(48.dp),
                ) {
                    Icon(VaultIcons.Visibility, null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text(stringResource(R.string.action_unhide_all))
                }
            }
            IconButton(onClick = onDismiss) {
                Icon(Icons.Filled.Close, contentDescription = stringResource(R.string.action_cancel))
            }
        }
        HorizontalDivider(thickness = 1.dp, color = MaterialTheme.colorScheme.outlineVariant)

        if (hiddenTabs.isEmpty()) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(32.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = stringResource(R.string.hidden_empty_hint),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                )
            }
        } else {
            LazyColumn(
                modifier = Modifier.fillMaxWidth(),
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                items(hiddenTabs, key = { it.id }) { tab ->
                    HiddenTabControlRow(
                        tab = tab,
                        flow = authFlows[tab.id] ?: AuthFlowState(tabId = tab.id),
                        captchaPos = captchaQueue.indexOf(tab.id).let { if (it >= 0) it + 1 else 0 },
                        pendingPos = pendingStartQueue.indexOf(tab.id).let { if (it >= 0) it + 1 else 0 },
                        onUnhide = { onUnhideTab(tab.id) },
                        onToggleFlow = { onToggleFlow(tab.id) },
                        onQuickWipe = { onQuickWipeTab(tab) },
                        onCopyOtp = onCopyOtp,
                        onFocusCaptcha = { onFocusCaptcha(tab.id) },
                    )
                }
            }
        }
    }
}

@Composable
private fun HiddenTabControlRow(
    tab: BrowserTabEntity,
    flow: AuthFlowState,
    captchaPos: Int,
    pendingPos: Int,
    onUnhide: () -> Unit,
    onToggleFlow: () -> Unit,
    onQuickWipe: () -> Unit,
    onCopyOtp: (String) -> Unit,
    onFocusCaptcha: () -> Unit,
) {
    val otp = flow.detectedOtp ?: tab.lastOtp
    val ordered = FlowMilestone.entries

    Surface(
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        border = BorderStroke(
            width = if (captchaPos > 0) 1.6.dp else 1.dp,
            color = if (captchaPos > 0) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.outlineVariant,
        ),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(modifier = Modifier.padding(start = 12.dp, end = 4.dp, top = 8.dp, bottom = 6.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                when {
                    captchaPos > 0 -> Icon(VaultIcons.PanTool, null, tint = MaterialTheme.colorScheme.secondary, modifier = Modifier.size(16.dp))
                    tab.isCompleted || flow.currentStep == AuthStep.COMPLETED -> Icon(Icons.Filled.CheckCircle, null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(16.dp))
                    flow.isRunning -> CircularProgressIndicator(modifier = Modifier.size(14.dp), strokeWidth = 2.dp)
                    else -> Box(Modifier.size(8.dp).clip(CircleShape).background(MaterialTheme.colorScheme.outline))
                }
                Spacer(Modifier.width(8.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = tab.label,
                        style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = when {
                            captchaPos > 0 -> "Chờ giải CAPTCHA #$captchaPos"
                            pendingPos > 0 -> "Chờ lượt chạy #$pendingPos"
                            flow.statusDetail.isNotBlank() -> flow.statusDetail
                            else -> tab.emailAddress ?: "Chưa có email"
                        },
                        style = MaterialTheme.typography.labelSmall,
                        color = if (captchaPos > 0) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }

                IconButton(onClick = onToggleFlow) {
                    Icon(
                        imageVector = if (flow.isRunning || pendingPos > 0) VaultIcons.Stop else Icons.Filled.PlayArrow,
                        contentDescription = if (flow.isRunning || pendingPos > 0) "Dừng" else "Chạy tự động",
                        tint = if (flow.isRunning || pendingPos > 0) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(20.dp),
                    )
                }
                IconButton(onClick = onQuickWipe) {
                    Icon(
                        imageVector = VaultIcons.CleaningServices,
                        contentDescription = stringResource(R.string.action_wipe_web_keep_mail),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(18.dp),
                    )
                }
                IconButton(onClick = onUnhide) {
                    Icon(
                        imageVector = VaultIcons.Visibility,
                        contentDescription = stringResource(R.string.action_unhide_tab),
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(20.dp),
                    )
                }
            }

            if (flow.currentStep != AuthStep.IDLE) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(end = 8.dp, top = 4.dp),
                    horizontalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    ordered.forEach { step ->
                        val color = when (flow.milestones[step] ?: StepBadgeStatus.PENDING) {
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
                                .clip(RoundedCornerShape(2.dp))
                                .background(color),
                        )
                    }
                }
            }

            if (captchaPos > 0 || !otp.isNullOrBlank()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 6.dp, end = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    if (captchaPos > 0) {
                        Surface(
                            shape = RoundedCornerShape(8.dp),
                            color = MaterialTheme.colorScheme.secondary,
                            modifier = Modifier
                                .minimumInteractiveComponentSize()
                                .clip(RoundedCornerShape(8.dp))
                                .clickable(onClick = onFocusCaptcha),
                        ) {
                            Text(
                                text = "Giải CAPTCHA #$captchaPos",
                                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                                color = MaterialTheme.colorScheme.onSecondary,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                            )
                        }
                    }
                    if (!otp.isNullOrBlank()) {
                        Surface(
                            shape = RoundedCornerShape(8.dp),
                            color = MaterialTheme.colorScheme.primaryContainer,
                            modifier = Modifier
                                .minimumInteractiveComponentSize()
                                .clip(RoundedCornerShape(8.dp))
                                .clickable { onCopyOtp(otp) },
                        ) {
                            Text(
                                text = "OTP $otp",
                                style = MaterialTheme.typography.labelSmall.copy(
                                    fontFamily = JetBrainsMono,
                                    fontWeight = FontWeight.Bold,
                                ),
                                color = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                            )
                        }
                    }
                }
            }
        }
    }
}
