package com.maxim.marquee

import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.audio.BaseAudioProcessor
import androidx.media3.common.util.UnstableApi
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.pow

/**
 * Night mode: a gentle compressor with make-up gain and a limiter, so explosions don't jump out
 * and whispers don't disappear. On 5.1/7.1 it also lifts the centre (dialogue) channel and
 * tames the subwoofer. Works on decoded audio; toggling it on or off is instant.
 */
@OptIn(UnstableApi::class)
class NightModeProcessor : BaseAudioProcessor() {
    @Volatile
    var enabled = false

    private var envelope = 0f
    private var attack = 0f
    private var release = 0f

    override fun onConfigure(inputAudioFormat: AudioProcessor.AudioFormat): AudioProcessor.AudioFormat {
        if (inputAudioFormat.encoding != C.ENCODING_PCM_16BIT) return AudioProcessor.AudioFormat.NOT_SET
        val sr = inputAudioFormat.sampleRate.coerceAtLeast(8000).toFloat()
        attack = exp(-1f / (0.004f * sr))
        release = exp(-1f / (0.300f * sr))
        return inputAudioFormat
    }

    override fun queueInput(inputBuffer: ByteBuffer) {
        val size = inputBuffer.remaining()
        if (size == 0) return
        val out = replaceOutputBuffer(size)
        if (!enabled) {
            out.put(inputBuffer)
            out.flip()
            return
        }
        val input = inputBuffer.order(ByteOrder.nativeOrder())
        val ch = inputAudioFormat.channelCount.coerceAtLeast(1)
        // Android's channel order for 5.1 / 7.1: FL, FR, FC, LFE, BL, BR (, SL, SR).
        val surround = ch >= 6
        val frames = size / (2 * ch)
        val frame = FloatArray(ch)
        repeat(frames) {
            var peak = 0f
            for (c in 0 until ch) {
                var v = input.short / 32768f
                if (surround && c == 2) v *= 1.41f // dialogue +3 dB
                if (surround && c == 3) v *= 0.5f // subwoofer -6 dB
                frame[c] = v
                if (!(surround && c == 3)) peak = maxOf(peak, abs(v))
            }
            envelope = if (peak > envelope) attack * envelope + (1 - attack) * peak else release * envelope + (1 - release) * peak
            // 3.5:1 above -18 dBFS, then +7 dB make-up.
            val threshold = 0.126f
            val gain = if (envelope > threshold) (threshold * (envelope / threshold).pow(1f / 3.5f)) / envelope else 1f
            val total = gain * 2.24f
            for (c in 0 until ch) {
                val v = (frame[c] * total).coerceIn(-0.97f, 0.97f)
                out.putShort((v * 32767f).toInt().toShort())
            }
        }
        // Any odd trailing bytes (shouldn't happen) are passed through untouched.
        while (input.hasRemaining()) out.put(input.get())
        out.flip()
    }

    override fun onFlush() {
        envelope = 0f
    }

    override fun onReset() {
        envelope = 0f
    }
}

/**
 * Decoded 5.1 / 7.1 sound folded to stereo by the app instead of by Android. Android's own
 * downmix lowers the level a lot to be safe (dialogue ends up quiet on TV speakers); this one keeps
 * the voices at full level (centre channel into both sides), adds the surrounds, and uses a soft
 * limiter instead of turning everything down, so loud scenes don't distort.
 */
@OptIn(UnstableApi::class)
class StereoDownmixProcessor : BaseAudioProcessor() {
    @Volatile
    var enabled = true

    override fun onConfigure(inputAudioFormat: AudioProcessor.AudioFormat): AudioProcessor.AudioFormat {
        val ch = inputAudioFormat.channelCount
        if (!enabled || inputAudioFormat.encoding != C.ENCODING_PCM_16BIT || (ch != 6 && ch != 8)) {
            return AudioProcessor.AudioFormat.NOT_SET
        }
        return AudioProcessor.AudioFormat(inputAudioFormat.sampleRate, 2, C.ENCODING_PCM_16BIT)
    }

