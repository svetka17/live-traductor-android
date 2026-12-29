package io.github.svetka17.livetraductor

import org.junit.*
import org.junit.Assert.*
import org.junit.rules.TemporaryFolder

class ConversationToolsTest {
    @get:Rule val folder = TemporaryFolder()

    @Test fun detailsAcrossLanguages() {
        val wanted = listOf("18:42:05", "4 de marzo de 2026", "1.200,50 €", "+34 612 34 56 78",
            "4 марта 2026", "12 000 рублей", "09/02/2027", "April 3, 2027", "10:30 PM", "$25.95")
        val text = "Piso 2. " + wanted.joinToString(", ")
        assertEquals(wanted, highlights(text).map { text.substring(it) }.toList())
    }

    @Test fun rollingPcmAndErasure() {
        val audio = RecentAudio(4)
        audio.append(floatArrayOf(1f, 0f, -1f), 2)
        assertArrayEquals(shortArrayOf(32767, 0), audio.snapshot())
        audio.append(floatArrayOf(-1f, 1f, 0f), 3)
        assertArrayEquals(shortArrayOf(0, -32767, 32767, 0), audio.snapshot())
        audio.erase()
        assertTrue(audio.snapshot().isEmpty())
    }

    @Test fun manualSnapshotsAreIndependentAndExcludeDrafts() {
        val p = Phrase(Key(1,1), 1, Direction(), "¡Hola!", true)
        val ready = CardData(p, 0, "Привет!", true)
        val draft = CardData(p.copy(final = false, text = "partial"), 0)
        val text = transcript(listOf(ready, draft))
        assertTrue(text.contains("ES  ¡Hola!\nRU  Привет!"))
        assertFalse(text.contains("partial"))
        val archive = Archive(folder.root)
        val a = archive.save(text)
        val b = archive.save(text)
        assertNotEquals(a, b)
        assertTrue(a.delete())
        assertEquals(text, Archive(folder.root).entries().single().readText())
    }

    @Test fun languageChangesOnPauseAndKeysStayDistinct() {
        val langs = mutableListOf<Lang>()
        val lid = object : LanguageDetector {
            override fun voiced(samples: FloatArray, size: Int) = samples[size-1] != 0f
            override fun detect(samples: FloatArray, size: Int, pair: Direction, finalAttempt: Boolean) =
                if (samples[0] > 0) Lang.ES else Lang.RU
            override fun close() {}
        }
        var frames = 0
        val asr = object : SpeechRecognizer {
            override fun start(lang: Lang): Int { langs += lang; return 3200 }
            override fun push(pcm: FloatArray, count: Int): String { frames += count; return "[]" }
            override fun finish() = """[{"type":"commit","words":[{"text":"OK","start":0,"end":0.2}]}]"""
            override fun close() {}
        }
        val phrases = mutableListOf<Phrase>()
        val turns = Turns(7, Direction(), asr, lid, {}) { p, _ -> phrases += p }
        val n = turns.start()
        repeat(13) { turns.push(FloatArray(n) { 1f }, n, 0) }
        turns.push(FloatArray(n), n, 0)
        turns.push(FloatArray(418) { -1f }, 418, 0)
        turns.finish()
        assertEquals(14*n+418, frames)
        assertEquals(listOf(Lang.ES, Lang.RU), langs)
        assertEquals(langs, phrases.map { it.pair.from })
        assertEquals(2, phrases.map { it.key }.distinct().size)
    }

    @Test fun weakRussianFirstDespiteSpanishSelection() {
        for (blocks in listOf(6, 13, 19)) {
            val attempts = mutableListOf<Boolean>()
            val lid = object : LanguageDetector {
                override fun voiced(samples: FloatArray, size: Int) = true
                override fun detect(samples: FloatArray, size: Int, pair: Direction, finalAttempt: Boolean): Lang? {
                    attempts += finalAttempt
                    return if (finalAttempt) Lang.RU else null
                }
                override fun close() {}
            }
            var frames = 0
            val asr = object : SpeechRecognizer {
                override fun start(lang: Lang): Int { assertEquals(Lang.RU, lang); return 5120 }
                override fun push(pcm: FloatArray, count: Int): String { frames += count; return "[]" }
                override fun finish() = """[{"type":"commit","words":[{"text":"Привет","start":0,"end":0.3}]}]"""
                override fun close() {}
            }
            val results = mutableListOf<Phrase>()
            val turns = Turns(9, Direction(Lang.ES, Lang.RU), asr, lid, {}) { p, _ -> results += p }
            val n = turns.start()
            repeat(blocks) { turns.push(FloatArray(n), n, 0) }
            turns.finish()
            assertEquals(if (blocks < 12) listOf(true) else listOf(false, true), attempts)
            assertEquals(blocks*n, frames)
            assertEquals(Direction(Lang.RU, Lang.ES), results.single().pair)
        }
    }
}
