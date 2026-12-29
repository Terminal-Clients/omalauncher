package dev.omalauncher.storage

import java.util.Locale

object MemoryLinks {
    private val stopWords =
        setOf(
            "this", "that", "with", "from", "have", "will", "your", "what", "when", "they", "them", "were", "been",
            "into", "about", "there", "their", "which", "would", "could", "should", "just", "like", "more", "some",
            "very", "also", "than", "then", "only", "over", "such", "each", "most", "other", "must", "these",
            "это", "как", "что", "для", "или", "при", "его", "она", "они", "оно", "все", "быть", "был", "была",
            "были", "есть", "так", "уже", "ещё", "еще", "только", "очень", "когда", "этот", "эта", "эти",
        )

    fun words(text: String): Set<String> =
        Regex("[\\p{L}\\p{N}]{4,}")
            .findAll(text.lowercase(Locale.ROOT))
            .map { it.value }
            .filter { it !in stopWords }
            .toSet()

    fun related(
        all: List<MemoryStore.Entry>,
        target: MemoryStore.Entry,
        limit: Int = 3,
    ): List<MemoryStore.Entry> {
        val mine = words(runCatching { target.text }.getOrDefault(""))
        if (mine.isEmpty()) return emptyList()
        return all
            .filter { it.id != target.id }
            .map { entry -> entry to words(runCatching { entry.text }.getOrDefault("")).count { it in mine } }
            .filter { it.second > 0 }
            .sortedByDescending { it.second }
            .take(limit)
            .map { it.first }
    }
}
