package com.example.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.spring
import androidx.compose.animation.expandVertically
import androidx.compose.animation.shrinkVertically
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.PlayArrow
import com.example.ui.theme.VaultIcons
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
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
import com.example.browser.CaptchaPhase
import com.example.browser.FlowMilestone
import com.example.browser.StepBadgeStatus
import com.example.ui.theme.JetBrainsMono

/**
 * Ultra-compact segmented progress strip docked directly below the locked address bar.
 * Never floats over or obscures the VMOS webpage / CAPTCHA slider area.
 */
@Composable
fun IntegratedProgressStrip(
    flowState: AuthFlowState,
    onToggleExpand: () -> Unit,
    onStop: () -> Unit,
    onRestart: () -> Unit,
    onDismiss: () -> Unit,
    onCopyOtp: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    AnimatedVisibility(
        visible = flowState.showHud && flowState.currentStep != AuthStep.IDLE,
        enter = expandVertically(animationSpec = spring()),
        exit = shrinkVertically(animationSpec = spring()),
        modifier = modifier,
    ) {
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
                .animateContentSize(animationSpec = spring())
                .testTag("smart_progress_hud"),
            color = MaterialTheme.colorScheme.surfaceContainerLow,
        ) {
            Column(modifier = Modifier.fillMaxWidth()) {
                // 3.dp 6-segment progress bar along top edge
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(3.dp),
                    horizontalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    orderedMilestones.forEach { milestone ->
                        val status = flowState.milestones[milestone] ?: StepBadgeStatus.PENDING
                        val targetColor = when (status) {
                            StepBadgeStatus.DONE -> MaterialTheme.colorScheme.primary
                            StepBadgeStatus.ACTIVE -> MaterialTheme.colorScheme.primary.copy(alpha = 0.65f)
                            StepBadgeStatus.WAITING_USER -> MaterialTheme.colorScheme.secondary
                            StepBadgeStatus.RETRYING -> MaterialTheme.colorScheme.secondary
                            StepBadgeStatus.ERROR -> MaterialTheme.colorScheme.error
                            StepBadgeStatus.PENDING -> MaterialTheme.colorScheme.outlineVariant
                        }
                        val barColor by animateColorAsState(targetColor, label = "seg_color")
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .height(3.dp)
                                .background(barColor),
                        )
                    }
                }

                // Compact single-row status header (34.dp visual, clean tappable area)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .minimumInteractiveComponentSize()
                        .clickable(onClick = onToggleExpand)
                        .padding(start = 12.dp, end = 6.dp, top = 6.dp, bottom = 6.dp)
                        .testTag("smart_hud_toggle"),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    CompactStepDot(step = flowState.currentStep, isRunning = flowState.isRunning)
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = compactTitle(flowState),
                        style = MaterialTheme.typography.labelLarge.copy(fontSize = 12.sp),
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )

                    // Confidence badge for multi-signal CAPTCHA state
                    val report = flowState.captchaReport
                    if (report.phase == CaptchaPhase.OPEN_CHALLENGE ||
                        report.phase == CaptchaPhase.LOADING ||
                        report.phase == CaptchaPhase.EXPIRED
                    ) {
                        val badgeBg = when (report.phase) {
                            CaptchaPhase.EXPIRED -> MaterialTheme.colorScheme.errorContainer
                            else -> MaterialTheme.colorScheme.secondaryContainer
                        }
                        val badgeFg = when (report.phase) {
                            CaptchaPhase.EXPIRED -> MaterialTheme.colorScheme.onErrorContainer
                            else -> MaterialTheme.colorScheme.secondary
                        }
                        Surface(
                            shape = RoundedCornerShape(6.dp),
                            color = badgeBg,
                            modifier = Modifier.padding(end = 6.dp),
                        ) {
                            Text(
                                text = "${report.confidenceScore}%",
                                style = MaterialTheme.typography.labelSmall.copy(
                                    fontFamily = JetBrainsMono,
                                    fontWeight = FontWeight.Bold,
                                ),
                                color = badgeFg,
                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                            )
                        }
                    }

                    // Live countdown chip
                    val secs = flowState.countdownSeconds
                    if (secs != null && secs in 1..60 && flowState.currentStep == AuthStep.WAITING_OTP_MAIL) {
                        Surface(
                            shape = RoundedCornerShape(6.dp),
                            color = MaterialTheme.colorScheme.secondaryContainer,
                            modifier = Modifier.padding(end = 6.dp),
                        ) {
                            Text(
                                text = "${secs}s",
                                style = MaterialTheme.typography.labelSmall.copy(
                                    fontFamily = JetBrainsMono,
                                    fontWeight = FontWeight.Bold,
                                ),
                                color = MaterialTheme.colorScheme.secondary,
                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                            )
                        }
                    }

                    // Compact OTP chip when available
                    val otp = flowState.detectedOtp
                    if (!otp.isNullOrBlank() && !flowState.isExpanded) {
                        Surface(
                            shape = RoundedCornerShape(6.dp),
                            color = MaterialTheme.colorScheme.primaryContainer,
                            modifier = Modifier
                                .padding(end = 6.dp)
                                .minimumInteractiveComponentSize()
                                .clip(RoundedCornerShape(6.dp))
                                .clickable { onCopyOtp(otp) },
                        ) {
                            Text(
                                text = otp,
                                style = MaterialTheme.typography.labelSmall.copy(
                                    fontFamily = JetBrainsMono,
                                    fontWeight = FontWeight.Bold,
                                ),
                                color = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                            )
                        }
                    }

                    Icon(
                        imageVector = if (flowState.isExpanded) VaultIcons.ExpandLess else VaultIcons.ExpandMore,
                        contentDescription = if (flowState.isExpanded) "Thu gọn" else "Mở rộng",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(18.dp),
                    )
                }

                // Expanded ultra-compact panel (2-col grid + signal chips + 4-line event log + actions)
                if (flowState.isExpanded) {
                    HorizontalDivider(thickness = 1.dp, color = MaterialTheme.colorScheme.outlineVariant)
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        // 2-column × 3-row milestone grid (saves 50% vertical space)
                        Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                CompactMilestoneCell(
                                    label = "Điền email",
                                    status = flowState.milestones[FlowMilestone.EMAIL_FILLED] ?: StepBadgeStatus.PENDING,
                                    modifier = Modifier.weight(1f),
                                )
                                CompactMilestoneCell(
                                    label = "Đăng nhập (1x)",
                                    status = flowState.milestones[FlowMilestone.LOGIN_CLICKED] ?: StepBadgeStatus.PENDING,
                                    modifier = Modifier.weight(1f),
                                )
                            }
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                CompactMilestoneCell(
                                    label = if (flowState.retryCount > 0) {
                                        "CAPTCHA (${flowState.retryCount}/${flowState.maxRetries})"
                                    } else "CAPTCHA",
                                    status = flowState.milestones[FlowMilestone.CAPTCHA_CHECKED] ?: StepBadgeStatus.PENDING,
                                    modifier = Modifier.weight(1f),
                                )
                                CompactMilestoneCell(
                                    label = flowState.countdownSeconds?.let { "Đếm ${it}s" } ?: "Đếm 60s → 1s",
                                    status = flowState.milestones[FlowMilestone.COUNTDOWN_ACTIVE] ?: StepBadgeStatus.PENDING,
                                    modifier = Modifier.weight(1f),
                                )
                            }
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                CompactMilestoneCell(
                                    label = flowState.detectedOtp?.let { "OTP: $it" } ?: "Chờ OTP mail",
                                    status = flowState.milestones[FlowMilestone.OTP_RECEIVED] ?: StepBadgeStatus.PENDING,
                                    modifier = Modifier.weight(1f),
                                )
                                CompactMilestoneCell(
                                    label = "Điền code-cells",
                                    status = flowState.milestones[FlowMilestone.OTP_FILLED] ?: StepBadgeStatus.PENDING,
                                    modifier = Modifier.weight(1f),
                                )
                            }
                        }

                        // Multi-signal CAPTCHA comparison chips
                        if (flowState.captchaReport.signals.isNotEmpty() || flowState.captchaReport.summary.isNotBlank()) {
                            Surface(
                                shape = RoundedCornerShape(10.dp),
                                color = MaterialTheme.colorScheme.surfaceContainerLowest,
                                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Column(modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                    ) {
                                        Text(
                                            text = flowState.captchaReport.summary.ifBlank { flowState.statusDetail },
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurface,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                            modifier = Modifier.weight(1f),
                                        )
                                        Text(
                                            text = "${flowState.captchaReport.phase.name} · ${flowState.captchaReport.confidenceScore}%",
                                            style = MaterialTheme.typography.labelSmall.copy(
                                                fontFamily = JetBrainsMono,
                                                fontSize = 9.sp,
                                            ),
                                            color = MaterialTheme.colorScheme.primary,
                                        )
                                    }
                                    if (flowState.captchaReport.signals.isNotEmpty()) {
                                        Spacer(Modifier.height(4.dp))
                                        Row(
                                            modifier = Modifier.horizontalScroll(rememberScrollState()),
                                            horizontalArrangement = Arrangement.spacedBy(5.dp),
                                        ) {
                                            flowState.captchaReport.signals.forEach { sig ->
                                                Surface(
                                                    shape = RoundedCornerShape(6.dp),
                                                    color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.7f),
                                                ) {
                                                    Text(
                                                        text = sig.shortLabel,
                                                        style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.5.sp),
                                                        color = MaterialTheme.colorScheme.onSecondaryContainer,
                                                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                                                    )
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }

                        // Compact 4-line event log
                        if (flowState.recentLogs.isNotEmpty()) {
                            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                flowState.recentLogs.takeLast(4).forEach { entry ->
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        Text(
                                            text = entry.timeText,
                                            style = MaterialTheme.typography.labelSmall.copy(
                                                fontFamily = JetBrainsMono,
                                                fontSize = 9.5.sp,
                                            ),
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        )
                                        Spacer(Modifier.width(6.dp))
                                        Text(
                                            text = entry.message,
                                            style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                                            color = if (entry.isError) {
                                                MaterialTheme.colorScheme.error
                                            } else {
                                                MaterialTheme.colorScheme.onSurfaceVariant
                                            },
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                    }
                                }
                            }
                        }

                        // Compact action row (preserves 48.dp touch targets)
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            if (!flowState.detectedOtp.isNullOrBlank()) {
                                OutlinedButton(
                                    onClick = { onCopyOtp(flowState.detectedOtp) },
                                    modifier = Modifier.height(48.dp),
                                    contentPadding = PaddingValues(horizontal = 12.dp),
                                    shape = RoundedCornerShape(10.dp),
                                ) {
                                    Icon(
                                        imageVector = VaultIcons.ContentCopy,
                                        contentDescription = null,
                                        modifier = Modifier.size(15.dp),
                                    )
                                    Spacer(Modifier.width(5.dp))
                                    Text(stringResource(R.string.action_copy_otp))
                                }
                            }
                            if (flowState.isRunning) {
                                Button(
                                    onClick = onStop,
                                    modifier = Modifier
                                        .weight(1f)
                                        .height(48.dp)
                                        .testTag("smart_hud_stop_button"),
                                    colors = ButtonDefaults.buttonColors(
                                        containerColor = MaterialTheme.colorScheme.error,
                                        contentColor = MaterialTheme.colorScheme.onError,
                                    ),
                                    shape = RoundedCornerShape(10.dp),
                                ) {
                                    Icon(VaultIcons.Stop, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(5.dp))
                                    Text(stringResource(R.string.action_stop_flow))
                                }
                            } else {
                                Button(
                                    onClick = onRestart,
                                    modifier = Modifier
                                        .weight(1f)
                                        .height(48.dp)
                                        .testTag("smart_hud_restart_button"),
                                    shape = RoundedCornerShape(10.dp),
                                ) {
                                    Icon(Icons.Filled.PlayArrow, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(5.dp))
                                    Text(stringResource(R.string.action_restart_flow))
                                }
                                IconButton(
                                    onClick = onDismiss,
                                    modifier = Modifier.testTag("smart_hud_dismiss_button"),
                                ) {
                                    Icon(
                                        imageVector = Icons.Filled.Close,
                                        contentDescription = stringResource(R.string.action_cancel),
                                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                            }
                        }
                    }
                }

                HorizontalDivider(thickness = 1.dp, color = MaterialTheme.colorScheme.outlineVariant)
            }
        }
    }
}

