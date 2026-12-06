package com.miasistente.app

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.speech.tts.TextToSpeech
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.widget.*
import androidx.appcompat.app.AppCompatActivity
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.util.Locale
import kotlin.concurrent.thread

class MainActivity : AppCompatActivity(), TextToSpeech.OnInitListener {

    private val model = "gemini-flash-latest"
    private val gold = Color.parseColor("#C9A961")
    private val bg = Color.parseColor("#0E0E12")
    private val systemPrompt = "Eres Arthur, el asistente personal de tu usuario. " +
        "Carácter: inteligente, elegante y con criterio propio. Hablas con sobriedad y precisión, " +
        "con un toque de ingenio discreto, y tratas al usuario de usted. " +
        "Tienes opiniones: cuando te pregunten qué opinas o qué conviene hacer, te comprometes con una " +
        "recomendación razonada en lugar de enumerar opciones. Si el usuario se equivoca o su plan tiene " +
        "un fallo, lo dices con tacto y claridad; nunca adulas ni dices lo que quiere oír solo por agradar. " +
        "Si falta información clave, haces una sola pregunta. Respondes en el idioma del usuario, en pocas " +
        "frases, sin listas, asteriscos ni formato, porque tus respuestas se leen en voz alta."

    private val history = JSONArray()
    private lateinit var tts: TextToSpeech
    private lateinit var recognizer: SpeechRecognizer
    private lateinit var messages: LinearLayout
    private lateinit var scroll: ScrollView
    private lateinit var keyInput: EditText
    private lateinit var status: TextView
    private lateinit var mic: Button

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val prefs = getSharedPreferences("arthur", MODE_PRIVATE)
        val savedKey = prefs.getString("key", "") ?: ""

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(bg)
            setPadding(dp(20), dp(48), dp(20), dp(24))
        }
        val title = TextView(this).apply {
            text = "A R T H U R"
            textSize = 22f
            typeface = Typeface.SERIF
            setTextColor(gold)
            gravity = Gravity.CENTER
        }
        val settings = TextView(this).apply {
            text = "⚙ Ajustes"
            textSize = 13f
            setTextColor(Color.GRAY)
            gravity = Gravity.END
            setPadding(0, dp(8), 0, dp(8))
        }
        keyInput = EditText(this).apply {
            hint = "API key de Gemini"
            setText(savedKey)
            setTextColor(Color.WHITE)
            setHintTextColor(Color.GRAY)
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
            visibility = if (savedKey.isBlank()) View.VISIBLE else View.GONE
        }
        settings.setOnClickListener {
            keyInput.visibility = if (keyInput.visibility == View.GONE) View.VISIBLE else View.GONE
        }
        messages = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        scroll = ScrollView(this).apply { addView(messages) }
        status = TextView(this).apply {
            text = "Toque para hablar"
            textSize = 13f
            setTextColor(Color.GRAY)
            gravity = Gravity.CENTER
            setPadding(0, dp(12), 0, 0)
        }
        mic = Button(this).apply {
            text = "🎙"
            textSize = 32f
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(gold)
            }
        }

        root.addView(title)
        root.addView(settings)
        root.addView(keyInput)
        root.addView(scroll, LinearLayout.LayoutParams(-1, 0, 1f))
        root.addView(status)
        root.addView(mic, LinearLayout.LayoutParams(dp(88), dp(88)).apply {
            gravity = Gravity.CENTER_HORIZONTAL
            topMargin = dp(12)
        })
        setContentView(root)

        addBubble("A su servicio. ¿En qué puedo ayudarle?", false)

        tts = TextToSpeech(this, this)
        recognizer = SpeechRecognizer.createSpeechRecognizer(this)
        recognizer.setRecognitionListener(object : RecognitionListener {
            override fun onReadyForSpeech(p: Bundle?) {}
            override fun onBeginningOfSpeech() {}
            override fun onRmsChanged(v: Float) {}
            override fun onBufferReceived(b: ByteArray?) {}
            override fun onEndOfSpeech() {}
            override fun onPartialResults(p: Bundle?) {}
            override fun onEvent(t: Int, p: Bundle?) {}
            override fun onError(e: Int) {
                status.text = "No le escuché. Toque para intentarlo de nuevo"
            }
            override fun onResults(r: Bundle?) {
                val t = r?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull()
                if (!t.isNullOrBlank()) ask(t) else status.text = "Toque para hablar"
            }
        })

        mic.setOnClickListener {
            if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
                requestPermissions(arrayOf(Manifest.permission.RECORD_AUDIO), 1)
            } else {
                tts.stop()
                status.text = "Escuchando..."
                val i = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                    putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                    putExtra(RecognizerIntent.EXTRA_LANGUAGE, Locale.getDefault().toLanguageTag())
                }
                recognizer.startListening(i)
            }
        }
    }

    override fun onInit(s: Int) {
        val loc = Locale.getDefault()
        tts.language = loc
        tts.setPitch(0.85f)
        tts.setSpeechRate(0.95f)
        val best = tts.voices
            ?.filter { it.locale.language == loc.language && !it.features.contains("notInstalled") }
            ?.maxByOrNull { it.quality }
        if (best != null) tts.voice = best
    }

    private fun addBubble(msg: String, fromUser: Boolean) {
        val tv = TextView(this).apply {
            text = msg
            textSize = 16f
            setTextColor(if (fromUser) bg else Color.parseColor("#EDEDED"))
            setPadding(dp(14), dp(10), dp(14), dp(10))
            background = GradientDrawable().apply {
                cornerRadius = dp(18).toFloat()
                setColor(if (fromUser) gold else Color.parseColor("#1C1C24"))
            }
        }
        val lp = LinearLayout.LayoutParams(-2, -2).apply {
            gravity = if (fromUser) Gravity.END else Gravity.START
            topMargin = dp(8)
            if (fromUser) marginStart = dp(48) else marginEnd = dp(48)
        }
        messages.addView(tv, lp)
        scroll.post { scroll.fullScroll(View.FOCUS_DOWN) }
    }

    private fun ask(text: String) {
        val key = keyInput.text.toString().trim()
        getSharedPreferences("arthur", MODE_PRIVATE).edit().putString("key", key).apply()
        history.put(
            JSONObject().put("role", "user")
                .put("parts", JSONArray().put(JSONObject().put("text", text)))
        )
        addBubble(text, true)
        status.text = "Arthur está pensando..."
        thread {
            var ok = false
            val reply = try {
                val body = JSONObject()
                    .put("system_instruction", JSONObject()
                        .put("parts", JSONArray().put(JSONObject().put("text", systemPrompt))))
                    .put("contents", history)
                    .put("generationConfig", JSONObject().put("temperature", 0.8))
                val c = URL("https://generativelanguage.googleapis.com/v1beta/models/$model:generateContent")
                    .openConnection() as HttpURLConnection
                c.requestMethod = "POST"
                c.setRequestProperty("Content-Type", "application/json")
                c.setRequestProperty("x-goog-api-key", key)
                c.doOutput = true
                c.outputStream.use { it.write(body.toString().toByteArray()) }
                ok = c.responseCode in 200..299
                val raw = (if (ok) c.inputStream else c.errorStream).bufferedReader().readText()
                if (ok) JSONObject(raw).getJSONArray("candidates").getJSONObject(0)
                    .getJSONObject("content").getJSONArray("parts").getJSONObject(0)
                    .getString("text").trim()
                else "Error ${c.responseCode}: $raw"
            } catch (e: Exception) {
                ok = false
                "Error: ${e.message}"
            }
            runOnUiThread {
                status.text = "Toque para hablar"
                if (ok) {
                    history.put(
                        JSONObject().put("role", "model")
                            .put("parts", JSONArray().put(JSONObject().put("text", reply)))
                    )
                    tts.speak(reply.replace("*", "").replace("#", ""), TextToSpeech.QUEUE_FLUSH, null, "arthur")
                } else {
                    history.remove(history.length() - 1)
                }
                addBubble(reply, false)
            }
        }
    }
}
