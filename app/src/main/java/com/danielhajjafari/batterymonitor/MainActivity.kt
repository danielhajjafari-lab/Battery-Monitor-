package com.danielhajjafari.batterymonitor

import android.app.Activity
import android.os.BatteryManager
import android.os.Bundle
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
    private lateinit var tempText: TextView
    private lateinit var healthText: TextView
    private lateinit var capacityText: TextView
    private lateinit var energyText: TextView
    private lateinit var estimateText: TextView
    private lateinit var history: HistoryView
    private val samples = ArrayList<Float>()
    private val handler = Handler(Looper.getMainLooper())
    private val refreshTask = object : Runnable {
        override fun run() {
            refreshBattery()
            handler.postDelayed(this, 2000L)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.statusBarColor = bg
        window.navigationBarColor = bg
        window.decorView.systemUiVisibility = View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR.inv() and
            View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR.inv()
        batteryManager = getSystemService(Context.BATTERY_SERVICE) as BatteryManager
        buildScreen()
        refreshBattery()
    }

    override fun onResume() {
        super.onResume()
        handler.removeCallbacks(refreshTask)
        handler.post(refreshTask)
    }

    override fun onPause() {
        handler.removeCallbacks(refreshTask)
        super.onPause()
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
        powerText = metric(live, "توان", "—", "W")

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
        text(chartCard, "نمونه‌برداری زنده؛ مقادیر مطابق گزارش سیستم", 11f, muted, false, 8)

        text(root, "انرژی و تخمین‌ها", 18f, Color.WHITE, true, 22)
        val details = card()
        root.addView(details, matchWrap())
        energyText = text(details, "انرژی: ناموجود", 14f, Color.WHITE, false, 8)
        estimateText = text(details, "زمان باقی‌مانده: در حال محاسبه…", 14f, Color.WHITE, false, 8)
        text(details, "ظرفیت واقعی و چرخه شارژ فقط در صورت پشتیبانی دستگاه قابل گزارش هستند.", 11f, muted, false, 10)
        text(root, "داده‌ها مستقیماً از Android BatteryManager خوانده می‌شوند.", 11f, muted, false, 20, Gravity.CENTER)
    }

    private fun refreshBattery() {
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

        val energyNwh = batteryManager.getLongProperty(BatteryManager.BATTERY_PROPERTY_ENERGY_COUNTER)
        energyText.text = if (energyNwh > 0L)
            "انرژی باقی‌مانده: " + format(energyNwh / 1_000_000_000f, 3) + " Wh"
        else "انرژی باقی‌مانده: ناموجود"

        estimateText.text = when {
            currentMa == null || pct < 0 || kotlin.math.abs(currentMa) < 10f ->
                "زمان باقی‌مانده: داده کافی نیست"
            status == BatteryManager.BATTERY_STATUS_CHARGING ->
                "زمان تا شارژ کامل: تخمین پس از جمع‌آوری داده"
            else -> "زمان تا اتمام: تخمین پس از جمع‌آوری داده"
        }

        if (currentMa != null) {
            samples.add(currentMa)
            if (samples.size > 48) samples.removeAt(0)
            history.setSamples(samples.toList())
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
