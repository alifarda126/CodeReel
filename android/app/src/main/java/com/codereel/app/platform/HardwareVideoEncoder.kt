package com.codereel.app.platform

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Typeface
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaFormat
import android.media.MediaMetadataRetriever
import android.media.MediaMuxer
import android.os.Build
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import kotlin.math.max
import kotlin.math.min

data class RenderOutcome(
    val outputPath: String,
    val width: Int,
    val height: Int,
    val fps: Int,
    val sizeBytes: Long
)

/**
 * Hardware H.264 (video/avc) MP4 encoder using Android MediaCodec Surface + MediaMuxer,
 * matching HypeFrame's EncoderVideoPlugin architecture without WebView bottlenecks.
 */
class HardwareVideoEncoder(private val context: Context) {

    suspend fun renderProjectToMp4(
        projectJson: String,
        quality: String,
        onProgress: (Float) -> Unit
    ): RenderOutcome = withContext(Dispatchers.Default) {
        val project = JSONObject(projectJson)
        val rawW = project.optInt("width", 1080)
        val rawH = project.optInt("height", 1920)
        val fps = project.optInt("fps", 30).coerceIn(15, 60)
        val totalFrames = project.optInt("duration_frames", fps * 5).coerceIn(1, fps * 180)
        val bgHex = project.optString("background", "#14122B")
        val layers = project.optJSONArray("layers") ?: JSONArray()

        val (scale, bitrate) = when (quality.lowercase()) {
            "low", "rendah" -> 0.5 to 2_500_000
            "high", "tinggi", "hd" -> 1.0 to 8_000_000
            else -> 0.75 to 5_000_000
        }
        val width = (((rawW * scale) / 2.0).toInt() * 2).coerceIn(256, 1920)
        val height = (((rawH * scale) / 2.0).toInt() * 2).coerceIn(256, 1920)

        val outDir = File(context.filesDir, "renders").apply { mkdirs() }
        val outFile = File(outDir, "codereel-${System.currentTimeMillis()}.mp4")

        val format = MediaFormat.createVideoFormat(MediaFormat.MIMETYPE_VIDEO_AVC, width, height).apply {
            setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatSurface)
            setInteger(MediaFormat.KEY_BIT_RATE, bitrate)
            setInteger(MediaFormat.KEY_FRAME_RATE, fps)
            setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 1)
        }

        val encoder = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_VIDEO_AVC)
        val muxer = MediaMuxer(outFile.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
        var muxerStarted = false
        var trackIndex = -1

        try {
            encoder.configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
            val inputSurface = encoder.createInputSurface()
            encoder.start()

            val bufferInfo = MediaCodec.BufferInfo()
            val frameDurationUs = 1_000_000L / fps
            var emittedFrames = 0L

            fun drain(endOfStream: Boolean) {
                if (endOfStream) encoder.signalEndOfInputStream()
                while (true) {
                    val outIdx = encoder.dequeueOutputBuffer(bufferInfo, 10_000)
                    when {
                        outIdx == MediaCodec.INFO_TRY_AGAIN_LATER -> {
                            if (!endOfStream) break
                        }
                        outIdx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                            if (!muxerStarted) {
                                trackIndex = muxer.addTrack(encoder.outputFormat)
                                muxer.start()
                                muxerStarted = true
                            }
                        }
                        outIdx >= 0 -> {
                            val encoded = encoder.getOutputBuffer(outIdx)
                            if (encoded != null && bufferInfo.size > 0 && muxerStarted) {
                                if ((bufferInfo.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG) == 0) {
                                    // Deterministic FPS presentation timestamp so a 10s render always plays for 10.0s!
                                    bufferInfo.presentationTimeUs = emittedFrames * frameDurationUs
                                    emittedFrames++
                                    encoded.position(bufferInfo.offset)
                                    encoded.limit(bufferInfo.offset + bufferInfo.size)
                                    muxer.writeSampleData(trackIndex, encoded, bufferInfo)
                                }
                            }
                            encoder.releaseOutputBuffer(outIdx, false)
                            if ((bufferInfo.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) break
                        }
                    }
                }
            }

            val bgColor = parseColorSafe(bgHex, Color.parseColor("#14122B"))
            val mediaBitmaps = preloadLayerBitmaps(layers, width, height)

            try {
                for (frame in 0 until totalFrames) {
                    val canvas = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                        inputSurface.lockHardwareCanvas()
                    } else {
                        inputSurface.lockCanvas(null)
                    }
                    try {
                        drawFrameToCanvas(canvas, width, height, bgColor, layers, mediaBitmaps, frame, totalFrames)
                    } finally {
                        inputSurface.unlockCanvasAndPost(canvas)
                    }
                    drain(false)
                    if (frame % max(1, totalFrames / 40) == 0 || frame == totalFrames - 1) {
                        onProgress((frame + 1).toFloat() / totalFrames.toFloat())
                    }
                }

                drain(true)
            } finally {
                mediaBitmaps.values.forEach { runCatching { it.recycle() } }
                inputSurface.release()
            }
        } finally {
            runCatching { encoder.stop() }
            runCatching { encoder.release() }
            if (muxerStarted) runCatching { muxer.stop() }
            runCatching { muxer.release() }
        }

        RenderOutcome(
            outputPath = outFile.absolutePath,
            width = width,
            height = height,
            fps = fps,
            sizeBytes = outFile.length()
        )
    }

    private fun preloadLayerBitmaps(layers: JSONArray, maxW: Int, maxH: Int): Map<String, Bitmap> {
        val out = mutableMapOf<String, Bitmap>()
        for (i in 0 until layers.length()) {
            val layer = layers.getJSONObject(i)
            val kind = layer.optString("kind")
            if (kind != "image" && kind != "video") continue
            val path = layer.optString("source_path")
            if (path.isBlank() || path.startsWith("http")) continue
            val f = File(path)
            if (!f.isFile) continue
            val bmp = runCatching {
                if (kind == "video") {
                    val mmr = MediaMetadataRetriever()
                    try {
                        mmr.setDataSource(path)
                        mmr.getFrameAtTime(500_000L, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
                    } finally {
                        runCatching { mmr.release() }
                    }
                } else {
                    val opts = BitmapFactory.Options().apply { inSampleSize = 1 }
                    BitmapFactory.decodeFile(path, opts)
                }
            }.getOrNull() ?: continue
            val scale = minOf(maxW.toFloat() / max(1, bmp.width), maxH.toFloat() / max(1, bmp.height), 1f)
            val scaled = if (scale < 1f) {
                val sb = Bitmap.createScaledBitmap(bmp, max(1, (bmp.width * scale).toInt()), max(1, (bmp.height * scale).toInt()), true)
                if (sb !== bmp) bmp.recycle()
                sb
            } else bmp
            out[layer.optString("id")] = scaled
        }
        return out
    }

    private fun drawFrameToCanvas(
        canvas: Canvas,
        w: Int,
        h: Int,
        bgColor: Int,
        layers: JSONArray,
        mediaBitmaps: Map<String, Bitmap>,
        frame: Int,
        totalFrames: Int
    ) {
        canvas.drawColor(bgColor)
        val sorted = (0 until layers.length())
            .map { layers.getJSONObject(it) }
            .filter { it.optBoolean("visible", true) && it.optString("kind") != "audio" }
            .sortedBy { it.optInt("z_index", 0) }

        val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        for (layer in sorted) {
            val from = layer.optInt("from_frame", 0)
            val dur = layer.optInt("duration_frames", 1)
            if (frame < from || frame >= from + dur) continue

            val progress = ((frame - from).toFloat() / max(1, dur)).coerceIn(0f, 1f)
            val tr = layer.optJSONObject("transform")
            val cx = (tr?.optDouble("x", 0.5) ?: 0.5).toFloat() * w
            val cy = (tr?.optDouble("y", 0.5) ?: 0.5).toFloat() * h
            val lw = (tr?.optDouble("width", 0.8) ?: 0.8).toFloat() * w
            val lh = (tr?.optDouble("height", 0.2) ?: 0.2).toFloat() * h
            val rot = (tr?.optDouble("rotation_deg", 0.0) ?: 0.0).toFloat()
            val alpha = ((tr?.optDouble("opacity", 1.0) ?: 1.0).toFloat() * 255).toInt().coerceIn(0, 255)

            canvas.save()
            canvas.translate(cx, cy)
            canvas.rotate(rot)

            when (layer.optString("kind")) {
                "shape" -> {
                    paint.style = Paint.Style.FILL
                    paint.color = parseColorSafe(layer.optString("fill_color", "#FFC83D"), Color.YELLOW)
                    paint.alpha = alpha
                    when (layer.optString("shape_kind", "rect")) {
                        "circle" -> canvas.drawCircle(0f, 0f, min(lw, lh) / 2f, paint)
                        "progress_bar" -> {
                            val barW = w * 0.9f
                            val fillW = barW * (frame.toFloat() / max(1, totalFrames))
                            canvas.drawRoundRect(RectF(-barW / 2f, -8f, -barW / 2f + fillW, 8f), 8f, 8f, paint)
                        }
                        else -> canvas.drawRoundRect(RectF(-lw / 2f, -lh / 2f, lw / 2f, lh / 2f), 20f, 20f, paint)
                    }
                }
                "text", "motion" -> {
                    val text = layer.optString("text", layer.optString("name", ""))
                    if (text.isNotBlank()) {
                        val ts = layer.optJSONObject("text_style")
                        val fontSize = (ts?.optDouble("font_size", 52.0) ?: 52.0).toFloat() * (w / 1080f)
                        val color = parseColorSafe(ts?.optString("color", "#FFFFFF") ?: "#FFFFFF", Color.WHITE)
                        val bg = ts?.optString("background_color", "")
                        val animOffsetY = (1f - min(1f, progress * 5f)) * 24f

                        paint.textSize = fontSize.coerceIn(18f, 160f)
                        paint.typeface = Typeface.DEFAULT_BOLD
                        paint.textAlign = Paint.Align.CENTER

                        val lines = text.split('\n').filter { it.isNotBlank() }.ifEmpty { listOf(text) }
                        val lineH = paint.textSize * 1.28f
                        val totalTextH = lines.size * lineH
                        val maxLineW = lines.maxOfOrNull { paint.measureText(it) } ?: 0f

                        if (!bg.isNullOrBlank() && bg != "null") {
                            val boxW = maxLineW + 48f
                            val boxH = totalTextH + 28f
                            paint.color = parseColorSafe(bg, Color.parseColor("#FFC83D"))
                            paint.alpha = alpha
                            canvas.drawRoundRect(
                                RectF(-boxW / 2f, -boxH / 2f + animOffsetY, boxW / 2f, boxH / 2f + animOffsetY),
                                18f, 18f, paint
                            )
                        }

                        paint.color = color
                        paint.alpha = alpha
                        val startY = -totalTextH / 2f + paint.textSize * 0.9f + animOffsetY
                        lines.forEachIndexed { idx, line ->
                            canvas.drawText(line, 0f, startY + idx * lineH, paint)
                        }
                    }
                }
                "image", "video" -> {
                    val bmp = mediaBitmaps[layer.optString("id")]
                    val dst = RectF(-lw / 2f, -lh / 2f, lw / 2f, lh / 2f)
                    if (bmp != null && !bmp.isRecycled) {
                        paint.alpha = alpha
                        canvas.drawBitmap(bmp, Rect(0, 0, bmp.width, bmp.height), dst, paint)
                    } else {
                        paint.style = Paint.Style.FILL
                        paint.color = Color.parseColor("#183230")
                        paint.alpha = alpha
                        canvas.drawRoundRect(dst, 16f, 16f, paint)
                    }
                }
                else -> {
                    paint.style = Paint.Style.FILL
                    paint.color = Color.parseColor("#183230")
                    paint.alpha = alpha
                    canvas.drawRoundRect(RectF(-lw / 2f, -lh / 2f, lw / 2f, lh / 2f), 16f, 16f, paint)
                }
            }
            canvas.restore()
        }
    }

    private fun parseColorSafe(hex: String, fallback: Int): Int =
        runCatching { Color.parseColor(hex) }.getOrDefault(fallback)
}
