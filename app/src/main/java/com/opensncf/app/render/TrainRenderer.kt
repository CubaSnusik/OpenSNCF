package com.opensncf.app.render

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import com.opensncf.app.data.Leg

/** Как выглядит поезд: надпись на борту и цвета ливреи. */
data class TrainStyle(
    val label: String,
    val body: Int,
    val accent: Int,
    val accent2: Int,
)

object TrainStyles {
    private val TER_WORD = Regex("\\bTER\\b")

    val GENERIC = TrainStyle("SNCF", 0xFFF3F4F6.toInt(), 0xFF3B4652.toInt(), 0xFF8C99A6.toInt())

    fun forLeg(leg: Leg?): TrainStyle = forMode(leg?.mode.orEmpty(), leg?.network.orEmpty())

    fun forMode(mode: String, network: String): TrainStyle {
        val m = mode.uppercase()
        val n = network.uppercase()
        return when {
            m.startsWith("CAR") || "AUTOCAR" in m || "BUS" in m ->
                TrainStyle("AUTOCAR", 0xFFF3F4F6.toInt(), 0xFF5A6570.toInt(), 0xFFF2A900.toInt())
            "OUIGO" in m || "OUIGO" in n ->
                TrainStyle("OUIGO", 0xFFEAF5FC.toInt(), 0xFF0096D6.toInt(), 0xFFE5007E.toInt())
            "LYRIA" in m ->
                TrainStyle("LYRIA", 0xFFF5F5F7.toInt(), 0xFF8C1C2B.toInt(), 0xFFC9A66B.toInt())
            "INOUI" in m || "TGV" in m ->
                TrainStyle("TGV INOUI", 0xFFF5F5F7.toInt(), 0xFF5B1A4A.toInt(), 0xFFA05C8E.toInt())
            "INTERCIT" in m ->
                TrainStyle("INTERCITÉS", 0xFFF3F4F6.toInt(), 0xFF22335E.toInt(), 0xFFC8102E.toInt())
            TER_WORD.containsMatchIn(m) || TER_WORD.containsMatchIn(n) ->
                TrainStyle("TER", 0xFFF3F4F6.toInt(), 0xFF1D4E89.toInt(), 0xFF4FA3D9.toInt())
            m.isBlank() -> GENERIC
            else -> GENERIC.copy(label = m.take(14))
        }
    }
}

/**
 * Рисует современный поезд сбоку (обтекаемый нос, сплошное остекление,
 * ливрея с надписью), стоящий на рельсах. Пропорции 3.2 : 1.
 */
object TrainRenderer {
    const val ASPECT = 3.2f

    private const val GLASS = 0xFF1E2A36.toInt()
    private const val DARK = 0xFF2B2F36.toInt()

    // Готовые картинки: каждый стиль рисуется один раз, а не в каждой карточке при каждом показе.
    private val cache = object : android.util.LruCache<String, Bitmap>(12) {}

    fun bitmap(style: TrainStyle, widthPx: Int = 640): Bitmap {
        val key = "${style.label}|${style.accent}|$widthPx"
        cache.get(key)?.let { return it }
        val h = (widthPx / ASPECT).toInt()
        val bmp = Bitmap.createBitmap(widthPx, h, Bitmap.Config.ARGB_8888)
        draw(Canvas(bmp), widthPx.toFloat(), h.toFloat(), style)
        bmp.prepareToDraw()
        cache.put(key, bmp)
        return bmp
    }

    fun draw(c: Canvas, w: Float, h: Float, s: TrainStyle) {
        val p = Paint(Paint.ANTI_ALIAS_FLAG)

        val top = 0.16f * h
        val bottom = 0.82f * h
        val left = 0.03f * w
        val noseStart = 0.72f * w
        val tip = 0.985f * w
        val r = 0.08f * h

        // Тень и рельс
        p.color = 0x22000000
        c.drawOval(RectF(0.03f * w, 0.86f * h, 0.99f * w, 0.97f * h), p)
        p.color = 0xFF7C848D.toInt()
        c.drawRect(0f, 0.915f * h, w, 0.94f * h, p)

        // Пантограф
        p.color = 0xFF4A515A.toInt()
        c.drawRect(0.40f * w, top - 0.035f * h, 0.48f * w, top + 1f, p)
        val arm = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0xFF4A515A.toInt()
            style = Paint.Style.STROKE
            strokeWidth = 0.014f * h
            strokeCap = Paint.Cap.ROUND
            strokeJoin = Paint.Join.ROUND
        }
        val panto = Path().apply {
            moveTo(0.42f * w, top - 0.035f * h)
            lineTo(0.465f * w, 0.075f * h)
            lineTo(0.435f * w, 0.03f * h)
        }
        c.drawPath(panto, arm)
        c.drawLine(0.39f * w, 0.03f * h, 0.49f * w, 0.03f * h, arm)

