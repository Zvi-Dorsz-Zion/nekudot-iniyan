package il.nekudot.app

import android.content.*
import android.net.Uri
import android.os.Bundle
import il.nekudot.core.*
import org.json.JSONArray
import org.json.JSONObject

class AssistantProvider : ContentProvider() {
    override fun onCreate() = true
    override fun query(u: Uri, p: Array<out String>?, s: String?, a: Array<out String>?, o: String?): android.database.Cursor? = null
    override fun getType(u: Uri): String? = null
    override fun insert(u: Uri, v: ContentValues?): Uri? = null
    override fun update(u: Uri, v: ContentValues?, s: String?, a: Array<out String>?) = 0
    override fun delete(u: Uri, s: String?, a: Array<out String>?) = 0

    private fun reply(data: JSONObject? = null, error: String = "internal") = Bundle().apply {
        putInt("api", 1)
        putBoolean("ok", data != null)
        if (data != null) putString("json", data.toString()) else putString("error", error)
    }

    override fun call(method: String, arg: String?, extras: Bundle?): Bundle {
        try {
            if (callingPackage != "il.ozerishi") return reply(error = "denied")
            if (method == "info") return reply(JSONObject()
                .put("name", "נקודות עניין").put("version", try { context!!.packageManager.getPackageInfo(context!!.packageName, 0).versionName } catch (_: Exception) { "" })
                .put("domains", JSONArray().put("poi"))
                .put("triggers", JSONArray().put("איפה יש").put("איפה נמצא").put("איפה אפשר לקנות"))
                .put("examples", JSONArray().put("איפה יש פיצה בבני ברק"))
                .put("wants_location", false).put("has_item", false).put("has_vocab", false).put("needs_consent", false))
            if (method != "search") return reply(error = "unsupported")
            val b = extras ?: Bundle()
            val q = (b.getString("q") ?: b.getString("text") ?: arg ?: "").trim()
                .removePrefix("איפה יש ").removePrefix("איפה נמצא ").removePrefix("איפה אפשר לקנות ").trim()
            val offset = b.getInt("offset", 0)
            val limit = b.getInt("limit", 10).coerceIn(1, 50)
            val request = b.getString("request_id") ?: ""
            if (offset !in 0..300 || q.length !in 1..160 || request.length > 256 || Text.normalize(q).isBlank())
                return reply(error = "bad_request")
            val deadline = b.getLong("deadline_ms", Long.MAX_VALUE)
            if (System.currentTimeMillis() > deadline) return reply(error = "busy")
            val ctx = context!!.applicationContext
            if (!App.ready) App.boot(ctx) {}
            if (System.currentTimeMillis() > deadline) return reply(error = "busy")
            val hits = App.engine.search(q, Filters(), null, Sort.RELEVANCE).hits.take(300)
            val results = JSONArray()
            for (hit in hits.drop(offset).take(limit)) {
                val p = hit.poi
                results.put(JSONObject().put("id", "poi/" + p.uid).put("title", p.name)
                    .put("subtitle", listOfNotNull(p.addr, App.cityName(p.cityId)).joinToString(", "))
                    .put("lat", p.lat).put("lon", p.lng).put("phone", p.phone1))
            }
            return reply(JSONObject().put("request_id", request).put("handled", true)
                .put("confidence", if (hits.isEmpty()) 35 else 85).put("title", q)
                .put("total", hits.size).put("results", results)
                .put("next_offset", if (offset + limit < hits.size) offset + limit else -1))
        } catch (_: Throwable) { return reply() }
    }
}
