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
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.R
import com.example.browser.AuthFlowState
import com.example.browser.AuthStep
import com.example.data.local.BrowserTabEntity
import com.example.ui.theme.JetBrainsMono
import com.example.ui.theme.VaultIcons

@Composable
fun TabSwitcherContent(
    tabs: List<BrowserTabEntity>,
    activeTabId: String?,
    authFlows: Map<String, AuthFlowState> = emptyMap(),
    captchaQueue: List<String> = emptyList(),
    pendingStartQueue: List<String> = emptyList(),
    isMultiProfileSupported: Boolean,
    onSelectTab: (String) -> Unit,
    onCreateNewTab: () -> Unit,
    onOpenMultiTab: () -> Unit = {},
    onOpenInboxForTab: (String) -> Unit = {},
    onOpenProfile: (String) -> Unit = {},
    onTogglePinned: (BrowserTabEntity) -> Unit = {},
    onCopyOtp: (String) -> Unit = {},
    onToggleTabFlow: (String) -> Unit = {},
    onToggleTabHidden: (BrowserTabEntity) -> Unit = {},
    onUnhideAll: () -> Unit = {},
    onStartAll: () -> Unit = {},
    onStopAll: () -> Unit = {},
    onQuickWipeWebOnly: (BrowserTabEntity) -> Unit = {},
    onWipeCompleted: () -> Unit = {},
    onRenameTab: (BrowserTabEntity) -> Unit,
    onResetSession: (BrowserTabEntity) -> Unit,
    onCloseTab: (BrowserTabEntity) -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val hiddenCount = tabs.count { it.isHidden }
    val completedCount = tabs.count { it.isCompleted }
    val anyRunning = authFlows.values.any { it.isRunning } || pendingStartQueue.isNotEmpty()

    Column(
        modifier = modifier
            .fillMaxWidth()
            .heightIn(max = 620.dp),
    ) {
        // Header row
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = stringResource(R.string.tab_switcher_title, tabs.size),
                    style = MaterialTheme.typography.titleLarge,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                if (hiddenCount > 0) {
                    Text(
                        text = "$hiddenCount tab đang ẩn chạy nền",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.tertiary,
                    )
                }
            }
            Button(
                onClick = onCreateNewTab,
                modifier = Modifier
                    .height(48.dp)
                    .testTag("create_new_tab_button"),
                contentPadding = PaddingValues(horizontal = 14.dp),
                shape = RoundedCornerShape(12.dp),
            ) {
                Icon(
                    imageVector = Icons.Filled.Add,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp),
                )
                Spacer(Modifier.width(6.dp))
                Text(stringResource(R.string.action_new_tab))
            }
            Spacer(Modifier.width(4.dp))
            IconButton(onClick = onDismiss) {
                Icon(
                    imageVector = Icons.Filled.Close,
                    contentDescription = stringResource(R.string.action_cancel),
                )
            }
        }

        // Fast batch orchestration bar directly inside Tab Switcher
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            TabBatchChip(
                icon = VaultIcons.GridView,
                label = stringResource(R.string.action_open_multi_tab),
                highlighted = false,
                onClick = onOpenMultiTab,
            )
            TabBatchChip(
                icon = if (anyRunning) VaultIcons.Stop else VaultIcons.PlaylistPlay,
                label = if (anyRunning) stringResource(R.string.action_stop_short) else stringResource(R.string.action_auto_all),
                highlighted = anyRunning,
                isDanger = anyRunning,
                onClick = if (anyRunning) onStopAll else onStartAll,
            )
            if (hiddenCount > 0) {
                TabBatchChip(
                    icon = VaultIcons.Visibility,
                    label = "${stringResource(R.string.action_unhide_all)} ($hiddenCount)",
                    highlighted = true,
                    onClick = onUnhideAll,
                )
            }
            if (completedCount > 0) {
                TabBatchChip(
                    icon = VaultIcons.CleaningServices,
                    label = "${stringResource(R.string.action_wipe_completed)} ($completedCount)",
                    highlighted = false,
                    onClick = onWipeCompleted,
                )
            }
        }

        if (!isMultiProfileSupported) {
            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 4.dp),
                shape = RoundedCornerShape(12.dp),
                color = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.7f),
            ) {
                Row(
                    modifier = Modifier.padding(10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(
                        imageVector = VaultIcons.WarningAmber,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onErrorContainer,
                        modifier = Modifier.size(18.dp),
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = stringResource(R.string.profile_fallback_warning),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onErrorContainer,
                    )
                }
            }
        }

        HorizontalDivider(
            thickness = 1.dp,
            color = MaterialTheme.colorScheme.outlineVariant,
            modifier = Modifier.padding(top = 6.dp),
        )

        LazyColumn(
            modifier = Modifier.fillMaxWidth(),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            items(tabs, key = { it.id }) { tab ->
                val isActive = tab.id == activeTabId
                val flow = authFlows[tab.id] ?: AuthFlowState(tabId = tab.id)
                val captchaPos = captchaQueue.indexOf(tab.id).let { if (it >= 0) it + 1 else 0 }
                val pendingPos = pendingStartQueue.indexOf(tab.id).let { if (it >= 0) it + 1 else 0 }
                IsolatedTabCard(
                    tab = tab,
                    isActive = isActive,
                    flow = flow,
                    captchaPos = captchaPos,
                    pendingPos = pendingPos,
                    onClick = { onSelectTab(tab.id) },
                    onOpenInbox = { onOpenInboxForTab(tab.id) },
                    onOpenProfile = { onOpenProfile(tab.id) },
                    onTogglePinned = { onTogglePinned(tab) },
                    onCopyOtp = onCopyOtp,
                    onToggleFlow = { onToggleTabFlow(tab.id) },
                    onToggleHidden = { onToggleTabHidden(tab) },
                    onQuickWipeWeb = { onQuickWipeWebOnly(tab) },
                    onRename = { onRenameTab(tab) },
                    onReset = { onResetSession(tab) },
                    onClose = { onCloseTab(tab) },
                )
            }
        }
    }
}

