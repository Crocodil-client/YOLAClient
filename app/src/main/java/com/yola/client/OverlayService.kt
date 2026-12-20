package com.yola.client

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Intent
import android.content.IntentFilter
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.drawable.GradientDrawable
import android.os.BatteryManager
import android.os.Build
import android.os.IBinder
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.view.Surface
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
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
    private val views = mutableListOf<View>()
    private var menu: LinearLayout? = null
    private var menuVisible = false
    private val prefs by lazy { getSharedPreferences(PREFS, MODE_PRIVATE) }
    private lateinit var sensorManager: SensorManager
    private var compassView: TextView? = null
    private val rotationMatrix = FloatArray(9)
    private val orientation = FloatArray(3)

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
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(CHANNEL_ID, "YOLA overlay", NotificationManager.IMPORTANCE_LOW)
            getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
        }
    }

    private fun buildNotification(): Notification {
        val builder = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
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

    private fun params(gravity: Int, flags: Int): WindowManager.LayoutParams =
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

    private fun panelText(text: String, size: Float = 12f): TextView = TextView(this).apply {
        this.text = text
        textSize = size
        setTextColor(Color.WHITE)
        gravity = Gravity.CENTER
        setPadding(dp(11), dp(7), dp(11), dp(7))
        background = GradientDrawable().apply {
            val alpha = (prefs.getFloat("hud_opacity", .92f).coerceIn(.25f, 1f) * 255).toInt()
            setColor((alpha shl 24) or 0x001B1627)
            cornerRadius = dp(prefs.getFloat("panel_radius", 12f).coerceIn(4f, 26f)).toFloat()
            if (prefs.getBoolean("hud_panels", true)) setStroke(dp(1), accent)
        }
    }

    private fun hudText(text: String, size: Float = 13f): TextView = TextView(this).apply {
        this.text = text
        textSize = size
        setTextColor(Color.WHITE)
        setShadowLayer(dp(3).toFloat(), 0f, 1f, Color.BLACK)
        setPadding(dp(3), dp(2), dp(3), dp(2))
    }

    private fun enabled(key: String, default: Boolean = true) = prefs.getBoolean(key, default)

    private fun renderOverlay() {
        if (::sensorManager.isInitialized) sensorManager.unregisterListener(this)
        compassView = null
        removeViews()
        val scale = prefs.getFloat("hud_scale", 1f).coerceIn(0.6f, 1.8f)
        val margin = dp(prefs.getFloat("hud_margin", 14f).coerceIn(0f, 48f))
        val flags = WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
            WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE

        if (enabled("watermark")) {
            val mark = panelText(prefs.getString("custom_label", "YOLA CLIENT") ?: "YOLA CLIENT", 12f * scale)
            add(mark, params(Gravity.TOP or Gravity.START, flags).apply {
                x = margin
                y = margin
            })
        }

        if (enabled("clock", false)) {
            val clock = TextClock(this).apply {
                format24Hour = "HH:mm:ss"
                format12Hour = "h:mm:ss a"
                textSize = 14f * scale
                setTextColor(Color.WHITE)
                setShadowLayer(dp(3).toFloat(), 0f, 1f, Color.BLACK)
                setPadding(dp(4), dp(3), dp(4), dp(3))
            }
            add(clock, params(Gravity.TOP or Gravity.START, flags).apply {
                x = margin
                y = margin + dp(38f * scale)
            })
        }

        if (enabled("compass", false)) {
            val compass = panelText("COMPASS  N", 11f * scale)
            compassView = compass
            add(compass, params(Gravity.TOP or Gravity.START, flags).apply {
                x = margin
                y = margin + dp(if (enabled("clock", false) && enabled("battery", false)) 102f * scale else if (enabled("clock", false) || enabled("battery", false)) 70f * scale else 38f * scale)
            })
            sensorManager.getDefaultSensor(Sensor.TYPE_ROTATION_VECTOR)?.let {
                sensorManager.registerListener(this, it, SensorManager.SENSOR_DELAY_UI)
            }
        }

        if (enabled("battery", false)) {
            val batteryIntent = registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
            val level = batteryIntent?.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) ?: -1
            val total = batteryIntent?.getIntExtra(BatteryManager.EXTRA_SCALE, -1) ?: -1
            val percent = if (level >= 0 && total > 0) (level * 100 / total) else null
            val battery = panelText(if (percent != null) "BATTERY  $percent%" else "BATTERY  —", 11f * scale)
            add(battery, params(Gravity.TOP or Gravity.START, flags).apply {
                x = margin
                y = margin + dp(if (enabled("clock", false)) 70f * scale else 38f * scale)
            })
        }

        if (enabled("arraylist")) {
            val labels = buildList {
                if (enabled("crosshair")) add("Crosshair")
                if (enabled("watermark")) add("Watermark")
                if (enabled("clock", false)) add("Clock")
                if (enabled("battery", false)) add("Battery")
                if (enabled("compass", false)) add("Compass")
                if (enabled("arraylist")) add("ArrayList")
            }
            val list = panelText(labels.joinToString(separator = "\n"), 11f * scale)
            list.gravity = Gravity.END
            add(list, params(Gravity.TOP or Gravity.END, flags).apply {
                x = margin
                y = margin
            })
        }

        if (enabled("crosshair")) {
            val crosshair = hudText(
                when (prefs.getString("crosshair_style", "plus")) {
                    "dot" -> "•"
                    "x" -> "×"
                    "circle" -> "⊙"
                    else -> "+"
                },
                prefs.getFloat("crosshair_size", 1f) * 30f
            ).apply {
                setTextColor(when (prefs.getString("crosshair_color", "accent")) {
                    "white" -> Color.WHITE
                    "cyan" -> Color.CYAN
                    "lime" -> Color.GREEN
                    "pink" -> Color.MAGENTA
                    "gold" -> Color.rgb(255, 198, 65)
                    else -> accent
                })
                if (prefs.getBoolean("crosshair_glow", true)) setShadowLayer(dp(9).toFloat(), 0f, 0f, currentTextColor)
                gravity = Gravity.CENTER
            }
            add(crosshair, params(Gravity.CENTER, flags))
        }

        createFloatingButton(margin)
        if (menuVisible) showMenu()
    }

    private fun createFloatingButton(margin: Int) {
        val button = panelText("Y", 19f).apply {
            setPadding(dp(15), dp(10), dp(15), dp(10))
            background = GradientDrawable().apply {
                setColor(accent)
                cornerRadius = dp(28).toFloat()
            }
        }
        val layout = params(Gravity.TOP or Gravity.END, WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE).apply {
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
                    wm.updateViewLayout(button, layout)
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
            setPadding(dp(15), dp(13), dp(15), dp(13))
            background = GradientDrawable().apply {
                setColor(0xF51A1425.toInt())
                cornerRadius = dp(18).toFloat()
                setStroke(dp(1), accent)
            }
        }
        panel.addView(panelText("YOLA CLIENT  •  CLICKGUI", 13f))
        panel.addView(menuSubtitle("VISUAL MODULES"))
        addMenuToggle(panel, "Crosshair", "crosshair")
        addMenuToggle(panel, "Watermark", "watermark")
        addMenuToggle(panel, "ArrayList", "arraylist")
        addMenuToggle(panel, "Clock", "clock", false)
        addMenuToggle(panel, "Battery", "battery", false)
        addMenuToggle(panel, "Compass", "compass", false)
        val close = panelText("CLOSE", 12f)
        close.setOnClickListener {
            menuVisible = false
            hideMenu()
        }
        panel.addView(close, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(8) })
        menu = panel
        add(panel, params(Gravity.CENTER, WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE))
    }

    private fun menuSubtitle(text: String): TextView = TextView(this).apply {
        this.text = text
        textSize = 10f
        setTextColor(0xFFB8A8D6.toInt())
        setPadding(dp(5), dp(10), dp(5), dp(4))
    }

    private fun addMenuToggle(panel: LinearLayout, label: String, key: String, default: Boolean = true) {
        val row = TextView(this).apply {
            textSize = 14f
            setTextColor(Color.WHITE)
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(10), dp(10), dp(10), dp(10))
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
        row.text = "$label    " + if (enabled(key, default)) "● ON" else "○ OFF"
        panel.addView(row, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(4) })
    }

    private fun hideMenu() {
        menu?.let {
            try { wm.removeView(it) } catch (_: Exception) {}
            views.remove(it)
        }
        menu = null
    }

    private fun removeViews() {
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
            0 -> "N"; 1 -> "NE"; 2 -> "E"; 3 -> "SE"
            4 -> "S"; 5 -> "SW"; 6 -> "W"; else -> "NW"
        }
        compassView?.text = "COMPASS  $direction  $degrees°"
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit

    override fun onDestroy() {
        if (::sensorManager.isInitialized) sensorManager.unregisterListener(this)
        compassView = null
        removeViews()
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null
}
