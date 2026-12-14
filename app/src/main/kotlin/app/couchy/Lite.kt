package app.couchy

import android.app.ActivityManager
import android.content.Context
import android.os.Build

/**
 * Light mode for weak devices (projectors, old TV boxes, cheap phones): no glow around the
 * picture, no silent trailers in the banners, no blur, no tab animation, lighter pictures.
 * "Авто" turns it on by itself when the device looks weak.
 */
object Lite {
    const val AUTO = 0
    const val ON = 1
    const val OFF = 2

    @Volatile var on = false
        private set
    @Volatile var weak = false
        private set
    var mode = AUTO
        private set

    private fun prefs(c: Context) = c.getSharedPreferences("lite", Context.MODE_PRIVATE)

    fun init(c: Context) {
        weak = runCatching {
            val am = c.getSystemService(ActivityManager::class.java)
            val info = ActivityManager.MemoryInfo().also { am.getMemoryInfo(it) }
            val totalGb = info.totalMem / (1024.0 * 1024 * 1024)
            am.isLowRamDevice || am.memoryClass < 192 || totalGb < 2.5 ||
                (app.couchy.tvhome.TvHome.isTv(c) && Build.VERSION.SDK_INT < 30) ||
                Build.SUPPORTED_64_BIT_ABIS.isEmpty()
        }.getOrDefault(false)
        mode = prefs(c).getInt("mode", AUTO)
        on = resolve()
    }

    fun set(c: Context, m: Int) {
        mode = m
        prefs(c).edit().putInt("mode", m).apply()
        on = resolve()
    }

    private fun resolve() = when (mode) { ON -> true; OFF -> false; else -> weak }

    fun describe() = "Лёгкий режим: " + when (mode) { ON -> "вкл"; OFF -> "выкл"; else -> if (weak) "авто, включён" else "авто, выключен" }
}
