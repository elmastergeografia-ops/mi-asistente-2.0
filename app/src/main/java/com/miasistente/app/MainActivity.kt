package com.miasistente.app

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.text.InputType
import android.text.SpannableString
import android.text.Spanned
import android.text.style.ForegroundColorSpan
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.view.inputmethod.EditorInfo
import android.widget.*
import androidx.appcompat.app.AppCompatActivity
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.concurrent.thread

class MainActivity : AppCompatActivity(), TextToSpeech.OnInitListener {

    private val model = "gemini-flash-latest"
    private val cyan = Color.parseColor("#19E3F0")
    private val dim = Color.parseColor("#7F98A0")
    private val bg = Color.parseColor("#02080C")
    private val panel = Color.parseColor("#06181D")
    private val line = Color.parseColor("#0E4A53")
    private val systemPrompt = "Eres Arthur, el asistente personal de tu usuario. " +
        "Carácter: inteligente, elegante y con criterio propio. Hablas con sobriedad y precisión, " +
        "con un toque de ingenio discreto, y tratas al usuario de usted. " +
        "Tienes opiniones: cuando te pregunten qué opinas o qué conviene hacer, te comprometes con una " +
        "recomendación razonada en lugar de enumerar opciones. Si el usuario se equivoca o su plan tiene " +
        "un fallo, lo dices con tacto y claridad; nunca adulas ni dices lo que quiere oír solo por agradar. " +
        "Si falta información clave, haces una sola pregunta. Respondes en el idioma del usuario, en pocas " +
        "frases, sin listas, asteriscos ni formato, porque tus respuestas se leen en voz alta."

    private val history = JSONArray()
    private val tabs = ArrayList<TextView>()
    private val handler = Handler(Looper.getMainLooper())
    private var voiceOn = true
    private lateinit var pages: List<View>
    private lateinit var tts: TextToSpeech
    private lateinit var recognizer: SpeechRecognizer
    private lateinit var orb: OrbView
    private lateinit var messages: LinearLayout
    private lateinit var scroll: ScrollView
    private lateinit var keyInput: EditText
    private lateinit var input: EditText
    private lateinit var statusText: TextView
    private lateinit var hintText: TextView
    private lateinit var clock: TextView
    private lateinit var dateText: TextView
    private lateinit var voiceIcon: TextView

    private val tick = object : Runnable {
        override fun run() {
            updateClock()
            handler.postDelayed(this, 1000)
        }
    }

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    private fun pill(fill: Int, stroke: Int, radius: Int) = GradientDrawable().apply {
        cornerRadius = radius.toFloat()
        setColor(fill)
        setStroke(dp(1), stroke)
    }

