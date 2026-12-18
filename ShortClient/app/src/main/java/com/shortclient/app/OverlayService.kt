package com.shortclient.app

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
import android.os.Looper
import android.view.HapticFeedbackConstants
import android.os.IBinder
import android.util.TypedValue
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.Switch
import android.widget.TextView
import android.widget.Toast
import org.json.JSONArray
import org.json.JSONObject

class KeyBtn(
    val id: Long, var label: String, var x: Int, var y: Int, var size: Int,
    var color: Int, var shape: Int, var tx: Float = -1f, var ty: Float = -1f,
)

class OverlayService : Service() {
    private lateinit var wm: WindowManager
    private lateinit var bubble: TextView
    private lateinit var bp: WindowManager.LayoutParams
    private val btns = mutableListOf<KeyBtn>()
    private val views = HashMap<Long, TextView>()
    private val lps = HashMap<Long, WindowManager.LayoutParams>()
    private var edit = true
    private var menu: View? = null
    private var panel: View? = null
    private var picker: View? = null
    private var built = false
    private val handler = Handler(Looper.getMainLooper())
    private val prefs by lazy { getSharedPreferences("short", MODE_PRIVATE) }

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()
    private fun toast(t: String) = Toast.makeText(this, t, Toast.LENGTH_SHORT).show()
    override fun onBind(i: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel("short", "Short Client", NotificationManager.IMPORTANCE_LOW))
        val n = Notification.Builder(this, "short").setContentTitle("Short Client działa")
            .setSmallIcon(android.R.drawable.ic_menu_manage).build()
        if (Build.VERSION.SDK_INT >= 34) startForeground(1, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
        else startForeground(1, n)
        if (!built) { build(); built = true }
        return START_STICKY
    }

    private fun lp(x: Int, y: Int, w: Int = -2, h: Int = -2, extra: Int = 0) =
        WindowManager.LayoutParams(
            w, h, WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or extra, PixelFormat.TRANSLUCENT
        ).apply { gravity = Gravity.TOP or Gravity.START; this.x = x; this.y = y }

    private fun panelBg() = GradientDrawable().apply {
        setColor(Color.argb(0xEE, 20, 16, 31)); cornerRadius = dp(10).toFloat()
    }

    // ---------- zapis ----------
    private fun save() {
        val a = JSONArray()
        for (k in btns) a.put(JSONObject().put("id", k.id).put("l", k.label).put("x", k.x).put("y", k.y)
            .put("s", k.size).put("c", k.color).put("sh", k.shape)
            .put("tx", k.tx.toDouble()).put("ty", k.ty.toDouble()))
        prefs.edit().putString("btns", a.toString()).apply()
    }

    private fun load() {
        val s = prefs.getString("btns", null) ?: return
        runCatching {
            val a = JSONArray(s)
            for (i in 0 until a.length()) {
                val o = a.getJSONObject(i)
                btns.add(KeyBtn(o.getLong("id"), o.getString("l"), o.getInt("x"), o.getInt("y"), o.getInt("s"),
                    o.getInt("c"), o.getInt("sh"), o.getDouble("tx").toFloat(), o.getDouble("ty").toFloat()))
            }
        }
    }

