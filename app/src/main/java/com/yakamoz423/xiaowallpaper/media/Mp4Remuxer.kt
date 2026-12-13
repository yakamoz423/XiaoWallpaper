package com.yakamoz423.xiaowallpaper.media

import android.content.Context
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMuxer
import java.io.File
import java.io.FileDescriptor
import java.io.IOException
import java.io.RandomAccessFile
import java.nio.ByteBuffer

/** Copies the first video or audio track of each input into one MP4, without re-encoding. */
object Mp4Remuxer {
    fun remux(inputs: List<File>, output: FileDescriptor) {
        val extractors = mutableListOf<MediaExtractor>()
        val muxer = MediaMuxer(output, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
        try {
            var bufferSize = MIN_BUFFER
            val tracks = inputs.map { file ->
                val extractor = MediaExtractor().also(extractors::add)
                extractor.setDataSource(file.path)
                val index = (0 until extractor.trackCount).firstOrNull { i ->
                    val mime = extractor.getTrackFormat(i).getString(MediaFormat.KEY_MIME).orEmpty()
                    mime.startsWith("video/") || mime.startsWith("audio/")
                } ?: throw IOException("文件中没有音视频轨道")
                extractor.selectTrack(index)
                val format = extractor.getTrackFormat(index)
                if (format.containsKey(MediaFormat.KEY_ROTATION)) muxer.setOrientationHint(format.getInteger(MediaFormat.KEY_ROTATION))
                if (format.containsKey(MediaFormat.KEY_MAX_INPUT_SIZE)) {
                    bufferSize = maxOf(bufferSize, format.getInteger(MediaFormat.KEY_MAX_INPUT_SIZE))
                }
                extractor to muxer.addTrack(format)
            }
            muxer.start()
            val buffer = ByteBuffer.allocate(bufferSize)
            val info = MediaCodec.BufferInfo()
            val pending = tracks.toMutableList()
            while (pending.isNotEmpty()) {
                // Interleaved by time, so players can read the result front to back.
                val next = pending.minBy { it.first.sampleTime }
                val (extractor, track) = next
                val size = extractor.readSampleData(buffer, 0)
                if (size < 0) {
                    pending.remove(next)
                    continue
                }
                val sync = extractor.sampleFlags and MediaExtractor.SAMPLE_FLAG_SYNC != 0
                info.set(0, size, extractor.sampleTime, if (sync) MediaCodec.BUFFER_FLAG_KEY_FRAME else 0)
                muxer.writeSampleData(track, buffer, info)
                extractor.advance()
            }
            muxer.stop()
        } finally {
            muxer.release()
            extractors.forEach { it.release() }
        }
    }

    /** False also when the file cannot be read. */
    fun hasAudio(context: Context, path: String): Boolean {
        val extractor = MediaExtractor()
        return try {
            MediaRef.setDataSource(extractor, context, path)
            (0 until extractor.trackCount).any {
                extractor.getTrackFormat(it).getString(MediaFormat.KEY_MIME)?.startsWith("audio/") == true
            }
        } catch (_: Exception) {
            false
        } finally {
            extractor.release()
        }
    }

    /** Rewrites the creation and modification times of the movie, its tracks and their media. */
    fun setCreationTime(file: File, epochMs: Long) {
        val seconds = epochMs / 1000 + MP4_EPOCH_OFFSET
        RandomAccessFile(file, "rw").use { stampBoxes(it, 0, it.length(), seconds) }
    }

    private fun stampBoxes(raf: RandomAccessFile, start: Long, end: Long, seconds: Long) {
        var pos = start
        while (pos + 8 <= end) {
            raf.seek(pos)
            var size = raf.readInt().toLong() and 0xFFFFFFFFL
            val type = ByteArray(4).also(raf::readFully).toString(Charsets.US_ASCII)
            var header = 8L
            when (size) {
                1L -> {
                    size = raf.readLong()
                    header = 16
                }
                0L -> size = end - pos
            }
            if (size < header) return
            when (type) {
                "moov", "trak", "mdia" -> stampBoxes(raf, pos + header, pos + size, seconds)
                "mvhd", "tkhd", "mdhd" -> {
                    raf.seek(pos + header)
                    val version = raf.read()
                    raf.skipBytes(3)
                    if (version == 1) {
                        raf.writeLong(seconds)
                        raf.writeLong(seconds)
                    } else {
                        // Unsigned 32-bit; toInt keeps the bits.
                        raf.writeInt(seconds.toInt())
                        raf.writeInt(seconds.toInt())
                    }
                }
            }
            pos += size
        }
    }

    /** Seconds from 1904-01-01, the MP4 epoch, to 1970-01-01. */
    private const val MP4_EPOCH_OFFSET = 2_082_844_800L

    /** Fits a 4K HEVC keyframe; inputs that declare a larger maximum sample get that. */
    private const val MIN_BUFFER = 8 * 1024 * 1024
}
