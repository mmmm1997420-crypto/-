package com.dalil.subscribers

import com.jcraft.jsch.ChannelExec
import com.jcraft.jsch.JSch
import okhttp3.Cookie
import okhttp3.CookieJar
import okhttp3.FormBody
import okhttp3.HttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.security.SecureRandom
import java.security.cert.X509Certificate
import java.util.Properties
import java.util.concurrent.TimeUnit
import javax.net.ssl.SSLContext
import javax.net.ssl.X509TrustManager

/**
 * التواصل مع أجهزة Ubiquiti airMAX (airOS 6/8):
 * - قراءة المحطات عبر login.cgi + status.cgi (شهادة ذاتية التوقيع -> نثق بالكل على الشبكة المحلية)
 * - الفصل عبر SSH بأمر kickmac
 */
object AirOS {

    private val MAC_RE = Regex("^[0-9A-Fa-f]{2}(:[0-9A-Fa-f]{2}){5}$")

    private class MemoryCookieJar : CookieJar {
        private val store = mutableListOf<Cookie>()
        override fun saveFromResponse(url: HttpUrl, cookies: List<Cookie>) {
            store.addAll(cookies)
        }
        override fun loadForRequest(url: HttpUrl): List<Cookie> = store
    }

    private fun client(): OkHttpClient {
        val trustAll = arrayOf<javax.net.ssl.TrustManager>(object : X509TrustManager {
            override fun checkClientTrusted(c: Array<out X509Certificate>?, a: String?) {}
            override fun checkServerTrusted(c: Array<out X509Certificate>?, a: String?) {}
            override fun getAcceptedIssuers(): Array<X509Certificate> = arrayOf()
        })
        val ssl = SSLContext.getInstance("TLS")
        ssl.init(null, trustAll, SecureRandom())
        return OkHttpClient.Builder()
            .cookieJar(MemoryCookieJar())
            .sslSocketFactory(ssl.socketFactory, trustAll[0] as X509TrustManager)
            .hostnameVerifier { _, _ -> true }
            .connectTimeout(8, TimeUnit.SECONDS)
            .readTimeout(8, TimeUnit.SECONDS)
            .build()
    }

    @Throws(Exception::class)
    fun fetchStations(ap: Ap): List<Station> {
        val c = client()
        val base = "https://${ap.host}"

        // 1) GET للحصول على كوكي الجلسة
        c.newCall(Request.Builder().url("$base/").build()).execute().use { }

        // 2) تسجيل الدخول
        val form = FormBody.Builder()
            .add("username", ap.httpUser)
            .add("password", ap.httpPass)
            .add("uri", "/")
            .build()
        c.newCall(Request.Builder().url("$base/login.cgi").post(form).build()).execute().use { }

        // 3) قراءة الحالة
        var body = c.newCall(Request.Builder().url("$base/status.cgi").build())
            .execute().use { it.body?.string() ?: "" }

        if (!body.trimStart().startsWith("{")) {
            // محاولة ثانية بعد إعادة الدخول
            c.newCall(Request.Builder().url("$base/login.cgi").post(form).build()).execute().use { }
            body = c.newCall(Request.Builder().url("$base/status.cgi").build())
                .execute().use { it.body?.string() ?: "" }
        }
        if (!body.trimStart().startsWith("{")) {
            throw Exception("رد غير متوقع — تحقق من المستخدم/كلمة السر")
        }

        val obj = JSONObject(body)
        val wl = obj.optJSONObject("wireless") ?: return emptyList()
        val arr = wl.optJSONArray("sta") ?: return emptyList()
        val out = ArrayList<Station>()
        for (i in 0 until arr.length()) {
            val s = arr.getJSONObject(i)
            val remote = s.optJSONObject("remote")
            val airmax = s.optJSONObject("airmax")

            val signal: Int? = when {
                s.has("signal") && !s.isNull("signal") -> s.optInt("signal")
                s.has("rssi") && !s.isNull("rssi") -> s.optInt("rssi")
                else -> null
            }
            val ccq: Int? = when {
                s.has("ccq") && !s.isNull("ccq") -> s.optInt("ccq")
                airmax != null && airmax.has("quality") -> airmax.optInt("quality")
                else -> null
            }
            val uptime: Long? = when {
                s.has("uptime") && !s.isNull("uptime") -> s.optLong("uptime")
                remote != null && remote.has("uptime") -> remote.optLong("uptime")
                else -> null
            }
            val name = s.optString("name").ifBlank {
                remote?.optString("hostname")?.ifBlank { null } ?: "—"
            }
            val ip = s.optString("lastip").ifBlank {
                remote?.optString("ip")?.ifBlank { null } ?: "—"
            }
            out.add(
                Station(
                    mac = s.optString("mac").uppercase(),
                    name = name,
                    ip = ip,
                    signal = signal,
                    ccq = ccq,
                    uptime = uptime
                )
            )
        }
        return out
    }

    @Throws(Exception::class)
    fun kick(ap: Ap, mac: String): String {
        val m = mac.trim().uppercase()
        if (!MAC_RE.matches(m)) throw Exception("عنوان MAC غير صالح: $m")

        val cmd = ap.kickCmd.replace("{iface}", ap.iface).replace("{mac}", m)

        val jsch = JSch()
        val session = jsch.getSession(ap.sshUser, ap.host, ap.sshPort)
        session.setPassword(ap.sshPass)
        val cfg = Properties()
        cfg["StrictHostKeyChecking"] = "no"
        session.setConfig(cfg)
        session.connect(8000)
        try {
            val ch = session.openChannel("exec") as ChannelExec
            ch.setCommand(cmd)
            val input = ch.inputStream
            ch.connect()
            val text = input.readBytes().toString(Charsets.UTF_8).trim()
            ch.disconnect()
            return if (text.isEmpty()) "تم تنفيذ: $cmd" else text
        } finally {
            session.disconnect()
        }
    }
}
