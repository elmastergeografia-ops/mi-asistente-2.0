package com.miasistente.app

import android.Manifest
import android.content.ContentUris
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.AlarmClock
import android.provider.CalendarContract
import android.provider.ContactsContract
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import org.json.JSONArray
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.time.LocalDateTime
import java.time.ZoneId
import java.util.Date
import java.util.Locale

class PhoneTools(private val act: AppCompatActivity) {

    // Acción que abre otra app; MainActivity la lanza cuando Arthur termina de responder
    var pending: Intent? = null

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

    val declarations: JSONArray = JSONArray().put(
        JSONObject().put(
            "function_declarations", JSONArray()
                .put(fn("abrir_app", "Abre una aplicación instalada en el teléfono.",
                    Triple("nombre", "string", "Nombre de la app, por ejemplo WhatsApp, Spotify o Cámara")))
                .put(fn("crear_evento", "Prepara un evento en el calendario del teléfono.",
                    Triple("titulo", "string", "Título del evento"),
                    Triple("inicio", "string", "Fecha y hora de inicio, formato 2026-12-31T15:30:00 (hora local, sin zona)"),
                    Triple("duracion_min", "integer", "(opcional) Duración en minutos, 60 por defecto"),
                    Triple("lugar", "string", "(opcional) Lugar del evento")))
                .put(fn("consultar_agenda", "Lee los próximos eventos del calendario.",
                    Triple("dias", "integer", "(opcional) Cuántos días hacia adelante mirar, 1 por defecto")))
                .put(fn("enviar_whatsapp", "Prepara un mensaje de WhatsApp para un contacto.",
                    Triple("contacto", "string", "Nombre del contacto o número con código de país"),
                    Triple("mensaje", "string", "Texto del mensaje")))
                .put(fn("llamar", "Abre el marcador con el número de un contacto.",
                    Triple("contacto", "string", "Nombre del contacto o número")))
                .put(fn("poner_alarma", "Programa una alarma.",
                    Triple("hora", "integer", "Hora en formato 24 h (0-23)"),
                    Triple("minutos", "integer", "(opcional) Minutos (0-59), 0 por defecto"),
                    Triple("mensaje", "string", "(opcional) Etiqueta de la alarma")))
                .put(fn("poner_temporizador", "Inicia un temporizador.",
                    Triple("segundos", "integer", "Duración en segundos")))
                .put(fn("buscar_web", "Busca algo en Google.",
                    Triple("consulta", "string", "Texto a buscar")))
                .put(fn("abrir_mapa", "Muestra un lugar en el mapa.",
                    Triple("lugar", "string", "Lugar o dirección")))
        )
    )

    fun run(name: String, a: JSONObject): JSONObject = try {
        when (name) {
            "abrir_app" -> openApp(a.getString("nombre"))
            "crear_evento" -> createEvent(a)
            "consultar_agenda" -> agenda(a.optInt("dias", 1))
            "enviar_whatsapp" -> whatsapp(a.getString("contacto"), a.getString("mensaje"))
            "llamar" -> call(a.getString("contacto"))
            "poner_alarma" -> alarm(a.getInt("hora"), a.optInt("minutos", 0), a.optString("mensaje", "Arthur"))
            "poner_temporizador" -> timer(a.getInt("segundos"))
            "buscar_web" -> web("https://www.google.com/search?q=" + Uri.encode(a.getString("consulta")), "Buscando en Google")
            "abrir_mapa" -> web("geo:0,0?q=" + Uri.encode(a.getString("lugar")), "Abriendo el mapa")
            else -> JSONObject().put("error", "Herramienta desconocida")
        }
    } catch (e: Exception) {
        JSONObject().put("error", e.message ?: "Falló la acción")
    }

    private fun launchNow(i: Intent) {
        act.runOnUiThread {
            try {
                act.startActivity(i)
            } catch (e: Exception) {
                Toast.makeText(act, "No pude completar la acción", Toast.LENGTH_SHORT).show()
            }
        }
    }

    private fun needPermission(p: String, what: String): Exception {
        act.runOnUiThread { act.requestPermissions(arrayOf(p), 2) }
        return Exception("Falta el permiso de $what. Pídale al usuario que lo conceda y que repita la petición.")
    }

    private fun openApp(query: String): JSONObject {
        val pm = act.packageManager
        val main = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        val q = query.lowercase()
        val match = pm.queryIntentActivities(main, 0)
            .firstOrNull { it.loadLabel(pm).toString().lowercase().contains(q) }
            ?: return JSONObject().put("error", "No encontré una app llamada $query")
        val launch = pm.getLaunchIntentForPackage(match.activityInfo.packageName)
            ?: return JSONObject().put("error", "No pude abrirla")
        pending = launch
        return JSONObject().put("ok", "Abriendo ${match.loadLabel(pm)}")
    }

