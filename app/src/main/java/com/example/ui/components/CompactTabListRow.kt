package com.example.ui.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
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
 * Ultra-compact single-row card for the advanced Multi-Tab Manager.
 * Lets users scan and operate many isolated tabs simultaneously with minimal memory overhead.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun CompactTabListRow(
    tab: BrowserTabEntity,
    isActiveTab: Boolean,
    isLoadedInRam: Boolean,
    isSelectionMode: Boolean = false,
    isSelected: Boolean = false,
    flow: AuthFlowState,
    queuePosition: Int,
    pendingPosition: Int,
    onCardTap: () -> Unit,
    onLongClick: () -> Unit = {},
    onToggleFlow: () -> Unit,
    onOpenProfile: () -> Unit,
    onOpenInbox: () -> Unit,
    onTogglePinned: () -> Unit,
    onToggleHidden: () -> Unit,
    onToggleCompleted: () -> Unit,
    onRename: () -> Unit,
    onQuickWipeWebOnly: () -> Unit,
    onResetSession: () -> Unit,
    onCopyOtp: (String) -> Unit,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var menuExpanded by remember { mutableStateOf(false) }
    val borderColor by animateColorAsState(
        targetValue = when {
            isSelected -> MaterialTheme.colorScheme.primary
            queuePosition > 0 -> MaterialTheme.colorScheme.secondary
            tab.isCompleted || flow.currentStep == AuthStep.COMPLETED -> MaterialTheme.colorScheme.primary
            flow.currentStep == AuthStep.FAILED -> MaterialTheme.colorScheme.error.copy(alpha = 0.75f)
            isActiveTab -> MaterialTheme.colorScheme.primary.copy(alpha = 0.7f)
            else -> MaterialTheme.colorScheme.outlineVariant
        },
        label = "compact_row_border",
    )

    val otp = flow.detectedOtp ?: tab.lastOtp
    val orderedMilestones = FlowMilestone.entries

    Surface(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .combinedClickable(
                onClick = onCardTap,
                onLongClick = onLongClick,
            )
            .testTag("compact_tab_row_${tab.id}"),
        shape = RoundedCornerShape(12.dp),
        color = if (isSelected) {
            MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f)
        } else {
            MaterialTheme.colorScheme.surfaceContainerLow
        },
        border = BorderStroke(if (isSelected || queuePosition > 0 || isActiveTab) 1.5.dp else 1.dp, borderColor),
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 10.dp, end = 2.dp, top = 6.dp, bottom = 5.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                // Selection checkbox or status dot / spinner / icon
                when {
                    isSelectionMode -> Icon(
                        imageVector = if (isSelected) VaultIcons.CheckBox else VaultIcons.CheckBoxOutlineBlank,
                        contentDescription = if (isSelected) "Đã chọn" else "Chưa chọn",
                        tint = if (isSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(20.dp),
                    )
                    queuePosition > 0 -> Icon(
                        imageVector = VaultIcons.PanTool,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.secondary,
                        modifier = Modifier.size(16.dp),
                    )
                    tab.isCompleted || flow.currentStep == AuthStep.COMPLETED -> Icon(
                        imageVector = Icons.Filled.CheckCircle,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(16.dp),
                    )
                    flow.currentStep == AuthStep.FAILED -> Icon(
                        imageVector = VaultIcons.ErrorOutline,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.error,
                        modifier = Modifier.size(16.dp),
                    )
                    flow.isRunning -> CircularProgressIndicator(
                        modifier = Modifier.size(14.dp),
                        strokeWidth = 1.8.dp,
                        color = MaterialTheme.colorScheme.primary,
                    )
                    else -> Box(
                        modifier = Modifier
                            .size(8.dp)
                            .clip(CircleShape)
                            .background(if (isLoadedInRam) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline),
                    )
                }

                Spacer(Modifier.width(8.dp))

                Column(modifier = Modifier.weight(1f)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        if (tab.isPinned) {
                            Icon(
                                imageVector = VaultIcons.PushPin,
                                contentDescription = "Đã ghim",
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(11.dp),
                            )
                        }
                        if (tab.isHidden) {
                            Icon(
                                imageVector = VaultIcons.VisibilityOff,
                                contentDescription = "Đang ẩn",
                                tint = MaterialTheme.colorScheme.tertiary,
                                modifier = Modifier.size(11.dp),
                            )
                        }
                        Text(
                            text = tab.label,
                            style = MaterialTheme.typography.titleSmall.copy(
                                fontWeight = FontWeight.Bold,
                                fontSize = 12.5.sp,
                            ),
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f, fill = false),
                        )
                        if (tab.groupTag.isNotBlank()) {
                            Surface(
                                shape = RoundedCornerShape(4.dp),
                                color = MaterialTheme.colorScheme.surfaceContainerHighest,
                            ) {
                                Text(
                                    text = tab.groupTag,
                                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 8.5.sp, fontWeight = FontWeight.SemiBold),
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.padding(horizontal = 4.dp, vertical = 1.dp),
                                )
                            }
                        }
                        if (tab.viewportPreset != BrowserTabEntity.VIEWPORT_MOBILE) {
                            Surface(
                                shape = RoundedCornerShape(4.dp),
                                color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.7f),
                            ) {
                                Text(
                                    text = if (tab.viewportPreset == BrowserTabEntity.VIEWPORT_TABLET) "TBL" else "PC",
                                    style = MaterialTheme.typography.labelSmall.copy(
                                        fontSize = 8.sp,
                                        fontWeight = FontWeight.Bold,
                                        fontFamily = JetBrainsMono,
                                    ),
                                    color = MaterialTheme.colorScheme.onSecondaryContainer,
                                    modifier = Modifier.padding(horizontal = 3.5.dp, vertical = 1.dp),
                                )
                            }
                        }
                    }

                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp),
                    ) {
                        Text(
                            text = compactRowSubtitle(flow, queuePosition, pendingPosition, tab),
                            style = MaterialTheme.typography.labelSmall.copy(
                                fontSize = 10.sp,
                                fontFamily = JetBrainsMono,
                            ),
                            color = when {
                                queuePosition > 0 -> MaterialTheme.colorScheme.secondary
                                flow.currentStep == AuthStep.FAILED -> MaterialTheme.colorScheme.error
                                tab.isCompleted || flow.currentStep == AuthStep.COMPLETED -> MaterialTheme.colorScheme.primary
                                else -> MaterialTheme.colorScheme.onSurfaceVariant
                            },
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f, fill = false),
                        )
                        if (isLoadedInRam) {
                            Text(
                                text = "· RAM",
                                style = MaterialTheme.typography.labelSmall.copy(fontSize = 8.5.sp, fontFamily = JetBrainsMono),
                                color = MaterialTheme.colorScheme.primary.copy(alpha = 0.8f),
                            )
                        }
                    }
                }

                // Inline OTP copy pill when present
                if (!otp.isNullOrBlank()) {
                    Surface(
                        shape = RoundedCornerShape(6.dp),
                        color = MaterialTheme.colorScheme.primaryContainer,
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .clip(RoundedCornerShape(6.dp))
                            .clickable { onCopyOtp(otp) },
                    ) {
                        Text(
                            text = otp,
                            style = MaterialTheme.typography.labelSmall.copy(
                                fontFamily = JetBrainsMono,
                                fontWeight = FontWeight.Bold,
                                fontSize = 10.sp,
                            ),
                            color = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 3.dp),
                        )
                    }
                }

                // 1-tap Profile & Isolation Sheet button
                Box(
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .size(30.dp)
                        .clip(CircleShape)
                        .clickable(onClick = onOpenProfile)
                        .testTag("compact_profile_button_${tab.id}"),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = VaultIcons.Shield,
                        contentDescription = stringResource(R.string.action_profile_data),
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(16.dp),
                    )
                }

                // 1-tap Auto Flow toggle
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
                        modifier = Modifier.size(17.dp),
                    )
                }

                // Overflow actions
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
                            modifier = Modifier.size(16.dp),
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
            }
        }
    }
}

