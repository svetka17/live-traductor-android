package io.github.svetka17.livetraductor

import android.media.*
import kotlinx.coroutines.*

internal class RecentAudio(size: Int = 15 * 16000) {
    private val data = ShortArray(size)
    private var cursor = 0
    private var count = 0
    @Synchronized fun append(samples: FloatArray, n: Int) {
        repeat(n) {
            data[cursor] = (samples[it].coerceIn(-1f, 1f) * 32767).toInt().toShort()
            cursor = (cursor + 1) % data.size
        }
        count = minOf(data.size, count + n)
    }
    @Synchronized fun snapshot() = ShortArray(count) { data[(cursor + data.size - count + it) % data.size] }
    @Synchronized fun erase() { data.fill(0); count = 0; cursor = 0 }
}

internal suspend fun playClip(samples: ShortArray) = withContext(Dispatchers.IO) {
    val player = AudioTrack.Builder().setAudioAttributes(AudioAttributes.Builder()
        .setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build())
        .setAudioFormat(AudioFormat.Builder().setSampleRate(16000).setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
            .setEncoding(AudioFormat.ENCODING_PCM_16BIT).build())
        .setTransferMode(AudioTrack.MODE_STATIC).setBufferSizeInBytes(samples.size * 2).build()
    try {
        check(player.write(samples, 0, samples.size) == samples.size)
        ensureActive()
        player.play()
        withTimeout(samples.size / 16L + 2500) {
            while (player.playbackHeadPosition < samples.size) delay(30)
        }
    } finally { player.release() }
}
