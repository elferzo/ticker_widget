package com.example.ticker

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import java.util.Locale

/**
 * Круглые значки активов, нарисованные кодом. Ни сети, ни файлов: виджет не мигает
 * без интернета, а значки не зависят от чужих логотипов и лицензий.
 *
 * Единый стиль: круг с лёгким градиентом брендового цвета и простой белый знак.
 * Неизвестный символ получает круг с первыми буквами тикера.
 */
object IconPainter {

    private val EXTRA_COLORS = mapOf(
        "XRP" to "#3B4452",
        "BNB" to "#F3BA2F",
        "USDT" to "#26A17B",
        "USDC" to "#2775CA",
        "ADA" to "#2A5ADA",
        "TON" to "#0098EA",
        "TRX" to "#E8473C",
        "AVAX" to "#E84142",
        "DOT" to "#E6007A",
        "LINK" to "#2A5ADA",
        "XAG" to "#9AA4AF"
    )

    fun draw(c: Canvas, symbol: String, label: String, cx: Float, cy: Float, r: Float) {
        when (symbol.uppercase(Locale.ROOT)) {
            "BTC" -> bitcoin(c, cx, cy, r)
            "ETH" -> ethereum(c, cx, cy, r)
            "SOL" -> solana(c, cx, cy, r)
            "DOGE" -> letters(c, "Ð", cx, cy, r, "#C2A633", "#E3CB63", Color.WHITE)
            "LTC" -> letters(c, "Ł", cx, cy, r, "#345D9D", "#5A86C8", Color.WHITE)
            "GMT" -> letters(c, "G", cx, cy, r, "#00B84F", "#3DDC84", Color.WHITE)
            "XAU" -> letters(c, "Au", cx, cy, r, "#F9A825", "#FFD95A", Color.parseColor("#5D3F00"))
            "BRENT" -> oilDrop(c, cx, cy, r)
            "USDRUB" -> letters(c, "\$₽", cx, cy, r, "#1B5E20", "#43A047", Color.WHITE)
            else -> generic(c, symbol, label, cx, cy, r)
        }
    }

    // ── Общие части ──────────────────────────────────────────────────────

