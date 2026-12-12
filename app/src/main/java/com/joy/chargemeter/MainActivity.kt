package com.joy.chargemeter

import android.Manifest
import android.app.Activity
import android.app.AlertDialog
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.BatteryManager
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import java.util.Locale
import kotlin.math.abs

class MainActivity : Activity() {

    private lateinit var tvBigMa: TextView
    private lateinit var tvWatt: TextView
    private lateinit var tvEta: TextView
    private lateinit var tvQualityBadge: TextView
    private lateinit var graphView: SparkGraphView
    private lateinit var tvPeakAvg: TextView

    private lateinit var btnStopAlarmBanner: Button

    private lateinit var tvLevel: TextView
    private lateinit var tvTemp: TextView
    private lateinit var tvPlug: TextView
    private lateinit var tvVolt: TextView
    private lateinit var tvDrainRate: TextView
    private lateinit var tvCapacityHealth: TextView
    private lateinit var tvHealthStatus: TextView

    private lateinit var btnChargeAlarmToggle: Button
    private lateinit var limitButtons: List<Button>
    private lateinit var btnTempAlarmToggle: Button
    private lateinit var tempButtons: List<Button>
    private lateinit var btnLiveNotifToggle: Button
    private lateinit var btnAutoStopUnplug: Button

    private lateinit var btnBenchmark: Button
    private lateinit var tvBenchStatus: TextView
    private lateinit var benchListContainer: LinearLayout

    private lateinit var sessionListContainer: LinearLayout

    private val historyMa = ArrayList<Float>()
    private val recentChargeWindow = ArrayList<Int>()
    private val recentDischargeWindow = ArrayList<Int>()

    private var peakChargeMa = 0
    private var minChargeMa = Int.MAX_VALUE
    private var sumMa = 0L
    private var sampleCount = 0

    private var disStartPct = -1
    private var disStartTime = 0L

    private var benchRunning = false
    private var benchSecLeft = 0
    private val benchMaSamples = ArrayList<Int>()
    private val benchWattSamples = ArrayList<Float>()
    private val benchVoltSamples = ArrayList<Int>()

    private val handler = Handler(Looper.getMainLooper())

    private val tickTask = object : Runnable {
        override fun run() {
            readAndUpdate()
            handler.postDelayed(this, 1000L)
        }
    }

