package dev.omalauncher.storage

import java.io.File
import java.util.Locale

class MemoryStore(
    private val dir: File,
) {
    data class Entry(
        val id: String,
        val title: String,
        val updated: Long,
        val file: File,
    ) {
        val text: String get() = file.readText()
    }

    data class Hit(
        val entry: Entry,
        val snippet: String,
    )

    private val idPattern = Regex("[A-Za-z0-9][A-Za-z0-9._-]{0,120}")

    fun add(
        text: String,
        title: String? = null,
        now: Long = System.currentTimeMillis(),
    ): Entry {
        val body = text.trim()
        require(body.isNotEmpty()) { "empty note" }
        val heading = title?.trim()?.takeIf { it.isNotEmpty() } ?: body.lineSequence().firstOrNull { it.isNotBlank() }.orEmpty()
        val cleanTitle = heading.trimStart('#').trim().takeIf { it.isNotEmpty() }?.take(80) ?: "note"
        val base = "$now-${slug(cleanTitle)}"
        dir.mkdirs()
        var id = base
        var n = 2
        while (File(dir, "$id.md").exists()) id = "$base-${n++}"
        val content = if (title != null) "# $cleanTitle\n\n$body\n" else "$body\n"
        val file = File(dir, "$id.md")
        file.writeText(content)
        return Entry(id, cleanTitle, file.lastModified() / 1000, file)
    }

    fun addFile(
        name: String,
        bytes: ByteArray,
        now: Long = System.currentTimeMillis(),
    ): Entry {
        if (bytes.any { it == 0.toByte() }) throw IllegalArgumentException("$name is not a text file")
        val text = bytes.toString(Charsets.UTF_8).trim()
        require(text.isNotEmpty()) { "$name is empty" }
        return add(text, title = name, now = now)
    }

    fun list(): List<Entry> = entries().sortedByDescending { it.updated }

    fun search(
        query: String,
        limit: Int = 20,
    ): List<Hit> {
        val q = query.trim()
        if (q.isEmpty()) return emptyList()
        return entries()
            .mapNotNull { entry ->
                val text = runCatching { entry.text }.getOrNull() ?: return@mapNotNull null
                val at = text.indexOf(q, ignoreCase = true)
                if (at < 0) null else Hit(entry, snippet(text, at, q.length))
            }.sortedByDescending { it.entry.updated }
            .take(limit)
    }

    fun get(id: String): String? = file(id)?.takeIf { it.isFile }?.readText()

    fun delete(id: String): Boolean = file(id)?.delete() == true

    private fun file(id: String): File? = id.takeIf { idPattern.matches(it) }?.let { File(dir, "$it.md") }

    private fun entries(): List<Entry> =
        dir
            .listFiles { f -> f.isFile && f.name.endsWith(".md") && idPattern.matches(f.name.removeSuffix(".md")) }
            .orEmpty()
            .map { f ->
                val id = f.name.removeSuffix(".md")
                val text = runCatching { f.readText() }.getOrNull().orEmpty()
                val title =
                    text
                        .lineSequence()
                        .firstOrNull { it.isNotBlank() }
                        ?.trimStart('#')
                        ?.trim()
                        ?.takeIf { it.isNotEmpty() }
                        ?.take(80) ?: id
                Entry(id, title, f.lastModified() / 1000, f)
            }

    private fun snippet(
        text: String,
        at: Int,
        len: Int,
    ): String {
        val from = (at - 60).coerceAtLeast(0)
        val to = (at + len + 120).coerceAtMost(text.length)
        val body = text.substring(from, to).replace('\n', ' ').replace(Regex("\\s+"), " ")
        return (if (from > 0) "…" else "") + body + (if (to < text.length) "…" else "")
    }

    private fun slug(title: String): String =
        title
            .lowercase(Locale.ROOT)
            .map { if (it.isLetterOrDigit() && it.code < 128) it else '-' }
            .joinToString("")
            .replace(Regex("-+"), "-")
            .trim('-')
            .take(40)
            .ifEmpty { "note" }
}