private fun compactRowSubtitle(
    flow: AuthFlowState,
    queuePosition: Int,
    pendingPosition: Int,
    tab: BrowserTabEntity,
): String = when {
    queuePosition > 0 -> "Chờ CAPTCHA #$queuePosition"
    pendingPosition > 0 -> "Chờ lượt #$pendingPosition"
    flow.currentStep == AuthStep.FILLING_EMAIL -> "Đang điền mail…"
    flow.currentStep == AuthStep.SUBMITTING_LOGIN -> "Đang đăng nhập…"
    flow.currentStep == AuthStep.CHECKING_CAPTCHA -> "Kiểm tra CAPTCHA…"
    flow.currentStep == AuthStep.WAITING_USER_CAPTCHA -> "Chờ kéo CAPTCHA"
    flow.currentStep == AuthStep.RETRYING_SEND_CODE -> "Tự gửi lại…"
    flow.currentStep == AuthStep.WAITING_OTP_MAIL -> flow.countdownSeconds?.let { "Đợi OTP · ${it}s" } ?: "Đợi OTP…"
    flow.currentStep == AuthStep.FILLING_OTP -> "Đang điền OTP…"
    flow.currentStep == AuthStep.COMPLETED -> "Hoàn tất"
    flow.currentStep == AuthStep.FAILED -> "Tạm dừng"
    !tab.emailAddress.isNullOrBlank() -> tab.emailAddress
    else -> "Sẵn sàng"
}
