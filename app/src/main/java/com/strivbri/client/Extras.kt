package com.strivbri.client

import android.app.ActivityManager
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.Shader
import android.hardware.display.DisplayManager
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.TrafficStats
import android.os.BatteryManager
import android.os.Build
import android.os.Environment
import android.os.PowerManager
import android.os.StatFs
import android.os.SystemClock
import android.provider.Settings
import android.view.View
import java.net.InetSocketAddress
import java.net.Socket
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.concurrent.thread

/** Dodatkowy moduł: albo linia tekstu (text), albo rysunek na ekranie (draw). */
class Extra(
    val category: String,
    val name: String,
    val text: (() -> String)? = null,
    val draw: ((Canvas, Float, Float, Float) -> Unit)? = null,
) {
    var on = false
    var since = 0L
    /** Sekundy od włączenia modułu. */
    fun elapsed() = (SystemClock.elapsedRealtime() - since) / 1000
}

/** Statystyki zbierane przez overlay. */
class Stats {
    var fps = 0
    var cps = 0
    var maxCps = 0
    var clicks = 0
    var fpsSum = 0L
    var fpsCount = 0
    var minFps = 0

    fun addFps(v: Int) {
        fps = v; fpsSum += v; fpsCount++
        if (minFps == 0 || v < minFps) minFps = v
    }
}

