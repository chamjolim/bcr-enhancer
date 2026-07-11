package com.chamjolim.bcrenhancer

import android.content.Context
import android.content.Intent
import android.media.MediaMetadataRetriever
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
import androidx.compose.material.icons.automirrored.filled.CallMade
import androidx.compose.material.icons.automirrored.filled.CallReceived
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.Settings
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
import androidx.core.content.edit
import androidx.core.net.toUri
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.*
import kotlin.math.log10
import kotlin.math.pow

/**
 * 녹음파일의 데이터 모델
 * 각 녹음파일들 렌더링 때 사용
 */
data class RealCallLogItem(
    val id: String,             // 개별 오디오 파일의 SAF 풀 Uri String (재생 시간 지연 로드에 사용)
    val name: String,           // 연락처 이름 (이름이 없을 시 전화번호로 대체됨)
    val phoneNumber: String,    // 전화번호 (이름이 없을 시 빈 값 처리됨)
    val dateString: String,     // 'yyyy-MM-dd HH:mm' 포맷의 가공된 통화 시각
    val durationString: String, // 파일 크기 포맷팅 문자열 (예: "4.2 MB")
    val isIncoming: Boolean     // 수신 전화 여부 (IN: 수신, OUT: 발신)
)

/**
 * 메인
 */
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

