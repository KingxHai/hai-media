package nl.haidonovan.haimedia.player.ui

import nl.haidonovan.haimedia.i18n.tr

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.BrightnessMedium
import androidx.compose.material.icons.rounded.Audiotrack
import androidx.compose.material.icons.rounded.Subtitles
import androidx.compose.material.icons.rounded.HighQuality
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material.icons.rounded.FormatListBulleted
import androidx.compose.material.icons.rounded.MoreHoriz
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.Forward10
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.LockOpen
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.ScreenLockRotation
import androidx.compose.material.icons.rounded.ScreenRotation
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Replay10
import androidx.compose.material.icons.rounded.VolumeUp
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import nl.haidonovan.haimedia.player.Quality
import nl.haidonovan.haimedia.player.osd.SegmentKind
import nl.haidonovan.haimedia.player.osd.SegmentLogic
import nl.haidonovan.haimedia.player.osd.TimeText
import nl.haidonovan.haimedia.player.osd.UpNext
import nl.haidonovan.haimedia.ui.HaiColors
import nl.haidonovan.haimedia.ui.hidesSpoilers
import nl.haidonovan.haimedia.ui.spoilerBlur
import nl.haidonovan.haimedia.ui.spoilerSafeLine
import nl.haidonovan.haimedia.ui.spoilerSafeImage
import nl.haidonovan.haimedia.ui.spoilerSafeName
import nl.haidonovan.haimedia.ui.diepte.WaterBand
import nl.haidonovan.haimedia.ui.diepte.WaterlineTrack
import nl.haidonovan.haimedia.ui.diepte.drawFin
import java.time.Instant
import java.time.ZoneId
import kotlin.math.roundToInt

/** Gedeelde focus-aanvragers (TV): de activity laat Compose hierheen springen. */
class PlayerFocus {
    val scrubber = FocusRequester()
    val panel = FocusRequester()
    val onderWater = FocusRequester()
    val infoCard = FocusRequester()
    val firstButton = FocusRequester()
}

/**
 * De speler in Diepte-stijl: video + eigen OSD (titel, eindtijd, ⟲10 · ▶ · 10⟳, waterlijn-scrubber met vin,
 * knoppenrij, signaalpad), draaiknop, gebaren, Onder water, panelen en de rustige pauzelaag.
 * [video] is de PlayerView (oppervlak + ondertitels/libass).
 */
@Composable
fun PlayerScreen(state: PlayerUiState, actions: PlayerActions, focus: PlayerFocus, video: @Composable (Modifier) -> Unit) {
    BoxWithConstraints(Modifier.fillMaxSize().background(Color.Black)) {
        val wide = maxWidth >= 640.dp
        val pip = state.inPip
        val videoFrac by animateFloatAsState(
            if (state.onderWater && !pip) 0.55f else 1f,
            spring(dampingRatio = 0.85f, stiffness = Spring.StiffnessMediumLow), label = "duik",
        )
        Box(Modifier.fillMaxWidth().fillMaxHeight(videoFrac)) {
            video(Modifier.fillMaxSize())
            state.castDevice?.let { CastingOverlay(it) }
            if (!pip) {
                val listener = rememberGestureListener(state, actions)
                Box(
                    Modifier.fillMaxSize().playerGestures(
                        listener,
                        enabled = !state.isTv && !state.locked && state.panel == null,
                        surfaceOnly = state.onderWater,
                    )
                )
                if (state.isBuffering && !state.osdVisible) {
                    CircularProgressIndicator(Modifier.align(Alignment.Center).size(48.dp), color = HaiColors.Biolicht, strokeWidth = 3.dp)
                }
                if (!state.onderWater) {
                    PauseOverlay(state)
                    Osd(state, actions, focus, wide)
                    PeekBar(state, actions)
                    SkipAndUpNext(state, actions)
                }
                SeekFeedbackText(state)
                ScrubOverlay(state)
                LevelOverlay(state)
                LockOverlay(state)
                ToastOverlay(state)
            }
        }
        // OSD verbergt zich na een tijdje stilte (niet tijdens panelen of scrubben)
        LaunchedEffect(state.osdVisible, state.interaction, state.isPlaying, state.panel, state.scrub == null, state.onderWater) {
            if (state.osdVisible && state.panel == null && state.scrub == null && !state.onderWater) {
                delay(if (state.isPlaying) 4_500 else 8_000)
                state.osdVisible = false
            }
        }
        if (!pip) {
            if (state.onderWater) {
                OnderWater(state, actions, focus, Modifier.align(Alignment.BottomCenter).fillMaxWidth().fillMaxHeight((1f - videoFrac).coerceAtLeast(0.001f)))
            }
            InfoCard(state, actions, focus)
            SidePanels(state, actions, focus, maxWidth)
            // In beeld-in-beeld geen vraag: dan staat de speler alleen op pauze
            StillWatchingOverlay(state, actions)
        }
    }
}

