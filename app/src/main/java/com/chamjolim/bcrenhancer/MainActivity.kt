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
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.FilterList
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.*
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.edit
import androidx.core.net.toUri
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.chamjolim.bcrenhancer.ai.AiPreferencesStore
import com.chamjolim.bcrenhancer.ai.GeminiService
import com.chamjolim.bcrenhancer.ai.TranscriptCacheStore
import com.chamjolim.bcrenhancer.components.AiTranscriptScreen
import com.chamjolim.bcrenhancer.components.DeleteConfirmDialog
import com.chamjolim.bcrenhancer.components.FilterDialog
import com.chamjolim.bcrenhancer.components.PlayerPanel
import com.chamjolim.bcrenhancer.components.RealCallLogCard
import com.chamjolim.bcrenhancer.components.SettingsScreen
import com.chamjolim.bcrenhancer.ui.theme.AppThemeMode
import com.chamjolim.bcrenhancer.ui.theme.BCREnhancerTheme
import com.chamjolim.bcrenhancer.ui.theme.bcrTopAppBarColors
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class MainActivity : ComponentActivity() {

    override fun attachBaseContext(newBase: Context) {
        super.attachBaseContext(LocaleHelper.wrapContext(newBase))
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            val prefs = remember { getSharedPreferences("BCR_PREFS", MODE_PRIVATE) }
            var themeMode by remember {
                mutableStateOf(AppThemeMode.fromPref(prefs.getString("THEME_MODE", null)))
            }
            val currentLanguage = remember { LocaleHelper.getSavedLanguage(this) }

            BCREnhancerTheme(themeMode = themeMode) {
                Surface(
                    modifier = Modifier.fillMaxSize(),
                    color = MaterialTheme.colorScheme.background
                ) {
                    MainScreen(
                        currentLanguage = currentLanguage,
                        onLanguageChange = { newLang ->
                            if (newLang != currentLanguage) {
                                LocaleHelper.saveLanguage(this, newLang)
                                recreate()
                            }
                        },
                        themeMode = themeMode,
                        onThemeModeChange = { newMode ->
                            themeMode = newMode
                            prefs.edit { putString("THEME_MODE", newMode.prefValue) }
                        }
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MainScreen(
    currentLanguage: AppLanguage,
    onLanguageChange: (AppLanguage) -> Unit,
    themeMode: AppThemeMode,
    onThemeModeChange: (AppThemeMode) -> Unit
) {
    val context = LocalContext.current
    val coroutineScope = rememberCoroutineScope()

    val defaultTemplate = "{date}[_{direction}|][_sim{sim_slot}|][_{phone_number}|][_[{contact_name}|{caller_name}|{call_log_name}]|]"
    var currentTemplate by remember {
        mutableStateOf(
            context.getSharedPreferences("BCR_PREFS", Context.MODE_PRIVATE)
                .getString("BCR_TEMPLATE", defaultTemplate) ?: defaultTemplate
        )
    }
    var showSettingsScreen by rememberSaveable { mutableStateOf(false) }

    var folderUri by remember { mutableStateOf<Uri?>(null) }
    val callLogs = remember { mutableStateListOf<RealCallLogItem>() }
    var isLoading by remember { mutableStateOf(false) }
    var isRefreshing by remember { mutableStateOf(false) }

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
    var currentPosition by remember { mutableIntStateOf(0) }
    var duration by remember { mutableIntStateOf(0) }
    var currentSpeed by remember { mutableFloatStateOf(1.0f) }
    var selectedCallLog by remember { mutableStateOf<RealCallLogItem?>(null) }
    var dragOffsetY by remember { mutableFloatStateOf(0f) }

    var showAiTranscript by remember { mutableStateOf(false) }
    var hasCachedTranscript by remember { mutableStateOf(false) }
    var aiConfigVersion by remember { mutableIntStateOf(0) }

    fun reloadFolder(uri: Uri, template: String, pullToRefresh: Boolean) {
        if (pullToRefresh) {
            isRefreshing = true
        } else {
            isLoading = true
        }
        coroutineScope.launch(Dispatchers.IO) {
            val logs = loadBcrAudioFilesFaster(context, uri, template)
            withContext(Dispatchers.Main) {
                callLogs.clear()
                callLogs.addAll(logs)
                isLoading = false
                isRefreshing = false
            }
        }
    }

    LaunchedEffect(selectedCallLog?.id) {
        val id = selectedCallLog?.id
        hasCachedTranscript = id != null && withContext(Dispatchers.IO) {
            TranscriptCacheStore.hasTranscript(context, id)
        }
    }

    if (!showSettingsScreen && !showAiTranscript) {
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
        val uris = ArrayList(urisToShare.map { it.toUri() })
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
        context.startActivity(
            Intent.createChooser(intent, context.getString(R.string.main_share_chooser_title))
        )
    }

    LaunchedEffect(Unit) {
        coroutineScope.launch(Dispatchers.IO) {
            GeminiService.cleanupPendingRemoteFiles(context)
        }

        val sharedPref = context.getSharedPreferences("BCR_PREFS", Context.MODE_PRIVATE)
        favorites = sharedPref.getStringSet("FAVORITES", emptySet())?.toSet() ?: emptySet()
        val savedTemplate = sharedPref.getString("BCR_TEMPLATE", defaultTemplate) ?: defaultTemplate
        currentTemplate = savedTemplate

        val savedUriStr = sharedPref.getString("FOLDER_URI", null)
        if (savedUriStr != null) {
            val savedUri = savedUriStr.toUri()
            folderUri = savedUri
            reloadFolder(savedUri, savedTemplate, pullToRefresh = false)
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
            try {
                val wasPlaying = player.isPlaying
                // 일시정지 중에는 setSpeed 호출 시 일부 기기에서 자동 재생되는 현상을 막기 위해
                // 재생 중인 경우에만 즉시 반영하고, 일시정지 상태에서는 재개 시점에 배속을 적용합니다.
                if (wasPlaying) {
                    player.playbackParams = player.playbackParams.setSpeed(speed)
                }
            } catch (_: Exception) {}
        }
    }

    fun resumePlayerWithSpeed(player: MediaPlayer) {
        try {
            if (player.playbackParams.speed != currentSpeed) {
                player.playbackParams = player.playbackParams.setSpeed(currentSpeed)
            }
        } catch (_: Exception) {}
        if (!player.isPlaying) {
            player.start()
        }
        isPlaying = player.isPlaying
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
            clearAudioDurationCache()
            context.contentResolver.takePersistableUriPermission(
                uri, Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
            )
            context.getSharedPreferences("BCR_PREFS", Context.MODE_PRIVATE).edit {
                putString("FOLDER_URI", uri.toString())
            }
            reloadFolder(uri, currentTemplate, pullToRefresh = false)
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    if (isSelectionMode) {
                        Text(
                            stringResource(R.string.main_selected_count, selectedItemIds.size),
                            fontWeight = FontWeight.Bold
                        )
                    } else {
                        Text(stringResource(R.string.app_name), fontWeight = FontWeight.Bold)
                    }
                },
                actions = {
                    if (isSelectionMode) {
                        IconButton(onClick = { shareSelectedFiles(selectedItemIds.toList()) }) {
                            Icon(Icons.Default.Share, contentDescription = stringResource(R.string.common_share))
                        }
                        IconButton(onClick = { showDeleteConfirmDialog = true }) {
                            Icon(Icons.Default.Delete, contentDescription = stringResource(R.string.common_delete))
                        }
                    } else {
                        IconButton(onClick = { showFilterDialogState.value = true }) {
                            Icon(Icons.Default.FilterList, contentDescription = stringResource(R.string.main_filter_desc))
                        }
                        IconButton(onClick = { showSettingsScreen = true }) {
                            Icon(Icons.Default.Settings, contentDescription = stringResource(R.string.common_settings))
                        }
                    }
                },
                colors = bcrTopAppBarColors()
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
                    Text(
                        text = stringResource(R.string.main_select_folder_prompt),
                        textAlign = TextAlign.Center,
                        fontSize = 16.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(modifier = Modifier.height(24.dp))
                    Button(onClick = { folderPickerLauncher.launch(null) }) {
                        Icon(Icons.Default.FolderOpen, contentDescription = null)
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(stringResource(R.string.main_select_folder_button))
                    }
                }
            } else {
                PullToRefreshBox(
                    isRefreshing = isRefreshing,
                    onRefresh = {
                        folderUri?.let { uri ->
                            reloadFolder(uri, currentTemplate, pullToRefresh = true)
                        }
                    },
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(top = innerPadding.calculateTopPadding())
                ) {
                    if (filteredCallLogs.isEmpty()) {
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .verticalScroll(rememberScrollState()),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = stringResource(R.string.main_no_matching_files),
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    } else {
                        val bottomPaddingValue = if (selectedCallLog != null) 240.dp else innerPadding.calculateBottomPadding() + 16.dp
                        LazyColumn(
                            modifier = Modifier.fillMaxSize(),
                            contentPadding = PaddingValues(
                                start = 16.dp,
                                top = 16.dp,
                                end = 16.dp,
                                bottom = bottomPaddingValue
                            ),
                            verticalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            items(
                                items = filteredCallLogs,
                                key = { it.id },
                                contentType = { "call_log_card" }
                            ) { log ->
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
                        showAiTranscript = false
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
                                resumePlayerWithSpeed(player)
                            }
                        }
                    },
                    onOpenAiTranscript = { showAiTranscript = true },
                    modifier = Modifier.align(Alignment.BottomCenter),
                    hasTranscript = hasCachedTranscript
                )
            }
        }
    }

    if (showAiTranscript) {
        selectedCallLog?.let { callLog ->
            AiTranscriptScreen(
                callLog = callLog,
                isPlaying = isPlaying,
                currentPosition = currentPosition,
                duration = duration,
                apiKeyVersion = aiConfigVersion,
                onTogglePlayPause = {
                    activePlayer?.let { player ->
                        if (player.isPlaying) {
                            player.pause()
                            isPlaying = false
                        } else {
                            resumePlayerWithSpeed(player)
                        }
                    }
                },
                onSeekToAndPlay = { posMs ->
                    activePlayer?.let { player ->
                        val clamped = posMs.coerceIn(0, maxOf(0, duration))
                        player.seekTo(clamped)
                        currentPosition = clamped
                        if (!player.isPlaying) {
                            resumePlayerWithSpeed(player)
                        }
                    }
                },
                onOpenSettings = { showSettingsScreen = true },
                onTranscriptSaved = { savedId ->
                    if (selectedCallLog?.id == savedId) {
                        hasCachedTranscript = true
                    }
                },
                onClose = { showAiTranscript = false }
            )
        }
    }

    if (showSettingsScreen) {
        SettingsScreen(
            currentTemplate = currentTemplate,
            currentLanguage = currentLanguage,
            currentThemeMode = themeMode,
            currentApiKey = remember(aiConfigVersion) { AiPreferencesStore.getApiKey(context) },
            currentModel = remember(aiConfigVersion) { AiPreferencesStore.getModel(context) },
            folderUri = folderUri,
            folderPickerLauncher = folderPickerLauncher,
            onLanguageChange = onLanguageChange,
            onThemeModeChange = onThemeModeChange,
            onRemoveApiKey = {
                AiPreferencesStore.saveApiKey(context, "")
                aiConfigVersion++
            },
            onSave = { newTemplate, newApiKey, newModel ->
                val templateChanged = newTemplate != currentTemplate
                currentTemplate = newTemplate
                context.getSharedPreferences("BCR_PREFS", Context.MODE_PRIVATE).edit {
                    putString("BCR_TEMPLATE", newTemplate)
                }
                AiPreferencesStore.saveApiKey(context, newApiKey)
                AiPreferencesStore.saveModel(context, newModel)
                aiConfigVersion++
                showSettingsScreen = false

                if (templateChanged) {
                    folderUri?.let { uri ->
                        reloadFolder(uri, newTemplate, pullToRefresh = false)
                    }
                }
            },
            onClose = { showSettingsScreen = false }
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
                val idsToDelete = selectedItemIds.toList()
                coroutineScope.launch(Dispatchers.IO) {
                    idsToDelete.forEach { uriStr ->
                        try {
                            DocumentsContract.deleteDocument(context.contentResolver, uriStr.toUri())
                        } catch (_: Exception) {}
                        TranscriptCacheStore.delete(context, uriStr)
                        clearAudioDurationCache(uriStr)
                    }
                    folderUri?.let { uri ->
                        val logs = loadBcrAudioFilesFaster(context, uri, currentTemplate)
                        withContext(Dispatchers.Main) {
                            if (selectedCallLog != null && idsToDelete.contains(selectedCallLog?.id)) {
                                showAiTranscript = false
                                selectedCallLog = null
                                activePlayer?.release()
                                activePlayer = null
                                isPlaying = false
                            }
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
