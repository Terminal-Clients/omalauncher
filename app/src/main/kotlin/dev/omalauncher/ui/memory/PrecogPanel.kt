package dev.omalauncher.ui.memory

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import dev.omalauncher.R
import dev.omalauncher.Runtime
import dev.omalauncher.storage.LauncherData
import dev.omalauncher.storage.MemoryStore
import dev.omalauncher.ui.LauncherStyle
import dev.omalauncher.ui.Mono
import dev.omalauncher.ui.Palette
import dev.omalauncher.ui.TextSize
import kotlinx.coroutines.launch

@Composable
fun PrecogPanel(
    runtime: Runtime,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val store = remember { MemoryStore(LauncherData.memoryDir(context)) }
    val scope = rememberCoroutineScope()
    var scanning by remember { mutableStateOf(false) }
    val session = runtime.voice
    val busy = session.busy || scanning
    val text =
        if (session.reply.isNotBlank()) {
            session.reply
        } else {
            session.transcript.lastOrNull { it.who == "agent" }?.text.orEmpty()
        }
    val cards =
        remember(text) {
            text
                .lineSequence()
                .map { it.trim().trimStart('-', '*', '•').trim() }
                .filter { it.isNotEmpty() }
                .toList()
        }
    Box(modifier.fillMaxSize().background(Palette.background).safeDrawingPadding().padding(10.dp)) {
        Column(Modifier.fillMaxSize()) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                BasicText(
                    stringResource(R.string.precog_title),
                    Modifier.weight(1f),
                    style = Mono.copy(color = Palette.accent, fontSize = TextSize.Title),
                )
                BasicText(
                    "↻",
                    Modifier
                        .clip(LauncherStyle.shape(8.dp))
                        .clickable(enabled = !busy) {
                            scanning = true
                            scope.launch {
                                session.hush()
                                val digest = runCatching { PrecogDigest.build(context, runtime, store) }.getOrDefault("")
                                if (session.agent == null) session.wake()
                                if (session.agent != null) session.ask("$PRECOG_PROMPT\n\nContext:\n$digest")
                                scanning = false
                            }
                        }.padding(horizontal = 8.dp, vertical = 4.dp),
                    style = Mono.copy(color = Palette.muted, fontSize = TextSize.Title),
                )
            }
            Spacer(Modifier.height(6.dp))
            if (cards.isEmpty()) {
                BasicText(
                    stringResource(if (busy) R.string.voice_thinking else R.string.precog_empty),
                    style = Mono.copy(color = Palette.muted, fontSize = TextSize.Body),
                )
            } else {
                LazyColumn(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    items(cards) { card ->
                        Column(
                            Modifier
                                .fillMaxWidth()
                                .clip(LauncherStyle.shape(8.dp))
                                .background(Palette.surface)
                                .padding(8.dp),
                        ) {
                            BasicText(card, style = Mono.copy(color = Palette.foreground, fontSize = TextSize.Body))
                        }
                    }
                }
            }
        }
    }
}

private const val PRECOG_PROMPT =
    "Precog: using the context below (the user's personal memory, recent files, phone folders and calendar), reply " +
        "with 3 to 5 short, actionable cards separated by new lines, each starting with \"- \": what matters now, " +
        "what is coming next and anything at risk. No preamble, no questions, reply in the user's language."
