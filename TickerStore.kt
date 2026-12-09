package com.example.ticker

import android.content.Context
import android.util.Log
import org.json.JSONObject
import java.io.File

/**
 * Локальный кэш последнего ответа сервера /api/latest.
 *
 * Виджет никогда не ходит в сеть сам: он читает этот файл, а обновляет его TickerClient
 * после успешного ответа. Неудачный запрос кэш не трогает, поэтому на экране остаётся
 * последняя известная цена, а не «—».
 *
 * Формат файла: {"updated_at": <секунды>, "data": <ответ сервера как есть>}
 * Запись атомарна (tmp + rename), виджет не увидит полузаписанный файл.
 */
object TickerStore {

    const val FILE = "ticker_latest.json"

    private const val F_UPDATED = "updated_at"
    private const val F_DATA = "data"

    private val lock = Any()

    class Asset(
        val symbol: String,
        val label: String,
        val name: String,
        val kind: String,
        val decimals: Int,
        val price: Double?,
        val change: Double?,
        val age: Long,
        val trend: String,
        val spark: FloatArray
    )

    class Snapshot(val updatedAt: Long, val assets: List<Asset>)

    private fun file(ctx: Context) = File(ctx.filesDir, FILE)

    /** Разбор ответа /api/latest. Пустой список — это не ответ со списком активов. */
    fun parse(body: String): List<Asset> {
        val root = JSONObject(body)
        val arr = root.optJSONArray("assets") ?: return emptyList()
        val out = ArrayList<Asset>(arr.length())
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            val symbol = o.optString("symbol", "")
            if (symbol.isEmpty()) continue

            val sp = o.optJSONArray("spark")
            val spark = FloatArray(if (sp == null) 0 else sp.length())
            if (sp != null) {
                for (j in 0 until sp.length()) {
                    spark[j] = sp.optDouble(j, Double.NaN).toFloat()
                }
            }

            var label = o.optString("label", symbol)
            if (label.isEmpty()) label = symbol

            out.add(
                Asset(
                    symbol = symbol,
                    label = label,
                    name = o.optString("name", ""),
                    kind = o.optString("kind", ""),
                    decimals = o.optInt("decimals", 2),
                    price = optNum(o, "price"),
                    change = optNum(o, "change"),
                    age = o.optLong("age", 0L),
                    trend = o.optString("trend", "flat"),
                    spark = spark
                )
            )
        }
        return out
    }

    private fun optNum(o: JSONObject, key: String): Double? {
        if (!o.has(key) || o.isNull(key)) return null
        val v = o.optDouble(key, Double.NaN)
        return if (v.isNaN()) null else v
    }

    /** Сохраняет ответ сервера. false — ответ не годится, кэш остался прежним. */
    fun save(ctx: Context, body: String): Boolean {
        val ok = try {
            parse(body).isNotEmpty()
        } catch (e: Exception) {
            false
        }
        if (!ok) return false

        synchronized(lock) {
            try {
                val root = JSONObject()
                root.put(F_UPDATED, System.currentTimeMillis() / 1000L)
                root.put(F_DATA, JSONObject(body))
                val text = root.toString()

                val f = file(ctx)
                val tmp = File(ctx.filesDir, "$FILE.tmp")
                tmp.writeText(text)
                if (f.exists()) f.delete()
                if (!tmp.renameTo(f)) {
                    f.writeText(text)
                    tmp.delete()
                }
            } catch (e: Exception) {
                Log.e("TickerStore", "запись: ${e.javaClass.simpleName}: ${e.message}")
                return false
            }
        }
        return true
    }

    /** Последний сохранённый снимок или null, если кэша ещё нет. */
    fun load(ctx: Context): Snapshot? {
        synchronized(lock) {
            val f = file(ctx)
            if (!f.exists()) return null
            return try {
                val root = JSONObject(f.readText())
                val data = root.optJSONObject(F_DATA) ?: return null
                val assets = parse(data.toString())
                if (assets.isEmpty()) null else Snapshot(root.optLong(F_UPDATED, 0L), assets)
            } catch (e: Exception) {
                Log.e("TickerStore", "чтение: ${e.javaClass.simpleName}: ${e.message}")
                null
            }
        }
    }

    fun clear(ctx: Context) {
        synchronized(lock) { file(ctx).delete() }
    }
}
