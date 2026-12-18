package eu.chezmaurice.maurice.platform

import android.annotation.SuppressLint
import android.media.AudioFormat
import android.media.AudioRecord
import eu.chezmaurice.core.dictation.AacWriter
import eu.chezmaurice.core.dictation.pcm16kWav
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.sqrt
import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.media.MediaRecorder
import android.os.SystemClock
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.ContextCompat
import eu.chezmaurice.core.dictation.Recording
import java.io.File

/**
 * A recording is AAC in MPEG-4, 16 kHz mono, ~32 kbit/s: what the iOS app
 * sends (`audio/mp4`). For the live way of dictating the sound is also wanted
 * as it comes: then it is read as PCM (`AudioRecord`), handed on a tenth of a
 * second at a time, and written as the same AAC meanwhile (`AacWriter`). Should
 * the device's encoder fail, the recording goes as a WAV instead.
 */
private class AndroidRecorder(private val context: Context) : Recorder {
    private var recorder: MediaRecorder? = null
    private var file: File? = null
    private var startedAt = 0L

    private var audio: AudioRecord? = null
    private var thread: Thread? = null
    private val pcm = ByteArrayOutputStream()
    private var aac: AacWriter? = null
    private var aacFile: File? = null
    @Volatile private var lastLevel = 0f

    // Where the sound cannot be read as it comes in the form the live stream takes, the plain
    // recording still is made: the text then comes at the stop alone.
    override fun start(onPcm: ((ByteArray) -> Unit)?): Boolean = (onPcm != null && startPcm(onPcm)) || startFile()

    private fun startFile(): Boolean = runCatching {
        val out = File.createTempFile("dictation", ".m4a", context.cacheDir)
        val r = MediaRecorder(context).apply {
            setAudioSource(MediaRecorder.AudioSource.VOICE_RECOGNITION)
            setOutputFormat(MediaRecorder.OutputFormat.MPEG_4)
            setAudioEncoder(MediaRecorder.AudioEncoder.AAC)
            setAudioSamplingRate(16_000)
            setAudioChannels(1)
            setAudioEncodingBitRate(32_000)
            setOutputFile(out.absolutePath)
            prepare()
            start()
        }
        recorder = r; file = out; startedAt = SystemClock.elapsedRealtime()
        true
    }.getOrElse { cancel(); false }

    @SuppressLint("MissingPermission") // asked for by rememberMicPermission before any start
    private fun startPcm(onPcm: (ByteArray) -> Unit): Boolean = runCatching {
        val least = AudioRecord.getMinBufferSize(16_000, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
        val a = AudioRecord(MediaRecorder.AudioSource.VOICE_RECOGNITION, 16_000, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT, maxOf(least, 12_800))
        check(a.state == AudioRecord.STATE_INITIALIZED)
        // What the device gives, not what was asked for: sound at another rate, in stereo or in
        // another sample format, sent as 16 kHz mono 16-bit, is heard as noise by the household
        // (a live text that describes the sound instead of writing the words, 18 December 2026).
        if (a.sampleRate != 16_000 || a.channelCount != 1 || a.audioFormat != AudioFormat.ENCODING_PCM_16BIT) {
            a.release()
            return false
        }
        a.startRecording()
        synchronized(pcm) { pcm.reset() }
        val out = File.createTempFile("dictation", ".m4a", context.cacheDir)
        aacFile = out
        aac = runCatching { AacWriter(out) }.getOrNull()
        audio = a; lastLevel = 0f
        thread = Thread {
            val buffer = ByteArray(3200) // 0.1 s
            while (audio === a) {
                val n = a.read(buffer, 0, buffer.size)
                if (n <= 0) continue
                synchronized(pcm) { pcm.write(buffer, 0, n) }
                // Compressed as it comes; an encoder that fails is given up, the PCM stays.
                aac?.let { w -> runCatching { w.write(buffer, n) }.onFailure { w.discard(); aac = null } }
                val samples = ByteBuffer.wrap(buffer, 0, n).order(ByteOrder.LITTLE_ENDIAN).asShortBuffer()
                var sum = 0.0
                for (i in 0 until samples.remaining()) { val s = samples.get(i) / 32768.0; sum += s * s }
                lastLevel = minOf(1f, (sqrt(sum / maxOf(1, samples.remaining())) * 4).toFloat())
                onPcm(buffer.copyOf(n))
            }
        }.apply { isDaemon = true; start() }
        true
    }.getOrElse { cancel(); false }

    override fun stop(): Recording? {
        audio?.let { a ->
            audio = null
            runCatching { a.stop() }
            thread?.join(500); thread = null
            a.release()
            val data = synchronized(pcm) { pcm.toByteArray().also { pcm.reset() } }
            val writer = aac; val f = aacFile
            aac = null; aacFile = null
            val compressed = writer != null && runCatching { writer.finish() }.getOrDefault(false)
            val bytes = if (compressed && f != null) runCatching { f.readBytes() }.getOrNull()?.takeIf { it.isNotEmpty() } else null
            f?.delete()
            if (data.isEmpty()) return null
            val seconds = data.size / (16_000.0 * 2)
            return if (bytes != null) Recording(bytes, "audio/mp4", seconds) else Recording(pcm16kWav(data), "audio/wav", seconds)
        }
        val r = recorder ?: return null
        val seconds = (SystemClock.elapsedRealtime() - startedAt) / 1000.0
        val ok = runCatching { r.stop() }.isSuccess
        r.release(); recorder = null
        val f = file; file = null
        if (!ok || f == null) { f?.delete(); return null }
        return Recording(f.readBytes(), "audio/mp4", seconds).also { f.delete() }
    }

    override fun cancel() {
        audio?.let { a ->
            audio = null
            runCatching { a.stop() }
            thread?.join(500); thread = null
            a.release()
            synchronized(pcm) { pcm.reset() }
            aac?.discard(); aac = null
            aacFile?.delete(); aacFile = null
        }
        runCatching { recorder?.stop() }
        recorder?.release(); recorder = null
        file?.delete(); file = null
    }

    override fun level(): Float = if (audio != null) lastLevel else (recorder?.maxAmplitude ?: 0) / 32_767f
}

@Composable
actual fun rememberRecorder(): Recorder {
    val context = LocalContext.current
    return remember { AndroidRecorder(context.applicationContext) }
}

@Composable
actual fun rememberMicPermission(onResult: (Boolean) -> Unit): () -> Unit {
    val context = LocalContext.current
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission(), onResult)
    return {
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) onResult(true)
        else launcher.launch(Manifest.permission.RECORD_AUDIO)
    }
}
