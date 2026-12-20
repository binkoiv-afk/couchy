package app.couchy

import android.app.ActivityManager
import android.content.Context
import android.os.Build
import android.os.Handler
import android.os.Looper
import java.io.File

/**
 * What went wrong last time, for «Отчёт для разработчика»: every crash with its stack, every
 * freeze of the screen longer than 5 seconds with what it was busy with, and on Android 11+ the
 * system's own reasons the app was closed (out of memory, «не отвечает», native crash).
 */
object CrashLog {
    private lateinit var file: File

    fun install(context: Context) {
        file = File(context.filesDir, "crashes.txt")
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, e ->
            runCatching { prefs?.edit()?.remove("playing")?.commit() }
            runCatching { write("ВЫЛЕТ в потоке ${thread.name}\n" + e.stackTraceToString().lines().take(40).joinToString("\n")) }
            previous?.uncaughtException(thread, e)
        }
        watchFreezes()
        // Android before 11 gives no reason when it closes the app; a mark left by the player tells it happened.
        val marks = context.getSharedPreferences("crashlog", Context.MODE_PRIVATE)
        marks.getString("playing", null)?.let { what ->
            runCatching { write("ЗАКРЫЛСЯ во время просмотра без ошибки в коде (обычно системе не хватило памяти или упал декодер видео)\n$what") }
            marks.edit().remove("playing").commit()
        }
        prefs = marks
    }

    private var prefs: android.content.SharedPreferences? = null

    /** Called when a video starts and stops; a mark still set at the next start means the app was closed while playing. */
    fun playing(what: String?) {
        val p = prefs ?: return
        if (what == null) p.edit().remove("playing").apply()
        else p.edit().putString("playing", what.take(300) + "\nпамять: " + memoryLine()).apply()
    }

    private fun memoryLine(): String = runCatching {
        val rt = Runtime.getRuntime()
        "занято ${(rt.totalMemory() - rt.freeMemory()) / 1_048_576} из ${rt.maxMemory() / 1_048_576} МБ"
    }.getOrDefault("?")

    private fun write(entry: String) = synchronized(this) {
        val stamp = java.text.SimpleDateFormat("dd.MM HH:mm:ss", java.util.Locale.ROOT).format(java.util.Date())
        val old = runCatching { file.readText() }.getOrDefault("")
        // The last few only, so the file stays small.
        val all = (old.split("\n=====\n").filter { it.isNotBlank() } + "$stamp $entry").takeLast(6)
        file.writeText(all.joinToString("\n=====\n"))
    }

    /** The main thread is pinged every second; no answer for 5 s is a freeze, and its stack says where. */
    private fun watchFreezes() {
        val main = Handler(Looper.getMainLooper())
        Thread({
            var reported = false
            while (true) {
                val answered = java.util.concurrent.atomic.AtomicBoolean(false)
                main.post { answered.set(true) }
                Thread.sleep(5_000)
                if (!answered.get() && !reported) {
                    reported = true
                    val stack = Looper.getMainLooper().thread.stackTrace.take(30).joinToString("\n") { "  at $it" }
                    runCatching { write("ЗАВИСАНИЕ экрана больше 5 секунд\n$stack") }
                } else if (answered.get()) reported = false
            }
        }, "couchy-freeze-watch").apply { isDaemon = true; priority = Thread.MIN_PRIORITY }.start()
    }

    /** Everything recorded, for the report. */
    fun text(context: Context): String = buildString {
        append(runCatching { File(context.filesDir, "crashes.txt").readText() }.getOrDefault("").ifBlank { "вылетов и зависаний не записано" })
        if (Build.VERSION.SDK_INT >= 30) runCatching {
            val am = context.getSystemService(ActivityManager::class.java)
            val exits = am.getHistoricalProcessExitReasons(context.packageName, 0, 6)
            if (exits.isNotEmpty()) {
                append("\n\n== Почему система закрывала Couchy\n")
                exits.forEach { x ->
                    append(java.text.SimpleDateFormat("dd.MM HH:mm", java.util.Locale.ROOT).format(java.util.Date(x.timestamp)))
                    append(" reason=${x.reason} importance=${x.importance} pss=${x.pss / 1024}MB ${x.description.orEmpty().take(120)}\n")
                }
            }
        }
        val am = context.getSystemService(ActivityManager::class.java)
        val mem = ActivityManager.MemoryInfo().also { am.getMemoryInfo(it) }
        append("\nПамять: свободно ${mem.availMem shr 20} из ${mem.totalMem shr 20} МБ, лимит приложения ${am.memoryClass} МБ (large ${am.largeMemoryClass}), lowRam=${am.isLowRamDevice}")
    }
}
