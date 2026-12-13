package com.yakamoz423.xiaowallpaper.media

import android.content.Context
import android.graphics.SurfaceTexture
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaCodecList
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMuxer
import android.opengl.EGLSurface
import android.opengl.GLES20
import android.os.Handler
import android.os.HandlerThread
import android.view.Surface
import com.yakamoz423.xiaowallpaper.data.settings.ScaleMode
import com.yakamoz423.xiaowallpaper.wallpaper.gl.EglCore
import com.yakamoz423.xiaowallpaper.wallpaper.gl.QuadRenderer
import java.io.File
import java.util.concurrent.Semaphore
import java.util.concurrent.TimeUnit

/**
 * Renders a "ping-pong" copy of a video: every frame forward, then the same frames backwards
 * (without repeating either end), so that a plain repeat loops seamlessly.
 *
 * Decoders only run forwards, so the reverse half is assembled chunk by chunk from the end: each
 * key-frame-aligned chunk of the source is re-encoded into a temporary all-key-frame file, whose
 * frames can then be decoded individually in reverse order.
 */
object PingPongTranscoder {
    class Cancelled : Exception()

    fun transcode(context: Context, input: String, output: File, tempDir: File, isCancelled: () -> Boolean, onProgress: (Float) -> Unit) {
        val probe = probe(context, input)
        val partial = File(output.path + PARTIAL_SUFFIX)
        val callbackThread = HandlerThread("PingPongFrames").apply { start() }
        val handler = Handler(callbackThread.looper)
        val egl = EglCore(recordable = true)
        var encoder: Encoder? = null
        var source: FrameSource? = null
        var quad: QuadRenderer? = null
        try {
            val target = chooseEncoder(probe.width, probe.height)
            val pixelsPerSecond = target.width.toLong() * target.height * probe.frameRate
            // Re-encoding loses some quality, so give it headroom over the source's own bitrate.
            val sourceBitrate = if (probe.durationUs > 0) MediaRef.size(context, input) * 8.0 * 1_000_000 / probe.durationUs else 0.0
            val finalBitrate = (sourceBitrate * 1.5).coerceIn(pixelsPerSecond * 0.02, pixelsPerSecond * 0.12)
            val main = Encoder(egl, target, target.clampBitrate(finalBitrate), probe.frameRate, 1f, partial, probe.rotation)
            encoder = main
            egl.makeCurrent(main.eglSurface)
            val renderer = QuadRenderer().also { quad = it }
            val forward = FrameSource(context, input, handler).also { source = it }

            val totalWork = probe.sampleCount * 3f
            var work = 0
            fun step() {
                if (isCancelled()) throw Cancelled()
                if (++work % 10 == 0) onProgress((work / totalWork).coerceAtMost(0.99f))
            }

            val framePts = ArrayList<Long>(probe.sampleCount)
            while (true) {
                val pts = forward.next() ?: break
                if (framePts.isNotEmpty() && pts <= framePts.last()) continue
                framePts += pts
                draw(egl, renderer, forward, main, pts - framePts.first())
                step()
            }
            check(framePts.size >= 2) { "视频帧数过少" }
            val first = framePts.first()
            val last = framePts.last()
            val forwardSpan = last - first
            var lastOut = forwardSpan

            val chunkFile = File(tempDir, "pingpong_chunk.mp4")
            for ((start, end) in chunks(probe.syncTimes).asReversed()) {
                val chunkPts = ArrayList<Long>()
                Encoder(egl, target, target.clampBitrate(pixelsPerSecond * 0.4), probe.frameRate, 0f, chunkFile, 0).use { intra ->
                    forward.seek(start)
                    while (true) {
                        val pts = forward.next() ?: break
                        if (pts >= end) break
                        if (pts < start || (chunkPts.isNotEmpty() && pts <= chunkPts.last())) continue
                        chunkPts += pts
                        draw(egl, renderer, forward, intra, pts - start)
                        step()
                    }
                    intra.finish()
                }
                egl.makeCurrent(main.eglSurface)
                if (chunkPts.isEmpty()) continue

                FrameSource(context, chunkFile.path, handler).use { chunk ->
                    val times = chunk.sampleTimes()
                    for (i in times.indices.reversed()) {
                        step()
                        val original = if (times.size == chunkPts.size) chunkPts[i] else start + (times[i] - times[0])
                        if (original <= first || original >= last) continue
                        val outPts = forwardSpan + (last - original)
                        if (outPts <= lastOut) continue
                        chunk.seek(times[i])
                        var pts: Long?
                        do pts = chunk.next() while (pts != null && pts < times[i])
                        if (pts == null) continue
                        lastOut = outPts
                        draw(egl, renderer, chunk, main, outPts)
                    }
                }
                chunkFile.delete()
            }

            main.finish()
            main.close()
            encoder = null
            check(partial.renameTo(output)) { "无法保存输出文件" }
            onProgress(1f)
        } finally {
            source?.close()
            encoder?.close()
            quad?.release()
            egl.release()
            callbackThread.quitSafely()
            partial.delete()
            File(tempDir, "pingpong_chunk.mp4").delete()
        }
    }