/**
 * [MainScreen]
 * 메인 뷰
 * 상태 관리, 템플릿 저장 기능, SAF 폴더 브라우저와의 연동을 처리합니다.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MainScreen() {
    val context = LocalContext.current
    val coroutineScope = rememberCoroutineScope()

    // 설정 및 상태 변수 정의
    val defaultTemplate = "{date}[_{direction}|][_sim{sim_slot}|][_{phone_number}|][_[{contact_name}|{caller_name}|{call_log_name}]|]"
    var currentTemplate by remember { mutableStateOf(defaultTemplate) }
    
    // 컴파일러의 'Assigned value is never read' 경고 방지를 위해 State 객체 직접 조작 방식으로 변경
    val showTemplateDialogState = remember { mutableStateOf(false) }

    var folderUri by remember { mutableStateOf<Uri?>(null) }
    val callLogs = remember { mutableStateListOf<RealCallLogItem>() }
    var isLoading by remember { mutableStateOf(false) }

    // 앱 실행 시 저장된 경로 및 템플릿 자동 로드
    LaunchedEffect(Unit) {
        val sharedPref = context.getSharedPreferences("BCR_PREFS", Context.MODE_PRIVATE)
        
        // 이전에 저장했던 BCR 템플릿 로드 (없으면 기본값 적용)
        val savedTemplate = sharedPref.getString("BCR_TEMPLATE", defaultTemplate) ?: defaultTemplate
        currentTemplate = savedTemplate

        // 이전에 선택했던 폴더 URI가 있다면 자동으로 로딩 시작
        val savedUriStr = sharedPref.getString("FOLDER_URI", null)
        if (savedUriStr != null) {
            val savedUri = savedUriStr.toUri()
            folderUri = savedUri
            isLoading = true
            coroutineScope.launch(Dispatchers.IO) {
                val logs = loadBcrAudioFilesFaster(context, savedUri, savedTemplate)
                withContext(Dispatchers.Main) {
                    callLogs.clear()
                    callLogs.addAll(logs)
                    isLoading = false
                }
            }
        }
    }

    // SAF 기반 폴더 선택용 런처
    val folderPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocumentTree()
    ) { uri: Uri? ->
        if (uri != null) {
            folderUri = uri
            isLoading = true

            // 지속적인 접근 권한(Persistable URI Permission) 획득
            context.contentResolver.takePersistableUriPermission(
                uri,
                Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
            )

            // 선택한 폴더 경로 저장 (KTX edit extension 사용)
            context.getSharedPreferences("BCR_PREFS", Context.MODE_PRIVATE).edit {
                putString("FOLDER_URI", uri.toString())
            }

            // 비동기로 오디오 파일 로드 시작
            coroutineScope.launch(Dispatchers.IO) {
                val logs = loadBcrAudioFilesFaster(context, uri, currentTemplate)
                withContext(Dispatchers.Main) {
                    callLogs.clear()
                    callLogs.addAll(logs)
                    isLoading = false
                }
            }
        }
    }

    // 메인 화면 레이아웃 스캐폴드
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("BCR Enhancer", fontWeight = FontWeight.Bold) },
                actions = {
                    // 설정버튼(톱니, 나중에 재구성예정)
                    IconButton(onClick = { showTemplateDialogState.value = true }) {
                        Icon(Icons.Default.Settings, contentDescription = "템플릿 설정")
                    }
                    // 폴더설정 버튼, 재구성예정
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
                // 로딩 프로그레스 바 표시
                CircularProgressIndicator(modifier = Modifier.align(Alignment.Center))
            } else if (folderUri == null) {
                // 앱 최초 진입 시 폴더 미지정 상태의 안내 화면
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(32.dp),
                    verticalArrangement = Arrangement.Center,
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Text(
                        text = "BCR 오디오 폴더를 지정해 주세요.",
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
                // 일치하는 BCR 오디오 녹음 파일이 없을 때
                Text(
                    text = "선택한 폴더에 일치하는 BCR 녹음 파일이 없습니다.",
                    modifier = Modifier.align(Alignment.Center),
                    color = Color.Gray
                )
            } else {
                // 리스트 구현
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

    // BCR 파일명 템플릿 입력창
    if (showTemplateDialogState.value) {
        var tempInput by remember { mutableStateOf(currentTemplate) }
        AlertDialog(
            onDismissRequest = { showTemplateDialogState.value = false },
            title = { Text("BCR 파일명 템플릿 설정") },
            text = {
                Column {
                    Text(
                        text = "BCR 앱의 [파일명 템플릿] 설정을 그대로 복사해서 입력해 주세요.",
                        fontSize = 14.sp,
                        color = Color.Gray
                    )
                    Spacer(modifier = Modifier.height(12.dp))
                    OutlinedTextField(
                        value = tempInput,
                        onValueChange = { tempInput = it },
                        modifier = Modifier.fillMaxWidth(),
                        label = { Text("파일명 템플릿") },
                        singleLine = false,
                        maxLines = 3
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                    Text(
                        text = "기본값: {date}[_{direction}|][_sim{sim_slot}|][_{phone_number}|][_[{contact_name}|{caller_name}|{call_log_name}]|]",
                        fontSize = 11.sp,
                        color = Color.Gray,
                        lineHeight = 16.sp
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    currentTemplate = tempInput
                    // KTX edit extension 사용
                    context.getSharedPreferences("BCR_PREFS", Context.MODE_PRIVATE).edit {
                        putString("BCR_TEMPLATE", tempInput)
                    }
                    showTemplateDialogState.value = false

                    // 템플릿 변경 후 즉시 데이터를 다시 분석하여 동적 갱신
                    folderUri?.let { uri ->
                        isLoading = true
                        coroutineScope.launch(Dispatchers.IO) {
                            val logs = loadBcrAudioFilesFaster(context, uri, tempInput)
                            withContext(Dispatchers.Main) {
                                callLogs.clear()
                                callLogs.addAll(logs)
                                isLoading = false
                            }
                        }
                    }
                }) {
                    Text("저장")
                }
            },
            dismissButton = {
                TextButton(onClick = { showTemplateDialogState.value = false }) {
                    Text("취소")
                }
            }
        )
    }
}

/**
 * [RealCallLogCard]
 * 목록의 개별 아이템 카드를 렌더링하는 컴포저블 컴포넌트
 * 오디오 재생시간 로딩 : 화면에 표시되는 순간 비동기 스레드로 로딩 (Lazy Loading)
 * 로딩 중 스크롤로 화면 밖으로 나가면 로딩 취소
 */
@Composable
fun RealCallLogCard(item: RealCallLogItem) {
    val context = LocalContext.current
    var audioDuration by remember(item.id) { mutableStateOf<String?>(null) }

    // 화면 노출 시 백그라운드 지연 로딩 수행 (MM:SS 포맷 출력)
    LaunchedEffect(item.id) {
        withContext(Dispatchers.IO) {
            audioDuration = getAudioDuration(context, item.id)
        }
    }

    Card(
        modifier = Modifier.fillMaxWidth(),
        elevation = CardDefaults.cardElevation(defaultElevation = 2.dp)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp)
        ) {
            // 상단 행: 수발신 아이콘, 수신자 이름(미저장시 번호), 통화 날짜시각
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(
                    imageVector = if (item.isIncoming) Icons.AutoMirrored.Filled.CallReceived else Icons.AutoMirrored.Filled.CallMade,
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
            // 하단 행: 좌측 - 전화번호(이름 등록 시에만 표시), 우측 - 파일용량, 재생시간
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 28.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.Bottom
            ) {
                Text(
                    text = item.phoneNumber,
                    fontSize = 14.sp,
                    color = Color.Gray,
                    modifier = Modifier.weight(1f)
                )
                
                // 재생 시간(MM:SS) 데이터가 로드 완료되면 "용량, 00:00" 포맷으로 단일 행 표기
                val displayText = if (audioDuration != null) {
                    "${item.durationString}, $audioDuration"
                } else {
                    item.durationString
                }
                Text(
                    text = displayText,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Medium,
                    color = MaterialTheme.colorScheme.primary
                )
            }
        }
    }
}

