package com.dalil.subscribers

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

/** جهاز AP (برج). */
data class Ap(
    val id: String,
    val name: String,
    val host: String,
    val httpUser: String,
    val httpPass: String,
    val sshUser: String,
    val sshPass: String,
    val sshPort: Int,
    val iface: String,
    val kickCmd: String
)

/** محطة (مشترك متصل). */
data class Station(
    val mac: String,
    val name: String,
    val ip: String,
    val signal: Int?,
    val ccq: Int?,
    val uptime: Long?
)

/** نتيجة استعلام برج واحد. */
data class ApResult(
    val ap: Ap,
    val online: Boolean,
    val error: String?,
    val stations: List<Station>
)

object Config {
    private const val PREFS = "cfg"
    private const val KEY = "aps_json"

    val EXAMPLE = """
[
  {
    "id": "tower1",
    "name": "برج الحي الأول",
    "host": "192.168.88.20",
    "httpUser": "ubnt",
    "httpPass": "ضع_كلمة_السر",
    "sshUser": "ubnt",
    "sshPass": "ضع_كلمة_السر",
    "sshPort": 22,
    "iface": "ath0",
    "kickCmd": "wlanconfig {iface} kickmac {mac}"
  }
]
""".trim()

    fun rawJson(ctx: Context): String {
        val p = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        return p.getString(KEY, null) ?: EXAMPLE
    }

    /** يتحقق من صحة JSON ثم يحفظه. يُعيد رسالة خطأ أو null عند النجاح. */
    fun save(ctx: Context, json: String): String? {
        return try {
            parse(json) // للتحقق
            ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                .edit().putString(KEY, json).apply()
            null
        } catch (e: Exception) {
            "صيغة JSON غير صحيحة: ${e.message}"
        }
    }

    fun load(ctx: Context): List<Ap> = parse(rawJson(ctx))

    fun parse(json: String): List<Ap> {
        val arr = JSONArray(json)
        val out = ArrayList<Ap>()
        for (i in 0 until arr.length()) {
            val o: JSONObject = arr.getJSONObject(i)
            out.add(
                Ap(
                    id = o.optString("id", "ap$i"),
                    name = o.optString("name", o.optString("host", "AP")),
                    host = o.getString("host"),
                    httpUser = o.optString("httpUser", "ubnt"),
                    httpPass = o.optString("httpPass", ""),
                    sshUser = o.optString("sshUser", o.optString("httpUser", "ubnt")),
                    sshPass = o.optString("sshPass", o.optString("httpPass", "")),
                    sshPort = o.optInt("sshPort", 22),
                    iface = o.optString("iface", "ath0"),
                    kickCmd = o.optString("kickCmd", "wlanconfig {iface} kickmac {mac}")
                )
            )
        }
        return out
    }
}
