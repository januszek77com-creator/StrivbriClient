package com.shortclient.app

import android.content.Context
import android.view.InputEvent
import android.view.KeyEvent
import java.io.OutputStream

/** Klient: uruchamia proces pomocniczy jako root i wysyła do niego komendy "D kod" / "U kod". */
object RootKeys {
    @Volatile var ready = false
    @Volatile var lastMsg = ""
    private var proc: Process? = null
    private var out: OutputStream? = null

    fun alive() = proc?.isAlive == true && ready

    @Synchronized fun start(ctx: Context): Boolean {
        if (proc?.isAlive == true) return true
        return try {
            ready = false; lastMsg = ""
            val p = ProcessBuilder("su").redirectErrorStream(true).start()
            proc = p; out = p.outputStream
            Thread {
                try { p.inputStream.bufferedReader().forEachLine { lastMsg = it; if (it == "READY") ready = true } } catch (_: Exception) {}
                ready = false
            }.start()
            val apk = ctx.applicationInfo.sourceDir
            out!!.write("CLASSPATH=$apk exec app_process /system/bin com.shortclient.app.RootInjector\n".toByteArray())
            out!!.flush()
            true
        } catch (e: Exception) { lastMsg = "su: ${e.message}"; false }
    }

    @Synchronized fun send(action: Char, code: Int): Boolean {
        val o = out ?: return false
        if (proc?.isAlive != true) return false
        return try { o.write("$action $code\n".toByteArray()); o.flush(); true } catch (e: Exception) { false }
    }

    fun code(label: String): Int {
        if (label.length == 1) {
            val c = label[0]
            if (c in 'A'..'Z') return KeyEvent.KEYCODE_A + (c - 'A')
            if (c in '0'..'9') return KeyEvent.KEYCODE_0 + (c - '0')
            return when (c) { '←' -> 21; '↑' -> 19; '↓' -> 20; '→' -> 22; else -> -1 }
        }
        if (label.length in 2..3 && label[0] == 'F') label.substring(1).toIntOrNull()?.let { if (it in 1..12) return 130 + it }
        return when (label) {
            "Esc" -> 111; "Tab" -> 61; "Caps" -> 115; "L-Shift" -> 59; "R-Shift" -> 60
            "L-Ctrl" -> 113; "R-Ctrl" -> 114; "L-Alt" -> 57; "R-Alt" -> 58
            "Space" -> 62; "Enter" -> 66; "Back" -> 67
            else -> -1
        }
    }
}

/** Proces uruchamiany jako root przez app_process: wstrzykuje prawdziwe KeyEventy. */
object RootInjector {
    @JvmStatic fun main(args: Array<String>) {
        val cls = try { Class.forName("android.hardware.input.InputManagerGlobal") }
        catch (e: Throwable) { Class.forName("android.hardware.input.InputManager") }
        val im = cls.getMethod("getInstance").invoke(null)
        val inject = cls.getMethod("injectInputEvent", InputEvent::class.java, Int::class.javaPrimitiveType)
        val downAt = HashMap<Int, Long>()
        println("READY")
        System.out.flush()
        val r = System.`in`.bufferedReader()
        while (true) {
            val line = r.readLine() ?: break
            val parts = line.trim().split(" ")
            if (parts.size != 2) continue
            val code = parts[1].toIntOrNull() ?: continue
            val now = android.os.SystemClock.uptimeMillis()
            val down = parts[0] == "D"
            if (down) downAt[code] = now
            val ev = KeyEvent(downAt[code] ?: now, now, if (down) KeyEvent.ACTION_DOWN else KeyEvent.ACTION_UP,
                code, 0, 0, -1, 0, 0, 0x101)
            try { inject.invoke(im, ev, 0) } catch (e: Throwable) { println("ERR ${e.cause ?: e}"); System.out.flush() }
        }
    }
}