    const val PARTIAL_SUFFIX = ".partial"

    private const val TIMEOUT_US = 10_000L
    /** Reverse chunks span at least this much of the source, rounded up to its key frames. */
    private const val CHUNK_US = 2_000_000L

    private fun draw(egl: EglCore, quad: QuadRenderer, source: FrameSource, encoder: Encoder, ptsUs: Long) {
        egl.makeCurrent(encoder.eglSurface)
        GLES20.glViewport(0, 0, encoder.width, encoder.height)
        quad.drawOes(source.texture, source.texMatrix, encoder.width, encoder.height, encoder.width, encoder.height, ScaleMode.FIT, 1f)
        egl.setPresentationTime(encoder.eglSurface, ptsUs * 1000)
        egl.swapBuffers(encoder.eglSurface)
        encoder.drain(endOfStream = false)
    }

    private fun chunks(syncTimes: List<Long>): List<Pair<Long, Long>> {
        val starts = mutableListOf(0L)
        for (t in syncTimes) if (t - starts.last() >= CHUNK_US) starts += t
        return starts.mapIndexed { i, s -> s to (starts.getOrNull(i + 1) ?: Long.MAX_VALUE) }
    }

    private class Probe(
        val width: Int,
        val height: Int,
        val rotation: Int,
        val frameRate: Int,
        val sampleCount: Int,
        val durationUs: Long,
        val syncTimes: List<Long>,
    )

    private fun probe(context: Context, path: String): Probe {
        val extractor = MediaExtractor()
        try {
            MediaRef.setDataSource(extractor, context, path)
            val track = extractor.selectVideoTrack()
            val format = extractor.getTrackFormat(track)
            val syncs = ArrayList<Long>()
            var count = 0
            var maxTime = 0L
            while (true) {
                val t = extractor.sampleTime
                if (t < 0) break
                if (extractor.sampleFlags and MediaExtractor.SAMPLE_FLAG_SYNC != 0) syncs += t
                count++
                maxTime = maxOf(maxTime, t)
                if (!extractor.advance()) break
            }
            val declaredRate = format.getNumber(MediaFormat.KEY_FRAME_RATE, 0).toFloat()
            val measuredRate = if (maxTime > 0) count * 1_000_000f / maxTime else 0f
            val rate = (if (declaredRate > 0) declaredRate else measuredRate).takeIf { it > 0 } ?: 30f
            return Probe(
                width = format.getInteger(MediaFormat.KEY_WIDTH),
                height = format.getInteger(MediaFormat.KEY_HEIGHT),
                rotation = format.getInteger(MediaFormat.KEY_ROTATION, 0),
                frameRate = rate.toInt().coerceIn(1, 120),
                sampleCount = count.coerceAtLeast(1),
                durationUs = maxTime,
                syncTimes = syncs.sorted(),
            )
        } finally {
            extractor.release()
        }
    }

