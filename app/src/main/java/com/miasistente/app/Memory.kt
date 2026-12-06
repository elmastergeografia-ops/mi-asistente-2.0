package com.miasistente.app

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

class Memory(ctx: Context) {
    private val p = ctx.getSharedPreferences("arthur_mem", Context.MODE_PRIVATE)

    fun facts(): List<String> {
        val a = JSONArray(p.getString("facts", "[]"))
        return List(a.length()) { a.getString(it) }
    }

    private fun saveFacts(l: List<String>) {
        p.edit().putString("facts", JSONArray(l).toString()).apply()
    }

    fun add(f: String) {
        val l = facts().toMutableList()
        if (l.none { it.equals(f.trim(), ignoreCase = true) }) {
            l.add(f.trim())
            saveFacts(l.takeLast(60))
        }
    }

    fun remove(q: String): Int {
        val l = facts()
        val keep = l.filter { !it.contains(q.trim(), ignoreCase = true) }
        saveFacts(keep)
        return l.size - keep.size
    }

    fun routines(): Map<String, String> {
        val o = JSONObject(p.getString("routines", "{}"))
        return o.keys().asSequence().associateWith { o.getString(it) }
    }

    fun saveRoutine(name: String, steps: String) {
        val o = JSONObject(p.getString("routines", "{}"))
        o.put(name.trim().lowercase(), steps.trim())
        p.edit().putString("routines", o.toString()).apply()
    }

    fun deleteRoutine(name: String): Boolean {
        val o = JSONObject(p.getString("routines", "{}"))
        val had = o.remove(name.trim().lowercase()) != null
        p.edit().putString("routines", o.toString()).apply()
        return had
    }

    fun clearAll() {
        p.edit().clear().apply()
    }

    fun promptBlock(): String {
        val sb = StringBuilder()
        val f = facts()
        if (f.isNotEmpty()) {
            sb.append(" Lo que sabes del usuario: ").append(f.joinToString("; ")).append(".")
        }
        val r = routines()
        if (r.isNotEmpty()) {
            sb.append(" Rutinas guardadas (cuando el usuario diga el nombre de una rutina o algo equivalente, ")
                .append("ejecuta todos sus pasos con las herramientas): ")
                .append(r.entries.joinToString("; ") { "'${it.key}' = ${it.value}" })
                .append(".")
        }
        return sb.toString()
    }
}
