package com.danielhajjafari.batterymonitor

import android.app.Activity
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.Manifest
import android.content.pm.PackageManager
import android.widget.EditText
import android.widget.Button
import android.os.BatteryManager
import android.os.Bundle
import android.os.Build
import org.json.JSONArray
import org.json.JSONObject
import android.os.Handler
import android.os.Looper
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Color
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import java.util.Locale
import java.io.File

private data class BatterySample(val time: Long, val level: Int, val status: Int, val currentMa: Float)
private data class ChargerInput(val voltageV: Float?, val currentA: Float?, val powerW: Float?)

class MainActivity : Activity() {
    private val bg = Color.rgb(5, 9, 12)
    private val panel = Color.rgb(14, 22, 26)
    private val green = Color.rgb(0, 235, 170)
    private val muted = Color.rgb(132, 155, 158)
    private lateinit var batteryManager: BatteryManager
    private lateinit var root: LinearLayout
    private lateinit var percentText: TextView
    private lateinit var statusText: TextView
    private lateinit var currentText: TextView
    private lateinit var voltageText: TextView
    private lateinit var powerText: TextView
    private lateinit var chargerVoltageText: TextView
    private lateinit var chargerCurrentText: TextView
    private lateinit var chargerPowerText: TextView
    private lateinit var chargerSessionText: TextView
    private var chargerSessionStartedAt = 0L
    private lateinit var tempText: TextView
    private lateinit var healthText: TextView
    private lateinit var capacityText: TextView
    private lateinit var energyText: TextView
    private lateinit var estimateText: TextView
    private lateinit var history: HistoryView
    private lateinit var historyInfoText: TextView
    private lateinit var healthEstimateText: TextView
    private lateinit var lowLevelInput: EditText
    private lateinit var hotTempInput: EditText
    private lateinit var designCapacityInput: EditText
    private lateinit var measuredCapacityInput: EditText
    private val settingsPrefs by lazy { getSharedPreferences("battery_settings", Context.MODE_PRIVATE) }
    private val notificationManager by lazy { getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager }
    private val notificationChannelId = "battery_monitor_alerts"
    private val samples = ArrayList<Float>()
    private val trendSamples = ArrayList<BatterySample>()
    private var lastPersistAt = 0L
    private var dashboardReady = false
    private val historyPrefs by lazy { getSharedPreferences("battery_history", Context.MODE_PRIVATE) }
    private val handler = Handler(Looper.getMainLooper())
    private val refreshTask = object : Runnable {
        override fun run() {
            refreshBattery()
            handler.postDelayed(this, 1000L)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.statusBarColor = bg
        window.navigationBarColor = bg
        window.decorView.systemUiVisibility = View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR.inv() and
            View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR.inv()
        batteryManager = getSystemService(Context.BATTERY_SERVICE) as BatteryManager
        createNotificationChannel()
        requestNotificationPermissionIfNeeded()
        restoreHistory()
        showStartupScreen()
    }

    override fun onResume() {
        super.onResume()
        handler.removeCallbacks(refreshTask)
        handler.post(refreshTask)
    }

    override fun onPause() {
        handler.removeCallbacks(refreshTask)
        chargerSessionStartedAt = 0L
        super.onPause()
    }

    private fun showStartupScreen() {
        val splash = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setPadding(dp(28), dp(32), dp(28), dp(32))
            setBackgroundColor(bg)
        }
        setContentView(splash)
        splash.addView(BatteryLogoView(this), LinearLayout.LayoutParams(dp(176), dp(176)))
        text(splash, "BATTERY MONITOR", 22f, Color.WHITE, true, 28, Gravity.CENTER)
        text(splash, "پایش هوشمند باتری", 16f, green, true, 10, Gravity.CENTER)
        text(splash, "قدرت باتری، زیر نظر شما", 13f, muted, false, 8, Gravity.CENTER)
        val track = View(this).apply {
            background = android.graphics.drawable.GradientDrawable().apply {
                setColor(Color.rgb(25, 45, 43))
                cornerRadius = dp(8).toFloat()
            }
        }
        splash.addView(track, LinearLayout.LayoutParams(dp(150), dp(4)).apply { topMargin = dp(34) })
        text(splash, "SMART BATTERY ANALYTICS  •  v1.0", 9f, muted, false, 18, Gravity.CENTER)
        handler.postDelayed({
            if (isFinishing || isDestroyed) return@postDelayed
            buildScreen()
            dashboardReady = true
            refreshBattery()
        }, 1900L)
    }

