package nl.haidonovan.haimedia.player

import androidx.annotation.OptIn
import androidx.media3.common.ForwardingPlayer
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi

/**
 * Speler voor de MediaSession: alles gaat door naar de echte speler (Media3 of mpv), maar bediening van
 * buitenaf (mediamelding, vergrendelscherm, koptelefoon, Bluetooth, Assistent) meldt zich eerst bij
 * [onUser]. Dat telt als interactie voor "Ben je nog aan het kijken?".
 *
 * [onUser] krijgt `play = true` bij afspelen; geeft hij `true` terug, dan is het commando afgehandeld
 * (bijvoorbeeld: afspelen tijdens de vraag = "Ja, verder kijken") en gaat het niet naar de speler.
 */
@OptIn(UnstableApi::class)
class UserCommandPlayer(player: Player, private val onUser: (play: Boolean) -> Boolean) : ForwardingPlayer(player) {
    override fun play() { if (!onUser(true)) super.play() }
    override fun pause() { if (!onUser(false)) super.pause() }
    override fun setPlayWhenReady(playWhenReady: Boolean) { if (!onUser(playWhenReady)) super.setPlayWhenReady(playWhenReady) }
    override fun seekTo(positionMs: Long) { onUser(false); super.seekTo(positionMs) }
    override fun seekTo(mediaItemIndex: Int, positionMs: Long) { onUser(false); super.seekTo(mediaItemIndex, positionMs) }
    override fun seekBack() { onUser(false); super.seekBack() }
    override fun seekForward() { onUser(false); super.seekForward() }
}
