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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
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
    modifier: Modifier = Modifier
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
                                color = Color.Gray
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
                                contentDescription = "즐겨찾기",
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
                Text(text = formatTime(currentMs), fontSize = 12.sp, color = Color.Gray)
                Text(text = formatTime(duration), fontSize = 12.sp, color = Color.Gray)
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
                    Icon(Icons.Default.FastRewind, contentDescription = "처음으로", modifier = Modifier.size(28.dp))
                }

                IconButton(onClick = { onSeekTo(maxOf(0, currentPosition - 10000)) }) {
                    Icon(Icons.Default.Replay10, contentDescription = "10초 뒤로", modifier = Modifier.size(28.dp))
                }

                IconButton(onClick = onTogglePlayPause) {
                    Icon(
                        imageVector = if (isPlaying) Icons.Default.Pause else Icons.Default.PlayArrow,
                        contentDescription = "재생/일시정지",
                        modifier = Modifier.size(36.dp),
                        tint = MaterialTheme.colorScheme.primary
                    )
                }

                IconButton(onClick = { onSeekTo(minOf(duration, currentPosition + 10000)) }) {
                    Icon(Icons.Default.Forward10, contentDescription = "10초 앞으로", modifier = Modifier.size(28.dp))
                }

                IconButton(onClick = { /* 추후 Gemini 연동 */ }) {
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
                                colors = listOf(Color(0xFF9C27B0), Color(0xFFE91E63), Color(0xFFFF9800))
                            )
                        )
                    }
                }
            }
        }
    }
}