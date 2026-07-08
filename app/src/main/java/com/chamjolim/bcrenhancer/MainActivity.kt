package com.chanjolim.bcrenhancer

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.provider.DocumentsContract
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CallMade
import androidx.compose.material.icons.filled.CallReceived
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.*

data class RealCallLogItem(
    val id: String,
    val name: String,
    val phoneNumber: String,
    val dateString: String,
    val durationString: String,
    val isIncoming: Boolean
)

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            MaterialTheme {
                Surface(
                    modifier = Modifier.fillMaxSize(),
                    color = MaterialTheme.colorScheme.background
                ) {
                    MainScreen()
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MainScreen() {
    val context = LocalContext.current
    val coroutineScope = rememberCoroutineScope()

    var folderUri by remember { mutableStateOf<Uri?>(null) }
    val callLogs = remember { mutableStateListOf<RealCallLogItem>() }
    var isLoading by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) {
        val sharedPref = context.getSharedPreferences("BCR_PREFS", Context.MODE_PRIVATE)
        val savedUriStr = sharedPref.getString("FOLDER_URI", null)
        if (savedUriStr != null) {
            val savedUri = Uri.parse(savedUriStr)
            folderUri = savedUri
            isLoading = true
            coroutineScope.launch(Dispatchers.IO) {
                val logs = loadBcrJsonFilesFaster(context, savedUri)
                withContext(Dispatchers.Main) {
                    callLogs.clear()
                    callLogs.addAll(logs)
                    isLoading = false
                }
            }
        }
    }

    val folderPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocumentTree()
    ) { uri: Uri? ->
        if (uri != null) {
            folderUri = uri
            isLoading = true

            context.contentResolver.takePersistableUriPermission(
                uri,
                Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
            )

            context.getSharedPreferences("BCR_PREFS", Context.MODE_PRIVATE)
                .edit()
                .putString("FOLDER_URI", uri.toString())
                .apply()

            coroutineScope.launch(Dispatchers.IO) {
                val logs = loadBcrJsonFilesFaster(context, uri)
                withContext(Dispatchers.Main) {
                    callLogs.clear()
                    callLogs.addAll(logs)
                    isLoading = false
                }
            }
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("BCR Enhancer", fontWeight = FontWeight.Bold) },
                actions = {
                    IconButton(onClick = { folderPickerLauncher.launch(null) }) {
                        Icon(Icons.Default.FolderOpen, contentDescription = "폴더 변경")
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.primaryContainer,
                    titleContentColor = MaterialTheme.colorScheme.onPrimaryContainer
                )
            )
        }
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
        ) {
            if (isLoading) {
                CircularProgressIndicator(modifier = Modifier.align(Alignment.Center))
            } else if (folderUri == null) {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(32.dp),
                    verticalArrangement = Arrangement.Center,
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Text(
                        text = "BCR 메타데이터가 저장된 폴더를\n지정해 주세요.",
                        textAlign = TextAlign.Center,
                        fontSize = 16.sp,
                        color = Color.Gray
                    )
                    Spacer(modifier = Modifier.height(24.dp))
                    Button(onClick = { folderPickerLauncher.launch(null) }) {
                        Icon(Icons.Default.FolderOpen, contentDescription = null)
                        Spacer(modifier = Modifier.width(8.dp))
                        Text("폴더 선택하기")
                    }
                }
            } else if (callLogs.isEmpty()) {
                Text(
                    text = "선택한 폴더에 유효한 BCR JSON 파일이 없거나 비어 있습니다.",
                    modifier = Modifier.align(Alignment.Center),
                    color = Color.Gray
                )
            } else {
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    items(callLogs) { log ->
                        RealCallLogCard(item = log)
                    }
                }
            }
        }
    }
}

@Composable
fun RealCallLogCard(item: RealCallLogItem) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        elevation = CardDefaults.cardElevation(defaultElevation = 2.dp)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(
                    imageVector = if (item.isIncoming) Icons.Default.CallReceived else Icons.Default.CallMade,
                    contentDescription = null,
                    tint = if (item.isIncoming) Color(0xFF4CAF50) else Color(0xFF2196F3),
                    modifier = Modifier.size(20.dp)
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = item.name,
                    fontSize = 18.sp,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.weight(1f)
                )
                Text(
                    text = item.dateString,
                    fontSize = 13.sp,
                    color = Color.Gray
                )
            }
            Spacer(modifier = Modifier.height(4.dp))
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 28.dp),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = item.phoneNumber,
                    fontSize = 14.sp,
                    color = Color.Gray
                )
                Text(
                    text = "통화 시간: ${item.durationString}",
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Medium,
                    color = MaterialTheme.colorScheme.primary
                )
            }
        }
    }
}