@Composable
private fun TabBatchChip(
    icon: ImageVector,
    label: String,
    highlighted: Boolean,
    isDanger: Boolean = false,
    onClick: () -> Unit,
) {
    Surface(
        shape = RoundedCornerShape(10.dp),
        color = when {
            isDanger -> MaterialTheme.colorScheme.errorContainer
            highlighted -> MaterialTheme.colorScheme.primaryContainer
            else -> MaterialTheme.colorScheme.surfaceContainerLow
        },
        border = BorderStroke(
            1.dp,
            when {
                isDanger -> MaterialTheme.colorScheme.error.copy(alpha = 0.5f)
                highlighted -> MaterialTheme.colorScheme.primary.copy(alpha = 0.5f)
                else -> MaterialTheme.colorScheme.outlineVariant
            },
        ),
        modifier = Modifier
            .minimumInteractiveComponentSize()
            .height(34.dp)
            .clip(RoundedCornerShape(10.dp))
            .clickable(onClick = onClick),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp),
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = when {
                    isDanger -> MaterialTheme.colorScheme.error
                    highlighted -> MaterialTheme.colorScheme.primary
                    else -> MaterialTheme.colorScheme.onSurfaceVariant
                },
                modifier = Modifier.size(15.dp),
            )
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                color = when {
                    isDanger -> MaterialTheme.colorScheme.onErrorContainer
                    highlighted -> MaterialTheme.colorScheme.onPrimaryContainer
                    else -> MaterialTheme.colorScheme.onSurface
                },
            )
        }
    }
}

