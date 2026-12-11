package com.miletrack.app.map

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable

/** Map look that follows the app: dark tiles in dark mode, and the app's own pin icon. */
object MapStyle {

    /**
     * Turns the standard light map dark: invert, rotate hues back (so water stays blue and
     * parks stay green), then dim a little so it isn't glaring at night.
     */
    val darkTiles: ColorMatrixColorFilter by lazy {
        val invert = ColorMatrix(
            floatArrayOf(
                -1f, 0f, 0f, 0f, 255f,
                0f, -1f, 0f, 0f, 255f,
                0f, 0f, -1f, 0f, 255f,
                0f, 0f, 0f, 1f, 0f,
            ),
        )
        val hue180 = ColorMatrix(
            floatArrayOf(
                -0.574f, 1.430f, 0.144f, 0f, 0f,
                0.426f, 0.430f, 0.144f, 0f, 0f,
                0.426f, 1.430f, -0.856f, 0f, 0f,
                0f, 0f, 0f, 1f, 0f,
            ),
        )
        val dim = ColorMatrix().apply { setScale(0.82f, 0.82f, 0.86f, 1f) }
        val m = ColorMatrix(invert)
        m.postConcat(hue180)
        m.postConcat(dim)
        ColorMatrixColorFilter(m)
    }

    /** The app's location pin (same shape as the pin on the Places list), in [color]. */
    fun pin(context: Context, color: Int, sizeDp: Float = 40f): Drawable {
        val d = context.resources.displayMetrics.density
        val w = (sizeDp * 0.78f * d).toInt()
        val h = (sizeDp * d).toInt()
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        val stroke = 2f * d
        val r = w / 2f - stroke
        val cx = w / 2f
        val cy = r + stroke
        // Teardrop: a circle on top that narrows to a point at the bottom.
        val path = Path().apply {
            moveTo(cx, h - stroke)
            val angle = 32.0
            val rad = Math.toRadians(angle)
            val sx = (cx - r * Math.cos(rad)).toFloat()
            val sy = (cy + r * Math.sin(rad)).toFloat()
            lineTo(sx, sy)
            arcTo(RectF(cx - r, cy - r, cx + r, cy + r), (180 - angle).toFloat(), (180 + 2 * angle).toFloat())
            close()
        }
        val shadow = Paint(Paint.ANTI_ALIAS_FLAG).apply { this.color = 0x40000000 }
        c.save()
        c.translate(0f, d)
        c.drawPath(path, shadow)
        c.restore()
        c.drawPath(path, Paint(Paint.ANTI_ALIAS_FLAG).apply { this.color = color })
        c.drawPath(
            path,
            Paint(Paint.ANTI_ALIAS_FLAG).apply {
                this.color = 0xFFFFFFFF.toInt()
                style = Paint.Style.STROKE
                strokeWidth = stroke
            },
        )
        c.drawCircle(cx, cy, r * 0.38f, Paint(Paint.ANTI_ALIAS_FLAG).apply { this.color = 0xFFFFFFFF.toInt() })
        return BitmapDrawable(context.resources, bmp)
    }

    /** A round dot for the start of a trip. */
    fun dot(context: Context, color: Int, sizeDp: Float = 18f): Drawable {
        val d = context.resources.displayMetrics.density
        val s = (sizeDp * d).toInt()
        val bmp = Bitmap.createBitmap(s, s, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        c.drawCircle(s / 2f, s / 2f, s / 2f, Paint(Paint.ANTI_ALIAS_FLAG).apply { this.color = 0xFFFFFFFF.toInt() })
        c.drawCircle(s / 2f, s / 2f, s / 2f - 3 * d, Paint(Paint.ANTI_ALIAS_FLAG).apply { this.color = color })
        return BitmapDrawable(context.resources, bmp)
    }
}