    private fun fill(color: Int): Paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        this.color = color
        style = Paint.Style.FILL
    }

    private fun disc(c: Canvas, cx: Float, cy: Float, r: Float, top: Int, bottom: Int) {
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        p.style = Paint.Style.FILL
        p.shader = LinearGradient(cx - r, cy - r, cx + r, cy + r, top, bottom, Shader.TileMode.CLAMP)
        c.drawCircle(cx, cy, r, p)
    }

    private fun discHex(c: Canvas, cx: Float, cy: Float, r: Float, from: String, to: String) {
        // Светлый цвет сверху слева, насыщенный снизу справа.
        disc(c, cx, cy, r, Color.parseColor(to), Color.parseColor(from))
    }

    /** Центрирует текст по вертикали относительно cy. */
    private fun drawCentered(c: Canvas, text: String, cx: Float, cy: Float, p: Paint) {
        val fm = p.fontMetrics
        c.drawText(text, cx, cy - (fm.ascent + fm.descent) / 2f, p)
    }

    private fun textPaint(color: Int, size: Float): Paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        this.color = color
        textSize = size
        textAlign = Paint.Align.CENTER
        typeface = Typeface.DEFAULT_BOLD
    }

    private fun letters(
        c: Canvas, text: String, cx: Float, cy: Float, r: Float,
        from: String, to: String, textColor: Int
    ) {
        discHex(c, cx, cy, r, from, to)
        val size = when {
            text.length <= 1 -> r * 1.15f
            text.length == 2 -> r * 0.95f
            else -> r * 0.8f
        }
        drawCentered(c, text, cx, cy, textPaint(textColor, size))
    }

    // ── Отдельные значки ─────────────────────────────────────────────────

    private fun bitcoin(c: Canvas, cx: Float, cy: Float, r: Float) {
        discHex(c, cx, cy, r, "#F7931A", "#FFB347")
        drawCentered(c, "B", cx, cy, textPaint(Color.WHITE, r * 1.2f))
        val tick = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            style = Paint.Style.STROKE
            strokeWidth = r * 0.09f
            strokeCap = Paint.Cap.ROUND
        }
        for (dx in floatArrayOf(-0.14f, 0.14f)) {
            val x = cx + dx * r
            c.drawLine(x, cy - 0.66f * r, x, cy - 0.47f * r, tick)
            c.drawLine(x, cy + 0.47f * r, x, cy + 0.66f * r, tick)
        }
    }

    private fun ethereum(c: Canvas, cx: Float, cy: Float, r: Float) {
        discHex(c, cx, cy, r, "#4B66D8", "#7F95F0")
        val upper = Path().apply {
            moveTo(cx, cy - 0.64f * r)
            lineTo(cx + 0.38f * r, cy + 0.02f * r)
            lineTo(cx, cy + 0.20f * r)
            lineTo(cx - 0.38f * r, cy + 0.02f * r)
            close()
        }
        val lower = Path().apply {
            moveTo(cx - 0.38f * r, cy + 0.14f * r)
            lineTo(cx, cy + 0.32f * r)
            lineTo(cx + 0.38f * r, cy + 0.14f * r)
            lineTo(cx, cy + 0.64f * r)
            close()
        }
        c.drawPath(upper, fill(Color.argb(240, 255, 255, 255)))
        c.drawPath(lower, fill(Color.argb(175, 255, 255, 255)))
    }

    private fun solana(c: Canvas, cx: Float, cy: Float, r: Float) {
        // Фиолетовый сверху слева, зелёный снизу справа.
        disc(c, cx, cy, r, Color.parseColor("#9945FF"), Color.parseColor("#14C77B"))
        val paint = fill(Color.WHITE)
        val w = 0.50f * r
        val h = 0.085f * r
        for (k in 0..2) {
            val yy = cy + (k - 1) * 0.36f * r
            val s = if (k == 1) -0.14f * r else 0.14f * r
            val bar = Path().apply {
                moveTo(cx - w + s, yy - h)
                lineTo(cx + w + s, yy - h)
                lineTo(cx + w - s, yy + h)
                lineTo(cx - w - s, yy + h)
                close()
            }
            c.drawPath(bar, paint)
        }
    }

    private fun oilDrop(c: Canvas, cx: Float, cy: Float, r: Float) {
        discHex(c, cx, cy, r, "#0D47A1", "#4A90E2")
        val drop = Path()
        drop.moveTo(cx, cy - 0.60f * r)
        drop.cubicTo(cx + 0.14f * r, cy - 0.36f * r, cx + 0.42f * r, cy - 0.10f * r, cx + 0.42f * r, cy + 0.14f * r)
        drop.arcTo(RectF(cx - 0.42f * r, cy - 0.28f * r, cx + 0.42f * r, cy + 0.56f * r), 0f, 180f)
        drop.cubicTo(cx - 0.42f * r, cy - 0.10f * r, cx - 0.14f * r, cy - 0.36f * r, cx, cy - 0.60f * r)
        drop.close()
        c.drawPath(drop, fill(Color.WHITE))
    }

    private fun generic(c: Canvas, symbol: String, label: String, cx: Float, cy: Float, r: Float) {
        val key = symbol.uppercase(Locale.ROOT)
        val hex = EXTRA_COLORS[key] ?: hashColor(key)
        val base = Color.parseColor(hex)
        // Светлее сверху слева: смешиваем с белым.
        val light = Color.argb(
            255,
            (Color.red(base) + (255 - Color.red(base)) * 0.28f).toInt(),
            (Color.green(base) + (255 - Color.green(base)) * 0.28f).toInt(),
            (Color.blue(base) + (255 - Color.blue(base)) * 0.28f).toInt()
        )
        disc(c, cx, cy, r, light, base)
        val src = if (label.isNotEmpty()) label else symbol
        val text = src.take(if (src.length <= 3) src.length else 2).uppercase(Locale.ROOT)
        val size = if (text.length <= 1) r * 1.1f else r * 0.9f
        drawCentered(c, text, cx, cy, textPaint(Color.WHITE, size))
    }

    private fun hashColor(key: String): String {
        val palette = arrayOf("#7E57C2", "#26A69A", "#EF6C00", "#5C6BC0", "#8D6E63", "#EC407A", "#00897B", "#546E7A")
        var h = 0
        for (ch in key) h = (h * 31 + ch.code) and 0x7fffffff
        return palette[h % palette.size]
    }
}