// --- Gebaren → acties ------------------------------------------------------------------------

@Composable
private fun rememberGestureListener(state: PlayerUiState, actions: PlayerActions): GestureListener = remember(state, actions) {
    object : GestureListener {
        override fun onTap() {
            if (state.locked) { state.lockHint = true; return }
            state.osdVisible = !state.osdVisible
            state.poke()
        }
        override fun onDoubleTap(zone: Int) {
            when (zone) {
                -1 -> actions.seekBy(-10_000)
                1 -> actions.seekBy(10_000)
                else -> actions.togglePlay()
            }
        }
        override fun onScrubStart() = actions.scrubber.start(ScrubSource.DRAG)
        override fun onScrub(n: Float) = actions.scrubber.drag(n)
        override fun onScrubEnd() = actions.scrubber.end(commit = true)
        override fun onLevelStart(kind: LevelKind) { state.level = LevelFeedback(kind, actions.currentLevel(kind)) }
        override fun onLevel(kind: LevelKind, delta: Float) { state.level = LevelFeedback(kind, actions.adjustLevel(kind, delta)) }
        override fun onLevelEnd() = state.poke()
        override fun onDive() { state.onderWater = true; state.osdVisible = false; state.poke() }
        override fun onSurface() { state.onderWater = false; state.poke() }
        override fun onPinch(zoomIn: Boolean) = actions.setZoom(zoomIn)
    }
}


// --- OSD ------------------------------------------------------------------------------------

@Composable
private fun Osd(state: PlayerUiState, actions: PlayerActions, focus: PlayerFocus, wide: Boolean) {
    AnimatedVisibility(state.osdVisible && !state.locked, enter = fadeIn(tween(160)), exit = fadeOut(tween(220))) {
        Box(Modifier.fillMaxSize()) {
            Box(Modifier.fillMaxWidth().height(150.dp).background(Brush.verticalGradient(listOf(Color(0xCC02080C), Color.Transparent))))
            Box(
                Modifier.align(Alignment.BottomCenter).fillMaxWidth().height(230.dp)
                    .background(Brush.verticalGradient(listOf(Color.Transparent, Color(0xE602080C))))
            )
            TopBar(state, actions, Modifier.align(Alignment.TopCenter))
            CenterControls(state, actions, Modifier.align(Alignment.Center))
            BottomBar(state, actions, focus, wide, Modifier.align(Alignment.BottomCenter))
        }
    }
    // TV: focus op de waterlijn als de OSD verschijnt
    LaunchedEffect(state.osdVisible, state.anyLayer) {
        if (state.isTv && state.osdVisible && !state.anyLayer) {
            delay(60)
            runCatching { focus.scrubber.requestFocus() }
        }
    }
}

