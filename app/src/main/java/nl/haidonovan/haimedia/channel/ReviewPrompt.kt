package nl.haidonovan.haimedia.channel

import android.app.Activity
import android.content.Context

/**
 * When to ask for a rating (Google Play version only; the direct channel's [Channel.askReview] does nothing):
 * after 5 viewing sessions of at least 5 minutes, at least 3 days after the first start, once ever, never on a TV
 * (Play's review dialog doesn't exist there). Google decides itself whether the dialog really shows (it has its own
 * quota), so asking is harmless. Stored in SharedPreferences "review"; nothing leaves the device.
 */
object ReviewPrompt {
    const val MIN_PLAYS = 5
    const val MIN_SESSION_MS = 5 * 60_000L
    const val MIN_DAYS = 3

    private fun prefs(ctx: Context) = ctx.getSharedPreferences("review", Context.MODE_PRIVATE)

    /** Pure rule (tested). */
    fun shouldAsk(plays: Int, firstSeenMs: Long, nowMs: Long, asked: Boolean, isTv: Boolean): Boolean =
        !asked && !isTv && plays >= MIN_PLAYS && nowMs - firstSeenMs >= MIN_DAYS * 24 * 3600_000L

    /** From the player when it closes: [watchedMs] = how long something actually played this session. */
    fun notePlay(ctx: Context, watchedMs: Long) {
        if (watchedMs < MIN_SESSION_MS) return
        val p = prefs(ctx)
        p.edit().putInt("plays", p.getInt("plays", 0) + 1).apply()
    }

    /** When the app comes to the front: remember the first start, and ask once when it's time. */
    fun maybeAsk(activity: Activity, isTv: Boolean) {
        val p = prefs(activity)
        val now = System.currentTimeMillis()
        if (!p.contains("first_seen")) p.edit().putLong("first_seen", now).apply()
        if (!Channel.CAN_ASK_REVIEW) return
        if (!shouldAsk(p.getInt("plays", 0), p.getLong("first_seen", now), now, p.getBoolean("asked", false), isTv)) return
        p.edit().putBoolean("asked", true).apply()
        Channel.askReview(activity)
    }
}
