package com.miasistente.app

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.media.AudioManager
import android.net.Uri
import android.provider.ContactsContract
import android.view.KeyEvent
import androidx.appcompat.app.AppCompatActivity
import org.json.JSONArray
import org.json.JSONObject
import kotlin.math.roundToInt

class ExtraTools(private val act: AppCompatActivity, private val phone: PhoneTools) {

    private val mem = Memory(act)

    private val names = setOf(
        "recordar", "olvidar", "guardar_rutina", "borrar_rutina", "consultar_clima",
        "linterna", "ajustar_volumen", "control_musica", "preparar_sms", "preparar_correo"
    )

    fun handles(n: String) = n in names

    private fun fn(name: String, desc: String, vararg p: Triple<String, String, String>): JSONObject {
        val props = JSONObject()
        p.forEach { props.put(it.first, JSONObject().put("type", it.second).put("description", it.third)) }
        val o = JSONObject().put("name", name).put("description", desc)
        if (p.isNotEmpty()) {
            val params = JSONObject().put("type", "object").put("properties", props)
            val req = p.filter { !it.third.startsWith("(opcional)") }.map { it.first }
            if (req.isNotEmpty()) params.put("required", JSONArray(req))
            o.put("parameters", params)
        }
        return o
    }

    // Lista de funciones; MainActivity la une con la de PhoneTools
    val declarations: JSONArray = JSONArray()
        .put(fn("recordar", "Guarda un dato duradero sobre el usuario para recordarlo en futuras conversaciones.",
            Triple("dato", "string", "Frase breve con el dato, por ejemplo: Su madre se llama Ana")))
        .put(fn("olvidar", "Borra de la memoria los datos que contengan un texto.",
            Triple("dato", "string", "Texto a buscar entre los recuerdos")))
        .put(fn("guardar_rutina", "Guarda una rutina: un nombre y los pasos que debes ejecutar cuando el usuario la pida.",
            Triple("nombre", "string", "Nombre de la rutina, por ejemplo: buenas noches"),
            Triple("pasos", "string", "Pasos en lenguaje natural con datos concretos, por ejemplo: apagar la linterna, bajar el volumen al 20% y poner una alarma a las 7:00")))
        .put(fn("borrar_rutina", "Borra una rutina guardada.",
            Triple("nombre", "string", "Nombre de la rutina")))
        .put(fn("consultar_clima", "Consulta el clima de hoy.",
            Triple("ciudad", "string", "(opcional) Ciudad; si no se indica se usa la guardada en Ajustes")))
        .put(fn("linterna", "Enciende o apaga la linterna del teléfono.",
            Triple("encender", "boolean", "true para encender, false para apagar")))
        .put(fn("ajustar_volumen", "Cambia el volumen multimedia.",
            Triple("accion", "string", "subir, bajar o nivel"),
            Triple("nivel", "integer", "(opcional) Porcentaje 0-100, solo con accion nivel")))
        .put(fn("control_musica", "Controla la música o el vídeo que se esté reproduciendo.",
            Triple("accion", "string", "pausa, reproducir, siguiente o anterior")))
        .put(fn("preparar_sms", "Prepara un SMS para un contacto.",
            Triple("contacto", "string", "Nombre del contacto o número"),
            Triple("mensaje", "string", "Texto del mensaje")))
        .put(fn("preparar_correo", "Prepara un correo electrónico.",
            Triple("destinatario", "string", "(opcional) Nombre del contacto o dirección de correo"),
            Triple("asunto", "string", "Asunto del correo"),
            Triple("mensaje", "string", "Cuerpo del correo")))

    private fun ok(msg: String) = JSONObject().put("ok", msg)

    fun run(name: String, a: JSONObject): JSONObject = try {
        when (name) {
            "recordar" -> {
                mem.add(a.getString("dato"))
                ok("Anotado")
            }
            "olvidar" -> ok("Recuerdos borrados: ${mem.remove(a.getString("dato"))}")
            "guardar_rutina" -> {
                mem.saveRoutine(a.getString("nombre"), a.getString("pasos"))
                ok("Rutina guardada")
            }
            "borrar_rutina" ->
                if (mem.deleteRoutine(a.getString("nombre"))) ok("Rutina borrada")
                else JSONObject().put("error", "No existe esa rutina")
            "consultar_clima" -> weather(a.optString("ciudad"))
            "linterna" -> torch(a.getBoolean("encender"))
            "ajustar_volumen" -> volume(a.getString("accion"), a.optInt("nivel", 50))
            "control_musica" -> music(a.getString("accion"))
            "preparar_sms" -> sms(a.getString("contacto"), a.getString("mensaje"))
            "preparar_correo" -> mail(a.optString("destinatario"), a.getString("asunto"), a.getString("mensaje"))
            else -> JSONObject().put("error", "Herramienta desconocida")
        }
    } catch (e: Exception) {
        JSONObject().put("error", e.message ?: "Falló la acción")
    }

    private fun needPermission(p: String, what: String): Exception {
        act.runOnUiThread { act.requestPermissions(arrayOf(p), 2) }
        return Exception("Falta el permiso de $what. Pídale al usuario que lo conceda y que repita la petición.")
    }