    private data class EncoderTarget(val codecName: String, val mime: String, val width: Int, val height: Int, val maxBitrate: Int) {
        fun clampBitrate(bits: Double) = bits.toLong().coerceIn(200_000L, maxBitrate.toLong()).toInt()
    }

    /** Prefers hardware HEVC, then AVC, scaling down when the source exceeds the encoder's limits. */
    private fun chooseEncoder(width: Int, height: Int): EncoderTarget {
        val encoders = MediaCodecList(MediaCodecList.REGULAR_CODECS).codecInfos.filter { it.isEncoder && !it.isAlias }
        for (mime in listOf(MediaFormat.MIMETYPE_VIDEO_HEVC, MediaFormat.MIMETYPE_VIDEO_AVC)) {
            val candidates = encoders
                .filter { info -> info.supportedTypes.any { it.equals(mime, ignoreCase = true) } }
                .sortedByDescending { it.isHardwareAccelerated }
            for (info in candidates) {
                val caps = info.getCapabilitiesForType(mime).videoCapabilities ?: continue
                var scale = 1f
                while (scale > 0.2f) {
                    val w = align(width * scale, caps.widthAlignment)
                    val h = align(height * scale, caps.heightAlignment)
                    if (caps.isSizeSupported(w, h)) return EncoderTarget(info.name, mime, w, h, caps.bitrateRange.upper)
                    scale *= 0.75f
                }
            }
        }
        error("设备没有可用的视频编码器")
    }

    private fun align(value: Float, alignment: Int) = (value.toInt() / alignment * alignment).coerceAtLeast(alignment)

    private fun MediaExtractor.selectVideoTrack(): Int {
        val track = (0 until trackCount).firstOrNull {
            getTrackFormat(it).getString(MediaFormat.KEY_MIME)?.startsWith("video/") == true
        } ?: error("文件中没有视频轨道")
        selectTrack(track)
        return track
    }

