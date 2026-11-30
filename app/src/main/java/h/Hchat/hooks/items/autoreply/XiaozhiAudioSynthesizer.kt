package h.Hchat.hooks.items.autoreply

import android.content.Context
import android.os.Bundle
import h.Hchat.utils.HLog
import android.media.MediaCodec
import android.media.MediaFormat
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.ByteBuffer
import java.util.Locale
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import me.yun.silk.SilkCodec

internal data class XiaozhiVoiceSegment(
    val file: File,
    val durationMs: Int
)

/** 小智本地 TTS 与 Opus/Silk 音频合成。 */
internal object XiaozhiAudioSynthesizer {
    private const val TAG = "[Hchat:AutoReply]"
    private const val XIAOZHI_INPUT_SAMPLE_RATE = 16000
    private const val XIAOZHI_INPUT_CHANNELS = 1
    private const val XIAOZHI_INPUT_FRAME_DURATION_MS = 60
    private const val XIAOZHI_OPUS_PCM_SAMPLE_RATE = 48000
    private const val XIAOZHI_SILK_SAMPLE_RATE = 24000

    fun synthesizeQuestionOpusFrames(context: Context, question: String): List<ByteArray> {
        val dir = File(context.cacheDir, "hchat_xiaozhi_question").apply { mkdirs() }
        val wavFile = File.createTempFile("question_", ".wav", dir)
        return try {
            val wavOk = synthesizeQuestionWav(context.applicationContext, question, wavFile)
            if (!wavOk) {
                HLog.e("$TAG 小智AI文本转WAV失败: questionLen=${question.length}")
                return emptyList()
            }
            val pcm = wavToMono16kPcm(wavFile)
            if (pcm.isEmpty()) {
                HLog.e("$TAG 小智AI输入PCM为空: wavLen=${wavFile.length()} questionLen=${question.length}")
                return emptyList()
            }
            val frames = encodePcmToOpusFrames(
                pcm,
                XIAOZHI_INPUT_SAMPLE_RATE,
                XIAOZHI_INPUT_CHANNELS,
                XIAOZHI_INPUT_FRAME_DURATION_MS
            )
            frames
        } catch (t: Throwable) {
            HLog.e("$TAG 小智AI文本转音频失败: ${t.message}", t)
            emptyList()
        } finally {
            runCatching { wavFile.delete() }
        }
    }

    fun synthesizeXiaozhiReplyVoice(context: Context, text: String): XiaozhiVoiceSegment? {
        val content = text.replace("\u0000", "")
        if (content.isBlank()) return null
        val dir = File(context.cacheDir, "hchat_xiaozhi_reply").apply { mkdirs() }
        val wavFile = File.createTempFile("reply_", ".wav", dir)
        val pcmFile = File.createTempFile("reply_", ".pcm", dir)
        val silkFile = File.createTempFile("reply_", ".silk", dir)
        return try {
            if (!synthesizeQuestionWav(context.applicationContext, content, wavFile)) return null
            val pcm = wavToMono16kPcm(wavFile).takeIf { it.isNotEmpty() } ?: return null
            pcmFile.writeBytes(pcm)
            val convertResult = SilkCodec().pcmToSilk(
                pcmFile.absolutePath,
                silkFile.absolutePath,
                XIAOZHI_SILK_SAMPLE_RATE,
                XIAOZHI_INPUT_SAMPLE_RATE,
                XIAOZHI_INPUT_CHANNELS
            )
            if (convertResult == 0 && silkFile.isFile && silkFile.length() > 0L) {
                val durationMs = ((pcm.size / 2) * 1000L / XIAOZHI_INPUT_SAMPLE_RATE)
                    .coerceAtLeast(1000L)
                    .toInt()
                XiaozhiVoiceSegment(silkFile, durationMs)
            } else {
                HLog.e("$TAG 小智语音本地 TTS 转 Silk 失败: $convertResult")
                runCatching { silkFile.delete() }
                null
            }
        } catch (t: Throwable) {
            HLog.e("$TAG 小智语音本地 TTS 失败: ${t.message}", t)
            runCatching { silkFile.delete() }
            null
        } finally {
            runCatching { wavFile.delete() }
            runCatching { pcmFile.delete() }
        }
    }

