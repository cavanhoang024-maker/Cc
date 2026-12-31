package com.example.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.MailOutline
import com.example.ui.theme.VaultIcons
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
import com.example.domain.DomainLockPolicy
import com.example.ui.theme.JetBrainsMono

@Composable
fun LockedAddressTopBar(
    tabLabel: String,
    currentUrl: String,
    isLoading: Boolean,
    progress: Int,
    captchaQueueCount: Int = 0,
    onGoHome: () -> Unit,
    onReload: () -> Unit,
    onToggleMultiTab: () -> Unit,
    onTapLockPill: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val displayHost = remember(currentUrl) { DomainLockPolicy.extractDisplayHost(currentUrl) }

    Surface(
        modifier = modifier.fillMaxWidth(),
        color = MaterialTheme.colorScheme.surfaceContainer,
        tonalElevation = 1.dp,
    ) {
        Column(modifier = Modifier.statusBarsPadding()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp)
                    .padding(horizontal = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                // Locked Home / Benefits button
                IconButton(
                    onClick = onGoHome,
                    modifier = Modifier.testTag("home_benefits_button"),
                ) {
                    Icon(
                        imageVector = Icons.Filled.Home,
                        contentDescription = stringResource(R.string.action_go_home),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(19.dp),
                    )
                }

                // Single-line compact locked domain pill + tab label
                Surface(
                    modifier = Modifier
                        .weight(1f)
                        .minimumInteractiveComponentSize()
                        .height(34.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .clickable(onClick = onTapLockPill)
                        .testTag("locked_url_pill"),
                    color = MaterialTheme.colorScheme.surfaceContainerLowest,
                    shape = RoundedCornerShape(10.dp),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Lock,
                            contentDescription = stringResource(R.string.locked_domain_label),
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(13.dp),
                        )
                        Spacer(Modifier.width(6.dp))
                        Text(
                            text = displayHost,
                            style = MaterialTheme.typography.labelLarge.copy(
                                fontFamily = JetBrainsMono,
                                fontSize = 11.5.sp,
                            ),
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f, fill = false),
                        )
                        Spacer(Modifier.width(6.dp))
                        Text(
                            text = "· $tabLabel",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.primary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }

                // Reload button
                IconButton(
                    onClick = onReload,
                    modifier = Modifier.testTag("reload_button"),
                ) {
                    Icon(
                        imageVector = Icons.Filled.Refresh,
                        contentDescription = stringResource(R.string.action_reload),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(19.dp),
                    )
                }

                // Multi-Tab live grid toggle button with optional queue badge
                IconButton(
                    onClick = onToggleMultiTab,
                    modifier = Modifier.testTag("multi_tab_toggle_button"),
                ) {
                    Box(contentAlignment = Alignment.TopEnd) {
                        Icon(
                            imageVector = VaultIcons.GridView,
                            contentDescription = stringResource(R.string.action_multi_tab),
                            tint = if (captchaQueueCount > 0) {
                                MaterialTheme.colorScheme.secondary
                            } else {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            },
                            modifier = Modifier
                                .padding(horizontal = 3.dp, vertical = 2.dp)
                                .size(19.dp),
                        )
                        if (captchaQueueCount > 0) {
                            Box(
                                modifier = Modifier
                                    .size(14.dp)
                                    .clip(CircleShape)
                                    .background(MaterialTheme.colorScheme.secondary),
                                contentAlignment = Alignment.Center,
                            ) {
                                Text(
                                    text = if (captchaQueueCount > 9) "9+" else captchaQueueCount.toString(),
                                    style = MaterialTheme.typography.labelSmall.copy(
                                        fontSize = 8.sp,
                                        fontWeight = FontWeight.Bold,
                                    ),
                                    color = MaterialTheme.colorScheme.onSecondary,
                                )
                            }
                        }
                    }
                }
            }

            if (isLoading && progress in 1..99) {
                LinearProgressIndicator(
                    progress = { progress / 100f },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(2.5.dp),
                    color = MaterialTheme.colorScheme.primary,
                    trackColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                )
            } else {
                HorizontalDivider(
                    thickness = 1.dp,
                    color = MaterialTheme.colorScheme.outlineVariant,
                )
            }
        }
    }
}

