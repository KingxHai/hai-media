package nl.haidonovan.haimedia.channel

import androidx.compose.runtime.Composable

/**
 * Kanaal "play" (Google Play): geen in-app updater. Google Play-beleid verbiedt dat een app zichzelf bijwerkt
 * (en REQUEST_INSTALL_PACKAGES zonder goede reden); Play doet de updates. Daarom zit de updatercode alleen in
 * src/direct en zijn dit lege stubs met dezelfde vorm.
 */
object Channel {
    const val NAME = "play"
    const val HAS_UPDATER = false
    const val CAN_ASK_REVIEW = true

    /** Google Play's own rating dialog (In-App Review). Google may decide not to show it; nothing is reported back. */
    fun askReview(activity: android.app.Activity) {
        runCatching {
            val manager = com.google.android.play.core.review.ReviewManagerFactory.create(activity)
            manager.requestReviewFlow().addOnCompleteListener { task ->
                if (task.isSuccessful) runCatching { manager.launchReviewFlow(activity, task.result) }
            }
        }
    }

    @Composable
    fun AppOverlay() = Unit

    @Composable
    fun UpdateSettings() = Unit
}