fun buildExtras(ctx: Context, s: Stats): List<Extra> {
    val start = SystemClock.elapsedRealtime()
    val am = ctx.getSystemService(AudioManager::class.java)
    val act = ctx.getSystemService(ActivityManager::class.java)
    val bm = ctx.getSystemService(BatteryManager::class.java)
    val cm = ctx.getSystemService(ConnectivityManager::class.java)
    val pm = ctx.getSystemService(PowerManager::class.java)
    val display = ctx.getSystemService(DisplayManager::class.java).getDisplay(0)

    fun time(sec: Long) = String.format(Locale.US, "%d:%02d:%02d", sec / 3600, sec / 60 % 60, sec % 60)
    fun now(pattern: String) = SimpleDateFormat(pattern, Locale("pl", "PL")).format(Date())
    fun battery(key: String) =
        ctx.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))?.getIntExtra(key, 0) ?: 0
    fun mem() = ActivityManager.MemoryInfo().also { act.getMemoryInfo(it) }

    // Prędkość sieci: różnica liczników między odczytami.
    class Rate(val read: () -> Long) {
        var last = read(); var t = SystemClock.elapsedRealtime(); var value = 0L
        fun kbs(): Long {
            val n = SystemClock.elapsedRealtime()
            if (n - t >= 1000) {
                val v = read(); value = (v - last) * 1000 / (n - t) / 1024; last = v; t = n
            }
            return value
        }
    }
    val down = Rate { TrafficStats.getTotalRxBytes() }
    val up = Rate { TrafficStats.getTotalTxBytes() }
    val dataStart = TrafficStats.getTotalRxBytes() + TrafficStats.getTotalTxBytes()

    var ping = "..."
    var pingAt = 0L
    fun ping(): String {
        if (SystemClock.elapsedRealtime() - pingAt > 3000) {
            pingAt = SystemClock.elapsedRealtime()
            thread {
                ping = try {
                    val t = SystemClock.elapsedRealtime()
                    Socket().use { it.connect(InetSocketAddress("1.1.1.1", 443), 2000) }
                    "${SystemClock.elapsedRealtime() - t} ms"
                } catch (e: Exception) { "brak" }
            }
        }
        return ping
    }

    val info = "Info"
    val bat = "Bateria"
    val sys = "System"
    val net = "Sieć"
    val game = "Gra"
    val list = mutableListOf<Extra>()
    fun t(c: String, n: String, f: () -> String) { list.add(Extra(c, n, text = f)) }

    t(info, "Zegar") { now("HH:mm:ss") }
    t(info, "Data") { now("dd.MM.yyyy") }
    t(info, "Dzień tygodnia") { now("EEEE") }

    t(bat, "Bateria") { "Bateria: ${bm.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY)}%" }
    t(bat, "Temperatura baterii") { "Temp: ${battery(BatteryManager.EXTRA_TEMPERATURE) / 10f}°C" }
    t(bat, "Napięcie baterii") { "Napięcie: ${battery(BatteryManager.EXTRA_VOLTAGE)} mV" }
    t(bat, "Ładowanie") { if (bm.isCharging) "Ładuje się" else "Na baterii" }
    t(bat, "Czas do pełna") {
        val ms = if (Build.VERSION.SDK_INT >= 28) bm.computeChargeTimeRemaining() else -1L
        if (ms > 0) "Do pełna: ${time(ms / 1000)}" else "Do pełna: -"
    }
    t(bat, "Prąd baterii") { "Prąd (surowy): ${bm.getIntProperty(BatteryManager.BATTERY_PROPERTY_CURRENT_NOW)}" }

    t(sys, "Wolny RAM") { "RAM wolny: ${mem().availMem / 1048576} MB" }
    t(sys, "Zajęty RAM") { val m = mem(); "RAM: ${100 - m.availMem * 100 / m.totalMem}%" }
    t(sys, "RAM klienta") { val r = Runtime.getRuntime(); "Klient: ${(r.totalMemory() - r.freeMemory()) / 1048576} MB" }
    t(sys, "Wolne miejsce") { "Dysk: ${StatFs(Environment.getDataDirectory().path).availableBytes / 1073741824} GB" }
    t(sys, "Model telefonu") { Build.MODEL }
    t(sys, "Wersja Androida") { "Android ${Build.VERSION.RELEASE}" }
    t(sys, "Odświeżanie ekranu") { "${display.refreshRate.toInt()} Hz" }
    t(sys, "Rozdzielczość") { "${display.mode.physicalWidth}x${display.mode.physicalHeight}" }
    t(sys, "Głośność") {
        "Głośność: ${am.getStreamVolume(AudioManager.STREAM_MUSIC) * 100 / am.getStreamMaxVolume(AudioManager.STREAM_MUSIC)}%"
    }
    t(sys, "Tryb dźwięku") {
        when (am.ringerMode) {
            AudioManager.RINGER_MODE_SILENT -> "Wyciszony"
            AudioManager.RINGER_MODE_VIBRATE -> "Wibracje"
            else -> "Dźwięk włączony"
        }
    }
    t(sys, "Słuchawki") {
        val types = listOf(AudioDeviceInfo.TYPE_WIRED_HEADSET, AudioDeviceInfo.TYPE_WIRED_HEADPHONES,
            AudioDeviceInfo.TYPE_BLUETOOTH_A2DP, AudioDeviceInfo.TYPE_USB_HEADSET)
        if (am.getDevices(AudioManager.GET_DEVICES_OUTPUTS).any { it.type in types }) "Słuchawki: tak" else "Słuchawki: nie"
    }
    t(sys, "Jasność") {
        "Jasność: ${Settings.System.getInt(ctx.contentResolver, Settings.System.SCREEN_BRIGHTNESS, 0)}"
    }
    t(sys, "Czas pracy telefonu") { "Telefon: ${time(SystemClock.elapsedRealtime() / 1000)}" }
    t(sys, "Stan termiczny") {
        if (Build.VERSION.SDK_INT >= 29) "Przegrzanie: ${pm.currentThermalStatus}/6" else "Przegrzanie: -"
    }

    t(net, "Typ sieci") {
        val c = cm.getNetworkCapabilities(cm.activeNetwork)
        when {
            c == null -> "Offline"
            c.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) -> "Wi-Fi"
            c.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) -> "Komórkowa"
            else -> "Inna sieć"
        }
    }
    t(net, "Ping") { "Ping (internet): ${ping()}" }
    t(net, "Pobieranie") { "↓ ${down.kbs()} KB/s" }
    t(net, "Wysyłanie") { "↑ ${up.kbs()} KB/s" }
    t(net, "Zużyte dane") { "Dane: ${(TrafficStats.getTotalRxBytes() + TrafficStats.getTotalTxBytes() - dataStart) / 1048576} MB" }

    t(game, "Czas sesji") { "Sesja: ${time((SystemClock.elapsedRealtime() - start) / 1000)}" }
    var self: Extra? = null
    self = Extra(game, "Stoper", text = { "Stoper: ${time(self!!.elapsed())}" }); list.add(self!!)
    var timer: Extra? = null
    timer = Extra(game, "Minutnik 10 min", text = {
        val left = 600 - timer!!.elapsed()
        if (left > 0) "Minutnik: ${time(left)}" else "Minutnik: KONIEC"
    }); list.add(timer!!)
    var rest: Extra? = null
    rest = Extra(game, "Przypomnienie o przerwie", text = {
        if (rest!!.elapsed() >= 3600) "Zrób przerwę!" else ""
    }); list.add(rest!!)
    t(game, "Rekord CPS") { "Max CPS: ${s.maxCps}" }
    t(game, "Licznik kliknięć") { "Kliknięcia: ${s.clicks}" }
    t(game, "Średnie CPS") { "Śr. CPS: ${s.clicks / maxOf(1L, (SystemClock.elapsedRealtime() - start) / 1000)}" }
    t(game, "Średnie FPS") { "Śr. FPS: ${if (s.fpsCount == 0) 0 else s.fpsSum / s.fpsCount}" }
    t(game, "Minimalne FPS") { "Min FPS: ${s.minFps}" }
    t(game, "Czas klatki") { if (s.fps == 0) "Klatka: -" else "Klatka: ${1000 / s.fps} ms" }

    val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    fun stroke(color: Int, width: Float) = paint.apply {
        shader = null; this.color = color; style = Paint.Style.STROKE; strokeWidth = width
    }
    fun fill(color: Int) = paint.apply { shader = null; this.color = color; style = Paint.Style.FILL }
    fun v(c: String, n: String, f: (Canvas, Float, Float, Float) -> Unit) { list.add(Extra(c, n, draw = f)) }

    val aim = "Celowniki"
    v(aim, "Celownik: kropka") { c, w, h, d -> c.drawCircle(w / 2, h / 2, 3 * d, fill(Color.GREEN)) }
    v(aim, "Celownik: krzyżyk") { c, w, h, d ->
        val p = stroke(Color.GREEN, 2 * d)
        c.drawLine(w / 2 - 10 * d, h / 2, w / 2 + 10 * d, h / 2, p)
        c.drawLine(w / 2, h / 2 - 10 * d, w / 2, h / 2 + 10 * d, p)
    }
    v(aim, "Celownik: okrąg") { c, w, h, d -> c.drawCircle(w / 2, h / 2, 12 * d, stroke(Color.CYAN, 2 * d)) }
    v(aim, "Celownik: X") { c, w, h, d ->
        val p = stroke(Color.RED, 2 * d)
        c.drawLine(w / 2 - 8 * d, h / 2 - 8 * d, w / 2 + 8 * d, h / 2 + 8 * d, p)
        c.drawLine(w / 2 - 8 * d, h / 2 + 8 * d, w / 2 + 8 * d, h / 2 - 8 * d, p)
    }

    val look = "Wygląd"
    v(look, "Siatka") { c, w, h, d ->
        val p = stroke(0x40FFFFFF, d)
        for (i in 1..2) { c.drawLine(w * i / 3, 0f, w * i / 3, h, p); c.drawLine(0f, h * i / 3, w, h * i / 3, p) }
    }
    v(look, "Linie środkowe") { c, w, h, d ->
        val p = stroke(0x50FFFF00, d)
        c.drawLine(w / 2, 0f, w / 2, h, p); c.drawLine(0f, h / 2, w, h / 2, p)
    }
    v(look, "Filtr nocny") { c, w, h, _ -> c.drawRect(0f, 0f, w, h, fill(0x33FF8000)) }
    v(look, "Przyciemnienie") { c, w, h, _ -> c.drawRect(0f, 0f, w, h, fill(0x55000000)) }
    v(look, "Filtr chłodny") { c, w, h, _ -> c.drawRect(0f, 0f, w, h, fill(0x220060FF)) }
    v(look, "Winieta") { c, w, h, _ ->
        fill(Color.BLACK).shader = RadialGradient(w / 2, h / 2, maxOf(w, h) * 0.65f,
            intArrayOf(0, 0, 0xCC000000.toInt()), floatArrayOf(0f, 0.55f, 1f), Shader.TileMode.CLAMP)
        c.drawRect(0f, 0f, w, h, paint)
    }
    v(look, "Pasy kinowe") { c, w, h, _ ->
        val p = fill(Color.BLACK)
        c.drawRect(0f, 0f, w, h * 0.08f, p); c.drawRect(0f, h * 0.92f, w, h, p)
    }
    v(look, "Ramka RGB") { c, w, h, d ->
        val hue = SystemClock.elapsedRealtime() / 10 % 360
        c.drawRect(0f, 0f, w, h, stroke(Color.HSVToColor(floatArrayOf(hue.toFloat(), 1f, 1f)), 6 * d))
    }
    return list
}

/** Pełnoekranowe, nieklikalne płótno dla modułów wizualnych. */
class ExtraCanvas(ctx: Context, private val extras: List<Extra>) : View(ctx) {
    override fun onDraw(canvas: Canvas) {
        val d = resources.displayMetrics.density
        for (e in extras) if (e.on) e.draw?.invoke(canvas, width.toFloat(), height.toFloat(), d)
    }
}
