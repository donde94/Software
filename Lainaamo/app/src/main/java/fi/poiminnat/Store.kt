package fi.poiminnat

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

data class Note(val id: Long, var text: String, val ts: Long, var fav: Boolean = false)

class Store(ctx: Context) {
    private val prefs = ctx.getSharedPreferences("poiminnat", Context.MODE_PRIVATE)

    fun notes(): MutableList<Note> {
        val arr = JSONArray(prefs.getString("notes", "[]"))
        val out = mutableListOf<Note>()
        for (i in 0 until arr.length()) {
            val o = arr.getJSONObject(i)
            out.add(Note(o.getLong("id"), o.getString("text"), o.getLong("ts"), o.optBoolean("fav", false)))
        }
        return out
    }

    fun saveNotes(list: List<Note>) {
        val arr = JSONArray()
        list.forEach {
            arr.put(JSONObject().put("id", it.id).put("text", it.text).put("ts", it.ts).put("fav", it.fav))
        }
        prefs.edit().putString("notes", arr.toString()).apply()
    }
}