    private fun buildScreen() {
        val scroll = ScrollView(this).apply {
            setBackgroundColor(bg)
            isFillViewport = true
        }
        root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(18), dp(20), dp(28))
        }
        scroll.addView(root)
        setContentView(scroll)

        text(root, "BATTERY MONITOR", 13f, green, true, 4)
        text(root, "پایش هوشمند باتری", 25f, Color.WHITE, true, 3)
        text(root, "اطلاعات زنده سخت‌افزار گوشی", 13f, muted, false, 18)

        val hero = card()
        root.addView(hero, matchWrap())
        percentText = text(hero, "--%", 54f, green, true, 0, Gravity.CENTER)
        statusText = text(hero, "در حال خواندن اطلاعات…", 14f, muted, false, 8, Gravity.CENTER)
        text(hero, "سطح شارژ", 12f, muted, false, 14, Gravity.CENTER)

        text(root, "وضعیت لحظه‌ای", 18f, Color.WHITE, true, 20)
        val live = row()
        root.addView(live, matchWrap())
        currentText = metric(live, "جریان", "—", "mA")
        voltageText = metric(live, "ولتاژ", "—", "V")
        powerText = metric(live, "توان باتری", "—", "W")

        text(root, "ورودی شارژر", 18f, Color.WHITE, true, 18)
        val chargerRow = row()
        root.addView(chargerRow, matchWrap())
        chargerVoltageText = metric(chargerRow, "ولتاژ ورودی", "—", "V")
        chargerCurrentText = metric(chargerRow, "جریان ورودی", "—", "A")
        chargerPowerText = metric(chargerRow, "توان ورودی", "—", "W")
        chargerSessionText = text(root, "اندازه‌گیری ورودی شارژر با اتصال شارژر آغاز می‌شود؛ حداکثر ۵ دقیقه و فقط هنگام باز بودن برنامه.", 11f, muted, false, 4)

        val thermal = row()
        root.addView(thermal, matchWrap())
        tempText = metric(thermal, "دمای باتری", "—", "°C")
        healthText = metric(thermal, "سلامت", "—", "")
        capacityText = metric(thermal, "شارژ فعلی", "—", "mAh")

        text(root, "نمودار جریان باتری", 18f, Color.WHITE, true, 22)
        val chartCard = card()
        root.addView(chartCard, matchWrap())
        history = HistoryView(this)
        chartCard.addView(history, LinearLayout.LayoutParams(-1, dp(150)))
        history.setSamples(samples.toList())
        historyInfoText = text(chartCard, "تاریخچه هنوز ثبت نشده است", 11f, muted, false, 8)
        text(chartCard, "ثبت خودکار نمونه‌ها در حافظه گوشی؛ نگهداری حداکثر ۲۴ ساعت", 10f, muted, false, 5)
        updateHistoryLabel()

        text(root, "انرژی و تخمین‌ها", 18f, Color.WHITE, true, 22)
        val details = card()
        root.addView(details, matchWrap())
        energyText = text(details, "انرژی: ناموجود", 14f, Color.WHITE, false, 8)
        estimateText = text(details, "زمان باقی‌مانده: در حال محاسبه…", 14f, Color.WHITE, false, 8)
        text(details, "ظرفیت واقعی و چرخه شارژ فقط در صورت پشتیبانی دستگاه قابل گزارش هستند.", 11f, muted, false, 10)
        text(root, "تنظیمات و هشدارها", 18f, Color.WHITE, true, 22)
        val settingsCard = card()
        root.addView(settingsCard, matchWrap())
        lowLevelInput = settingInput(settingsCard, "هشدار شارژ پایین (%)", settingsPrefs.getInt("low_level", 20).toString())
        hotTempInput = settingInput(settingsCard, "هشدار دمای بالا (°C)", settingsPrefs.getInt("hot_temp", 45).toString())
        designCapacityInput = settingInput(settingsCard, "ظرفیت اسمی باتری (mAh)", settingsPrefs.getInt("design_capacity", 0).takeIf { it > 0 }?.toString() ?: "")
        measuredCapacityInput = settingInput(settingsCard, "ظرفیت اندازه‌گیری‌شده (mAh)", settingsPrefs.getInt("measured_capacity", 0).takeIf { it > 0 }?.toString() ?: "")
        healthEstimateText = text(settingsCard, "سلامت تخمینی: برای محاسبه ظرفیت‌ها را وارد کن.", 13f, green, true, 10)
        text(settingsCard, "ظرفیت اندازه‌گیری‌شده را فقط پس از آزمون کامل شارژ و تخلیه وارد کن؛ این عدد از سیستم خوانده نمی‌شود.", 10f, muted, false, 6)
        updateHealthEstimate()
        val saveSettings = Button(this).apply {
            text = "ذخیره تنظیمات"
            setTextColor(Color.BLACK)
            setBackgroundColor(green)
            setOnClickListener { saveBatterySettings() }
        }
        settingsCard.addView(saveSettings, LinearLayout.LayoutParams(-1, dp(48)).apply { topMargin = dp(12) })
        text(settingsCard, "هشدارها هنگام باز بودن برنامه بررسی می‌شوند. اعلان پس‌زمینهٔ دائمی برای مصرف کمتر باتری فعال نیست.", 10f, muted, false, 10)
        text(root, "داده‌ها مستقیماً از Android BatteryManager خوانده می‌شوند.", 11f, muted, false, 20, Gravity.CENTER)
    }

    private fun refreshBattery() {
        if (!dashboardReady) return
        val intent = registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        val level = intent?.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) ?: -1
        val scale = intent?.getIntExtra(BatteryManager.EXTRA_SCALE, -1) ?: -1
        val pct = if (level >= 0 && scale > 0) level * 100 / scale else -1
        val status = intent?.getIntExtra(BatteryManager.EXTRA_STATUS, -1) ?: -1
        val plugged = intent?.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) ?: 0
        val temp = intent?.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, -1) ?: -1
        val voltage = intent?.getIntExtra(BatteryManager.EXTRA_VOLTAGE, -1) ?: -1
        val health = intent?.getIntExtra(BatteryManager.EXTRA_HEALTH, -1) ?: -1

        percentText.text = if (pct >= 0) "$pct%" else "—%"
        statusText.text = when {
            status == BatteryManager.BATTERY_STATUS_CHARGING -> "در حال شارژ"
            status == BatteryManager.BATTERY_STATUS_FULL -> "شارژ کامل"
            status == BatteryManager.BATTERY_STATUS_DISCHARGING -> "در حال تخلیه"
            status == BatteryManager.BATTERY_STATUS_NOT_CHARGING -> "متصل؛ بدون شارژ"
            else -> "وضعیت نامشخص"
        } + if (plugged != 0) "  •  متصل به برق" else ""

        val currentUa = batteryManager.getIntProperty(BatteryManager.BATTERY_PROPERTY_CURRENT_NOW)
        val currentMa = if (currentUa != Int.MIN_VALUE) currentUa / 1000f else null
        currentText.text = currentMa?.let { format(it, 0) } ?: "ناموجود"
        val volts = if (voltage > 0) voltage / 1000f else null
        voltageText.text = volts?.let { format(it, 2) } ?: "ناموجود"
        val watts = if (currentMa != null && volts != null) kotlin.math.abs(currentMa * volts / 1000f) else null
        powerText.text = watts?.let { format(it, 2) } ?: "ناموجود"
        if (plugged == 0) {
            chargerSessionStartedAt = 0L
            chargerVoltageText.text = "متصل نیست"
            chargerCurrentText.text = "متصل نیست"
            chargerPowerText.text = "متصل نیست"
            chargerSessionText.text = "برای اندازه‌گیری، شارژر را وصل کن."
        } else {
            if (chargerSessionStartedAt == 0L) chargerSessionStartedAt = System.currentTimeMillis()
            val elapsed = System.currentTimeMillis() - chargerSessionStartedAt
            val remaining = (5L * 60L * 1000L - elapsed).coerceAtLeast(0L)
            if (remaining == 0L) {
                chargerVoltageText.text = "پایان"
                chargerCurrentText.text = "پایان"
                chargerPowerText.text = "پایان"
                chargerSessionText.text = "اندازه‌گیری ۵ دقیقه‌ای تمام شد. برای شروع دوباره شارژر را جدا و وصل کن."
            } else {
                val input = readChargerInput()
                chargerVoltageText.text = input?.voltageV?.let { format(it, 2) } ?: "ناموجود"
                chargerCurrentText.text = input?.currentA?.let { format(it, 3) } ?: "ناموجود"
                chargerPowerText.text = input?.powerW?.let { format(it, 2) } ?: "ناموجود"
                val seconds = (remaining / 1000L)
                chargerSessionText.text = "اندازه‌گیری فعال  •  زمان باقی‌مانده: ${seconds / 60}:${String.format(Locale.US, "%02d", seconds % 60)}  •  فقط هنگام حضور در برنامه"
            }
        }
        tempText.text = if (temp >= 0) format(temp / 10f, 1) else "ناموجود"
        healthText.text = when (health) {
            BatteryManager.BATTERY_HEALTH_GOOD -> "سالم"
            BatteryManager.BATTERY_HEALTH_OVERHEAT -> "داغ"
            BatteryManager.BATTERY_HEALTH_DEAD -> "معیوب"
            BatteryManager.BATTERY_HEALTH_COLD -> "سرد"
            BatteryManager.BATTERY_HEALTH_OVER_VOLTAGE -> "ولتاژ بالا"
            BatteryManager.BATTERY_HEALTH_UNSPECIFIED_FAILURE -> "خطای نامشخص"
            else -> "ناموجود"
        }

        val chargeUah = batteryManager.getIntProperty(BatteryManager.BATTERY_PROPERTY_CHARGE_COUNTER)
        capacityText.text = if (chargeUah != Int.MIN_VALUE && chargeUah >= 0)
            format(chargeUah / 1000f, 0) else "ناموجود"

        val energyNwh = if (Build.VERSION.SDK_INT >= 28)
            batteryManager.getLongProperty(BatteryManager.BATTERY_PROPERTY_ENERGY_COUNTER) else -1L
        energyText.text = if (energyNwh > 0L)
            "انرژی باقی‌مانده: " + format(energyNwh / 1_000_000_000f, 3) + " Wh"
        else "انرژی باقی‌مانده: ناموجود"

        if (currentMa != null) {
            samples.add(currentMa)
            if (samples.size > 48) samples.removeAt(0)
            history.setSamples(samples.toList())
        }
        recordHistory(pct, status, currentMa)
        updateEstimate(pct, status)
        checkBatteryAlerts(pct, temp)
    }

    // Reads charger-side telemetry only. Battery-side current is never used as a substitute.
    private fun readChargerInput(): ChargerInput? {
        val root = File("/sys/class/power_supply")
        val supplies = try { root.listFiles()?.toList().orEmpty() } catch (_: Exception) { emptyList() }
        for (supply in supplies) {
            val base = supply.absolutePath
            val type = readPowerSupplyText("$base/type")?.uppercase(Locale.US) ?: continue
            if (type !in setOf("USB", "USB_C", "MAINS", "WIRELESS")) continue
            val online = readPowerSupplyValue("$base/online")
            if (online == 0L) continue

            val voltageRaw = readFirstPowerSupplyValue(base, listOf("voltage_now", "input_voltage", "voltage"))
            val currentRaw = readFirstPowerSupplyValue(base, listOf("input_current_now", "current_now", "input_current"))
            val powerRaw = readFirstPowerSupplyValue(base, listOf("power_now", "input_power"))

            val voltageV = voltageRaw?.takeIf { it > 0L }?.let {
                when {
                    it >= 100_000L -> it / 1_000_000f
                    it >= 1_000L -> it / 1_000f
                    else -> null
                }
            }
            val currentA = currentRaw?.takeIf { it > 0L }?.let {
                when {
                    it >= 10_000L -> it / 1_000_000f
                    it >= 10L -> it / 1_000f
                    else -> null
                }
            }
            val powerW = powerRaw?.takeIf { it > 0L }?.let {
                when {
                    it >= 10_000L -> it / 1_000_000f
                    it >= 10L -> it / 1_000f
                    else -> null
                }
            } ?: if (voltageV != null && currentA != null) voltageV * currentA else null

            if (voltageV != null || currentA != null || powerW != null) {
                return ChargerInput(voltageV, currentA, powerW)
            }
        }
        return null
    }

    private fun readFirstPowerSupplyValue(base: String, names: List<String>): Long? {
        for (name in names) {
            val value = readPowerSupplyValue("$base/$name")
            if (value != null && value > 0L) return value
        }
        return null
    }

    private fun readPowerSupplyText(path: String): String? {
        return try { File(path).readText().trim() } catch (_: Exception) { null }
    }

    private fun readPowerSupplyValue(path: String): Long? {
        return try { File(path).readText().trim().toLongOrNull() } catch (_: Exception) { null }
    }

    private fun restoreHistory() {
        try {
            val saved = JSONArray(historyPrefs.getString("samples", "[]"))
            val cutoff = System.currentTimeMillis() - 24L * 60L * 60L * 1000L
            for (i in 0 until saved.length()) {
                val item = saved.optJSONObject(i) ?: continue
                val time = item.optLong("time", 0L)
                if (time < cutoff) continue
                val current = item.optDouble("current", Double.NaN)
                val level = item.optInt("level", -1)
                val status = item.optInt("status", -1)
                if (current.isFinite()) {
                    samples.add(current.toFloat())
                    trendSamples.add(BatterySample(time, level, status, current.toFloat()))
                }
            }
            while (samples.size > 48) samples.removeAt(0)
            while (trendSamples.size > 1440) trendSamples.removeAt(0)
            lastPersistAt = trendSamples.lastOrNull()?.time ?: 0L
        } catch (_: Exception) {
            samples.clear()
            trendSamples.clear()
        }
    }

    private fun recordHistory(level: Int, status: Int, currentMa: Float?) {
        if (level !in 0..100 || currentMa == null) return
        val now = System.currentTimeMillis()
        if (lastPersistAt != 0L && now - lastPersistAt < 60_000L) return
        lastPersistAt = now
        trendSamples.add(BatterySample(now, level, status, currentMa))
        while (trendSamples.size > 1440) trendSamples.removeAt(0)
        val saved = JSONArray()
        trendSamples.forEach { sample ->
            saved.put(JSONObject().apply {
                put("time", sample.time)
                put("level", sample.level)
                put("status", sample.status)
                put("current", sample.currentMa.toDouble())
            })
        }
        historyPrefs.edit().putString("samples", saved.toString()).apply()
        updateHistoryLabel()
    }

    private fun updateHistoryLabel() {
        val count = trendSamples.size
        historyInfoText.text = if (count == 0) {
            "تاریخچه هنوز ثبت نشده است؛ ثبت خودکار آغاز می‌شود."
        } else {
            "نمونه‌های ذخیره‌شده: $count  •  آخرین ثبت: " +
                java.text.SimpleDateFormat("HH:mm", Locale.getDefault())
                    .format(java.util.Date(trendSamples.last().time))
        }
    }

    private fun updateEstimate(level: Int, status: Int) {
        if (level !in 0..100 || trendSamples.size < 2) {
            estimateText.text = "زمان باقی‌مانده: برای تخمین، چند دقیقه داده لازم است"
            return
        }
        val first = trendSamples.first()
        val last = trendSamples.last()
        val elapsed = last.time - first.time
        val change = last.level - first.level
        if (elapsed < 5L * 60L * 1000L || kotlin.math.abs(change) < 1) {
            estimateText.text = "زمان باقی‌مانده: در حال جمع‌آوری داده پایدار"
            return
        }
        val charging = status == BatteryManager.BATTERY_STATUS_CHARGING ||
            status == BatteryManager.BATTERY_STATUS_FULL
        if ((charging && change <= 0) || (!charging && change >= 0)) {
            estimateText.text = "زمان باقی‌مانده: روند شارژ هنوز پایدار نیست"
            return
        }
        val hoursForFullPercent = elapsed / 3_600_000.0 / kotlin.math.abs(change).toDouble()
        val remainingPercent = if (charging) 100 - level else level
        if (remainingPercent <= 0) {
            estimateText.text = if (charging) "باتری شارژ کامل است" else "باتری تقریباً خالی است"
            return
        }
        val remainingMinutes = (hoursForFullPercent * remainingPercent * 60.0).toLong()
        val hours = remainingMinutes / 60
        val minutes = remainingMinutes % 60
        val prefix = if (charging) "تخمین تا شارژ کامل" else "تخمین تا اتمام شارژ"
        estimateText.text = "$prefix: حدود $hours ساعت و $minutes دقیقه"
    }

    private fun settingInput(parent: LinearLayout, hintText: String, initial: String): EditText {
        val input = EditText(this).apply {
            hint = hintText
            setText(initial)
            setHintTextColor(muted)
            setTextColor(Color.WHITE)
            textSize = 14f
            inputType = android.text.InputType.TYPE_CLASS_NUMBER
            setPadding(dp(12), dp(6), dp(12), dp(6))
            background = android.graphics.drawable.GradientDrawable().apply {
                setColor(Color.rgb(8, 15, 18))
                cornerRadius = dp(10).toFloat()
                setStroke(dp(1), Color.rgb(38, 67, 67))
            }
        }
        parent.addView(input, LinearLayout.LayoutParams(-1, dp(50)).apply { topMargin = dp(8) })
        return input
    }

    private fun saveBatterySettings() {
        val low = lowLevelInput.text.toString().toIntOrNull()?.coerceIn(5, 50) ?: 20
        val hot = hotTempInput.text.toString().toIntOrNull()?.coerceIn(35, 65) ?: 45
        val design = designCapacityInput.text.toString().toIntOrNull()?.coerceIn(500, 30000) ?: 0
        val measured = measuredCapacityInput.text.toString().toIntOrNull()?.coerceIn(500, 30000) ?: 0
        settingsPrefs.edit()
            .putInt("low_level", low)
            .putInt("hot_temp", hot)
            .putInt("design_capacity", design)
            .putInt("measured_capacity", measured)
            .apply()
        updateHealthEstimate()
        android.widget.Toast.makeText(this, "تنظیمات ذخیره شد", android.widget.Toast.LENGTH_SHORT).show()
    }

    private fun updateHealthEstimate() {
        if (!::healthEstimateText.isInitialized) return
        val design = settingsPrefs.getInt("design_capacity", 0)
        val measured = settingsPrefs.getInt("measured_capacity", 0)
        healthEstimateText.text = if (design > 0 && measured > 0) {
            val health = (measured * 100f / design).coerceIn(0f, 150f)
            "سلامت تخمینی بر اساس ظرفیت واردشده: " + format(health, 0) + "٪"
        } else {
            "سلامت تخمینی: برای محاسبه، ظرفیت اسمی و اندازه‌گیری‌شده را وارد کن."
        }
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= 26) {
            val channel = NotificationChannel(
                notificationChannelId, "هشدارهای باتری", NotificationManager.IMPORTANCE_DEFAULT
            ).apply { description = "هشدار دما و سطح شارژ باتری" }
            notificationManager.createNotificationChannel(channel)
        }
    }

    private fun requestNotificationPermissionIfNeeded() {
        if (Build.VERSION.SDK_INT >= 33 &&
            checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 410)
        }
    }

    private fun sendBatteryAlert(id: Int, title: String, message: String, key: String) {
        if (Build.VERSION.SDK_INT >= 33 &&
            checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) return
        val now = System.currentTimeMillis()
        val previous = settingsPrefs.getLong(key, 0L)
        if (now - previous < 30L * 60L * 1000L) return
        settingsPrefs.edit().putLong(key, now).apply()
        val notification = Notification.Builder(this, notificationChannelId)
            .setSmallIcon(android.R.drawable.ic_lock_idle_low_battery)
            .setContentTitle(title)
            .setContentText(message)
            .setAutoCancel(true)
            .build()
        notificationManager.notify(id, notification)
    }

    private fun checkBatteryAlerts(level: Int, temperatureTenths: Int) {
        if (level in 0..settingsPrefs.getInt("low_level", 20)) {
            sendBatteryAlert(1, "شارژ باتری کم است", "سطح شارژ به $level٪ رسیده است.", "last_low_alert")
        }
        val tempC = if (temperatureTenths >= 0) temperatureTenths / 10 else -1
        if (tempC >= settingsPrefs.getInt("hot_temp", 45)) {
            sendBatteryAlert(2, "دمای باتری بالاست", "دمای گزارش‌شده باتری $tempC°C است.", "last_hot_alert")
        }
    }

    private fun metric(parent: LinearLayout, title: String, initial: String, unit: String): TextView {
        val box = card()
        box.setPadding(dp(10), dp(14), dp(10), dp(14))
        parent.addView(box, LinearLayout.LayoutParams(0, dp(100), 1f).apply {
            marginEnd = dp(6)
        })
        text(box, title, 11f, muted, false, 4, Gravity.CENTER)
        val value = text(box, initial, 19f, Color.WHITE, true, 3, Gravity.CENTER)
        if (unit.isNotEmpty()) text(box, unit, 10f, green, false, 0, Gravity.CENTER)
        return value
    }

    private fun row() = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }

    private fun card() = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        gravity = Gravity.CENTER
        setPadding(dp(16), dp(16), dp(16), dp(16))
        background = android.graphics.drawable.GradientDrawable().apply {
            setColor(panel)
            cornerRadius = dp(18).toFloat()
            setStroke(dp(1), Color.rgb(27, 49, 50))
        }
    }

    private fun text(
        parent: LinearLayout, value: String, size: Float, color: Int,
        bold: Boolean, top: Int, gravity: Int = Gravity.START
    ): TextView {
        val v = TextView(this).apply {
            text = value
            textSize = size
            setTextColor(color)
            if (bold) setTypeface(typeface, android.graphics.Typeface.BOLD)
            this.gravity = gravity
        }
        parent.addView(v, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(top) })
        return v
    }

    private fun matchWrap() = LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(8) }
    private fun dp(value: Int) = (value * resources.displayMetrics.density).toInt()
    private fun format(value: Float, digits: Int) = String.format(Locale.US, "%." + digits + "f", value)


    private inner class BatteryLogoView(context: Context) : View(context) {
        private val glow = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.rgb(0, 235, 170)
            style = Paint.Style.STROKE
            strokeWidth = dp(5).toFloat()
            setShadowLayer(dp(18).toFloat(), 0f, 0f, Color.rgb(0, 235, 170))
        }
        private val body = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.rgb(0, 235, 170)
            style = Paint.Style.STROKE
            strokeWidth = dp(5).toFloat()
        }
        private val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.rgb(0, 235, 170)
            style = Paint.Style.FILL
        }
        init { setLayerType(View.LAYER_TYPE_SOFTWARE, null) }
        override fun onDraw(canvas: Canvas) {
            super.onDraw(canvas)
            val cx = width / 2f
            val cy = height / 2f
            val w = dp(104).toFloat()
            val h = dp(142).toFloat()
            val left = cx - w / 2f
            val top = cy - h / 2f
            val rect = android.graphics.RectF(left, top, left + w, top + h)
            canvas.drawRoundRect(rect, dp(19).toFloat(), dp(19).toFloat(), glow)
            canvas.drawRoundRect(rect, dp(19).toFloat(), dp(19).toFloat(), body)
            canvas.drawRoundRect(cx - dp(17), top - dp(11).toFloat(),
                cx + dp(17), top + dp(2).toFloat(), dp(5).toFloat(), dp(5).toFloat(), fill)
            val bolt = Path().apply {
                moveTo(cx + dp(8), cy - dp(42))
                lineTo(cx - dp(15), cy + dp(5))
                lineTo(cx + dp(1), cy + dp(5))
                lineTo(cx - dp(8), cy + dp(43))
                lineTo(cx + dp(20), cy - dp(10))
                lineTo(cx + dp(4), cy - dp(10))
                close()
            }
            canvas.drawPath(bolt, fill)
        }
    }

    private inner class HistoryView(context: Context) : View(context) {
        private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = green
            strokeWidth = dp(2).toFloat()
            style = Paint.Style.STROKE
        }
        private val grid = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.rgb(35, 54, 57)
            strokeWidth = dp(1).toFloat()
        }
        private var values: List<Float> = emptyList()

        fun setSamples(data: List<Float>) {
            values = data
            invalidate()
        }

        override fun onDraw(canvas: Canvas) {
            super.onDraw(canvas)
            val left = dp(8).toFloat()
            val right = width - dp(8).toFloat()
            val mid = height / 2f
            for (i in 0..4) {
                val y = height * i / 4f
                canvas.drawLine(left, y, right, y, grid)
            }
            if (values.size < 2) return
            val maxAbs = values.maxOf { kotlin.math.abs(it) }.coerceAtLeast(1f)
            val path = Path()
            values.forEachIndexed { index, value ->
                val x = left + (right - left) * index / (values.size - 1).toFloat()
                val y = mid - (value / maxAbs) * (height * 0.42f)
                if (index == 0) path.moveTo(x, y) else path.lineTo(x, y)
            }
            canvas.drawPath(path, line)
        }
    }
}