/**
 * [getAudioDuration]
 * [MediaMetadataRetriever]를 이용하여 개별 오디오 파일의 재생 시간을 읽어오는 백그라운드 함수
 * (MM:SS) 또는 (HH:MM:SS) 형태로 표기
 */
private fun getAudioDuration(context: Context, uriString: String): String? {
    var retriever: MediaMetadataRetriever? = null
    try {
        retriever = MediaMetadataRetriever()
        retriever.setDataSource(context, uriString.toUri())
        val timeMs = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull()
        if (timeMs != null) {
            val totalSeconds = timeMs / 1000
            val hours = totalSeconds / 3600
            val minutes = (totalSeconds % 3600) / 60
            val seconds = totalSeconds % 60
            return if (hours > 0) {
                String.format(Locale.getDefault(), "%02d:%02d:%02d", hours, minutes, seconds)
            } else {
                String.format(Locale.getDefault(), "%02d:%02d", minutes, seconds)
            }
        }
    } catch (_: Exception) {
        // 미디어 파일 파싱 예외 차단
    } finally {
        try {
            retriever?.release()
        } catch (_: Exception) {
            // 무시
        }
    }
    return null
}

/**
 * [AudioRowData]
 * SAF 쿼리 단계에서 오디오 정렬 및 정규식 매칭 정보를 빠르게 기억해 두기 위한 바인더 모델 클래스
 */
data class AudioRowData(
    val docId: String,
    val lastModified: Long,
    val fileSize: Long,
    val matchResult: MatchResult
)

/**
 * [CompiledTemplate]
 * 동적으로 조립된 파일명 정규식과, 각 데이터 값들의 캡처 순서 인덱스를 기록하는 설정 엔티티입니다.
 */
data class CompiledTemplate(
    val regex: Regex,
    val dateGroupIndex: Int,
    val directionGroupIndex: Int,
    val simGroupIndex: Int,
    val phoneGroupIndex: Int,
    val nameGroupIndex: Int
)

/**
 * [compileBcrTemplate]
 * BCR에서 지원하는 커스텀 파일명 템플릿을 분석하여 실시간 정규식으로 컴파일해주느놈
 */
fun compileBcrTemplate(templateInput: String): CompiledTemplate {
    // 1. 이름 관련 다양한 플레이스홀더를 단일 표준 {name}으로 일치화
    val temp = templateInput
        .replace("[{contact_name}|{caller_name}|{call_log_name}]", "{name}")
        .replace("[{contact_name}|{caller_name}]", "{name}")
        .replace("{contact_name}", "{name}")
        .replace("{caller_name}", "{name}")
        .replace("{call_log_name}", "{name}")

    val variablesOrder = mutableListOf<String>()
    val regexBuilder = StringBuilder("^")
    var i = 0

    // 2. 파일명 템플릿의 문법에 맞춰 정규식 조각 컴파일 및 캡처 그룹 매핑
    while (i < temp.length) {
        val c = temp[i]
        if (c == '[') {
            // [_{direction}|] 와 같은 대괄호로 감싸진 옵셔널 블록 처리
            val closeIdx = temp.indexOf("|]", i)
            if (closeIdx != -1) {
                val blockContent = temp.substring(i + 1, closeIdx)
                regexBuilder.append("(?:")
                parseBlockContent(blockContent, regexBuilder, variablesOrder)
                regexBuilder.append(")?")
                i = closeIdx + 2
            } else {
                regexBuilder.append(Regex.escape(c.toString()))
                i++
            }
        } else if (c == '{') {
            // 필수 지정 변수 ({date} 등) 파싱
            val closeIdx = temp.indexOf('}', i)
            if (closeIdx != -1) {
                val varName = temp.substring(i + 1, closeIdx)
                appendVariableRegex(varName, regexBuilder)
                variablesOrder.add(varName)
                i = closeIdx + 1
            } else {
                regexBuilder.append(Regex.escape(c.toString()))
                i++
            }
        } else {
            // 일반 파일명 내 구분자(주로 _ 언더바) 처리
            if (c == '_') {
                regexBuilder.append("_")
            } else {
                regexBuilder.append(Regex.escape(c.toString()))
            }
            i++
        }
    }
    regexBuilder.append("$")

    val pattern = regexBuilder.toString()
    val regex = Regex(pattern)

    // 각 변수들의 정적 캡처 그룹 인덱스 매핑 생성 (Regex groupValues는 1-based index)
    return CompiledTemplate(
        regex = regex,
        dateGroupIndex = variablesOrder.indexOf("date") + 1,
        directionGroupIndex = variablesOrder.indexOf("direction") + 1,
        simGroupIndex = variablesOrder.indexOf("sim_slot") + 1,
        phoneGroupIndex = variablesOrder.indexOf("phone_number") + 1,
        nameGroupIndex = variablesOrder.indexOf("name") + 1
    )
}

