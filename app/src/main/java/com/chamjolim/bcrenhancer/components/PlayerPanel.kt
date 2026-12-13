package com.chamjolim.bcrenhancer.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.FastRewind
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.FavoriteBorder
import androidx.compose.material.icons.filled.Forward10
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Replay10
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.chamjolim.bcrenhancer.R
import com.chamjolim.bcrenhancer.RealCallLogItem
import com.chamjolim.bcrenhancer.formatTime
import kotlin.math.roundToInt

@Composable
fun PlayerPanel(
    callLog: RealCallLogItem,
    isPlaying: Boolean,
    currentPosition: Int,
    duration: Int,
    currentSpeed: Float,
    isFavorite: Boolean,
    dragOffsetY: Float,
    onDragOffsetYChange: (Float) -> Unit,
    onClosePlayer: () -> Unit,
    onChangeSpeed: (Float) -> Unit,
    onToggleFavorite: (String) -> Unit,
    onSeekTo: (Int) -> Unit,
    onTogglePlayPause: () -> Unit,
    onOpenAiTranscript: () -> Unit,
    modifier: Modifier = Modifier,
    hasTranscript: Boolean = false
) {
    var isDragging by remember { mutableStateOf(false) }
    var dragPosition by remember { mutableStateOf(0f) }

    Surface(
        modifier = modifier
            .fillMaxWidth()
            .offset { IntOffset(0, dragOffsetY.roundToInt()) }
            .wrapContentHeight(),
        shape = RoundedCornerShape(topStart = 16.dp, topEnd = 16.dp),
        tonalElevation = 8.dp,
        shadowElevation = 16.dp,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.onSurface.copy(alpha = 0.08f))
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(bottom = 16.dp, start = 16.dp, end = 16.dp)
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .pointerInput(Unit) {
                        detectDragGestures(
                            onDragStart = { onDragOffsetYChange(0f) },
                            onDragEnd = {
                                if (dragOffsetY > 150f) {
                                    onClosePlayer()
                                }
                                onDragOffsetYChange(0f)
                            },
                            onDragCancel = { onDragOffsetYChange(0f) },
                            onDrag = { change, dragAmount ->
                                change.consume()
                                onDragOffsetYChange((dragOffsetY + dragAmount.y).coerceAtLeast(0f))
                            }
                        )
                    }
            ) {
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
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }

                    Row(verticalAlignment = Alignment.CenterVertically) {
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
                                            onChangeSpeed(speed)
                                            showSpeedMenu = false
                                        }
                                    )
                                }
                            }
                        }

                        Spacer(modifier = Modifier.width(12.dp))

                        IconButton(onClick = { onToggleFavorite(callLog.id) }) {
                            Icon(
                                imageVector = if (isFavorite) Icons.Default.Favorite else Icons.Default.FavoriteBorder,
                                contentDescription = stringResource(R.string.common_favorite),
                                tint = if (isFavorite) Color(0xFFE53935) else Color.Gray,
                                modifier = Modifier.size(28.dp)
                            )
                        }
                    }
                }
            }

            val currentMs = if (isDragging) dragPosition.toInt() else currentPosition
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 4.dp),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(text = formatTime(currentMs), fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text(text = formatTime(duration), fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }












            Slider(
                value = if (isDragging) dragPosition else currentPosition.coerceIn(0, duration).toFloat(),
                onValueChange = { newValue ->
                    isDragging = true
                    dragPosition = newValue
                },
                onValueChangeFinished = {
                    isDragging = false
                    onSeekTo(dragPosition.toInt())
                },
                valueRange = 0f..maxOf(1f, duration.toFloat()),
                modifier = Modifier.fillMaxWidth()
            )

            Spacer(modifier = Modifier.height(8.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceEvenly,
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(onClick = { onSeekTo(0) }) {
                    Icon(
                        Icons.Default.FastRewind,
                        contentDescription = stringResource(R.string.player_restart),
                        modifier = Modifier.size(28.dp)
                    )
                }

                IconButton(onClick = { onSeekTo(maxOf(0, currentPosition - 10000)) }) {
                    Icon(
                        Icons.Default.Replay10,
                        contentDescription = stringResource(R.string.player_rewind_10),
                        modifier = Modifier.size(28.dp)
                    )
                }

                IconButton(onClick = onTogglePlayPause) {
                    Icon(
                        imageVector = if (isPlaying) Icons.Default.Pause else Icons.Default.PlayArrow,
                        contentDescription = stringResource(R.string.player_play_pause),
                        modifier = Modifier.size(36.dp),
                        tint = MaterialTheme.colorScheme.primary
                    )
                }

                IconButton(onClick = { onSeekTo(minOf(duration, currentPosition + 10000)) }) {
                    Icon(
                        Icons.Default.Forward10,
                        contentDescription = stringResource(R.string.player_forward_10),
                        modifier = Modifier.size(28.dp)
                    )
                }

                val aiTranscriptDesc = stringResource(R.string.player_ai_transcript)
                IconButton(onClick = onOpenAiTranscript) {
                    Box(contentAlignment = Alignment.TopEnd) {
                        GeminiSparkIcon(
                            modifier = Modifier
                                .size(28.dp)
                                .semantics { contentDescription = aiTranscriptDesc }
                        )
                        if (hasTranscript) {
                            Box(
                                modifier = Modifier
                                    .size(8.dp)
                                    .background(Color(0xFF4CAF50), shape = RoundedCornerShape(4.dp))
                            )
                        }
                    }
                }
            }
        }
    }
}

