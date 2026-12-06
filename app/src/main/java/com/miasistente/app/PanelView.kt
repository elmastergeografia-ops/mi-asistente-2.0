package com.miasistente.app

import android.Manifest
import android.content.ContentUris
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.BatteryManager
import android.provider.CalendarContract
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.widget.*
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.concurrent.thread
import kotlin.math.roundToInt

object Weather {
    private fun get(url: String): JSONObject {
        val c = URL(url).openConnection() as HttpURLConnection
        c.connectTimeout = 8000
        c.readTimeout = 8000
        return JSONObject(c.inputStream.bufferedReader().readText())
    }

    private fun describe(code: Int) = when (code) {
        0 -> "despejado"
        1, 2 -> "poco nuboso"
        3 -> "nublado"
        45, 48 -> "niebla"
        in 51..57 -> "llovizna"
        in 61..67 -> "lluvia"
        in 71..77 -> "nieve"
        in 80..82 -> "chubascos"
        in 85..86 -> "chubascos de nieve"
        in 95..99 -> "tormenta"
        else -> "variable"
    }

    fun summary(city: String): String {
        val g = get("https://geocoding-api.open-meteo.com/v1/search?count=1&language=es&name=" + Uri.encode(city))
        val res = g.optJSONArray("results") ?: throw Exception("No encontré la ciudad '$city'")
        val place = res.getJSONObject(0)
        val lat = place.getDouble("latitude")
        val lon = place.getDouble("longitude")
        val w = get(
            "https://api.open-meteo.com/v1/forecast?latitude=$lat&longitude=$lon" +
                "&current=temperature_2m,weather_code" +
                "&daily=temperature_2m_max,temperature_2m_min,precipitation_probability_max" +
                "&timezone=auto&forecast_days=1"
        )
        val cur = w.getJSONObject("current")
        val day = w.getJSONObject("daily")
        val t = cur.getDouble("temperature_2m").roundToInt()
        val max = day.getJSONArray("temperature_2m_max").getDouble(0).roundToInt()
        val min = day.getJSONArray("temperature_2m_min").getDouble(0).roundToInt()
        val rain = day.getJSONArray("precipitation_probability_max").optInt(0, 0)
        return "${place.getString("name")}: $t°C, ${describe(cur.getInt("weather_code"))}. " +
            "Máx $max° / mín $min°. Probabilidad de lluvia: $rain%"
    }
}

