package io.github.svetka17.livetraductor

import org.json.JSONArray
import org.json.JSONObject

data class Key(val sessionId: Long, val segmentId: Int)
data class Phrase(val key: Key, val revision: Int, val pair: Direction, val text: String, val final: Boolean)
private data class Word(val text: String, val start: Double, val end: Double, val join: Boolean)
private fun JSONObject.words(name: String): List<Word> {
    val values = optJSONArray(name) ?: return emptyList()
    return List(values.length()) {
        val w = values.getJSONObject(it)
        Word(w.getString("text"), w.getDouble("start"), w.getDouble("end"), w.optBoolean("join"))
    }
}
private fun List<Word>.render() = buildString {
    for (word in this@render) {
        if (isNotEmpty() && !word.join) append(' ')
        append(word.text)
    }
}.trim()

/** TinyASR v10 may emit EOU before a later batch containing several commits and an empty partial. */
class Segments(private val sessionId: Long, private val pair: Direction) {
    private val fixed = mutableListOf<Word>()
    private var tentative = emptyList<Word>()
    private var segment = 0
    private var revision = 0
    private var shown = ""
    private var lastCommit: Word? = null
    private var boundary: Double? = null
    private var ended = false

    fun accept(json: String, finish: Boolean = false): List<Phrase> {
        if (ended) return emptyList()
        val output = mutableListOf<Phrase>()
        fun emit(text: String, final: Boolean) {
            if (text == shown && !final) return
            if (text != shown) revision++
            output += Phrase(Key(sessionId, segment), revision, pair, text, final)
            shown = text
            if (final) {
                segment++
                revision = 0
                shown = ""
            }
        }
        fun freeze(count: Int) {
            val part = fixed.subList(0, count)
            emit(part.render(), true)
            part.clear()
        }

        val events = JSONArray(json)
        var committed = false
        for (i in 0 until events.length()) {
            val event = events.getJSONObject(i)
            when (event.getString("type")) {
                "partial" -> tentative = event.words("open") + event.words("tail")
                "commit" -> {
                    tentative = emptyList()
                    for (word in event.words("words")) {
                        val prev = lastCommit
                        if (prev != null && (word.end < prev.end || word == prev)) continue
                        fixed += word
                        lastCommit = word
                        committed = true
                    }
                }
                "eou" -> boundary = if (event.getDouble("p") > 0.5) event.getDouble("at") else null
                else -> error("Unexpected recognizer event")
            }
        }
        val at = boundary
        if (at != null && (tentative.lastOrNull()?.end ?: 0.0) > at + 0.25) boundary = null
        // At 240 ms a positive EOU can still be revoked when speech resumes.
        val close = committed && boundary?.let { lastCommit!!.end <= it + 0.25 } == true
        if (committed) boundary = null
        while (fixed.isNotEmpty()) {
            var length = 0
            val split = fixed.indexOfFirst { w ->
                length += w.text.length + 1
                length >= 320 || w.text.endsWith('?') || w.text.endsWith('!') ||
                    (w.text.endsWith('.') && !w.text.endsWith("..."))
            }
            if (split < 0) break
            freeze(split + 1)
        }
        if ((finish || close) && fixed.isNotEmpty()) freeze(fixed.size)
        if (finish) {
            ended = true
            tentative = emptyList()
        }
        // An empty hypothesis retracts a false start. It never submits empty text to MT.
        emit((fixed + tentative).render(), false)
        return output
    }
}
