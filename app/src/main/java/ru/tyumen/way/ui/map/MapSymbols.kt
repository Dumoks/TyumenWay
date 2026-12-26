package ru.tyumen.way.ui.map

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Typeface
import androidx.core.graphics.createBitmap
import kotlin.math.roundToInt

/** Локальные значки карты и номера транспорта в единицах dp. */
internal class MapSymbols(private val density: Float) {
    private fun bitmap(width: Int, height: Int, draw: Canvas.() -> Unit): Bitmap {
        val bitmap = createBitmap((width * density).roundToInt(), (height * density).roundToInt())
        bitmap.density = (160 * density).roundToInt()
        Canvas(bitmap).apply {
            scale(this@MapSymbols.density, this@MapSymbols.density)
            draw()
        }
        return bitmap
    }

    fun label(text: String, ink: Int) = bitmap(48, 24) {
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = ink
            typeface = Typeface.DEFAULT_BOLD
            textAlign = Paint.Align.CENTER
            textSize = 15f
            fontFeatureSettings = "tnum"
            val available = 30f
            val width = measureText(text)
            if (width > available) textScaleX = available / width
        }
        drawText(text, 24f, 12f - (paint.ascent() + paint.descent()) / 2f, paint)
    }

    fun stop(fill: Int, ink: Int, rim: Int) = bitmap(24, 24) {
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        paint.color = rim
        drawRoundRect(0f, 0f, 24f, 24f, 8f, 8f, paint)
        paint.color = fill
        drawRoundRect(1.5f, 1.5f, 22.5f, 22.5f, 7f, 7f, paint)
        paint.color = ink
        drawRoundRect(6f, 5f, 18f, 18f, 3f, 3f, paint)
        drawRoundRect(7f, 16f, 9.5f, 19.5f, 1f, 1f, paint)
        drawRoundRect(14.5f, 16f, 17f, 19.5f, 1f, 1f, paint)
        paint.color = fill
        drawRoundRect(7.5f, 7.5f, 16.5f, 12.5f, 1f, 1f, paint)
        drawCircle(9f, 15.3f, 1f, paint)
        drawCircle(15f, 15.3f, 1f, paint)
    }

    fun sparkle(fill: Int, ink: Int, rim: Int) = bitmap(30, 30) {
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        rotate(45f, 15f, 15f)
        paint.color = rim
        drawRoundRect(3f, 3f, 27f, 27f, 6f, 6f, paint)
        paint.color = fill
        drawRoundRect(4.6f, 4.6f, 25.4f, 25.4f, 5f, 5f, paint)
        rotate(-45f, 15f, 15f)
        paint.color = ink
        drawPath(Path().apply {
            moveTo(15f, 6f)
            quadTo(16.5f, 13.5f, 24f, 15f)
            quadTo(16.5f, 16.5f, 15f, 24f)
            quadTo(13.5f, 16.5f, 6f, 15f)
            quadTo(13.5f, 13.5f, 15f, 6f)
            close()
        }, paint)
    }

    // Указатель вращается вместе с картой. Номер в отдельном слое всегда горизонтален.
    fun vehicle(fill: Int, rim: Int) = bitmap(56, 56) {
        val arrow = Path().apply {
            moveTo(28f, 2f)
            lineTo(39f, 15f)
            lineTo(17f, 15f)
            close()
        }
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = rim
            strokeJoin = Paint.Join.ROUND
            strokeWidth = 4f
            style = Paint.Style.FILL_AND_STROKE
        }
        drawPath(arrow, paint)
        drawCircle(28f, 28f, 17f, paint)
        paint.style = Paint.Style.FILL
        paint.color = fill
        drawPath(arrow, paint)
        drawCircle(28f, 28f, 17f, paint)
    }
}
