package app.hesba

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

/** Read-only view over the JSON the web UI saves in SharedPreferences ("hesba" / "cfg"). */
class Cfg(private val root: JSONObject) {

    private fun parent(path: String): Pair<JSONObject, String>? {
        val ps = path.split('.')
        var o = root
        for (i in 0 until ps.size - 1) o = o.optJSONObject(ps[i]) ?: return null
        return o to ps.last()
    }

    fun d(path: String, def: Double): Double {
        val (o, k) = parent(path) ?: return def
        return if (o.has(k) && !o.isNull(k)) o.optDouble(k, def) else def
    }

    fun s(path: String, def: String): String {
        val (o, k) = parent(path) ?: return def
        return if (o.has(k) && !o.isNull(k)) o.optString(k, def) else def
    }

    fun b(path: String, def: Boolean): Boolean {
        val (o, k) = parent(path) ?: return def
        return if (o.has(k) && !o.isNull(k)) o.optBoolean(k, def) else def
    }

    fun list(path: String): List<JSONObject> {
        val (o, k) = parent(path) ?: return emptyList()
        val a: JSONArray = o.optJSONArray(k) ?: return emptyList()
        return (0 until a.length()).mapNotNull { a.optJSONObject(it) }
    }

    companion object {
        private const val PREFS = "hesba"

        fun load(c: Context): Cfg {
            val raw = c.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString("cfg", "{}") ?: "{}"
            return Cfg(try { JSONObject(raw) } catch (e: Exception) { JSONObject() })
        }

        fun setReader(c: Context, on: Boolean) {
            val p = c.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            val o = try { JSONObject(p.getString("cfg", "{}") ?: "{}") } catch (e: Exception) { JSONObject() }
            o.put("readerOn", on)
            p.edit().putString("cfg", o.toString()).apply()
        }
    }
}
