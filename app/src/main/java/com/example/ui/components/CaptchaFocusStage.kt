package com.example.ui.components

import android.view.View
import android.view.ViewGroup
import android.webkit.WebView
import android.widget.FrameLayout
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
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
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import com.example.R
import com.example.browser.AuthFlowState
import com.example.browser.CaptchaKind
import com.example.browser.FlowMilestone
import com.example.browser.IsolatedWebViewPool
import com.example.browser.StepBadgeStatus
import com.example.browser.VmosAuthAutomationScript
import com.example.data.local.BrowserTabEntity
import com.example.ui.theme.JetBrainsMono
import com.example.ui.theme.VaultIcons
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive

private const val STALL_WARN_SECONDS = 60L
private const val STALL_CRITICAL_SECONDS = 95L
private const val PASS_CONFIRM_ANIM_MS = 800

/**
 * Full-size interactive stage that literally REPARENTS the live WebView of the head-of-queue tab
 * at exact 1:1 native scale (scaleX=1, scaleY=1) so the user can drag and solve CAPTCHA smoothly
 * without losing DOM state, cookies, or active challenge sessions.
 */
@Composable
fun CaptchaFocusStage(
    focusedTab: BrowserTabEntity?,
    focusedFlow: AuthFlowState?,
    queueTabs: List<BrowserTabEntity>,
    allFlows: Map<String, AuthFlowState>,
    transitionNotice: String?,
    webViewPool: IsolatedWebViewPool,
    darkTheme: Boolean,
    onSelectQueueTab: (String) -> Unit,
    onScrollToCaptcha: (tabId: String, showFeedbackIfMissing: Boolean) -> Unit,
    onResend: (String) -> Unit,
    onDefer: () -> Unit,
    onSkipDone: () -> Unit,
    onMinimize: () -> Unit,
    modifier: Modifier = Modifier,
) {
    AnimatedVisibility(
        visible = focusedTab != null && focusedFlow != null,
        enter = fadeIn(spring()) + slideInVertically(initialOffsetY = { it / 8 }),
        exit = fadeOut(spring()) + slideOutVertically(targetOffsetY = { it / 8 }),
        modifier = modifier.fillMaxSize(),
    ) {
        if (focusedTab == null || focusedFlow == null) return@AnimatedVisibility

        val detectedKind = focusedFlow.captchaReport.kind
        val detectedProvider = focusedFlow.captchaReport.provider
        // Adapt default lock mode to CAPTCHA kind: strict drag-lock for sliders/rotate/checkbox,
        // flexible zoom/keyboard for image grids and text-input captchas.
        var touchLockEnabled by remember(focusedTab.id, detectedKind) {
            mutableStateOf(detectedKind != CaptchaKind.TEXT_INPUT && detectedKind != CaptchaKind.IMAGE_GRID)
        }
        // Spotlight Isolation Mode: automatically pulls out ONLY the CAPTCHA widget by default
        var isolateOnlyCaptcha by remember(focusedTab.id) { mutableStateOf(true) }
        var isCaptchaIsolated by remember(focusedTab.id) { mutableStateOf(false) }
        var isolationTrigger by remember(focusedTab.id) { mutableStateOf(0) }
        val effectiveKind = when {
            !touchLockEnabled && detectedKind != CaptchaKind.TEXT_INPUT -> CaptchaKind.IMAGE_GRID
            else -> detectedKind
        }
        DisposableEffect(focusedTab.id, touchLockEnabled, detectedKind, darkTheme) {
            webViewPool.setCaptchaFocusMode(
                tabId = focusedTab.id,
                enabled = true,
                systemDarkTheme = darkTheme,
                captchaKind = effectiveKind,
            )
            onDispose {
                webViewPool.setCaptchaFocusMode(
                    tabId = focusedTab.id,
                    enabled = false,
                    systemDarkTheme = darkTheme,
                )
            }
        }

        // Actively pull out ONLY the active CAPTCHA challenge (and catch newly spawned bframe/popup challenges)
        // without interrupting active user drags or thrashing CSS every tick.
        LaunchedEffect(focusedTab.id, isolateOnlyCaptcha, isolationTrigger) {
            if (!isolateOnlyCaptcha) {
                isCaptchaIsolated = false
                val wv = webViewPool.getExistingWebView(focusedTab.id)
                if (wv != null) {
                    VmosAuthAutomationScript.isolateCaptchaOnly(wv, enabled = false) {}
                }
                delay(180L)
                onScrollToCaptcha(focusedTab.id, false)
                return@LaunchedEffect
            }
            var forceNext = true
            delay(180L)
            while (isActive && isolateOnlyCaptcha) {
                val liveWv = webViewPool.getExistingWebView(focusedTab.id)
                val recentlyTouched = (System.currentTimeMillis() - webViewPool.lastTouchAtMs(focusedTab.id)) < 1_200L
                val dragging = webViewPool.isUserInteracting(focusedTab.id)
                if (liveWv != null && (forceNext || (!dragging && !recentlyTouched))) {
                    val shouldForce = forceNext
                    forceNext = false
                    VmosAuthAutomationScript.isolateCaptchaOnly(
                        webView = liveWv,
                        enabled = true,
                        force = shouldForce,
                    ) { result ->
                        isCaptchaIsolated = result.isolated
                    }
                }
                delay(950L)
            }
        }

        // Live 1-second ticker for accurate elapsed stall timers across focused + queued chips
        var nowMs by remember(focusedTab.id) { mutableLongStateOf(System.currentTimeMillis()) }
        LaunchedEffect(focusedTab.id, queueTabs.size) {
            while (isActive) {
                nowMs = System.currentTimeMillis()
                delay(1_000L)
            }
        }

        val isManualIdleMode = !focusedFlow.isRunning && focusedFlow.queuedAtMs == 0L && focusedFlow.challengeOpenedAtMs == 0L
        val startMs = when {
            focusedFlow.queuedAtMs > 0L -> focusedFlow.queuedAtMs
            focusedFlow.challengeOpenedAtMs > 0L -> focusedFlow.challengeOpenedAtMs
            else -> nowMs
        }
        val elapsedSec = if (isManualIdleMode) 0L else ((nowMs - startMs) / 1_000L).coerceAtLeast(0L)
        val isPassing = focusedFlow.pendingPassTransitionAtMs > 0L
        val isCriticalStall = !isManualIdleMode && !isPassing && elapsedSec >= STALL_CRITICAL_SECONDS
        val isWarnStall = !isManualIdleMode && !isPassing && elapsedSec in STALL_WARN_SECONDS until STALL_CRITICAL_SECONDS

        // Smooth 0.8s confirmation countdown bar when DOM confirms PASSED
        val passProgress = remember(focusedFlow.pendingPassTransitionAtMs) { Animatable(1f) }
        LaunchedEffect(focusedFlow.pendingPassTransitionAtMs) {
            if (focusedFlow.pendingPassTransitionAtMs > 0L) {
                passProgress.snapTo(1f)
                passProgress.animateTo(
                    targetValue = 0f,
                    animationSpec = tween(durationMillis = PASS_CONFIRM_ANIM_MS, easing = LinearEasing),
                )
            }
        }

        val headerBg by animateColorAsState(
            targetValue = when {
                isPassing -> MaterialTheme.colorScheme.primaryContainer
                isCriticalStall -> MaterialTheme.colorScheme.errorContainer
                else -> MaterialTheme.colorScheme.secondaryContainer
            },
            label = "stage_header_bg",
        )
        val headerContent = when {
            isPassing -> MaterialTheme.colorScheme.onPrimaryContainer
            isCriticalStall -> MaterialTheme.colorScheme.onErrorContainer
            else -> MaterialTheme.colorScheme.onSecondaryContainer
        }
        val queuePos = queueTabs.indexOfFirst { it.id == focusedTab.id }.let { if (it >= 0) it + 1 else 1 }

        Surface(
            modifier = Modifier
                .fillMaxSize()
                .testTag("captcha_focus_stage"),
            color = MaterialTheme.colorScheme.background,
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .statusBarsPadding()
                    .navigationBarsPadding()
                    .imePadding(),
            ) {
                // Smart Stage Header: Tab name · Queue · Priority · Timer · Email · 6-step Mini Progress
                Surface(
                    color = headerBg,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(modifier = Modifier.fillMaxWidth()) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 12.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Icon(
                                imageVector = when {
                                    isPassing -> Icons.Filled.CheckCircle
                                    isCriticalStall -> VaultIcons.WarningAmber
                                    else -> VaultIcons.PanTool
                                },
                                contentDescription = null,
                                tint = when {
                                    isPassing -> MaterialTheme.colorScheme.primary
                                    isCriticalStall -> MaterialTheme.colorScheme.error
                                    else -> MaterialTheme.colorScheme.secondary
                                },
                                modifier = Modifier.size(18.dp),
                            )
                            Spacer(Modifier.width(8.dp))

                            Column(modifier = Modifier.weight(1f)) {
                                // Line 1: Label + Priority chip + Queue/Confidence + Elapsed Timer
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                                ) {
                                    Text(
                                        text = focusedTab.label,
                                        style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                                        color = headerContent,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f, fill = false),
                                    )
                                    if (focusedFlow.isPriorityReopen) {
                                        Surface(
                                            shape = RoundedCornerShape(5.dp),
                                            color = MaterialTheme.colorScheme.tertiary,
                                        ) {
                                            Text(
                                                text = stringResource(R.string.captcha_priority_badge),
                                                style = MaterialTheme.typography.labelSmall.copy(
                                                    fontWeight = FontWeight.Bold,
                                                    fontSize = 9.sp,
                                                ),
                                                color = MaterialTheme.colorScheme.onTertiary,
                                                modifier = Modifier.padding(horizontal = 4.dp, vertical = 1.dp),
                                            )
                                        }
                                    }
                                    Surface(
                                        shape = RoundedCornerShape(6.dp),
                                        color = if (isPassing) {
                                            MaterialTheme.colorScheme.primary
                                        } else {
                                            MaterialTheme.colorScheme.secondary
                                        },
                                    ) {
                                        Text(
                                            text = "$queuePos/${queueTabs.size.coerceAtLeast(1)} · ${focusedFlow.captchaReport.confidenceScore}%",
                                            style = MaterialTheme.typography.labelSmall.copy(
                                                fontFamily = JetBrainsMono,
                                                fontWeight = FontWeight.Bold,
                                                fontSize = 9.5.sp,
                                            ),
                                            color = if (isPassing) {
                                                MaterialTheme.colorScheme.onPrimary
                                            } else {
                                                MaterialTheme.colorScheme.onSecondary
                                            },
                                            modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.5.dp),
                                        )
                                    }
                                    StallTimerBadge(
                                        elapsedSec = elapsedSec,
                                        isPassing = isPassing,
                                        isWarn = isWarnStall,
                                        isCritical = isCriticalStall,
                                    )
                                }

                                Spacer(Modifier.height(3.dp))

                                // Line 2: Tab Email + Compact 6-Segment Progress Strip
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    modifier = Modifier.fillMaxWidth(),
                                ) {
                                    val kindText = when (detectedKind) {
                                        CaptchaKind.SLIDER -> stringResource(R.string.captcha_kind_slider)
                                        CaptchaKind.IMAGE_GRID -> stringResource(R.string.captcha_kind_image_grid)
                                        CaptchaKind.CHECKBOX -> stringResource(R.string.captcha_kind_checkbox)
                                        CaptchaKind.ROTATE -> stringResource(R.string.captcha_kind_rotate)
                                        CaptchaKind.TEXT_INPUT -> stringResource(R.string.captcha_kind_text_input)
                                        CaptchaKind.UNKNOWN -> stringResource(R.string.captcha_kind_unknown)
                                        CaptchaKind.NONE -> ""
                                    }
                                    val kindPill = if (detectedProvider.isNotBlank() && kindText.isNotBlank()) {
                                        "$kindText · $detectedProvider"
                                    } else {
                                        kindText
                                    }
                                    val subtitleText = when {
                                        isPassing -> stringResource(R.string.captcha_pass_countdown)
                                        isCriticalStall -> stringResource(R.string.captcha_stall_warn_95)
                                        isWarnStall -> stringResource(R.string.captcha_stall_warn_60)
                                        kindPill.isNotBlank() -> kindPill
                                        else -> focusedTab.emailAddress ?: "Chưa tạo email tạm"
                                    }
                                    Text(
                                        text = subtitleText,
                                        style = MaterialTheme.typography.labelSmall.copy(
                                            fontFamily = if (isPassing || isWarnStall || isCriticalStall || kindPill.isNotBlank()) {
                                                MaterialTheme.typography.labelSmall.fontFamily
                                            } else {
                                                JetBrainsMono
                                            },
                                            fontSize = 10.sp,
                                            fontWeight = if (isPassing || isCriticalStall || kindPill.isNotBlank()) FontWeight.SemiBold else FontWeight.Normal,
                                        ),
                                        color = if (isCriticalStall) {
                                            MaterialTheme.colorScheme.error
                                        } else {
                                            headerContent.copy(alpha = 0.85f)
                                        },
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f),
                                    )
                                    MiniFlowSixSegmentBar(
                                        milestones = focusedFlow.milestones,
                                        modifier = Modifier.width(66.dp),
                                    )
                                }
                            }

                            // Toggle "Chỉ CAPTCHA" (spotlight isolation) vs "Cả trang"
                            Surface(
                                shape = RoundedCornerShape(10.dp),
                                color = if (isolateOnlyCaptcha) {
                                    MaterialTheme.colorScheme.primary
                                } else {
                                    MaterialTheme.colorScheme.surface.copy(alpha = 0.72f)
                                },
                                border = BorderStroke(
                                    1.dp,
                                    if (isolateOnlyCaptcha) MaterialTheme.colorScheme.primary
                                    else MaterialTheme.colorScheme.outlineVariant,
                                ),
                                modifier = Modifier
                                    .minimumInteractiveComponentSize()
                                    .clip(RoundedCornerShape(10.dp))
                                    .clickable {
                                        isolateOnlyCaptcha = !isolateOnlyCaptcha
                                        if (isolateOnlyCaptcha) isolationTrigger++
                                    }
                                    .testTag("captcha_stage_isolate_toggle"),
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 7.dp, vertical = 5.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(3.dp),
                                ) {
                                    Icon(
                                        imageVector = if (isolateOnlyCaptcha) VaultIcons.CropFree else VaultIcons.Visibility,
                                        contentDescription = null,
                                        tint = if (isolateOnlyCaptcha) {
                                            MaterialTheme.colorScheme.onPrimary
                                        } else {
                                            MaterialTheme.colorScheme.onSurface
                                        },
                                        modifier = Modifier.size(13.dp),
                                    )
                                    Text(
                                        text = if (isolateOnlyCaptcha) {
                                            stringResource(R.string.captcha_mode_only)
                                        } else {
                                            stringResource(R.string.captcha_mode_full)
                                        },
                                        style = MaterialTheme.typography.labelSmall.copy(
                                            fontWeight = FontWeight.Bold,
                                            fontSize = 10.sp,
                                        ),
                                        color = if (isolateOnlyCaptcha) {
                                            MaterialTheme.colorScheme.onPrimary
                                        } else {
                                            MaterialTheme.colorScheme.onSurface
                                        },
                                    )
                                }
                            }

                            // 48dp toggle for touch-lock & original-color rendering vs free pinch-zoom
                            IconButton(
                                onClick = { touchLockEnabled = !touchLockEnabled },
                                modifier = Modifier.testTag("captcha_stage_touch_lock_button"),
                            ) {
                                Icon(
                                    imageVector = if (touchLockEnabled) Icons.Filled.Lock else VaultIcons.LockOpen,
                                    contentDescription = if (touchLockEnabled) {
                                        stringResource(R.string.captcha_lock_mode_on_desc)
                                    } else {
                                        stringResource(R.string.captcha_lock_mode_off_desc)
                                    },
                                    tint = if (touchLockEnabled) {
                                        MaterialTheme.colorScheme.primary
                                    } else {
                                        headerContent.copy(alpha = 0.7f)
                                    },
                                    modifier = Modifier.size(18.dp),
                                )
                            }
                        }

                        // Animated 0.8s confirmation bar right before switching to next tab
                        if (isPassing) {
                            LinearProgressIndicator(
                                progress = { passProgress.value },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(3.dp)
                                    .testTag("captcha_pass_progress_bar"),
                                color = MaterialTheme.colorScheme.primary,
                                trackColor = MaterialTheme.colorScheme.primaryContainer,
                            )
                        }

                        // Horizontal Queue Pill Strip (shows priority badge + elapsed wait seconds)
                        if (queueTabs.size > 1) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .horizontalScroll(rememberScrollState())
                                    .padding(start = 12.dp, end = 12.dp, bottom = 6.dp, top = 2.dp),
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                queueTabs.forEachIndexed { idx, qTab ->
                                    val isCurrent = qTab.id == focusedTab.id
                                    val qFlow = allFlows[qTab.id]
                                    val qStart = qFlow?.queuedAtMs?.takeIf { it > 0L }
                                        ?: qFlow?.challengeOpenedAtMs?.takeIf { it > 0L }
                                        ?: nowMs
                                    val qElapsed = ((nowMs - qStart) / 1_000L).coerceAtLeast(0L)
                                    val qPriority = qFlow?.isPriorityReopen == true
                                    Surface(
                                        shape = RoundedCornerShape(10.dp),
                                        color = when {
                                            isCurrent -> MaterialTheme.colorScheme.primary
                                            qPriority -> MaterialTheme.colorScheme.tertiaryContainer
                                            else -> MaterialTheme.colorScheme.surfaceContainerLowest
                                        },
                                        border = BorderStroke(
                                            1.dp,
                                            when {
                                                isCurrent -> MaterialTheme.colorScheme.primary
                                                qPriority -> MaterialTheme.colorScheme.tertiary
                                                else -> MaterialTheme.colorScheme.outlineVariant
                                            },
                                        ),
                                        modifier = Modifier
                                            .minimumInteractiveComponentSize()
                                            .clip(RoundedCornerShape(10.dp))
                                            .clickable { onSelectQueueTab(qTab.id) },
                                    ) {
                                        Row(
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                                            modifier = Modifier.padding(horizontal = 9.dp, vertical = 5.dp),
                                        ) {
                                            if (qPriority) {
                                                Icon(
                                                    imageVector = VaultIcons.PriorityHigh,
                                                    contentDescription = "Ưu tiên bật lại",
                                                    tint = if (isCurrent) {
                                                        MaterialTheme.colorScheme.onPrimary
                                                    } else {
                                                        MaterialTheme.colorScheme.tertiary
                                                    },
                                                    modifier = Modifier.size(12.dp),
                                                )
                                            }
                                            Text(
                                                text = "#${idx + 1} ${qTab.label}",
                                                style = MaterialTheme.typography.labelSmall.copy(
                                                    fontWeight = if (isCurrent) FontWeight.Bold else FontWeight.Medium,
                                                ),
                                                color = when {
                                                    isCurrent -> MaterialTheme.colorScheme.onPrimary
                                                    qPriority -> MaterialTheme.colorScheme.onTertiaryContainer
                                                    else -> MaterialTheme.colorScheme.onSurface
                                                },
                                                maxLines = 1,
                                            )
                                            Text(
                                                text = "${qElapsed}s",
                                                style = MaterialTheme.typography.labelSmall.copy(
                                                    fontFamily = JetBrainsMono,
                                                    fontSize = 9.5.sp,
                                                ),
                                                color = when {
                                                    isCurrent -> MaterialTheme.colorScheme.onPrimary.copy(alpha = 0.8f)
                                                    qElapsed >= STALL_CRITICAL_SECONDS -> MaterialTheme.colorScheme.error
                                                    else -> MaterialTheme.colorScheme.onSurfaceVariant
                                                },
                                            )
                                        }
                                    }
                                }
                            }
                        }
                        HorizontalDivider(thickness = 1.dp, color = MaterialTheme.colorScheme.outlineVariant)
                    }
                }

                // True 1:1 Reparented Live WebView Viewport (Spotlight dark backdrop ONLY when a widget is actively isolated)
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .background(
                            if (isolateOnlyCaptcha && isCaptchaIsolated) Color(0xFF0E1319)
                            else MaterialTheme.colorScheme.surface
                        ),
                ) {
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
                            val liveWebView = webViewPool.getOrCreateWebView(focusedTab, darkTheme)
                            liveWebView.descendantFocusability = ViewGroup.FOCUS_AFTER_DESCENDANTS
                            if (container.childCount != 1 || container.getChildAt(0) !== liveWebView) {
                                (liveWebView.parent as? ViewGroup)?.removeView(liveWebView)
                                container.removeAllViews()
                                resetWebViewTransformForFocus(liveWebView)
                                container.addView(
                                    liveWebView,
                                    FrameLayout.LayoutParams(
                                        ViewGroup.LayoutParams.MATCH_PARENT,
                                        ViewGroup.LayoutParams.MATCH_PARENT,
                                    ),
                                )
                                liveWebView.onResume()
                                liveWebView.requestLayout()
                                liveWebView.post { liveWebView.requestFocus() }
                            } else {
                                resetWebViewTransformForFocus(liveWebView)
                                liveWebView.onResume()
                            }
                        },
                    )

                    // Micro status pill when Spotlight CAPTCHA isolation is active
                    if (isolateOnlyCaptcha) {
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = if (isCaptchaIsolated) {
                                Color(0xFF15202B).copy(alpha = 0.9f)
                            } else {
                                MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = 0.92f)
                            },
                            border = BorderStroke(
                                1.dp,
                                if (isCaptchaIsolated) Color(0xFF4FC3F7).copy(alpha = 0.45f)
                                else MaterialTheme.colorScheme.tertiary.copy(alpha = 0.4f),
                            ),
                            modifier = Modifier
                                .align(Alignment.BottomCenter)
                                .padding(bottom = 10.dp),
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(5.dp),
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                            ) {
                                Icon(
                                    imageVector = VaultIcons.CropFree,
                                    contentDescription = null,
                                    tint = if (isCaptchaIsolated) Color(0xFF4FC3F7) else MaterialTheme.colorScheme.onTertiaryContainer,
                                    modifier = Modifier.size(12.dp),
                                )
                                Text(
                                    text = if (isCaptchaIsolated) {
                                        buildString {
                                            append(stringResource(R.string.captcha_mode_only))
                                            if (detectedProvider.isNotBlank()) append(" · $detectedProvider")
                                        }
                                    } else {
                                        stringResource(R.string.captcha_isolated_missing)
                                    },
                                    style = MaterialTheme.typography.labelSmall.copy(
                                        fontWeight = FontWeight.SemiBold,
                                        fontSize = 10.sp,
                                    ),
                                    color = if (isCaptchaIsolated) Color.White else MaterialTheme.colorScheme.onTertiaryContainer,
                                )
                            }
                        }
                    }

                    // Compact inline transition banner announcing the next tab
                    androidx.compose.animation.AnimatedVisibility(
                        visible = !transitionNotice.isNullOrBlank(),
                        enter = slideInVertically { -it } + fadeIn(tween(180)),
                        exit = slideOutVertically { -it } + fadeOut(tween(180)),
                        modifier = Modifier
                            .align(Alignment.TopCenter)
                            .padding(top = 8.dp, start = 16.dp, end = 16.dp),
                    ) {
                        Surface(
                            shape = RoundedCornerShape(20.dp),
                            color = MaterialTheme.colorScheme.inverseSurface.copy(alpha = 0.92f),
                            shadowElevation = 4.dp,
                            modifier = Modifier.testTag("captcha_transition_notice"),
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(6.dp)
                                        .clip(CircleShape)
                                        .background(MaterialTheme.colorScheme.inversePrimary),
                                )
                                Text(
                                    text = transitionNotice.orEmpty(),
                                    style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Medium),
                                    color = MaterialTheme.colorScheme.inverseOnSurface,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                    }
                }

                // Compact Interactive Control Footer (all 48.dp minimum touch targets)
                Surface(
                    color = MaterialTheme.colorScheme.surfaceContainer,
                    tonalElevation = 2.dp,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column {
                        HorizontalDivider(thickness = 1.dp, color = MaterialTheme.colorScheme.outlineVariant)
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 8.dp, vertical = 6.dp),
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            // Quick re-pull / isolate & scroll straight to CAPTCHA widget
                            IconButton(
                                onClick = {
                                    if (isolateOnlyCaptcha) {
                                        isolationTrigger++
                                    }
                                    onScrollToCaptcha(focusedTab.id, true)
                                },
                                colors = IconButtonDefaults.filledTonalIconButtonColors(
                                    containerColor = MaterialTheme.colorScheme.surfaceContainerHighest,
                                ),
                                modifier = Modifier.testTag("captcha_stage_scroll_button"),
                            ) {
                                Icon(
                                    imageVector = VaultIcons.CenterFocusStrong,
                                    contentDescription = stringResource(R.string.action_repull_captcha),
                                    modifier = Modifier.size(20.dp),
                                )
                            }

                            // Resend / reopen challenge
                            IconButton(
                                onClick = { onResend(focusedTab.id) },
                                colors = IconButtonDefaults.filledTonalIconButtonColors(
                                    containerColor = MaterialTheme.colorScheme.surfaceContainerHighest,
                                ),
                                modifier = Modifier.testTag("captcha_stage_resend_button"),
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.Refresh,
                                    contentDescription = stringResource(R.string.action_resend_captcha),
                                    modifier = Modifier.size(20.dp),
                                )
                            }

                            // Defer to back of queue (visible when 2+ tabs waiting)
                            if (queueTabs.size > 1) {
                                IconButton(
                                    onClick = onDefer,
                                    colors = IconButtonDefaults.filledTonalIconButtonColors(
                                        containerColor = MaterialTheme.colorScheme.secondaryContainer,
                                        contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                                    ),
                                    modifier = Modifier.testTag("captcha_stage_defer_button"),
                                ) {
                                    Icon(
                                        imageVector = VaultIcons.SkipNext,
                                        contentDescription = stringResource(R.string.action_defer_captcha),
                                        modifier = Modifier.size(22.dp),
                                    )
                                }
                            }

                            // Primary action: Manual Done / Skip -> immediately move to next tab
                            Button(
                                onClick = onSkipDone,
                                modifier = Modifier
                                    .weight(1f)
                                    .height(48.dp)
                                    .testTag("captcha_stage_skip_done_button"),
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = MaterialTheme.colorScheme.primary,
                                    contentColor = MaterialTheme.colorScheme.onPrimary,
                                ),
                                contentPadding = PaddingValues(horizontal = 12.dp),
                                shape = RoundedCornerShape(12.dp),
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.Check,
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp),
                                )
                                Spacer(Modifier.width(5.dp))
                                Text(
                                    text = stringResource(R.string.action_skip_done_captcha),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }

                            // Minimize back to floating pill
                            IconButton(
                                onClick = onMinimize,
                                modifier = Modifier.testTag("captcha_stage_minimize_button"),
                            ) {
                                Icon(
                                    imageVector = VaultIcons.CloseFullscreen,
                                    contentDescription = stringResource(R.string.action_minimize_stage),
                                    modifier = Modifier.size(20.dp),
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun StallTimerBadge(
    elapsedSec: Long,
    isPassing: Boolean,
    isWarn: Boolean,
    isCritical: Boolean,
) {
    val mins = elapsedSec / 60L
    val secs = elapsedSec % 60L
    val label = "%02d:%02d".format(mins, secs)

    val bg: Color
    val fg: Color
    when {
        isPassing -> {
            bg = MaterialTheme.colorScheme.primary.copy(alpha = 0.16f)
            fg = MaterialTheme.colorScheme.primary
        }
        isCritical -> {
            bg = MaterialTheme.colorScheme.error
            fg = MaterialTheme.colorScheme.onError
        }
        isWarn -> {
            bg = MaterialTheme.colorScheme.tertiary
            fg = MaterialTheme.colorScheme.onTertiary
        }
        else -> {
            bg = MaterialTheme.colorScheme.surface.copy(alpha = 0.72f)
            fg = MaterialTheme.colorScheme.onSurface
        }
    }

    Surface(
        shape = RoundedCornerShape(6.dp),
        color = bg,
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(2.dp),
            modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.5.dp),
        ) {
            Icon(
                imageVector = VaultIcons.Timer,
                contentDescription = "Thời gian chờ CAPTCHA",
                tint = fg,
                modifier = Modifier.size(10.dp),
            )
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall.copy(
                    fontFamily = JetBrainsMono,
                    fontWeight = FontWeight.Bold,
                    fontSize = 9.5.sp,
                ),
                color = fg,
            )
        }
    }
}

