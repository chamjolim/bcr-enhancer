package com.chamjolim.bcrenhancer.components

import android.net.Uri
import androidx.activity.result.ActivityResultLauncher
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

@Composable
fun SettingsDialog(
    currentTemplate: String,
    folderUri: Uri?,
    folderPickerLauncher: ActivityResultLauncher<Uri?>,
    onDismiss: () -> Unit,
    onSave: (String) -> Unit
) {
    var tempInput by remember { mutableStateOf(currentTemplate) }
    val readablePath = folderUri?.lastPathSegment?.substringAfterLast(":") ?: "지정되지 않음"

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("BCR Enhancer 설정", fontWeight = FontWeight.Bold) },
        text = {
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                Column(modifier = Modifier.fillMaxWidth()) {
                    Text("녹음 파일 저장 폴더", fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                    Spacer(modifier = Modifier.height(4.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(readablePath, fontSize = 14.sp, color = Color.Gray, modifier = Modifier.weight(1f))
                        Button(
                            onClick = { folderPickerLauncher.launch(null) },
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
                            shape = RoundedCornerShape(8.dp)
                        ) {
                            Text("폴더 변경", fontSize = 12.sp)
                        }
                    }
                }

                Box(modifier = Modifier.fillMaxWidth().height(1.dp).background(Color.LightGray.copy(alpha = 0.5f)))

                Column(modifier = Modifier.fillMaxWidth()) {
                    Text("파일명 템플릿 설정", fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                    Spacer(modifier = Modifier.height(4.dp))
                    Text("BCR 앱의 [파일명 템플릿] 설정을 그대로 복사해서 입력해 주세요.", fontSize = 12.sp, color = Color.Gray)
                    Spacer(modifier = Modifier.height(8.dp))
                    OutlinedTextField(
                        value = tempInput,
                        onValueChange = { tempInput = it },
                        modifier = Modifier.fillMaxWidth(),
                        singleLine = false,
                        maxLines = 3
                    )
                    Spacer(modifier = Modifier.height(6.dp))
                    Text(
                        text = "기본값: {date}[_{direction}|][_sim{sim_slot}|][_{phone_number}|][_[{contact_name}|{caller_name}|{call_log_name}]|]",
                        fontSize = 11.sp, color = Color.Gray, lineHeight = 16.sp
                    )
                }
            }
        },
        confirmButton = {
            TextButton(onClick = { onSave(tempInput) }) {
                Text("저장")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("취소")
            }
        }
    )
}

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

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("녹음 파일 검색 필터", fontWeight = FontWeight.Bold) },
        text = {
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                OutlinedTextField(value = tempName, onValueChange = { tempName = it }, label = { Text("이름으로 검색") }, modifier = Modifier.fillMaxWidth(), singleLine = true)
                OutlinedTextField(value = tempPhone, onValueChange = { tempPhone = it }, label = { Text("전화번호로 검색") }, modifier = Modifier.fillMaxWidth(), singleLine = true)

                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(value = tempStart, onValueChange = { tempStart = it }, label = { Text("시작일 (YYYY-MM-DD)") }, modifier = Modifier.weight(1f), singleLine = true)
                    OutlinedTextField(value = tempEnd, onValueChange = { tempEnd = it }, label = { Text("종료일 (YYYY-MM-DD)") }, modifier = Modifier.weight(1f), singleLine = true)
                }

                Column {
                    Text("통화 구분", fontSize = 13.sp, fontWeight = FontWeight.Medium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Spacer(modifier = Modifier.height(4.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                        listOf("ALL" to "전체", "IN" to "수신", "OUT" to "발신").forEach { (code, label) ->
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
                                modifier = Modifier.weight(1f)
                            ) {
                                Text(label, fontSize = 12.sp)
                            }
                        }
                    }
                }

                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Text("즐겨찾기(하트) 항목만 검색", fontSize = 14.sp, fontWeight = FontWeight.Medium)
                    Switch(checked = tempFavOnly, onCheckedChange = { tempFavOnly = it })
                }
            }
        },
        confirmButton = {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                TextButton(onClick = {
                    tempName = ""; tempPhone = ""; tempStart = ""; tempEnd = ""; tempDirection = "ALL"; tempFavOnly = false
                }) {
                    Text("필터 초기화", color = MaterialTheme.colorScheme.error)
                }

                Row {
                    TextButton(onClick = onDismiss) { Text("취소") }
                    Spacer(modifier = Modifier.width(4.dp))
                    Button(onClick = { onApply(tempName, tempPhone, tempStart, tempEnd, tempDirection, tempFavOnly) }) {
                        Text("적용")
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
        title = { Text("녹음 파일 영구 삭제", fontWeight = FontWeight.Bold) },
        text = { Text("선택한 ${count}개의 녹음 파일을 영구적으로 삭제하시겠습니까? 삭제 후에는 복구할 수 없습니다.") },
        confirmButton = {
            Button(
                onClick = onConfirmDelete,
                colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error)
            ) {
                Text("삭제")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("취소") }
        }
    )
}