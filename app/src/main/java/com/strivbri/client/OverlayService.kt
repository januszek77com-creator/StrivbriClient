package com.strivbri.client

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.view.Choreographer
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.os.SystemClock
import android.widget.ScrollView
import android.widget.LinearLayout
import android.widget.Switch
import android.widget.TextView

class OverlayService : Service() {
    private lateinit var wm: WindowManager
    private val handler = Handler(Looper.getMainLooper())

    private lateinit var bubble: TextView
    private lateinit var menu: ScrollView
    private lateinit var extrasView: TextView
    private lateinit var canvasView: ExtraCanvas
    private lateinit var extras: List<Extra>
    private val stats = Stats()
    private val prefs by lazy { getSharedPreferences("modules", MODE_PRIVATE) }
    private lateinit var hud: TextView
    private lateinit var keysView: TextView
    private lateinit var tabView: TextView
    private lateinit var watcher: View
    private var menuOpen = false
    private var built = false
    private lateinit var botBubble: TextView
    private lateinit var botPanel: BotPanel

    private var frames = 0
    private var fps = 0
    private var lastFpsT = 0L
    private val clicks = ArrayDeque<Long>()

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    override fun onBind(i: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        startAsForeground()
        if (!built) { build(); built = true }
        return START_STICKY
    }

    private fun startAsForeground() {
        val nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel("strivbri", "Strivbri Client", NotificationManager.IMPORTANCE_LOW))
        val n = Notification.Builder(this, "strivbri")
            .setContentTitle("Strivbri Client działa")
            .setSmallIcon(android.R.drawable.ic_menu_manage)
            .build()
        if (Build.VERSION.SDK_INT >= 34) startForeground(1, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
        else startForeground(1, n)
    }

    private fun params(x: Int, y: Int, w: Int = -2, h: Int = -2, extra: Int = 0) =
        WindowManager.LayoutParams(
            w, h, WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or extra, PixelFormat.TRANSLUCENT
        ).apply { gravity = Gravity.TOP or Gravity.START; this.x = x; this.y = y }

    private fun panelBg(alpha: Int = 0xB0) = GradientDrawable().apply {
        setColor(Color.argb(alpha, 20, 16, 31)); cornerRadius = dp(10).toFloat()
    }

