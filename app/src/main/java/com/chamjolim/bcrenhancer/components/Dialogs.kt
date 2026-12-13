package com.chamjolim.bcrenhancer.components

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.chamjolim.bcrenhancer.R

@Composable
fun FilterDialog(
    initialName: String,
    initialPhone: String,
    initialStart: String,
    initialEnd: String,
    initialDirection: String,
    initialFavOnly: Boolean,
    onDismiss: () -> Unit,
    onApply: (String, String, String, String, String, Boolean) -> Unit
) {
    var tempName by remember { mutableStateOf(initialName) }
    var tempPhone by remember { mutableStateOf(initialPhone) }
    var tempStart by remember { mutableStateOf(initialStart) }
    var tempEnd by remember { mutableStateOf(initialEnd) }
    var tempDirection by remember { mutableStateOf(initialDirection) }
    var tempFavOnly by remember { mutableStateOf(initialFavOnly) }

    val directionOptions = listOf(
        "ALL" to stringResource(R.string.filter_direction_all),
        "IN" to stringResource(R.string.filter_direction_in),
        "OUT" to stringResource(R.string.filter_direction_out)
    )

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.filter_dialog_title), fontWeight = FontWeight.Bold) },
        text = {
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                OutlinedTextField(
                    value = tempName,
                    onValueChange = { tempName = it },
                    label = { Text(stringResource(R.string.filter_name_label)) },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true
                )
                OutlinedTextField(
                    value = tempPhone,
                    onValueChange = { tempPhone = it },
                    label = { Text(stringResource(R.string.filter_phone_label)) },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true
                )

                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = tempStart,
                        onValueChange = { tempStart = it },
                        label = { Text(stringResource(R.string.filter_start_date_label)) },
                        modifier = Modifier.weight(1f),
                        singleLine = true
                    )
                    OutlinedTextField(
                        value = tempEnd,
                        onValueChange = { tempEnd = it },
                        label = { Text(stringResource(R.string.filter_end_date_label)) },
                        modifier = Modifier.weight(1f),
                        singleLine = true
                    )
                }

                Column {
                    Text(
                        text = stringResource(R.string.filter_direction_label),
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Medium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(modifier = Modifier.height(4.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                        directionOptions.forEach { (code, label) ->
                            OutlinedButton(
                                onClick = { tempDirection = code },
                                colors = if (tempDirection == code) {
                                    ButtonDefaults.outlinedButtonColors(
                                        containerColor = MaterialTheme.colorScheme.primaryContainer,
                                        contentColor = MaterialTheme.colorScheme.onPrimaryContainer
                                    )
                                } else {
                                    ButtonDefaults.outlinedButtonColors()
                                },
                                contentPadding = PaddingValues(horizontal = 6.dp, vertical = 6.dp),
                                modifier = Modifier.weight(1f)
                            ) {
                                Text(label, fontSize = 12.sp, maxLines = 1)
                            }
                        }
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = stringResource(R.string.filter_favorites_only),
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Medium
                    )
                    Switch(checked = tempFavOnly, onCheckedChange = { tempFavOnly = it })
                }
            }
        },
        confirmButton = {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                TextButton(onClick = {
                    tempName = ""; tempPhone = ""; tempStart = ""; tempEnd = ""; tempDirection = "ALL"; tempFavOnly = false
                }) {
                    Text(stringResource(R.string.filter_reset), color = MaterialTheme.colorScheme.error)
                }

                Row {
                    TextButton(onClick = onDismiss) { Text(stringResource(R.string.common_cancel)) }
                    Spacer(modifier = Modifier.width(4.dp))
                    Button(onClick = { onApply(tempName, tempPhone, tempStart, tempEnd, tempDirection, tempFavOnly) }) {
                        Text(stringResource(R.string.common_apply))
                    }
                }
            }
        }
    )
}

@Composable
fun DeleteConfirmDialog(
    count: Int,
    onDismiss: () -> Unit,
    onConfirmDelete: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.delete_dialog_title), fontWeight = FontWeight.Bold) },
        text = { Text(stringResource(R.string.delete_dialog_message, count)) },
        confirmButton = {
            Button(
                onClick = onConfirmDelete,
                colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error)
            ) {
                Text(stringResource(R.string.common_delete))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.common_cancel)) }
        }
    )
}