    /** A MediaCodec encoder fed through an EGL window surface and muxed into an MP4 file. */
    private class Encoder(
        private val egl: EglCore,
        target: EncoderTarget,
        bitRate: Int,
        frameRate: Int,
        iFrameInterval: Float,
        file: File,
        rotation: Int,
    ) : AutoCloseable {
        val width = target.width
        val height = target.height
        private val codec = MediaCodec.createByCodecName(target.codecName)
        private val inputSurface: Surface
        val eglSurface: EGLSurface
        private val muxer = MediaMuxer(file.path, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
        private val info = MediaCodec.BufferInfo()
        private var track = -1
        private var closed = false

        init {
            val format = MediaFormat.createVideoFormat(target.mime, width, height).apply {
                setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatSurface)
                setInteger(MediaFormat.KEY_BIT_RATE, bitRate)
                setInteger(MediaFormat.KEY_FRAME_RATE, frameRate)
                setFloat(MediaFormat.KEY_I_FRAME_INTERVAL, iFrameInterval)
            }
            codec.configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
            inputSurface = codec.createInputSurface()
            codec.start()
            eglSurface = egl.createWindowSurface(inputSurface)
            if (rotation != 0) muxer.setOrientationHint(rotation)
        }

        fun drain(endOfStream: Boolean) {
            var idle = 0
            while (true) {
                val index = codec.dequeueOutputBuffer(info, if (endOfStream) TIMEOUT_US else 0)
                when {
                    index == MediaCodec.INFO_TRY_AGAIN_LATER -> if (!endOfStream || ++idle > 300) return
                    index == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                        track = muxer.addTrack(codec.outputFormat)
                        muxer.start()
                    }
                    index >= 0 -> {
                        val buffer = codec.getOutputBuffer(index)
                        val isConfig = info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG != 0
                        if (buffer != null && info.size > 0 && !isConfig && track >= 0) {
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

        fun finish() {
            codec.signalEndOfInputStream()
            drain(endOfStream = true)
        }

        override fun close() {
            if (closed) return
            closed = true
            runCatching { codec.stop() }
            codec.release()
            egl.releaseSurface(eglSurface)
            inputSurface.release()
            if (track >= 0) runCatching { muxer.stop() }
            muxer.release()
        }
    }

    /** Decodes a video file frame by frame into an OES texture. */
    private class FrameSource(context: Context, path: String, handler: Handler) : AutoCloseable {
        private val extractor = MediaExtractor()
        private val decoder: MediaCodec
        val texture = QuadRenderer.createTextureOes()
        private val surfaceTexture = SurfaceTexture(texture)
        private val surface = Surface(surfaceTexture)
        val texMatrix = FloatArray(16)
        private val frames = Semaphore(0)
        private val info = MediaCodec.BufferInfo()
        private var inputDone = false
        private var outputDone = false

        init {
            MediaRef.setDataSource(extractor, context, path)
            val format = extractor.getTrackFormat(extractor.selectVideoTrack())
            // Rotation is carried to the output by the muxer's orientation hint instead.
            format.setInteger(MediaFormat.KEY_ROTATION, 0)
            surfaceTexture.setOnFrameAvailableListener({ frames.release() }, handler)
            decoder = MediaCodec.createDecoderByType(format.getString(MediaFormat.KEY_MIME)!!)
            decoder.configure(format, surface, null, 0)
            decoder.start()
        }

        fun sampleTimes(): List<Long> {
            extractor.seekTo(0, MediaExtractor.SEEK_TO_PREVIOUS_SYNC)
            val times = ArrayList<Long>()
            while (true) {
                val t = extractor.sampleTime
                if (t < 0) break
                times += t
                if (!extractor.advance()) break
            }
            return times.sorted()
        }

        fun seek(timeUs: Long) {
            extractor.seekTo(timeUs, MediaExtractor.SEEK_TO_PREVIOUS_SYNC)
            decoder.flush()
            inputDone = false
            outputDone = false
        }

        /** Decodes the next frame into [texture] and returns its timestamp, or null at the end. */
        fun next(): Long? {
            if (outputDone) return null
            var idle = 0
            while (true) {
                if (!inputDone) {
                    val index = decoder.dequeueInputBuffer(TIMEOUT_US)
                    if (index >= 0) {
                        val size = extractor.readSampleData(decoder.getInputBuffer(index)!!, 0)
                        if (size < 0) {
                            decoder.queueInputBuffer(index, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                            inputDone = true
                        } else {
                            decoder.queueInputBuffer(index, 0, size, extractor.sampleTime, 0)
                            extractor.advance()
                        }
                    }
                }
                val index = decoder.dequeueOutputBuffer(info, TIMEOUT_US)
                if (index >= 0) {
                    val pts = info.presentationTimeUs
                    val render = info.size > 0
                    if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) outputDone = true
                    if (render) frames.drainPermits()
                    decoder.releaseOutputBuffer(index, render)
                    if (render) {
                        check(frames.tryAcquire(3, TimeUnit.SECONDS)) { "等待解码帧超时" }
                        surfaceTexture.updateTexImage()
                        surfaceTexture.getTransformMatrix(texMatrix)
                        return pts
                    }
                    if (outputDone) return null
                } else if (index == MediaCodec.INFO_TRY_AGAIN_LATER && inputDone && ++idle > 300) {
                    error("解码器无响应")
                }
            }
        }

        override fun close() {
            runCatching { decoder.stop() }
            decoder.release()
            extractor.release()
            surface.release()
            surfaceTexture.release()
            QuadRenderer.deleteTexture(texture)
        }
    }
}