@Composable
private fun IsolatedTabCard(
    tab: BrowserTabEntity,
    isActive: Boolean,
    flow: AuthFlowState,
    captchaPos: Int,
    pendingPos: Int,
    onClick: () -> Unit,
    onOpenInbox: () -> Unit = {},
    onOpenProfile: () -> Unit = {},
    onTogglePinned: () -> Unit = {},
    onCopyOtp: (String) -> Unit = {},
    onToggleFlow: () -> Unit,
    onToggleHidden: () -> Unit,
    onQuickWipeWeb: () -> Unit,
    onRename: () -> Unit,
    onReset: () -> Unit,
    onClose: () -> Unit,
) {
    val isFlowActive = flow.isRunning || pendingPos > 0
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .clickable(onClick = onClick)
            .testTag("tab_item_card"),
        shape = RoundedCornerShape(16.dp),
        color = when {
            isActive -> MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.35f)
            tab.isHidden -> MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = 0.25f)
            else -> MaterialTheme.colorScheme.surfaceContainerLow
        },
        border = BorderStroke(
            width = if (isActive || captchaPos > 0) 1.8.dp else 1.dp,
            color = when {
                captchaPos > 0 -> MaterialTheme.colorScheme.secondary
                isActive -> MaterialTheme.colorScheme.primary
                tab.isHidden -> MaterialTheme.colorScheme.tertiary.copy(alpha = 0.5f)
                else -> MaterialTheme.colorScheme.outlineVariant
            },
        ),
    ) {
        Column(modifier = Modifier.padding(start = 14.dp, end = 4.dp, top = 10.dp, bottom = 4.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                when {
                    captchaPos > 0 -> Icon(VaultIcons.PanTool, null, tint = MaterialTheme.colorScheme.secondary, modifier = Modifier.size(14.dp))
                    tab.isCompleted || flow.currentStep == AuthStep.COMPLETED -> Icon(Icons.Filled.CheckCircle, null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(14.dp))
                    flow.isRunning -> CircularProgressIndicator(modifier = Modifier.size(12.dp), strokeWidth = 1.8.dp)
                    else -> Box(
                        modifier = Modifier
                            .size(10.dp)
                            .clip(CircleShape)
                            .background(
                                if (isActive) MaterialTheme.colorScheme.primary
                                else MaterialTheme.colorScheme.outline
                            ),
                    )
                }
                Spacer(Modifier.width(8.dp))
                if (tab.isPinned) {
                    Icon(
                        imageVector = VaultIcons.PushPin,
                        contentDescription = "Đã ghim",
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(13.dp),
                    )
                    Spacer(Modifier.width(4.dp))
                }
                Text(
                    text = tab.label,
                    style = MaterialTheme.typography.titleMedium.copy(fontSize = 15.sp),
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                val otp = flow.detectedOtp ?: tab.lastOtp
                if (!otp.isNullOrBlank()) {
                    Surface(
                        shape = RoundedCornerShape(6.dp),
                        color = MaterialTheme.colorScheme.primaryContainer,
                        modifier = Modifier
                            .padding(end = 6.dp)
                            .clip(RoundedCornerShape(6.dp))
                            .clickable { onCopyOtp(otp) },
                    ) {
                        Text(
                            text = otp,
                            style = MaterialTheme.typography.labelSmall.copy(
                                fontFamily = JetBrainsMono,
                                fontWeight = FontWeight.Bold,
                                fontSize = 9.5.sp,
                            ),
                            color = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.padding(horizontal = 5.dp, vertical = 2.dp),
                        )
                    }
                }
                if (tab.isHidden) {
                    Surface(
                        shape = RoundedCornerShape(6.dp),
                        color = MaterialTheme.colorScheme.tertiaryContainer,
                        modifier = Modifier.padding(end = 6.dp),
                    ) {
                        Text(
                            text = "Ẩn",
                            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold, fontSize = 9.5.sp),
                            color = MaterialTheme.colorScheme.onTertiaryContainer,
                            modifier = Modifier.padding(horizontal = 5.dp, vertical = 2.dp),
                        )
                    }
                }
                if (captchaPos > 0) {
                    Surface(
                        shape = RoundedCornerShape(6.dp),
                        color = MaterialTheme.colorScheme.secondary,
                        modifier = Modifier.padding(end = 6.dp),
                    ) {
                        Text(
                            text = "CAPTCHA #$captchaPos",
                            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold, fontSize = 9.5.sp),
                            color = MaterialTheme.colorScheme.onSecondary,
                            modifier = Modifier.padding(horizontal = 5.dp, vertical = 2.dp),
                        )
                    }
                } else if (tab.unreadCount > 0) {
                    Surface(
                        shape = RoundedCornerShape(8.dp),
                        color = MaterialTheme.colorScheme.error,
                        modifier = Modifier.padding(end = 6.dp),
                    ) {
                        Text(
                            text = "${tab.unreadCount} mới",
                            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                            color = MaterialTheme.colorScheme.onError,
                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                        )
                    }
                }
                IconButton(onClick = onClose) {
                    Icon(
                        imageVector = VaultIcons.DeleteOutline,
                        contentDescription = stringResource(R.string.action_close_tab),
                        tint = MaterialTheme.colorScheme.error,
                        modifier = Modifier.size(20.dp),
                    )
                }
            }

            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.padding(end = 10.dp),
            ) {
                Icon(
                    imageVector = VaultIcons.Shield,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(14.dp),
                )
                Spacer(Modifier.width(4.dp))
                Text(
                    text = if (flow.isRunning) {
                        flow.statusDetail.ifBlank { "Đang chạy tự động…" }
                    } else {
                        stringResource(R.string.profile_isolated_badge)
                    },
                    style = MaterialTheme.typography.labelSmall,
                    color = if (flow.isRunning) MaterialTheme.colorScheme.tertiary else MaterialTheme.colorScheme.primary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false),
                )
                Spacer(Modifier.width(8.dp))
                Text(
                    text = "• ${tab.emailAddress ?: stringResource(R.string.mail_creating_label)}",
                    style = MaterialTheme.typography.labelMedium.copy(
                        fontFamily = JetBrainsMono,
                        fontSize = 10.5.sp,
                    ),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
            }

            // Direct per-tab action toolbar (48.dp touch targets, horizontally scrollable on compact screens)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.End,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconButton(onClick = onToggleFlow) {
                    Icon(
                        imageVector = if (isFlowActive) VaultIcons.Stop else Icons.Filled.PlayArrow,
                        contentDescription = if (isFlowActive) "Dừng tự động" else "Chạy tự động",
                        tint = if (isFlowActive) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(20.dp),
                    )
                }
                IconButton(onClick = onOpenInbox) {
                    Icon(
                        imageVector = VaultIcons.Mail,
                        contentDescription = stringResource(R.string.action_open_inbox),
                        tint = if (tab.unreadCount > 0) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(18.dp),
                    )
                }
                IconButton(onClick = onOpenProfile) {
                    Icon(
                        imageVector = VaultIcons.Shield,
                        contentDescription = stringResource(R.string.action_profile_data),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(18.dp),
                    )
                }
                IconButton(onClick = onTogglePinned) {
                    Icon(
                        imageVector = VaultIcons.PushPin,
                        contentDescription = if (tab.isPinned) stringResource(R.string.action_unpin_tab) else stringResource(R.string.action_pin_tab),
                        tint = if (tab.isPinned) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(17.dp),
                    )
                }
                IconButton(onClick = onToggleHidden) {
                    Icon(
                        imageVector = if (tab.isHidden) VaultIcons.Visibility else VaultIcons.VisibilityOff,
                        contentDescription = if (tab.isHidden) {
                            stringResource(R.string.action_unhide_tab)
                        } else {
                            stringResource(R.string.action_hide_tab)
                        },
                        tint = if (tab.isHidden) MaterialTheme.colorScheme.tertiary else MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(18.dp),
                    )
                }
                IconButton(onClick = onQuickWipeWeb) {
                    Icon(
                        imageVector = VaultIcons.CleaningServices,
                        contentDescription = stringResource(R.string.action_wipe_web_keep_mail),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(18.dp),
                    )
                }
                IconButton(onClick = onRename) {
                    Icon(
                        imageVector = Icons.Filled.Edit,
                        contentDescription = stringResource(R.string.action_rename_tab),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(18.dp),
                    )
                }
                IconButton(onClick = onReset) {
                    Icon(
                        imageVector = VaultIcons.DeleteSweep,
                        contentDescription = stringResource(R.string.action_wipe_all_new_mail),
                        tint = MaterialTheme.colorScheme.error.copy(alpha = 0.85f),
                        modifier = Modifier.size(18.dp),
                    )
                }
            }
        }
    }
}
