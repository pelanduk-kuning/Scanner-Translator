package com.example.scanner

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.RectF
import com.example.model.ScanFilterType
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

object ImageEnhancer {

    /**
     * Applies rotation and document enhancement filter ('MAGIC', 'GRAYSCALE', 'ORIGINAL')
     * while capping the largest dimension at 1800px for crisp OCR and responsive memory usage.
     */
    fun applyScanFilter(
        raw: Bitmap,
        rotationDegrees: Int,
        filter: ScanFilterType
    ): Bitmap {
        val softwareRaw = if (raw.config != Bitmap.Config.ARGB_8888) {
            raw.copy(Bitmap.Config.ARGB_8888, false) ?: raw
        } else {
            raw
        }

        val maxDim = 1800f
        val scale = min(1f, maxDim / max(softwareRaw.width, softwareRaw.height).toFloat())
        val targetW = max(1, (softwareRaw.width * scale).roundToInt())
        val targetH = max(1, (softwareRaw.height * scale).roundToInt())

        val scaled = if (scale < 0.999f) {
            Bitmap.createScaledBitmap(softwareRaw, targetW, targetH, true)
        } else {
            softwareRaw
        }

        val normalizedRot = ((rotationDegrees % 360) + 360) % 360
        val out = rotateIntoMutableArgb8888(scaled, normalizedRot)

        if (scaled !== softwareRaw && scaled !== out && !scaled.isRecycled) {
            scaled.recycle()
        }
        if (softwareRaw !== raw && softwareRaw !== out && !softwareRaw.isRecycled) {
            softwareRaw.recycle()
        }

        if (filter == ScanFilterType.ORIGINAL) {
            return out
        }

        val width = out.width
        val height = out.height
        val pixels = IntArray(width * height)
        out.getPixels(pixels, 0, width, 0, 0, width, height)

        for (i in pixels.indices) {
            val c = pixels[i]
            val r = (c shr 16) and 0xFF
            val g = (c shr 8) and 0xFF
            val b = c and 0xFF
            val lum = 0.299f * r + 0.587f * g + 0.114f * b

            val v = when (filter) {
                ScanFilterType.GRAYSCALE -> {
                    ((lum - 128f) * 1.15f + 132f).roundToInt().coerceIn(0, 255)
                }
                ScanFilterType.MAGIC -> {
                    var enhanced = (lum - 125f) * 1.75f + 145f
                    if (enhanced > 215f) {
                        enhanced = 255f
                    } else if (enhanced < 45f) {
                        enhanced = max(0f, enhanced * 0.65f)
                    }
                    enhanced.roundToInt().coerceIn(0, 255)
                }
                ScanFilterType.ORIGINAL -> lum.roundToInt().coerceIn(0, 255)
            }

            pixels[i] = (0xFF shl 24) or (v shl 16) or (v shl 8) or v
        }

        out.setPixels(pixels, 0, width, 0, 0, width, height)
        return out
    }

    private fun rotateIntoMutableArgb8888(source: Bitmap, rotationDegrees: Int): Bitmap {
        val srcW = max(1, source.width)
        val srcH = max(1, source.height)
        val matrix = Matrix()
        val outW: Int
        val outH: Int
        when (rotationDegrees) {
            0 -> {
                outW = srcW
                outH = srcH
            }
            90 -> {
                outW = srcH
                outH = srcW
                matrix.postRotate(90f)
                matrix.postTranslate(srcH.toFloat(), 0f)
            }
            180 -> {
                outW = srcW
                outH = srcH
                matrix.postRotate(180f)
                matrix.postTranslate(srcW.toFloat(), srcH.toFloat())
            }
            270 -> {
                outW = srcH
                outH = srcW
                matrix.postRotate(270f)
                matrix.postTranslate(0f, srcW.toFloat())
            }
            else -> {
                matrix.postRotate(rotationDegrees.toFloat())
                val bounds = RectF(0f, 0f, srcW.toFloat(), srcH.toFloat())
                matrix.mapRect(bounds)
                matrix.postTranslate(-bounds.left, -bounds.top)
                outW = max(1, bounds.width().roundToInt())
                outH = max(1, bounds.height().roundToInt())
            }
        }
        val target = Bitmap.createBitmap(outW, outH, Bitmap.Config.ARGB_8888)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
        Canvas(target).drawBitmap(source, matrix, paint)
        return target
    }
}
