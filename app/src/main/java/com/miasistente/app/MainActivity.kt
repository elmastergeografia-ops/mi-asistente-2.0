package com.miasistente.app

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Bundle
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.speech.tts.TextToSpeech
import android.widget.*
import androidx.appcompat.app.AppCompatActivity
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.util.Locale
import kotlin.concurrent.thread

class MainActivity : AppCompatActivity(), TextToSpeech.OnInitListener {

    private val systemPrompt = "Eres Arthur, un asistente personal. Eres inteligente, elegante y con criterio: hablas con claridad y sobriedad, das tu opinión honesta cuando conviene y no adulas. Respondes en el idioma del usuario y en frases breves, porque tus respuestas se leen en voz alta."
    private val history = JSONArray()
    private lateinit var tts: TextToSpeech
    private lateinit var recognizer: SpeechRecognizer
    private lateinit var chat: TextView
    private lateinit var keyInput: EditText
    private lateinit var mic: Button

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val prefs = getSharedPreferences("arthur", MODE_PRIVATE)
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(32, 64, 32, 32)
        }
        keyInput = EditText(this).apply {
            hint = "API key de Claude"
            setText(prefs.getString("key", ""))
        }
        chat = TextView(this).apply {
            textSize = 16f
            text = "Arthur: A su servicio.\n\n"
        }
        val scroll = ScrollView(this).apply { addView(chat) }
        mic = Button(this).apply { text = "Hablar con Arthur" }
        root.addView(keyInput)
        root.addView(scroll, LinearLayout.LayoutParams(-1, 0, 1f))
        root.addView(mic)
        setContentView(root)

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
            override fun onError(e: Int) { mic.text = "Hablar con Arthur" }
            override fun onResults(r: Bundle?) {
                mic.text = "Hablar con Arthur"
                val t = r?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull()
                if (!t.isNullOrBlank()) ask(t)
            }
        })

        mic.setOnClickListener {
            if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
                requestPermissions(arrayOf(Manifest.permission.RECORD_AUDIO), 1)
            } else {
                tts.stop()
                mic.text = "Escuchando..."
                val i = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                    putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                    putExtra(RecognizerIntent.EXTRA_LANGUAGE, Locale.getDefault().toLanguageTag())
                }
                recognizer.startListening(i)
            }
        }
    }

    override fun onInit(status: Int) {
        tts.language = Locale.getDefault()
    }

    private fun ask(text: String) {
        val key = keyInput.text.toString().trim()
        getSharedPreferences("arthur", MODE_PRIVATE).edit().putString("key", key).apply()
        history.put(JSONObject().put("role", "user").put("content", text))
        chat.append("Tú: $text\n\n")
        thread {
            var ok = false
            val reply = try {
                val body = JSONObject()
                    .put("model", "claude-sonnet-5-5")
                    .put("max_tokens", 500)
                    .put("system", systemPrompt)
                    .put("messages", history)
                val c = URL("https://api.anthropic.com/v1/messages").openConnection() as HttpURLConnection
                c.requestMethod = "POST"
                c.setRequestProperty("content-type", "application/json")
                c.setRequestProperty("x-api-key", key)
                c.setRequestProperty("anthropic-version", "2023-06-01")
                c.doOutput = true
                c.outputStream.use { it.write(body.toString().toByteArray()) }
                ok = c.responseCode in 200..299
                val raw = (if (ok) c.inputStream else c.errorStream).bufferedReader().readText()
                if (ok) JSONObject(raw).getJSONArray("content").getJSONObject(0).getString("text")
                else "Error ${c.responseCode}: $raw"
            } catch (e: Exception) {
                "Error: ${e.message}"
            }
            runOnUiThread {
                if (ok) {
                    history.put(JSONObject().put("role", "assistant").put("content", reply))
                    tts.speak(reply, TextToSpeech.QUEUE_FLUSH, null, "arthur")
                } else {
                    history.remove(history.length() - 1)
                }
                chat.append("Arthur: $reply\n\n")
            }
        }
    }
}
