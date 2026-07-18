package com.chamjolim.bcrenhancer

import android.content.Context
import android.content.Intent
import android.media.MediaMetadataRetriever
import android.media.MediaPlayer
import android.net.Uri
import android.os.Bundle
import android.provider.DocumentsContract
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.CallMade
import androidx.compose.material.icons.automirrored.filled.CallReceived
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.FavoriteBorder
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.FastRewind
import androidx.compose.material.icons.filled.Replay10
import androidx.compose.material.icons.filled.Forward10
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.FilterList
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.edit
import androidx.core.net.toUri
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.*
import kotlin.math.log10
import kotlin.math.pow
import kotlin.math.roundToInt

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
@OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)
@Composable
fun MainScreen() {
    val context = LocalContext.current
    val coroutineScope = rememberCoroutineScope()

    // 설정 및 상태 변수 정의
    val defaultTemplate = "{date}[_{direction}|][_sim{sim_slot}|][_{phone_number}|][_[{contact_name}|{caller_name}|{call_log_name}]|]"
    var currentTemplate by remember { mutableStateOf(defaultTemplate) }
    
    // 컴파일러의 'Assigned value is never read' 경고 방지를 위해 State 객체 직접 조작 방식으로 변경
    val showSettingsDialogState = remember { mutableStateOf(false) }

    var folderUri by remember { mutableStateOf<Uri?>(null) }
    val callLogs = remember { mutableStateListOf<RealCallLogItem>() }
    var isLoading by remember { mutableStateOf(false) }

    // 즐겨찾기(하트) 데이터 목록 상태
    var favorites by remember { mutableStateOf(setOf<String>()) }

    // 검색 필터 상태 정의
    var filterNameQuery by remember { mutableStateOf("") }
    var filterPhoneQuery by remember { mutableStateOf("") }
    var filterStartDate by remember { mutableStateOf("") }
    var filterEndDate by remember { mutableStateOf("") }
    var filterDirection by remember { mutableStateOf("ALL") }
    var filterOnlyFavorites by remember { mutableStateOf(false) }
    val showFilterDialogState = remember { mutableStateOf(false) }

    // 다중 선택 모드 관련 상태 정의
    val selectedItemIds = remember { mutableStateListOf<String>() }
    val isSelectionMode = selectedItemIds.isNotEmpty()
    var showDeleteConfirmDialog by remember { mutableStateOf(false) }

    // 오디오 재생기 관련 상태 정의
    var activePlayer by remember { mutableStateOf<MediaPlayer?>(null) }
    var isPlaying by remember { mutableStateOf(false) }
    var currentPosition by remember { mutableStateOf(0) }
    var duration by remember { mutableStateOf(0) }
    var currentSpeed by remember { mutableStateOf(1.0f) }
    var selectedCallLog by remember { mutableStateOf<RealCallLogItem?>(null) }

    // 드래그 중 임시 상태 정의
    var isDragging by remember { mutableStateOf(false) }
    var dragPosition by remember { mutableStateOf(0f) }

    // 쓸어내려 닫기(Swipe-to-Dismiss) 오프셋 상태 정의
    var dragOffsetY by remember { mutableStateOf(0f) }

    // 뒤로가기 동작 분기 처리
    if (isSelectionMode) {
        // 1순위: 선택 모드일 때 뒤로가기 시 선택 해제
        BackHandler {
            selectedItemIds.clear()
        }
    } else if (selectedCallLog != null) {
        // 2순위: 하단 재생 패널이 열려있을 때 뒤로가기 시 패널 닫기
        BackHandler {
            selectedCallLog = null
            activePlayer?.release()
            activePlayer = null
            isPlaying = false
        }
    }

    // 라이프사이클 이벤트 감지: 홈 버튼 등으로 앱 이탈 시 플레이어 일시정지 처리
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_PAUSE) {
                activePlayer?.let { player ->
                    if (player.isPlaying) {
                        player.pause()
                        isPlaying = false
                    }
                }
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
        }
    }

    // 실시간 인메모리 필터링 알고리즘 (초고속 연산)
    val filteredCallLogs by remember {
        derivedStateOf {
            callLogs.filter { log ->
                // 1. 이름 검색 필터링 (대소문자 무시 부분 일치)
                if (filterNameQuery.isNotEmpty() && !log.name.contains(filterNameQuery, ignoreCase = true)) {
                    return@filter false
                }
                // 2. 전화번호 검색 필터링 (이름 없는 사용자의 경우 이름 칸에 들어간 전화번호도 검색 대상에 포함)
                if (filterPhoneQuery.isNotEmpty()) {
                    val actualPhone = log.phoneNumber.ifEmpty { log.name }
                    if (!actualPhone.contains(filterPhoneQuery)) {
                        return@filter false
                    }
                }
                // 3. 즐겨찾기(하트) 항목만 검색 필터링
                if (filterOnlyFavorites && !favorites.contains(log.id)) {
                    return@filter false
                }
                // 4. 수신/발신 방향 검색 필터링
                if (filterDirection != "ALL") {
                    val isIncomingFilter = filterDirection == "IN"
                    if (log.isIncoming != isIncomingFilter) {
                        return@filter false
                    }
                }
                // 5. 날짜 검색 필터링 (log.dateString은 "yyyy-MM-dd HH:mm" 형태이므로 yyyy-MM-dd 기준으로 필터링)
                if (filterStartDate.isNotEmpty() || filterEndDate.isNotEmpty()) {
                    val logDateOnly = log.dateString.substringBefore(" ") // "yyyy-MM-dd"
                    
                    if (filterStartDate.isNotEmpty() && logDateOnly < filterStartDate) {
                        return@filter false
                    }
                    if (filterEndDate.isNotEmpty() && logDateOnly > filterEndDate) {
                        return@filter false
                    }
                }
                true
            }
        }
    }

    // 파일 공유 로직 수행 함수
    fun shareSelectedFiles(urisToShare: List<String>) {
        if (urisToShare.isEmpty()) return
        val uris = ArrayList(urisToShare.map { Uri.parse(it) })
        val intent = if (uris.size == 1) {
            Intent(Intent.ACTION_SEND).apply {
                type = "audio/*"
                putExtra(Intent.EXTRA_STREAM, uris[0])
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
        } else {
            Intent(Intent.ACTION_SEND_MULTIPLE).apply {
                type = "audio/*"
                putParcelableArrayListExtra(Intent.EXTRA_STREAM, uris)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
        }
        context.startActivity(Intent.createChooser(intent, "녹음 파일 공유"))
    }

    // 앱 실행 시 저장된 경로 및 템플릿, 즐겨찾기 자동 로드
    LaunchedEffect(Unit) {
        val sharedPref = context.getSharedPreferences("BCR_PREFS", Context.MODE_PRIVATE)
        
        // 즐겨찾기 로드
        favorites = sharedPref.getStringSet("FAVORITES", emptySet())?.toSet() ?: emptySet()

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

    // 재생 중 실시간 위치 추적용 코루틴 루프
    LaunchedEffect(isPlaying) {
        if (isPlaying) {
            while (true) {
                activePlayer?.let { player ->
                    if (player.isPlaying) {
                        currentPosition = player.currentPosition
                    }
                }
                delay(200)
            }
        }
    }

    // 화면이 소멸할 때 미디어 플레이어 안전 릴리즈
    DisposableEffect(Unit) {
        onDispose {
            activePlayer?.release()
        }
    }

    // 즐겨찾기 등록/해제 토글 유틸
    fun toggleFavorite(uri: String) {
        val sharedPref = context.getSharedPreferences("BCR_PREFS", Context.MODE_PRIVATE)
        val newFavs = if (favorites.contains(uri)) {
            favorites - uri
        } else {
            favorites + uri
        }
        favorites = newFavs
        sharedPref.edit {
            putStringSet("FAVORITES", newFavs)
        }
    }

    // 재생 속도 변경 실시간 동적 대입
    fun changeSpeed(speed: Float) {
        currentSpeed = speed
        activePlayer?.let { player ->
            try {
                player.playbackParams = player.playbackParams.setSpeed(speed)
            } catch (_: Exception) {
                // 특정 구형 기기 등 속도 파라미터 적용 오류 대응
            }
        }
    }

    // 새 녹음 파일 재생 실행기
    fun playAudio(item: RealCallLogItem) {
        activePlayer?.release()
        try {
            val player = MediaPlayer().apply {
                setDataSource(context, item.id.toUri())
                prepare()
                playbackParams = playbackParams.setSpeed(currentSpeed)
                start()
            }
            player.setOnCompletionListener {
                isPlaying = false
                currentPosition = 0
            }
            activePlayer = player
            isPlaying = true
            duration = player.duration
            currentPosition = 0
            selectedCallLog = item
            dragOffsetY = 0f // 오프셋 초기화
        } catch (e: Exception) {
            e.printStackTrace()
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
                title = {
                    if (isSelectionMode) {
                        Text("${selectedItemIds.size}개 파일 선택됨", fontWeight = FontWeight.Bold)
                    } else {
                        Text("BCR Enhancer", fontWeight = FontWeight.Bold)
                    }
                },
                actions = {
                    if (isSelectionMode) {
                        // 선택 모드 시: 공유 및 삭제 버튼 표시
                        IconButton(onClick = { shareSelectedFiles(selectedItemIds.toList()) }) {
                            Icon(Icons.Default.Share, contentDescription = "공유")
                        }
                        IconButton(onClick = { showDeleteConfirmDialog = true }) {
                            Icon(Icons.Default.Delete, contentDescription = "삭제")
                        }
                    } else {
                        // 일반 모드 시: 검색 필터 및 설정 버튼 표시
                        IconButton(onClick = { showFilterDialogState.value = true }) {
                            Icon(Icons.Default.FilterList, contentDescription = "검색 필터")
                        }
                        IconButton(onClick = { showSettingsDialogState.value = true }) {
                            Icon(Icons.Default.Settings, contentDescription = "설정")
                        }
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.primaryContainer,
                    titleContentColor = MaterialTheme.colorScheme.onPrimaryContainer
                )
            )
        }
    ) { innerPadding ->
        // 내비바 갭 해결을 위해 Parent Box가 전체 화면을 차지하도록 구조 설정
        Box(
            modifier = Modifier.fillMaxSize()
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
            } else if (filteredCallLogs.isEmpty()) {
                // 검색된 녹음 파일이 없을 때
                Text(
                    text = "일치하는 녹음 파일이 없습니다.",
                    modifier = Modifier.align(Alignment.Center),
                    color = Color.Gray
                )
            } else {
                // 플레이어가 열릴 시 가려짐 방지를 위해 contentPadding 자동 확장 처리
                val bottomPaddingValue = if (selectedCallLog != null) 240.dp else innerPadding.calculateBottomPadding() + 16.dp
                
                // 리스트 구현 (내비바 갭이 발생하지 않도록 innerPadding을 LazyColumn 단독으로 바인딩)
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(
                        start = 16.dp, 
                        top = innerPadding.calculateTopPadding() + 16.dp, 
                        end = 16.dp, 
                        bottom = bottomPaddingValue
                    ),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    items(filteredCallLogs) { log ->
                        val isSelected = selectedItemIds.contains(log.id)
                        RealCallLogCard(
                            item = log,
                            isFavorite = favorites.contains(log.id),
                            isSelected = isSelected,
                            onClick = {
                                if (isSelectionMode) {
                                    // 선택 모드일 시 토글 처리 (0개가 될 시 자동 탈출)
                                    if (isSelected) {
                                        selectedItemIds.remove(log.id)
                                    } else {
                                        selectedItemIds.add(log.id)
                                    }
                                } else {
                                    // 일반 모드일 시 오디오 재생
                                    playAudio(log)
                                }
                            },
                            onLongClick = {
                                // 꾹 누를 시 선택 모드 진입 및 해당 파일 선택 토글
                                if (isSelected) {
                                    selectedItemIds.remove(log.id)
                                } else {
                                    selectedItemIds.add(log.id)
                                }
                            }
                        )
                    }
                }
            }

            // 하단 뮤직 플레이어 UI (사진 1 & 2 통합 완성)
            selectedCallLog?.let { callLog ->
                Surface(
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .fillMaxWidth()
                        .offset { IntOffset(0, dragOffsetY.roundToInt()) } // 쓸어내릴 때 동적으로 Y축 이동 오프셋 대입
                        .wrapContentHeight(),
                    shape = RoundedCornerShape(topStart = 16.dp, topEnd = 16.dp),
                    tonalElevation = 8.dp,
                    shadowElevation = 16.dp,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.onSurface.copy(alpha = 0.08f))
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .navigationBarsPadding() // 내비게이션 바 안전 패딩 적용 (배경은 뒤쪽으로 확장되고 컨텐츠만 이동)
                            .padding(bottom = 16.dp, start = 16.dp, end = 16.dp)
                    ) {
                        // 1. 쓸어내리기 제스처 인식을 위한 가로 바 및 정보 묶음 영역
                        // (패널의 맨 위부터 재생바 바로 윗부분까지 터치하고 쓸어내리면 닫히도록 바인딩)
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .pointerInput(Unit) {
                                    detectDragGestures(
                                        onDragStart = { dragOffsetY = 0f },
                                        onDragEnd = {
                                            if (dragOffsetY > 150f) { // 150픽셀 이상 쓸어내렸을 경우 플레이어 닫기
                                                selectedCallLog = null
                                                activePlayer?.release()
                                                activePlayer = null
                                                isPlaying = false
                                            }
                                            dragOffsetY = 0f
                                        },
                                        onDragCancel = {
                                            dragOffsetY = 0f
                                        },
                                        onDrag = { change, dragAmount ->
                                            change.consume()
                                            // 아래 방향으로만 드래그 오프셋 허용
                                            dragOffsetY = (dragOffsetY + dragAmount.y).coerceAtLeast(0f)
                                        }
                                    )
                                }
                        ) {
                            // (1) 사진 2에 따른 최상단 터치 유도용 작은 가로바 아이콘
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = 12.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Box(
                                    modifier = Modifier
                                        .width(36.dp)
                                        .height(4.dp)
                                        .background(Color.Gray.copy(alpha = 0.4f), shape = RoundedCornerShape(2.dp))
                                )
                            }

                            // (2) 이름, 전화번호 및 최상단 컨트롤 박스 (배속, 하트)
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(bottom = 8.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = callLog.name,
                                        fontSize = 20.sp,
                                        fontWeight = FontWeight.Bold
                                    )
                                    if (callLog.phoneNumber.isNotEmpty()) {
                                        Text(
                                            text = callLog.phoneNumber,
                                            fontSize = 14.sp,
                                            color = Color.Gray
                                        )
                                    }
                                }

                                Row(
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    // 재생 배속 설정 버튼 (클릭 시 위쪽으로 팝업 배치되도록 드롭다운 구성)
                                    var showSpeedMenu by remember { mutableStateOf(false) }
                                    Box {
                                        Surface(
                                            onClick = { showSpeedMenu = true },
                                            shape = RoundedCornerShape(8.dp),
                                            border = BorderStroke(1.dp, Color.Gray),
                                            color = Color.Transparent
                                        ) {
                                            Text(
                                                text = "${currentSpeed}x",
                                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                                                fontSize = 14.sp,
                                                fontWeight = FontWeight.Medium
                                            )
                                        }
                                        DropdownMenu(
                                            expanded = showSpeedMenu,
                                            onDismissRequest = { showSpeedMenu = false }
                                        ) {
                                            listOf(0.75f, 1.0f, 1.25f, 1.5f, 2.0f).forEach { speed ->
                                                DropdownMenuItem(
                                                    text = { Text("${speed}x") },
                                                    onClick = {
                                                        changeSpeed(speed)
                                                        showSpeedMenu = false
                                                    }
                                                )
                                            }
                                        }
                                    }

                                    Spacer(modifier = Modifier.width(12.dp))

                                    // 하트(즐겨찾기) 토글 버튼
                                    val isFav = favorites.contains(callLog.id)
                                    IconButton(onClick = { toggleFavorite(callLog.id) }) {
                                        Icon(
                                            imageVector = if (isFav) Icons.Default.Favorite else Icons.Default.FavoriteBorder,
                                            contentDescription = "즐겨찾기",
                                            tint = if (isFav) Color(0xFFE53935) else Color.Gray,
                                            modifier = Modifier.size(28.dp)
                                        )
                                    }
                                }
                            }
                        }

                        // 2. 오디오 플레이어 진행 표시 바 및 시간 라벨
                        val currentMs = if (isDragging) dragPosition.toInt() else currentPosition
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 4.dp),
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(
                                text = formatTime(currentMs),
                                fontSize = 12.sp,
                                color = Color.Gray
                            )
                            Text(
                                text = formatTime(duration),
                                fontSize = 12.sp,
                                color = Color.Gray
                            )
                        }

                        Slider(
                            value = if (isDragging) dragPosition else currentPosition.coerceIn(0, duration).toFloat(),
                            onValueChange = { newValue ->
                                isDragging = true
                                dragPosition = newValue
                            },
                            onValueChangeFinished = {
                                isDragging = false
                                activePlayer?.seekTo(dragPosition.toInt())
                                currentPosition = dragPosition.toInt()
                            },
                            valueRange = 0f..maxOf(1f, duration.toFloat()),
                            modifier = Modifier.fillMaxWidth()
                        )

                        Spacer(modifier = Modifier.height(8.dp))

                        // 3. 최하단 플레이어 조작 컨트롤러 박스
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceEvenly,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            // (1) 파일 시작 부분 이동
                            IconButton(onClick = {
                                activePlayer?.seekTo(0)
                                currentPosition = 0
                            }) {
                                Icon(
                                    imageVector = Icons.Default.FastRewind,
                                    contentDescription = "처음으로",
                                    modifier = Modifier.size(28.dp)
                                )
                            }

                            // (2) 10초 뒤로 이동
                            IconButton(onClick = {
                                val target = maxOf(0, currentPosition - 10000)
                                activePlayer?.seekTo(target)
                                currentPosition = target
                            }) {
                                Icon(
                                    imageVector = Icons.Default.Replay10,
                                    contentDescription = "10초 뒤로",
                                    modifier = Modifier.size(28.dp)
                                )
                            }

                            // (3) 일시정지 / 재생 버튼
                            IconButton(onClick = {
                                activePlayer?.let { player ->
                                    if (player.isPlaying) {
                                        player.pause()
                                        isPlaying = false
                                    } else {
                                        player.start()
                                        isPlaying = true
                                    }
                                }
                            }) {
                                Icon(
                                    imageVector = if (isPlaying) Icons.Default.Pause else Icons.Default.PlayArrow,
                                    contentDescription = "재생 일시정지",
                                    modifier = Modifier.size(36.dp),
                                    tint = MaterialTheme.colorScheme.primary
                                )
                            }

                            // (4) 10초 앞으로 이동
                            IconButton(onClick = {
                                val target = minOf(duration, currentPosition + 10000)
                                activePlayer?.seekTo(target)
                                currentPosition = target
                            }) {
                                Icon(
                                    imageVector = Icons.Default.Forward10,
                                    contentDescription = "10초 앞으로",
                                    modifier = Modifier.size(28.dp)
                                )
                            }

                            // (5) Gemini 버튼 (4포인트 그라데이션 별표 스파클 렌더링)
                            IconButton(onClick = { /* 추후 Gemini 연동 예정 */ }) {
                                Canvas(modifier = Modifier.size(28.dp)) {
                                    val cx = size.width / 2f
                                    val cy = size.height / 2f
                                    val w = size.width
                                    val h = size.height
                                    
                                    val path = Path().apply {
                                        moveTo(cx, 0f)
                                        quadraticTo(cx, cy, w, cy)
                                        quadraticTo(cx, cy, cx, h)
                                        quadraticTo(cx, cy, 0f, cy)
                                        quadraticTo(cx, cy, cx, 0f)
                                        close()
                                    }
                                    drawPath(
                                        path = path,
                                        brush = androidx.compose.ui.graphics.Brush.linearGradient(
                                            colors = listOf(
                                                Color(0xFF9C27B0), // 보라
                                                Color(0xFFE91E63), // 핑크
                                                Color(0xFFFF9800)  // 오렌지
                                            )
                                        )
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    // 통합 설정 관리용 모달 창
    if (showSettingsDialogState.value) {
        var tempInput by remember { mutableStateOf(currentTemplate) }
        val readablePath = folderUri?.lastPathSegment?.substringAfterLast(":") ?: "지정되지 않음"

        AlertDialog(
            onDismissRequest = { showSettingsDialogState.value = false },
            title = { Text("BCR Enhancer 설정", fontWeight = FontWeight.Bold) },
            text = {
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(16.dp)
                ) {
                    // (1) 저장 폴더 관리 섹션
                    Column(modifier = Modifier.fillMaxWidth()) {
                        Text(
                            text = "녹음 파일 저장 폴더",
                            fontSize = 14.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Spacer(modifier = Modifier.height(4.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = readablePath,
                                fontSize = 14.sp,
                                color = Color.Gray,
                                modifier = Modifier.weight(1f)
                            )
                            Button(
                                onClick = { 
                                    folderPickerLauncher.launch(null)
                                },
                                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
                                shape = RoundedCornerShape(8.dp)
                            ) {
                                Text("폴더 변경", fontSize = 12.sp)
                            }
                        }
                    }

                    // 안전하고 호환성 높은 경계선 구분선
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(1.dp)
                            .background(Color.LightGray.copy(alpha = 0.5f))
                    )

                    // (2) 파일명 템플릿 커스텀 섹션
                    Column(modifier = Modifier.fillMaxWidth()) {
                        Text(
                            text = "파일명 템플릿 설정",
                            fontSize = 14.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(
                            text = "BCR 앱의 [파일명 템플릿] 설정을 그대로 복사해서 입력해 주세요.",
                            fontSize = 12.sp,
                            color = Color.Gray
                        )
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
                            fontSize = 11.sp,
                            color = Color.Gray,
                            lineHeight = 16.sp
                        )
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    currentTemplate = tempInput
                    // KTX edit extension 사용
                    context.getSharedPreferences("BCR_PREFS", Context.MODE_PRIVATE).edit {
                        putString("BCR_TEMPLATE", tempInput)
                    }
                    showSettingsDialogState.value = false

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
                TextButton(onClick = { showSettingsDialogState.value = false }) {
                    Text("취소")
                }
            }
        )
    }

    // 다목적 검색 필터 모달 창
    if (showFilterDialogState.value) {
        var tempName by remember { mutableStateOf(filterNameQuery) }
        var tempPhone by remember { mutableStateOf(filterPhoneQuery) }
        var tempStart by remember { mutableStateOf(filterStartDate) }
        var tempEnd by remember { mutableStateOf(filterEndDate) }
        var tempDirection by remember { mutableStateOf(filterDirection) }
        var tempFavOnly by remember { mutableStateOf(filterOnlyFavorites) }

        AlertDialog(
            onDismissRequest = { showFilterDialogState.value = false },
            title = { Text("녹음 파일 검색 필터", fontWeight = FontWeight.Bold) },
            text = {
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    // 1. 이름 검색 필드
                    OutlinedTextField(
                        value = tempName,
                        onValueChange = { tempName = it },
                        label = { Text("이름으로 검색") },
                        modifier = Modifier.fillMaxWidth(),
                        singleLine = true
                    )

                    // 2. 전화번호 검색 필드
                    OutlinedTextField(
                        value = tempPhone,
                        onValueChange = { tempPhone = it },
                        label = { Text("전화번호로 검색") },
                        modifier = Modifier.fillMaxWidth(),
                        singleLine = true
                    )

                    // 3. 날짜 범위 검색 필드 (yyyy-MM-dd)
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        OutlinedTextField(
                            value = tempStart,
                            onValueChange = { tempStart = it },
                            label = { Text("시작일 (YYYY-MM-DD)") },
                            modifier = Modifier.weight(1f),
                            singleLine = true
                        )
                        OutlinedTextField(
                            value = tempEnd,
                            onValueChange = { tempEnd = it },
                            label = { Text("종료일 (YYYY-MM-DD)") },
                            modifier = Modifier.weight(1f),
                            singleLine = true
                        )
                    }

                    // 4. 수신/발신 방향 선택 버튼 그룹 (M3 스타일)
                    Column {
                        Text(
                            text = "통화 구분",
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Medium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Spacer(modifier = Modifier.height(4.dp))
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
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

                    // 5. 즐겨찾기 스위치 섹션
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("즐겨찾기(하트) 항목만 검색", fontSize = 14.sp, fontWeight = FontWeight.Medium)
                        Switch(
                            checked = tempFavOnly,
                            onCheckedChange = { tempFavOnly = it }
                        )
                    }
                }
            },
            confirmButton = {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    // 왼쪽의 필터 초기화 버튼
                    TextButton(
                        onClick = {
                            tempName = ""
                            tempPhone = ""
                            tempStart = ""
                            tempEnd = ""
                            tempDirection = "ALL"
                            tempFavOnly = false
                        }
                    ) {
                        Text("필터 초기화", color = MaterialTheme.colorScheme.error)
                    }

                    Row {
                        TextButton(onClick = { showFilterDialogState.value = false }) {
                            Text("취소")
                        }
                        Spacer(modifier = Modifier.width(4.dp))
                        Button(onClick = {
                            filterNameQuery = tempName
                            filterPhoneQuery = tempPhone
                            filterStartDate = tempStart
                            filterEndDate = tempEnd
                            filterDirection = tempDirection
                            filterOnlyFavorites = tempFavOnly
                            showFilterDialogState.value = false
                        }) {
                            Text("적용")
                        }
                    }
                }
            }
        )
    }

    // 영구 삭제 재컨펌 팝업
    if (showDeleteConfirmDialog) {
        AlertDialog(
            onDismissRequest = { showDeleteConfirmDialog = false },
            title = { Text("녹음 파일 영구 삭제", fontWeight = FontWeight.Bold) },
            text = { Text("선택한 ${selectedItemIds.size}개의 녹음 파일을 영구적으로 삭제하시겠습니까? 삭제 후에는 복구할 수 없습니다.") },
            confirmButton = {
                Button(
                    onClick = {
                        showDeleteConfirmDialog = false
                        isLoading = true
                        coroutineScope.launch(Dispatchers.IO) {
                            selectedItemIds.forEach { uriStr ->
                                try {
                                    DocumentsContract.deleteDocument(context.contentResolver, Uri.parse(uriStr))
                                } catch (_: Exception) {
                                    // 무시
                                }
                            }
                            // 파일 리스트 즉시 리로드 및 선택 해제
                            folderUri?.let { uri ->
                                val logs = loadBcrAudioFilesFaster(context, uri, currentTemplate)
                                withContext(Dispatchers.Main) {
                                    callLogs.clear()
                                    callLogs.addAll(logs)
                                    selectedItemIds.clear()
                                    isLoading = false
                                }
                            }
                        }
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error)
                ) {
                    Text("삭제")
                }
            },
            dismissButton = {
                TextButton(onClick = { showDeleteConfirmDialog = false }) {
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
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun RealCallLogCard(
    item: RealCallLogItem,
    isFavorite: Boolean,
    isSelected: Boolean = false,
    onClick: () -> Unit,
    onLongClick: () -> Unit = {}
) {
    val context = LocalContext.current
    var audioDuration by remember(item.id) { mutableStateOf<String?>(null) }

    // 화면 노출 시 백그라운드 지연 로딩 수행 (MM:SS 포맷 출력)
    LaunchedEffect(item.id) {
        withContext(Dispatchers.IO) {
            audioDuration = getAudioDuration(context, item.id)
        }
    }

    Box(modifier = Modifier.fillMaxWidth()) {
        Card(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(12.dp))
                .combinedClickable(
                    onClick = onClick,
                    onLongClick = onLongClick
                ),
            colors = if (isSelected) {
                CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer)
            } else {
                CardDefaults.cardColors()
            },
            border = if (isSelected) {
                BorderStroke(2.dp, MaterialTheme.colorScheme.primary)
            } else {
                null
            },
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
                // 하단 행: 좌측 - 즐겨찾기 하트 아이콘(있을 시) 및 전화번호, 우측 - 파일용량, 재생시간
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        modifier = Modifier.weight(1f),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        // 수발신 아이콘과 정확히 가로 세로 정렬(20dp)을 맞추어 아래에 하트 아이콘 표시
                        if (isFavorite) {
                            Icon(
                                imageVector = Icons.Default.Favorite,
                                contentDescription = "즐겨찾기",
                                tint = Color(0xFFE53935),
                                modifier = Modifier.size(20.dp)
                            )
                        } else {
                            Spacer(modifier = Modifier.size(20.dp))
                        }
                        
                        Spacer(modifier = Modifier.width(8.dp))
                        
                        Text(
                            text = item.phoneNumber,
                            fontSize = 14.sp,
                            color = Color.Gray
                        )
                    }
                    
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
 * [formatTime]
 * Milliseconds to MM:SS string
 */
private fun formatTime(ms: Int): String {
    val totalSeconds = ms / 1000
    val minutes = totalSeconds / 60
    val seconds = totalSeconds % 60
    return String.format(Locale.getDefault(), "%d:%02d", minutes, seconds)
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