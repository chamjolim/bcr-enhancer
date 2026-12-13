package com.chamjolim.bcrenhancer.components

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.DeleteSweep
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.net.toUri
import com.chamjolim.bcrenhancer.R
import com.chamjolim.bcrenhancer.RealCallLogItem
import com.chamjolim.bcrenhancer.ai.AiChatMessage
import com.chamjolim.bcrenhancer.ai.AiPreferencesStore
import com.chamjolim.bcrenhancer.ai.CallTranscript
import com.chamjolim.bcrenhancer.ai.GeminiResult
import com.chamjolim.bcrenhancer.ai.GeminiService
import com.chamjolim.bcrenhancer.ai.StoredCallAnalysis
import com.chamjolim.bcrenhancer.ai.TranscriptCacheStore
import com.chamjolim.bcrenhancer.ai.TranscriptJsonCodec
import com.chamjolim.bcrenhancer.ai.TranscriptSegment
import com.chamjolim.bcrenhancer.formatTime
import com.chamjolim.bcrenhancer.ui.theme.LocalIsDarkTheme
import com.chamjolim.bcrenhancer.ui.theme.bcrTopAppBarColors
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AiTranscriptScreen(
    callLog: RealCallLogItem,
    isPlaying: Boolean,
    currentPosition: Int,
    duration: Int,
    apiKeyVersion: Int,
    onTogglePlayPause: () -> Unit,
    onSeekToAndPlay: (Int) -> Unit,
    onOpenSettings: () -> Unit,
    onTranscriptSaved: (String) -> Unit,
    onClose: () -> Unit
) {
    BackHandler { onClose() }

    val context = LocalContext.current
    val coroutineScope = rememberCoroutineScope()
    val listState = rememberLazyListState()

    val quickQuestions = listOf(
        stringResource(R.string.ai_quick_q_1),
        stringResource(R.string.ai_quick_q_2),
        stringResource(R.string.ai_quick_q_3)
    )

    var hasApiKey by remember(apiKeyVersion) { mutableStateOf(AiPreferencesStore.hasApiKey(context)) }
    var analysis by remember(callLog.id) { mutableStateOf<StoredCallAnalysis?>(null) }
    var isTranscribing by remember(callLog.id) { mutableStateOf(false) }
    var progressStatus by remember(callLog.id) {
        mutableStateOf(context.getString(R.string.ai_progress_preparing_initial))
    }
    var errorMessage by remember(callLog.id) { mutableStateOf<String?>(null) }
    var isAuthError by remember(callLog.id) { mutableStateOf(false) }
    var showRetranscribeDialog by remember { mutableStateOf(false) }

    var questionInput by remember(callLog.id) { mutableStateOf("") }
    var isAskingQuestion by remember(callLog.id) { mutableStateOf(false) }
    var chatError by remember(callLog.id) { mutableStateOf<String?>(null) }

    fun startTranscription() {
        if (isTranscribing) return
        if (!AiPreferencesStore.hasApiKey(context)) {
            hasApiKey = false
            return
        }
        hasApiKey = true
        isTranscribing = true
        errorMessage = null
        isAuthError = false
        progressStatus = context.getString(R.string.gemini_status_preparing)

        coroutineScope.launch {
            val result = GeminiService.transcribeCallAudio(
                context = context,
                audioUri = callLog.id.toUri(),
                callLog = callLog,
                onStatusUpdate = { status -> progressStatus = status }
            )
            when (result) {
                is GeminiResult.Success -> {
                    val newAnalysis = StoredCallAnalysis(
                        transcript = result.data,
                        chatHistory = emptyList()
                    )
                    withContext(Dispatchers.IO) {
                        TranscriptCacheStore.save(context, callLog.id, newAnalysis)
                    }
                    analysis = newAnalysis
                    onTranscriptSaved(callLog.id)
                }
                is GeminiResult.Error -> {
                    errorMessage = result.message
                    isAuthError = result.isAuthError
                }
            }
            isTranscribing = false
        }
    }

    fun sendQuestion(rawQuestion: String) {
        val question = rawQuestion.trim()
        val previousAnalysis = analysis ?: return
        if (question.isEmpty() || isAskingQuestion) return

        questionInput = ""
        chatError = null
        isAskingQuestion = true

        val userMsg = AiChatMessage(role = "user", text = question)
        val updatedWithUser = previousAnalysis.copy(
            chatHistory = previousAnalysis.chatHistory + userMsg
        )
        analysis = updatedWithUser

        coroutineScope.launch {
            val targetIdx = listState.layoutInfo.totalItemsCount
            if (targetIdx > 0) {
                listState.animateScrollToItem(targetIdx - 1)
            }

            val result = GeminiService.askFollowUpQuestion(
                context = context,
                callLog = callLog,
                transcript = previousAnalysis.transcript,
                chatHistory = previousAnalysis.chatHistory,
                userQuestion = question
            )
            when (result) {
                is GeminiResult.Success -> {
                    val aiMsg = AiChatMessage(role = "model", text = result.data)
                    val updatedWithAi = updatedWithUser.copy(
                        chatHistory = updatedWithUser.chatHistory + aiMsg
                    )
                    analysis = updatedWithAi
                    withContext(Dispatchers.IO) {
                        TranscriptCacheStore.save(context, callLog.id, updatedWithAi)
                    }
                    val afterCount = listState.layoutInfo.totalItemsCount
                    if (afterCount > 0) {
                        listState.animateScrollToItem(afterCount - 1)
                    }
                }
                is GeminiResult.Error -> {
                    // 실패 시 직전 사용자 질문을 롤백하고 입력창에 복원해 대화 이력 꼬임 방지
                    analysis = previousAnalysis
                    if (questionInput.isBlank()) {
                        questionInput = question
                    }
                    chatError = result.message
                }
            }
            isAskingQuestion = false
        }
    }

    LaunchedEffect(callLog.id, apiKeyVersion) {
        hasApiKey = AiPreferencesStore.hasApiKey(context)
        val cached = withContext(Dispatchers.IO) {
            TranscriptCacheStore.load(context, callLog.id)
        }
        if (cached != null) {
            analysis = cached
            errorMessage = null
        } else if (hasApiKey && !isTranscribing && errorMessage == null) {
            startTranscription()
        }
    }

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
                                contentDescription = stringResource(R.string.common_close)
                            )
                        }
                    },
                    title = {
                        Column {
                            Text(
                                text = callLog.name,
                                fontSize = 17.sp,
                                fontWeight = FontWeight.Bold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = callLog.dateString,
                                fontSize = 12.sp,
                                color = if (LocalIsDarkTheme.current) {
                                    Color.White.copy(alpha = 0.78f)
                                } else {
                                    MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.75f)
                                }
                            )
                        }
                    },
                    actions = {
                        if (analysis != null && !isTranscribing) {
                            IconButton(
                                onClick = {
                                    val formatted = TranscriptJsonCodec.formatTranscriptForPrompt(
                                        transcript = analysis!!.transcript,
                                        summaryHeader = context.getString(R.string.export_summary_header),
                                        transcriptHeader = context.getString(R.string.export_transcript_header)
                                    )
                                    val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                                    clipboard.setPrimaryClip(
                                        ClipData.newPlainText(context.getString(R.string.ai_clipboard_label), formatted)
                                    )
                                    Toast.makeText(
                                        context,
                                        context.getString(R.string.ai_copied_toast),
                                        Toast.LENGTH_SHORT
                                    ).show()
                                }
                            ) {
                                Icon(
                                    Icons.Default.ContentCopy,
                                    contentDescription = stringResource(R.string.ai_copy_transcript_desc)
                                )
                            }
                            IconButton(onClick = { showRetranscribeDialog = true }) {
                                Icon(
                                    Icons.Default.Refresh,
                                    contentDescription = stringResource(R.string.ai_retranscribe_desc)
                                )
                            }
                        }
                    },
                    colors = bcrTopAppBarColors()
                )
            },
            bottomBar = {
                if (analysis != null && !isTranscribing) {
                    FollowUpInputBar(
                        value = questionInput,
                        onValueChange = { questionInput = it },
                        enabled = !isAskingQuestion,
                        onSend = { sendQuestion(questionInput) }
                    )
                }
            }
        ) { innerPadding ->
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
            ) {
                MiniAudioControlBar(
                    isPlaying = isPlaying,
                    currentPosition = currentPosition,
                    duration = duration,
                    onTogglePlayPause = onTogglePlayPause,
                    onSeekTo = onSeekToAndPlay
                )

                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))

                when {
                    !hasApiKey && analysis == null -> {
                        MissingApiKeyView(
                            onOpenSettings = onOpenSettings,
                            modifier = Modifier.fillMaxSize()
                        )
                    }
                    isTranscribing -> {
                        TranscribingProgressView(
                            statusText = progressStatus,
                            modifier = Modifier.fillMaxSize()
                        )
                    }
                    errorMessage != null && analysis == null -> {
                        TranscriptionErrorView(
                            message = errorMessage!!,
                            isAuthError = isAuthError,
                            onRetry = { startTranscription() },
                            onOpenSettings = onOpenSettings,
                            modifier = Modifier.fillMaxSize()
                        )
                    }
                    analysis != null -> {
                        val currentAnalysis = analysis!!
                        val transcript = currentAnalysis.transcript
                        val firstSpeaker = remember(transcript) {
                            transcript.segments.firstOrNull()?.speaker
                        }

                        SelectionContainer {
                            LazyColumn(
                                state = listState,
                                modifier = Modifier.fillMaxSize(),
                                contentPadding = PaddingValues(16.dp),
                                verticalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                item(key = "summary_card") {
                                    TranscriptSummaryCard(transcript = transcript)
                                }

                                item(key = "dialogue_header") {
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(top = 4.dp),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Text(
                                            text = stringResource(R.string.ai_dialogue_header, transcript.segments.size),
                                            fontSize = 14.sp,
                                            fontWeight = FontWeight.Bold,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                        Text(
                                            text = stringResource(R.string.ai_dialogue_tap_hint),
                                            fontSize = 11.sp,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                }

                                if (transcript.segments.isEmpty()) {
                                    item(key = "empty_segments") {
                                        Text(
                                            text = stringResource(R.string.ai_empty_segments),
                                            fontSize = 14.sp,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            modifier = Modifier.padding(vertical = 12.dp)
                                        )
                                    }
                                } else {
                                    itemsIndexed(
                                        items = transcript.segments,
                                        key = { index, seg -> "seg_${index}_${seg.startSec}" }
                                    ) { index, segment ->
                                        val nextStartSec = transcript.segments.getOrNull(index + 1)?.startSec
                                        val currentSec = currentPosition / 1000
                                        val isCurrentlyActive = isPlaying &&
                                            currentSec >= segment.startSec &&
                                            (nextStartSec == null || currentSec < nextStartSec)

                                        val isRightAligned = firstSpeaker != null && segment.speaker != firstSpeaker
                                        DialogueBubble(
                                            segment = segment,
                                            isRightAligned = isRightAligned,
                                            isActive = isCurrentlyActive,
                                            onClick = { onSeekToAndPlay(segment.startSec * 1000) }
                                        )
                                    }
                                }

                                item(key = "qa_section_header") {
                                    Column(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(top = 12.dp),
                                        verticalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        HorizontalDivider()
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.SpaceBetween,
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            Text(
                                                text = stringResource(R.string.ai_followup_header),
                                                fontSize = 14.sp,
                                                fontWeight = FontWeight.Bold,
                                                color = MaterialTheme.colorScheme.primary
                                            )
                                            if (currentAnalysis.chatHistory.isNotEmpty()) {
                                                TextButton(
                                                    onClick = {
                                                        val cleared = currentAnalysis.copy(chatHistory = emptyList())
                                                        analysis = cleared
                                                        chatError = null
                                                        coroutineScope.launch(Dispatchers.IO) {
                                                            TranscriptCacheStore.save(context, callLog.id, cleared)
                                                        }
                                                    },
                                                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp)
                                                ) {
                                                    Icon(
                                                        Icons.Default.DeleteSweep,
                                                        contentDescription = null,
                                                        modifier = Modifier.size(16.dp)
                                                    )
                                                    Spacer(modifier = Modifier.width(4.dp))
                                                    Text(stringResource(R.string.ai_clear_chat), fontSize = 12.sp)
                                                }
                                            }
                                        }
                                        Row(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .horizontalScroll(rememberScrollState()),
                                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                                        ) {
                                            quickQuestions.forEach { preset ->
                                                SuggestionChip(
                                                    onClick = { sendQuestion(preset) },
                                                    enabled = !isAskingQuestion,
                                                    label = { Text(preset, fontSize = 12.sp) }
                                                )
                                            }
                                        }
                                    }
                                }

                                items(
                                    items = currentAnalysis.chatHistory,
                                    key = { msg -> "chat_${msg.timestampMillis}_${msg.role}_${msg.text.hashCode()}" }
                                ) { message ->
                                    ChatMessageBubble(
                                        message = message,
                                        onSeekToSeconds = { sec -> onSeekToAndPlay(sec * 1000) }
                                    )
                                }

                                if (isAskingQuestion) {
                                    item(key = "asking_indicator") {
                                        Row(
                                            modifier = Modifier.padding(vertical = 6.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                                        ) {
                                            CircularProgressIndicator(
                                                modifier = Modifier.size(16.dp),
                                                strokeWidth = 2.dp
                                            )
                                            Text(
                                                text = stringResource(R.string.ai_asking_indicator),
                                                fontSize = 13.sp,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                        }
                                    }
                                }

                                if (chatError != null) {
                                    item(key = "chat_error") {
                                        Surface(
                                            color = MaterialTheme.colorScheme.errorContainer,
                                            shape = RoundedCornerShape(10.dp),
                                            modifier = Modifier.fillMaxWidth()
                                        ) {
                                            Text(
                                                text = chatError!!,
                                                color = MaterialTheme.colorScheme.onErrorContainer,
                                                fontSize = 13.sp,
                                                modifier = Modifier.padding(12.dp)
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    if (showRetranscribeDialog) {
        AlertDialog(
            onDismissRequest = { showRetranscribeDialog = false },
            title = { Text(stringResource(R.string.ai_retranscribe_title), fontWeight = FontWeight.Bold) },
            text = { Text(stringResource(R.string.ai_retranscribe_message)) },
            confirmButton = {
                Button(
                    onClick = {
                        showRetranscribeDialog = false
                        startTranscription()
                    }
                ) {
                    Text(stringResource(R.string.ai_retranscribe_confirm))
                }
            },
            dismissButton = {
                TextButton(onClick = { showRetranscribeDialog = false }) {
                    Text(stringResource(R.string.common_cancel))
                }
            }
        )
    }
}

@Composable
private fun MiniAudioControlBar(
    isPlaying: Boolean,
    currentPosition: Int,
    duration: Int,
    onTogglePlayPause: () -> Unit,
    onSeekTo: (Int) -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f))
            .padding(horizontal = 12.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        IconButton(onClick = onTogglePlayPause, modifier = Modifier.size(36.dp)) {
            Icon(
                imageVector = if (isPlaying) Icons.Default.Pause else Icons.Default.PlayArrow,
                contentDescription = stringResource(R.string.player_play_pause),
                tint = MaterialTheme.colorScheme.primary
            )
        }
        Text(
            text = formatTime(currentPosition),
            fontSize = 11.sp,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Slider(
            value = currentPosition.coerceIn(0, maxOf(1, duration)).toFloat(),
            onValueChange = { onSeekTo(it.toInt()) },
            valueRange = 0f..maxOf(1f, duration.toFloat()),
            modifier = Modifier
                .weight(1f)
                .padding(horizontal = 8.dp)
        )
        Text(
            text = formatTime(duration),
            fontSize = 11.sp,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

@Composable
private fun TranscriptSummaryCard(transcript: CallTranscript) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.65f)
        ),
        shape = RoundedCornerShape(14.dp)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = stringResource(R.string.ai_summary_title),
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSecondaryContainer
                )
                Text(
                    text = transcript.modelUsed,
                    fontSize = 11.sp,
                    color = MaterialTheme.colorScheme.onSecondaryContainer.copy(alpha = 0.65f)
                )
            }
            if (transcript.summary.isNotBlank()) {
                Text(
                    text = transcript.summary,
                    fontSize = 14.sp,
                    lineHeight = 20.sp,
                    color = MaterialTheme.colorScheme.onSecondaryContainer
                )
            }
            if (transcript.keywords.isNotEmpty()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    transcript.keywords.forEach { keyword ->
                        Surface(
                            shape = RoundedCornerShape(16.dp),
                            color = MaterialTheme.colorScheme.surface.copy(alpha = 0.85f)
                        ) {
                            Text(
                                text = "#$keyword",
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Medium,
                                color = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun DialogueBubble(
    segment: TranscriptSegment,
    isRightAligned: Boolean,
    isActive: Boolean,
    onClick: () -> Unit
) {
    val alignment = if (isRightAligned) Alignment.End else Alignment.Start
    val bubbleColor = when {
        isActive -> MaterialTheme.colorScheme.tertiaryContainer
        isRightAligned -> MaterialTheme.colorScheme.primaryContainer
        else -> MaterialTheme.colorScheme.surfaceVariant
    }
    val textColor = when {
        isActive -> MaterialTheme.colorScheme.onTertiaryContainer
        isRightAligned -> MaterialTheme.colorScheme.onPrimaryContainer
        else -> MaterialTheme.colorScheme.onSurfaceVariant
    }
    val bubbleShape = if (isRightAligned) {
        RoundedCornerShape(topStart = 14.dp, topEnd = 4.dp, bottomStart = 14.dp, bottomEnd = 14.dp)
    } else {
        RoundedCornerShape(topStart = 4.dp, topEnd = 14.dp, bottomStart = 14.dp, bottomEnd = 14.dp)
    }

    Column(
        modifier = Modifier.fillMaxWidth(),
        horizontalAlignment = alignment
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            modifier = Modifier.padding(horizontal = 4.dp, vertical = 2.dp)
        ) {
            Text(
                text = segment.speaker,
                fontSize = 11.sp,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Text(
                text = formatSeconds(segment.startSec),
                fontSize = 11.sp,
                color = MaterialTheme.colorScheme.primary
            )
        }
        Surface(
            color = bubbleColor,
            shape = bubbleShape,
            border = if (isActive) BorderStroke(1.5.dp, MaterialTheme.colorScheme.primary) else null,
            modifier = Modifier
                .widthIn(max = 300.dp)
                .clip(bubbleShape)
                .clickable(onClick = onClick)
        ) {
            Text(
                text = segment.text,
                fontSize = 14.sp,
                lineHeight = 20.sp,
                color = textColor,
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 9.dp)
            )
        }
    }
}

@Composable
private fun ChatMessageBubble(
    message: AiChatMessage,
    onSeekToSeconds: (Int) -> Unit
) {
    val isUser = message.role == "user"
    val timestampRegex = remember { Regex("""\[(\d{1,2}):(\d{2})]""") }
    val mentionedTimestamps = remember(message.text, isUser) {
        if (isUser) emptyList()
        else timestampRegex.findAll(message.text).map { match ->
            val min = match.groupValues[1].toIntOrNull() ?: 0
            val sec = match.groupValues[2].toIntOrNull() ?: 0
            match.value to (min * 60 + sec)
        }.distinctBy { it.second }.take(5).toList()
    }

    Column(
        modifier = Modifier.fillMaxWidth(),
        horizontalAlignment = if (isUser) Alignment.End else Alignment.Start
    ) {
        Text(
            text = stringResource(if (isUser) R.string.ai_sender_you else R.string.ai_sender_gemini),
            fontSize = 11.sp,
            fontWeight = FontWeight.SemiBold,
            color = if (isUser) MaterialTheme.colorScheme.primary else Color(0xFFBA68C8),
            modifier = Modifier.padding(horizontal = 4.dp, vertical = 2.dp)
        )
        Surface(
            color = if (isUser) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceContainerHigh,
            shape = RoundedCornerShape(14.dp),
            modifier = Modifier.widthIn(max = 310.dp)
        ) {
            Column(modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp)) {
                Text(
                    text = message.text,
                    fontSize = 14.sp,
                    lineHeight = 20.sp,
                    color = if (isUser) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface
                )
                if (mentionedTimestamps.isNotEmpty()) {
                    Spacer(modifier = Modifier.height(6.dp))
                    Row(
                        modifier = Modifier.horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        mentionedTimestamps.forEach { (label, seconds) ->
                            AssistChip(
                                onClick = { onSeekToSeconds(seconds) },
                                label = { Text("▶ $label", fontSize = 11.sp) }
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun FollowUpInputBar(
    value: String,
    onValueChange: (String) -> Unit,
    enabled: Boolean,
    onSend: () -> Unit
) {
    Surface(
        tonalElevation = 4.dp,
        shadowElevation = 6.dp,
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            OutlinedTextField(
                value = value,
                onValueChange = onValueChange,
                placeholder = { Text(stringResource(R.string.ai_input_placeholder), fontSize = 13.sp) },
                modifier = Modifier.weight(1f),
                enabled = enabled,
                singleLine = false,
                maxLines = 3,
                shape = RoundedCornerShape(20.dp),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                keyboardActions = KeyboardActions(onSend = { if (value.isNotBlank()) onSend() })
            )
            FilledIconButton(
                onClick = onSend,
                enabled = enabled && value.isNotBlank()
            ) {
                Icon(Icons.AutoMirrored.Filled.Send, contentDescription = stringResource(R.string.ai_send_desc))
            }
        }
    }
}

@Composable
private fun MissingApiKeyView(
    onOpenSettings: () -> Unit,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier.padding(32.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text(
            text = stringResource(R.string.ai_missing_key_title),
            fontSize = 18.sp,
            fontWeight = FontWeight.Bold
        )
        Spacer(modifier = Modifier.height(8.dp))
        Text(
            text = stringResource(R.string.ai_missing_key_desc),
            fontSize = 14.sp,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
            lineHeight = 20.sp
        )
        Spacer(modifier = Modifier.height(20.dp))
        Button(onClick = onOpenSettings) {
            Icon(Icons.Default.Settings, contentDescription = null)
            Spacer(modifier = Modifier.width(8.dp))
            Text(stringResource(R.string.ai_missing_key_button))
        }
    }
}

@Composable
private fun TranscribingProgressView(
    statusText: String,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier.padding(32.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        CircularProgressIndicator()
        Spacer(modifier = Modifier.height(16.dp))
        Text(
            text = statusText,
            fontSize = 15.sp,
            fontWeight = FontWeight.Medium
        )
        Spacer(modifier = Modifier.height(8.dp))
        Text(
            text = stringResource(R.string.ai_progress_privacy_notice),
            fontSize = 12.sp,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center
        )
    }
}

@Composable
private fun TranscriptionErrorView(
    message: String,
    isAuthError: Boolean,
    onRetry: () -> Unit,
    onOpenSettings: () -> Unit,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier.padding(32.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text(
            text = stringResource(R.string.ai_error_title),
            fontSize = 17.sp,
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.error
        )
        Spacer(modifier = Modifier.height(10.dp))
        Text(
            text = message,
            fontSize = 14.sp,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
            lineHeight = 20.sp
        )
        Spacer(modifier = Modifier.height(20.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            if (isAuthError) {
                OutlinedButton(onClick = onOpenSettings) {
                    Text(stringResource(R.string.common_open_settings))
                }
            }
            Button(onClick = onRetry) {
                Text(stringResource(R.string.common_retry))
            }
        }
    }
}

private fun formatSeconds(totalSeconds: Int): String {
    val safe = totalSeconds.coerceAtLeast(0)
    val min = safe / 60
    val sec = safe % 60
    return String.format(Locale.US, "%02d:%02d", min, sec)
}