@Composable
private fun TopBar(state: PlayerUiState, actions: PlayerActions, modifier: Modifier) {
    val meta = state.meta
    Row(
        modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (!state.isTv) {
            OsdIconButton(Icons.AutoMirrored.Rounded.ArrowBack, tr("Terug", "Back"), { actions.close() }, size = 44.dp, iconSize = 24.dp)
            Spacer(Modifier.width(10.dp))
        }
        Column(Modifier.weight(1f)) {
            Text(meta?.title?.ifBlank { null } ?: state.title, style = OsdText.title, maxLines = 1, overflow = TextOverflow.Ellipsis)
            meta?.subtitle?.let { Text(it, style = OsdText.sub, maxLines = 1, overflow = TextOverflow.Ellipsis) }
        }
        Column(horizontalAlignment = Alignment.End) {
            Text(clockNow(state.nowMs), style = OsdText.mono.copy(fontSize = 15.sp))
            TimeText.endsAtLabel(state.nowMs, state.durationMs, state.positionMs, state.speed)?.let {
                Text(it, style = OsdText.sub.copy(fontSize = 13.sp))
            }
        }
        if (!state.isTv) {
            Spacer(Modifier.width(12.dp))
            if (state.castAvailable) {
                CastButton(casting = state.castDevice != null)
                Spacer(Modifier.width(6.dp))
            }
            OsdIconButton(
                if (state.rotationLocked) Icons.Rounded.ScreenLockRotation else Icons.Rounded.ScreenRotation,
                if (state.rotationLocked) tr("Draaien vergrendeld, tik om vrij te geven", "Rotation locked, tap to unlock")
                else tr("Draait mee met je telefoon, tik om vast te zetten", "Rotates with your phone, tap to lock"),
                { actions.toggleRotationLock() }, size = 44.dp, iconSize = 22.dp,
                tint = if (state.rotationLocked) HaiColors.Biolicht else HaiColors.Schuim,
                background = if (state.rotationLocked) HaiColors.Biolicht.copy(alpha = 0.18f) else Color(0x3306121A),
            )
            Spacer(Modifier.width(6.dp))
            OsdIconButton(Icons.Rounded.Lock, tr("Vergrendelen", "Lock"), { state.locked = true; state.osdVisible = false; state.lockHint = true }, size = 44.dp, iconSize = 22.dp)
        }
    }
}

internal fun clockNow(nowMs: Long): String =
    TimeText.clock(Instant.ofEpochMilli(nowMs).atZone(ZoneId.systemDefault()).toLocalTime())

@Composable
private fun CenterControls(state: PlayerUiState, actions: PlayerActions, modifier: Modifier) {
    Row(modifier, verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(40.dp)) {
        OsdIconButton(Icons.Rounded.Replay10, tr("10 seconden terug", "Back 10 seconds"), { actions.seekBy(-10_000) }, size = 60.dp, iconSize = 34.dp)
        Box(contentAlignment = Alignment.Center) {
            OsdIconButton(
                if (state.isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                if (state.isPlaying) tr("Pauzeren", "Pause") else tr("Afspelen", "Play"),
                { actions.togglePlay() },
                // Halfdoorzichtig, zodat het beeld erachter zichtbaar blijft
                size = 80.dp, iconSize = 46.dp, background = HaiColors.Biolicht.copy(alpha = 0.55f), tint = HaiColors.Abyss,
            )
            if (state.isBuffering) CircularProgressIndicator(Modifier.size(92.dp), color = HaiColors.Schuim, strokeWidth = 2.dp)
        }
        OsdIconButton(Icons.Rounded.Forward10, tr("10 seconden vooruit", "Forward 10 seconds"), { actions.seekBy(10_000) }, size = 60.dp, iconSize = 34.dp)
    }
}

@Composable
private fun BottomBar(state: PlayerUiState, actions: PlayerActions, focus: PlayerFocus, wide: Boolean, modifier: Modifier) {
    Column(modifier.fillMaxWidth().padding(start = 20.dp, end = 20.dp, bottom = 10.dp)) {
        // TV: down from the waterline goes to the first button (Audio), not to whichever button sits under the fin
        Scrubber(state, actions, Modifier.focusRequester(focus.scrubber).focusProperties { down = focus.firstButton })
        TimesRow(state)
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
            // Iconen met bijschrift; het bijschrift toont de actuele waarde als die afwijkt
            OsdBarButton(Icons.Rounded.Audiotrack, "Audio", tr("Audiospoor en audiosync", "Audio track and audio sync"), { state.panel = Panel.AUDIO }, Modifier.focusRequester(focus.firstButton))
            OsdBarButton(Icons.Rounded.Subtitles, tr("Ondertitels", "Subtitles"),
                tr("Ondertitels kiezen en instellen", "Choose and adjust subtitles"), { state.panel = Panel.SUBTITLES }, active = state.currentSubtitle != null)
            state.quality?.let { q ->
                OsdBarButton(Icons.Rounded.HighQuality, if (q == Quality.ORIGINAL) tr("Kwaliteit", "Quality") else q.label,
                    tr("Kwaliteit kiezen", "Choose quality"), { state.panel = Panel.QUALITY }, active = q != Quality.ORIGINAL)
            }
            if (state.meta?.nextEpisode != null) OsdBarButton(Icons.Rounded.SkipNext, tr("Volgende", "Next"),
                tr("Volgende aflevering afspelen", "Play next episode"), { actions.playNext() })
            OsdBarButton(Icons.Rounded.MoreHoriz, tr("Meer", "More"), tr("Meer opties: snelheid, slaaptimer, beeld-in-beeld, speler", "More options: speed, sleep timer, picture-in-picture, player"),
                { state.panel = Panel.MORE }, active = state.sleepEndsAt != null || state.sleepAfterItem || state.speed != 1f)
            Spacer(Modifier.weight(1f))
            SignalStrip(state.signal, { state.panel = Panel.STATS }, Modifier.widthIn(max = if (wide) 520.dp else 260.dp), short = !wide)
        }
    }
}

