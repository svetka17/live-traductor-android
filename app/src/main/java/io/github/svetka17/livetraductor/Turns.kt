package io.github.svetka17.livetraductor

/** A fresh single-language TinyASR session per detected turn. PCM is replayed into
 * ASR after detection, so the first syllables are not lost. Manual mode streams directly. */
internal class Turns(
    private val id: Long, private val pair: Direction, private val asr: SpeechRecognizer,
    private val lid: LanguageDetector?, private val direction: (Direction) -> Unit,
    private val emit: (Phrase, Int) -> Unit
) {
    private var segments: Segments? = null
    private var offset = 0
    private var previous = pair
    private var chunk = 0
    private val window = FloatArray(if (lid != null) 16000 else 0)
    private var filled = 0
    private val prefix = FloatArray(if (lid != null) 60800 else 0)
    private var used = 0
    private var retry = false
    private var speaking = false
    private var backlog = 0

    fun start(): Int = if (lid == null) open(pair) else 3200

    private fun open(selected: Direction): Int {
        chunk = asr.start(selected.from)
        segments = Segments(id, selected)
        previous = selected
        direction(selected)
        return chunk
    }

    private var next = 0
    private fun events(json: String, end: Boolean = false) {
        for (phrase in checkNotNull(segments).accept(json, end)) {
            val key = Key(id, offset + phrase.key.segmentId)
            next = key.segmentId + 1
            emit(phrase.copy(key = key), backlog)
        }
    }

    private fun feed(data: FloatArray, size: Int) {
        if (size <= chunk) events(asr.push(data, size))
        else for (i in 0 until size step chunk) {
            val part = data.copyOfRange(i, minOf(i + chunk, size))
            events(asr.push(part, part.size))
        }
    }

    private fun identify(allowMore: Boolean = false) {
        // A leading quiet interval can leave too little speech at 2.4 s.
        val result = lid!!.detect(prefix, used, pair, finalAttempt = !allowMore)
        if (result == null && allowMore) {
            retry = true
            return
        }
        val lang = result ?: previous.from
        open(if (lang == pair.from) pair else pair.swap())
        feed(prefix, used)
        used = 0
    }

    fun push(samples: FloatArray, n: Int, pending: Int) {
        backlog = pending
        if (lid == null) return feed(samples, n)
        val keep = minOf(filled, window.size - n)
        window.copyInto(window, 0, filled - keep, filled)
        samples.copyInto(window, keep, 0, n)
        filled = keep + n
        val voiced = lid.voiced(window, filled)
        if (!speaking) {
            if (!voiced) return
            speaking = true
            window.copyInto(prefix, 0, 0, filled)
            used = filled
        } else if (segments == null) {
            samples.copyInto(prefix, used, 0, n)
            used += n
        } else feed(samples, n)
        val limit = if (retry) 57600 else 38400
        if (segments == null && (used >= limit || !voiced)) identify(voiced && !retry)
        if (!voiced) endTurn()
    }

    private fun endTurn() {
        if (segments != null) {
            try { events(asr.finish(), true) }
            finally { segments = null; offset = next }
        }
        speaking = false
        retry = false
        filled = 0
    }

    fun finish() {
        backlog = 0
        try { if (speaking && segments == null && used > 0) identify() }
        finally { endTurn() }
    }
}
