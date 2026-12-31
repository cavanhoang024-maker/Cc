package com.example.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import com.example.ui.theme.VaultIcons
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.ui.theme.JetBrainsMono

@Composable
fun BatchCreateTabsDialog(
    onDismiss: () -> Unit,
    onConfirm: (count: Int, prefix: String, autoStart: Boolean) -> Unit,
) {
    var count by remember { mutableIntStateOf(3) }
    var prefix by remember { mutableStateOf("Tài khoản") }
    var autoStart by remember { mutableStateOf(true) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(
                text = stringResource(R.string.batch_create_title),
                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
            )
        },
        text = {
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                // Quick preset chips + stepper
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    listOf(2, 3, 5).forEach { preset ->
                        FilterChip(
                            selected = count == preset,
                            onClick = { count = preset },
                            label = {
                                Text(
                                    text = "$preset",
                                    style = MaterialTheme.typography.labelLarge.copy(fontFamily = JetBrainsMono),
                                )
                            },
                        )
                    }
                    Spacer(Modifier.weight(1f))
                    IconButton(
                        onClick = { if (count > 1) count-- },
                        enabled = count > 1,
                    ) {
                        Icon(VaultIcons.Remove, contentDescription = "Giảm số tab")
                    }
                    Text(
                        text = "$count",
                        style = MaterialTheme.typography.titleMedium.copy(
                            fontFamily = JetBrainsMono,
                            fontWeight = FontWeight.Bold,
                        ),
                    )
                    IconButton(
                        onClick = { if (count < 10) count++ },
                        enabled = count < 10,
                    ) {
                        Icon(Icons.Filled.Add, contentDescription = "Tăng số tab")
                    }
                }

                OutlinedTextField(
                    value = prefix,
                    onValueChange = { if (it.length <= 24) prefix = it },
                    label = { Text(stringResource(R.string.batch_prefix_label)) },
                    singleLine = true,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("batch_prefix_input"),
                )

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 2.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(
                        text = stringResource(R.string.batch_auto_start_label),
                        style = MaterialTheme.typography.bodyMedium,
                        modifier = Modifier.weight(1f),
                    )
                    Spacer(Modifier.width(8.dp))
                    Switch(
                        checked = autoStart,
                        onCheckedChange = { autoStart = it },
                        modifier = Modifier.testTag("batch_autostart_switch"),
                    )
                }

                Text(
                    text = "Mỗi tab tạo một hồ sơ trình duyệt và email tạm hoàn toàn riêng biệt.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        },
        confirmButton = {
            Button(
                onClick = { onConfirm(count, prefix.ifBlank { "Tài khoản" }, autoStart) },
                modifier = Modifier
                    .height(48.dp)
                    .testTag("batch_create_confirm_button"),
                shape = RoundedCornerShape(12.dp),
            ) {
                Text(stringResource(R.string.batch_create_confirm, count))
            }
        },
        dismissButton = {
            TextButton(
                onClick = onDismiss,
                modifier = Modifier.height(48.dp),
            ) {
                Text(stringResource(R.string.action_cancel))
            }
        },
    )
}
