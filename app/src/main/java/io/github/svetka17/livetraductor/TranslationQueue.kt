package io.github.svetka17.livetraductor

import java.util.concurrent.Executor
import java.util.ArrayDeque

data class Reply(val phrase: Phrase, val text: String, val done: Boolean = false,
                 val truncated: Boolean = false, val failed: Boolean = false)

/** One translation executor, a bounded FIFO for finals and one replaceable draft. */
class TranslationQueue(
    private val engine: TranslationEngine, private val worker: Executor,
    private val clock: () -> Long, private val publish: (Reply) -> Unit,
    private val busy: (Boolean) -> Unit
) {
    private class Work(var phrase: Phrase) { @Volatile var cancelled = false }
    private val finals = ArrayDeque<Work>()
    private var draft: Work? = null
    private var active: Work? = null
    private var running = false
    private var last: Phrase? = null
    private var sentAt = 0L
    private var cached: Reply? = null

    private fun cancelDraft() {
        draft = null
        active?.takeUnless { it.phrase.final || it.cancelled }?.let {
            it.cancelled = true
            engine.cancel()
        }
    }

    @Synchronized fun offer(p: Phrase, audioBacklog: Int = 0): Boolean {
        if (p.text.isBlank()) { cancelDraft(); last = null; return true }
        val now = clock()
        val prev = last
        if (!p.final) {
            if (finals.isNotEmpty() || active?.phrase?.final == true || audioBacklog >= 5) return true
            val interval = if (audioBacklog >= 2 || active != null) 900 else 400
            if (prev?.key == p.key && (prev.text == p.text || now - sentAt < interval)) return true
            if (p.text.split(Regex("\\s+")).count { w -> w.any { it.isLetterOrDigit() } } < 3) return true
        }
        last = p
        sentAt = now
        if (p.final) {
            val ready = cached
            if (ready != null && ready.phrase.key == p.key && ready.phrase.text == p.text) {
                cancelDraft()
                publish(ready.copy(phrase = p))
                return true
            }
            val current = active
            if (current != null && !current.cancelled && current.phrase.key == p.key && current.phrase.text == p.text) {
                current.phrase = p
                draft = null
                return true
            }
        }
        cancelDraft()
        return enqueue(p)
    }

    // Manual translations must neither reuse a cached draft nor cancel another speaker's draft.
    @Synchronized fun correct(p: Phrase) {
        require(p.final && p.text.isNotBlank())
        enqueue(p)
    }

    private fun enqueue(p: Phrase): Boolean {
        if (p.final) {
            if (finals.size >= 24) {
                publish(Reply(p, "", failed = true))
                return false
            }
            finals.addLast(Work(p))
        } else draft = Work(p)
        if (!running) {
            running = true
            busy(true)
            worker.execute(::drain)
        }
        return true
    }

    @Synchronized fun clear() {
        draft = null
        finals.clear()
        last = null
        cached = null
        active?.let { it.cancelled = true; engine.cancel() }
    }

    private fun drain() {
        while (true) {
            val job = synchronized(this) {
                val next = finals.pollFirst() ?: draft.also { draft = null }
                active = next
                if (next == null) {
                    running = false
                    busy(false)
                    return
                }
                next
            }
            val result = runCatching {
                engine.prepare()
                translateParts(job.phrase.text, job.phrase.pair, { !job.cancelled }) { text ->
                    synchronized(this) {
                        if (!job.cancelled) publish(Reply(job.phrase, text))
                        !job.cancelled
                    }
                }
            }
            synchronized(this) {
                if (!job.cancelled) {
                    val r = result.getOrNull()
                    val reply = Reply(job.phrase, r?.text.orEmpty(), true, r?.truncated == true, r == null)
                    if (r != null && !job.phrase.final) cached = reply
                    publish(reply)
                }
                active = null
            }
        }
    }

    private fun translateParts(text: String, pair: Direction, live: () -> Boolean,
                               update: (String) -> Boolean): Translation {
        check(live())
        try {
            return engine.translate(text, pair, update)
        } catch (_: OverLimit) {
            require(text.length > 1)
            val mid = text.length / 2
            val space = text.indices.filter { text[it].isWhitespace() }.minByOrNull { kotlin.math.abs(mid-it) }
            val cut = space ?: if (text[mid].isLowSurrogate()) mid-1 else mid
            require(cut > 0)
            val a = translateParts(text.take(cut).trim(), pair, live, update)
            val b = translateParts(text.drop(cut).trim(), pair, live) { update(a.text + " " + it) }
            return Translation(a.text + " " + b.text, a.truncated || b.truncated)
        }
    }
}