class PanelView(
    private val act: AppCompatActivity,
    savedKey: String,
    private val onClear: () -> Unit
) : ScrollView(act) {

    private val cyan = Color.parseColor("#19E3F0")
    private val dim = Color.parseColor("#7F98A0")
    private val cardBg = Color.parseColor("#06181D")
    private val border = Color.parseColor("#0E4A53")
    private val prefs = act.getSharedPreferences("arthur", Context.MODE_PRIVATE)
    private val weatherText = TextView(act)
    private val agendaText = TextView(act)
    private val batteryText = TextView(act)
    private val memoryText = TextView(act)
    private var ready = false
    val keyInput: EditText
    private val cityInput: EditText

    private fun dp(v: Int) = (v * act.resources.displayMetrics.density).toInt()

    private fun pill(fill: Int, stroke: Int, r: Int) = GradientDrawable().apply {
        cornerRadius = r.toFloat()
        setColor(fill)
        setStroke(dp(1), stroke)
    }

    private fun field(hintText: String, value: String) = EditText(act).apply {
        hint = hintText
        setText(value)
        setTextColor(Color.WHITE)
        setHintTextColor(dim)
        background = pill(cardBg, border, dp(14))
        setPadding(dp(14), dp(12), dp(14), dp(12))
    }

    private fun label(t: String) = TextView(act).apply {
        text = t
        textSize = 12f
        setTextColor(cyan)
        letterSpacing = 0.2f
        setTypeface(Typeface.SANS_SERIF, Typeface.BOLD)
    }

    private fun card(t: String, body: TextView): LinearLayout {
        body.textSize = 15f
        body.setTextColor(Color.parseColor("#EAFBFD"))
        body.setPadding(0, dp(6), 0, 0)
        return LinearLayout(act).apply {
            orientation = LinearLayout.VERTICAL
            background = pill(cardBg, border, dp(16))
            setPadding(dp(16), dp(14), dp(16), dp(14))
            addView(label(t))
            addView(body)
        }
    }

    private fun button(t: String, onClick: () -> Unit) = TextView(act).apply {
        text = t
        textSize = 15f
        setTextColor(cyan)
        gravity = Gravity.CENTER
        setTypeface(null, Typeface.BOLD)
        background = pill(cardBg, border, dp(14))
        setPadding(dp(16), dp(14), dp(16), dp(14))
        setOnClickListener { onClick() }
    }

    init {
        keyInput = field("API key de Gemini", savedKey)
        keyInput.inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
        cityInput = field("Ciudad (para el clima)", prefs.getString("city", "") ?: "")

        val col = LinearLayout(act).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, dp(4), 0, dp(24))
        }
        fun add(v: View, top: Int = 12) {
            col.addView(v, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(top) })
        }

        add(label("PANEL"), 0)
        add(card("CLIMA", weatherText))
        add(card("PRÓXIMOS EVENTOS", agendaText))
        add(card("BATERÍA", batteryText))
        add(card("LO QUE ARTHUR SABE DE USTED", memoryText))
        add(label("AJUSTES"), 20)
        add(keyInput, 8)
        add(cityInput, 8)
        add(button("Guardar ajustes") { save() })
        add(button("Borrar conversación") { onClear() })
        add(button("Borrar recuerdos y rutinas") { confirmWipe() })
        addView(col)
        ready = true
    }

    private fun save() {
        prefs.edit()
            .putString("key", keyInput.text.toString().trim())
            .putString("city", cityInput.text.toString().trim())
            .apply()
        Toast.makeText(act, "Ajustes guardados", Toast.LENGTH_SHORT).show()
        refresh()
    }

    private fun confirmWipe() {
        AlertDialog.Builder(act)
            .setMessage("¿Borrar todo lo que Arthur recuerda y sus rutinas?")
            .setPositiveButton("Borrar") { _, _ ->
                Memory(act).clearAll()
                refresh()
            }
            .setNegativeButton("Cancelar", null)
            .show()
    }

    override fun onVisibilityChanged(changedView: View, visibility: Int) {
        super.onVisibilityChanged(changedView, visibility)
        if (ready && changedView === this && visibility == View.VISIBLE) refresh()
    }

    override fun onWindowFocusChanged(hasWindowFocus: Boolean) {
        super.onWindowFocusChanged(hasWindowFocus)
        if (ready && hasWindowFocus && getVisibility() == View.VISIBLE) refresh()
    }

    fun refresh() {
        // Batería
        val b = act.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        if (b != null) {
            val lvl = b.getIntExtra(BatteryManager.EXTRA_LEVEL, -1)
            val scale = b.getIntExtra(BatteryManager.EXTRA_SCALE, 100)
            val st = b.getIntExtra(BatteryManager.EXTRA_STATUS, -1)
            val charging = st == BatteryManager.BATTERY_STATUS_CHARGING || st == BatteryManager.BATTERY_STATUS_FULL
            batteryText.text = "${lvl * 100 / scale}%" + (if (charging) " · cargando" else "")
        }

        // Memoria
        val mem = Memory(act)
        val facts = mem.facts()
        val routines = mem.routines()
        val sb = StringBuilder()
        if (facts.isEmpty()) {
            sb.append("Aún no sabe nada. Dígale: «Arthur, recuerda que...»")
        } else {
            facts.takeLast(6).forEach { sb.append("• ").append(it).append("\n") }
            if (facts.size > 6) sb.append("(+${facts.size - 6} más)\n")
        }
        if (routines.isNotEmpty()) sb.append("\nRutinas: ").append(routines.keys.joinToString(", "))
        memoryText.text = sb.toString().trim()

        // Calendario
        if (act.checkSelfPermission(Manifest.permission.READ_CALENDAR) != PackageManager.PERMISSION_GRANTED) {
            agendaText.text = "Toque aquí para dar permiso de calendario"
            agendaText.setOnClickListener {
                act.requestPermissions(arrayOf(Manifest.permission.READ_CALENDAR), 3)
            }
        } else {
            agendaText.setOnClickListener(null)
            thread {
                val s = try { upcoming() } catch (e: Exception) { "No pude leer el calendario" }
                post { agendaText.text = s }
            }
        }

        // Clima
        val city = prefs.getString("city", "") ?: ""
        if (city.isBlank()) {
            weatherText.text = "Escriba su ciudad en Ajustes (abajo) y toque Guardar"
        } else {
            weatherText.text = "Consultando..."
            thread {
                val s = try { Weather.summary(city) } catch (e: Exception) { "No pude obtener el clima" }
                post { weatherText.text = s }
            }
        }
    }

    private fun upcoming(): String {
        val from = System.currentTimeMillis()
        val b = CalendarContract.Instances.CONTENT_URI.buildUpon()
        ContentUris.appendId(b, from)
        ContentUris.appendId(b, from + 7 * 86400000L)
        val fmt = SimpleDateFormat("EEE d MMM · HH:mm", Locale.getDefault())
        val out = ArrayList<String>()
        act.contentResolver.query(
            b.build(),
            arrayOf(CalendarContract.Instances.TITLE, CalendarContract.Instances.BEGIN),
            null, null, "${CalendarContract.Instances.BEGIN} ASC"
        )?.use {
            while (it.moveToNext() && out.size < 4) {
                out.add("• ${fmt.format(Date(it.getLong(1)))}  ${it.getString(0) ?: ""}")
            }
        }
        return if (out.isEmpty()) "Nada en los próximos 7 días" else out.joinToString("\n")
    }
}
