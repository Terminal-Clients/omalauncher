package dev.omalauncher.ui.memory

import android.Manifest
import android.content.ClipboardManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.omalauncher.R
import dev.omalauncher.storage.LauncherData
import dev.omalauncher.storage.MemoryLinks
import dev.omalauncher.storage.MemoryStore
import dev.omalauncher.system.hasPermission
import dev.omalauncher.ui.LauncherStyle
import dev.omalauncher.ui.Mono
import dev.omalauncher.ui.Palette
import dev.omalauncher.ui.TextSize
import dev.omalauncher.voice.Speech

@Composable
fun MemoryPanel(modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val store = remember { MemoryStore(LauncherData.memoryDir(context)) }
    var query by remember { mutableStateOf("") }
    var draft by remember { mutableStateOf("") }
    var selected by remember { mutableStateOf<MemoryStore.Entry?>(null) }
    var revision by remember { mutableIntStateOf(0) }
    val hits =
        remember(query, revision) {
            if (query.isBlank()) store.list().map { MemoryStore.Hit(it, "") } else store.search(query)
        }
    val speech = remember { Speech(context.applicationContext) }
    DisposableEffect(speech) { onDispose { speech.cancel() } }
    var micTarget by remember { mutableStateOf<String?>(null) }

    fun startMic(target: String) {
        speech.start(hold = false) { heard ->
            if (heard.isNotBlank()) {
                if (target == "draft") draft = heard.trim() else query = heard.trim()
            }
            micTarget = null
        }
    }

    val micPermission =
        rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
            if (granted) micTarget?.let(::startMic)
        }

    fun toggleMic(target: String) {
        if (speech.listening) {
            speech.stop()
            return
        }
        micTarget = target
        if (context.hasPermission(Manifest.permission.RECORD_AUDIO)) startMic(target) else micPermission.launch(Manifest.permission.RECORD_AUDIO)
    }

    fun saveClipboard() {
        val clipboard = context.getSystemService(ClipboardManager::class.java) ?: return
        val clip = clipboard.primaryClip ?: return
        if (clip.itemCount == 0) return
        val text = clip.getItemAt(0).coerceToText(context)?.toString()?.trim().orEmpty()
        if (text.isNotEmpty()) {
            store.add(text)
            revision++
        }
    }
    Box(modifier.fillMaxSize().background(Palette.background).safeDrawingPadding().padding(10.dp)) {
        val open = selected
        if (open != null) {
            val related = remember(open.id, revision) { MemoryLinks.related(store.list(), open) }
            Column(Modifier.fillMaxSize()) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    BasicText(
                        open.title,
                        Modifier.weight(1f),
                        style = Mono.copy(color = Palette.accent, fontSize = TextSize.Title),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    BasicText(
                        "×",
                        Modifier.clip(LauncherStyle.shape(8.dp)).clickable { selected = null }.padding(horizontal = 8.dp, vertical = 4.dp),
                        style = Mono.copy(color = Palette.muted, fontSize = TextSize.Title),
                    )
                }
                Spacer(Modifier.height(8.dp))
                Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
                    BasicText(open.text, style = Mono.copy(color = Palette.foreground, fontSize = TextSize.Body))
                    if (related.isNotEmpty()) {
                        Spacer(Modifier.height(12.dp))
                        BasicText(
                            stringResource(R.string.memory_related),
                            style = Mono.copy(color = Palette.muted, fontSize = TextSize.Small),
                        )
                        Spacer(Modifier.height(6.dp))
                        for (entry in related) {
                            Column(
                                Modifier
                                    .fillMaxWidth()
                                    .padding(bottom = 6.dp)
                                    .clip(LauncherStyle.shape(8.dp))
                                    .background(Palette.surface)
                                    .clickable { selected = entry }
                                    .padding(8.dp),
                            ) {
                                BasicText(
                                    entry.title,
                                    style = Mono.copy(color = Palette.foreground, fontSize = TextSize.Item),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                    }
                }
            }
        } else {
            Column(Modifier.fillMaxSize()) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    BasicText(
                        stringResource(R.string.memory_title),
                        Modifier.weight(1f),
                        style = Mono.copy(color = Palette.accent, fontSize = TextSize.Title),
                    )
                    BasicText(
                        "↻",
                        Modifier.clip(LauncherStyle.shape(8.dp)).clickable { revision++ }.padding(horizontal = 8.dp, vertical = 4.dp),
                        style = Mono.copy(color = Palette.muted, fontSize = TextSize.Title),
                    )
                }
                Spacer(Modifier.height(6.dp))
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    MemoryField(query, stringResource(R.string.memory_search), Modifier.weight(1f)) { query = it }
                    Spacer(Modifier.width(8.dp))
                    MicButton(active = speech.listening && micTarget == "search") { toggleMic("search") }
                }
                Spacer(Modifier.height(6.dp))
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    MemoryField(draft, stringResource(R.string.memory_note), Modifier.weight(1f)) { draft = it }
                    Spacer(Modifier.width(8.dp))
                    MicButton(active = speech.listening && micTarget == "draft") { toggleMic("draft") }
                    Spacer(Modifier.width(8.dp))
                    val ready = draft.isNotBlank()
                    BasicText(
                        stringResource(R.string.memory_remember),
                        Modifier
                            .clip(LauncherStyle.shape(8.dp))
                            .clickable(enabled = ready) {
                                store.add(draft)
                                draft = ""
                                revision++
                            }.background(Palette.surface)
                            .padding(horizontal = 10.dp, vertical = 8.dp),
                        style = Mono.copy(color = if (ready) Palette.accent else Palette.muted, fontSize = TextSize.Body),
                    )
                }
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Spacer(Modifier.weight(1f))
                    BasicText(
                        stringResource(R.string.files_paste_here),
                        Modifier
                            .clip(LauncherStyle.shape(8.dp))
                            .clickable { saveClipboard() }
                            .padding(horizontal = 8.dp, vertical = 6.dp),
                        style = Mono.copy(color = Palette.muted, fontSize = TextSize.Small),
                    )
                }
                Spacer(Modifier.height(8.dp))
                if (hits.isEmpty()) {
                    BasicText(
                        stringResource(R.string.memory_empty),
                        style = Mono.copy(color = Palette.muted, fontSize = TextSize.Body),
                    )
                } else {
                    LazyColumn(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        items(hits, key = { it.entry.id }) { hit ->
                            Column(
                                Modifier
                                    .fillMaxWidth()
                                    .clip(LauncherStyle.shape(8.dp))
                                    .background(Palette.surface)
                                    .clickable { selected = hit.entry }
                                    .padding(8.dp),
                            ) {
                                BasicText(
                                    hit.entry.title,
                                    style = Mono.copy(color = Palette.foreground, fontSize = TextSize.Item),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                if (hit.snippet.isNotBlank()) {
                                    BasicText(
                                        hit.snippet,
                                        style = Mono.copy(color = Palette.muted, fontSize = TextSize.Small),
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis,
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

@Composable
private fun MicButton(
    active: Boolean,
    onClick: () -> Unit,
) {
    BasicText(
        "●",
        Modifier
            .clip(LauncherStyle.shape(8.dp))
            .background(Palette.surface)
            .clickable { onClick() }
            .padding(horizontal = 10.dp, vertical = 8.dp),
        style = Mono.copy(color = if (active) Palette.red else Palette.muted, fontSize = TextSize.Title),
    )
}

@Composable
private fun MemoryField(
    value: String,
    placeholder: String,
    modifier: Modifier = Modifier,
    onChange: (String) -> Unit,
) {
    Box(modifier.clip(LauncherStyle.shape(8.dp)).background(Palette.surface).padding(horizontal = 10.dp, vertical = 8.dp)) {
        if (value.isEmpty()) {
            BasicText(placeholder, style = Mono.copy(color = Palette.muted, fontSize = TextSize.Body))
        }
        BasicTextField(
            value = value,
            onValueChange = onChange,
            textStyle = Mono.copy(color = Palette.foreground, fontSize = TextSize.Body),
            cursorBrush = SolidColor(Palette.accent),
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )
    }
}
