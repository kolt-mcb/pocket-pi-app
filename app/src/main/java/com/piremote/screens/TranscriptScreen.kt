package com.piremote.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.piremote.*
import com.piremote.theme.*
import kotlinx.coroutines.launch

/**
 * Transcript view — the conversation as chat bubbles instead of the raw
 * terminal mirror. Data source is identical to the mirror (the structured
 * message stream the host already ships), so this is 100% phone-side: the
 * desktop renders nothing extra.
 *
 * Each assistant bubble carries a 🔊 button: tap to have the message read
 * aloud on-device (TextToSpeech), tap again to stop. See [TtsPlayer].
 */
@Composable
fun TranscriptScreen(
    vm: ChatViewModel,
    messages: List<ChatMessage>,
    busy: Boolean,
    modifier: Modifier = Modifier,
) {
    val listState = rememberLazyListState()
    val speakingId by vm.tts.speakingId.collectAsState()
    val progress by vm.tts.progress.collectAsState()

    // Leaving the transcript (session switch, disconnect) takes the voice with it.
    DisposableEffect(Unit) { onDispose { vm.tts.stop() } }

    // Follow the stream: auto-scroll only when the user is already near the
    // bottom, so scrolling back through history isn't yanked down mid-read.
    val count = messages.size
    LaunchedEffect(count) {
        val info = listState.layoutInfo
        val lastVisible = info.visibleItemsInfo.lastOrNull()?.index ?: 0
        val fromBottom = count - 1 - lastVisible
        if (fromBottom <= 2) listState.animateScrollToItem(maxOf(0, count - 1))
    }

    LazyColumn(
        state = listState,
        modifier = modifier.fillMaxSize().background(bg),
        contentPadding = PaddingValues(12.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        items(messages, key = { it.id }) { msg ->
            when (msg.type) {
                MessageToolType.User -> UserBubble(msg)
                MessageToolType.Assistant ->
                    AssistantBubble(msg, speaking = speakingId == msg.id, progress = progress,
                        onSpeakToggle = {
                            if (speakingId == msg.id) vm.tts.stop()
                            else vm.tts.speak(msg.id, msg.content)
                        })
                MessageToolType.Streaming ->
                    AssistantBubble(msg, speaking = false, progress = 0f, onSpeakToggle = null)
                MessageToolType.Thinking -> ThinkingBubble(msg)
                MessageToolType.ToolResult -> ToolResultBox(msg)
                MessageToolType.Custom -> ToolResultBox(msg)
            }
        }
        if (busy) {
            item {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    Text("◉", color = thinkingBorder, fontFamily = piMono, fontSize = 11.sp)
                    Text("pi is working…", color = textMuted, fontFamily = piMono,
                        fontSize = 11.sp, fontStyle = FontStyle.Italic)
                }
            }
        }
    }
}

@Composable
private fun UserBubble(msg: ChatMessage) {
    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
        Box(
            modifier = Modifier
                .widthIn(max = 300.dp)
                .background(userBubbleBg, RoundedCornerShape(14.dp, 14.dp, 4.dp, 14.dp))
                .padding(horizontal = 12.dp, vertical = 8.dp)
        ) {
            Text(msg.content.ifBlank { "(attachment)" }, color = userBubbleText,
                fontFamily = piMono, fontSize = 12.5.sp)
        }
    }
}