private fun loadBcrJsonFilesFaster(context: Context, treeUri: Uri): List<RealCallLogItem> {
    val resultList = mutableListOf<RealCallLogItem>()

    // 안드로이드 JSONObject의 "null" 문자열 버그를 방어하는 고성능 확장 함수 확장
    fun JSONObject.optStringSafe(key: String): String {
        if (this.isNull(key)) return ""
        val value = this.optString(key, "").trim()
        return if (value == "null") "" else value
    }

    try {
        val documentId = DocumentsContract.getTreeDocumentId(treeUri)
        val childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(treeUri, documentId)

        val projection = arrayOf(
            DocumentsContract.Document.COLUMN_DOCUMENT_ID,
            DocumentsContract.Document.COLUMN_DISPLAY_NAME,
            DocumentsContract.Document.COLUMN_MIME_TYPE,
            DocumentsContract.Document.COLUMN_LAST_MODIFIED
        )

        context.contentResolver.query(childrenUri, projection, null, null, null)?.use { cursor ->
            val idIdx = cursor.getColumnIndexOrThrow(DocumentsContract.Document.COLUMN_DOCUMENT_ID)
            val nameIdx = cursor.getColumnIndexOrThrow(DocumentsContract.Document.COLUMN_DISPLAY_NAME)
            val mimeIdx = cursor.getColumnIndexOrThrow(DocumentsContract.Document.COLUMN_MIME_TYPE)
            val modifiedIdx = cursor.getColumnIndexOrThrow(DocumentsContract.Document.COLUMN_LAST_MODIFIED)

            val tempJsonFiles = mutableListOf<Triple<String, String, Long>>()

            while (cursor.moveToNext()) {
                val mimeType = cursor.getString(mimeIdx)
                val displayName = cursor.getString(nameIdx) ?: ""

                if (mimeType != DocumentsContract.Document.MIME_TYPE_DIR && displayName.endsWith(".json")) {
                    val docId = cursor.getString(idIdx)
                    val lastModified = cursor.getLong(modifiedIdx)
                    tempJsonFiles.add(Triple(docId, displayName, lastModified))
                }
            }

            tempJsonFiles.sortByDescending { it.third }
            val dateFormat = SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.getDefault())

            for ((docId, _, lastModified) in tempJsonFiles) {
                try {
                    val fileUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, docId)
                    context.contentResolver.openInputStream(fileUri)?.use { inputStream ->
                        val jsonString = inputStream.bufferedReader().use { it.readText() }
                        val jsonObject = JSONObject(jsonString)

                        // 1. 통화 방향 파싱 (BCR 규격: "in" 이면 수신, "out" 이면 발신)
                        val direction = jsonObject.optStringSafe("direction")
                        val isIncoming = (direction == "in")

                        // 2. 타임스탬프 파싱 (BCR 규격: timestamp_unix_ms)
                        val timestamp = jsonObject.optLong("timestamp_unix_ms", 0L)
                        val dateStr = if (timestamp != 0L) dateFormat.format(Date(timestamp)) else dateFormat.format(Date(lastModified))

                        // 3. 중첩된 calls 배열 탐색 및 안드로이드 null 버그 제거 파싱
                        var extractedName = jsonObject.optStringSafe("call_log_name")
                        var extractedPhone = "번호 숨김"

                        val callsArray = jsonObject.optJSONArray("calls")
                        if (callsArray != null && callsArray.length() > 0) {
                            val firstCallObj = callsArray.optJSONObject(0)
                            if (firstCallObj != null) {
                                val formatted = firstCallObj.optStringSafe("phone_number_formatted")
                                val raw = firstCallObj.optStringSafe("phone_number")
                                extractedPhone = formatted.ifEmpty { raw.ifEmpty { "번호 숨김" } }

                                if (extractedName.isEmpty()) {
                                    val contactName = firstCallObj.optStringSafe("contact_name")
                                    val callerName = firstCallObj.optStringSafe("caller_name")
                                    extractedName = contactName.ifEmpty { callerName }
                                }
                            }
                        }
                        if (extractedName.isEmpty()) extractedName = "알 수 없는 사용자"

                        // 4. [수정 완료] output -> recording -> duration_secs_total 실전 계층 구조 매핑
                        val outputObj = jsonObject.optJSONObject("output")
                        val recordingObj = outputObj?.optJSONObject("recording") // 실제 구조 반영 경로 추가
                        val durationSec = recordingObj?.optDouble("duration_secs_total", 0.0)?.toLong() ?: 0L

                        val minutes = durationSec / 60
                        val seconds = durationSec % 60
                        val durationStr = if (minutes > 0) "${minutes}분 ${seconds}초" else "${seconds}초"

                        resultList.add(
                            RealCallLogItem(
                                id = docId,
                                name = extractedName,
                                phoneNumber = extractedPhone,
                                dateString = dateStr,
                                durationString = durationStr,
                                isIncoming = isIncoming
                            )
                        )
                    }
                } catch (e: Exception) {
                    e.printStackTrace()
                }
            }
        }
    } catch (e: Exception) {
        e.printStackTrace()
    }
    return resultList
}