@Composable
private fun CompactStepDot(step: AuthStep, isRunning: Boolean) {
    when {
        step == AuthStep.COMPLETED -> Icon(
            imageVector = Icons.Filled.CheckCircle,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.primary,
            modifier = Modifier.size(16.dp),
        )
        step == AuthStep.WAITING_USER_CAPTCHA -> Icon(
            imageVector = VaultIcons.PanTool,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.secondary,
            modifier = Modifier.size(15.dp),
        )
        step == AuthStep.RETRYING_SEND_CODE -> Icon(
            imageVector = VaultIcons.Autorenew,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.secondary,
            modifier = Modifier.size(15.dp),
        )
        step == AuthStep.FAILED -> Icon(
            imageVector = VaultIcons.ErrorOutline,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.error,
            modifier = Modifier.size(16.dp),
        )
        isRunning -> CircularProgressIndicator(
            modifier = Modifier.size(14.dp),
            strokeWidth = 2.dp,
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

@Composable
private fun CompactMilestoneCell(
    label: String,
    status: StepBadgeStatus,
    modifier: Modifier = Modifier,
) {
    val color = when (status) {
        StepBadgeStatus.DONE -> MaterialTheme.colorScheme.primary
        StepBadgeStatus.ACTIVE -> MaterialTheme.colorScheme.primary
        StepBadgeStatus.WAITING_USER -> MaterialTheme.colorScheme.secondary
        StepBadgeStatus.RETRYING -> MaterialTheme.colorScheme.secondary
        StepBadgeStatus.ERROR -> MaterialTheme.colorScheme.error
        StepBadgeStatus.PENDING -> MaterialTheme.colorScheme.outline
    }

    Row(
        modifier = modifier,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        when (status) {
            StepBadgeStatus.DONE -> Icon(Icons.Filled.CheckCircle, null, tint = color, modifier = Modifier.size(14.dp))
            StepBadgeStatus.ACTIVE -> CircularProgressIndicator(modifier = Modifier.size(12.dp), strokeWidth = 1.8.dp, color = color)
            StepBadgeStatus.WAITING_USER -> Icon(VaultIcons.PanTool, null, tint = color, modifier = Modifier.size(13.dp))
            StepBadgeStatus.RETRYING -> Icon(VaultIcons.Autorenew, null, tint = color, modifier = Modifier.size(13.dp))
            StepBadgeStatus.ERROR -> Icon(VaultIcons.ErrorOutline, null, tint = color, modifier = Modifier.size(14.dp))
            StepBadgeStatus.PENDING -> Icon(VaultIcons.RadioButtonUnchecked, null, tint = color, modifier = Modifier.size(13.dp))
        }
        Spacer(Modifier.width(5.dp))
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall.copy(
                fontWeight = if (status == StepBadgeStatus.ACTIVE || status == StepBadgeStatus.WAITING_USER) {
                    FontWeight.SemiBold
                } else FontWeight.Normal,
                fontSize = 11.sp,
            ),
            color = if (status == StepBadgeStatus.PENDING) {
                MaterialTheme.colorScheme.onSurfaceVariant
            } else MaterialTheme.colorScheme.onSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

private fun compactTitle(flow: AuthFlowState): String = when (flow.currentStep) {
    AuthStep.IDLE -> ""
    AuthStep.FILLING_EMAIL -> "Đang điền email tạm…"
    AuthStep.SUBMITTING_LOGIN -> "Đang nhấn Đăng nhập/Đăng ký…"
    AuthStep.CHECKING_CAPTCHA -> flow.captchaReport.summary.ifBlank { "Đang so sánh tín hiệu CAPTCHA…" }
    AuthStep.WAITING_USER_CAPTCHA -> if (flow.captchaLostAtMs > 0L) {
        "CAPTCHA vừa đóng — chuẩn bị bấm lại…"
    } else {
        "Chờ bạn kéo CAPTCHA"
    }
    AuthStep.RETRYING_SEND_CODE -> if (flow.retryCount == 0 && flow.reopenCount > 0) {
        "Tự bấm lại mở CAPTCHA (${flow.reopenCount}/${flow.maxReopens})"
    } else {
        "Lỗi xác minh — Tự gửi lại (${flow.retryCount}/${flow.maxRetries})"
    }
    AuthStep.WAITING_OTP_MAIL -> "Đang đợi mã OTP từ hộp thư…"
    AuthStep.FILLING_OTP -> "Đang điền 6 số OTP…"
    AuthStep.COMPLETED -> "Hoàn tất — Đã điền OTP!"
    AuthStep.FAILED -> flow.statusDetail.ifBlank { "Tiến trình tạm dừng" }
}