internal fun speedLabel(s: Float): String = String.format(nl.haidonovan.haimedia.i18n.I18n.locale, if (s % 1f == 0f) "%.0f×" else if ((s * 10) % 1f == 0f) "%.1f×" else "%.2f×", s)

@Composable
private fun TimesRow(state: PlayerUiState) {
    val pos = state.shownPositionMs
    val seg = SegmentLogic.active(pos, state.segments)
    Row(Modifier.fillMaxWidth().padding(horizontal = 2.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(TimeText.timecode(pos), style = OsdText.mono)
        seg?.let {
            Text("  ·  " + it.kind.label.lowercase(), style = OsdText.monoSmall.copy(color = segmentColor(it.kind)))
        }
        Spacer(Modifier.weight(1f))
        if (state.durationMs > 0) Text(TimeText.timecode(-(state.durationMs - pos).coerceAtLeast(0)), style = OsdText.mono.copy(color = HaiColors.Nevel))
    }
}

internal fun segmentColor(k: SegmentKind): Color = when (k) {
    SegmentKind.INTRO, SegmentKind.RECAP -> HaiColors.Getij
    SegmentKind.OUTRO -> HaiColors.Nevel
    SegmentKind.PREVIEW, SegmentKind.COMMERCIAL -> HaiColors.Koraal
}

/** De waterlijn-scrubber: tik = zoeken, vasthouden/slepen = draaiknop met trickplay. */
@Composable
internal fun Scrubber(state: PlayerUiState, actions: PlayerActions, modifier: Modifier = Modifier, interactive: Boolean = true) {
    val dur = state.durationMs.coerceAtLeast(1)
    val target = state.shownPositionMs
    val progress by animateFloatAsState(state.positionMs.toFloat() / dur, tween(if (state.scrub != null) 0 else 260), label = "voortgang")
    val fin by animateFloatAsState(target.toFloat() / dur, tween(if (state.scrub != null) 0 else 260), label = "vin")
    val bands = remember(state.segments, dur) {
        state.segments.map { WaterBand(it.startMs.toFloat() / dur, it.endMs.toFloat() / dur, segmentColor(it.kind).copy(alpha = 0.85f)) }
    }
    val ticks = remember(state.chapterStarts, dur) { state.chapterStarts.map { it.toFloat() / dur } }
    val widthPx = remember { floatArrayOf(1f) }
    val focusShape = RoundedCornerShape(10.dp)
    Box(
        modifier
            .fillMaxWidth()
            .onSizeChanged { widthPx[0] = it.width.toFloat().coerceAtLeast(1f) }
            .then(if (interactive) Modifier
                .onFocusChanged { state.scrubberFocused = it.isFocused }
                .haiFocus(focusShape, 1f)
                .clip(focusShape)
                .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null, onClickLabel = tr("Afspelen/pauzeren", "Play/pause")) { actions.togglePlay() }
            else Modifier)
            .then(if (interactive && !state.isTv) Modifier.pointerInput(Unit) {
                awaitEachGesture {
                    val down = awaitFirstDown()
                    actions.scrubber.start(ScrubSource.BAR)
                    actions.scrubber.bar(down.position.x / widthPx[0])
                    down.consume()
                    while (true) {
                        val ev = awaitPointerEvent()
                        val c = ev.changes.firstOrNull { it.id == down.id } ?: break
                        if (!c.pressed) break
                        actions.scrubber.bar(c.position.x / widthPx[0])
                        c.consume()
                    }
                    actions.scrubber.end(commit = true)
                }
            } else Modifier)
            .padding(horizontal = 4.dp),
    ) {
        // De golf staat stil (bewegen leidde af); alleen de vin schuift mee met de tijd en volgt de golf
        WaterlineTrack(
            progress = progress,
            buffered = state.bufferedMs.toFloat() / dur,
            finAt = fin,
            ticks = ticks,
            bands = bands,
            height = 30.dp,
            amplitude = 2.dp,
            wavelength = 64.dp,
            finScale = if (state.scrub != null) 1.25f else 1f,
        )
    }
}