/**
 * [parseBlockContent]
 * 대괄호 `[ ... | ]` 로 감싸진 옵셔널 블록 내부의 변수 파싱용 서브 헬퍼
 */
private fun parseBlockContent(content: String, builder: StringBuilder, variablesOrder: MutableList<String>) {
    var i = 0
    while (i < content.length) {
        val c = content[i]
        if (c == '{') {
            val closeIdx = content.indexOf('}', i)
            if (closeIdx != -1) {
                val varName = content.substring(i + 1, closeIdx)
                appendVariableRegex(varName, builder)
                variablesOrder.add(varName)
                i = closeIdx + 1
            } else {
                builder.append(Regex.escape(c.toString()))
                i++
            }
        } else {
            if (c == '_') {
                builder.append("_")
            } else {
                builder.append(Regex.escape(c.toString()))
            }
            i++
        }
    }
}

/**
 * [appendVariableRegex]
 * 각 템플릿 변수가 실제 매칭되어야 할 상세 정규식 분기 매핑
 */
private fun appendVariableRegex(varName: String, builder: StringBuilder) {
    when (varName) {
        // 날짜/시각 정규식: 밀리초 및 타임존 영역이 없어도 매칭되도록 유연하게 파싱 (?: 추가 옵션 적용)
        "date" -> builder.append("""(\d{8}_\d{6}(?:\.\d{3})?(?:[+-]\d{4})?)""")
        "direction" -> builder.append("""([A-Za-z]+)""")
        "sim_slot" -> builder.append("""(\d+)""")
        "phone_number" -> builder.append("""([^_]+)""")
        "name" -> builder.append("""(.+)""")
        else -> builder.append("""(.+)""")
    }
}

/**
 * [loadBcrAudioFilesFaster]
 * 사용자 커스텀 템플릿 규칙을 기반으로 동적 파싱을 수행하는 배치 쿼리 엔진
 * SAF Cursor 쿼리로 파일명 속성만 빠르게
 */
