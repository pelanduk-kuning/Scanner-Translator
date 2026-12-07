package com.example.scanner

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Matrix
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
        val maxDim = 1800f
        val scale = min(1f, maxDim / max(raw.width, raw.height).toFloat())
        val targetW = max(1, (raw.width * scale).roundToInt())
        val targetH = max(1, (raw.height * scale).roundToInt())

        val scaled = if (scale < 0.999f) {
            Bitmap.createScaledBitmap(raw, targetW, targetH, true)
        } else {
            raw
        }

        val normalizedRot = ((rotationDegrees % 360) + 360) % 360
        val rotated = if (normalizedRot != 0) {
            val matrix = Matrix().apply { postRotate(normalizedRot.toFloat()) }
            Bitmap.createBitmap(scaled, 0, 0, scaled.width, scaled.height, matrix, true)
        } else {
            scaled.copy(Bitmap.Config.ARGB_8888, true)
        }

        if (scaled !== raw && scaled !== rotated) {
            scaled.recycle()
        }

        if (filter == ScanFilterType.ORIGINAL) {
            return rotated
        }

        val out = if (rotated.isMutable) rotated else rotated.copy(Bitmap.Config.ARGB_8888, true)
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
}
