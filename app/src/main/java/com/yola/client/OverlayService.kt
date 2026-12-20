package com.yola.client

import android.app.ActivityManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.drawable.GradientDrawable
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.os.BatteryManager
import android.os.IBinder
import android.os.SystemClock
import android.os.StatFs
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.widget.Chronometer
import android.widget.LinearLayout
import android.widget.TextClock
import android.widget.TextView
import kotlin.math.abs
import kotlin.math.roundToInt

class OverlayService : Service(), SensorEventListener {
    companion object {
        const val ACTION_REFRESH = "com.yola.client.REFRESH_OVERLAY"
        private const val CHANNEL_ID = "yola_overlay"
        private const val NOTIFICATION_ID = 4101
        private const val PREFS = "yola_settings"
    }

    private lateinit var wm: WindowManager
    private lateinit var sensorManager: SensorManager
    private val views = mutableListOf<View>()
    private var menu: LinearLayout? = null
    private var menuVisible = false
    private var compassView: TextView? = null
    private var batteryView: TextView? = null
    private var batteryReceiverRegistered = false
    private var stopwatchBaseElapsedRealtime = 0L
    private val batteryReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            updateBatteryWidget(intent)
        }
    }
    private val rotationMatrix = FloatArray(9)
    private val orientation = FloatArray(3)
    private val prefs by lazy { getSharedPreferences(PREFS, MODE_PRIVATE) }

    private val accent: Int
        get() = when (prefs.getString("theme", "purple")) {
            "blue" -> Color.rgb(68, 145, 255)
            "red" -> Color.rgb(242, 76, 105)
            "green" -> Color.rgb(70, 205, 145)
            "amber" -> Color.rgb(255, 181, 71)
            else -> Color.rgb(155, 109, 255)
        }

    override fun onCreate() {
        super.onCreate()
        stopwatchBaseElapsedRealtime = SystemClock.elapsedRealtime()
        wm = getSystemService(WINDOW_SERVICE) as WindowManager
        sensorManager = getSystemService(SENSOR_SERVICE) as SensorManager
        createNotificationChannel()
        startForeground(NOTIFICATION_ID, buildNotification())
        renderOverlay()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_REFRESH) renderOverlay()
        return START_STICKY
    }

    private fun createNotificationChannel() {
        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.O) {
            val channel = NotificationChannel(CHANNEL_ID, "YOLA overlay", NotificationManager.IMPORTANCE_LOW)
            getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
        }
    }

    private fun buildNotification(): Notification {
        val builder = if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.O) {
            Notification.Builder(this, CHANNEL_ID)
        } else {
            Notification.Builder(this)
        }
        return builder.setContentTitle("YOLA Client")
            .setContentText("Визуальный HUD активен")
            .setSmallIcon(android.R.drawable.ic_menu_view)
            .setOngoing(true)
            .build()
    }

    private fun windowParams(gravity: Int, flags: Int): WindowManager.LayoutParams =
        WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            flags,
            PixelFormat.TRANSLUCENT
        ).apply { this.gravity = gravity }

    private fun add(view: View, layout: WindowManager.LayoutParams) {
        wm.addView(view, layout)
        views.add(view)
    }

    private fun enabled(key: String, default: Boolean = false) = prefs.getBoolean(key, default)

    private fun panelText(text: String, size: Float = 12f): TextView = TextView(this).apply {
        this.text = text
        textSize = size
        setTextColor(Color.WHITE)
        gravity = Gravity.CENTER
        setPadding(dp(10), dp(7), dp(10), dp(7))
        background = if (enabled("hud_panels", true)) {
            GradientDrawable().apply {
                val alpha = (prefs.getFloat("hud_opacity", .92f).coerceIn(.25f, 1f) * 255).toInt()
                setColor((alpha shl 24) or 0x001B1627)
                cornerRadius = dp(prefs.getFloat("panel_radius", 12f).coerceIn(4f, 26f)).toFloat()
                setStroke(dp(1), accent)
            }
        } else null
    }

    private fun plainHudText(text: String, size: Float = 13f): TextView = TextView(this).apply {
        this.text = text
        textSize = size
        setTextColor(Color.WHITE)
        setShadowLayer(dp(3).toFloat(), 0f, 1f, Color.BLACK)
        setPadding(dp(4), dp(3), dp(4), dp(3))
    }

    private fun addHudWidget(key: String, view: View, gravity: Int, defaultX: Int, defaultY: Int, editMode: Boolean) {
        val flags = WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
            if (editMode) 0 else WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
        val layout = windowParams(gravity, flags).apply {
            x = prefs.getInt("pos_" + key + "_x", defaultX)
            y = prefs.getInt("pos_" + key + "_y", defaultY)
        }

        if (editMode) {
            view.background = GradientDrawable().apply {
                setColor(0x332F2541)
                cornerRadius = dp(7).toFloat()
                setStroke(dp(1), accent)
            }
            var initialX = 0
            var initialY = 0
            var downX = 0f
            var downY = 0f
            val invertX = gravity and Gravity.RIGHT == Gravity.RIGHT
            val invertY = gravity and Gravity.BOTTOM == Gravity.BOTTOM
            view.setOnTouchListener { _, event ->
                when (event.action) {
                    MotionEvent.ACTION_DOWN -> {
                        initialX = layout.x
                        initialY = layout.y
                        downX = event.rawX
                        downY = event.rawY
                        true
                    }
                    MotionEvent.ACTION_MOVE -> {
                        val dx = (event.rawX - downX).roundToInt()
                        val dy = (event.rawY - downY).roundToInt()
                        layout.x = initialX + if (invertX) -dx else dx
                        layout.y = initialY + if (invertY) -dy else dy
                        try { wm.updateViewLayout(view, layout) } catch (_: Exception) {}
                        true
                    }
                    MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                        prefs.edit().putInt("pos_" + key + "_x", layout.x)
                            .putInt("pos_" + key + "_y", layout.y).apply()
                        true
                    }
                    else -> true
                }
            }
        }
        add(view, layout)
    }

    private fun updateBatteryWidget(intent: Intent?) {
        val level = intent?.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) ?: -1
        val total = intent?.getIntExtra(BatteryManager.EXTRA_SCALE, -1) ?: -1
        val percent = if (level >= 0 && total > 0) level * 100 / total else null
        val tempTenths = intent?.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, -1) ?: -1
        val temperature = if (tempTenths >= 0) "  " + (tempTenths / 10f) + "°C" else ""
        batteryView?.text = if (percent != null) "BATTERY  " + percent + "%" + temperature else "BATTERY  —"
    }

    private fun registerBatteryUpdates() {
        val filter = IntentFilter(Intent.ACTION_BATTERY_CHANGED)
        updateBatteryWidget(registerReceiver(null, filter))
        registerReceiver(batteryReceiver, filter)
        batteryReceiverRegistered = true
    }

    private fun unregisterBatteryUpdates() {
        if (batteryReceiverRegistered) {
            try { unregisterReceiver(batteryReceiver) } catch (_: Exception) {}
            batteryReceiverRegistered = false
        }
        batteryView = null
    }

    private fun renderOverlay() {
        sensorManager.unregisterListener(this)
        compassView = null
        unregisterBatteryUpdates()
        removeViews()

        val scale = prefs.getFloat("hud_scale", 1f).coerceIn(.6f, 1.8f)
        val margin = dp(prefs.getFloat("hud_margin", 14f).coerceIn(0f, 48f))
        val editMode = enabled("hud_edit_mode")

        if (enabled("watermark", true)) {
            val mark = panelText(prefs.getString("custom_label", "YOLA CLIENT") ?: "YOLA CLIENT", 12f * scale)
            addHudWidget("watermark", mark, Gravity.TOP or Gravity.START, margin, margin, editMode)
        }

        if (enabled("clock")) {
            val clock = TextClock(this).apply {
                format24Hour = "HH:mm:ss"
                format12Hour = "h:mm:ss a"
                textSize = 14f * scale
                setTextColor(Color.WHITE)
                setShadowLayer(dp(3).toFloat(), 0f, 1f, Color.BLACK)
                setPadding(dp(5), dp(4), dp(5), dp(4))
            }
            addHudWidget("clock", clock, Gravity.TOP or Gravity.START, margin, margin + dp(38f * scale), editMode)
        }

        if (enabled("date")) {
            val date = TextClock(this).apply {
                format24Hour = "EEE, dd MMM"
                format12Hour = "EEE, dd MMM"
                textSize = 11f * scale
                setTextColor(0xFFE4DDF0.toInt())
                setPadding(dp(5), dp(4), dp(5), dp(4))
            }
            addHudWidget("date", date, Gravity.TOP or Gravity.START, margin, margin + dp(67f * scale), editMode)
        }

        if (enabled("battery")) {
            val battery = panelText("BATTERY  —", 11f * scale)
            batteryView = battery
            addHudWidget("battery", battery, Gravity.TOP or Gravity.START, margin, margin + dp(96f * scale), editMode)
            registerBatteryUpdates()
        }

        if (enabled("compass")) {
            val compass = panelText("COMPASS  N", 11f * scale)
            compassView = compass
            addHudWidget("compass", compass, Gravity.TOP or Gravity.START, margin, margin + dp(126f * scale), editMode)
            sensorManager.getDefaultSensor(Sensor.TYPE_ROTATION_VECTOR)?.let {
                sensorManager.registerListener(this, it, SensorManager.SENSOR_DELAY_UI)
            }
        }

        if (enabled("device_info")) {
            val activityManager = getSystemService(ACTIVITY_SERVICE) as ActivityManager
            val memory = ActivityManager.MemoryInfo()
            activityManager.getMemoryInfo(memory)
            val ramFree = memory.availMem / (1024L * 1024L)
            val ramTotal = memory.totalMem / (1024L * 1024L)
            val stat = StatFs(filesDir.absolutePath)
            val storageFree = stat.availableBytes / (1024L * 1024L * 1024L)
            val storageTotal = stat.totalBytes / (1024L * 1024L * 1024L)
            val info = panelText("RAM FREE  " + ramFree + "/" + ramTotal + " MB\nSTORAGE FREE  " + storageFree + "/" + storageTotal + " GB", 10f * scale)
            info.gravity = Gravity.START
            addHudWidget("device_info", info, Gravity.TOP or Gravity.START, margin, margin + dp(158f * scale), editMode)
        }

        if (enabled("stopwatch")) {
            val timer = Chronometer(this).apply {
                textSize = 13f * scale
                setTextColor(Color.WHITE)
                setPadding(dp(7), dp(5), dp(7), dp(5))
                base = stopwatchBaseElapsedRealtime
                start()
            }
            addHudWidget("stopwatch", timer, Gravity.TOP or Gravity.START, margin, margin + dp(206f * scale), editMode)
        }

        if (enabled("arraylist", true)) {
            val labels = buildList {
                if (enabled("crosshair", true)) add("Crosshair")
                if (enabled("watermark", true)) add("Watermark")
                if (enabled("clock")) add("Clock")
                if (enabled("date")) add("Date")
                if (enabled("battery")) add("Battery")
                if (enabled("compass")) add("Compass")
                if (enabled("device_info")) add("Device Info")
                if (enabled("stopwatch")) add("Stopwatch")
                if (enabled("arraylist", true)) add("ArrayList")
            }
            val list = panelText(labels.joinToString("\n"), 11f * scale)
            list.gravity = Gravity.END
            addHudWidget("arraylist", list, Gravity.TOP or Gravity.END, margin, margin, editMode)
        }

        if (enabled("crosshair", true)) {
            val crosshair = plainHudText(
                when (prefs.getString("crosshair_style", "plus")) {
                    "dot" -> "•"
                    "x" -> "×"
                    "circle" -> "⊙"
                    "square" -> "□"
                    "diamond" -> "◇"
                    else -> "+"
                },
                prefs.getFloat("crosshair_size", 1f).coerceIn(.5f, 2f) * 30f
            ).apply {
                setTextColor(when (prefs.getString("crosshair_color", "accent")) {
                    "white" -> Color.WHITE
                    "cyan" -> Color.CYAN
                    "lime" -> Color.GREEN
                    "pink" -> Color.MAGENTA
                    "gold" -> Color.rgb(255, 198, 65)
                    else -> accent
                })
                if (enabled("crosshair_glow", true)) setShadowLayer(dp(9).toFloat(), 0f, 0f, currentTextColor)
                gravity = Gravity.CENTER
            }
            addHudWidget("crosshair", crosshair, Gravity.CENTER, 0, 0, editMode)
        }

        if (enabled("show_floating_button", true)) createFloatingButton(margin)
        if (menuVisible) showMenu()
    }

    private fun createFloatingButton(margin: Int) {
        val button = panelText("Y", 19f).apply {
            setTextColor(Color.WHITE)
            setPadding(dp(15), dp(10), dp(15), dp(10))
            background = GradientDrawable().apply {
                setColor(accent)
                cornerRadius = dp(28).toFloat()
            }
            elevation = dp(8).toFloat()
        }
        val layout = windowParams(Gravity.TOP or Gravity.END, WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE).apply {
            x = prefs.getInt("button_x", margin)
            y = prefs.getInt("button_y", dp(180f))
        }
        var startX = 0
        var startY = 0
        var downX = 0f
        var downY = 0f
        button.setOnTouchListener { _, event ->
            when (event.action) {
                MotionEvent.ACTION_DOWN -> {
                    startX = layout.x
                    startY = layout.y
                    downX = event.rawX
                    downY = event.rawY
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    layout.x = (startX - (event.rawX - downX)).roundToInt()
                    layout.y = (startY + (event.rawY - downY)).roundToInt()
                    try { wm.updateViewLayout(button, layout) } catch (_: Exception) {}
                    true
                }
                MotionEvent.ACTION_UP -> {
                    val dx = abs(event.rawX - downX)
                    val dy = abs(event.rawY - downY)
                    prefs.edit().putInt("button_x", layout.x).putInt("button_y", layout.y).apply()
                    if (dx < dp(8) && dy < dp(8)) {
                        menuVisible = !menuVisible
                        if (menuVisible) showMenu() else hideMenu()
                    }
                    true
                }
                else -> true
            }
        }
        add(button, layout)
    }

    private fun showMenu() {
        if (menu != null) return
        val panel = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(14), dp(12), dp(14), dp(12))
            background = GradientDrawable().apply {
                setColor(0xF51A1425.toInt())
                cornerRadius = dp(18).toFloat()
                setStroke(dp(1), accent)
            }
        }
        panel.addView(panelText("YOLA CLIENT  •  CLICKGUI", 13f))
        panel.addView(menuSubtitle("VISUAL"))
        addMenuToggle(panel, "Crosshair", "crosshair", true)
        addMenuToggle(panel, "Watermark", "watermark", true)
        addMenuToggle(panel, "ArrayList", "arraylist", true)
        panel.addView(menuSubtitle("DEVICE"))
        addMenuToggle(panel, "Clock", "clock")
        addMenuToggle(panel, "Date", "date")
        addMenuToggle(panel, "Battery", "battery")
        addMenuToggle(panel, "Compass", "compass")
        addMenuToggle(panel, "Device Info", "device_info")
        addMenuToggle(panel, "Stopwatch", "stopwatch")
        val close = panelText("CLOSE", 12f)
        close.setOnClickListener {
            menuVisible = false
            hideMenu()
        }
        panel.addView(close, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(8) })
        menu = panel
        add(panel, windowParams(Gravity.CENTER, WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE))
    }

    private fun menuSubtitle(text: String): TextView = TextView(this).apply {
        this.text = text
        textSize = 10f
        setTextColor(0xFFB8A8D6.toInt())
        setPadding(dp(5), dp(9), dp(5), dp(3))
    }

    private fun addMenuToggle(panel: LinearLayout, label: String, key: String, default: Boolean = false) {
        val row = TextView(this).apply {
            textSize = 13f
            setTextColor(Color.WHITE)
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(10), dp(9), dp(10), dp(9))
            background = GradientDrawable().apply {
                setColor(0x332F2541)
                cornerRadius = dp(8).toFloat()
            }
            setOnClickListener {
                prefs.edit().putBoolean(key, !enabled(key, default)).apply()
                renderOverlay()
                menuVisible = true
            }
        }
        row.text = label + "    " + if (enabled(key, default)) "● ON" else "○ OFF"
        panel.addView(row, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(3) })
    }

    private fun hideMenu() {
        menu?.let {
            try { wm.removeView(it) } catch (_: Exception) {}
            views.remove(it)
        }
        menu = null
    }

    private fun removeViews() {
        unregisterBatteryUpdates()
        views.toList().forEach { view ->
            try { wm.removeView(view) } catch (_: Exception) {}
        }
        views.clear()
        menu = null
    }

    private fun dp(value: Float): Int = (value * resources.displayMetrics.density).roundToInt()
    private fun dp(value: Int): Int = dp(value.toFloat())

    override fun onSensorChanged(event: SensorEvent?) {
        if (event?.sensor?.type != Sensor.TYPE_ROTATION_VECTOR) return
        SensorManager.getRotationMatrixFromVector(rotationMatrix, event.values)
        SensorManager.getOrientation(rotationMatrix, orientation)
        val degrees = ((Math.toDegrees(orientation[0].toDouble()).toInt() + 360) % 360)
        val direction = when (((degrees + 22) / 45) % 8) {
            0 -> "N"
            1 -> "NE"
            2 -> "E"
            3 -> "SE"
            4 -> "S"
            5 -> "SW"
            6 -> "W"
            else -> "NW"
        }
        compassView?.text = "COMPASS  " + direction + "  " + degrees + "°"
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit

    override fun onDestroy() {
        sensorManager.unregisterListener(this)
        compassView = null
        removeViews()
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null
}