@Composable
private fun MiniFlowSixSegmentBar(
    milestones: Map<FlowMilestone, StepBadgeStatus>,
    modifier: Modifier = Modifier,
) {
    val order = FlowMilestone.entries
    Row(
        modifier = modifier,
        horizontalArrangement = Arrangement.spacedBy(2.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        order.forEach { step ->
            val segColor = when (milestones[step] ?: StepBadgeStatus.PENDING) {
                StepBadgeStatus.DONE -> MaterialTheme.colorScheme.primary
                StepBadgeStatus.ACTIVE -> MaterialTheme.colorScheme.primary.copy(alpha = 0.65f)
                StepBadgeStatus.WAITING_USER -> MaterialTheme.colorScheme.secondary
                StepBadgeStatus.RETRYING -> MaterialTheme.colorScheme.tertiary
                StepBadgeStatus.ERROR -> MaterialTheme.colorScheme.error
                StepBadgeStatus.PENDING -> MaterialTheme.colorScheme.onSurface.copy(alpha = 0.16f)
            }
            Box(
                modifier = Modifier
                    .weight(1f)
                    .height(4.dp)
                    .clip(RoundedCornerShape(2.dp))
                    .background(segColor),
            )
        }
    }
}

/**
 * Compact floating queue banner displayed when the user minimizes the Focus Stage
 * while one or more tabs are still waiting for manual CAPTCHA verification.
 */
@Composable
fun FloatingCaptchaQueueBanner(
    queueCount: Int,
    nextTabLabel: String?,
    onRestore: () -> Unit,
    modifier: Modifier = Modifier,
) {
    AnimatedVisibility(
        visible = queueCount > 0,
        enter = slideInVertically { it / 2 } + fadeIn(),
        exit = slideOutVertically { it / 2 } + fadeOut(),
        modifier = modifier,
    ) {
        Surface(
            modifier = Modifier
                .clip(RoundedCornerShape(16.dp))
                .clickable(onClick = onRestore)
                .testTag("floating_captcha_queue_banner"),
            shape = RoundedCornerShape(16.dp),
            color = MaterialTheme.colorScheme.secondary,
            shadowElevation = 6.dp,
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Icon(
                    imageVector = VaultIcons.PanTool,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSecondary,
                    modifier = Modifier.size(18.dp),
                )
                Text(
                    text = if (!nextTabLabel.isNullOrBlank()) {
                        "$queueCount CAPTCHA chờ · $nextTabLabel"
                    } else {
                        "$queueCount CAPTCHA đang chờ"
                    },
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Icon(
                    imageVector = VaultIcons.OpenInFull,
                    contentDescription = "Mở khung giải CAPTCHA",
                    tint = MaterialTheme.colorScheme.onSecondary,
                    modifier = Modifier.size(16.dp),
                )
            }
        }
    }
}

private fun resetWebViewTransformForFocus(webView: WebView) {
    val lp = webView.layoutParams
    if (lp == null || lp.width != ViewGroup.LayoutParams.MATCH_PARENT || lp.height != ViewGroup.LayoutParams.MATCH_PARENT) {
        webView.layoutParams = FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.MATCH_PARENT,
        )
    }
    webView.scaleX = 1f
    webView.scaleY = 1f
    webView.pivotX = 0f
    webView.pivotY = 0f
    webView.translationX = 0f
    webView.translationY = 0f
    webView.visibility = View.VISIBLE
}