@Composable
private fun AssistantBubble(
    msg: ChatMessage,
    speaking: Boolean,
    progress: Float,
    onSpeakToggle: (() -> Unit)?,
) {
    val isStreaming = msg.type == MessageToolType.Streaming
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically) {
            Text(if (isStreaming) "π …" else "π", color = accent, fontFamily = piMono,
                fontSize = 11.sp, fontWeight = FontWeight.Bold)
            Text(
                if (isStreaming) "streaming…" else java.text.SimpleDateFormat("HH:mm")
                    .format(java.util.Date(msg.timestamp)),
                color = textMuted, fontFamily = piMono, fontSize = 10.sp
            )
        }
        if (msg.content.isNotBlank() || msg.stream != null) {
            Text(
                msg.content.ifBlank { plainTextOf(msg.stream!!) },
                color = assistantText, fontFamily = piMono, fontSize = 12.5.sp,
            )
        }
        if (isStreaming) {
            Text("▌", color = accent, fontFamily = piMono, fontSize = 12.5.sp)
        } else if (onSpeakToggle != null && msg.content.isNotBlank()) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.padding(top = 2.dp)) {
                Box(
                    modifier = Modifier
                        .border(1.dp, if (speaking) accent else border, CircleShape)
                        .background(if (speaking) accent.copy(alpha = 0.15f) else bgSecondary, CircleShape)
                        .clickable(role = androidx.compose.ui.semantics.Role.Button,
                            onClickLabel = if (speaking) "stop speaking" else "read aloud") {
                            onSpeakToggle()
                        }
                        .padding(horizontal = 8.dp, vertical = 3.dp)
                ) {
                    Text(if (speaking) "■" else "🔊",
                        color = if (speaking) accent else textSecondary,
                        fontFamily = piMono, fontSize = 11.sp)
                }
                if (speaking) {
                    Column(modifier = Modifier.width(110.dp),
                        verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text("speaking… tap ■ to stop", color = accent, fontFamily = piMono,
                            fontSize = 9.5.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        LinearProgressIndicator(
                            progress = { progress },
                            color = accent, trackColor = border,
                            modifier = Modifier.fillMaxWidth().height(3.dp),
                        )
                    }
                } else {
                    Text("tap to read aloud", color = textMuted, fontFamily = piMono, fontSize = 9.5.sp)
                }
            }
        }
    }
}

@Composable
private fun ThinkingBubble(msg: ChatMessage) {
    var expanded by remember(msg.id) { mutableStateOf(false) }
    val preview = msg.content.lineSequence().firstOrNull()?.take(70).orEmpty()
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(bg, RoundedCornerShape(0.dp, 8.dp, 8.dp, 0.dp))
            .border(0.dp, thinkingColor) // spacer-free; the left bar below draws it
            .clickable { expanded = !expanded }
            .padding(start = 8.dp)
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Box(Modifier.width(2.dp).fillMaxHeight().background(thinkingColor))
            Column {
                Text(
                    if (expanded) "◈ thinking ▾" else "◈ thinking ▸ ${preview.take(40)}…",
                    color = thinkingColor.copy(alpha = 0.85f), fontFamily = piMono,
                    fontSize = 10.5.sp, maxLines = 1, overflow = TextOverflow.Ellipsis
                )
                if (expanded) {
                    Text(msg.content, color = thinkingColor.copy(alpha = 0.65f),
                        fontFamily = piMono, fontSize = 10.5.sp,
                        modifier = Modifier.padding(top = 4.dp))
                }
            }
        }
    }
}

@Composable
private fun ToolResultBox(msg: ChatMessage) {
    val ok = !msg.isError && msg.type == MessageToolType.ToolResult
    val borderCol = when {
        msg.isError -> error
        ok -> toolBorder
        else -> border
    }
    val title = when {
        msg.type == MessageToolType.Custom -> "◆ custom"
        msg.toolName.isNotBlank() -> "▸ ${msg.toolName}"
        else -> "▸ tool"
    }
    val preview = msg.content.lineSequence().firstOrNull { it.isNotBlank() }?.take(90).orEmpty()
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(if (msg.isError) toolErrorBg else bgSecondary, RoundedCornerShape(8.dp))
            .border(1.dp, borderCol, RoundedCornerShape(8.dp))
            .padding(horizontal = 10.dp, vertical = 6.dp)
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically) {
            Text(title, color = toolTitle, fontFamily = piMono, fontSize = 11.sp,
                fontWeight = FontWeight.Bold)
            if (msg.type == MessageToolType.ToolResult) {
                Text(if (msg.isError) "✘" else "✔",
                    color = if (msg.isError) error else success,
                    fontFamily = piMono, fontSize = 11.sp)
            }
        }
        if (preview.isNotBlank()) {
            Text(preview, color = textSecondary, fontFamily = piMono, fontSize = 10.5.sp,
                maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

/** Fallback for bubbles that only carry the host's ANSI stream: plain text. */
private fun plainTextOf(stream: String): String =
    stream.replace(Regex("\u001B\\[[0-9;?]*[ -/]*[@-~]"), "")
        .replace(Regex("\u001B\\][^\u0007\u001B]*(\u0007|\u001B\\\\)"), "")
        .replace(Regex("\\s+"), " ").trim()