package com.videoshare.app.inject

import android.content.Context
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.net.Uri
import android.view.Surface
import java.util.concurrent.atomic.AtomicBoolean

class VideoFrameEngine(private val context: Context) {
    private val running = AtomicBoolean(false)
    @Volatile private var worker: Thread? = null
    private var codec: MediaCodec? = null
    private var extractor: MediaExtractor? = null

    @Synchronized fun start(output: Surface) {
        if (running.get()) return
        stop()
        running.set(true)
        worker = Thread({ decodeLoop(output) }, "VideoShare-Decoder").also { it.start() }
    }

    @Synchronized fun stop() {
        running.set(false)
        try { worker?.interrupt() } catch (_: Throwable) {}
        worker = null
        try { codec?.stop() } catch (_: Throwable) {}
        try { codec?.release() } catch (_: Throwable) {}
        codec = null
        try { extractor?.release() } catch (_: Throwable) {}
        extractor = null
    }

    private fun decodeLoop(output: Surface) {
        try {
            val pfd = context.contentResolver.openFileDescriptor(Uri.parse("content://com.videoshare.app.provider/selected"), "r") ?: return
            pfd.use {
                val ex = MediaExtractor()
                extractor = ex
                ex.setDataSource(it.fileDescriptor)
                var track = -1
                for (i in 0 until ex.trackCount) {
                    val mime = ex.getTrackFormat(i).getString(MediaFormat.KEY_MIME) ?: continue
                    if (mime.startsWith("video/")) { track = i; break }
                }
                if (track < 0) return
                ex.selectTrack(track)
                val format = ex.getTrackFormat(track)
                val mime = format.getString(MediaFormat.KEY_MIME) ?: return
                val dec = MediaCodec.createDecoderByType(mime)
                codec = dec
                dec.configure(format, output, null, 0)
                dec.start()
                val info = MediaCodec.BufferInfo()
                var inputDone = false
                while (running.get() && !Thread.currentThread().isInterrupted) {
                    if (!inputDone) {
                        val index = dec.dequeueInputBuffer(10_000)
                        if (index >= 0) {
                            val input = dec.getInputBuffer(index) ?: continue
                            val size = ex.readSampleData(input, 0)
                            if (size < 0) {
                                dec.queueInputBuffer(index, 0, 0, 0L, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                                inputDone = true
                            } else {
                                dec.queueInputBuffer(index, 0, size, ex.sampleTime, 0)
                                ex.advance()
                            }
                        }
                    }
                    val out = dec.dequeueOutputBuffer(info, 10_000)
                    if (out >= 0) {
                        dec.releaseOutputBuffer(out, true)
                        if ((info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) {
                            ex.seekTo(0L, MediaExtractor.SEEK_TO_CLOSEST_SYNC)
                            inputDone = false
                        }
                    }
                }
            }
        } catch (_: Throwable) {
            // Never allow experimental injection to crash the target application.
        } finally {
            running.set(false)
            try { codec?.stop() } catch (_: Throwable) {}
            try { codec?.release() } catch (_: Throwable) {}
            codec = null
            try { extractor?.release() } catch (_: Throwable) {}
            extractor = null
        }
    }
}