    private val batteryReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            readAndUpdate(intent)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        buildUi()
        refreshControlStyles()
        renderBenchmarks()
        renderSessions()
        ChargeMonitorService.sync(this)
    }

    override fun onResume() {
        super.onResume()
        val filter = IntentFilter(Intent.ACTION_BATTERY_CHANGED)
        if (Build.VERSION.SDK_INT >= 33) {
            registerReceiver(batteryReceiver, filter, Context.RECEIVER_EXPORTED)
        } else {
            registerReceiver(batteryReceiver, filter)
        }
        handler.post(tickTask)
        refreshControlStyles()
        renderSessions()
    }

    override fun onPause() {
        handler.removeCallbacks(tickTask)
        try {
            unregisterReceiver(batteryReceiver)
        } catch (_: Exception) {
        }
        super.onPause()
    }

    private fun ensureNotifPermission() {
        if (Build.VERSION.SDK_INT >= 33) {
            if (checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
                requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 101)
            }
        }
    }

    private fun readAndUpdate(stickyIntent: Intent? = null) {
        val intent = stickyIntent ?: registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED)) ?: return
        val snap = BatteryStore.readSnapshot(this, intent)

        btnStopAlarmBanner.visibility = if (ChargeMonitorService.isAlarmRinging) View.VISIBLE else View.GONE

        if (snap.isCharging) {
            recentDischargeWindow.clear()
            if (snap.ma > 0) {
                recentChargeWindow.add(snap.ma)
                if (recentChargeWindow.size > 15) recentChargeWindow.removeAt(0)
                if (snap.ma > peakChargeMa) peakChargeMa = snap.ma
                if (snap.ma < minChargeMa) minChargeMa = snap.ma
            }
        } else {
            recentChargeWindow.clear()
            if (snap.ma < 0) {
                recentDischargeWindow.add(snap.ma)
                if (recentDischargeWindow.size > 20) recentDischargeWindow.removeAt(0)
            }
        }

        if (snap.ma != 0) {
            sumMa += snap.ma
            sampleCount++
        }
        val avgSessionMa = if (sampleCount > 0) (sumMa / sampleCount).toInt() else snap.ma
        val smoothModeMa = if (snap.isCharging) {
            if (recentChargeWindow.isNotEmpty()) recentChargeWindow.average().toInt() else snap.ma
        } else {
            if (recentDischargeWindow.isNotEmpty()) recentDischargeWindow.average().toInt() else snap.ma
        }

        historyMa.add(snap.ma.toFloat())
        if (historyMa.size > 45) historyMa.removeAt(0)
        graphView.setData(historyMa, snap.isCharging)

        val sign = if (snap.ma > 0) "+" else ""
        tvBigMa.text = "$sign${snap.ma} mA"
        tvBigMa.setTextColor(
            Color.parseColor(
                when {
                    snap.status == BatteryManager.BATTERY_STATUS_FULL -> "#34D399"
                    snap.isCharging && snap.ma >= 1500 -> "#34D399"
                    snap.isCharging && snap.ma >= 600 -> "#FBBF24"
                    snap.isCharging -> "#FB923C"
                    else -> "#F87171"
                }
            )
        )

        tvWatt.text = String.format(Locale.US, "পাওয়ার: %.1f W  •  ভোল্টেজ: %.2f V", snap.watts, snap.voltMv / 1000f)

        val targetLimit = if (BatteryStore.isChargeAlarmOn(this)) BatteryStore.getChargeLimit(this) else 100
        tvEta.text = "⏳ " + BatteryStore.formatEta(this, snap, smoothModeMa, targetLimit)

        val badgeText: String
        val badgeColor: String
        when {
            snap.status == BatteryManager.BATTERY_STATUS_FULL -> {
                badgeText = "ব্যাটারি ফুল (১০০%)"
                badgeColor = "#10B981"
            }
            snap.isCharging && snap.ma >= 2000 -> {
                badgeText = "সুপার ফাস্ট চার্জিং"
                badgeColor = "#10B981"
            }
            snap.isCharging && snap.ma >= 1000 -> {
                badgeText = "ভালো ফাস্ট চার্জিং"
                badgeColor = "#059669"
            }
            snap.isCharging && snap.ma > 0 -> {
                badgeText = "ধীর চার্জিং (কেবল/অ্যাডাপ্টার দুর্বল হতে পারে)"
                badgeColor = "#D97706"
            }
            snap.isCharging -> {
                badgeText = "চার্জার লাগানো আছে (হিসাব চলছে...)"
                badgeColor = "#64748B"
            }
            else -> {
                badgeText = "ডিসচার্জিং (ব্যাটারি খরচ হচ্ছে)"
                badgeColor = "#DC2626"
            }
        }
        tvQualityBadge.text = badgeText
        tvQualityBadge.background = roundBg(badgeColor, 12)

        val avgSign = if (avgSessionMa > 0) "+" else ""
        val minTxt = if (minChargeMa == Int.MAX_VALUE) "—" else "+$minChargeMa mA"
        tvPeakAvg.text = "গড়: $avgSign$avgSessionMa mA  |  সর্বোচ্চ: +$peakChargeMa mA  |  সর্বনিম্ন: $minTxt"

        tvLevel.text = "${snap.pct}%"
        tvTemp.text = String.format(Locale.US, "%.1f °C", snap.tempC)
        tvTemp.setTextColor(Color.parseColor(if (snap.tempC >= 42f) "#F87171" else if (snap.tempC >= 38f) "#FBBF24" else "#34D399"))
        tvVolt.text = "${snap.voltMv} mV"

        tvPlug.text = when (snap.plugged) {
            BatteryManager.BATTERY_PLUGGED_AC -> "AC চার্জার"
            BatteryManager.BATTERY_PLUGGED_USB -> "USB (PC)"
            BatteryManager.BATTERY_PLUGGED_WIRELESS -> "ওয়্যারলেস"
            else -> "চার্জার খোলা"
        }

        if (!snap.isCharging) {
            if (disStartPct < 0) {
                disStartPct = snap.pct
                disStartTime = System.currentTimeMillis()
            }
            val elapsedHr = (System.currentTimeMillis() - disStartTime) / 3_600_000f
            val dropped = disStartPct - snap.pct
            if (dropped >= 1 && elapsedHr > 0.01f) {
                tvDrainRate.text = String.format(Locale.US, "%.1f%%/ঘণ্টা", dropped / elapsedHr)
            } else {
                val design = BatteryStore.getDesignMah(this).toFloat()
                val estPctHr = (abs(smoothModeMa) / design) * 100f
                tvDrainRate.text = if (estPctHr > 0.1f) String.format(Locale.US, "~%.1f%%/ঘণ্টা", estPctHr) else "হিসাব হচ্ছে..."
            }
        } else {
            disStartPct = -1
            tvDrainRate.text = "চার্জ হচ্ছে"
        }

        val designMah = BatteryStore.getDesignMah(this)
        if (snap.chargeCounterMah > 100f && snap.pct >= 10) {
            val estFull = (snap.chargeCounterMah / (snap.pct / 100f)).toInt()
            val healthPct = ((estFull * 100f) / designMah).toInt().coerceIn(20, 105)
            tvCapacityHealth.text = "~$estFull / $designMah mAh ($healthPct%)"
        } else {
            tvCapacityHealth.text = "ডিজাইন: $designMah mAh (ট্যাপ করে সেট)"
        }

        tvHealthStatus.text = when (snap.healthInt) {
            BatteryManager.BATTERY_HEALTH_GOOD -> "ভালো (Good)"
            BatteryManager.BATTERY_HEALTH_OVERHEAT -> "অতিরিক্ত গরম!"
            BatteryManager.BATTERY_HEALTH_DEAD -> "দুর্বল/নষ্ট"
            BatteryManager.BATTERY_HEALTH_OVER_VOLTAGE -> "ওভার ভোল্টেজ"
            else -> "স্বাভাবিক"
        }

        if (benchRunning) {
            if (!snap.isCharging) {
                benchRunning = false
                btnBenchmark.isEnabled = true
                btnBenchmark.text = "▶ ১২ সেকেন্ড কেবল টেস্ট শুরু করুন"
                tvBenchStatus.text = "চার্জার খুলে গেছে! টেস্ট বাতিল হয়েছে।"
            } else {
                benchMaSamples.add(snap.ma)
                benchWattSamples.add(snap.watts)
                benchVoltSamples.add(snap.voltMv)
                benchSecLeft--
                tvBenchStatus.text = "টেস্ট চলছে... ${benchSecLeft} সেকেন্ড বাকি (${snap.ma} mA)"
                if (benchSecLeft <= 0) {
                    finishBenchmark()
                }
            }
        }
    }

    private fun startBenchmark() {
        val intent = registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        val snap = intent?.let { BatteryStore.readSnapshot(this, it) }
        if (snap == null || !snap.isCharging) {
            Toast.makeText(this, "কেবল টেস্ট করতে আগে চার্জার লাগান", Toast.LENGTH_SHORT).show()
            return
        }
        benchRunning = true
        benchSecLeft = 12
        benchMaSamples.clear()
        benchWattSamples.clear()
        benchVoltSamples.clear()
        btnBenchmark.isEnabled = false
        btnBenchmark.text = "টেস্ট চলছে..."
        tvBenchStatus.text = "তথ্য সংগ্রহ করা হচ্ছে... ১২ সেকেন্ড অপেক্ষা করুন"
    }

    private fun finishBenchmark() {
        benchRunning = false
        btnBenchmark.isEnabled = true
        btnBenchmark.text = "▶ ১২ সেকেন্ড কেবল টেস্ট শুরু করুন"

        val avgMa = if (benchMaSamples.isNotEmpty()) benchMaSamples.average().toInt() else 0
        val peakMa = benchMaSamples.maxOrNull() ?: 0
        val avgW = if (benchWattSamples.isNotEmpty()) benchWattSamples.average().toFloat() else 0f
        val maxV = benchVoltSamples.maxOrNull() ?: 0
        val minV = benchVoltSamples.minOrNull() ?: 0
        val voltDrop = (maxV - minV).coerceAtLeast(0)

        val rating = when {
            avgMa >= 2000 && voltDrop < 180 -> "চমৎকার (Super Fast)"
            avgMa >= 1200 -> "ভালো (Fast)"
            avgMa >= 650 -> "সাধারণ (Normal)"
            else -> "দুর্বল কেবল/অ্যাডাপ্টার"
        }

        BatteryStore.saveBenchmark(this, avgMa, peakMa, avgW, voltDrop, rating)
        tvBenchStatus.text = String.format(Locale.US, "ফলাফল: +%d mA গড় • %.1f W • %s", avgMa, avgW, rating)
        renderBenchmarks()
    }

    private fun renderBenchmarks() {
        benchListContainer.removeAllViews()
        val items = BatteryStore.getBenchmarks(this)
        if (items.isEmpty()) {
            benchListContainer.addView(makeText("এখনো কোনো কেবল টেস্ট করা হয়নি।", 12f, "#64748B"))
            return
        }
        for (obj in items) {
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                background = roundBg("#0B1320", 12, "#1E293B")
                setPadding(dp(10), dp(8), dp(10), dp(8))
            }
            val top = "${obj.optString("rating")}  •  +${obj.optInt("avgMa")} mA (${obj.optString("watts")}W)"
            val sub = "${obj.optString("time")}  |  পিক: +${obj.optInt("peakMa")} mA  |  ভোল্ট ড্রপ: ${obj.optInt("voltDrop")} mV"
            row.addView(makeText(top, 12.5f, "#34D399", bold = true))
            row.addView(makeText(sub, 11f, "#94A3B8"))
            benchListContainer.addView(row, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(6) })
        }
    }

    private fun renderSessions() {
        sessionListContainer.removeAllViews()
        val items = BatteryStore.getSessions(this)
        if (items.isEmpty()) {
            sessionListContainer.addView(makeText("চার্জ শেষে সেশনের ইতিহাস এখানে জমা হবে।", 12f, "#64748B"))
            return
        }
        for (obj in items.take(8)) {
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                background = roundBg("#0B1320", 12, "#1E293B")
                setPadding(dp(10), dp(8), dp(10), dp(8))
            }
            val top = "${obj.optInt("startPct")}% ➔ ${obj.optInt("endPct")}%  (${obj.optInt("durMin")} মি.)"
            val sub = "${obj.optString("time")}  |  গড়: +${obj.optInt("avgMa")} mA  |  সর্বোচ্চ: +${obj.optInt("peakMa")} mA"
            row.addView(makeText(top, 12.5f, "#F8FAFC", bold = true))
            row.addView(makeText(sub, 11f, "#94A3B8"))
            sessionListContainer.addView(row, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(6) })
        }
    }

    private fun showDesignMahDialog() {
        val input = EditText(this).apply {
            inputType = InputType.TYPE_CLASS_NUMBER
            setText(BatteryStore.getDesignMah(this@MainActivity).toString())
            setTextColor(Color.parseColor("#F8FAFC"))
        }
        AlertDialog.Builder(this)
            .setTitle("ব্যাটারির আসল ক্যাপাসিটি (mAh)")
            .setMessage("আপনার ফোনের অফিশিয়াল ব্যাটারি সাইজ লিখুন (যেমন 5000):")
            .setView(input)
            .setPositiveButton("সেভ") { _, _ ->
                val v = input.text.toString().toIntOrNull()
                if (v != null && v in 1000..15000) {
                    BatteryStore.setDesignMah(this, v)
                    readAndUpdate()
                }
            }
            .setNegativeButton("বাতিল", null)
            .show()
    }

    private fun refreshControlStyles() {
        val cOn = BatteryStore.isChargeAlarmOn(this)
        btnChargeAlarmToggle.text = if (cOn) "চার্জ অ্যালার্ম: চালু" else "চার্জ অ্যালার্ম: বন্ধ"
        btnChargeAlarmToggle.background = roundBg(if (cOn) "#059669" else "#1E293B", 12)

        val curLimit = BatteryStore.getChargeLimit(this)
        val limits = listOf(80, 85, 90, 95, 100)
        limitButtons.forEachIndexed { idx, btn ->
            val active = limits[idx] == curLimit
            btn.background = roundBg(if (active) "#0284C7" else "#0B1320", 10, if (active) "#38BDF8" else "#24324A")
            btn.setTextColor(Color.parseColor(if (active) "#FFFFFF" else "#94A3B8"))
        }

        val tOn = BatteryStore.isTempAlarmOn(this)
        btnTempAlarmToggle.text = if (tOn) "হিট অ্যালার্ম: চালু" else "হিট অ্যালার্ম: বন্ধ"
        btnTempAlarmToggle.background = roundBg(if (tOn) "#D97706" else "#1E293B", 12)

        val curTemp = BatteryStore.getTempLimit(this)
        val temps = listOf(40, 42, 43, 45)
        tempButtons.forEachIndexed { idx, btn ->
            val active = temps[idx] == curTemp
            btn.background = roundBg(if (active) "#DC2626" else "#0B1320", 10, if (active) "#F87171" else "#24324A")
            btn.setTextColor(Color.parseColor(if (active) "#FFFFFF" else "#94A3B8"))
        }

        val lOn = BatteryStore.isLiveNotifOn(this)
        btnLiveNotifToggle.text = if (lOn) "নোটিফিকেশন মনিটর: চালু" else "নোটিফিকেশন মনিটর: বন্ধ"
        btnLiveNotifToggle.background = roundBg(if (lOn) "#059669" else "#1E293B", 12)

        val autoStop = BatteryStore.isAutoStopOnUnplug(this)
        btnAutoStopUnplug.text = if (autoStop) "চার্জার খুললে অটো বন্ধ: হ্যাঁ" else "চার্জার খুললে অটো বন্ধ: না"
        btnAutoStopUnplug.background = roundBg(if (autoStop) "#1E3A5F" else "#0B1320", 10, "#24324A")
    }

    private fun buildUi() {
        val scroll = ScrollView(this).apply {
            setBackgroundColor(Color.parseColor("#0B1320"))
        }
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(28), dp(16), dp(28))
        }

        val head = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        head.addView(makeText("⚡ ChargeMeter", 22f, "#F8FAFC", bold = true), LinearLayout.LayoutParams(0, -2, 1f))
        val btnResetPeak = smallBtn("রিসেট", "#162032", "#94A3B8") {
            peakChargeMa = 0
            minChargeMa = Int.MAX_VALUE
            sumMa = 0L
            sampleCount = 0
            historyMa.clear()
            recentChargeWindow.clear()
            recentDischargeWindow.clear()
            readAndUpdate()
        }
        head.addView(btnResetPeak)
        root.addView(head)
        root.addView(makeText("রিয়েল-টাইম চার্জিং, ETA, কেবল টেস্ট ও ব্যাটারি হেলথ", 12f, "#94A3B8").apply {
            setPadding(0, dp(4), 0, dp(12))
        })

        btnStopAlarmBanner = Button(this).apply {
            text = "🔔 অ্যালার্ম বাজছে — বন্ধ করতে ট্যাপ করুন"
            textSize = 13.5f
            isAllCaps = false
            setTextColor(Color.WHITE)
            background = roundBg("#DC2626", 14)
            visibility = View.GONE
            setPadding(dp(12), dp(10), dp(12), dp(10))
            setOnClickListener {
                startService(Intent(this@MainActivity, ChargeMonitorService::class.java).apply {
                    action = ChargeMonitorService.ACTION_STOP_ALARM
                })
                visibility = View.GONE
            }
        }
        root.addView(btnStopAlarmBanner, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(12) })

        val meterCard = cardLayout()
        meterCard.gravity = Gravity.CENTER_HORIZONTAL
        tvBigMa = makeText("0 mA", 40f, "#34D399", bold = true)
        tvWatt = makeText("পাওয়ার: 0.0 W  •  ভোল্টেজ: 0.00 V", 13f, "#94A3B8").apply {
            setPadding(0, dp(4), 0, dp(4))
        }
        tvEta = makeText("⏳ হিসাব হচ্ছে...", 12.5f, "#38BDF8", bold = true).apply {
            setPadding(0, 0, 0, dp(10))
        }
        tvQualityBadge = makeText("হিসাব চলছে...", 12f, "#FFFFFF", bold = true).apply {
            setPadding(dp(14), dp(6), dp(14), dp(6))
            background = roundBg("#334155", 12)
        }
        meterCard.addView(tvBigMa)
        meterCard.addView(tvWatt)
        meterCard.addView(tvEta)
        meterCard.addView(tvQualityBadge)

        graphView = SparkGraphView(this)
        meterCard.addView(graphView, LinearLayout.LayoutParams(-1, dp(100)).apply { topMargin = dp(14) })

        tvPeakAvg = makeText("গড়: —  |  সর্বোচ্চ: —  |  সর্বনিম্ন: —", 11.5f, "#94A3B8").apply {
            setPadding(0, dp(10), 0, 0)
        }
        meterCard.addView(tvPeakAvg)
        root.addView(meterCard, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(12) })

        val row1 = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        tvLevel = makeText("0%", 19f, "#F8FAFC", bold = true)
        tvTemp = makeText("0.0 °C", 19f, "#34D399", bold = true)
        row1.addView(statBox("ব্যাটারি চার্জ", tvLevel), weightLp(1f, right = 8))
        row1.addView(statBox("তাপমাত্রা", tvTemp), weightLp(1f))
        root.addView(row1, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(10) })

        val row2 = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        tvPlug = makeText("—", 15.5f, "#60A5FA", bold = true)
        tvVolt = makeText("0 mV", 15.5f, "#FBBF24", bold = true)
        row2.addView(statBox("পাওয়ার সোর্স", tvPlug), weightLp(1f, right = 8))
        row2.addView(statBox("ভোল্টেজ", tvVolt), weightLp(1f))
        root.addView(row2, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(10) })

        val row3 = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        tvDrainRate = makeText("—", 14.5f, "#FB923C", bold = true)
        tvHealthStatus = makeText("ভালো", 14.5f, "#34D399", bold = true)
        row3.addView(statBox("ডিসচার্জ রেট", tvDrainRate), weightLp(1f, right = 8))
        row3.addView(statBox("স্ট্যাটাস", tvHealthStatus), weightLp(1f))
        root.addView(row3, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(10) })

        tvCapacityHealth = makeText("—", 15f, "#34D399", bold = true)
        val capBox = statBox("আনুমানিক ক্যাপাসিটি ও হেলথ (ট্যাপ করে এডিট)", tvCapacityHealth)
        capBox.setOnClickListener { showDesignMahDialog() }
        root.addView(capBox, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(14) })

        val alarmCard = cardLayout()
        alarmCard.addView(makeText("🔔 অ্যালার্ম ও লাইভ নোটিফিকেশন", 15f, "#F8FAFC", bold = true))

        btnChargeAlarmToggle = fullBtn("চার্জ অ্যালার্ম: বন্ধ") {
            ensureNotifPermission()
            BatteryStore.setChargeAlarmOn(this, !BatteryStore.isChargeAlarmOn(this))
            refreshControlStyles()
            ChargeMonitorService.sync(this)
        }
        alarmCard.addView(btnChargeAlarmToggle, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(10) })

        val limitRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        limitButtons = listOf(80, 85, 90, 95, 100).mapIndexed { idx, v ->
            val b = chipBtn("$v%") {
                BatteryStore.setChargeLimit(this, v)
                refreshControlStyles()
                readAndUpdate()
            }
            limitRow.addView(b, weightLp(1f, right = if (idx < 4) 6 else 0))
            b
        }
        alarmCard.addView(limitRow, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(8) })

        btnTempAlarmToggle = fullBtn("হিট অ্যালার্ম: বন্ধ") {
            ensureNotifPermission()
            BatteryStore.setTempAlarmOn(this, !BatteryStore.isTempAlarmOn(this))
            refreshControlStyles()
            ChargeMonitorService.sync(this)
        }
        alarmCard.addView(btnTempAlarmToggle, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(12) })

        val tempRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        tempButtons = listOf(40, 42, 43, 45).mapIndexed { idx, v ->
            val b = chipBtn("${v}°C") {
                BatteryStore.setTempLimit(this, v)
                refreshControlStyles()
            }
            tempRow.addView(b, weightLp(1f, right = if (idx < 3) 6 else 0))
            b
        }
        alarmCard.addView(tempRow, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(8) })

        btnLiveNotifToggle = fullBtn("নোটিফিকেশন মনিটর: বন্ধ") {
            ensureNotifPermission()
            BatteryStore.setLiveNotifOn(this, !BatteryStore.isLiveNotifOn(this))
            refreshControlStyles()
            ChargeMonitorService.sync(this)
        }
        alarmCard.addView(btnLiveNotifToggle, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(12) })

        btnAutoStopUnplug = chipBtn("চার্জার খুললে অটো বন্ধ: হ্যাঁ") {
            BatteryStore.setAutoStopOnUnplug(this, !BatteryStore.isAutoStopOnUnplug(this))
            refreshControlStyles()
        }
        alarmCard.addView(btnAutoStopUnplug, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(8) })
        root.addView(alarmCard, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(14) })

        val benchCard = cardLayout()
        val benchHead = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        benchHead.addView(makeText("🔌 কেবল ও চার্জার টেস্টার", 15f, "#F8FAFC", bold = true), LinearLayout.LayoutParams(0, -2, 1f))
        benchHead.addView(smallBtn("মুছুন", "#1E293B", "#94A3B8") {
            BatteryStore.clearBenchmarks(this)
            renderBenchmarks()
        })
        benchCard.addView(benchHead)

        btnBenchmark = fullBtn("▶ ১২ সেকেন্ড কেবল টেস্ট শুরু করুন", "#0284C7") { startBenchmark() }
        benchCard.addView(btnBenchmark, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(10) })
        tvBenchStatus = makeText("চার্জার লাগিয়ে কেবল বা অ্যাডাপ্টারের আসল মান পরীক্ষা করুন।", 12f, "#94A3B8").apply {
            setPadding(0, dp(8), 0, dp(4))
        }
        benchCard.addView(tvBenchStatus)
        benchListContainer = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        benchCard.addView(benchListContainer, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(4) })
        root.addView(benchCard, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(14) })

        val histCard = cardLayout()
        val histHead = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        histHead.addView(makeText("📜 চার্জিং সেশন হিস্ট্রি", 15f, "#F8FAFC", bold = true), LinearLayout.LayoutParams(0, -2, 1f))
        histHead.addView(smallBtn("মুছুন", "#1E293B", "#94A3B8") {
            BatteryStore.clearSessions(this)
            renderSessions()
        })
        histCard.addView(histHead)
        sessionListContainer = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        histCard.addView(sessionListContainer, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(8) })
        root.addView(histCard, LinearLayout.LayoutParams(-1, -2))

        scroll.addView(root)
        setContentView(scroll)
    }

    private fun cardLayout(): LinearLayout = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        background = roundBg("#131E30", 20, "#24324A")
        setPadding(dp(16), dp(16), dp(16), dp(16))
    }

    private fun statBox(label: String, valueView: TextView): LinearLayout = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        background = roundBg("#131E30", 16, "#24324A")
        setPadding(dp(14), dp(12), dp(14), dp(12))
        addView(makeText(label, 11.5f, "#94A3B8"))
        addView(valueView, LinearLayout.LayoutParams(-2, -2).apply { topMargin = dp(4) })
    }

    private fun fullBtn(label: String, bgHex: String = "#1E293B", onClick: () -> Unit): Button = Button(this).apply {
        text = label
        textSize = 13f
        isAllCaps = false
        setTextColor(Color.WHITE)
        background = roundBg(bgHex, 12)
        minHeight = 0; minimumHeight = 0
        setPadding(dp(12), dp(10), dp(12), dp(10))
        setOnClickListener { onClick() }
    }

    private fun chipBtn(label: String, onClick: () -> Unit): Button = Button(this).apply {
        text = label
        textSize = 12f
        isAllCaps = false
        setTextColor(Color.parseColor("#94A3B8"))
        background = roundBg("#0B1320", 10, "#24324A")
        minWidth = 0; minimumWidth = 0; minHeight = 0; minimumHeight = 0
        setPadding(dp(6), dp(8), dp(6), dp(8))
        setOnClickListener { onClick() }
    }

    private fun smallBtn(label: String, bgHex: String, textHex: String, onClick: () -> Unit): Button = Button(this).apply {
        text = label
        textSize = 11.5f
        isAllCaps = false
        setTextColor(Color.parseColor(textHex))
        background = roundBg(bgHex, 10, "#24324A")
        minWidth = 0; minimumWidth = 0; minHeight = 0; minimumHeight = 0
        setPadding(dp(10), dp(6), dp(10), dp(6))
        setOnClickListener { onClick() }
    }

    private fun weightLp(w: Float, right: Int = 0): LinearLayout.LayoutParams =
        LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, w).apply {
            rightMargin = dp(right)
        }

    private fun makeText(txt: String, size: Float, colorHex: String, bold: Boolean = false): TextView = TextView(this).apply {
        text = txt
        textSize = size
        setTextColor(Color.parseColor(colorHex))
        if (bold) setTypeface(typeface, Typeface.BOLD)
    }

    private fun roundBg(colorHex: String, radiusDp: Int, strokeHex: String? = null): GradientDrawable = GradientDrawable().apply {
        setColor(Color.parseColor(colorHex))
        cornerRadius = dp(radiusDp).toFloat()
        if (strokeHex != null) setStroke(dp(1), Color.parseColor(strokeHex))
    }

    private fun dp(v: Int): Int = (v * resources.displayMetrics.density + 0.5f).toInt()

    private class SparkGraphView(ctx: Context) : View(ctx) {
        private val points = ArrayList<Float>()
        private var charging = false

        private val bgPaint = Paint().apply {
            color = Color.parseColor("#0B1320")
            style = Paint.Style.FILL
        }
        private val gridPaint = Paint().apply {
            color = Color.parseColor("#1E293B")
            strokeWidth = 2f
        }
        private val linePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = 5f
            strokeCap = Paint.Cap.ROUND
            strokeJoin = Paint.Join.ROUND
        }

        fun setData(data: List<Float>, isCharging: Boolean) {
            points.clear()
            points.addAll(data)
            charging = isCharging
            invalidate()
        }

        override fun onDraw(canvas: Canvas) {
            super.onDraw(canvas)
            val w = width.toFloat()
            val h = height.toFloat()
            canvas.drawRoundRect(0f, 0f, w, h, 24f, 24f, bgPaint)
            canvas.drawLine(0f, h * 0.5f, w, h * 0.5f, gridPaint)

            if (points.size < 2) return
            val vals = points.map { abs(it) }
            val maxV = (vals.maxOrNull() ?: 100f).coerceAtLeast(300f)

            linePaint.color = Color.parseColor(if (charging) "#34D399" else "#F87171")
            val path = Path()
            val pad = 16f
            val stepX = (w - pad * 2) / (points.size - 1).coerceAtLeast(1)
            for (i in vals.indices) {
                val x = pad + i * stepX
                val y = h - pad - ((vals[i] / maxV) * (h - pad * 2))
                if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
            }
            canvas.drawPath(path, linePaint)
        }
    }
}
