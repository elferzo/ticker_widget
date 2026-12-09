package com.example.ticker

import android.app.AlarmManager
import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.DashPathEffect
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Typeface
import android.util.Log
import android.widget.RemoteViews
import java.text.NumberFormat
import java.util.Locale
import kotlin.math.abs

/**
 * Виджет котировок.
 *
 * Весь виджет рисуется одной картинкой на Canvas и ставится в единственный ImageView
 * (так же устроены виджеты Garmin): никаких вложенных RemoteViews, которые не обновляли текст.
 *
 * Данные только из кэша TickerStore. Сеть — один запрос к серверу, после него перерисовка.
 * Нет ответа -> кэш остаётся, у устаревшей строки появляется янтарная точка.
 *
 * Строка: значок | тикер и название | мини-график 24 ч | цена и процент за сутки.
 */
class TickerWidget : AppWidgetProvider() {

    companion object {
        const val ACTION_UPDATE = "com.example.ticker.ACTION_UPDATE"

        private const val INTERVAL_MS = 5 * 60 * 1000L
        private const val STALE_SEC = 60 * 60L

        // Размеры в пикселях битмапа. Ширина фиксирована, высота зависит от числа активов.
        private const val BG_ALPHA = 0
        const val W = 760
        private const val ROW_H = 92f
        private const val PAD_X = 24f
        private const val PAD_Y = 14f
        private const val HEAD_H = 44f

        private val UP = Color.parseColor("#4CAF50")
        private val DOWN = Color.parseColor("#E53935")
        private val GRAY = Color.parseColor("#8B95A5")
        private val AMBER = Color.parseColor("#FFB300")

        // ── Запуск обновлений ────────────────────────────────────────────

        /** Только перерисовка из кэша, без сети. */
        fun drawAll(context: Context) {
            val awm = AppWidgetManager.getInstance(context)
            val ids = awm.getAppWidgetIds(ComponentName(context, TickerWidget::class.java))
            if (ids.isEmpty()) return

            val bmp = buildBitmap(context, TickerStore.load(context))
            val tap = refreshIntent(context)
            for (id in ids) {
                val rv = RemoteViews(context.packageName, R.layout.widget_ticker)
                rv.setImageViewBitmap(R.id.chart_image, bmp)
                rv.setOnClickPendingIntent(R.id.chart_image, tap)
                awm.updateAppWidget(id, rv)
            }
        }

        /** Сначала кэш, потом один запрос к серверу и перерисовка. */
        fun refreshAll(context: Context, pending: BroadcastReceiver.PendingResult?) {
            val app = context.applicationContext
            drawAll(app)
            Thread {
                try {
                    TickerClient.refresh(app)
                    // Перерисовываем и при неудаче: время идёт, возраст строк растёт.
                    drawAll(app)
                } catch (e: Exception) {
                    Log.e("TickerWidget", "обновление: ${e.javaClass.simpleName}: ${e.message}")
                } finally {
                    pending?.finish()
                }
            }.start()
        }

        private fun refreshIntent(context: Context): PendingIntent {
            val intent = Intent(context, TickerWidget::class.java).apply { action = ACTION_UPDATE }
            return PendingIntent.getBroadcast(
                context, 0, intent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
        }

        fun scheduleAlarm(context: Context) {
            val am = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
            val pi = refreshIntent(context)
            val at = System.currentTimeMillis() + INTERVAL_MS
            try {
                am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pi)
            } catch (e: SecurityException) {
                // Нет права на точные будильники: идём неточным, но цепочка не рвётся.
                am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pi)
            }
        }

        // ── Отрисовка ────────────────────────────────────────────────────

        fun buildBitmap(ctx: Context, snap: TickerStore.Snapshot?): Bitmap {
            val hidden = TickerClient.hidden(ctx)
            val assets = (snap?.assets ?: emptyList()).filter { it.symbol !in hidden }
            val rows = if (assets.isEmpty()) 3 else assets.size
            val h = (HEAD_H + PAD_Y * 2f + ROW_H * rows).toInt()

            val bmp = Bitmap.createBitmap(W, h, Bitmap.Config.ARGB_8888)
            val c = Canvas(bmp)

            // Тёмная скруглённая карточка.
            val bg = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.argb(BG_ALPHA, 0x0B, 0x0E, 0x14)
                style = Paint.Style.FILL
            }
            c.drawRoundRect(RectF(0f, 0f, W.toFloat(), h.toFloat()), 38f, 38f, bg)