    private fun soft(x: Float): Float {
        val a = abs(x)
        if (a <= 0.85f) return x
        // Above 85 %: bend smoothly towards full scale instead of clipping.
        val over = (a - 0.85f) / 0.15f
        val y = 0.85f + 0.15f * (over / (1f + over))
        return if (x < 0) -y else y
    }

    private var samples = ShortArray(0)
    private var mixed = ShortArray(0)

    override fun queueInput(inputBuffer: ByteBuffer) {
        val ch = inputAudioFormat.channelCount
        val frames = inputBuffer.remaining() / (2 * ch)
        if (frames == 0) return
        // Read the whole buffer in one go and write it in one go (much cheaper than one sample
        // at a time, which matters while the player catches up after a skip).
        val n = frames * ch
        if (samples.size < n) samples = ShortArray(n)
        if (mixed.size < frames * 2) mixed = ShortArray(frames * 2)
        inputBuffer.order(ByteOrder.nativeOrder()).asShortBuffer().get(samples, 0, n)
        inputBuffer.position(inputBuffer.position() + n * 2)
        val k = 1f / 32768f
        // Android / FFmpeg order: FL, FR, FC, LFE, BL, BR (, SL, SR).
        var i = 0
        var o = 0
        repeat(frames) {
            val centre = 0.707f * samples[i + 2] * k
            val lfe = 0.3f * samples[i + 3] * k
            var l = samples[i] * k + centre + lfe + 0.6f * samples[i + 4] * k
            var r = samples[i + 1] * k + centre + lfe + 0.6f * samples[i + 5] * k
            if (ch == 8) {
                l += 0.6f * samples[i + 6] * k
                r += 0.6f * samples[i + 7] * k
            }
            mixed[o++] = (soft(l) * 32767f).toInt().toShort()
            mixed[o++] = (soft(r) * 32767f).toInt().toShort()
            i += ch
        }
        val out = replaceOutputBuffer(frames * 4)
        out.order(ByteOrder.nativeOrder()).asShortBuffer().put(mixed, 0, frames * 2)
        out.position(frames * 4)
        out.flip()
    }
}


/**
 * Independent Dialogue Boost (+3 / +6 dB on centre channel or gentle vocal emphasis on stereo)
 * and Volume Gain (0..+9 dB with soft limiting), so quiet broadcasts and web rips are clear
 * without compressing the whole dynamic range like Night Mode does.
 */
@OptIn(UnstableApi::class)
class DialogueGainProcessor : BaseAudioProcessor() {
    /** 0 = off, 1 = +3 dB, 2 = +6 dB */
    @Volatile
    var dialogueBoost = 0

    /** 0, 3, 6, 9 dB overall volume boost */
    @Volatile
    var gainDb = 0

    private var samples = ShortArray(0)

    override fun onConfigure(inputAudioFormat: AudioProcessor.AudioFormat): AudioProcessor.AudioFormat {
        if (inputAudioFormat.encoding != C.ENCODING_PCM_16BIT) return AudioProcessor.AudioFormat.NOT_SET
        return inputAudioFormat
    }

    private fun softClip(x: Float): Float {
        val a = abs(x)
        if (a <= 0.88f) return x
        val over = (a - 0.88f) / 0.12f
        val y = 0.88f + 0.12f * (over / (1f + over))
        return if (x < 0f) -y else y
    }

