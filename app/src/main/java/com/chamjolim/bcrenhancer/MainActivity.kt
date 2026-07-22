package com.chamjolim.bcrenhancer

import android.content.Context
import android.content.Intent
import android.media.MediaPlayer
import android.net.Uri
import android.os.Bundle
import android.provider.DocumentsContract
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.FilterList
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Share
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
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.chamjolim.bcrenhancer.components.DeleteConfirmDialog
import com.chamjolim.bcrenhancer.components.FilterDialog
import com.chamjolim.bcrenhancer.components.PlayerPanel
import com.chamjolim.bcrenhancer.components.RealCallLogCard
import com.chamjolim.bcrenhancer.components.SettingsDialog
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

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

@OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)
@Composable
fun MainScreen() {
    val context = LocalContext.current
    val coroutineScope = rememberCoroutineScope()

    val defaultTemplate = "{date}[_{direction}|][_sim{sim_slot}|][_{phone_number}|][_[{contact_name}|{caller_name}|{call_log_name}]|]"
    var currentTemplate by remember { mutableStateOf(defaultTemplate) }
    val showSettingsDialogState = remember { mutableStateOf(false) }

    var folderUri by remember { mutableStateOf<Uri?>(null) }
    val callLogs = remember { mutableStateListOf<RealCallLogItem>() }
    var isLoading by remember { mutableStateOf(false) }

    var favorites by remember { mutableStateOf(setOf<String>()) }

    var filterNameQuery by remember { mutableStateOf("") }
    var filterPhoneQuery by remember { mutableStateOf("") }
    var filterStartDate by remember { mutableStateOf("") }
    var filterEndDate by remember { mutableStateOf("") }
    var filterDirection by remember { mutableStateOf("ALL") }
    var filterOnlyFavorites by remember { mutableStateOf(false) }
    val showFilterDialogState = remember { mutableStateOf(false) }

    val selectedItemIds = remember { mutableStateListOf<String>() }
    val isSelectionMode = selectedItemIds.isNotEmpty()
    var showDeleteConfirmDialog by remember { mutableStateOf(false) }

    var activePlayer by remember { mutableStateOf<MediaPlayer?>(null) }
    var isPlaying by remember { mutableStateOf(false) }
    var currentPosition by remember { mutableStateOf(0) }
    var duration by remember { mutableStateOf(0) }
    var currentSpeed by remember { mutableStateOf(1.0f) }
    var selectedCallLog by remember { mutableStateOf<RealCallLogItem?>(null) }
    var dragOffsetY by remember { mutableStateOf(0f) }

    if (isSelectionMode) {
        BackHandler { selectedItemIds.clear() }
    } else if (selectedCallLog != null) {
        BackHandler {
            selectedCallLog = null
            activePlayer?.release()
            activePlayer = null
            isPlaying = false
        }
    }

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
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    val filteredCallLogs by remember {
        derivedStateOf {
            callLogs.filter { log ->
                if (filterNameQuery.isNotEmpty() && !log.name.contains(filterNameQuery, ignoreCase = true)) return@filter false
                if (filterPhoneQuery.isNotEmpty()) {
                    val actualPhone = log.phoneNumber.ifEmpty { log.name }
                    if (!actualPhone.contains(filterPhoneQuery)) return@filter false
                }
                if (filterOnlyFavorites && !favorites.contains(log.id)) return@filter false
                if (filterDirection != "ALL") {
                    val isIncomingFilter = filterDirection == "IN"
                    if (log.isIncoming != isIncomingFilter) return@filter false
                }
                if (filterStartDate.isNotEmpty() || filterEndDate.isNotEmpty()) {
                    val logDateOnly = log.dateString.substringBefore(" ")
                    if (filterStartDate.isNotEmpty() && logDateOnly < filterStartDate) return@filter false
                    if (filterEndDate.isNotEmpty() && logDateOnly > filterEndDate) return@filter false
                }
                true
            }
        }
    }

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

    LaunchedEffect(Unit) {
        val sharedPref = context.getSharedPreferences("BCR_PREFS", Context.MODE_PRIVATE)
        favorites = sharedPref.getStringSet("FAVORITES", emptySet())?.toSet() ?: emptySet()
        val savedTemplate = sharedPref.getString("BCR_TEMPLATE", defaultTemplate) ?: defaultTemplate
        currentTemplate = savedTemplate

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

    DisposableEffect(Unit) {
        onDispose { activePlayer?.release() }
    }

    fun toggleFavorite(uri: String) {
        val sharedPref = context.getSharedPreferences("BCR_PREFS", Context.MODE_PRIVATE)
        val newFavs = if (favorites.contains(uri)) favorites - uri else favorites + uri
        favorites = newFavs
        sharedPref.edit { putStringSet("FAVORITES", newFavs) }
    }

    fun changeSpeed(speed: Float) {
        currentSpeed = speed
        activePlayer?.let { player ->
            try { player.playbackParams = player.playbackParams.setSpeed(speed) } catch (_: Exception) {}
        }
    }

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
            dragOffsetY = 0f
        } catch (e: Exception) {
            e.printStackTrace()
        }
    }

    val folderPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocumentTree()
    ) { uri: Uri? ->
        if (uri != null) {
            folderUri = uri
            isLoading = true
            context.contentResolver.takePersistableUriPermission(
                uri, Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
            )
            context.getSharedPreferences("BCR_PREFS", Context.MODE_PRIVATE).edit {
                putString("FOLDER_URI", uri.toString())
            }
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

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    if (isSelectionMode) Text("${selectedItemIds.size}개 파일 선택됨", fontWeight = FontWeight.Bold)
                    else Text("BCR Enhancer", fontWeight = FontWeight.Bold)
                },
                actions = {
                    if (isSelectionMode) {
                        IconButton(onClick = { shareSelectedFiles(selectedItemIds.toList()) }) {
                            Icon(Icons.Default.Share, contentDescription = "공유")
                        }
                        IconButton(onClick = { showDeleteConfirmDialog = true }) {
                            Icon(Icons.Default.Delete, contentDescription = "삭제")
                        }
                    } else {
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
        Box(modifier = Modifier.fillMaxSize()) {
            if (isLoading) {
                CircularProgressIndicator(modifier = Modifier.align(Alignment.Center))
            } else if (folderUri == null) {
                Column(
                    modifier = Modifier.fillMaxSize().padding(32.dp),
                    verticalArrangement = Arrangement.Center,
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Text("BCR 오디오 폴더를 지정해 주세요.", textAlign = TextAlign.Center, fontSize = 16.sp, color = Color.Gray)
                    Spacer(modifier = Modifier.height(24.dp))
                    Button(onClick = { folderPickerLauncher.launch(null) }) {
                        Icon(Icons.Default.FolderOpen, contentDescription = null)
                        Spacer(modifier = Modifier.width(8.dp))
                        Text("폴더 선택하기")
                    }
                }
            } else if (filteredCallLogs.isEmpty()) {
                Text("일치하는 녹음 파일이 없습니다.", modifier = Modifier.align(Alignment.Center), color = Color.Gray)
            } else {
                val bottomPaddingValue = if (selectedCallLog != null) 240.dp else innerPadding.calculateBottomPadding() + 16.dp
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(
                        start = 16.dp, top = innerPadding.calculateTopPadding() + 16.dp, end = 16.dp, bottom = bottomPaddingValue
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
                                    if (isSelected) selectedItemIds.remove(log.id) else selectedItemIds.add(log.id)
                                } else {
                                    playAudio(log)
                                }
                            },
                            onLongClick = {
                                if (isSelected) selectedItemIds.remove(log.id) else selectedItemIds.add(log.id)
                            }
                        )
                    }
                }
            }

            selectedCallLog?.let { callLog ->
                PlayerPanel(
                    callLog = callLog,
                    isPlaying = isPlaying,
                    currentPosition = currentPosition,
                    duration = duration,
                    currentSpeed = currentSpeed,
                    isFavorite = favorites.contains(callLog.id),
                    dragOffsetY = dragOffsetY,
                    onDragOffsetYChange = { dragOffsetY = it },
                    onClosePlayer = {
                        selectedCallLog = null
                        activePlayer?.release()
                        activePlayer = null
                        isPlaying = false
                    },
                    onChangeSpeed = { changeSpeed(it) },
                    onToggleFavorite = { toggleFavorite(it) },
                    onSeekTo = {
                        activePlayer?.seekTo(it)
                        currentPosition = it
                    },
                    onTogglePlayPause = {
                        activePlayer?.let { player ->
                            if (player.isPlaying) {
                                player.pause()
                                isPlaying = false
                            } else {
                                player.start()
                                isPlaying = true
                            }
                        }
                    },
                    modifier = Modifier.align(Alignment.BottomCenter)
                )
            }
        }
    }

    if (showSettingsDialogState.value) {
        SettingsDialog(
            currentTemplate = currentTemplate,
            folderUri = folderUri,
            folderPickerLauncher = folderPickerLauncher,
            onDismiss = { showSettingsDialogState.value = false },
            onSave = { newTemplate ->
                currentTemplate = newTemplate
                context.getSharedPreferences("BCR_PREFS", Context.MODE_PRIVATE).edit { putString("BCR_TEMPLATE", newTemplate) }
                showSettingsDialogState.value = false
                folderUri?.let { uri ->
                    isLoading = true
                    coroutineScope.launch(Dispatchers.IO) {
                        val logs = loadBcrAudioFilesFaster(context, uri, newTemplate)
                        withContext(Dispatchers.Main) {
                            callLogs.clear()
                            callLogs.addAll(logs)
                            isLoading = false
                        }
                    }
                }
            }
        )
    }

    if (showFilterDialogState.value) {
        FilterDialog(
            initialName = filterNameQuery,
            initialPhone = filterPhoneQuery,
            initialStart = filterStartDate,
            initialEnd = filterEndDate,
            initialDirection = filterDirection,
            initialFavOnly = filterOnlyFavorites,
            onDismiss = { showFilterDialogState.value = false },
            onApply = { name, phone, start, end, direction, favOnly ->
                filterNameQuery = name
                filterPhoneQuery = phone
                filterStartDate = start
                filterEndDate = end
                filterDirection = direction
                filterOnlyFavorites = favOnly
                showFilterDialogState.value = false
            }
        )
    }

    if (showDeleteConfirmDialog) {
        DeleteConfirmDialog(
            count = selectedItemIds.size,
            onDismiss = { showDeleteConfirmDialog = false },
            onConfirmDelete = {
                showDeleteConfirmDialog = false
                isLoading = true
                coroutineScope.launch(Dispatchers.IO) {
                    selectedItemIds.forEach { uriStr ->
                        try {
                            DocumentsContract.deleteDocument(context.contentResolver, Uri.parse(uriStr))
                        } catch (_: Exception) {}
                    }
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
            }
        )
    }
}