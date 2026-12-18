package eu.chezmaurice.core

import android.media.MediaExtractor
import android.media.MediaFormat
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import eu.chezmaurice.core.dictation.AacWriter
import org.junit.runner.RunWith
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sin
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** The recording of a live dictation, written as AAC by the device's own encoder. */
@RunWith(AndroidJUnit4::class)
class AacWriterDeviceTest {
    private val cache get() = InstrumentationRegistry.getInstrumentation().targetContext.cacheDir

    /** [seconds] of a 440 Hz tone, 16 kHz mono 16-bit. */
    private fun tone(seconds: Int): ByteArray {
        val samples = seconds * 16_000
        val buffer = ByteBuffer.allocate(samples * 2).order(ByteOrder.LITTLE_ENDIAN)
        for (i in 0 until samples) buffer.putShort((sin(2 * PI * 440 * i / 16_000) * 12_000).toInt().toShort())
        return buffer.array()
    }

    @Test fun aMinuteOfSoundIsAnMp4AFractionOfItsSize() {
        val file = File.createTempFile("aac-test", ".m4a", cache)
        val pcm = tone(60)
        val writer = AacWriter(file)
        // As the microphone hands it over: a tenth of a second at a time.
        var offset = 0
        while (offset < pcm.size) {
            val n = minOf(3200, pcm.size - offset)
            writer.write(pcm.copyOfRange(offset, offset + n), n)
            offset += n
        }
        assertTrue(writer.finish())

        assertTrue(file.length() in 100_000..400_000, "size ${file.length()}")
        val extractor = MediaExtractor().apply { setDataSource(file.absolutePath) }
        assertEquals(1, extractor.trackCount)
        val format = extractor.getTrackFormat(0)
        assertEquals(MediaFormat.MIMETYPE_AUDIO_AAC, format.getString(MediaFormat.KEY_MIME))
        assertEquals(16_000, format.getInteger(MediaFormat.KEY_SAMPLE_RATE))
        assertEquals(1, format.getInteger(MediaFormat.KEY_CHANNEL_COUNT))
        val seconds = format.getLong(MediaFormat.KEY_DURATION) / 1_000_000.0
        assertTrue(abs(seconds - 60) < 0.5, "duration $seconds")
        extractor.release()
        file.delete()
    }

    @Test fun nothingSaidIsNoFileToSend() {
        val file = File.createTempFile("aac-test", ".m4a", cache)
        val writer = AacWriter(file)
        writer.finish()
        writer.discard()
        assertFalse(file.exists())
    }
}
