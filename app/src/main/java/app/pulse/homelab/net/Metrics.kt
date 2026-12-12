package app.pulse.homelab.net

import kotlin.math.roundToInt

/** One sample from a machine's `pulse-stats` forced command. Rates are bytes per second. */
data class Metrics(
    val cpuPct: Double,
    val memUsedKb: Long,
    val memTotalKb: Long,
    val tempC: Int?,
    val rxBps: Long,
    val txBps: Long,
    /** Hardware summary from line 2 of the script, e.g. `Ryzen 5 5600 · 12 threads · 931 GB disk`; null from older scripts. */
    val specs: String? = null,
) {
    /** `CPU 12% · RAM 9.1/62 GB · 54 °C · ↓1.2 MB/s ↑80 kB/s`; each value is kept whole when the line wraps. */
    fun line(): String = listOfNotNull(
        "CPU ${cpuPct.roundToInt()}%",
        "RAM ${gb(memUsedKb)}/${gb(memTotalKb)} GB",
        tempC?.let { "$it °C" },
        "↓${rate(rxBps)}",
        "↑${rate(txBps)}",
    ).joinToString(" · ") { it.replace(' ', NBSP) }

    /** Tile-sized, no network: `CPU 12% · RAM 9.1/62 GB · 54 °C`. */
    fun short(): String = listOfNotNull(
        "CPU ${cpuPct.roundToInt()}%",
        "RAM ${gb(memUsedKb)}/${gb(memTotalKb)} GB",
        tempC?.let { "$it °C" },
    ).joinToString(" · ") { it.replace(' ', NBSP) }

    companion object {
        /** Parses `cpu=12.3 mem_used=… mem_total=… temp=54 rx=… tx=…`; temp is optional, unknown keys ignored. */
        fun parse(text: String): Metrics? {
            val kv = text.trim().lineSequence().firstOrNull().orEmpty().split(' ')
                .mapNotNull { p -> p.split('=', limit = 2).takeIf { it.size == 2 }?.let { it[0] to it[1] } }.toMap()
            return Metrics(
                cpuPct = kv["cpu"]?.toDoubleOrNull()?.coerceIn(0.0, 100.0) ?: return null,
                memUsedKb = kv["mem_used"]?.toLongOrNull() ?: return null,
                memTotalKb = kv["mem_total"]?.toLongOrNull()?.takeIf { it > 0 } ?: return null,
                tempC = kv["temp"]?.toIntOrNull(),
                rxBps = kv["rx"]?.toLongOrNull() ?: return null,
                txBps = kv["tx"]?.toLongOrNull() ?: return null,
                specs = text.trim().lines().getOrNull(1)?.removePrefix("specs=")?.trim()?.takeIf { it.isNotEmpty() },
            )
        }

        private const val NBSP = '\u00A0'

        fun gb(kb: Long): String {
            val g = kb / 1024.0 / 1024.0
            return if (g < 10) "%.1f".format(g) else g.roundToInt().toString()
        }

        fun rate(bps: Long): String = when {
            bps >= 1_000_000 -> "%.1f MB/s".format(bps / 1_000_000.0)
            bps >= 1_000 -> "${(bps / 1000.0).roundToInt()} kB/s"
            else -> "$bps B/s"
        }
    }
}
