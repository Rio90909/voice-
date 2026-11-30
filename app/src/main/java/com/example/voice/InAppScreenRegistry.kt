package com.example.voice

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.concurrent.ConcurrentHashMap

data class VoiceClickableTarget(
    val id: String,
    val label: String,
    val aliases: List<String> = emptyList(),
    val onClick: () -> Unit
)

/**
 * Play Creator Program-compliant in-app screen registry.
 * Every VoicePilot screen registers its interactive buttons, readable text blocks, and scroll controller
 * so "tap <label>", "scroll down/up", and "read screen/book" work directly by voice inside the app.
 */
object InAppScreenRegistry {

    private val targets = ConcurrentHashMap<String, VoiceClickableTarget>()
    private val readableBlocks = ConcurrentHashMap<String, Pair<Int, String>>()

    @Volatile
    private var activeScrollHandler: ((ScrollDirection) -> Boolean)? = null

    @Volatile
    private var activeBookTextProvider: (() -> String)? = null

    private val _highlightedTargetId = MutableStateFlow<String?>(null)
    val highlightedTargetId: StateFlow<String?> = _highlightedTargetId.asStateFlow()

    private val _registeredLabels = MutableStateFlow<List<String>>(emptyList())
    val registeredLabels: StateFlow<List<String>> = _registeredLabels.asStateFlow()

    fun registerTarget(target: VoiceClickableTarget) {
        targets[target.id] = target
        publishLabels()
    }

    fun unregisterTarget(id: String) {
        targets.remove(id)
        publishLabels()
    }

    fun registerReadableText(key: String, order: Int, text: String) {
        if (text.isNotBlank()) {
            readableBlocks[key] = order to text.trim()
        }
    }

    fun unregisterReadableText(key: String) {
        readableBlocks.remove(key)
    }

    fun setScrollHandler(handler: ((ScrollDirection) -> Boolean)?) {
        activeScrollHandler = handler
    }

    fun setBookTextProvider(provider: (() -> String)?) {
        activeBookTextProvider = provider
    }

    fun findAndTap(spokenLabel: String): VoiceClickableTarget? {
        val query = spokenLabel.trim().lowercase()
        if (query.isEmpty()) return null

        val all = targets.values.toList()
        // 1. Exact label or alias match
        val exact = all.firstOrNull { t ->
            t.label.equals(query, ignoreCase = true) ||
                t.aliases.any { it.equals(query, ignoreCase = true) }
        }
        // 2. Substring / token match
        val fuzzy = exact ?: all.firstOrNull { t ->
            val labelLower = t.label.lowercase()
            labelLower.contains(query) ||
                query.contains(labelLower) ||
                t.aliases.any { alias ->
                    val a = alias.lowercase()
                    a.contains(query) || query.contains(a)
                }
        }

        if (fuzzy != null) {
            _highlightedTargetId.value = fuzzy.id
            fuzzy.onClick()
        }
        return fuzzy
    }

    fun clearHighlight() {
        _highlightedTargetId.value = null
    }

    fun performScroll(direction: ScrollDirection): Boolean {
        return activeScrollHandler?.invoke(direction) ?: false
    }

    fun getCurrentScreenText(): String {
        val sorted = readableBlocks.values.sortedBy { it.first }.map { it.second }
        return sorted.joinToString(". ")
    }

    fun getBookText(): String {
        return activeBookTextProvider?.invoke().orEmpty()
    }

    private fun publishLabels() {
        _registeredLabels.value = targets.values.map { it.label }.sorted()
    }
}
