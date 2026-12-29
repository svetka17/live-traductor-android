package io.github.svetka17.livetraductor

import java.util.concurrent.Executor
import org.junit.Assert.*
import org.junit.Test

class PipelineTest {
    private val pair = Direction()
    private val partial = """{"type":"partial","open":[{"text":"No","start":0,"end":0.2}],"tail":[]}"""
    private val eou = """{"type":"eou","at":1.5,"p":0.92}"""
    private val clear = """{"type":"partial","open":[],"tail":[]}"""
    private val commit = """{"type":"commit","words":[{"text":"No","start":0,"end":0.3}]}"""
    private val rest = """{"type":"commit","words":[{"text":"gracias","start":0.4,"end":0.8},{"text":"!","start":0.8,"end":0.9,"join":true}]}"""

    @Test fun eouDelayedAcrossCallsGroupsTwoCommits() {
        val s = Segments(4, pair)
        val p = s.accept("[$partial]").single()
        assertTrue(s.accept("[$eou]").isEmpty())
        val result = s.accept("[$commit,$rest,$clear]").single()
        assertEquals(p.key, result.key)
        assertTrue(result.final)
        assertEquals("No gracias!", result.text)
        assertTrue(s.accept("[]", true).isEmpty())
        assertTrue(s.accept("[$commit]", true).isEmpty())
    }

    @Test fun repeatedPartialAndShortPause() {
        val s = Segments(4, pair)
        s.accept("[$partial]")
        assertTrue(s.accept("[$partial]").isEmpty())
        val next = s.accept("[${eou.replace("0.92", "0.5")},$commit,$commit,$clear]")
        assertTrue(next.isEmpty())
        assertEquals("No", s.accept("[]", true).single().text)
    }

    @Test fun monologueIsBoundedAndNoTextLost() {
        val s = Segments(9, pair)
        val words = (0..199).joinToString(",") { """{"text":"word$it","start":$it,"end":${it+1}}""" }
        val out = s.accept("""[{"type":"commit","words":[$words]}]""", true)
        assertTrue(out.size > 3 && out.all { it.final && it.text.length < 335 })
        assertEquals((0..199).joinToString(" ") { "word$it" }, out.joinToString(" ") { it.text })
    }

    @Test fun continuousResampling() {
        for (rate in listOf(16000, 44100, 48000)) {
            val samples = ShortArray(rate) { (it * 127).toShort() }
            val a = mutableListOf<Float>()
            val b = mutableListOf<Float>()
            Mono16(rate).feed(samples, samples.size) { a += it }
            val split = Mono16(rate)
            for (i in samples.indices step 103) {
                val part = samples.copyOfRange(i, minOf(i+103, samples.size))
                split.feed(part, part.size) { b += it }
            }
            assertEquals(16000, a.size)
            assertEquals(a, b)
            assertTrue(a.all { it in -1f..1f })
        }
    }

    private class Recognizer(val fail: Boolean) : SpeechRecognizer {
        var count = 0
        var finishes = 0
        override fun start(lang: Lang) = 8
        override fun push(pcm: FloatArray, count: Int): String {
            if (fail) error("native")
            this.count += count
            return "[]"
        }
        override fun finish(): String {
            finishes++
            return """[{"type":"commit","words":[{"text":"Да","start":0,"end":0.2}]}]"""
        }
        override fun close() {}
    }

    @Test fun repeatedStopDrainsRemainderAndFinishesExactlyOnceEvenOnError() {
        for (fail in listOf(false, true)) {
            val asr = Recognizer(fail)
            val audio = object : AudioSource {
                override fun capture(stop: java.util.concurrent.atomic.AtomicBoolean, sample: SampleSink) {
                    repeat(19) { sample(0.5f) }
                    stop.set(true)
                    stop.set(true)
                }
            }
            val lines = mutableListOf<Phrase>()
            val issue = Session(asr, audio).run(3, pair.swap(), {}, { p,_ -> lines += p })
            assertEquals(if (fail) Problem.ASR else null, issue)
            assertEquals(if (fail) 0 else 19, asr.count)
            assertEquals(1, asr.finishes)
            assertEquals("Да", lines.single().text)
        }
    }

    private class Fake : TranslationEngine {
        var onTranslate: () -> Unit = {}
        var cancels = 0
        var fail = false
        val seen = mutableListOf<String>()
        override fun prepare() {}
        override fun translate(text: String, pair: Direction, update: (String) -> Boolean): Translation {
            if (text.length > 32) throw OverLimit()
            seen += text
            if (fail) error("native")
            update("a")
            onTranslate()
            update("ab")
            return Translation(text.uppercase())
        }
        override fun cancel() { cancels++ }
        override fun close() {}
    }
    private val engine = Fake()
    private val pending = ArrayDeque<Runnable>()
    private val replies = mutableListOf<Reply>()
    private var now = 0L
    private val queue = TranslationQueue(engine, Executor { pending += it }, { now }, { replies += it }, {})
    private val draft = Phrase(Key(1,0), 1, pair, "uno dos tres", false)

