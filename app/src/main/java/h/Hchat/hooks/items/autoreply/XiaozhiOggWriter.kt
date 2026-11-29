package h.Hchat.hooks.items.autoreply

import java.io.ByteArrayOutputStream
import kotlin.random.Random

/** 小智语音 Ogg/Opus 容器写入。 */
internal object XiaozhiOggWriter {
    private val OGG_CRC_TABLE = IntArray(256) { index ->
        var value = index shl 24
        repeat(8) {
            value = if ((value and 0x80000000.toInt()) != 0) {
                (value shl 1) xor 0x04C11DB7
            } else {
                value shl 1
            }
        }
        value
    }

    fun build(frames: List<ByteArray>, sampleRate: Int, channels: Int, frameDurationMs: Int): ByteArray {
        val out = ByteArrayOutputStream()
        val serial = Random.nextInt()
        var sequence = 0
        writeOggPage(
            out = out,
            headerType = 0x02,
            granulePosition = 0L,
            serial = serial,
            sequence = sequence++,
            packets = listOf(opusHead(sampleRate, channels))
        )
        writeOggPage(
            out = out,
            headerType = 0,
            granulePosition = 0L,
            serial = serial,
            sequence = sequence++,
            packets = listOf(opusTags())
        )
        var granule = 0L
        val frameSamples = (48_000L * frameDurationMs / 1000L).coerceAtLeast(960L)
        frames.forEachIndexed { index, frame ->
            granule += frameSamples
            writeOggPage(
                out = out,
                headerType = if (index == frames.lastIndex) 0x04 else 0,
                granulePosition = granule,
                serial = serial,
                sequence = sequence++,
                packets = listOf(frame)
            )
        }
        return out.toByteArray()
    }

    private fun opusHead(sampleRate: Int, channels: Int): ByteArray {
        val out = ByteArrayOutputStream()
        out.writeAscii("OpusHead")
        out.write(1)
        out.write(channels.coerceIn(1, 2))
        out.writeLe16(312)
        out.writeLe32(sampleRate.coerceAtLeast(8000))
        out.writeLe16(0)
        out.write(0)
        return out.toByteArray()
    }

    private fun opusTags(): ByteArray {
        val vendor = "Hchat Xiaozhi".toByteArray(Charsets.UTF_8)
        val out = ByteArrayOutputStream()
        out.writeAscii("OpusTags")
        out.writeLe32(vendor.size)
        out.write(vendor)
        out.writeLe32(0)
        return out.toByteArray()
    }

    private fun writeOggPage(
        out: ByteArrayOutputStream,
        headerType: Int,
        granulePosition: Long,
        serial: Int,
        sequence: Int,
        packets: List<ByteArray>
    ) {
        val segments = mutableListOf<Int>()
        packets.forEach { packet ->
            var remaining = packet.size
            while (remaining >= 255) {
                segments += 255
                remaining -= 255
            }
            segments += remaining
        }
        val page = ByteArrayOutputStream()
        page.writeAscii("OggS")
        page.write(0)
        page.write(headerType)
        page.writeLe64(granulePosition)
        page.writeLe32(serial)
        page.writeLe32(sequence)
        page.writeLe32(0)
        page.write(segments.size)
        segments.forEach { page.write(it) }
        packets.forEach { page.write(it) }
        val bytes = page.toByteArray()
        val crc = oggCrc(bytes)
        bytes[22] = (crc and 0xFF).toByte()
        bytes[23] = ((crc ushr 8) and 0xFF).toByte()
        bytes[24] = ((crc ushr 16) and 0xFF).toByte()
        bytes[25] = ((crc ushr 24) and 0xFF).toByte()
        out.write(bytes)
    }

    private fun oggCrc(bytes: ByteArray): Int {
        var crc = 0
        bytes.forEach { value ->
            crc = (crc shl 8) xor OGG_CRC_TABLE[((crc ushr 24) xor (value.toInt() and 0xFF)) and 0xFF]
        }
        return crc
    }

    private fun ByteArrayOutputStream.writeAscii(value: String) {
        write(value.toByteArray(Charsets.US_ASCII))
    }

    private fun ByteArrayOutputStream.writeLe16(value: Int) {
        write(value and 0xFF)
        write((value ushr 8) and 0xFF)
    }

    private fun ByteArrayOutputStream.writeLe32(value: Int) {
        write(value and 0xFF)
        write((value ushr 8) and 0xFF)
        write((value ushr 16) and 0xFF)
        write((value ushr 24) and 0xFF)
    }

    private fun ByteArrayOutputStream.writeLe64(value: Long) {
        for (i in 0 until 8) {
            write(((value ushr (8 * i)) and 0xFF).toInt())
        }
    }
}