    private fun control(icon: String, label: String, size: Int, filled: Boolean, onClick: () -> Unit): Pair<LinearLayout, TextView> {
        val circle = TextView(this).apply {
            text = icon
            textSize = if (filled) 28f else 20f
            gravity = Gravity.CENTER
            setTextColor(if (filled) Color.parseColor("#02161A") else cyan)
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                if (filled) {
                    setColor(Color.parseColor("#7FF0F8"))
                } else {
                    setColor(panel)
                    setStroke(dp(1), line)
                }
            }
        }
        val caption = TextView(this).apply {
            text = label
            textSize = 13f
            setTextColor(if (filled) Color.WHITE else dim)
            gravity = Gravity.CENTER
            setTypeface(null, Typeface.BOLD)
            setPadding(0, dp(6), 0, 0)
        }
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setOnClickListener { onClick() }
        }
        box.addView(circle, LinearLayout.LayoutParams(dp(size), dp(size)))
        box.addView(caption)
        return Pair(box, circle)
    }

    private fun actionButton(label: String, onClick: () -> Unit) = TextView(this).apply {
        text = label
        textSize = 15f
        setTextColor(cyan)
        gravity = Gravity.CENTER
        setTypeface(null, Typeface.BOLD)
        background = pill(panel, line, dp(14))
        setPadding(dp(16), dp(14), dp(16), dp(14))
        setOnClickListener { onClick() }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.statusBarColor = bg
        window.navigationBarColor = bg
        window.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE)
        val savedKey = getSharedPreferences("arthur", MODE_PRIVATE).getString("key", "") ?: ""

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = GridDrawable(dp(36).toFloat())
            setPadding(dp(16), dp(40), dp(16), dp(16))
        }

        // ---------- Cabecera ----------
        val logo = View(this).apply {
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(Color.parseColor("#02090C"))
                setStroke(dp(4), cyan)
            }
        }
        val titleView = TextView(this).apply {
            text = "ARTHUR"
            textSize = 22f
            setTextColor(cyan)
            letterSpacing = 0.25f
            setTypeface(Typeface.SANS_SERIF, Typeface.BOLD)
        }
        statusText = TextView(this).apply {
            textSize = 13f
            setTextColor(dim)
        }
        val names = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            addView(titleView)
            addView(statusText)
        }
        val gear = TextView(this).apply {
            text = "⚙"
            textSize = 20f
            gravity = Gravity.CENTER
            setTextColor(cyan)
            background = pill(panel, line, dp(14))
            setOnClickListener { showTab(2) }
        }
        val header = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            addView(logo, LinearLayout.LayoutParams(dp(48), dp(48)))
            addView(names, LinearLayout.LayoutParams(0, -2, 1f).apply { marginStart = dp(12) })
            addView(gear, LinearLayout.LayoutParams(dp(44), dp(44)))
        }

        // ---------- Reloj ----------
        clock = TextView(this).apply {
            textSize = 46f
            setTextColor(Color.WHITE)
            gravity = Gravity.CENTER
            setTypeface(Typeface.MONOSPACE, Typeface.BOLD)
            letterSpacing = 0.08f
        }
        dateText = TextView(this).apply {
            textSize = 13f
            setTextColor(dim)
            gravity = Gravity.CENTER
            letterSpacing = 0.2f
        }

        // ---------- Página Voz ----------
        orb = OrbView(this)
        orb.setOnClickListener { listen() }
        hintText = TextView(this).apply {
            textSize = 14f
            setTextColor(dim)
            gravity = Gravity.CENTER
            setPadding(0, 0, 0, dp(16))
        }
        val (vBox, vIcon) = control("🔊", "Con voz", 56, false) { toggleVoice() }
        voiceIcon = vIcon
        val (mBox, _) = control("🎙", "Hablar", 80, true) { listen() }
        val (wBox, _) = control("✎", "Escribir", 56, false) {
            showTab(1)
            input.requestFocus()
        }
        val controls = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            listOf(vBox, mBox, wBox).forEach { addView(it, LinearLayout.LayoutParams(0, -2, 1f)) }
        }
        val voicePage = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            addView(orb, LinearLayout.LayoutParams(-1, 0, 1f))
            addView(hintText, LinearLayout.LayoutParams(-1, -2))
            addView(controls, LinearLayout.LayoutParams(-1, -2))
        }

        // ---------- Página Chat ----------
        messages = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        scroll = ScrollView(this).apply { addView(messages) }
        input = EditText(this).apply {
            hint = "Escriba a Arthur..."
            setHintTextColor(dim)
            setTextColor(Color.WHITE)
            textSize = 15f
            setSingleLine(true)
            imeOptions = EditorInfo.IME_ACTION_SEND
            background = pill(panel, line, dp(22))
            setPadding(dp(16), dp(10), dp(16), dp(10))
            setOnEditorActionListener { _, _, _ ->
                sendTyped()
                true
            }
        }
        val send = TextView(this).apply {
            text = "➤"
            textSize = 18f
            gravity = Gravity.CENTER
            setTextColor(bg)
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(cyan)
            }
            setOnClickListener { sendTyped() }
        }
        val inputRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(8), 0, 0)
            addView(input, LinearLayout.LayoutParams(0, -2, 1f))
            addView(send, LinearLayout.LayoutParams(dp(46), dp(46)).apply { marginStart = dp(8) })
        }
        val chatPage = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            addView(scroll, LinearLayout.LayoutParams(-1, 0, 1f))
            addView(inputRow, LinearLayout.LayoutParams(-1, -2))
        }

        // ---------- Página Panel ----------
        keyInput = EditText(this).apply {
            hint = "API key de Gemini"
            setText(savedKey)
            setTextColor(Color.WHITE)
            setHintTextColor(dim)
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
            background = pill(panel, line, dp(14))
            setPadding(dp(14), dp(12), dp(14), dp(12))
        }
        val panelTitle = TextView(this).apply {
            text = "AJUSTES"
            textSize = 16f
            setTextColor(cyan)
            letterSpacing = 0.2f
            setTypeface(Typeface.SANS_SERIF, Typeface.BOLD)
        }
        val keyLabel = TextView(this).apply {
            text = "Clave de Gemini (se guarda solo en este teléfono)"
            textSize = 13f
            setTextColor(dim)
            setPadding(0, dp(16), 0, dp(6))
        }
        val saveBtn = actionButton("Guardar clave") {
            saveKey()
            Toast.makeText(this, "Clave guardada", Toast.LENGTH_SHORT).show()
        }
        val clearBtn = actionButton("Borrar conversación") { clearChat() }
        val modelInfo = TextView(this).apply {
            text = "Modelo: $model"
            textSize = 12f
            setTextColor(dim)
            setPadding(0, dp(16), 0, 0)
        }
        val panelPage = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            addView(panelTitle)
            addView(keyLabel)
            addView(keyInput, LinearLayout.LayoutParams(-1, -2))
            addView(saveBtn, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(12) })
            addView(clearBtn, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(12) })
            addView(modelInfo)
        }

                pages = listOf(voicePage, chatPage, PanelView(this, savedKey) { clearChat() })
        val container = FrameLayout(this)
        pages.forEach { container.addView(it, FrameLayout.LayoutParams(-1, -1)) }

        // ---------- Navegación ----------
        val nav = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            background = pill(Color.parseColor("#05131A"), line, dp(22))
            setPadding(dp(6), dp(6), dp(6), dp(6))
        }
        listOf("🎙  Voz", "💬  Chat", "▦  Panel").forEachIndexed { i, label ->
            val tv = TextView(this).apply {
                text = label
                textSize = 15f
                gravity = Gravity.CENTER
                setTypeface(null, Typeface.BOLD)
                setPadding(0, dp(12), 0, dp(12))
                setOnClickListener { showTab(i) }
            }
            tabs.add(tv)
            nav.addView(tv, LinearLayout.LayoutParams(0, -2, 1f))
        }

        root.addView(header)
        root.addView(clock, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(12) })
        root.addView(dateText)
        root.addView(container, LinearLayout.LayoutParams(-1, 0, 1f).apply { topMargin = dp(8) })
        root.addView(nav, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(10) })
        setContentView(root)

        showTab(0)
        setState(0)
        updateClock()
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
                setState(0)
                hintText.text = "No le escuché. Toque el núcleo para intentarlo de nuevo"
            }
            override fun onResults(r: Bundle?) {
                val t = r?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull()
                if (!t.isNullOrBlank()) ask(t) else setState(0)
            }
        })
    }

    override fun onResume() {
        super.onResume()
        handler.post(tick)
    }

    override fun onPause() {
        handler.removeCallbacks(tick)
        super.onPause()
    }

    override fun onDestroy() {
        tts.shutdown()
        recognizer.destroy()
        super.onDestroy()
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
        tts.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
            override fun onStart(id: String?) { runOnUiThread { setState(3) } }
            override fun onDone(id: String?) { runOnUiThread { setState(0) } }
            override fun onError(id: String?) { runOnUiThread { setState(0) } }
        })
    }

    override fun onRequestPermissionsResult(code: Int, perms: Array<out String>, res: IntArray) {
        super.onRequestPermissionsResult(code, perms, res)
                if (code == 1 && res.isNotEmpty() && res[0] == PackageManager.PERMISSION_GRANTED) listen()
    }

    // ---------- Utilidades de interfaz ----------
    private fun showTab(i: Int) {
        pages.forEachIndexed { idx, v -> v.visibility = if (idx == i) View.VISIBLE else View.GONE }
        tabs.forEachIndexed { idx, t ->
            t.setTextColor(if (idx == i) cyan else dim)
            t.background = if (idx == i) pill(Color.parseColor("#0A2A31"), Color.parseColor("#14707B"), dp(18)) else null
        }
        if (i == 1) scroll.post { scroll.fullScroll(View.FOCUS_DOWN) }
    }

    private fun setState(s: Int) {
        orb.state = s
        val label = listOf("En línea", "Escuchando...", "Pensando...", "Hablando...")[s]
        val sp = SpannableString("● $label")
        sp.setSpan(ForegroundColorSpan(Color.parseColor("#22C55E")), 0, 1, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        statusText.text = sp
        hintText.text = when (s) {
            1 -> "Le escucho..."
            2 -> "Arthur está pensando..."
            3 -> "Arthur está hablando. Toque el núcleo para interrumpir"
            else -> "Toque el núcleo para hablar con Arthur"
        }
    }

    private fun updateClock() {
        val d = Date()
        clock.text = SimpleDateFormat("HH:mm", Locale.getDefault()).format(d)
        dateText.text = SimpleDateFormat("EEEE • d MMM", Locale.getDefault()).format(d)
            .uppercase().replace(".", "")
    }

    private fun addBubble(msg: String, fromUser: Boolean) {
        val tv = TextView(this).apply {
            text = msg
            textSize = 16f
            setTextColor(Color.parseColor("#EAFBFD"))
            setPadding(dp(14), dp(10), dp(14), dp(10))
            background = if (fromUser) pill(Color.parseColor("#0F4C55"), Color.parseColor("#14707B"), dp(18))
            else pill(Color.parseColor("#071A20"), line, dp(18))
        }
        val lp = LinearLayout.LayoutParams(-2, -2).apply {
            gravity = if (fromUser) Gravity.END else Gravity.START
            topMargin = dp(8)
            if (fromUser) marginStart = dp(48) else marginEnd = dp(48)
        }
        messages.addView(tv, lp)
        scroll.post { scroll.fullScroll(View.FOCUS_DOWN) }
    }

    private fun saveKey() {
        getSharedPreferences("arthur", MODE_PRIVATE).edit()
            .putString("key", keyInput.text.toString().trim()).apply()
    }

    private fun clearChat() {
        while (history.length() > 0) history.remove(0)
        messages.removeAllViews()
        addBubble("A su servicio. ¿En qué puedo ayudarle?", false)
    }

    private fun toggleVoice() {
        voiceOn = !voiceOn
        voiceIcon.text = if (voiceOn) "🔊" else "🔇"
        if (!voiceOn) tts.stop()
    }

    private fun sendTyped() {
        val t = input.text.toString().trim()
        if (t.isNotEmpty()) {
            input.setText("")
            ask(t)
        }
    }

    // ---------- Voz ----------
        private fun listen() {
                    if (orb.state == 2) {
            abortAsk("Petición cancelada.")
            return
                    }
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(arrayOf(Manifest.permission.RECORD_AUDIO), 1)
            return
        }
        tts.stop()
        setState(1)
        val i = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, Locale.getDefault().toLanguageTag())
        }
        recognizer.startListening(i)
    }
        
                    // ---------- Conexión con Gemini ----------
    private val phone by lazy { PhoneTools(this) }
    private val extra by lazy { ExtraTools(this, phone) }
    private val toolDecls: JSONArray by lazy {
        val all = phone.declarations.getJSONObject(0).getJSONArray("function_declarations")
        val ex = extra.declarations
        for (i in 0 until ex.length()) all.put(ex.getJSONObject(i))
        JSONArray().put(JSONObject().put("function_declarations", all))
    }

    private var reqId = 0
    @Volatile private var activeConn: HttpURLConnection? = null
    private var watchdog: Runnable? = null

    private fun systemNow(): String {
        val now = SimpleDateFormat("EEEE d 'de' MMMM 'de' yyyy, HH:mm", Locale.getDefault()).format(Date())
        return systemPrompt + " Fecha y hora actuales: $now. " +
            "Puedes controlar el teléfono con las herramientas disponibles: abrir apps, calendario, " +
            "WhatsApp, SMS, correo, llamadas, alarmas, temporizadores, linterna, volumen, música, clima, " +
            "búsquedas y mapas. Úsalas cuando el usuario lo pida y confirma con una frase breve lo que hiciste. " +
            "Android no permite enviar mensajes ni guardar eventos sin que el usuario pulse el botón final: " +
            "dile que solo debe confirmar en pantalla. " +
            "Si falta un dato imprescindible (hora, destinatario o mensaje), pregúntalo antes de actuar. " +
            "Memoria: cuando el usuario te cuente un dato personal duradero (nombre, familia, gustos, hábitos) " +
            "o te pida que recuerdes algo, usa la herramienta recordar con una frase breve; guarda solo lo que " +
            "el usuario te diga directamente y nunca contraseñas, números de tarjeta ni datos médicos. " +
            "Rutinas: si el usuario te pide crear una rutina, usa guardar_rutina con los pasos en lenguaje " +
            "natural, incluyendo datos concretos como horas o niveles de volumen." +
            Memory(this).promptBlock()
    }

    private fun friendlyError(code: Int, raw: String): String = when (code) {
        400, 403 -> "Gemini rechazó la petición (código $code). Revise que su API key sea válida. Detalle: ${raw.take(150)}"
        404 -> "El modelo indicado no existe (código 404). Hay que cambiar el nombre del modelo en el código."
        429 -> "Se alcanzó el límite de uso de Gemini. Espere un minuto e inténtelo de nuevo."
        500, 503 -> "Gemini está saturado en este momento. Inténtelo de nuevo en unos segundos."
        else -> "Error $code: ${raw.take(200)}"
    }

    private fun abortAsk(msg: String) {
        reqId++
        watchdog?.let { handler.removeCallbacks(it) }
        val c = activeConn
        if (c != null) {
            thread {
                try { c.disconnect() } catch (e: Exception) { }
            }
        }
        phone.pending = null
        setState(0)
        addBubble(msg, false)
    }

    private fun ask(text: String) {
        val key = (getSharedPreferences("arthur", MODE_PRIVATE).getString("key", "") ?: "").trim()
        if (key.isBlank()) {
            showTab(2)
            setState(0)
            Toast.makeText(this, "Falta la API key de Gemini (Ajustes, abajo)", Toast.LENGTH_LONG).show()
            return
        }
        // La conversación se trabaja en una copia y solo se guarda si todo sale bien
        val convo = JSONArray(history.toString())
        convo.put(
            JSONObject().put("role", "user")
                .put("parts", JSONArray().put(JSONObject().put("text", text)))
        )
        addBubble(text, true)
        setState(2)
        phone.pending = null
        val id = ++reqId
        val wd = Runnable {
            if (id == reqId) {
                abortAsk("Arthur tardó demasiado en responder. Revise su conexión e inténtelo de nuevo.")
            }
        }
        watchdog = wd
        handler.postDelayed(wd, 75000)

        thread {
            var ok = false
            var reply = ""
            try {
                var rounds = 0
                while (rounds < 6 && id == reqId) {
                    rounds++
                    val body = JSONObject()
                        .put("system_instruction", JSONObject()
                            .put("parts", JSONArray().put(JSONObject().put("text", systemNow()))))
                        .put("contents", convo)
                        .put("tools", toolDecls)
                        .put("generationConfig", JSONObject().put("temperature", 0.8))
                    val c = URL("https://generativelanguage.googleapis.com/v1beta/models/$model:generateContent")
                        .openConnection() as HttpURLConnection
                    activeConn = c
                    c.connectTimeout = 15000
                    c.readTimeout = 45000
                    c.requestMethod = "POST"
                    c.setRequestProperty("Content-Type", "application/json")
                    c.setRequestProperty("x-goog-api-key", key)
                    c.doOutput = true
                    c.outputStream.use { it.write(body.toString().toByteArray()) }
                    val code = c.responseCode
                    val raw = (if (code in 200..299) c.inputStream else c.errorStream)
                        ?.bufferedReader()?.readText() ?: ""
                    if (code !in 200..299) {
                        reply = friendlyError(code, raw)
                        break
                    }
                    val content = JSONObject(raw).getJSONArray("candidates").getJSONObject(0).getJSONObject("content")
                    convo.put(content)
                    val parts = content.optJSONArray("parts") ?: JSONArray()
                    val results = JSONArray()
                    val sb = StringBuilder()
                    for (i in 0 until parts.length()) {
                        val p = parts.getJSONObject(i)
                        if (p.has("functionCall")) {
                            val fc = p.getJSONObject("functionCall")
                            val name = fc.getString("name")
                            val args = fc.optJSONObject("args") ?: JSONObject()
                            val out = if (extra.handles(name)) extra.run(name, args) else phone.run(name, args)
                            results.put(
                                JSONObject().put(
                                    "functionResponse",
                                    JSONObject().put("name", name).put("response", out)
                                )
                            )
                        } else if (p.has("text") && !p.optBoolean("thought", false)) {
                            sb.append(p.getString("text"))
                        }
                    }
                    if (results.length() == 0) {
                        reply = sb.toString().trim()
                        ok = reply.isNotEmpty()
                        if (!ok) reply = "No obtuve respuesta."
                        break
                    }
                    convo.put(JSONObject().put("role", "user").put("parts", results))
                }
                if (!ok && reply.isEmpty()) reply = "No logré completar la acción."
            } catch (e: java.net.SocketTimeoutException) {
                ok = false
                reply = "Gemini tardó demasiado en responder. Inténtelo de nuevo."
            } catch (e: java.net.UnknownHostException) {
                ok = false
                reply = "No hay conexión a internet."
            } catch (e: Throwable) {
                ok = false
                reply = "Error: ${e.message}"
            }
            runOnUiThread {
                if (id != reqId) return@runOnUiThread
                reqId++
                handler.removeCallbacks(wd)
                setState(0)
                if (ok) {
                    while (history.length() > 0) history.remove(0)
                    for (i in 0 until convo.length()) history.put(convo.get(i))
                    if (voiceOn) {
                        tts.speak(reply.replace("*", "").replace("#", ""), TextToSpeech.QUEUE_FLUSH, null, "arthur")
                    }
                } else {
                    phone.pending = null
                }
                addBubble(reply, false)
                phone.pending?.let { i ->
                    phone.pending = null
                    handler.postDelayed({
                        try {
                            startActivity(i)
                        } catch (e: Exception) {
                            Toast.makeText(this, "No pude abrir la aplicación", Toast.LENGTH_SHORT).show()
                        }
                    }, 1800)
                }
            }
        }
    }
}