    // ---------- budowa ----------
    private fun build() {
        wm = getSystemService(WINDOW_SERVICE) as WindowManager
        load()
        if (rootOn()) Thread { RootKeys.start(this) }.start()
        for (k in btns) addSquare(k)

        bubble = TextView(this).apply {
            text = "S"; textSize = 22f; setTypeface(null, Typeface.BOLD)
            setTextColor(Color.WHITE); gravity = Gravity.CENTER
            background = GradientDrawable().apply { setShape(GradientDrawable.OVAL); setColor(Color.parseColor("#CC6C2BD9")) }
        }
        bp = lp(prefs.getInt("bx", dp(8)), prefs.getInt("by", dp(120)), dp(48), dp(48))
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
                    MotionEvent.ACTION_UP -> {
                        if (moved) prefs.edit().putInt("bx", bp.x).putInt("by", bp.y).apply() else toggleMenu()
                    }
                }
                return true
            }
        })
        wm.addView(bubble, bp)
    }

    // ---------- kwadraty ----------
    private fun addSquare(k: KeyBtn) {
        val tv = TextView(this).apply {
            text = k.label; gravity = Gravity.CENTER; setTextColor(Color.WHITE)
            setTypeface(null, Typeface.BOLD); setPadding(dp(3), dp(3), dp(3), dp(3)); maxLines = 1
            setAutoSizeTextTypeUniformWithConfiguration(8, 24, 1, TypedValue.COMPLEX_UNIT_SP)
        }
        val p = lp(k.x, k.y, dp(k.size), dp(k.size))
        views[k.id] = tv; lps[k.id] = p
        tv.setOnTouchListener(object : View.OnTouchListener {
            var sx = 0; var sy = 0; var tx = 0f; var ty = 0f; var moved = false
            var pressed = false; var longDone = false
            val longRun = Runnable {
                longDone = true
                if (pressed) { keyUp(k); pressed = false }
                tv.alpha = 1f
                tv.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
                showPanel(k)
            }
            fun release(v: View) {
                handler.removeCallbacks(longRun)
                if (pressed) { keyUp(k); pressed = false }
                v.alpha = if (edit) 1f else 0.85f
            }
            override fun onTouch(v: View, e: MotionEvent): Boolean {
                when (e.action) {
                    MotionEvent.ACTION_DOWN -> {
                        sx = p.x; sy = p.y; tx = e.rawX; ty = e.rawY; moved = false; longDone = false
                        handler.postDelayed(longRun, 3000)
                        if (!edit) {
                            v.alpha = 0.5f
                            if (keyDown(k)) pressed = true
                        }
                    }
                    MotionEvent.ACTION_MOVE -> if (edit && !longDone) {
                        val dx = (e.rawX - tx).toInt(); val dy = (e.rawY - ty).toInt()
                        if (Math.abs(dx) > 10 || Math.abs(dy) > 10) { moved = true; handler.removeCallbacks(longRun) }
                        if (moved) { p.x = sx + dx; p.y = sy + dy; wm.updateViewLayout(v, p) }
                    }
                    MotionEvent.ACTION_UP -> {
                        release(v)
                        if (edit && moved) { k.x = p.x; k.y = p.y; save() }
                    }
                    MotionEvent.ACTION_CANCEL -> release(v)
                }
                return true
            }
        })
        tv.alpha = if (edit) 1f else 0.85f
        wm.addView(tv, p)
        style(k)
    }

    private fun style(k: KeyBtn) {
        val tv = views[k.id] ?: return; val p = lps[k.id] ?: return
        tv.background = GradientDrawable().apply {
            setColor(k.color); setStroke(dp(2), Color.WHITE)
            when (k.shape) {
                0 -> { setShape(GradientDrawable.RECTANGLE); cornerRadius = 0f }
                1 -> { setShape(GradientDrawable.RECTANGLE); cornerRadius = dp(12).toFloat() }
                else -> setShape(GradientDrawable.OVAL)
            }
        }
        p.width = dp(k.size); p.height = dp(k.size)
        wm.updateViewLayout(tv, p)
    }

    private fun rootOn() = prefs.getBoolean("root", false)

    private fun keyDown(k: KeyBtn): Boolean {
        val code = RootKeys.code(k.label)
        if (rootOn() && code > 0) {
            if (RootKeys.send('D', code)) return true
            toast("Root niedostępny: ${RootKeys.lastMsg}"); return false
        }
        if (k.tx < 0) { toast("Przytrzymaj kwadrat 3 s i ustaw cel kliknięcia"); return false }
        if (TapService.down(k.tx, k.ty)) return true
        toast("Włącz usługę dostępności Short Client"); return false
    }

    private fun keyUp(k: KeyBtn) {
        val code = RootKeys.code(k.label)
        if (rootOn() && code > 0) RootKeys.send('U', code) else TapService.up()
    }

    private fun removeSquare(k: KeyBtn) {
        views.remove(k.id)?.let { runCatching { wm.removeView(it) } }
        lps.remove(k.id); btns.remove(k); save()
    }

    private fun setEdit(on: Boolean) {
        edit = on
        for (v in views.values) v.alpha = if (on) 1f else 0.85f
        if (!on) hidePanel()
    }

    // ---------- menu z klawiaturą ----------
    private fun toggleMenu() {
        val m = menu
        if (m != null) { runCatching { wm.removeView(m) }; menu = null; return }
        val v = buildMenu(); menu = v
        wm.addView(v, lp(bp.x + dp(56), dp(8)))
    }

    private fun keyCap(label: String, w: Int) = TextView(this).apply {
        text = label; setTextColor(Color.WHITE); textSize = 12f; gravity = Gravity.CENTER
        setTypeface(null, Typeface.BOLD)
        background = GradientDrawable().apply { setColor(Color.parseColor("#3A3350")); cornerRadius = dp(6).toFloat() }
        setOnClickListener { addKey(label) }
        layoutParams = LinearLayout.LayoutParams(if (w > 0) dp(w) else -2, dp(34)).apply { setMargins(dp(2), dp(2), dp(2), dp(2)) }
        if (w == 0) setPadding(dp(8), 0, dp(8), 0)
    }

    private fun row(labels: List<String>, w: Int) = LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL
        for (l in labels) addView(keyCap(l, w))
    }

    private fun buildMenu(): View {
        val col = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL; setPadding(dp(12), dp(10), dp(12), dp(10)); background = panelBg()
        }
        col.addView(TextView(this).apply {
            text = "Short Client"; textSize = 18f; setTypeface(null, Typeface.BOLD)
            setTextColor(Color.parseColor("#B794F6"))
        })
        col.addView(Switch(this).apply {
            text = "Tryb edycji (przesuwanie palcem)"; setTextColor(Color.WHITE); isChecked = edit
            setOnCheckedChangeListener { _, c -> setEdit(c) }
            setPadding(0, dp(6), 0, dp(6))
        })
        col.addView(TextView(this).apply { text = "Dotknij klawisza, aby dodać kwadrat (ustawienia kwadratu: przytrzymaj go 3 s):"; setTextColor(Color.LTGRAY); textSize = 12f })
        for (r in listOf("1234567890", "QWERTYUIOP", "ASDFGHJKL", "ZXCVBNM")) col.addView(row(r.map { it.toString() }, 28))
        val special = listOf("Esc", "Tab", "Caps", "L-Shift", "R-Shift", "L-Ctrl", "R-Ctrl", "L-Alt", "R-Alt",
            "Space", "Enter", "Back", "←", "↑", "↓", "→") + (1..12).map { "F$it" }
        for (c in special.chunked(5)) col.addView(row(c, 0))
        col.addView(TextView(this).apply {
            text = "Usuń wszystkie kwadraty"; setTextColor(Color.parseColor("#FF6B6B")); textSize = 13f
            setPadding(0, dp(10), 0, 0)
            setOnClickListener { for (k in btns.toList()) removeSquare(k); toast("Usunięto") }
        })
        col.addView(TextView(this).apply {
            text = "Zamknij klienta"; setTextColor(Color.parseColor("#FF6B6B")); textSize = 13f
            setPadding(0, dp(10), 0, 0); setOnClickListener { stopSelf() }
        })
        return ScrollView(this).apply { addView(col) }
    }

    private fun addKey(label: String) {
        val m = resources.displayMetrics
        val off = (btns.size % 6) * dp(14)
        val k = BtnFactory.make(label, m.widthPixels / 2 - dp(28) + off, m.heightPixels / 2 - dp(28) + off)
        btns.add(k); save(); addSquare(k)
        menu?.let { runCatching { wm.removeView(it) } }; menu = null
        if (!edit) { edit = true; setEdit(true) }
    }

    // ---------- panel ustawień kwadratu ----------
    private fun hidePanel() { panel?.let { runCatching { wm.removeView(it) } }; panel = null }

    private fun showPanel(k: KeyBtn) {
        hidePanel()
        val col = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL; setPadding(dp(14), dp(12), dp(14), dp(12)); background = panelBg()
        }
        fun label(t: String) = TextView(this).apply { text = t; setTextColor(Color.LTGRAY); textSize = 12f; setPadding(0, dp(8), 0, dp(2)) }
        fun action(t: String, color: String, f: () -> Unit) = TextView(this).apply {
            text = t; setTextColor(Color.parseColor(color)); textSize = 14f; setPadding(0, dp(10), 0, 0)
            setOnClickListener { f() }
        }
        col.addView(TextView(this).apply {
            text = "Przycisk: ${k.label}"; textSize = 17f; setTypeface(null, Typeface.BOLD); setTextColor(Color.parseColor("#B794F6"))
        })

        col.addView(label("Kolor"))
        val sw = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        for (c in listOf("#6C2BD9", "#E53935", "#FB8C00", "#FDD835", "#43A047", "#00ACC1", "#1E88E5", "#EC407A", "#FFFFFF", "#212121")) {
            sw.addView(View(this).apply {
                background = GradientDrawable().apply { setShape(GradientDrawable.OVAL); setColor(Color.parseColor(c)); setStroke(dp(1), Color.GRAY) }
                setOnClickListener { k.color = Color.parseColor(c) and 0xFFFFFF or 0xCC000000.toInt(); style(k); save() }
            }, LinearLayout.LayoutParams(dp(22), dp(22)).apply { setMargins(dp(2), 0, dp(2), 0) })
        }
        col.addView(sw)
        col.addView(SeekBar(this).apply {
            max = 360
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(s: SeekBar, p: Int, user: Boolean) {
                    if (user) { k.color = Color.HSVToColor(0xCC, floatArrayOf(p.toFloat(), 0.75f, 0.9f)); style(k) }
                }
                override fun onStartTrackingTouch(s: SeekBar) {}
                override fun onStopTrackingTouch(s: SeekBar) { save() }
            })
        })

        col.addView(label("Rozmiar"))
        col.addView(SeekBar(this).apply {
            max = 112; progress = k.size - 28
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(s: SeekBar, p: Int, user: Boolean) { if (user) { k.size = p + 28; style(k) } }
                override fun onStartTrackingTouch(s: SeekBar) {}
                override fun onStopTrackingTouch(s: SeekBar) { save() }
            })
        })

        col.addView(label("Kształt"))
        val shapes = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        for ((i, n) in listOf("Kwadrat", "Zaokrąglony", "Koło").withIndex()) {
            shapes.addView(TextView(this).apply {
                text = n; setTextColor(Color.WHITE); textSize = 12f; gravity = Gravity.CENTER
                background = GradientDrawable().apply { setColor(Color.parseColor("#3A3350")); cornerRadius = dp(6).toFloat() }
                setPadding(dp(8), dp(6), dp(8), dp(6))
                setOnClickListener { k.shape = i; style(k); save() }
            }, LinearLayout.LayoutParams(-2, -2).apply { setMargins(0, 0, dp(6), 0) })
        }
        col.addView(shapes)

        col.addView(action(if (k.tx < 0) "Ustaw cel kliknięcia (brak)" else "Zmień cel kliknięcia", "#7CFC9A") { pickTarget(k) })
        col.addView(action("Usuń przycisk", "#FF6B6B") { hidePanel(); removeSquare(k) })
        col.addView(action("Gotowe", "#FFFFFF") { hidePanel() })

        val v = ScrollView(this).apply { addView(col) }
        panel = v
        wm.addView(v, lp(0, 0, dp(270), -2).apply { gravity = Gravity.CENTER })
    }

    // ---------- wybór miejsca kliknięcia ----------
    private fun pickTarget(k: KeyBtn) {
        hidePanel()
        val v = TextView(this).apply {
            text = "Dotknij miejsca na ekranie, w które ma kliknąć „${k.label}”"
            textSize = 18f; gravity = Gravity.CENTER; setTextColor(Color.WHITE)
            setBackgroundColor(0x88000000.toInt()); setPadding(dp(24), dp(24), dp(24), dp(24))
        }
        v.setOnTouchListener { _, e ->
            if (e.action == MotionEvent.ACTION_UP) {
                k.tx = e.rawX; k.ty = e.rawY; save()
                runCatching { wm.removeView(v) }; picker = null
                toast("Zapisano cel dla ${k.label}")
            }
            true
        }
        picker = v
        wm.addView(v, lp(0, 0, -1, -1, WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS))
    }

    override fun onDestroy() {
        handler.removeCallbacksAndMessages(null)
        if (built) {
            for (v in views.values) runCatching { wm.removeView(v) }
            for (v in listOfNotNull(menu, panel, picker)) runCatching { wm.removeView(v) }
            runCatching { wm.removeView(bubble) }
        }
        super.onDestroy()
    }
}

object BtnFactory {
    fun make(label: String, x: Int, y: Int) =
        KeyBtn(System.currentTimeMillis(), label, x, y, 56, 0xCC6C2BD9.toInt(), 1)
}
