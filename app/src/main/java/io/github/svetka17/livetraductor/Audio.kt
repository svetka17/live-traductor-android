package io.github.svetka17.livetraductor

import android.annotation.SuppressLint
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import android.os.Build
import android.os.Process
import java.util.concurrent.ArrayBlockingQueue
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference
import kotlin.concurrent.thread
import kotlin.math.*

fun interface SampleSink { operator fun invoke(sample: Float) }

interface AudioSource {
    fun capture(stop: AtomicBoolean, sample: SampleSink)
}

/** A windowed low-pass FIR before decimation. Filter history and fractional phase survive reads. */
class Mono16(private val rate: Int) {
    private var phase = 0
    private var cursor = 0
    private val ring = FloatArray(31)
    private val filter = FloatArray(ring.size) { i ->
        val x = i - 15
        val edge = 7200.0 / rate
        val sinc = if (x == 0) 2 * edge else sin(2 * PI * edge * x) / (PI * x)
        (sinc * (0.54 + 0.46 * cos(PI * x / 15))).toFloat()
    }.also { taps ->
        val gain = taps.sum()
        for (i in taps.indices) taps[i] /= gain
    }
    fun feed(input: ShortArray, count: Int, emit: SampleSink) {
        for (i in 0 until count) {
            val value = input[i] / 32768f
            if (rate == 16000) { emit(value); continue }
            ring[cursor] = value
            cursor = (cursor + 1) % ring.size
            phase += 16000
            if (phase >= rate) {
                phase -= rate
                var out = 0f
                for (j in ring.indices) out += ring[(cursor+j) % ring.size] * filter[j]
                emit(out.coerceIn(-1f, 1f))
            }
        }
    }
}

class Microphone : AudioSource {
    @SuppressLint("MissingPermission") // Activity requests permission on Start, capture handles revocation.
    private fun open(): AudioRecord {
        val mono = AudioFormat.CHANNEL_IN_MONO
        val encoding = AudioFormat.ENCODING_PCM_16BIT
        for (rate in listOf(16000, 48000, 44100)) {
            val min = AudioRecord.getMinBufferSize(rate, mono, encoding)
            if (min <= 0) continue
            val record = try {
                AudioRecord(MediaRecorder.AudioSource.VOICE_RECOGNITION, rate, mono, encoding, max(min*2, rate))
            } catch (_: IllegalArgumentException) { continue }
            if (record.state == AudioRecord.STATE_INITIALIZED) return record
            record.release()
        }
        error("AudioRecord")
    }

    override fun capture(stop: AtomicBoolean, sample: SampleSink) {
        Process.setThreadPriority(Process.THREAD_PRIORITY_AUDIO)
        val record = open()
        try {
            val filter = Mono16(record.sampleRate)
            val read = ShortArray(record.sampleRate / 50)
            if (stop.get()) return
            record.startRecording()
            var frames = 0
            while (!stop.get()) {
                check(record.recordingState == AudioRecord.RECORDSTATE_RECORDING)
                val n = record.read(read, 0, read.size, AudioRecord.READ_BLOCKING)
                check(n > 0)
                filter.feed(read, n, sample)
                if (Build.VERSION.SDK_INT >= 29 && ++frames % 10 == 0)
                    check(record.activeRecordingConfiguration?.isClientSilenced != true)
            }
        } finally {
            try { if (record.recordingState == AudioRecord.RECORDSTATE_RECORDING) record.stop() }
            finally { record.release() }
        }
    }
}

enum class Problem { PLAYBACK, MIC, PERMISSION, GAP, ASR, MT, OVERLOAD, FILE, SPACE, INVALID }
private class Overflow : RuntimeException()
private class Block(size: Int) { val samples = FloatArray(size); var count = 0 }

/** Run exclusively on the ASR executor. Stop drains the FIFO, including a short last block. */
class Session(private val asr: SpeechRecognizer, private val audio: AudioSource,
              private val detector: (() -> LanguageDetector)? = null,
              private val direction: (Direction) -> Unit = {},
              private val buffer: ((FloatArray, Int) -> Unit)? = null) {
    val stop = AtomicBoolean()
    fun run(id: Long, pair: Direction, ready: () -> Unit, emit: (Phrase, Int) -> Unit): Problem? {
        val lid = try { detector?.invoke() } catch (_: Exception) { return Problem.ASR }
        val turns = Turns(id, pair, asr, lid, direction, emit)
        val size = try { turns.start() } catch (_: Exception) { lid?.close(); return Problem.ASR }
        val error = AtomicReference<Problem?>()
        val capacity = if (lid == null) 9 else 24
        val free = ArrayBlockingQueue<Block>(capacity).apply { repeat(capacity) { add(Block(size)) } }
        val fifo = ArrayBlockingQueue<Block>(capacity + 1)
        val end = Block(0)
        val recorder = thread(name = "capture") {
            var block = free.remove()
            try {
                if (!stop.get()) {
                    ready()
                    audio.capture(stop) { value ->
                        block.samples[block.count++] = value
                        if (block.count == size) {
                            fifo.add(block)
                            block = free.poll() ?: throw Overflow()
                        }
                    }
                }
            } catch (_: Overflow) { error.set(Problem.GAP) }
            catch (_: SecurityException) { error.set(Problem.PERMISSION) }
            catch (_: Exception) { error.set(Problem.MIC) }
            finally {
                if (block.count in 1 until size) fifo.add(block)
                fifo.add(end)
            }
        }
        try {
            while (true) {
                val block = fifo.take()
                if (block === end) break
                buffer?.invoke(block.samples, block.count)
                turns.push(block.samples, block.count, fifo.size)
                block.count = 0
                free.add(block)
            }
        } catch (_: Exception) { error.set(Problem.ASR) }
        finally {
            stop.set(true)
            recorder.join()
            try {
                turns.finish()
            } catch (_: Exception) { error.set(Problem.ASR) }
            finally { lid?.close() }
        }
        return error.get()
    }
}
