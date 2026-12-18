package com.shortclient.app

import android.Manifest
import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.graphics.Color
import android.graphics.Typeface
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.view.Gravity
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Switch
import android.widget.TextView
import android.widget.Toast

class MainActivity : Activity() {
    private lateinit var status: TextView
    private lateinit var appBtn: Button
    private val prefs by lazy { getSharedPreferences("short", MODE_PRIVATE) }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(48, 80, 48, 48)
        }
        root.addView(TextView(this).apply {
            text = "Short Client"; textSize = 30f; setTypeface(null, Typeface.BOLD)
            setTextColor(Color.WHITE); gravity = Gravity.CENTER
        })
        status = TextView(this).apply { setTextColor(Color.LTGRAY); textSize = 14f; setPadding(0, 32, 0, 16) }
        root.addView(status)
        fun btn(t: String, f: () -> Unit) = Button(this).apply { text = t; setOnClickListener { f() } }
            .also { root.addView(it, LinearLayout.LayoutParams(-1, -2).apply { topMargin = 24 }) }
        btn("1. Zezwól na wyświetlanie nad aplikacjami") {
            startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName")))
        }
        btn("2. Włącz usługę dostępności (Short Client)") {
            Toast.makeText(this, "Znajdź Short Client i włącz. Android 13+: najpierw w Informacje o aplikacji → ⋮ → Zezwól na ustawienia z ograniczeniami", Toast.LENGTH_LONG).show()
            startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
        }
        root.addView(Switch(this).apply {
            text = "Tryb ROOT (prawdziwe klawisze)"; setTextColor(Color.WHITE)
            isChecked = prefs.getBoolean("root", false)
            setOnCheckedChangeListener { _, c ->
                prefs.edit().putBoolean("root", c).apply()
                if (c) {
                    Toast.makeText(this@MainActivity, "Zaakceptuj prośbę o root", Toast.LENGTH_LONG).show()
                    Thread { RootKeys.start(this@MainActivity); Thread.sleep(2500); runOnUiThread { refresh() } }.start()
                } else refresh()
            }
        }, LinearLayout.LayoutParams(-1, -2).apply { topMargin = 24 })
        appBtn = btn("3. Wybierz aplikację") { pickApp() }
        btn("Launch") { launch() }
        setContentView(ScrollView(this).apply { setBackgroundColor(Color.parseColor("#14101F")); addView(root) })
        if (Build.VERSION.SDK_INT >= 33) requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 1)
    }

    override fun onResume() { super.onResume(); refresh() }

    private fun refresh() {
        val pkg = prefs.getString("pkg", null)
        val name = pkg?.let { runCatching { packageManager.getApplicationLabel(packageManager.getApplicationInfo(it, 0)).toString() }.getOrNull() }
        appBtn.text = "3. Aplikacja: ${name ?: "(nie wybrano)"}"
        status.text = "Nakładki: ${if (Settings.canDrawOverlays(this)) "OK" else "brak zgody"}\n" +
            "Dostępność: ${if (TapService.inst != null) "OK" else "wyłączona"}\n" +
            "Root: ${if (!prefs.getBoolean("root", false)) "wyłączony" else if (RootKeys.alive()) "gotowy" else "brak (${RootKeys.lastMsg.ifEmpty { "nie uruchomiono" }})"}"
    }

    private fun pickApp() {
        val i = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        val apps = packageManager.queryIntentActivities(i, 0)
            .map { it.loadLabel(packageManager).toString() to it.activityInfo.packageName }
            .filter { it.second != packageName }.sortedBy { it.first.lowercase() }
        AlertDialog.Builder(this).setTitle("Do jakiej aplikacji?")
            .setItems(apps.map { it.first }.toTypedArray()) { _, w ->
                prefs.edit().putString("pkg", apps[w].second).apply(); refresh()
            }.show()
    }

    private fun launch() {
        if (!Settings.canDrawOverlays(this)) { Toast.makeText(this, "Najpierw krok 1", Toast.LENGTH_LONG).show(); return }
        val pkg = prefs.getString("pkg", null)
        val target = pkg?.let { packageManager.getLaunchIntentForPackage(it) }
        if (target == null) { Toast.makeText(this, "Najpierw wybierz aplikację (krok 3)", Toast.LENGTH_LONG).show(); return }
        if (TapService.inst == null && !prefs.getBoolean("root", false)) Toast.makeText(this, "Dostępność wyłączona — przyciski nic nie klikną", Toast.LENGTH_LONG).show()
        if (prefs.getBoolean("root", false)) Thread { RootKeys.start(this) }.start()
        startForegroundService(Intent(this, OverlayService::class.java))
        startActivity(target)
    }
}
