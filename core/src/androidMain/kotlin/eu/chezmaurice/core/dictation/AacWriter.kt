package eu.chezmaurice.core.dictation

import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaFormat
import android.media.MediaMuxer
import java.io.File

/**
 * Writes 16 kHz mono 16-bit PCM, as it comes from the microphone, as AAC in an
 * MP4 (~32 kbit/s): what a plain recording is, and what the iOS app sends
 * (`audio/mp4`). For the live way of dictating, where the sound is read as PCM
 * to be streamed and the whole recording still goes to the household at the
 * stop: about 0.25 MB a minute instead of 1.9 as a WAV.
 *
 * [write] and [finish] are called from one thread at a time. Anything the
 * encoder refuses throws: the caller keeps the PCM and falls back on a WAV.
 */
class AacWriter(private val out: File) {
    private val codec = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_AUDIO_AAC).apply {
        configure(
            MediaFormat.createAudioFormat(MediaFormat.MIMETYPE_AUDIO_AAC, SAMPLE_RATE, 1).apply {
                setInteger(MediaFormat.KEY_AAC_PROFILE, MediaCodecInfo.CodecProfileLevel.AACObjectLC)
                setInteger(MediaFormat.KEY_BIT_RATE, 32_000)
                setInteger(MediaFormat.KEY_MAX_INPUT_SIZE, 16_384)
            },
            null, null, MediaCodec.CONFIGURE_FLAG_ENCODE,
        )
        start()
    }
    private val muxer = MediaMuxer(out.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
    private val info = MediaCodec.BufferInfo()
    private var track = -1
    private var fedBytes = 0L
    private var closed = false

    /** The next [count] bytes of sound. */
    fun write(pcm: ByteArray, count: Int = pcm.size) {
        feed(pcm, count, end = false)
        drain(toEnd = false)
    }

    /** Ends the file; true when it holds sound. The writer is done either way. */
    fun finish(): Boolean {
        if (closed) return false
        return try {
            feed(ByteArray(0), 0, end = true)
            drain(toEnd = true)
            val wrote = track >= 0
            if (wrote) muxer.stop()
            wrote
        } finally {
            release()
        }
    }

    /** Gives the encoder up and removes the file. */
    fun discard() {
        release()
        out.delete()
    }

    private fun release() {
        if (closed) return
        closed = true
        runCatching { codec.stop() }
        runCatching { codec.release() }
        runCatching { muxer.release() }
    }

    private fun feed(pcm: ByteArray, count: Int, end: Boolean) {
        var offset = 0
        var waited = 0
        do {
            val index = codec.dequeueInputBuffer(10_000)
            if (index < 0) {
                // The encoder is full: make room, and give up after two seconds of it.
                check(++waited < 200) { "the AAC encoder takes no more sound" }
                drain(toEnd = false)
                continue
            }
            val buffer = codec.getInputBuffer(index) ?: error("no input buffer")
            buffer.clear()
            val take = minOf(count - offset, buffer.remaining())
            buffer.put(pcm, offset, take)
            val last = end && offset + take >= count
            codec.queueInputBuffer(index, 0, take, fedBytes * 1_000_000L / BYTES_PER_SECOND, if (last) MediaCodec.BUFFER_FLAG_END_OF_STREAM else 0)
            fedBytes += take
            offset += take
        } while (offset < count)
    }

    private fun drain(toEnd: Boolean) {
        var idle = 0
        while (true) {
            val index = codec.dequeueOutputBuffer(info, if (toEnd) 10_000 else 0)
            when {
                index == MediaCodec.INFO_TRY_AGAIN_LATER -> {
                    if (!toEnd) return
                    check(++idle < 500) { "the AAC encoder did not finish" }
                }
                index == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                    track = muxer.addTrack(codec.outputFormat)
                    muxer.start()
                }
                index >= 0 -> {
                    val buffer = codec.getOutputBuffer(index) ?: error("no output buffer")
                    // The codec's own header is in the track's format already.
                    if (info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG != 0) info.size = 0
                    if (info.size > 0 && track >= 0) {
                        buffer.position(info.offset)
                        buffer.limit(info.offset + info.size)
                        muxer.writeSampleData(track, buffer, info)
                    }
                    codec.releaseOutputBuffer(index, false)
                    if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) return
                }
            }
        }
    }

    private companion object {
        const val SAMPLE_RATE = 16_000
        const val BYTES_PER_SECOND = SAMPLE_RATE * 2
    }
}