    private fun build() {
        wm = getSystemService(WINDOW_SERVICE) as WindowManager
        val notTouch = WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE

        extras = buildExtras(this, stats)
        for (e in extras) if (prefs.getBoolean(e.name, false)) { e.on = true; e.since = SystemClock.elapsedRealtime() }

        // --- Nakładki wizualne (alpha 0.8, żeby Android 12+ przepuszczał dotyk) ---
        canvasView = ExtraCanvas(this, extras)
        wm.addView(canvasView, params(0, 0, -1, -1,
            notTouch or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS
        ).apply { alpha = 0.8f })

        // --- Tekstowe moduły dodatkowe ---
        extrasView = TextView(this).apply {
            setTextColor(Color.WHITE); textSize = 11f
            setPadding(dp(8), dp(4), dp(8), dp(4)); background = panelBg()
        }
        wm.addView(extrasView, params(dp(8), dp(8), extra = notTouch).apply { gravity = Gravity.TOP or Gravity.END })

        // --- HUD: FPS / CPS ---
        hud = TextView(this).apply {
            setTextColor(Color.WHITE); textSize = 14f; setTypeface(Typeface.MONOSPACE, Typeface.BOLD)
            setPadding(dp(8), dp(4), dp(8), dp(4)); background = panelBg()
        }
        wm.addView(hud, params(dp(8), dp(8), extra = notTouch))

        // --- Keystrokes ---
        keysView = TextView(this).apply {
            setTextColor(Color.WHITE); textSize = 16f; setTypeface(Typeface.MONOSPACE, Typeface.BOLD)
            setPadding(dp(10), dp(6), dp(10), dp(6)); background = panelBg(); gravity = Gravity.CENTER
        }
        wm.addView(keysView, params(dp(8), dp(70), extra = notTouch))

        // --- Tablist ---
        tabView = TextView(this).apply {
            setTextColor(Color.WHITE); textSize = 13f
            setPadding(dp(10), dp(6), dp(10), dp(6)); background = panelBg()
        }
        wm.addView(tabView, params(0, dp(8), extra = notTouch).apply { gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL })

        // --- Wykrywanie kliknięć dla CPS (dotknięcia poza oknem) ---
        watcher = object : View(this) {
            override fun onTouchEvent(e: MotionEvent): Boolean {
                if (e.action == MotionEvent.ACTION_OUTSIDE) {
                    clicks.addLast(System.currentTimeMillis()); stats.clicks++
                }
                return false
            }
        }
        wm.addView(watcher, params(0, 0, 1, 1,
            WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or WindowManager.LayoutParams.FLAG_WATCH_OUTSIDE_TOUCH))

        // --- Ikona "S" ---
        bubble = TextView(this).apply {
            text = "S"; textSize = 22f; setTypeface(null, Typeface.BOLD)
            setTextColor(Color.WHITE); gravity = Gravity.CENTER
            background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(Color.parseColor("#CC6C2BD9")) }
        }
        val bp = params(dp(8), dp(200), dp(48), dp(48))
        bubble.setOnTouchListener(object : View.OnTouchListener {
            var sx = 0; var sy = 0; var tx = 0f; var ty = 0f; var moved = false
            override fun onTouch(v: View, e: MotionEvent): Boolean {
                when (e.action) {
                    MotionEvent.ACTION_DOWN -> { sx = bp.x; sy = bp.y; tx = e.rawX; ty = e.rawY; moved = false }
                    MotionEvent.ACTION_MOVE -> {
                        val dx = (e.rawX - tx).toInt(); val dy = (e.rawY - ty).toInt()
                        if (Math.abs(dx) > 10 || Math.abs(dy) > 10) moved = true
                        if (moved) { bp.x = sx + dx; bp.y = sy + dy; wm.updateViewLayout(bubble, bp) }
                    }
                    MotionEvent.ACTION_UP -> if (!moved) toggleMenu(bp)
                }
                return true
            }
        })
        wm.addView(bubble, bp)

        buildMenu()