@Composable
fun FloatingOtpChip(
    visible: Boolean,
    otpCode: String?,
    onCopyOtp: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    AnimatedVisibility(
        visible = visible && !otpCode.isNullOrBlank(),
        enter = slideInVertically { it / 2 } + fadeIn(),
        exit = slideOutVertically { it / 2 } + fadeOut(),
        modifier = modifier,
    ) {
        if (!otpCode.isNullOrBlank()) {
            Surface(
                modifier = Modifier
                    .clip(RoundedCornerShape(16.dp))
                    .clickable { onCopyOtp(otpCode) }
                    .testTag("floating_otp_pill"),
                shape = RoundedCornerShape(16.dp),
                color = MaterialTheme.colorScheme.secondaryContainer,
                shadowElevation = 4.dp,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.secondary.copy(alpha = 0.4f)),
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Icon(
                        imageVector = VaultIcons.Password,
                        contentDescription = stringResource(R.string.otp_badge_label),
                        tint = MaterialTheme.colorScheme.secondary,
                        modifier = Modifier.size(18.dp),
                    )
                    Text(
                        text = stringResource(R.string.otp_badge_label),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSecondaryContainer,
                    )
                    Text(
                        text = otpCode,
                        style = MaterialTheme.typography.titleMedium.copy(
                            fontFamily = JetBrainsMono,
                            fontWeight = FontWeight.Bold,
                            letterSpacing = 1.5.sp,
                        ),
                        color = MaterialTheme.colorScheme.secondary,
                    )
                    Icon(
                        imageVector = VaultIcons.ContentCopy,
                        contentDescription = stringResource(R.string.action_copy),
                        tint = MaterialTheme.colorScheme.secondary,
                        modifier = Modifier.size(16.dp),
                    )
                }
            }
        }
    }
}