    override fun queueInput(inputBuffer: ByteBuffer) {
        val size = inputBuffer.remaining()
        if (size == 0) return
        val db = dialogueBoost
        val gb = gainDb
        if (db == 0 && gb == 0) {
            val out = replaceOutputBuffer(size)
            out.put(inputBuffer)
            out.flip()
            return
        }
        val ch = inputAudioFormat.channelCount.coerceAtLeast(1)
        val frames = size / (2 * ch)
        if (frames == 0) return
        val n = frames * ch
        if (samples.size < n) samples = ShortArray(n)
        inputBuffer.order(ByteOrder.nativeOrder()).asShortBuffer().get(samples, 0, n)
        inputBuffer.position(inputBuffer.position() + n * 2)

        val masterGain = 10f.pow(gb / 20f)
        val centerGain = when (db) {
            1 -> 1.41f
            2 -> 1.99f
            else -> 1f
        }
        val surround = ch >= 6
        val k = 1f / 32768f
        var idx = 0
        repeat(frames) {
            if (surround) {
                for (c in 0 until ch) {
                    var v = samples[idx + c] * k * masterGain
                    if (c == 2) v *= centerGain
                    samples[idx + c] = (softClip(v) * 32767f).toInt().toShort()
                }
            } else if (ch == 2 && db > 0) {
                val l = samples[idx] * k
                val r = samples[idx + 1] * k
                val mid = (l + r) * 0.5f * centerGain
                val side = (l - r) * 0.5f
                samples[idx] = (softClip((mid + side) * masterGain) * 32767f).toInt().toShort()
                samples[idx + 1] = (softClip((mid - side) * masterGain) * 32767f).toInt().toShort()
            } else {
                for (c in 0 until ch) {
                    val v = samples[idx + c] * k * masterGain * centerGain
                    samples[idx + c] = (softClip(v) * 32767f).toInt().toShort()
                }
            }
            idx += ch
        }
        val out = replaceOutputBuffer(n * 2)
        out.order(ByteOrder.nativeOrder()).asShortBuffer().put(samples, 0, n)
        out.position(n * 2)
        out.flip()
    }
}

/**
 * Positive PCM audio delay (0..600 ms) for lip-sync adjustment with soundbars or Bluetooth speakers.
 */
@OptIn(UnstableApi::class)
class AudioDelayProcessor : BaseAudioProcessor() {
    @Volatile
    var delayMs = 0

    private var ring = ByteArray(0)
    private var writePos = 0
    private var readPos = 0
    private var buffered = 0
    private var lastDelayMs = 0

    override fun onConfigure(inputAudioFormat: AudioProcessor.AudioFormat): AudioProcessor.AudioFormat {
        if (inputAudioFormat.encoding != C.ENCODING_PCM_16BIT) return AudioProcessor.AudioFormat.NOT_SET
        val frameBytes = inputAudioFormat.channelCount.coerceAtLeast(1) * 2
        val maxBytes = ((inputAudioFormat.sampleRate.coerceAtLeast(8000) * 650L) / 1000L).toInt() * frameBytes
        ring = ByteArray(maxBytes.coerceAtLeast(frameBytes * 16))
        resetRing()
        return inputAudioFormat
    }

    private fun resetRing() {
        writePos = 0
        readPos = 0
        buffered = 0
        lastDelayMs = 0
    }

    override fun queueInput(inputBuffer: ByteBuffer) {
        val size = inputBuffer.remaining()
        if (size == 0) return
        val targetMs = delayMs.coerceIn(0, 600)
        if (targetMs == 0 || ring.isEmpty()) {
            if (buffered > 0) resetRing()
            val out = replaceOutputBuffer(size)
            out.put(inputBuffer)
            out.flip()
            return
        }
        val frameBytes = inputAudioFormat.channelCount.coerceAtLeast(1) * 2
        val targetBytes = (((inputAudioFormat.sampleRate.toLong() * targetMs) / 1000L).toInt() * frameBytes)
            .coerceIn(0, ring.size - frameBytes)
        if (targetMs != lastDelayMs) {
            resetRing()
            lastDelayMs = targetMs
        }
        val out = replaceOutputBuffer(size)
        val src = ByteArray(size)
        inputBuffer.get(src)
        var i = 0
        while (i < size) {
            if (buffered < targetBytes) {
                ring[writePos] = src[i]
                writePos = (writePos + 1) % ring.size
                buffered++
                out.put(0.toByte())
            } else {
                ring[writePos] = src[i]
                writePos = (writePos + 1) % ring.size
                out.put(ring[readPos])
                readPos = (readPos + 1) % ring.size
            }
            i++
        }
        out.flip()
    }

    override fun onFlush() = resetRing()
    override fun onReset() = resetRing()
}