    @Test fun lateDraftAndThreeFinals() {
        engine.onTranslate = {
            engine.onTranslate = {}
            for (i in 0..2) queue.offer(Phrase(Key(1,i), 2, pair, "final $i", true))
        }
        queue.offer(draft)
        pending.removeFirst().run()
        assertEquals(1, engine.cancels)
        assertEquals(listOf("FINAL 0","FINAL 1","FINAL 2"), replies.filter { it.done }.map { it.text })
        assertEquals(1, replies.count { !it.phrase.final })
    }
    @Test fun clearDuringCallback() {
        engine.onTranslate = { queue.clear(); replies.clear() }
        queue.offer(draft)
        pending.removeFirst().run()
        assertTrue(replies.isEmpty())
        assertEquals(1, engine.cancels)
    }
    @Test fun draftClockReuseAndOldRevision() {
        queue.offer(draft)
        pending.removeFirst().run()
        for (i in 1..4) {
            now += 100
            queue.offer(draft.copy(revision = i+1, text = draft.text + i))
        }
        pending.removeFirst().run()
        val final = draft.copy(revision = 5, text = draft.text + 4, final = true)
        queue.offer(final)
        assertEquals(2, engine.seen.size)
        assertTrue(pending.isEmpty())
        val screen = Screen(cards = listOf(CardData(final, 1)))
        assertEquals(screen, screen.receive(replies.first()))
        assertEquals(screen, screen.receive(Reply(final.copy(key = Key(2,0)), "late")))
        assertTrue(screen.receive(replies.last()).cards.single().done)
    }
    @Test fun explicitOverflowAndNativeFailure() {
        for (i in 0..24) assertEquals(i<24, queue.offer(draft.copy(key=Key(1,i), final=true)))
        engine.fail = true
        pending.removeFirst().run()
        assertEquals(25, replies.count { it.failed })
    }
    @Test fun splitLongInput() {
        val text = "uno dos tres ".repeat(20).trim()
        queue.offer(draft.copy(final=true, text=text))
        pending.removeFirst().run()
        assertEquals(text.uppercase(), replies.last().text)
    }

    @Test fun permissionRevokedAndMicLost() {
        for (permission in listOf(true, false)) {
            val asr = Recognizer(false)
            val audio = object : AudioSource {
                override fun capture(stop: java.util.concurrent.atomic.AtomicBoolean, sample: SampleSink) {
                    sample(0.1f)
                    if (permission) throw SecurityException() else error("silenced")
                }
            }
            val issue = Session(asr, audio).run(4, pair, {}, { _, _ -> })
            assertEquals(if (permission) Problem.PERMISSION else Problem.MIC, issue)
            assertEquals(1, asr.count)
            assertEquals(1, asr.finishes)
        }
    }

    @Test fun switchKeepsOldFinalWithOriginalPair() {
        val old = draft.copy(final = true)
        val new = draft.copy(key = Key(2, 0), pair = pair.swap(), final = true, text = "Да")
        queue.offer(old)
        queue.offer(new)
        pending.removeFirst().run()
        val cards = replies.fold(Screen(cards = listOf(CardData(old, 1), CardData(new, 2)))) { s, r -> s.receive(r) }.cards
        assertEquals(listOf(pair, pair.swap()), cards.map { it.phrase.pair })
        assertEquals(listOf("UNO DOS TRES", "ДА"), cards.map { it.translation })
        assertTrue(cards.all { it.done })
    }

    @Test fun overloadSuppressesDraftButKeepsFinal() {
        queue.offer(draft, audioBacklog = 6)
        assertTrue(pending.isEmpty())
        queue.offer(draft.copy(final = true), audioBacklog = 6)
        pending.removeFirst().run()
        assertTrue(replies.last().done)
    }

    @Test fun correctionPreservesDirectionAndReplacesOnlyItsOwnCard() {
        val phrase = draft.copy(final = true)
        val card = CardData(phrase, 10, "один два три", done = true)
        val other = CardData(draft.copy(key = Key(2, 0)), 20)
        val s = Screen(pair = pair.swap(), packs = setOf(Pack.MT), cards = listOf(card, other))
        assertSame(s, s.correct(other.phrase, "otro"))
        assertSame(s, s.correct(phrase, "  "))
        val waiting = s.correct(phrase, "  uno dos cuatro ")
        val request = waiting.cards.first().correction!!
        assertEquals(phrase.copy(text = "uno dos cuatro", revision = 2), request)
        assertSame(waiting, waiting.correct(phrase, "otra"))
        assertSame(waiting, waiting.receive(Reply(phrase, "late", true)))
        assertSame(waiting, waiting.receive(Reply(request, "partial")))
        queue.correct(request)
        pending.removeFirst().run()
        val result = replies.fold(waiting, Screen::receive)
        assertEquals(listOf(CardData(request, 10, "UNO DOS CUATRO", true), other), result.cards)
        assertSame(result, result.correct(phrase, "late"))
    }

    @Test fun correctionFailureKeepsBothOriginalAndEditableRetry() {
        val p = draft.copy(final = true)
        val original = CardData(p, 42, "старый перевод", done = true)
        val s = Screen(packs = setOf(Pack.MT), cards = listOf(original)).correct(p, "nuevo")
        val request = s.cards.single().correction!!
        val failure = s.receive(Reply(request, "", failed = true))
        assertEquals(original.copy(correction = request, retry = true), failure.cards.single())
        val retry = failure.correct(p, "nuevo")
        assertSame(retry, retry.receive(Reply(request, "late", true)))
        val next = retry.cards.single().correction!!
        assertEquals("новый", retry.receive(Reply(next, "новый", true)).cards.single().translation)
        val cleared = retry.copy(cards = emptyList())
        assertSame(cleared, cleared.receive(Reply(next, "late", true)))
    }

    @Test fun correctionDoesNotDiscardLiveDraft() {
        queue.offer(draft)
        val edit = draft.copy(key = Key(0, 0), final = true, text = "ayer")
        queue.correct(edit)
        pending.removeFirst().run()
        assertEquals(listOf(edit, draft), replies.filter { it.done }.map { it.phrase })
    }
}
