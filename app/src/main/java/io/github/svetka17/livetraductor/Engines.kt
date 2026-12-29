package io.github.svetka17.livetraductor

import java.io.File
import java.io.Closeable

internal fun interface Progress { fun send(bytes: ByteArray): Boolean }

private object Bridge {
    init { System.loadLibrary("live") }
    external fun loadLid(weights: ByteArray, vad: ByteArray): Long
    external fun freeLid(model: Long)
    external fun voiced(model: Long, pcm: FloatArray, size: Int): Int
    external fun detect(model: Long, pcm: FloatArray, size: Int, pair: String, finalAttempt: Boolean): String?
    external fun loadAsr(asr: String, vad: String): Long
    external fun chunk(model: Long): Int
    external fun freeAsr(model: Long)
    external fun start(model: Long, lang: String): Long
    external fun push(session: Long, pcm: FloatArray, size: Int): ByteArray?
    external fun finish(session: Long): ByteArray?
    external fun end(session: Long)
    external fun loadMt(file: String, dir: String): Long
    external fun translate(handle: Long, text: ByteArray, from: String, to: String,
                           receiver: Progress, metrics: DoubleArray): ByteArray?
    external fun cancel(handle: Long)
    external fun freeMt(handle: Long)
}

interface SpeechRecognizer : Closeable {
    fun start(lang: Lang): Int
    fun push(pcm: FloatArray, count: Int): String
    fun finish(): String
}

class Tiny(private val store: ModelStore) : SpeechRecognizer {
    private var loaded: Pack? = null
    private var model = 0L
    private var session = 0L

    override fun start(lang: Lang): Int {
        check(session == 0L)
        val pack = checkNotNull(store.available().recognizer(lang, loaded))
        if (loaded != pack) {
            close()
            model = Bridge.loadAsr(store.file(pack).path, store.file(Pack.VAD).path)
            check(model != 0L)
            loaded = pack
        }
        val ms = Bridge.chunk(model)
        check(ms in 1..2000)
        session = Bridge.start(model, lang.code)
        check(session != 0L)
        return ms * 16
    }
    override fun push(pcm: FloatArray, count: Int) =
        checkNotNull(Bridge.push(session, pcm, count)).decodeToString()

    override fun finish(): String {
        check(session != 0L)
        return try { checkNotNull(Bridge.finish(session)).decodeToString() }
        finally { Bridge.end(session); session = 0 }
    }
    override fun close() {
        check(session == 0L)
        if (model != 0L) Bridge.freeAsr(model)
        model = 0
        loaded = null
    }
}

data class Translation(val text: String, val truncated: Boolean = false,
                       val firstMs: Double = 0.0, val totalMs: Double = 0.0)
interface TranslationEngine : Closeable {
    fun prepare()
    fun translate(text: String, pair: Direction, update: (String) -> Boolean): Translation
    fun cancel()
}
class OverLimit : Exception()

class Vox(private val file: File, private val libs: String) : TranslationEngine {
    // All operations except cancel run serially on the translation worker.
    @Volatile private var handle = 0L
    val prepared get() = handle != 0L
    override fun prepare() {
        if (handle == 0L) {
            check(libs.isNotBlank())
            handle = Bridge.loadMt(file.path, libs)
            if (handle == 0L) throw InvalidPack()
        }
    }
    @Synchronized override fun cancel() { if (handle != 0L) Bridge.cancel(handle) }
    @Synchronized override fun close() {
        if (handle != 0L) Bridge.freeMt(handle)
        handle = 0L
    }
    override fun translate(text: String, pair: Direction, update: (String) -> Boolean): Translation {
        check(handle != 0L)
        val info = DoubleArray(4)
        val bytes = Bridge.translate(handle, text.encodeToByteArray(), pair.from.code, pair.to.code,
            { update(it.decodeToString()) }, info)
        if (info[0] == 5.0) throw OverLimit()
        return Translation(checkNotNull(bytes).decodeToString(), info[1] != 0.0, info[2], info[3])
    }
}

interface LanguageDetector : Closeable {
    fun voiced(samples: FloatArray, size: Int): Boolean
    fun detect(samples: FloatArray, size: Int, pair: Direction, finalAttempt: Boolean): Lang?
}

class TinyLid(store: ModelStore) : LanguageDetector {
    private val handle = Bridge.loadLid(store.file(Pack.LID).readBytes(), store.file(Pack.VAD).readBytes())
    init { check(handle != 0L) }
    override fun voiced(samples: FloatArray, size: Int): Boolean {
        val n = Bridge.voiced(handle, samples, size)
        check(n >= 0)
        return n > 0
    }
    override fun detect(samples: FloatArray, size: Int, pair: Direction, finalAttempt: Boolean): Lang? {
        val codes = "${pair.from.code},${pair.to.code}"
        val code = checkNotNull(Bridge.detect(handle, samples, size, codes, finalAttempt))
        return listOf(pair.from, pair.to).find { it.code == code }
    }
    override fun close() = Bridge.freeLid(handle)
}
