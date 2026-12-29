package dev.omalauncher.ui.memory

import android.content.Context
import dev.omalauncher.Runtime
import dev.omalauncher.storage.MemoryStore
import dev.omalauncher.storage.PhoneStorage
import dev.omalauncher.widgets.lang.Json
import java.io.File

object PrecogDigest {
    suspend fun build(
        context: Context,
        runtime: Runtime,
        store: MemoryStore,
        limit: Int = 9000,
    ): String {
        val out = StringBuilder()
        val notes = store.list().take(20)
        if (notes.isNotEmpty()) {
            out.appendLine("## Memory")
            for (note in notes) {
                val text = runCatching { note.text }.getOrNull().orEmpty().trim().replace('\n', ' ').take(700)
                out.appendLine("- ${note.title} (${note.id}): $text")
                if (out.length >= limit) return out.toString().take(limit)
            }
        }
        val files = recentFiles()
        if (files.isNotEmpty()) {
            out.appendLine("## Files")
            for (file in files) {
                val text = runCatching { file.readText().take(1000) }.getOrNull().orEmpty().trim().replace('\n', ' ')
                if (text.isNotEmpty()) out.appendLine("- ${file.name} (${file.path}): $text")
                if (out.length >= limit) return out.toString().take(limit)
            }
        }
        val docs = recentDocs(context, runtime)
        if (docs.isNotEmpty()) {
            out.appendLine("## Phone folders")
            for (doc in docs) {
                if (out.length >= limit) return out.toString().take(limit)
                out.appendLine("- ${doc.first}: ${doc.second}")
            }
        }
        val events = runCatching { runtime.calendar.read(14, 20) }.getOrNull()
        if (!events.isNullOrEmpty()) {
            out.appendLine("## Calendar")
            for (event in events) {
                val text = Json.write(event)?.replace('\n', ' ')?.take(400).orEmpty()
                if (text.isNotEmpty()) out.appendLine("- $text")
                if (out.length >= limit) return out.toString().take(limit)
            }
        }
        return out.toString().ifBlank { "No saved memory, files, folders or calendar events yet." }.take(limit)
    }

    private fun recentFiles(): List<File> {
        val root = PhoneStorage.root
        val dirs = listOf("Documents", "Download", "Notes", "Omalauncher").map { File(root, it) }
        val exts = setOf("txt", "md", "markdown", "org", "csv", "json", "log")
        return runCatching {
            dirs
                .filter { it.isDirectory }
                .flatMap { dir ->
                    dir.walkTopDown()
                        .maxDepth(2)
                        .filter { it.isFile && it.extension.lowercase() in exts && it.length() in 1..200_000 }
                        .take(50)
                        .toList()
                }.sortedByDescending { it.lastModified() }
                .take(10)
        }.getOrDefault(emptyList())
    }

    private suspend fun recentDocs(
        context: Context,
        runtime: Runtime,
    ): List<Pair<String, String>> {
        val folders = runCatching { runtime.phoneFolders.folders() }.getOrDefault(emptyList())
        if (folders.isEmpty()) return emptyList()
        val exts = setOf("txt", "md", "markdown", "org", "csv", "json", "log")
        val docs =
            runCatching {
                folders.flatMap { folder ->
                    val first = runtime.phoneFolders.list(folder.root)
                    first.flatMap { doc ->
                        if (doc.isDir) runCatching { runtime.phoneFolders.list(doc) }.getOrDefault(emptyList()) else listOf(doc)
                    } + first
                }.filter { !it.isDir && it.name.substringAfterLast('.', "").lowercase() in exts && it.size in 1..200_000 }
                    .distinctBy { it.uri }
                    .sortedByDescending { it.modified }
                    .take(8)
            }.getOrDefault(emptyList())
        return docs.mapNotNull { doc ->
            val text =
                runCatching {
                    context.contentResolver.openInputStream(doc.uri)?.use { input ->
                        val buf = CharArray(1000)
                        val n = input.reader(Charsets.UTF_8).read(buf)
                        if (n > 0) String(buf, 0, n).trim().replace('\n', ' ') else ""
                    }
                }.getOrNull()
            if (text.isNullOrBlank()) null else "${doc.path} (${doc.name})" to text
        }
    }
}