/**
 * Google Gemini 4색(상단 빨강 · 우측 파랑 · 하단 초록 · 좌측 노랑) 그라데이션 스파크 로고
 */
@Composable
fun GeminiSparkIcon(modifier: Modifier = Modifier) {
    Canvas(modifier = modifier) {
        val w = size.width
        val h = size.height
        if (w <= 0f || h <= 0f) return@Canvas

        // 실제 Gemini 4각 스파크 비율(부드러운 끝단과 풍성한 오목 곡선)
        val starPath = Path().apply {
            moveTo(0.485f * w, 0.025f * h)
            cubicTo(0.493f * w, 0.000f * h, 0.507f * w, 0.000f * h, 0.515f * w, 0.025f * h)
            cubicTo(0.560f * w, 0.330f * h, 0.670f * w, 0.440f * h, 0.975f * w, 0.485f * h)
            cubicTo(1.000f * w, 0.493f * h, 1.000f * w, 0.507f * h, 0.975f * w, 0.515f * h)
            cubicTo(0.670f * w, 0.560f * h, 0.560f * w, 0.670f * h, 0.515f * w, 0.975f * h)
            cubicTo(0.507f * w, 1.000f * h, 0.493f * w, 1.000f * h, 0.485f * w, 0.975f * h)
            cubicTo(0.440f * w, 0.670f * h, 0.330f * w, 0.560f * h, 0.025f * w, 0.515f * h)
            cubicTo(0.000f * w, 0.507f * h, 0.000f * w, 0.493f * h, 0.025f * w, 0.485f * h)
            cubicTo(0.330f * w, 0.440f * h, 0.440f * w, 0.330f * h, 0.485f * w, 0.025f * h)
            close()
        }

        clipPath(starPath) {
            // 베이스: 우측 및 중앙 Gemini 블루
            drawRect(color = Color(0xFF3186FF))

            // 상단 레드 그라데이션
            drawRect(
                brush = Brush.radialGradient(
                    colorStops = arrayOf(
                        0.0f to Color(0xFFFA4338),
                        0.50f to Color(0xFFEA4335).copy(alpha = 0.92f),
                        1.0f to Color.Transparent
                    ),
                    center = Offset(0.45f * w, 0.12f * h),
                    radius = 0.62f * w
                )
            )

            // 좌측 옐로우 그라데이션
            drawRect(
                brush = Brush.radialGradient(
                    colorStops = arrayOf(
                        0.0f to Color(0xFFFFC400),
                        0.52f to Color(0xFFFBBC04).copy(alpha = 0.95f),
                        1.0f to Color.Transparent
                    ),
                    center = Offset(0.12f * w, 0.50f * h),
                    radius = 0.58f * w
                )
            )

            // 하단 그린 그라데이션
            drawRect(
                brush = Brush.radialGradient(
                    colorStops = arrayOf(
                        0.0f to Color(0xFF2EB85C),
                        0.50f to Color(0xFF34A853).copy(alpha = 0.92f),
                        1.0f to Color.Transparent
                    ),
                    center = Offset(0.45f * w, 0.88f * h),
                    radius = 0.62f * w
                )
            )

            // 우측 선명한 블루 하이라이트
            drawRect(
                brush = Brush.radialGradient(
                    colorStops = arrayOf(
                        0.0f to Color(0xFF4285F4),
                        0.58f to Color(0xFF4285F4).copy(alpha = 0.88f),
                        1.0f to Color.Transparent
                    ),
                    center = Offset(0.90f * w, 0.50f * h),
                    radius = 0.62f * w
                )
            )
        }
    }
}