    private fun createEvent(a: JSONObject): JSONObject {
        val start = LocalDateTime.parse(a.getString("inicio"))
            .atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
        val dur = a.optInt("duracion_min", 60)
        val i = Intent(Intent.ACTION_INSERT).setData(CalendarContract.Events.CONTENT_URI)
            .putExtra(CalendarContract.Events.TITLE, a.getString("titulo"))
            .putExtra(CalendarContract.EXTRA_EVENT_BEGIN_TIME, start)
            .putExtra(CalendarContract.EXTRA_EVENT_END_TIME, start + dur * 60000L)
        val place = a.optString("lugar")
        if (place.isNotBlank()) i.putExtra(CalendarContract.Events.EVENT_LOCATION, place)
        pending = i
        return JSONObject().put("ok", "Evento preparado. El usuario solo debe pulsar guardar en el calendario.")
    }

    private fun agenda(days: Int): JSONObject {
        if (act.checkSelfPermission(Manifest.permission.READ_CALENDAR) != PackageManager.PERMISSION_GRANTED) {
            throw needPermission(Manifest.permission.READ_CALENDAR, "calendario")
        }
        val from = System.currentTimeMillis()
        val to = from + days * 86400000L
        val b = CalendarContract.Instances.CONTENT_URI.buildUpon()
        ContentUris.appendId(b, from)
        ContentUris.appendId(b, to)
        val fmt = SimpleDateFormat("EEE d MMM HH:mm", Locale.getDefault())
        val arr = JSONArray()
        act.contentResolver.query(
            b.build(),
            arrayOf(CalendarContract.Instances.TITLE, CalendarContract.Instances.BEGIN, CalendarContract.Instances.ALL_DAY),
            null, null, "${CalendarContract.Instances.BEGIN} ASC"
        )?.use {
            while (it.moveToNext() && arr.length() < 20) {
                arr.put(
                    JSONObject().put("titulo", it.getString(0) ?: "(sin título)")
                        .put("inicio", fmt.format(Date(it.getLong(1))))
                        .put("todo_el_dia", it.getInt(2) == 1)
                )
            }
        }
        return JSONObject().put("eventos", arr)
    }

    private fun numberFor(who: String): String {
        if (who.count { it.isDigit() } >= 7) return who.filter { it.isDigit() || it == '+' }
        if (act.checkSelfPermission(Manifest.permission.READ_CONTACTS) != PackageManager.PERMISSION_GRANTED) {
            throw needPermission(Manifest.permission.READ_CONTACTS, "contactos")
        }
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

    private fun whatsapp(who: String, msg: String): JSONObject {
        val n = numberFor(who).replace("+", "")
        pending = Intent(Intent.ACTION_VIEW, Uri.parse("https://wa.me/$n?text=" + Uri.encode(msg)))
        return JSONObject().put("ok", "Chat de WhatsApp preparado con el mensaje. El usuario solo debe pulsar enviar.")
    }

    private fun call(who: String): JSONObject {
        val n = numberFor(who)
        pending = Intent(Intent.ACTION_DIAL, Uri.parse("tel:" + Uri.encode(n)))
        return JSONObject().put("ok", "Marcador abierto. El usuario debe pulsar llamar.")
    }

    private fun alarm(h: Int, m: Int, msg: String): JSONObject {
        launchNow(
            Intent(AlarmClock.ACTION_SET_ALARM)
                .putExtra(AlarmClock.EXTRA_HOUR, h)
                .putExtra(AlarmClock.EXTRA_MINUTES, m)
                .putExtra(AlarmClock.EXTRA_MESSAGE, msg)
                .putExtra(AlarmClock.EXTRA_SKIP_UI, true)
        )
        return JSONObject().put("ok", "Alarma programada a las %02d:%02d".format(h, m))
    }

    private fun timer(sec: Int): JSONObject {
        launchNow(
            Intent(AlarmClock.ACTION_SET_TIMER)
                .putExtra(AlarmClock.EXTRA_LENGTH, sec)
                .putExtra(AlarmClock.EXTRA_SKIP_UI, true)
        )
        return JSONObject().put("ok", "Temporizador iniciado: $sec segundos")
    }

    private fun web(uri: String, okMsg: String): JSONObject {
        pending = Intent(Intent.ACTION_VIEW, Uri.parse(uri))
        return JSONObject().put("ok", okMsg)
    }
}
