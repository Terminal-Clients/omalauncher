package dev.omalauncher.ui.memory

import android.content.Context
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
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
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
import java.util.Date
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

@Composable
fun PrecogPanel(
    runtime: Runtime,
    roomCards: List<String> = emptyList(),
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val store = remember { MemoryStore(LauncherData.memoryDir(context)) }
    val prefs = remember { context.getSharedPreferences("precog", Context.MODE_PRIVATE) }
    val scope = rememberCoroutineScope()
    val session = runtime.voice
    var cached by remember { mutableStateOf(prefs.getString(KEY_CARDS, "").orEmpty()) }
    var cachedAt by remember { mutableLongStateOf(prefs.getLong(KEY_AT, 0L)) }
    var pending by remember { mutableStateOf(false) }
    var collecting by remember { mutableStateOf(false) }
    var hidden by remember { mutableStateOf(prefs.getStringSet(KEY_HIDDEN, emptySet()).orEmpty()) }
    val active = session.busy || collecting
    val live = if (session.reply.isNotBlank()) session.reply else ""
    val text = if (active) live else cached
    val cards =
        remember(text, hidden, roomCards) {
            val agentCards =
                text
                    .lineSequence()
                    .map { it.trim().trimStart('-', '*', '•').trim() }
                    .filter { it.isNotEmpty() }
                    .toList()
            (roomCards + agentCards).distinct().filter { it !in hidden }
        }

    fun hide(card: String) {
        hidden = hidden + card
        prefs.edit().putStringSet(KEY_HIDDEN, hidden).apply()
    }
    val timeFormat = remember(context) { android.text.format.DateFormat.getTimeFormat(context) }

    fun scan() {
        if (session.busy || collecting) return
        collecting = true
        pending = true
        scope.launch {
            session.hush()
            val digest = runCatching { PrecogDigest.build(context, runtime, store) }.getOrDefault("")
            if (session.agent == null) session.wake()
            val asked = session.agent != null
            if (asked) session.ask("$PRECOG_PROMPT\n\nContext:\n$digest")
            if (!asked) pending = false
            collecting = false
        }
    }

    LaunchedEffect(pending, session.busy, session.transcript.size) {
        if (!pending || session.busy || collecting) return@LaunchedEffect
        val answer = session.transcript.lastOrNull { it.who == "agent" }?.text.orEmpty()
        if (answer.isNotBlank()) {
            cached = answer
            cachedAt = System.currentTimeMillis()
            prefs.edit().putString(KEY_CARDS, answer).putLong(KEY_AT, cachedAt).apply()
        }
        pending = false
    }

    LaunchedEffect(Unit) {
        delay(1500)
        if (cached.isBlank() || System.currentTimeMillis() - cachedAt >= REFRESH_MS) scan()
        while (true) {
            delay(POLL_MS)
            if (!session.busy && System.currentTimeMillis() - cachedAt >= REFRESH_MS) scan()
        }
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
                    stringResource(R.string.precog_reset),
                    Modifier
                        .clip(LauncherStyle.shape(8.dp))
                        .clickable { runtime.roomResetLayout?.invoke() }
                        .padding(horizontal = 8.dp, vertical = 4.dp),
                    style = Mono.copy(color = Palette.muted, fontSize = TextSize.Small),
                )
                BasicText(
                    "↻",
                    Modifier
                        .clip(LauncherStyle.shape(8.dp))
                        .clickable(enabled = !active) { scan() }
                        .padding(horizontal = 8.dp, vertical = 4.dp),
                    style = Mono.copy(color = Palette.muted, fontSize = TextSize.Title),
                )
            }
            if (cachedAt > 0) {
                BasicText(
                    stringResource(R.string.precog_updated, timeFormat.format(Date(cachedAt))),
                    style = Mono.copy(color = Palette.muted, fontSize = TextSize.Small),
                )
            }
            Spacer(Modifier.height(6.dp))
            if (cards.isEmpty()) {
                BasicText(
                    stringResource(if (active) R.string.voice_thinking else R.string.precog_empty),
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
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                                BasicText(
                                    stringResource(R.string.precog_save),
                                    Modifier
                                        .clip(LauncherStyle.shape(6.dp))
                                        .clickable {
                                            runCatching { store.add(card) }
                                            hide(card)
                                        }.padding(horizontal = 8.dp, vertical = 4.dp),
                                    style = Mono.copy(color = Palette.accent, fontSize = TextSize.Small),
                                )
                                BasicText(
                                    stringResource(R.string.precog_hide),
                                    Modifier
                                        .clip(LauncherStyle.shape(6.dp))
                                        .clickable { hide(card) }
                                        .padding(horizontal = 8.dp, vertical = 4.dp),
                                    style = Mono.copy(color = Palette.muted, fontSize = TextSize.Small),
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

private const val KEY_CARDS = "cards"
private const val KEY_AT = "at"
private const val KEY_HIDDEN = "hidden"
private const val REFRESH_MS = 10 * 60 * 1000L
private const val POLL_MS = 60 * 1000L

private const val PRECOG_PROMPT =
    "Precog: using the context below (the user's personal memory, recent files, phone folders and calendar), reply " +
        "with 3 to 5 short, actionable cards separated by new lines, each starting with \"- \": what matters now, " +
        "what is coming next and anything at risk. No preamble, no questions, reply in the user's language."