/** Smalle waterlijn als de OSD verborgen is maar er gezocht wordt (dubbeltik, D-pad, slepen). */
@Composable
private fun PeekBar(state: PlayerUiState, actions: PlayerActions) {
    val show = !state.osdVisible && !state.locked && (state.scrub != null || state.seekFeedback != null)
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.BottomCenter) {
        AnimatedVisibility(show, enter = fadeIn(tween(120)), exit = fadeOut(tween(400))) {
            Column(
                Modifier.fillMaxWidth()
                    .background(Brush.verticalGradient(listOf(Color.Transparent, Color(0xB302080C))))
                    .padding(start = 24.dp, end = 24.dp, bottom = 14.dp, top = 30.dp)
            ) {
                Scrubber(state, actions, interactive = false)
                TimesRow(state)
            }
        }
    }
}


// --- Draaiknop + trickplay ------------------------------------------------------------------

@Composable
private fun ScrubOverlay(state: PlayerUiState) {
    val scrub = state.scrub
    AnimatedVisibility(scrub != null, enter = fadeIn(tween(90)), exit = fadeOut(tween(200)), modifier = Modifier.fillMaxSize()) {
        BoxWithConstraints(Modifier.fillMaxSize()) {
            val s = state.scrub ?: return@BoxWithConstraints
            Dial(state, s, Modifier.align(Alignment.Center))
            // Trickplay rijst boven de waterlijn, op de plek van de vin
            val frame = state.trickFrame
            val dur = state.durationMs.coerceAtLeast(1)
            val fw = if (maxWidth < 600.dp) 168.dp else 224.dp
            val fh = fw * (1f / state.videoAspect.coerceIn(1f, 2.4f))
            val density = LocalDensity.current
            val x = with(density) {
                val total = maxWidth.toPx() - 48.dp.toPx()
                val cx = 24.dp.toPx() + total * (s.targetMs.toFloat() / dur)
                (cx - fw.toPx() / 2).coerceIn(8.dp.toPx(), maxWidth.toPx() - fw.toPx() - 8.dp.toPx()).roundToInt()
            }
            val bottomPad = if (state.osdVisible) 128.dp else 72.dp
            AnimatedVisibility(
                frame != null,
                enter = slideInVertically(spring(dampingRatio = 0.85f)) { it / 2 } + fadeIn(),
                exit = slideOutVertically { it / 2 } + fadeOut(),
                modifier = Modifier.align(Alignment.BottomStart).offset { IntOffset(x, 0) }.padding(bottom = bottomPad),
            ) {
                val f = state.trickFrame
                // Geen spoilers: beelden voorbij wat je al zag vervagen (bij een onbekeken aflevering)
                val hideFrame = state.meta?.hidesSpoilers() == true && s.targetMs > maxOf(state.furthestMs, s.startMs) + 15_000
                if (f != null) Image(
                    f, contentDescription = null, contentScale = ContentScale.Crop,
                    modifier = Modifier.width(fw).height(fh).clip(RoundedCornerShape(14.dp)).spoilerBlur(hideFrame)
                        .border(2.dp, HaiColors.Biolicht.copy(alpha = 0.8f), RoundedCornerShape(14.dp)),
                )
            }
        }
    }
}