@Composable
fun BrowserBottomDock(
    tabCount: Int,
    hiddenTabCount: Int = 0,
    runningFlowsCount: Int = 0,
    unreadMailCount: Int,
    isInboxOpen: Boolean,
    isAutoFlowRunning: Boolean,
    hasEmailReady: Boolean,
    hasActiveTab: Boolean = true,
    canGoBack: Boolean,
    canGoForward: Boolean,
    isDesktopMode: Boolean,
    onStartAutoFlow: () -> Unit,
    onToggleAutoAll: () -> Unit = {},
    onOpenInbox: () -> Unit,
    onOpenTabs: () -> Unit,
    onGoBack: () -> Unit,
    onGoForward: () -> Unit,
    onToggleDesktopMode: () -> Unit,
    onHideActiveTab: () -> Unit = {},
    onUnhideAllTabs: () -> Unit = {},
    onQuickWipeWebOnly: () -> Unit = {},
    onRenameTab: () -> Unit,
    onResetSession: () -> Unit,
    onShowLockInfo: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var menuExpanded by remember { mutableStateOf(false) }
    val anyAutoRunning = runningFlowsCount > 0

    Surface(
        modifier = modifier.fillMaxWidth(),
        color = MaterialTheme.colorScheme.surfaceContainer,
        tonalElevation = 2.dp,
    ) {
        Column(modifier = Modifier.navigationBarsPadding()) {
            HorizontalDivider(
                thickness = 1.dp,
                color = MaterialTheme.colorScheme.outlineVariant,
            )
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(52.dp)
                    .padding(horizontal = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceEvenly,
            ) {
                // 1-tap Smart Auto Flow button
                DockActionItem(
                    label = if (isAutoFlowRunning) {
                        stringResource(R.string.action_stop_flow)
                    } else {
                        stringResource(R.string.action_auto_flow)
                    },
                    onClick = onStartAutoFlow,
                    isHighlighted = isAutoFlowRunning || hasEmailReady,
                    modifier = Modifier
                        .weight(1f)
                        .testTag("auto_flow_button"),
                ) {
                    Icon(
                        imageVector = if (isAutoFlowRunning) {
                            VaultIcons.StopCircle
                        } else {
                            VaultIcons.AutoAwesome
                        },
                        contentDescription = stringResource(R.string.action_auto_flow),
                        tint = when {
                            isAutoFlowRunning -> MaterialTheme.colorScheme.error
                            hasEmailReady -> MaterialTheme.colorScheme.primary
                            else -> MaterialTheme.colorScheme.onSurfaceVariant
                        },
                        modifier = Modifier.size(22.dp),
                    )
                }

                // Direct Batch Auto-Registration button (works even when tabs are hidden!)
                DockActionItem(
                    label = if (anyAutoRunning) {
                        "${stringResource(R.string.action_stop_short)} ($runningFlowsCount)"
                    } else {
                        stringResource(R.string.action_auto_all)
                    },
                    onClick = onToggleAutoAll,
                    isHighlighted = anyAutoRunning,
                    modifier = Modifier
                        .weight(1f)
                        .testTag("auto_all_button"),
                ) {
                    Icon(
                        imageVector = if (anyAutoRunning) VaultIcons.Stop else VaultIcons.PlaylistPlay,
                        contentDescription = stringResource(R.string.action_auto_all),
                        tint = if (anyAutoRunning) {
                            MaterialTheme.colorScheme.error
                        } else {
                            MaterialTheme.colorScheme.tertiary
                        },
                        modifier = Modifier.size(22.dp),
                    )
                }

                // Temp Mail Inbox Drawer button with unread badge
                DockActionItem(
                    label = stringResource(R.string.action_inbox),
                    onClick = onOpenInbox,
                    isHighlighted = isInboxOpen || unreadMailCount > 0,
                    modifier = Modifier
                        .weight(1f)
                        .testTag("inbox_button"),
                ) {
                    Box(contentAlignment = Alignment.TopEnd) {
                        Icon(
                            imageVector = if (isInboxOpen || unreadMailCount > 0) {
                                VaultIcons.Mail
                            } else {
                                Icons.Outlined.MailOutline
                            },
                            contentDescription = stringResource(R.string.action_inbox),
                            tint = if (isInboxOpen || unreadMailCount > 0) {
                                MaterialTheme.colorScheme.primary
                            } else {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            },
                            modifier = Modifier
                                .padding(horizontal = 4.dp)
                                .size(22.dp),
                        )
                        if (unreadMailCount > 0) {
                            Box(
                                modifier = Modifier
                                    .size(16.dp)
                                    .clip(CircleShape)
                                    .background(MaterialTheme.colorScheme.error),
                                contentAlignment = Alignment.Center,
                            ) {
                                Text(
                                    text = if (unreadMailCount > 9) "9+" else unreadMailCount.toString(),
                                    style = MaterialTheme.typography.labelSmall.copy(
                                        fontSize = 9.sp,
                                        fontWeight = FontWeight.Bold,
                                    ),
                                    color = MaterialTheme.colorScheme.onError,
                                )
                            }
                        }
                    }
                }

                // Tab Switcher button with count square + subtle hidden badge
                DockActionItem(
                    label = if (hiddenTabCount > 0) "$tabCount ($hiddenTabCount ẩn)" else stringResource(R.string.action_tabs),
                    onClick = onOpenTabs,
                    isHighlighted = hiddenTabCount > 0,
                    modifier = Modifier
                        .weight(1f)
                        .testTag("tabs_button"),
                ) {
                    Box(
                        modifier = Modifier
                            .size(22.dp)
                            .border(
                                width = 1.8.dp,
                                color = if (hiddenTabCount > 0) MaterialTheme.colorScheme.tertiary else MaterialTheme.colorScheme.onSurfaceVariant,
                                shape = RoundedCornerShape(6.dp),
                            ),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = if (tabCount > 99) "∞" else tabCount.toString(),
                            style = MaterialTheme.typography.labelMedium.copy(
                                fontFamily = JetBrainsMono,
                                fontWeight = FontWeight.Bold,
                                fontSize = 11.sp,
                            ),
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                    }
                }

                // Overflow Menu button
                Box(
                    modifier = Modifier.weight(1f),
                    contentAlignment = Alignment.Center,
                ) {
                    DockActionItem(
                        label = stringResource(R.string.action_more),
                        onClick = { menuExpanded = true },
                        isHighlighted = false,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("more_menu_button"),
                    ) {
                        Icon(
                            imageVector = Icons.Filled.MoreVert,
                            contentDescription = stringResource(R.string.action_more),
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(22.dp),
                        )
                    }

                    DropdownMenu(
                        expanded = menuExpanded,
                        onDismissRequest = { menuExpanded = false },
                    ) {
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.action_back)) },
                            leadingIcon = {
                                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = null)
                            },
                            enabled = canGoBack,
                            onClick = {
                                menuExpanded = false
                                onGoBack()
                            },
                        )
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.action_forward)) },
                            leadingIcon = {
                                Icon(Icons.AutoMirrored.Filled.ArrowForward, contentDescription = null)
                            },
                            enabled = canGoForward,
                            onClick = {
                                menuExpanded = false
                                onGoForward()
                            },
                        )
                        HorizontalDivider()
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.desktop_mode_label)) },
                            leadingIcon = {
                                Icon(
                                    imageVector = if (isDesktopMode) {
                                        VaultIcons.DesktopWindows
                                    } else {
                                        VaultIcons.PhoneAndroid
                                    },
                                    contentDescription = null,
                                )
                            },
                            trailingIcon = if (isDesktopMode) {
                                {
                                    Icon(
                                        Icons.Filled.CheckCircle,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.size(18.dp),
                                    )
                                }
                            } else null,
                            onClick = {
                                menuExpanded = false
                                onToggleDesktopMode()
                            },
                        )
                        if (hasActiveTab) {
                            DropdownMenuItem(
                                text = { Text(stringResource(R.string.action_hide_tab)) },
                                leadingIcon = {
                                    Icon(VaultIcons.VisibilityOff, contentDescription = null)
                                },
                                onClick = {
                                    menuExpanded = false
                                    onHideActiveTab()
                                },
                            )
                        }
                        if (hiddenTabCount > 0) {
                            DropdownMenuItem(
                                text = { Text("${stringResource(R.string.action_unhide_all)} ($hiddenTabCount)") },
                                leadingIcon = {
                                    Icon(VaultIcons.Visibility, contentDescription = null)
                                },
                                onClick = {
                                    menuExpanded = false
                                    onUnhideAllTabs()
                                },
                            )
                        }
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.action_rename_tab)) },
                            leadingIcon = {
                                Icon(Icons.Filled.Edit, contentDescription = null)
                            },
                            enabled = hasActiveTab,
                            onClick = {
                                menuExpanded = false
                                onRenameTab()
                            },
                        )
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.action_wipe_web_keep_mail)) },
                            leadingIcon = {
                                Icon(VaultIcons.CleaningServices, contentDescription = null)
                            },
                            enabled = hasActiveTab,
                            onClick = {
                                menuExpanded = false
                                onQuickWipeWebOnly()
                            },
                        )
                        DropdownMenuItem(
                            text = {
                                Text(
                                    stringResource(R.string.action_reset_session),
                                    color = MaterialTheme.colorScheme.error,
                                )
                            },
                            leadingIcon = {
                                Icon(
                                    VaultIcons.DeleteSweep,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.error,
                                )
                            },
                            enabled = hasActiveTab,
                            onClick = {
                                menuExpanded = false
                                onResetSession()
                            },
                        )
                        HorizontalDivider()
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.locked_domain_label)) },
                            leadingIcon = {
                                Icon(Icons.Outlined.Info, contentDescription = null)
                            },
                            onClick = {
                                menuExpanded = false
                                onShowLockInfo()
                            },
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun DockActionItem(
    label: String,
    onClick: () -> Unit,
    isHighlighted: Boolean,
    modifier: Modifier = Modifier,
    icon: @Composable () -> Unit,
) {
    Column(
        modifier = modifier
            .height(48.dp)
            .clip(RoundedCornerShape(10.dp))
            .clickable(onClick = onClick),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        icon()
        Spacer(Modifier.height(2.dp))
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
            color = if (isHighlighted) {
                MaterialTheme.colorScheme.primary
            } else {
                MaterialTheme.colorScheme.onSurfaceVariant
            },
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}