        // Тележки и колёса
        p.color = 0xFF3A3F46.toInt()
        for (cx in floatArrayOf(0.18f, 0.66f)) {
            c.drawRoundRect(RectF((cx - 0.075f) * w, 0.78f * h, (cx + 0.075f) * w, 0.87f * h), 0.02f * h, 0.02f * h, p)
        }
        for (cx in floatArrayOf(0.14f, 0.22f, 0.62f, 0.70f)) {
            p.color = DARK
            c.drawCircle(cx * w, 0.87f * h, 0.052f * h, p)
            p.color = 0xFF8A939D.toInt()
            c.drawCircle(cx * w, 0.87f * h, 0.018f * h, p)
        }

        // Кузов с обтекаемым носом
        val body = Path().apply {
            moveTo(left + r, top)
            lineTo(noseStart, top)
            cubicTo(
                noseStart + (tip - noseStart) * 0.55f, top,
                tip, bottom - (bottom - top) * 0.45f,
                tip, bottom - (bottom - top) * 0.12f,
            )
            quadTo(tip, bottom, tip - (bottom - top) * 0.15f, bottom)
            lineTo(left + r, bottom)
            quadTo(left, bottom, left, bottom - r)
            lineTo(left, top + r)
            quadTo(left, top, left + r, top)
            close()
        }
        p.shader = LinearGradient(0f, top, 0f, bottom, lighten(s.body, 0.6f), s.body, Shader.TileMode.CLAMP)
        c.drawPath(body, p)
        p.shader = null

        // Ливрея: цветная нижняя часть, поднимающаяся к носу
        c.save()
        c.clipPath(body)
        val y0 = 0.60f * h
        fun livery(dy: Float) = Path().apply {
            moveTo(left - 2f, y0 + dy)
            lineTo(noseStart - 0.06f * w, y0 + dy)
            cubicTo(
                noseStart + 0.04f * w, y0 + dy,
                tip - 0.08f * w, y0 - 0.16f * h + dy,
                tip + 2f, y0 - 0.26f * h + dy,
            )
            lineTo(tip + 2f, h)
            lineTo(left - 2f, h)
            close()
        }
        p.color = s.accent2
        c.drawPath(livery(-0.045f * h), p)
        p.color = s.accent
        c.drawPath(livery(0f), p)
        c.restore()

        // Сплошная полоса окон
        val winTop = 0.28f * h
        val winBottom = 0.44f * h
        p.color = GLASS
        c.drawRoundRect(RectF(left + 0.03f * w, winTop, noseStart - 0.01f * w, winBottom), 0.04f * h, 0.04f * h, p)
        p.color = 0x30FFFFFF
        c.drawRoundRect(RectF(left + 0.035f * w, winTop + 0.015f * h, noseStart - 0.015f * w, winTop + 0.045f * h), 0.02f * h, 0.02f * h, p)

        // Лобовое стекло
        val windshield = Path().apply {
            moveTo(noseStart + 0.03f * w, 0.27f * h)
            lineTo(noseStart + 0.095f * w, 0.27f * h)
            quadTo(noseStart + 0.14f * w, 0.28f * h, noseStart + 0.205f * w, 0.47f * h)
            lineTo(noseStart + 0.03f * w, 0.47f * h)
            close()
        }
        p.color = GLASS
        c.drawPath(windshield, p)

        // Двери
        val outline = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = 0.012f * h
            color = 0x66000000
        }
        for (dx in floatArrayOf(0.31f, 0.58f)) {
            val door = RectF(dx * w, 0.235f * h, (dx + 0.06f) * w, bottom - 0.03f * h)
            p.color = lighten(s.body, 0.3f)
            c.drawRoundRect(RectF(door.left, 0.235f * h, door.right, y0 - 0.05f * h), 0.015f * h, 0.015f * h, p)
            p.color = GLASS
            c.drawRoundRect(RectF((dx + 0.008f) * w, 0.29f * h, (dx + 0.052f) * w, 0.49f * h), 0.012f * h, 0.012f * h, p)
            c.drawRoundRect(door, 0.015f * h, 0.015f * h, outline)
            c.drawLine(door.centerX(), door.top, door.centerX(), door.bottom, outline)
        }

        // Фара
        p.color = 0xFFFFF3C4.toInt()
        c.drawOval(RectF(0.94f * w, 0.635f * h, 0.965f * w, 0.685f * h), p)

        // Контур кузова
        outline.strokeWidth = 0.01f * h
        outline.color = 0x40000000
        c.drawPath(body, outline)

        // Надпись на борту (TER / TGV INOUI / OUIGO ...)
        val text = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0xFFFFFFFF.toInt()
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD_ITALIC)
            textSize = 0.15f * h
            letterSpacing = 0.04f
        }
        val maxW = 0.22f * w
        val tw = text.measureText(s.label)
        if (tw > maxW) text.textSize *= maxW / tw
        c.drawText(s.label, left + 0.035f * w, 0.77f * h, text)
    }

    private fun lighten(color: Int, amount: Float): Int {
        val a = color ushr 24 and 0xFF
        val r = (color shr 16 and 0xFF)
        val g = (color shr 8 and 0xFF)
        val b = (color and 0xFF)
        fun mix(v: Int) = (v + (255 - v) * amount).toInt().coerceIn(0, 255)
        return (a shl 24) or (mix(r) shl 16) or (mix(g) shl 8) or mix(b)
    }
}