/** Ronde draaiknop met rollende tijdcode; de schaal draait één rondje per minuut. */
@Composable
private fun Dial(state: PlayerUiState, s: Scrub, modifier: Modifier) {
    val rot = (s.targetMs % 60_000L) / 60_000f * 360f
    val delta = s.targetMs - s.startMs
    val chapter = state.meta?.chapters?.lastOrNull { it.startMs <= s.targetMs }
    Box(modifier.size(196.dp), contentAlignment = Alignment.Center) {
        Canvas(Modifier.fillMaxSize()) {
            // Schijf iets kleiner dan het vak: de vin zwemt over de rand en steekt erbuiten uit
            val r = size.minDimension / 2 - 12.dp.toPx()
            drawCircle(Color(0xD911252E), r)
            drawCircle(HaiColors.Biolicht.copy(alpha = 0.25f), r - 1.dp.toPx(), style = Stroke(1.5.dp.toPx()))
            rotate(-rot) {
                for (i in 0 until 60) {
                    val major = i % 10 == 0
                    val len = if (major) 12.dp.toPx() else 6.dp.toPx()
                    rotate(i * 6f) {
                        drawLine(
                            if (major) HaiColors.Schuim.copy(alpha = 0.8f) else HaiColors.Schuim.copy(alpha = 0.35f),
                            Offset(center.x, center.y - r + 8.dp.toPx()),
                            Offset(center.x, center.y - r + 8.dp.toPx() + len),
                            strokeWidth = if (major) 2.dp.toPx() else 1.dp.toPx(), cap = StrokeCap.Round,
                        )
                    }
                }
            }
            // Afgelegde afstand als boog over de rand (vooruit Biolicht, terug Koraal); één rondje = één minuut,
            // de vin zwemt aan de kop van de boog mee, in de zwemrichting
            val sweep = (delta / 60_000f * 360f).coerceIn(-359f, 359f)
            val color = if (delta >= 0) HaiColors.Biolicht else HaiColors.Koraal
            val ringW = 3.dp.toPx()
            drawCircle(HaiColors.Schuim.copy(alpha = 0.12f), r, style = Stroke(ringW))
            if (kotlin.math.abs(sweep) > 0.5f) drawArc(
                color, startAngle = -90f, sweepAngle = sweep, useCenter = false,
                topLeft = Offset(center.x - r, center.y - r), size = androidx.compose.ui.geometry.Size(r * 2, r * 2),
                style = Stroke(ringW, cap = StrokeCap.Round),
            )
            // Startpunt: klein streepje bovenaan
            drawLine(HaiColors.Schuim.copy(alpha = 0.6f), Offset(center.x, center.y - r - 5.dp.toPx()), Offset(center.x, center.y - r + 5.dp.toPx()),
                strokeWidth = 2.dp.toPx(), cap = StrokeCap.Round)
            rotate(sweep) {
                val base = Offset(center.x, center.y - r)
                // Vin naar achteren gespiegeld als je terugzoekt, zodat hij altijd vooruit "zwemt"
                scale(if (delta >= 0) 1f else -1f, 1f, pivot = base) {
                    drawFin(base, 13.dp.toPx(), color)
                }
            }
        }
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(TimeText.timecode(s.targetMs, forceHours = state.durationMs >= 3_600_000), style = OsdText.mono.copy(fontSize = 26.sp, lineHeight = 30.sp, fontWeight = FontWeight.SemiBold))
            Text(
                (if (delta >= 0) "+" else "") + TimeText.timecode(delta),
                style = OsdText.mono.copy(color = if (delta >= 0) HaiColors.Biolicht else HaiColors.Koraal, fontSize = 15.sp),
            )
            (chapter?.spoilerSafeName(state.meta) ?: s.stepLabel)?.let {
                Text(it, style = OsdText.sub.copy(fontSize = 12.sp), maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.widthIn(max = 150.dp).padding(top = 2.dp))
            }
        }
    }
}

// --- Feedback-lagen -------------------------------------------------------------------------

@Composable
private fun SeekFeedbackText(state: PlayerUiState) {
    val fb = state.seekFeedback
    LaunchedEffect(fb?.id) {
        if (fb != null) { delay(750); if (state.seekFeedback?.id == fb.id) state.seekFeedback = null }
    }
    BoxWithConstraints(Modifier.fillMaxSize()) {
        AnimatedVisibility(
            fb != null && state.scrub == null, enter = fadeIn(tween(80)), exit = fadeOut(tween(300)),
            modifier = Modifier.align(if ((fb?.side ?: 1) < 0) Alignment.CenterStart else Alignment.CenterEnd)
                .padding(horizontal = maxWidth * 0.12f),
        ) {
            val f = state.seekFeedback ?: return@AnimatedVisibility
            val secs = f.totalMs / 1000
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text((if (secs >= 0) "+" else "−") + "${kotlin.math.abs(secs)} s", style = OsdText.big)
                Text(if (secs >= 0) tr("vooruit", "forward") else tr("terug", "back"), style = OsdText.sub)
            }
        }
    }
}

