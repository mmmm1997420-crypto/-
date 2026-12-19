package com.dalil.subscribers

import android.content.Intent
import android.graphics.Color
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.View
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors

class MainActivity : AppCompatActivity() {

    private val pool = Executors.newFixedThreadPool(8)
    private val ui = Handler(Looper.getMainLooper())
    private val pollInterval = 15_000L

    private lateinit var container: LinearLayout
    private lateinit var summary: TextView

    private var aps: List<Ap> = emptyList()
    private val results = ConcurrentHashMap<String, ApResult>()
    private val tick = object : Runnable {
        override fun run() {
            refresh()
            ui.postDelayed(this, pollInterval)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)
        container = findViewById(R.id.container)
        summary = findViewById(R.id.summary)
        findViewById<Button>(R.id.btnRefresh).setOnClickListener { refresh() }
        findViewById<Button>(R.id.btnSettings).setOnClickListener {
            startActivity(Intent(this, SettingsActivity::class.java))
        }
    }

    override fun onResume() {
        super.onResume()
        aps = try { Config.load(this) } catch (e: Exception) { emptyList() }
        if (aps.isEmpty()) {
            summary.text = "لا توجد أبراج. افتح الإعدادات وأضف أجهزتك."
            container.removeAllViews()
        }
        ui.post(tick)
    }

    override fun onPause() {
        super.onPause()
        ui.removeCallbacks(tick)
    }

    private fun refresh() {
        if (aps.isEmpty()) return
        summary.text = "جارِ التحديث…"
        for (ap in aps) {
            pool.submit {
                val r = try {
                    ApResult(ap, true, null, AirOS.fetchStations(ap))
                } catch (e: Exception) {
                    ApResult(ap, false, e.message ?: "خطأ غير معروف", emptyList())
                }
                results[ap.id] = r
                ui.post { render() }
            }
        }
    }

    private fun render() {
        container.removeAllViews()
        var totalSta = 0
        var online = 0
        for (ap in aps) {
            val r = results[ap.id]
            if (r != null) {
                totalSta += r.stations.size
                if (r.online) online++
            }
            container.addView(buildApCard(ap, r))
        }
        val time = SimpleDateFormat("HH:mm:ss", Locale.getDefault()).format(Date())
        summary.text = "${aps.size} برج · $online متصل · $totalSta مشترك · آخر تحديث $time"
    }

    private fun buildApCard(ap: Ap, r: ApResult?): View {
        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.parseColor("#17212B"))
            setPadding(dp(12), dp(10), dp(12), dp(10))
            val lp = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            )
            lp.bottomMargin = dp(12)
            layoutParams = lp
        }

        val online = r?.online == true
        val head = TextView(this).apply {
            text = (if (online) "🟢 " else "🔴 ") + ap.name +
                "   (" + (r?.stations?.size ?: 0) + " مشترك)"
            setTextColor(Color.parseColor("#E6EDF3"))
            textSize = 16f
        }
        card.addView(head)
        val sub = TextView(this).apply {
            text = ap.host
            setTextColor(Color.parseColor("#8AA0B2"))
            textSize = 12f
            setPadding(0, dp(2), 0, dp(6))
        }
        card.addView(sub)

        when {
            r == null -> card.addView(mutedLine("جارِ التحميل…"))
            !r.online -> card.addView(TextView(this).apply {
                text = "⚠️ تعذّر الاتصال: ${r.error}"
                setTextColor(Color.parseColor("#E74C3C"))
                textSize = 13f
            })
            r.stations.isEmpty() -> card.addView(mutedLine("لا يوجد مشتركون متصلون."))
            else -> for (s in r.stations) card.addView(buildStationRow(ap, s))
        }
        return card
    }

    private fun buildStationRow(ap: Ap, s: Station): View {
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(8), 0, dp(8))
        }

        val info = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        }
        info.addView(TextView(this).apply {
            text = s.name
            setTextColor(Color.parseColor("#E6EDF3"))
            textSize = 14f
        })
        info.addView(TextView(this).apply {
            text = "${s.ip}  ·  ${s.mac}"
            setTextColor(Color.parseColor("#8AA0B2"))
            textSize = 11f
        })
        val extra = StringBuilder()
        if (s.ccq != null) extra.append("CCQ ${s.ccq}%")
        if (s.uptime != null) {
            if (extra.isNotEmpty()) extra.append("  ·  ")
            extra.append(fmtUptime(s.uptime))
        }
        if (extra.isNotEmpty()) info.addView(TextView(this).apply {
            text = extra.toString()
            setTextColor(Color.parseColor("#8AA0B2"))
            textSize = 11f
        })
        row.addView(info)

        val sig = TextView(this).apply {
            text = if (s.signal == null) "—" else "${s.signal}\ndBm"
            gravity = Gravity.CENTER
            setTextColor(sigColor(s.signal))
            textSize = 15f
            setPadding(dp(8), 0, dp(8), 0)
        }
        row.addView(sig)

        val kick = Button(this).apply {
            text = "فصل"
            setTextColor(Color.WHITE)
            setBackgroundColor(Color.parseColor("#E74C3C"))
            setOnClickListener { confirmKick(ap, s, this) }
        }
        row.addView(kick)
        return row
    }

    private fun confirmKick(ap: Ap, s: Station, btn: Button) {
        AlertDialog.Builder(this)
            .setTitle("فصل مشترك")
            .setMessage("فصل «${s.name}»\n${s.mac}\nمن ${ap.name}؟")
            .setNegativeButton("إلغاء", null)
            .setPositiveButton("فصل") { _, _ ->
                btn.isEnabled = false
                btn.text = "…"
                pool.submit {
                    val msg = try {
                        AirOS.kick(ap, s.mac); "تم إرسال أمر الفصل لـ ${s.name} ✅"
                    } catch (e: Exception) {
                        "فشل الفصل: ${e.message}"
                    }
                    ui.post {
                        Toast.makeText(this, msg, Toast.LENGTH_LONG).show()
                        btn.isEnabled = true
                        btn.text = "فصل"
                        ui.postDelayed({ refresh() }, 1500)
                    }
                }
            }
            .show()
    }

    private fun mutedLine(t: String) = TextView(this).apply {
        text = t
        setTextColor(Color.parseColor("#8AA0B2"))
        textSize = 13f
    }

    private fun sigColor(s: Int?): Int = when {
        s == null -> Color.parseColor("#8AA0B2")
        s >= -65 -> Color.parseColor("#2ECC71")
        s >= -72 -> Color.parseColor("#F1C40F")
        s >= -78 -> Color.parseColor("#E67E22")
        else -> Color.parseColor("#E74C3C")
    }

    private fun fmtUptime(sec: Long): String {
        val d = sec / 86400
        val h = (sec % 86400) / 3600
        val m = (sec % 3600) / 60
        return when {
            d > 0 -> "${d}ي ${h}س"
            h > 0 -> "${h}س ${m}د"
            else -> "${m}د"
        }
    }

    private fun dp(v: Int): Int = (v * resources.displayMetrics.density).toInt()
}
