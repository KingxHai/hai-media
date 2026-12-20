package nl.haidonovan.haimedia.player

import nl.haidonovan.haimedia.i18n.tr

/**
 * Buffer-instelling (Ik → Afspelen → Buffer). Pref-sleutel `buffer` in [PlaybackPrefs].
 *
 * Standaard **Automatisch** = Groot op wifi/ethernet, Normaal op mobiele data. Waarom: een grote buffer
 * vangt haperend wifi of een drukke server op (4K-remuxen, iemand anders die ook kijkt), maar op mobiele
 * data haal je dan minutenlang vooruit binnen wat je misschien nooit kijkt (stop je halverwege, dan is
 * dat verspilde bundel). Telefoons met weinig RAM (`isLowRamDevice`) krijgen in Automatisch altijd Normaal.
 */
enum class BufferChoice(val key: String, private val nl: String, private val en: String, private val nlDetail: String, private val enDetail: String) {
    AUTO("auto", "Automatisch", "Automatic", "Groot op wifi, normaal op mobiele data", "Large on Wi-Fi, normal on mobile data"),
    NORMAL("normal", "Normaal", "Normal", "Ongeveer 50 s vooruit (standaard van Media3)", "About 50 s ahead (Media3 default)"),
    LARGE("large", "Groot", "Large", "Tot 4 min vooruit, begrensd door het geheugen", "Up to 4 min ahead, limited by memory");

    val label: String get() = tr(nl, en)
    val detail: String get() = tr(nlDetail, enDetail)

    companion object {
        val DEFAULT = AUTO
        fun fromKey(key: String?): BufferChoice? = entries.firstOrNull { it.key == key }
    }
}

/**
 * Bufferdoel voor één afspeelsessie.
 * @param large Groot (eigen LoadControl / mpv-cache) of Normaal (standaardwaarden van de engine).
 * @param seconds tijddoel vooruit.
 * @param bytes geheugenplafond voor de buffer (Media3: Java-heap; mpv: demuxer-cache, native).
 * @param fitSeconds hoeveel seconden er bij [bitrate] werkelijk in [bytes] passen (≤ [seconds]); null = bitrate onbekend.
 * @param bitrate bitrate waarmee gerekend is (bits/s), null = onbekend (dan [BufferPolicy.FALLBACK_BITRATE]).
 */
data class BufferTarget(
    val large: Boolean,
    val seconds: Int,
    val bytes: Long,
    val fitSeconds: Int?,
    val bitrate: Int?,
    val startMs: Int,
    val rebufferMs: Int,
    val backBytes: Long = 0,
) {
    /** Voor Afspeelinfo: "Groot · 4:00 doel · ≈ 1:45 bij 80 Mbit/s · 210 MB". */
    fun describe(): String {
        val mode = if (large) BufferChoice.LARGE.label else BufferChoice.NORMAL.label
        val parts = mutableListOf(mode, tr("doel ${clock(seconds)}", "target ${clock(seconds)}"))
        if (fitSeconds != null && fitSeconds < seconds && bitrate != null)
            parts += tr("≈ ${clock(fitSeconds)} bij ${Quality.mbit(bitrate)}", "≈ ${clock(fitSeconds)} at ${Quality.mbit(bitrate)}")
        parts += tr("max ${bytes / MIB} MB", "max ${bytes / MIB} MB")
        return parts.joinToString(" · ")
    }

    private fun clock(s: Int) = "%d:%02d".format(s / 60, s % 60)

    companion object { private const val MIB = 1024L * 1024L }
}

/**
 * Pure berekening van het bufferdoel (unit-getest in `BufferPolicyTest`).
 *
 * Groot = [LARGE_SECONDS] vooruit, maar nooit meer bytes dan het geheugen toelaat: bitrate × seconden
 * (+10 % voor audio/container), afgekapt op een budget. Voor Media3 is dat de helft van de Java-heap
 * (`Runtime.maxMemory()`; Media3 buffert in byte-arrays op de heap) — maar nooit minder dan wat Media3
 * standaard al gebruikt, zodat Groot nooit kleiner uitvalt dan Normaal. Voor mpv (native geheugen) een
 * kwart van het vrije RAM. Zo kan een 4K-remux van 80 Mbit/s geen OOM veroorzaken: die krijgt minder
 * seconden, een 1080p-stream van 8 Mbit/s haalt de volle 4 minuten.
 * Starten na 2 s buffer (na haperen 2,5 s), in plaats van eerst de hele buffer te vullen.
 */
