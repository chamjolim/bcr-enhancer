package com.chamjolim.bcrenhancer.components

import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.result.ActivityResultLauncher
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.net.toUri
import com.chamjolim.bcrenhancer.AppLanguage
import com.chamjolim.bcrenhancer.R
import com.chamjolim.bcrenhancer.ai.DEFAULT_GEMINI_MODEL
import com.chamjolim.bcrenhancer.ai.GeminiResult
import com.chamjolim.bcrenhancer.ai.GeminiService
import com.chamjolim.bcrenhancer.ui.theme.AppThemeMode
import com.chamjolim.bcrenhancer.ui.theme.LocalIsDarkTheme
import com.chamjolim.bcrenhancer.ui.theme.bcrTopAppBarColors
import kotlinx.coroutines.launch

private const val DEFAULT_BCR_TEMPLATE =
    "{date}[_{direction}|][_sim{sim_slot}|][_{phone_number}|][_[{contact_name}|{caller_name}|{call_log_name}]|]"

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
    currentTemplate: String,
    currentLanguage: AppLanguage,
    currentThemeMode: AppThemeMode,
    currentApiKey: String,
    currentModel: String,
    folderUri: Uri?,
    folderPickerLauncher: ActivityResultLauncher<Uri?>,
    onLanguageChange: (AppLanguage) -> Unit,
    onThemeModeChange: (AppThemeMode) -> Unit,
    onRemoveApiKey: () -> Unit,
    onSave: (template: String, apiKey: String, model: String) -> Unit,
    onClose: () -> Unit
) {
    BackHandler { onClose() }

    val context = LocalContext.current
    val coroutineScope = rememberCoroutineScope()
    val isDark = LocalIsDarkTheme.current

    var tempTemplate by rememberSaveable { mutableStateOf(currentTemplate) }
    var tempApiKey by rememberSaveable { mutableStateOf(currentApiKey) }
    var tempModel by rememberSaveable { mutableStateOf(currentModel.ifBlank { DEFAULT_GEMINI_MODEL }) }
    var showApiKey by rememberSaveable { mutableStateOf(false) }

    var isTestingConnection by remember { mutableStateOf(false) }
    var testResultMessage by remember { mutableStateOf<String?>(null) }
    var testResultSuccess by remember { mutableStateOf(false) }

    val readablePath = folderUri?.lastPathSegment?.substringAfterLast(":")
        ?: stringResource(R.string.settings_folder_not_set)
    val dividerColor = if (isDark) Color(0xFF3A3A3A) else MaterialTheme.colorScheme.outlineVariant

    Surface(
        modifier = Modifier.fillMaxSize(),
        color = MaterialTheme.colorScheme.background
    ) {
        Scaffold(
            modifier = Modifier
                .fillMaxSize()
                .imePadding(),
            topBar = {
                TopAppBar(
                    navigationIcon = {
                        IconButton(onClick = onClose) {
                            Icon(
                                Icons.AutoMirrored.Filled.ArrowBack,
                                contentDescription = stringResource(R.string.common_back)
                            )
                        }
                    },
                    title = {
                        Text(stringResource(R.string.settings_title), fontWeight = FontWeight.Bold)
                    },
                    actions = {
                        TextButton(
                            onClick = {
                                onSave(
                                    tempTemplate,
                                    tempApiKey.trim(),
                                    tempModel.trim().ifEmpty { DEFAULT_GEMINI_MODEL }
                                )
                                Toast.makeText(
                                    context,
                                    context.getString(R.string.settings_saved_toast),
                                    Toast.LENGTH_SHORT
                                ).show()
                            },
                            colors = ButtonDefaults.textButtonColors(
                                contentColor = if (isDark) Color.White else MaterialTheme.colorScheme.onPrimaryContainer
                            )
                        ) {
                            Icon(Icons.Default.Check, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(4.dp))
                            Text(stringResource(R.string.common_save), fontWeight = FontWeight.Bold)
                        }
                    },
                    colors = bcrTopAppBarColors()
                )
            }
        ) { innerPadding ->
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
                    .verticalScroll(rememberScrollState())
                    .navigationBarsPadding()
            ) {
                // 1. 녹음 파일 저장 폴더
                SettingsSection(title = stringResource(R.string.settings_folder_section)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = readablePath,
                            fontSize = 14.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.weight(1f)
                        )
                        Spacer(modifier = Modifier.width(12.dp))
                        Button(
                            onClick = { folderPickerLauncher.launch(null) },
                            contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp),
                            shape = RoundedCornerShape(10.dp)
                        ) {
                            Icon(Icons.Default.FolderOpen, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(stringResource(R.string.settings_folder_change), fontSize = 13.sp)
                        }
                    }
                }

                HorizontalDivider(thickness = 1.dp, color = dividerColor)

                // 2. 파일명 템플릿
                SettingsSection(
                    title = stringResource(R.string.settings_template_section),
                    headerAction = {
                        if (tempTemplate != DEFAULT_BCR_TEMPLATE) {
                            TextButton(
                                onClick = { tempTemplate = DEFAULT_BCR_TEMPLATE },
                                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp)
                            ) {
                                Text(stringResource(R.string.settings_template_restore_default), fontSize = 12.sp)
                            }
                        }
                    }
                ) {
                    Text(
                        text = stringResource(R.string.settings_template_description),
                        fontSize = 12.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                    OutlinedTextField(
                        value = tempTemplate,
                        onValueChange = { tempTemplate = it },
                        modifier = Modifier.fillMaxWidth(),
                        singleLine = false,
                        maxLines = 4
                    )
                    Spacer(modifier = Modifier.height(6.dp))
                    Text(
                        text = stringResource(R.string.settings_template_default_hint, DEFAULT_BCR_TEMPLATE),
                        fontSize = 11.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        lineHeight = 16.sp
                    )
                }

                HorizontalDivider(thickness = 1.dp, color = dividerColor)

                // 3. 언어 설정 (다크모드 위)
                SettingsSection(title = stringResource(R.string.settings_language_section)) {
                    Text(
                        text = stringResource(R.string.settings_language_description),
                        fontSize = 12.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(modifier = Modifier.height(10.dp))
                    SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                        AppLanguage.entries.forEachIndexed { index, language ->
                            SegmentedButton(
                                selected = currentLanguage == language,
                                onClick = { onLanguageChange(language) },
                                shape = SegmentedButtonDefaults.itemShape(
                                    index = index,
                                    count = AppLanguage.entries.size
                                )
                            ) {
                                Text(stringResource(language.labelRes), fontSize = 13.sp, maxLines = 1)
                            }
                        }
                    }
                }

                HorizontalDivider(thickness = 1.dp, color = dividerColor)

                // 4. 다크모드
                SettingsSection(title = stringResource(R.string.settings_dark_mode_section)) {
                    Text(
                        text = stringResource(R.string.settings_dark_mode_description),
                        fontSize = 12.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(modifier = Modifier.height(10.dp))
                    SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                        AppThemeMode.entries.forEachIndexed { index, mode ->
                            SegmentedButton(
                                selected = currentThemeMode == mode,
                                onClick = { onThemeModeChange(mode) },
                                shape = SegmentedButtonDefaults.itemShape(
                                    index = index,
                                    count = AppThemeMode.entries.size
                                )
                            ) {
                                Text(stringResource(mode.labelRes), fontSize = 13.sp, maxLines = 1)
                            }
                        }
                    }
                }

                HorizontalDivider(thickness = 1.dp, color = dividerColor)

                // 5. BYOK (Gemini AI 설정)
                SettingsSection(
                    title = stringResource(R.string.settings_byok_section),
                    headerAction = {
                        TextButton(
                            onClick = {
                                val intent = Intent(Intent.ACTION_VIEW, "https://aistudio.google.com/apikey".toUri())
                                context.startActivity(intent)
                            },
                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp)
                        ) {
                            Text(stringResource(R.string.settings_byok_get_key), fontSize = 12.sp)
                            Spacer(modifier = Modifier.width(3.dp))
                            Icon(
                                Icons.AutoMirrored.Filled.OpenInNew,
                                contentDescription = null,
                                modifier = Modifier.size(14.dp)
                            )
                        }
                    }
                ) {
                    Text(
                        text = stringResource(R.string.settings_byok_privacy_note),
                        fontSize = 12.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        lineHeight = 17.sp
                    )
                    Spacer(modifier = Modifier.height(10.dp))

                    OutlinedTextField(
                        value = tempApiKey,
                        onValueChange = {
                            tempApiKey = it
                            testResultMessage = null
                        },
                        label = { Text(stringResource(R.string.settings_byok_api_key_label)) },
                        placeholder = { Text("AIza...") },
                        singleLine = true,
                        visualTransformation = if (showApiKey) VisualTransformation.None else PasswordVisualTransformation(),
                        trailingIcon = {
                            IconButton(onClick = { showApiKey = !showApiKey }) {
                                Icon(
                                    imageVector = if (showApiKey) Icons.Default.VisibilityOff else Icons.Default.Visibility,
                                    contentDescription = stringResource(
                                        if (showApiKey) R.string.settings_byok_hide_key else R.string.settings_byok_show_key
                                    )
                                )
                            }
                        },
                        modifier = Modifier.fillMaxWidth()
                    )

                    Spacer(modifier = Modifier.height(12.dp))

                    OutlinedTextField(
                        value = tempModel,
                        onValueChange = {
                            tempModel = it
                            testResultMessage = null
                        },
                        label = { Text(stringResource(R.string.settings_byok_model_label)) },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        FilterChip(
                            selected = tempModel.trim() == DEFAULT_GEMINI_MODEL,
                            onClick = {
                                tempModel = DEFAULT_GEMINI_MODEL
                                testResultMessage = null
                            },
                            label = { Text(stringResource(R.string.settings_byok_preset_lite), fontSize = 12.sp) }
                        )
                        FilterChip(
                            selected = tempModel.trim() == "gemini-flash-latest",
                            onClick = {
                                tempModel = "gemini-flash-latest"
                                testResultMessage = null
                            },
                            label = { Text(stringResource(R.string.settings_byok_preset_flash), fontSize = 12.sp) }
                        )
                    }
                    Text(
                        text = stringResource(R.string.settings_byok_model_hint, DEFAULT_GEMINI_MODEL),
                        fontSize = 11.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        lineHeight = 16.sp
                    )

                    Spacer(modifier = Modifier.height(12.dp))
                    val canRemoveKey = !isTestingConnection && (tempApiKey.isNotBlank() || currentApiKey.isNotBlank())
                    val removeRed = Color(0xFFE53935)
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        OutlinedButton(
                            onClick = {
                                isTestingConnection = true
                                testResultMessage = null
                                coroutineScope.launch {
                                    when (val res = GeminiService.testConnection(context, tempApiKey, tempModel)) {
                                        is GeminiResult.Success -> {
                                            testResultSuccess = true
                                            testResultMessage = context.getString(
                                                R.string.settings_byok_test_success,
                                                res.data.displayName
                                            )
                                        }
                                        is GeminiResult.Error -> {
                                            testResultSuccess = false
                                            testResultMessage = res.message
                                        }
                                    }
                                    isTestingConnection = false
                                }
                            },
                            enabled = !isTestingConnection && tempApiKey.isNotBlank(),
                            shape = RoundedCornerShape(10.dp)
                        ) {
                            if (isTestingConnection) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(14.dp),
                                    strokeWidth = 2.dp
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(stringResource(R.string.settings_byok_testing), fontSize = 13.sp)
                            } else {
                                Text(stringResource(R.string.settings_byok_test_connection), fontSize = 13.sp)
                            }
                        }

                        OutlinedButton(
                            onClick = {
                                tempApiKey = ""
                                testResultMessage = null
                                onRemoveApiKey()
                                Toast.makeText(
                                    context,
                                    context.getString(R.string.settings_byok_removed_toast),
                                    Toast.LENGTH_SHORT
                                ).show()
                            },
                            enabled = canRemoveKey,
                            shape = RoundedCornerShape(10.dp),
                            border = BorderStroke(
                                1.dp,
                                if (canRemoveKey) removeRed else removeRed.copy(alpha = 0.35f)
                            ),
                            colors = ButtonDefaults.outlinedButtonColors(
                                contentColor = removeRed,
                                disabledContentColor = removeRed.copy(alpha = 0.38f)
                            )
                        ) {
                            Text(stringResource(R.string.settings_byok_remove_key), fontSize = 13.sp)
                        }
                    }

                    if (testResultMessage != null) {
                        Spacer(modifier = Modifier.height(8.dp))
                        Text(
                            text = testResultMessage!!,
                            fontSize = 12.sp,
                            lineHeight = 16.sp,
                            color = if (testResultSuccess) Color(0xFF4CAF50) else MaterialTheme.colorScheme.error
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun SettingsSection(
    title: String,
    headerAction: (@Composable () -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 20.dp, vertical = 20.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = title,
                fontSize = 20.sp,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.weight(1f)
            )
            headerAction?.invoke()
        }
        Spacer(modifier = Modifier.height(10.dp))
        content()
    }
}
