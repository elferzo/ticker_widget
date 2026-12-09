package com.example.ticker

import android.app.Activity
import android.app.AlarmManager
import android.content.Intent
import android.graphics.Typeface
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.text.InputType
import android.widget.Button
import android.widget.CheckBox
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat

/**
 * Единственный экран настройки: адрес сервера и токен.
 *
 * Токен — это TICKER_API_TOKEN из ticker.env на сервере. Пароль панели приложению не нужен.
 * UI строится кодом, чтобы не зависеть от activity_main.xml.
 */
class MainActivity : Activity() {

    private lateinit var urlField: EditText
    private lateinit var tokenField: EditText
    private lateinit var status: TextView
    private lateinit var btnCheck: Button
    private lateinit var btnSave: Button
    private lateinit var assetBox: LinearLayout

    private val ui = Handler(Looper.getMainLooper())

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val dp = resources.displayMetrics.density
        fun px(v: Int) = (v * dp).toInt()

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(px(18), px(18), px(18), px(18))
        }

        root.addView(TextView(this).apply {
            text = "ticker"
            textSize = 22f
            setTypeface(typeface, Typeface.BOLD)
        })

        root.addView(TextView(this).apply {
            text = "Виджет берёт котировки только с вашего сервера: один запрос, " +
                "последние значения хранятся на телефоне и не пропадают без сети."
            textSize = 13f
            setPadding(0, px(6), 0, px(14))
        })

        fun label(t: String) = TextView(this).apply {
            text = t
            textSize = 14f
            setPadding(0, px(10), 0, px(2))
        }

        root.addView(label("Адрес сервера"))
        urlField = EditText(this).apply {
            setSingleLine(true)
            inputType = InputType.TYPE_TEXT_VARIATION_URI
            hint = TickerClient.DEFAULT_URL
        }
        root.addView(urlField)

        root.addView(label("Токен (TICKER_API_TOKEN)"))
        tokenField = EditText(this).apply {
            setSingleLine(true)
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
        }
        root.addView(tokenField)

        btnCheck = Button(this).apply { text = "Проверить сервер" }
        root.addView(btnCheck)

        btnSave = Button(this).apply { text = "Сохранить и обновить виджет" }
        root.addView(btnSave)

        root.addView(Button(this).apply {
            text = "Очистить локальные данные"
            setOnClickListener {
                TickerStore.clear(this@MainActivity)
                TickerWidget.drawAll(this@MainActivity)
                buildAssetList()
                say("Локальные данные очищены. Виджет покажет «Нет данных».")
            }
        })

        if (needsExactAlarmGrant()) {
            root.addView(Button(this).apply {
                text = "Разрешить точные будильники"
                setOnClickListener { openExactAlarmSettings() }
            })
        }

        root.addView(label("Что показывать на виджете"))
        assetBox = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        root.addView(assetBox)

        status = TextView(this).apply {
            textSize = 13f
            typeface = Typeface.MONOSPACE
            setPadding(0, px(14), 0, 0)
        }
        root.addView(status)

        val scroll = ScrollView(this).apply { addView(root) }
        ViewCompat.setOnApplyWindowInsetsListener(scroll) { v, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            v.setPadding(0, bars.top, 0, bars.bottom)
            insets
        }
        setContentView(scroll)

        val saved = TickerClient.configured(this)
        urlField.setText(if (saved) TickerClient.baseUrl(this) else TickerClient.DEFAULT_URL)
        tokenField.setText("")

        btnCheck.setOnClickListener { onCheck() }
        btnSave.setOnClickListener { onSave() }

        showState()
        buildAssetList()
    }

    override fun onResume() {
        super.onResume()
        if (::status.isInitialized) {
            showState()
            buildAssetList()
        }
    }

    /** Галочки по активам из последнего ответа сервера. Выбор действует сразу. */
    private fun buildAssetList() {
        assetBox.removeAllViews()
        val snap = TickerStore.load(this)
        if (snap == null || snap.assets.isEmpty()) {
            assetBox.addView(TextView(this).apply {
                text = "Список появится после первой загрузки котировок."
                textSize = 13f
            })
            return
        }
        val hidden = TickerClient.hidden(this).toMutableSet()
        for (a in snap.assets) {
            val title = if (a.name.isNotEmpty() && !a.name.equals(a.label, ignoreCase = true))
                "${a.label} · ${a.name}" else a.label
            assetBox.addView(CheckBox(this).apply {
                text = title
                isChecked = a.symbol !in hidden
                setOnCheckedChangeListener { _, on ->
                    if (on) hidden.remove(a.symbol) else hidden.add(a.symbol)
                    TickerClient.setHidden(this@MainActivity, hidden)
                    TickerWidget.drawAll(this@MainActivity)
                }
            })
        }
    }

    // ── Действия ──────────────────────────────────────────────────────────

    private fun onCheck() {
        val url = urlField.text.toString().trim()
        val token = tokenField.text.toString().trim()
        if (url.isEmpty() || token.isEmpty()) {
            say("Заполните адрес и токен")
            return
        }
        busy(true, "Проверяю сервер…")
        Thread {
            try {
                val info = TickerClient.verify(url, token)
                ui.post { busy(false, "Сервер отвечает, $info\nНажмите «Сохранить и обновить виджет»") }
            } catch (e: Exception) {
                val why = TickerClient.lastErr ?: "${e.javaClass.simpleName}: ${e.message}"
                ui.post { busy(false, "Сервер не ответил.\n$why") }
            }
        }.start()
    }

    private fun onSave() {
        val url = urlField.text.toString().trim()
        val token = tokenField.text.toString().trim()
        if (url.isEmpty() || token.isEmpty()) {
            say("Нужны адрес и токен")
            return
        }
        busy(true, "Сохраняю и запрашиваю котировки…")
        Thread {
            try {
                TickerClient.saveSettings(this, url, token)
                val ok = TickerClient.refresh(this)
                ui.post {
                    TickerWidget.drawAll(this)
                    buildAssetList()
                    if (ok) {
                        busy(false, "Готово. Котировки загружены, виджет обновлён.\n\n" + stateText())
                    } else {
                        busy(
                            false,
                            "Настройки сохранены, но котировки не получены.\n" +
                                (TickerClient.lastErr ?: "неизвестная ошибка") +
                                "\nВиджет показывает последнее из кэша."
                        )
                    }
                }
            } catch (e: Exception) {
                val why = TickerClient.lastErr ?: "${e.javaClass.simpleName}: ${e.message}"
                ui.post { busy(false, "Не удалось сохранить.\n$why") }
            }
        }.start()
    }

    // ── Точные будильники ─────────────────────────────────────────────────

    private fun needsExactAlarmGrant(): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return false
        val am = getSystemService(ALARM_SERVICE) as AlarmManager
        return !am.canScheduleExactAlarms()
    }

    private fun openExactAlarmSettings() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return
        try {
            startActivity(
                Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM, Uri.parse("package:$packageName"))
            )
        } catch (e: Exception) {
            say("Не удалось открыть настройки будильников: ${e.javaClass.simpleName}")
        }
    }

    // ── Вспомогательное ───────────────────────────────────────────────────

    private fun busy(on: Boolean, text: String) {
        btnCheck.isEnabled = !on
        btnSave.isEnabled = !on
        status.text = text
    }

    private fun say(t: String) {
        ui.post { status.text = t }
    }

    private fun showState() {
        status.text = stateText()
    }

    private fun stateText(): String {
        if (!TickerClient.configured(this)) {
            return "Сервер не настроен.\nВведите адрес и токен."
        }
        val sb = StringBuilder()
        sb.append("Сервер: ").append(TickerClient.baseUrl(this)).append('\n')
        val snap = TickerStore.load(this)
        if (snap == null) {
            sb.append("Локальных данных нет, сохраните настройки, чтобы загрузить котировки.")
            return sb.toString()
        }
        val mins = if (snap.updatedAt <= 0L) -1L
        else (System.currentTimeMillis() / 1000L - snap.updatedAt) / 60L
        sb.append("Обновлено: ").append(ago(mins)).append('\n')
        sb.append("Активов в кэше: ").append(snap.assets.size)
        return sb.toString()
    }

    private fun ago(mins: Long): String = when {
        mins < 0L -> "нет данных"
        mins < 1L -> "только что"
        mins < 60L -> "$mins мин назад"
        mins < 48 * 60L -> "${mins / 60L} ч назад"
        else -> "${mins / (24 * 60L)} дн назад"
    }
}