    private fun weather(city: String): JSONObject {
        val c = city.ifBlank { act.getSharedPreferences("arthur", Context.MODE_PRIVATE).getString("city", "") ?: "" }
        if (c.isBlank()) {
            return JSONObject().put("error", "No sé su ciudad. Pregúntesela al usuario y úsela como parámetro.")
        }
        return ok(Weather.summary(c))
    }

    private fun torch(on: Boolean): JSONObject {
        val cm = act.getSystemService(Context.CAMERA_SERVICE) as CameraManager
        val id = cm.cameraIdList.firstOrNull {
            val ch = cm.getCameraCharacteristics(it)
            ch.get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true &&
                ch.get(CameraCharacteristics.LENS_FACING) == CameraCharacteristics.LENS_FACING_BACK
        } ?: return JSONObject().put("error", "Este teléfono no tiene linterna")
        try {
            cm.setTorchMode(id, on)
        } catch (e: SecurityException) {
            throw needPermission(Manifest.permission.CAMERA, "cámara")
        }
        return ok(if (on) "Linterna encendida" else "Linterna apagada")
    }

    private fun volume(action: String, level: Int): JSONObject {
        val am = act.getSystemService(Context.AUDIO_SERVICE) as AudioManager
        val flag = AudioManager.FLAG_SHOW_UI
        val max = am.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
        when (action) {
            "subir" -> repeat(3) { am.adjustStreamVolume(AudioManager.STREAM_MUSIC, AudioManager.ADJUST_RAISE, flag) }
            "bajar" -> repeat(3) { am.adjustStreamVolume(AudioManager.STREAM_MUSIC, AudioManager.ADJUST_LOWER, flag) }
            else -> am.setStreamVolume(
                AudioManager.STREAM_MUSIC,
                (max * level.coerceIn(0, 100) / 100f).roundToInt(),
                flag
            )
        }
        val now = am.getStreamVolume(AudioManager.STREAM_MUSIC) * 100 / max
        return ok("Volumen al $now%")
    }

    private fun music(action: String): JSONObject {
        val code = when (action) {
            "siguiente" -> KeyEvent.KEYCODE_MEDIA_NEXT
            "anterior" -> KeyEvent.KEYCODE_MEDIA_PREVIOUS
            "pausa" -> KeyEvent.KEYCODE_MEDIA_PAUSE
            else -> KeyEvent.KEYCODE_MEDIA_PLAY
        }
        val am = act.getSystemService(Context.AUDIO_SERVICE) as AudioManager
        am.dispatchMediaKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, code))
        am.dispatchMediaKeyEvent(KeyEvent(KeyEvent.ACTION_UP, code))
        return ok("Orden enviada: $action")
    }

    private fun contactsGranted() =
        act.checkSelfPermission(Manifest.permission.READ_CONTACTS) == PackageManager.PERMISSION_GRANTED

    private fun numberFor(who: String): String {
        if (who.count { it.isDigit() } >= 7) return who.filter { it.isDigit() || it == '+' }
        if (!contactsGranted()) throw needPermission(Manifest.permission.READ_CONTACTS, "contactos")
        act.contentResolver.query(
            ContactsContract.CommonDataKinds.Phone.CONTENT_URI,
            arrayOf(ContactsContract.CommonDataKinds.Phone.NUMBER),
            "${ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME} LIKE ?",
            arrayOf("%$who%"), null
        )?.use {
            if (it.moveToFirst()) return it.getString(0).filter { c -> c.isDigit() || c == '+' }
        }
        throw Exception("No encontré a '$who' en los contactos")
    }

    private fun emailFor(who: String): String {
        if (who.contains("@")) return who.trim()
        if (!contactsGranted()) throw needPermission(Manifest.permission.READ_CONTACTS, "contactos")
        act.contentResolver.query(
            ContactsContract.CommonDataKinds.Email.CONTENT_URI,
            arrayOf(ContactsContract.CommonDataKinds.Email.ADDRESS),
            "${ContactsContract.CommonDataKinds.Email.DISPLAY_NAME} LIKE ?",
            arrayOf("%$who%"), null
        )?.use {
            if (it.moveToFirst()) return it.getString(0)
        }
        throw Exception("No encontré el correo de '$who'")
    }

    private fun sms(who: String, msg: String): JSONObject {
        val n = numberFor(who)
        phone.pending = Intent(Intent.ACTION_SENDTO, Uri.parse("smsto:" + Uri.encode(n)))
            .putExtra("sms_body", msg)
        return ok("SMS preparado. El usuario solo debe pulsar enviar.")
    }

    private fun mail(to: String, subject: String, body: String): JSONObject {
        val addr = if (to.isBlank()) "" else emailFor(to)
        phone.pending = Intent(Intent.ACTION_SENDTO, Uri.parse("mailto:$addr"))
            .putExtra(Intent.EXTRA_SUBJECT, subject)
            .putExtra(Intent.EXTRA_TEXT, body)
        return ok("Correo preparado. El usuario solo debe pulsar enviar.")
    }
}
