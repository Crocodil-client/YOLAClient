package com.yola.client

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Intent
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.IBinder
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.widget.LinearLayout
import android.widget.TextView
import kotlin.math.roundToInt

class OverlayService : Service() {
    companion object {
        const val ACTION_REFRESH = "com.yola.client.REFRESH_OVERLAY"
        private const val CHANNEL_ID = "yola_overlay"
        private const val NOTIFICATION_ID = 4101
    }

    private lateinit var wm: WindowManager
    private val views = mutableListOf<View>()
    private var button: TextView? = null
    private var menu: LinearLayout? = null
    private var menuVisible = false

    private val prefs by lazy { getSharedPreferences("yola_settings", MODE_PRIVATE) }
    private val purple get() = when (prefs.getString("theme", "purple")) {
        "blue" -> Color.rgb(62, 139, 255)
        "red" -> Color.rgb(242, 76, 105)
        else -> Color.rgb(155, 109, 255)
    }

    override fun onCreate() {
        super.onCreate()
        wm = getSystemService(WINDOW_SERVICE) as WindowManager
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
        val builder = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O)
            Notification.Builder(this, CHANNEL_ID) else Notification.Builder(this)
        return builder.setContentTitle("YOLA Client")
            .setContentText("Визуальный HUD активен")
            .setSmallIcon(android.R.drawable.ic_menu_view)
            .setOngoing(true)
            .build()
    }

    private fun baseParams(gravity: Int, flags: Int): WindowManager.LayoutParams =
        WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            flags,
            PixelFormat.TRANSLUCENT
        ).apply {
            this.gravity = gravity
        }

    private fun add(view: View, params: WindowManager.LayoutParams) {
        wm.addView(view, params)
        views.add(view)
    }

    private fun chip(text: String, size: Float = 13f): TextView = TextView(this).apply {
        this.text = text
        textSize = size
        setTextColor(Color.WHITE)
        gravity = Gravity.CENTER
        setPadding(dp(12), dp(8), dp(12), dp(8))
        background = GradientDrawable().apply {
            setColor(0xEE211A30.toInt())
            cornerRadius = dp(12).toFloat()
            setStroke(dp(1), purple)
        }
    }

    private fun renderOverlay() {
        removeViews()
        if (!prefs.getBoolean("service_enabled", true) && !prefs.getBoolean("service_started_once", false)) {
            // Service may be started before the activity preference write completes.
        }
        val scale = prefs.getFloat("hud_scale", 1f).coerceIn(0.6f, 1.8f)
        val margin = dp(prefs.getFloat("hud_margin", 14f).coerceIn(0f, 48f))
        val crosshair = prefs.getBoolean("crosshair", true)
        val watermark = prefs.getBoolean("watermark", true)
        val arrayList = prefs.getBoolean("arraylist", true)

        if (watermark) {
            val mark = chip("YOLA CLIENT", 12f * scale)
            add(mark, baseParams(Gravity.TOP or Gravity.START, WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE).apply {
                x = margin
                y = margin
            })
        }
        if (arrayList) {
            val modules = buildList {
                if (crosshair) add("Crosshair")
                add("Watermark")
                add("ArrayList")
            }.joinToString("\\n")
            val list = chip(modules, 11f * scale)
            add(list, baseParams(Gravity.TOP or Gravity.END, WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE).apply {
                x = margin
                y = margin
            })
        }
        if (crosshair) {
            val aim = chip("+", 28f * scale)
            add(aim, baseParams(Gravity.CENTER, WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE))
        }
        createFloatingButton(margin)
        if (menuVisible) showMenu()
    }

    private fun createFloatingButton(margin: Int) {
        val b = chip("Y", 19f).apply {
            setPadding(dp(15), dp(10), dp(15), dp(10))
            background = GradientDrawable().apply {
                setColor(purple)
                cornerRadius = dp(28).toFloat()
            }
        }
        button = b
        val params = baseParams(Gravity.TOP or Gravity.END, WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE).apply {
            x = margin
            y = dp(180f)
        }
        var startX = 0
        var startY = 0
        var downRawX = 0f
        var downRawY = 0f
        b.setOnTouchListener { _, event ->
            when (event.action) {
                MotionEvent.ACTION_DOWN -> {
                    startX = params.x
                    startY = params.y
                    downRawX = event.rawX
                    downRawY = event.rawY
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    params.x = startX - (event.rawX - downRawX).roundToInt()
                    params.y = startY + (event.rawY - downRawY).roundToInt()
                    wm.updateViewLayout(b, params)
                    true
                }
                MotionEvent.ACTION_UP -> {
                    val dx = kotlin.math.abs(event.rawX - downRawX)
                    val dy = kotlin.math.abs(event.rawY - downRawY)
                    if (dx < dp(8) && dy < dp(8)) {
                        menuVisible = !menuVisible
                        if (menuVisible) showMenu() else hideMenu()
                    }
                    true
                }
                else -> true
            }
        }
        add(b, params)
    }

    private fun showMenu() {
        if (menu != null) return
        val panel = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(14), dp(12), dp(14), dp(12))
            background = GradientDrawable().apply {
                setColor(0xF21A1425.toInt())
                cornerRadius = dp(18).toFloat()
                setStroke(dp(1), purple)
            }
        }
        panel.addView(chip("YOLA CLIENT  •  CLICKGUI", 13f))
        addMenuToggle(panel, "Crosshair", "crosshair")
        addMenuToggle(panel, "Watermark", "watermark")
        addMenuToggle(panel, "ArrayList", "arraylist")
        val close = chip("CLOSE", 12f)
        close.setOnClickListener { menuVisible = false; hideMenu() }
        panel.addView(close, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(8) })
        menu = panel
        add(panel, baseParams(Gravity.CENTER, WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE))
    }

    private fun addMenuToggle(panel: LinearLayout, label: String, key: String) {
        val row = TextView(this).apply {
            textSize = 14f
            setTextColor(Color.WHITE)
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(12), dp(12), dp(12), dp(12))
            setOnClickListener {
                val next = !prefs.getBoolean(key, true)
                prefs.edit().putBoolean(key, next).apply()
                renderOverlay()
                menuVisible = true
            }
        }
        fun updateLabel() { row.text = "$label: " + if (prefs.getBoolean(key, true)) "ON" else "OFF" }
        updateLabel()
        panel.addView(row, LinearLayout.LayoutParams(-1, -2))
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
        button = null
    }

    private fun dp(value: Float): Int = (value * resources.displayMetrics.density).roundToInt()
    private fun dp(value: Int): Int = dp(value.toFloat())

    override fun onDestroy() {
        removeViews()
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null
}