object BufferPolicy {
    /** Media3 `DefaultLoadControl.DEFAULT_MAX_BUFFER_MS`. */
    const val NORMAL_SECONDS = 50
    const val LARGE_SECONDS = 240
    const val LARGE_START_MS = 2_000
    const val LARGE_REBUFFER_MS = 2_500
    /** Media3-standaard (`DEFAULT_BUFFER_FOR_PLAYBACK_MS` / `..._AFTER_REBUFFER_MS`). */
    const val NORMAL_START_MS = 1_000
    const val NORMAL_REBUFFER_MS = 2_000
    /** Aanname als de bitrate onbekend is. */
    const val FALLBACK_BITRATE = 20_000_000
    private const val MIB = 1024L * 1024L
    /** Media3 standaard: video 2000 + audio 200 segmenten van 64 KiB (`DefaultLoadControl`). */
    const val MEDIA3_DEFAULT_BYTES = (2000L + 200L) * 64 * 1024
    /** mpv Normaal (wat MpvPlayer altijd al zette). */
    const val MPV_NORMAL_BYTES = 64 * MIB
    const val MPV_NORMAL_BACK_BYTES = 32 * MIB
    /** Absolute bovengrens, ook met heel veel geheugen (zinloos meer). */
    const val MAX_BYTES = 1024 * MIB

    fun useLarge(choice: BufferChoice, onMobileData: Boolean, lowRamDevice: Boolean): Boolean = when (choice) {
        BufferChoice.AUTO -> !onMobileData && !lowRamDevice
        BufferChoice.NORMAL -> false
        BufferChoice.LARGE -> true
    }

    /** Bytes voor [seconds] bij [bitrate] (bits/s), met 10 % marge voor audio en container. */
    fun bytesFor(bitrate: Int?, seconds: Int): Long {
        val bps = (bitrate?.takeIf { it > 0 } ?: FALLBACK_BITRATE).toLong()
        return bps / 8 * seconds * 11 / 10
    }

    /** Seconden die bij [bitrate] in [bytes] passen. */
    fun secondsFor(bitrate: Int?, bytes: Long): Int {
        val bps = (bitrate?.takeIf { it > 0 } ?: FALLBACK_BITRATE).toLong()
        return (bytes * 10 / 11 * 8 / bps).toInt()
    }

    /** Heap-budget voor Media3: de helft van de heap, minimaal de Media3-standaard, max [MAX_BYTES]. */
    fun media3Budget(maxHeapBytes: Long): Long =
        (maxHeapBytes / 2).coerceAtLeast(MEDIA3_DEFAULT_BYTES).coerceAtMost(MAX_BYTES)

    /** Native budget voor mpv: een kwart van het vrije RAM, minimaal de oude 64 MB, max [MAX_BYTES]. */
    fun mpvBudget(availRamBytes: Long): Long =
        (availRamBytes / 4).coerceAtLeast(MPV_NORMAL_BYTES).coerceAtMost(MAX_BYTES)

    /** Media3: Normaal = standaardwaarden (bytes = Media3-standaard), Groot = berekend. */
    fun media3(large: Boolean, bitrate: Int?, maxHeapBytes: Long): BufferTarget {
        if (!large) return BufferTarget(false, NORMAL_SECONDS, MEDIA3_DEFAULT_BYTES,
            secondsFor(bitrate, MEDIA3_DEFAULT_BYTES).coerceAtMost(NORMAL_SECONDS).takeIf { bitrate != null }, bitrate,
            NORMAL_START_MS, NORMAL_REBUFFER_MS)
        return large(bitrate, media3Budget(maxHeapBytes), floor = MEDIA3_DEFAULT_BYTES, backBytes = 0)
    }

    /** mpv: Normaal = de oude 64/32 MB; Groot = berekend, terugspoelbuffer een kwart daarvan. */
    fun mpv(large: Boolean, bitrate: Int?, availRamBytes: Long): BufferTarget {
        if (!large) return BufferTarget(false, NORMAL_SECONDS, MPV_NORMAL_BYTES,
            secondsFor(bitrate, MPV_NORMAL_BYTES).coerceAtMost(NORMAL_SECONDS).takeIf { bitrate != null }, bitrate,
            NORMAL_START_MS, NORMAL_REBUFFER_MS, MPV_NORMAL_BACK_BYTES)
        val t = large(bitrate, mpvBudget(availRamBytes), floor = MPV_NORMAL_BYTES, backBytes = 0)
        return t.copy(backBytes = (t.bytes / 4).coerceAtLeast(MPV_NORMAL_BACK_BYTES))
    }

    private fun large(bitrate: Int?, budget: Long, floor: Long, backBytes: Long): BufferTarget {
        val want = bytesFor(bitrate, LARGE_SECONDS)
        // Minstens een paar seconden extra boven het startpunt, anders kan de lader blijven hangen.
        val bytes = want.coerceIn(floor.coerceAtMost(budget), budget)
        val fit = secondsFor(bitrate, bytes).coerceAtMost(LARGE_SECONDS)
        return BufferTarget(true, LARGE_SECONDS, bytes, fit.takeIf { bitrate != null }, bitrate,
            LARGE_START_MS, LARGE_REBUFFER_MS, backBytes)
    }
}
