package com.example.ticker

import android.content.Context
import android.util.Log
import java.io.BufferedReader
import java.net.HttpURLConnection
import java.net.URL

/**
 * Клиент сервера ticker. Единственное место, где приложение ходит в сеть.
 *
 * Сервер сам собирает котировки каждые 15 минут и хранит последнее удачное значение,
 * поэтому телефон делает ОДИН запрос /api/latest и не знает ни про Binance, ни про Yahoo.
 * Авторизация: токен в заголовке X-Token (TICKER_API_TOKEN из ticker.env на сервере).
 */
object TickerClient {

    const val PREFS = "ticker_prefs"
    private const val KEY_URL = "server_url"
    private const val KEY_TOKEN = "api_token"
    private const val KEY_HIDDEN = "hidden_symbols"

    const val DEFAULT_URL = "http://178.208.86.99:8081"

    private const val TIMEOUT_MS = 8000
    private const val PATH = "/api/latest?hours=24&points=48"

    /** Причина последней неудачи, чтобы экран настроек мог её показать. */
    @Volatile
    var lastErr: String? = null
        private set

    class ClientException(message: String) : Exception(message)

    // ── Настройки ────────────────────────────────────────────────────────

    fun saveSettings(ctx: Context, url: String, token: String) {
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putString(KEY_URL, normalize(url))
            .putString(KEY_TOKEN, token.trim())
            .apply()
    }

    fun configured(ctx: Context): Boolean = token(ctx).isNotBlank()

    fun baseUrl(ctx: Context): String =
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getString(KEY_URL, DEFAULT_URL) ?: DEFAULT_URL

    fun token(ctx: Context): String =
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getString(KEY_TOKEN, "") ?: ""

    /** Тикеры, которые пользователь снял галочкой. Новые активы с сервера показываются по умолчанию. */
    fun hidden(ctx: Context): Set<String> =
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getStringSet(KEY_HIDDEN, emptySet())?.toSet() ?: emptySet()

    fun setHidden(ctx: Context, symbols: Set<String>) {
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putStringSet(KEY_HIDDEN, HashSet(symbols))
            .apply()
    }

    fun normalize(url: String): String {
        var u = url.trim()
        if (u.isBlank()) return DEFAULT_URL
        if (!u.startsWith("http://") && !u.startsWith("https://")) u = "http://$u"
        return u.trimEnd('/')
    }

    // ── Запросы ──────────────────────────────────────────────────────────

    /** Проверка адреса и токена до сохранения. Возвращает короткую строку для экрана. */
    fun verify(url: String, token: String): String {
        lastErr = null
        try {
            val body = get(normalize(url) + PATH, token.trim())
            val n = TickerStore.parse(body).size
            if (n == 0) throw ClientException("ответ без списка активов")
            return "активов: $n"
        } catch (e: Exception) {
            lastErr = describe(e)
            throw ClientException(lastErr ?: "сервер недоступен")
        }
    }

    /**
     * Тянет последние котировки и кладёт их в кэш. Две попытки: мобильная сеть
     * на телефоне часто отвечает не с первого раза.
     * true — кэш обновлён. false — кэш не тронут, виджет покажет прежнее.
     */
    fun refresh(ctx: Context): Boolean {
        if (!configured(ctx)) {
            lastErr = "не задан токен"
            return false
        }
        val base = baseUrl(ctx)
        val tok = token(ctx)

        var why: String? = null
        for (attempt in 1..2) {
            try {
                val body = get(base + PATH, tok)
                if (TickerStore.save(ctx, body)) {
                    lastErr = null
                    return true
                }
                why = "ответ без списка активов"
            } catch (e: Exception) {
                why = describe(e)
            }
            if (attempt == 1) {
                try {
                    Thread.sleep(1500)
                } catch (ie: InterruptedException) {
                    break
                }
            }
        }
        lastErr = why ?: "сервер недоступен"
        Log.e("TickerClient", "котировки не загружены: $lastErr")
        return false
    }

    private fun get(url: String, token: String): String {
        val conn = (URL(url).openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            connectTimeout = TIMEOUT_MS
            readTimeout = TIMEOUT_MS
            setRequestProperty("Accept", "application/json")
            setRequestProperty("X-Token", token)
        }
        try {
            val code = conn.responseCode
            val stream = if (code in 200..299) conn.inputStream else conn.errorStream
            val text = stream?.bufferedReader()?.use(BufferedReader::readText) ?: ""
            if (code == 401) throw ClientException("неверный токен (HTTP 401)")
            if (code !in 200..299) throw ClientException("HTTP $code ${text.take(120)}".trim())
            return text
        } finally {
            conn.disconnect()
        }
    }

    private fun describe(e: Exception): String = when (e) {
        is ClientException -> e.message ?: "ошибка сервера"
        is java.net.SocketTimeoutException -> "таймаут ${TIMEOUT_MS / 1000} с"
        is java.net.UnknownHostException -> "адрес сервера не найден"
        is java.net.ConnectException -> "сервер не отвечает"
        else -> "${e.javaClass.simpleName}: ${e.message}"
    }
}