    private fun synthesizeQuestionWav(context: Context, question: String, outFile: File): Boolean {
        val ready = CountDownLatch(1)
        val done = CountDownLatch(1)
        val ok = AtomicBoolean(false)
        val utteranceId = "hchat_xiaozhi_${System.nanoTime()}"
        var initStatus = TextToSpeech.ERROR
        val tts = TextToSpeech(context) { status ->
            initStatus = status
            ready.countDown()
        }
        return try {
            if (!ready.await(8, TimeUnit.SECONDS)) return false
            if (initStatus != TextToSpeech.SUCCESS) return false
            runCatching { tts.language = Locale.CHINA }
            tts.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                override fun onStart(utteranceId: String?) = Unit

                override fun onDone(utteranceId: String?) {
                    ok.set(true)
                    done.countDown()
                }

                @Deprecated("Deprecated in Java")
                override fun onError(utteranceId: String?) {
                    done.countDown()
                }

                override fun onError(utteranceId: String?, errorCode: Int) {
                    done.countDown()
                }
            })
            val result = tts.synthesizeToFile(
                question,
                Bundle().apply { putString(TextToSpeech.Engine.KEY_PARAM_UTTERANCE_ID, utteranceId) },
                outFile,
                utteranceId
            )
            if (result == TextToSpeech.ERROR) return false
            done.await(20, TimeUnit.SECONDS) && ok.get() && outFile.isFile && outFile.length() > 44L
        } finally {
            runCatching { tts.shutdown() }
        }
    }

    private fun wavToMono16kPcm(file: File): ByteArray {
        val bytes = file.readBytes()
        if (bytes.size <= 44 || String(bytes, 0, 4, Charsets.US_ASCII) != "RIFF") return ByteArray(0)
        var offset = 12
        var channels = 1
        var sampleRate = XIAOZHI_INPUT_SAMPLE_RATE
        var bitsPerSample = 16
        var dataOffset = -1
        var dataSize = 0
        while (offset + 8 <= bytes.size) {
            val id = String(bytes, offset, 4, Charsets.US_ASCII)
            val size = le32(bytes, offset + 4)
            val chunkData = offset + 8
            if (chunkData + size > bytes.size) break
            when (id) {
                "fmt " -> {
                    if (size >= 16) {
                        channels = le16(bytes, chunkData + 2).coerceAtLeast(1)
                        sampleRate = le32(bytes, chunkData + 4).coerceAtLeast(8000)
                        bitsPerSample = le16(bytes, chunkData + 14)
                    }
                }
                "data" -> {
                    dataOffset = chunkData
                    dataSize = size
                    break
                }
            }
            offset = chunkData + size + (size and 1)
        }
        if (dataOffset < 0 || dataSize <= 0 || bitsPerSample != 16) return ByteArray(0)
        val samples = dataSize / 2 / channels
        if (samples <= 0) return ByteArray(0)
        val mono = ShortArray(samples)
        var input = dataOffset
        for (i in 0 until samples) {
            var sum = 0
            repeat(channels) {
                sum += le16Signed(bytes, input)
                input += 2
            }
            mono[i] = (sum / channels).coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt()).toShort()
        }
        val resampled = if (sampleRate == XIAOZHI_INPUT_SAMPLE_RATE) {
            mono
        } else {
            resamplePcm16(mono, sampleRate, XIAOZHI_INPUT_SAMPLE_RATE)
        }
        val out = ByteArray(resampled.size * 2)
        resampled.forEachIndexed { index, sample ->
            val value = sample.toInt()
            out[index * 2] = (value and 0xFF).toByte()
            out[index * 2 + 1] = ((value ushr 8) and 0xFF).toByte()
        }
        return out
    }

    private fun resamplePcm16(input: ShortArray, inputRate: Int, outputRate: Int): ShortArray {
        if (input.isEmpty() || inputRate <= 0 || outputRate <= 0) return ShortArray(0)
        if (inputRate == outputRate) return input
        val outSize = ((input.size.toLong() * outputRate) / inputRate).coerceAtLeast(1L).toInt()
        val out = ShortArray(outSize)
        for (i in out.indices) {
            val source = i.toDouble() * inputRate / outputRate
            val left = source.toInt().coerceIn(0, input.lastIndex)
            val right = (left + 1).coerceAtMost(input.lastIndex)
            val fraction = source - left
            out[i] = (input[left] * (1.0 - fraction) + input[right] * fraction)
                .toInt()
                .coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt())
                .toShort()
        }
        return out
    }

    private fun encodePcmToOpusFrames(
        pcm: ByteArray,
        sampleRate: Int,
        channels: Int,
        frameDurationMs: Int
    ): List<ByteArray> {
        if (pcm.isEmpty()) return emptyList()
        val frameBytes = sampleRate * frameDurationMs / 1000 * channels * 2
        if (frameBytes <= 0) return emptyList()
        val paddedSize = ((pcm.size + frameBytes - 1) / frameBytes) * frameBytes
        val inputPcm = if (paddedSize == pcm.size) pcm else pcm.copyOf(paddedSize)
        val format = MediaFormat.createAudioFormat(MediaFormat.MIMETYPE_AUDIO_OPUS, sampleRate, channels).apply {
            setInteger(MediaFormat.KEY_BIT_RATE, 24000)
            setInteger(MediaFormat.KEY_MAX_INPUT_SIZE, frameBytes)
        }
        val codec = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_AUDIO_OPUS)
        val info = MediaCodec.BufferInfo()
        val frames = mutableListOf<ByteArray>()
        var inputOffset = 0
        var sawInputEos = false
        var sawOutputEos = false
        codec.configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
        codec.start()
        try {
            while (!sawOutputEos) {
                if (!sawInputEos) {
                    val inputIndex = codec.dequeueInputBuffer(10_000)
                    if (inputIndex >= 0) {
                        val inputBuffer = codec.getInputBuffer(inputIndex)
                        inputBuffer?.clear()
                        val size = (inputPcm.size - inputOffset).coerceAtMost(frameBytes)
                        if (size > 0 && inputBuffer != null) {
                            inputBuffer.put(inputPcm, inputOffset, size)
                            val ptsUs = inputOffset / (channels * 2) * 1_000_000L / sampleRate
                            codec.queueInputBuffer(inputIndex, 0, size, ptsUs, 0)
                            inputOffset += size
                        } else {
                            val ptsUs = inputOffset / (channels * 2) * 1_000_000L / sampleRate
                            codec.queueInputBuffer(inputIndex, 0, 0, ptsUs, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                            sawInputEos = true
                        }
                    }
                }
                when (val outputIndex = codec.dequeueOutputBuffer(info, 10_000)) {
                    MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> Unit
                    MediaCodec.INFO_TRY_AGAIN_LATER -> Unit
                    else -> if (outputIndex >= 0) {
                        val outputBuffer = codec.getOutputBuffer(outputIndex)
                        if (outputBuffer != null &&
                            info.size > 0 &&
                            (info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG) == 0
                        ) {
                            outputBuffer.position(info.offset)
                            outputBuffer.limit(info.offset + info.size)
                            val frame = ByteArray(info.size)
                            outputBuffer.get(frame)
                            frames += frame
                        }
                        if ((info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) sawOutputEos = true
                        codec.releaseOutputBuffer(outputIndex, false)
                    }
                }
            }
        } finally {
            runCatching { codec.stop() }
            runCatching { codec.release() }
        }
        return frames
    }

    private fun le16(bytes: ByteArray, offset: Int): Int =
        (bytes[offset].toInt() and 0xFF) or ((bytes[offset + 1].toInt() and 0xFF) shl 8)

    private fun le16Signed(bytes: ByteArray, offset: Int): Int = le16(bytes, offset).toShort().toInt()

    private fun le32(bytes: ByteArray, offset: Int): Int =
        (bytes[offset].toInt() and 0xFF) or
            ((bytes[offset + 1].toInt() and 0xFF) shl 8) or
            ((bytes[offset + 2].toInt() and 0xFF) shl 16) or
            ((bytes[offset + 3].toInt() and 0xFF) shl 24)
}