            if (snap == null) {
                drawEmpty(c, h, "Нет данных", "Откройте приложение ticker и введите токен")
                return bmp
            }
            if (assets.isEmpty()) {
                drawEmpty(c, h, "Ничего не выбрано", "Отметьте котировки в приложении ticker")
                return bmp
            }

            val nowSec = System.currentTimeMillis() / 1000L
            val phoneAge = if (snap.updatedAt > 0L) nowSec - snap.updatedAt else 0L

            val divider = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.argb(34, 255, 255, 255)
                strokeWidth = 1.5f
            }

            // Заголовок «ticker» и линия под ним, как у панели Garmin.
            val title = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = UP
                textSize = 24f
                typeface = Typeface.MONOSPACE
            }
            // «____ticker______»: надпись посреди линии.
            val rule = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.argb(150, 200, 205, 215)
                strokeWidth = 2f
            }
            val tw = title.measureText("ticker")
            val lx = PAD_X + 36f
            val ly = 36f
            c.drawLine(PAD_X, ly, lx - 4f, ly, rule)
            c.drawText("ticker", lx, ly - 3f, title)
            c.drawLine(lx + tw + 4f, ly, W - PAD_X, ly, rule)

            for (i in assets.indices) {
                val top = HEAD_H + PAD_Y + i * ROW_H
                drawRow(c, assets[i], top, phoneAge)
                if (i < assets.size - 1) {
                    c.drawLine(PAD_X, top + ROW_H, W - PAD_X, top + ROW_H, divider)
                }
            }
            return bmp
        }

        private fun drawEmpty(c: Canvas, h: Int, line1: String, line2: String) {
            val p1 = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.WHITE
                textSize = 31f
                textAlign = Paint.Align.CENTER
                typeface = Typeface.DEFAULT_BOLD
            }
            val p2 = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = GRAY
                textSize = 20f
                textAlign = Paint.Align.CENTER
            }
            c.drawText(line1, W / 2f, h / 2f - 6f, p1)
            c.drawText(line2, W / 2f, h / 2f + 34f, p2)
        }

        private fun drawRow(c: Canvas, a: TickerStore.Asset, top: Float, phoneAge: Long) {
            val cy = top + ROW_H / 2f
            val stale = a.price != null && (a.age + phoneAge) > STALE_SEC

            // Значок.
            val iconR = 29f
            IconPainter.draw(c, a.symbol, a.label, PAD_X + iconR, cy, iconR)

            // Тикер и название.
            val textX = PAD_X + iconR * 2f + 18f
            val labelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.WHITE
                textSize = 26f
                typeface = Typeface.DEFAULT_BOLD
            }
            val hasName = a.name.isNotEmpty() && !a.name.equals(a.label, ignoreCase = true)
            val labelY = if (hasName) cy - 3f else cy + 9f
            c.drawText(a.label, textX, labelY, labelPaint)
            if (hasName) {
                val namePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = GRAY
                    textSize = 19f
                }
                c.drawText(a.name, textX, cy + 22f, namePaint)
            }
            if (stale) {
                val dot = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = AMBER }
                c.drawCircle(textX + labelPaint.measureText(a.label) + 14f, cy - 14f, 4.5f, dot)
            }

            // Мини-график 24 ч.
            val trendColor = when {
                a.trend == "up" -> UP
                a.trend == "down" -> DOWN
                a.change != null && a.change >= 0.0 -> UP
                a.change != null -> DOWN
                else -> GRAY
            }
            drawSpark(c, a.spark, 322f, 522f, cy, 48f, trendColor)

            // Цена и изменение за сутки.
            val right = W - PAD_X
            val pricePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.WHITE
                textSize = 27f
                typeface = Typeface.DEFAULT_BOLD
                textAlign = Paint.Align.RIGHT
                if (stale) alpha = 170
            }
            if (a.price == null) {
                pricePaint.color = GRAY
                c.drawText("—", right, cy - 2f, pricePaint)
            } else {
                c.drawText(fmtPrice(a.price, a.decimals, a.kind), right, cy - 2f, pricePaint)
            }
            drawChange(c, a.change, right, cy + 24f)
        }

        private fun drawChange(c: Canvas, change: Double?, right: Float, baseline: Float) {
            if (change == null) return
            val tiny = abs(change) < 0.005
            val color = when {
                tiny -> GRAY
                change > 0.0 -> UP
                else -> DOWN
            }
            val text = String.format(Locale.forLanguageTag("ru-RU"), "%.2f%%", abs(change))
            val tp = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                this.color = color
                textSize = 20f
                typeface = Typeface.DEFAULT_BOLD
                textAlign = Paint.Align.RIGHT
            }
            c.drawText(text, right, baseline, tp)
            if (tiny) return

            // Треугольник слева от процента.
            val tw = tp.measureText(text)
            val s = 13f
            val x = right - tw - 10f - s
            val tri = Path()
            if (change > 0.0) {
                tri.moveTo(x + s / 2f, baseline - s)
                tri.lineTo(x + s, baseline)
                tri.lineTo(x, baseline)
            } else {
                tri.moveTo(x, baseline - s)
                tri.lineTo(x + s, baseline - s)
                tri.lineTo(x + s / 2f, baseline)
            }
            tri.close()
            c.drawPath(tri, Paint(Paint.ANTI_ALIAS_FLAG).apply {
                this.color = color
                style = Paint.Style.FILL
            })
        }

        private fun drawSpark(c: Canvas, spark: FloatArray, x0: Float, x1: Float, cy: Float, h: Float, color: Int) {
            val pts = spark.filter { !it.isNaN() }
            if (pts.size < 2) {
                // Данных для графика ещё нет: пунктир вместо пустоты.
                val dash = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    this.color = Color.argb(110, 139, 149, 165)
                    strokeWidth = 3f
                    style = Paint.Style.STROKE
                    pathEffect = DashPathEffect(floatArrayOf(8f, 8f), 0f)
                }
                c.drawLine(x0, cy, x1, cy, dash)
                return
            }

            val lo = pts.min()
            val hi = pts.max()
            val range = hi - lo
            val top = cy - h / 2f

            val path = Path()
            for (i in pts.indices) {
                val x = x0 + (x1 - x0) * i / (pts.size - 1)
                val y = if (range <= 0f) cy else top + h - (pts[i] - lo) / range * h
                if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
            }
            val line = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                this.color = color
                style = Paint.Style.STROKE
                strokeWidth = 3.4f
                strokeCap = Paint.Cap.ROUND
                strokeJoin = Paint.Join.ROUND
            }
            c.drawPath(path, line)
        }

        /** Цена с пробелом-разделителем тысяч и запятой: $64 568, ₽83,54. */
        private fun fmtPrice(v: Double, decimals: Int, kind: String): String {
            val nf = NumberFormat.getNumberInstance(Locale.forLanguageTag("ru-RU"))
            nf.minimumFractionDigits = decimals
            nf.maximumFractionDigits = decimals
            nf.isGroupingUsed = true
            val s = nf.format(v).replace(' ', ' ').replace(' ', ' ')
            return (if (kind == "fx") "₽" else "\$") + s
        }
    }

    // ── Системные вызовы ─────────────────────────────────────────────────

    override fun onUpdate(context: Context, awm: AppWidgetManager, ids: IntArray) {
        refreshAll(context, goAsync())
        scheduleAlarm(context)
    }

    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action == ACTION_UPDATE) {
            refreshAll(context, goAsync())
            scheduleAlarm(context)
            return
        }
        super.onReceive(context, intent)
    }

    override fun onEnabled(context: Context) {
        scheduleAlarm(context)
    }

    override fun onDisabled(context: Context) {
        val am = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        am.cancel(refreshIntent(context))
    }
}