private fun loadBcrAudioFilesFaster(context: Context, treeUri: Uri, template: String): List<RealCallLogItem> {
    val resultList = mutableListOf<RealCallLogItem>()

    // 정규식 동적 빌드 컴파일러 적용
    val compiled = compileBcrTemplate(template)
    val filenameRegex = compiled.regex

    val inputDateFormat = SimpleDateFormat("yyyyMMdd_HHmmss.SSSZ", Locale.getDefault())
    val outputDateFormat = SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.getDefault())

    // 파일 크기 가시성 포맷팅 헬퍼
    fun formatFileSize(bytes: Long): String {
        if (bytes <= 0) return "0 B"
        val units = arrayOf("B", "KB", "MB", "GB")
        val digitGroups = (log10(bytes.toDouble()) / log10(1024.0)).toInt()
        return String.format(Locale.getDefault(), "%.1f %s", bytes / 1024.0.pow(digitGroups.toDouble()), units[digitGroups])
    }

    try {
        val documentId = DocumentsContract.getTreeDocumentId(treeUri)
        val childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(treeUri, documentId)

        val projection = arrayOf(
            DocumentsContract.Document.COLUMN_DOCUMENT_ID,
            DocumentsContract.Document.COLUMN_DISPLAY_NAME,
            DocumentsContract.Document.COLUMN_MIME_TYPE,
            DocumentsContract.Document.COLUMN_LAST_MODIFIED,
            DocumentsContract.Document.COLUMN_SIZE
        )

        // 지정 폴더 쿼리 실행
        context.contentResolver.query(childrenUri, projection, null, null, null)?.use { cursor ->
            val idIdx = cursor.getColumnIndexOrThrow(DocumentsContract.Document.COLUMN_DOCUMENT_ID)
            val nameIdx = cursor.getColumnIndexOrThrow(DocumentsContract.Document.COLUMN_DISPLAY_NAME)
            val mimeIdx = cursor.getColumnIndexOrThrow(DocumentsContract.Document.COLUMN_MIME_TYPE)
            val modifiedIdx = cursor.getColumnIndexOrThrow(DocumentsContract.Document.COLUMN_LAST_MODIFIED)
            val sizeIdx = cursor.getColumnIndexOrThrow(DocumentsContract.Document.COLUMN_SIZE)

            val tempAudioFiles = mutableListOf<AudioRowData>()

            while (cursor.moveToNext()) {
                val mimeType = cursor.getString(mimeIdx)
                val displayName = cursor.getString(nameIdx) ?: ""

                // 1. 하위 디렉토리 및 메타데이터 .json 파일 필터링 제외
                if (mimeType != DocumentsContract.Document.MIME_TYPE_DIR && !displayName.endsWith(".json")) {

                    // 2. 가변 오디오 파일 포맷 확장자 분리
                    val dotIndex = displayName.lastIndexOf('.')
                    val filenameWithoutExt = if (dotIndex != -1) displayName.take(dotIndex) else displayName

                    // 3. 동적 생성된 Regex로 파일명 일치 검사 및 파싱
                    val matchResult = filenameRegex.matchEntire(filenameWithoutExt)
                    if (matchResult != null) {
                        val docId = cursor.getString(idIdx)
                        val lastModified = cursor.getLong(modifiedIdx)
                        val fileSize = cursor.getLong(sizeIdx)

                        tempAudioFiles.add(AudioRowData(docId, lastModified, fileSize, matchResult))
                    }
                }
            }

            // 기기 최종 수정 시각 기준 내림차순 정렬
            tempAudioFiles.sortByDescending { it.lastModified }

            // 가공 및 모델 리스트 생성 루프
            for (audio in tempAudioFiles) {
                try {
                    val groups = audio.matchResult.groupValues

                    // 인덱스가 유효한 경우 안전하게 값을 파싱하는 헬퍼 함수
                    fun getGroupValueSafe(groupIndex: Int): String {
                        return if (groupIndex > 0 && groupIndex < groups.size) groups[groupIndex] else ""
                    }

                    val datePart = getGroupValueSafe(compiled.dateGroupIndex)
                    val directionPart = getGroupValueSafe(compiled.directionGroupIndex)
                    val phonePart = getGroupValueSafe(compiled.phoneGroupIndex)
                    val namePart = getGroupValueSafe(compiled.nameGroupIndex)

                    // 통화 수발신 방향 구분
                    val isIncoming = directionPart.uppercase() == "IN"

                    // 날짜 가공 및 가용 데이터 변환
                    val parsedDate = if (datePart.isNotEmpty()) {
                        try {
                            inputDateFormat.parse(datePart)
                        } catch (_: Exception) {
                            null
                        }
                    } else null
                    
                    val dateStr = if (parsedDate != null) outputDateFormat.format(parsedDate) else outputDateFormat.format(Date(audio.lastModified))

                    // 연락처 등록 이름 유무 분별
                    // 등록 안돼있으면 전화번호로 대신 표시, 원래 전화번호 자리는 공백
                    val hasName = namePart.isNotEmpty()
                    val extractedName = if (hasName) namePart else phonePart.ifEmpty { "번호 숨김" }
                    val extractedPhone = if (hasName) phonePart.ifEmpty { "번호 숨김" } else ""

                    // 데이터 크기 문자열 변환
                    val sizeStr = formatFileSize(audio.fileSize)

                    // 파일별 고유 식별 Uri 빌드
                    val fileUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, audio.docId)

                    resultList.add(
                        RealCallLogItem(
                            id = fileUri.toString(), // 지연 로딩 로직 연동을 위해 식별자에 풀 파일 Uri 저장
                            name = extractedName,
                            phoneNumber = extractedPhone,
                            dateString = dateStr,
                            durationString = sizeStr,
                            isIncoming = isIncoming
                        )
                    )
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