@Composable
private fun LevelOverlay(state: PlayerUiState) {
    val lv = state.level
    LaunchedEffect(lv) {
        if (lv != null) { delay(900); if (state.level == lv) state.level = null }
    }
    Box(Modifier.fillMaxSize().padding(top = 40.dp), contentAlignment = Alignment.TopCenter) {
        AnimatedVisibility(lv != null, enter = fadeIn(tween(80)), exit = fadeOut(tween(250))) {
            val l = state.level ?: return@AnimatedVisibility
            Row(
                Modifier.clip(RoundedCornerShape(50)).background(Color(0xE611252E)).padding(horizontal = 18.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(if (l.kind == LevelKind.BRIGHTNESS) Icons.Rounded.BrightnessMedium else Icons.Rounded.VolumeUp, null, tint = HaiColors.Schuim, modifier = Modifier.size(22.dp))
                Spacer(Modifier.width(12.dp))
                WaterlineTrack(l.value, Modifier.width(160.dp), height = 16.dp, showFin = false, amplitude = 1.5.dp)
                Spacer(Modifier.width(12.dp))
                Text("${(l.value * 100).roundToInt()}%", style = OsdText.mono, modifier = Modifier.width(48.dp))
            }
        }
    }
}

@Composable
private fun ToastOverlay(state: PlayerUiState) {
    val t = state.toast
    LaunchedEffect(t) { if (t != null) { delay(1800); if (state.toast == t) state.toast = null } }
    Box(Modifier.fillMaxSize().padding(top = 90.dp), contentAlignment = Alignment.TopCenter) {
        AnimatedVisibility(t != null, enter = fadeIn(), exit = fadeOut()) {
            Text(
                state.toast ?: "", style = OsdText.button,
                modifier = Modifier.clip(RoundedCornerShape(50)).background(Color(0xE611252E)).padding(horizontal = 18.dp, vertical = 10.dp),
            )
        }
    }
}

@Composable
private fun LockOverlay(state: PlayerUiState) {
    if (!state.locked) return
    LaunchedEffect(state.lockHint) { if (state.lockHint) { delay(2500); state.lockHint = false } }
    Box(
        Modifier.fillMaxSize().clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) { state.lockHint = true },
        contentAlignment = Alignment.CenterStart,
    ) {
        AnimatedVisibility(state.lockHint, enter = fadeIn(), exit = fadeOut()) {
            Row(
                Modifier.padding(start = 40.dp).clip(RoundedCornerShape(50)).background(Color(0xE611252E))
                    .clickable { state.locked = false; state.lockHint = false; state.osdVisible = true; state.poke() }
                    .padding(horizontal = 18.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(Icons.Rounded.LockOpen, null, tint = HaiColors.Biolicht)
                Spacer(Modifier.width(10.dp))
                Text(tr("Tik om te ontgrendelen", "Tap to unlock"), style = OsdText.button)
            }
        }
    }
}

/** Rustige pauzelaag: titel, resterende tijd en eindtijd (geen spoilerbeeld). */
@Composable
private fun PauseOverlay(state: PlayerUiState) {
    val show = !state.isPlaying && !state.isBuffering && !state.osdVisible && state.scrub == null && !state.anyLayer && !state.locked && state.durationMs > 0
    AnimatedVisibility(show, enter = fadeIn(tween(600)), exit = fadeOut(tween(200)), modifier = Modifier.fillMaxSize()) {
        Box(Modifier.fillMaxSize().background(Brush.horizontalGradient(listOf(Color(0xD902080C), Color(0x6602080C), Color.Transparent)))) {
            Column(Modifier.align(Alignment.BottomStart).padding(start = 40.dp, bottom = 48.dp).widthIn(max = 520.dp)) {
                Text(tr("Gepauzeerd", "Paused"), style = OsdText.monoSmall.copy(color = HaiColors.Biolicht))
                Text(state.meta?.title?.ifBlank { null } ?: state.title, style = OsdText.big.copy(fontSize = 36.sp, lineHeight = 40.sp), maxLines = 2, overflow = TextOverflow.Ellipsis)
                state.meta?.subtitle?.let { Text(it, style = OsdText.sub.copy(fontSize = 16.sp)) }
                Spacer(Modifier.height(10.dp))
                val ends = TimeText.endsAtLabel(state.nowMs, state.durationMs, state.positionMs, state.speed)
                Text(listOfNotNull(TimeText.remainingLabel(state.durationMs, state.positionMs, state.speed), ends).joinToString("  ·  "), style = OsdText.mono.copy(fontSize = 15.sp))
                Spacer(Modifier.height(10.dp))
                WaterlineTrack(state.positionMs.toFloat() / state.durationMs.coerceAtLeast(1), Modifier.width(260.dp), height = 14.dp, showFin = false)
            }
        }
    }
}

// --- Segmentknop en volgende aflevering ----------------------------------------------------

@Composable
private fun SkipAndUpNext(state: PlayerUiState, actions: PlayerActions) {
    val seg = state.skipSegment
    val upNext = state.upNextStartedAt != null && state.meta?.nextEpisode != null
    val bottom = if (state.osdVisible) 132.dp else 36.dp
    Box(Modifier.fillMaxSize().padding(end = 24.dp, bottom = bottom), contentAlignment = Alignment.BottomEnd) {
        AnimatedVisibility(seg != null && !upNext && !state.locked, enter = fadeIn() + slideInVertically { it / 3 }, exit = fadeOut()) {
            val s = state.skipSegment ?: return@AnimatedVisibility
            val shape = RoundedCornerShape(50)
            // Op TV is deze knop "voorgefocust" zolang de OSD verborgen is: OK slaat over.
            val tvArmed = state.isTv && !state.osdVisible
            Text(
                SegmentLogic.buttonLabel(s, state.hasNext),
                style = OsdText.button.copy(color = HaiColors.Abyss, fontSize = 16.sp),
                modifier = Modifier
                    .haiFocus(shape)
                    .then(if (tvArmed) Modifier.border(2.dp, HaiColors.Schuim, shape) else Modifier)
                    .clip(shape)
                    .background(HaiColors.Schuim)
                    .clickable { actions.skipSegment() }
                    .padding(horizontal = 20.dp, vertical = 12.dp),
            )
        }
        AnimatedVisibility(upNext && !state.locked, enter = fadeIn() + slideInVertically { it / 3 }, exit = fadeOut()) {
            UpNextCard(state, actions)
        }
    }
}

@Composable
private fun UpNextCard(state: PlayerUiState, actions: PlayerActions) {
    val next = state.meta?.nextEpisode ?: return
    val started = state.upNextStartedAt ?: return
    val left = UpNext.secondsLeft(state.nowMs, started)
    Row(
        Modifier.widthIn(max = 420.dp).clip(RoundedCornerShape(24.dp)).background(Color(0xF211252E)).padding(14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(width = 128.dp, height = 72.dp).clip(RoundedCornerShape(14.dp)).background(HaiColors.Diep2)) {
            next.spoilerSafeImage()?.let { NetThumb(it, Modifier.fillMaxSize().spoilerBlur(next.hidesSpoilers())) }
        }
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f, fill = false)) {
            Text(tr("Volgende aflevering", "Next episode"), style = OsdText.monoSmall.copy(color = HaiColors.Biolicht))
            Text(next.spoilerSafeLine(), style = OsdText.title.copy(fontSize = 17.sp, lineHeight = 21.sp), maxLines = 2, overflow = TextOverflow.Ellipsis)
            Text(if (state.autoPlayNext && !state.sleepAfterItem) tr("Begint over $left s", "Starts in $left s") else tr("Automatisch afspelen staat uit", "Autoplay is off"), style = OsdText.sub.copy(fontSize = 13.sp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(top = 8.dp)) {
                OsdChip(tr("Nu kijken", "Watch now"), true, { actions.playNext() })
                OsdChip(tr("Blijf kijken", "Keep watching"), false, { state.upNextDismissed = true; state.upNextStartedAt = null })
            }
        }
        if (state.autoPlayNext && !state.sleepAfterItem) {
            Spacer(Modifier.width(10.dp))
            Box(Modifier.size(34.dp), contentAlignment = Alignment.Center) {
                Canvas(Modifier.fillMaxSize()) {
                    drawArc(HaiColors.Biolicht, -90f, 360f * left / UpNext.COUNTDOWN_S, false, style = Stroke(3.dp.toPx(), cap = StrokeCap.Round))
                }
                Text("$left", style = OsdText.mono)
            }
        }
    }
}

/** Kleine netwerkafbeelding (Coil). */
@Composable
internal fun NetThumb(url: String, modifier: Modifier) {
    coil3.compose.AsyncImage(model = url, contentDescription = null, contentScale = ContentScale.Crop, modifier = modifier)
}