        // --- Ikona "E": panel botów AFK ---
        botPanel = BotPanel(this, wm)
        botBubble = TextView(this).apply {
            text = "E"; textSize = 22f; setTypeface(null, Typeface.BOLD)
            setTextColor(Color.WHITE); gravity = Gravity.CENTER
            background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(Color.parseColor("#CC1F9D55")) }
            setOnClickListener { botPanel.toggle() }
        }
        wm.addView(botBubble, params(dp(8), dp(256), dp(48), dp(48)))

        Choreographer.getInstance().postFrameCallback(frameCb)
        handler.post(tick)
    }

    private fun buildMenu() {
        val list = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(14), dp(12), dp(14), dp(12)); background = panelBg(0xEE)
        }
        list.addView(TextView(this).apply {
            text = "Strivbri Client"; textSize = 18f; setTypeface(null, Typeface.BOLD)
            setTextColor(Color.parseColor("#B794F6")); setPadding(0, 0, 0, dp(8))
        })
        data class Mod(val name: String, val get: () -> Boolean, val set: (Boolean) -> Unit)
        val mods = listOf(
            Mod("CPS", { Modules.cps }, { Modules.cps = it }),
            Mod("Keystrokes", { Modules.keystrokes }, { Modules.keystrokes = it }),
            Mod("FPS", { Modules.fps }, { Modules.fps = it }),
            Mod("Tablist", { Modules.tablist }, { Modules.tablist = it }),
            Mod("Air Swing", { Modules.airSwing }, { Modules.airSwing = it; GameBridge.airSwingRequested = it }),
        )
        for (m in mods) {
            list.addView(Switch(this).apply {
                text = m.name; setTextColor(Color.WHITE); textSize = 15f
                isChecked = m.get(); setOnCheckedChangeListener { _, c -> m.set(c) }
                setPadding(0, dp(4), 0, dp(4))
            }, LinearLayout.LayoutParams(dp(190), -2))
        }
        var category = ""
        for (e in extras) {
            if (e.category != category) {
                category = e.category
                list.addView(TextView(this).apply {
                    text = category; textSize = 14f; setTypeface(null, Typeface.BOLD)
                    setTextColor(Color.parseColor("#B794F6")); setPadding(0, dp(12), 0, dp(2))
                })
            }
            list.addView(Switch(this).apply {
                text = e.name; setTextColor(Color.WHITE); textSize = 14f
                isChecked = e.on
                setOnCheckedChangeListener { _, c ->
                    e.on = c; e.since = SystemClock.elapsedRealtime()
                    prefs.edit().putBoolean(e.name, c).apply()
                }
                setPadding(0, dp(4), 0, dp(4))
            }, LinearLayout.LayoutParams(dp(230), -2))
        }
        list.addView(TextView(this).apply {
            text = "Zamknij klienta"; setTextColor(Color.parseColor("#FF6B6B")); textSize = 14f
            setPadding(0, dp(10), 0, 0); setOnClickListener { stopSelf() }
        })
        menu = ScrollView(this).apply { addView(list) }
    }

    private fun toggleMenu(bp: WindowManager.LayoutParams) {
        if (menuOpen) { wm.removeView(menu) }
        else {
            val height = (resources.displayMetrics.heightPixels * 0.8).toInt()
            wm.addView(menu, params(bp.x + dp(56), dp(8), h = height))
        }
        menuOpen = !menuOpen
    }

    private val frameCb = object : Choreographer.FrameCallback {
        override fun doFrame(t: Long) {
            frames++
            val now = t / 1_000_000
            if (lastFpsT == 0L) lastFpsT = now
            if (now - lastFpsT >= 1000) { stats.addFps(frames); fps = frames; frames = 0; lastFpsT = now }
            Choreographer.getInstance().postFrameCallback(this)
        }
    }

    private val tick = object : Runnable {
        override fun run() {
            val cutoff = System.currentTimeMillis() - 1000
            while (clicks.isNotEmpty() && clicks.first() < cutoff) clicks.removeFirst()

            stats.cps = clicks.size
            if (clicks.size > stats.maxCps) stats.maxCps = clicks.size
            val lines = extras.filter { it.on }.mapNotNull { it.text?.invoke() }.filter { it.isNotEmpty() }
            extrasView.visibility = if (lines.isEmpty()) View.GONE else View.VISIBLE
            extrasView.text = lines.joinToString("\n")
            val drawing = extras.any { it.on && it.draw != null }
            canvasView.visibility = if (drawing) View.VISIBLE else View.GONE
            if (drawing) canvasView.invalidate()

            val parts = ArrayList<String>()
            if (Modules.fps) parts.add("FPS: $fps")
            if (Modules.cps) parts.add("CPS: ${clicks.size}")
            hud.visibility = if (parts.isEmpty()) View.GONE else View.VISIBLE
            hud.text = parts.joinToString("  |  ")

            keysView.visibility = if (Modules.keystrokes) View.VISIBLE else View.GONE
            if (Modules.keystrokes) {
                val k = GameBridge.keys
                fun key(label: String, bit: Int) = if (k and bit != 0) "[$label]" else " $label "
                keysView.text = "   ${key("W", GameBridge.KEY_W)}\n${key("A", GameBridge.KEY_A)}${key("S", GameBridge.KEY_S)}${key("D", GameBridge.KEY_D)}\n${key("SPACE", GameBridge.KEY_SPACE)}"
            }

            tabView.visibility = if (Modules.tablist) View.VISIBLE else View.GONE
            if (Modules.tablist) {
                val p = GameBridge.players
                tabView.text = "Gracze (${p.size})\n" + if (p.isEmpty()) "brak danych z gry" else p.joinToString("\n")
            }
            handler.postDelayed(this, 150)
        }
    }

    override fun onDestroy() {
        handler.removeCallbacksAndMessages(null)
        Choreographer.getInstance().removeFrameCallback(frameCb)
        if (built) {
            botPanel.close()
            runCatching { wm.removeView(botBubble) }
            for (v in listOf(canvasView, extrasView, hud, keysView, tabView, watcher, bubble)) runCatching { wm.removeView(v) }
            if (menuOpen) runCatching { wm.removeView(menu) }
        }
        super.onDestroy()
    }
}
