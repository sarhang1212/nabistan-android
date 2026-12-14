package app.nabistan.bubble

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.Image
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaFormat
import android.media.MediaMuxer
import java.io.File

/**
 * Turns the recorded sign pictures into a silent MP4 video.
 * Instagram, WhatsApp, TikTok and most social apps keep a video moving,
 * while a GIF sent to them often arrives as a still picture.
 */
object VideoMaker {
    /** frames: JPEG pictures, all the same size. The video is twice as big, and at least 3 seconds long. */
    /** scale 1 keeps the pictures' own size (the share sheet already makes them sharp); bitRate 0 = chosen from the size */
    fun encode(frames: List<ByteArray>, fps: Int, out: File, scale: Int = 2, bitRate: Int = 2_500_000) =
        encodeWith(frames.size, { frames[it] }, fps, out, scale, bitRate, null)

    /** the same, from pictures kept in files (a long sentence does not fill the memory); progress is 0..100 */
    fun encodeFiles(files: List<File>, fps: Int, out: File, scale: Int = 1, bitRate: Int = 0, progress: ((Int) -> Unit)? = null) =
        encodeWith(files.size, { files[it].readBytes() }, fps, out, scale, bitRate, progress)

    private fun encodeWith(n: Int, get: (Int) -> ByteArray, fps: Int, out: File, scale: Int, bitRate: Int, progress: ((Int) -> Unit)?) {
        require(n > 0)
        val b0 = get(0)
        val first = BitmapFactory.decodeByteArray(b0, 0, b0.size)
        val w = (first.width * scale) and 15.inv()
        val h = (first.height * scale) and 15.inv()
        val rate = if (bitRate > 0) bitRate else (w.toLong() * h * fps / 4).coerceIn(3_000_000L, 12_000_000L).toInt()
        first.recycle()
        // short sentences are played again until the video lasts 3 seconds (social apps refuse shorter ones)
        var total = n
        while (total < fps * 3) total += n
        var lastP = -1

        val fmt = MediaFormat.createVideoFormat(MediaFormat.MIMETYPE_VIDEO_AVC, w, h).apply {
            setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatYUV420Flexible)
            setInteger(MediaFormat.KEY_BIT_RATE, rate)
            setInteger(MediaFormat.KEY_FRAME_RATE, fps)
            setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 1)
        }
        val codec = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_VIDEO_AVC)
        codec.configure(fmt, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
        codec.start()
        val mux = MediaMuxer(out.path, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
        var track = -1
        var started = false
        val info = MediaCodec.BufferInfo()
        val px = IntArray(w * h)
        var i = 0
        var inputDone = false
        try {
            while (true) {
                if (!inputDone) {
                    val ix = codec.dequeueInputBuffer(10_000)
                    if (ix >= 0) {
                        val pts = i * 1_000_000L / fps
                        if (i < total) {
                            val bytes = get(i % n)
                            val src = BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
                            val bm = Bitmap.createScaledBitmap(src, w, h, true)
                            bm.getPixels(px, 0, w, 0, 0, w, h)
                            if (bm !== src) bm.recycle()
                            src.recycle()
                            val img = codec.getInputImage(ix) ?: throw IllegalStateException("no input image")
                            fillYuv(img, px, w, h)
                            codec.queueInputBuffer(ix, 0, w * h * 3 / 2, pts, 0)
                            i++
                            val p = i * 100 / total
                            if (progress != null && p != lastP) { lastP = p; progress(p) }
                        } else {
                            codec.queueInputBuffer(ix, 0, 0, pts, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                            inputDone = true
                        }
                    }
                }
                val ox = codec.dequeueOutputBuffer(info, 10_000)
                if (ox == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                    track = mux.addTrack(codec.outputFormat); mux.start(); started = true
                } else if (ox >= 0) {
                    val buf = codec.getOutputBuffer(ox)
                    if (info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG != 0) info.size = 0
                    if (buf != null && info.size > 0 && started) {
                        buf.position(info.offset); buf.limit(info.offset + info.size)
                        mux.writeSampleData(track, buf, info)
                    }
                    codec.releaseOutputBuffer(ox, false)
                    if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) break
                }
            }
        } finally {
            try { codec.stop() } catch (e: Exception) {}
            codec.release()
            try { if (started) mux.stop() } catch (e: Exception) {}
            mux.release()
        }
    }

    private fun fillYuv(img: Image, px: IntArray, w: Int, h: Int) {
        val p = img.planes
        val y = p[0].buffer; val u = p[1].buffer; val v = p[2].buffer
        val yr = p[0].rowStride; val yp = p[0].pixelStride
        val ur = p[1].rowStride; val up = p[1].pixelStride
        val vr = p[2].rowStride; val vp = p[2].pixelStride
        for (j in 0 until h) {
            for (k in 0 until w) {
                val c = px[j * w + k]
                val r = (c shr 16) and 255; val g = (c shr 8) and 255; val b = c and 255
                val yy = ((66 * r + 129 * g + 25 * b + 128) shr 8) + 16
                y.put(j * yr + k * yp, yy.toByte())
                if (j and 1 == 0 && k and 1 == 0) {
                    val uu = ((-38 * r - 74 * g + 112 * b + 128) shr 8) + 128
                    val vv = ((112 * r - 94 * g - 18 * b + 128) shr 8) + 128
                    u.put((j / 2) * ur + (k / 2) * up, uu.coerceIn(0, 255).toByte())
                    v.put((j / 2) * vr + (k / 2) * vp, vv.coerceIn(0, 255).toByte())
                }
            }
        }
    }
}
