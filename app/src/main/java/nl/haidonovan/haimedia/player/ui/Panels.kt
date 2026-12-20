package nl.haidonovan.haimedia.player.ui

import nl.haidonovan.haimedia.i18n.tr
import nl.haidonovan.haimedia.i18n.plural

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import nl.haidonovan.haimedia.BuildConfig
import nl.haidonovan.haimedia.data.ChapterMark
import nl.haidonovan.haimedia.player.Quality
import nl.haidonovan.haimedia.player.SubtitleBackground
import nl.haidonovan.haimedia.player.SubtitleColor
import nl.haidonovan.haimedia.player.SubtitleSettings
import nl.haidonovan.haimedia.player.SubtitleSize
import nl.haidonovan.haimedia.player.osd.SegmentKind
import nl.haidonovan.haimedia.player.osd.TimeText
import nl.haidonovan.haimedia.ui.HaiColors
import nl.haidonovan.haimedia.ui.Spoilers
import nl.haidonovan.haimedia.ui.hidesSpoilers
import nl.haidonovan.haimedia.ui.spoilerBlur
import nl.haidonovan.haimedia.ui.spoilerSafeLine
import nl.haidonovan.haimedia.ui.spoilerSafeImage
import nl.haidonovan.haimedia.ui.spoilerSafeName
import nl.haidonovan.haimedia.ui.diepte.WaterlineTrack

val SPEEDS = listOf(0.5f, 0.75f, 1f, 1.25f, 1.5f, 1.75f, 2f)

// --- Zijpanelen -----------------------------------------------------------------------------

@Composable
internal fun SidePanels(state: PlayerUiState, actions: PlayerActions, focus: PlayerFocus, maxWidth: Dp) {
    val panel = state.panel
    // Sync: a small panel in the top corner without dimming, so the subtitles you're syncing stay in view
    val compact = panel == Panel.SUBTITLE_SYNC
    Box(Modifier.fillMaxSize()) {
        if (panel != null && !compact) Box(
            Modifier.fillMaxSize().background(Color(0x5502080C))
                .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) { state.panel = null }
        )
        AnimatedVisibility(
            panel != null,
            enter = slideInHorizontally(tween(220)) { it / 3 } + fadeIn(tween(180)),
            exit = slideOutHorizontally(tween(180)) { it / 3 } + fadeOut(tween(150)),
            modifier = Modifier.align(if (compact) Alignment.TopEnd else Alignment.CenterEnd),
        ) {
            val p = state.panel ?: return@AnimatedVisibility
            val width = when {
                compact -> 450.dp.coerceAtMost(maxWidth - 24.dp)
                maxWidth < 700.dp -> (maxWidth * 0.62f).coerceAtLeast(300.dp).coerceAtMost(maxWidth - 24.dp)
                else -> 420.dp
            }
            Column(
                Modifier.padding(12.dp).width(width).then(if (compact) Modifier else Modifier.fillMaxHeight())
                    .clip(RoundedCornerShape(24.dp)).background(Color(0xF511252E))
                    .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) {}
                    .padding(start = 20.dp, end = 12.dp, top = 14.dp, bottom = 14.dp)
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(panelTitle(p), style = OsdText.title, modifier = Modifier.weight(1f))
                    // Subtitles: "Sync" as a small accent-coloured text button next to the title (not in the list,
                    // so the first focus stays on the languages)
                    // Only when subtitles are on (nothing to sync otherwise), with room between it and the close button
                    if (p == Panel.SUBTITLES && state.currentSubtitle != null) {
                        val shape = RoundedCornerShape(50)
                        Text(
                            tr("Sync", "Sync"), maxLines = 1,
                            style = OsdText.button.copy(color = HaiColors.Biolicht),
                            modifier = Modifier.haiFocus(shape).clip(shape)
                                .clickable { state.osdVisible = false; state.panel = Panel.SUBTITLE_SYNC }
                                .padding(horizontal = 12.dp, vertical = 8.dp),
                        )
                        if (!state.isTv) Spacer(Modifier.width(20.dp))
                    }
                    if (!state.isTv) OsdIconButton(Icons.Rounded.Close, tr("Sluiten", "Close"), { state.panel = null }, size = 40.dp, iconSize = 22.dp)
                }
                Spacer(Modifier.height(8.dp))
                Column(Modifier.weight(1f, fill = !compact).verticalScroll(rememberScrollState()).padding(end = 8.dp)) {
                    when (p) {
                        Panel.AUDIO -> AudioPanel(state, actions, focus)
                        Panel.SUBTITLES -> SubtitlePanel(state, actions, focus)
                        Panel.SUBTITLE_STYLE -> SubtitleStylePanel(state, actions, focus)
                        Panel.SUBTITLE_SYNC -> SubtitleSyncPanel(state, actions, focus)
                        Panel.QUALITY -> QualityPanel(state, actions, focus)
                        Panel.SPEED -> SpeedPanel(state, actions, focus)
                        Panel.CHAPTERS -> ChaptersPanel(state, actions, focus)
                        Panel.MORE -> MorePanel(state, actions, focus)
                        Panel.STATS -> StatsPanel(state, focus)
                    }
                }
            }
            LaunchedEffect(p) { delay(80); runCatching { focus.panel.requestFocus() } }
        }
    }
}

private fun panelTitle(p: Panel) = when (p) {
    Panel.AUDIO -> "Audio"
    Panel.SUBTITLES -> tr("Ondertitels", "Subtitles")
    Panel.SUBTITLE_STYLE -> tr("Ondertitelstijl", "Subtitle style")
    Panel.SUBTITLE_SYNC -> tr("Ondertitels synchroniseren", "Subtitle sync")
    Panel.QUALITY -> tr("Kwaliteit", "Quality")
    Panel.SPEED -> tr("Snelheid", "Speed")
    Panel.CHAPTERS -> tr("Hoofdstukken", "Chapters")
    Panel.MORE -> tr("Meer", "More")
    Panel.STATS -> tr("Afspeelinfo", "Playback info")
}

/** Keuzeregel met vinkje. */
@Composable
private fun ChoiceRow(label: String, detail: String?, selected: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val shape = RoundedCornerShape(14.dp)
    Row(
        modifier.fillMaxWidth().haiFocus(shape, 1.02f).clip(shape)
            .background(if (selected) HaiColors.Diep2 else Color.Transparent)
            .clickable(onClick = onClick).padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(label, style = OsdText.button.copy(color = if (selected) HaiColors.Biolicht else HaiColors.Schuim), maxLines = 2, overflow = TextOverflow.Ellipsis)
            detail?.let { Text(it, style = OsdText.monoSmall.copy(color = HaiColors.Nevel)) }
        }
        if (selected) Icon(Icons.Rounded.Check, null, tint = HaiColors.Biolicht, modifier = Modifier.size(20.dp))
    }
}

@Composable
private fun SectionLabel(text: String) {
    Text(text.uppercase(), style = OsdText.monoSmall.copy(color = HaiColors.Nevel), modifier = Modifier.padding(top = 14.dp, bottom = 6.dp))
}

@Composable
private fun AudioPanel(state: PlayerUiState, actions: PlayerActions, focus: PlayerFocus) {
    if (state.audioTracks.isEmpty()) Text(tr("Geen audiosporen bekend", "No audio tracks known"), style = OsdText.sub)
    state.audioTracks.forEachIndexed { i, t ->
        ChoiceRow(t.label, t.detail, t.index == state.currentAudio, { t.index?.let(actions::selectAudio) },
            if (i == 0) Modifier.focusRequester(focus.panel) else Modifier)
    }
    SectionLabel("Sync")
    SyncStepper(tr("Audio-vertraging (geluid later = +)", "Audio delay (sound later = +)"), state.sync.audioDelayMs, { actions.setSync(state.sync.copy(audioDelayMs = it.coerceIn(-5_000, 5_000))) })
    Text(syncNote(state), style = OsdText.sub.copy(fontSize = 12.sp), modifier = Modifier.padding(top = 8.dp))
}

@Composable
private fun SubtitlePanel(state: PlayerUiState, actions: PlayerActions, focus: PlayerFocus) {
    ChoiceRow(tr("Uit", "Off"), null, state.currentSubtitle == null, { actions.selectSubtitle(null) }, Modifier.focusRequester(focus.panel))
    state.subtitleTracks.forEach { t ->
        ChoiceRow(t.label, t.detail, t.index == state.currentSubtitle, { actions.selectSubtitle(t.index) })
    }
    // Style and sync open their own screens, so the first focus here is always the language list (Sync: header button)
    ChoiceRow(tr("Stijl…", "Style…"), styleSummary(state.subtitleStyle), false, { state.panel = Panel.SUBTITLE_STYLE })
}

private fun signedMs(ms: Int) = (if (ms > 0) "+" else "") + "$ms ms"


/** Subtitle sync: tap twice (line appears / line heard), then fine-tune with the stepper. */
@Composable
private fun SubtitleSyncPanel(state: PlayerUiState, actions: PlayerActions, focus: PlayerFocus) {
    var seenAt by remember { mutableStateOf<Long?>(null) }
    var heardAt by remember { mutableStateOf<Long?>(null) }
    var shifted by remember { mutableStateOf<Int?>(null) }
    fun tapped() {
        val seen = seenAt ?: return
        val heard = heardAt ?: return
        // Both taps carry the same reaction time, so the difference is the real offset. Subtitles shown before the
        // line is spoken (seen < heard) → show them later (+).
        val before = state.sync.subtitleOffsetMs
        val after = (before + (heard - seen).toInt()).coerceIn(-10_000, 10_000)
        actions.setSync(state.sync.copy(subtitleOffsetMs = after))
        shifted = after - before
        seenAt = null; heardAt = null
    }
    // A half-done measurement is forgotten after 20 s (the next line will be a different one)
    LaunchedEffect(seenAt, heardAt) {
        if ((seenAt == null) != (heardAt == null)) { delay(20_000); seenAt = null; heardAt = null }
    }
    Text(
        tr("Tik als een zin in beeld komt, en als je hem hoort. Volgorde maakt niet uit.",
            "Tap when a line appears, and when you hear it. Either order."),
        style = OsdText.sub.copy(fontSize = 13.sp),
    )
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(top = 10.dp)) {
        OsdChip((if (seenAt != null) "✓ " else "") + tr("Zin verschijnt", "Line appears"), seenAt != null,
            { seenAt = actions.exactPositionMs(); shifted = null; tapped() }, Modifier.focusRequester(focus.panel))
        OsdChip((if (heardAt != null) "✓ " else "") + tr("Ik hoor hem", "I hear it"), heardAt != null,
            { heardAt = actions.exactPositionMs(); shifted = null; tapped() })
    }
    val waiting = when {
        seenAt != null -> tr("Tik nu op \"Ik hoor hem\" zodra de zin wordt uitgesproken.", "Now tap \"I hear it\" when the line is spoken.")
        heardAt != null -> tr("Tik nu op \"Zin verschijnt\" zodra de zin in beeld komt.", "Now tap \"Line appears\" when the line shows up.")
        else -> null
    }
    waiting?.let { Text(it, style = OsdText.sub.copy(fontSize = 12.sp, color = HaiColors.Biolicht), modifier = Modifier.padding(top = 8.dp)) }
    shifted?.let {
        Text(if (it == 0) tr("Liep al gelijk.", "Already in sync.") else tr("Verschoven met ${signedMs(it)}.", "Shifted by ${signedMs(it)}."),
            style = OsdText.sub.copy(fontSize = 12.sp, color = HaiColors.Biolicht), modifier = Modifier.padding(top = 8.dp))
    }
    SectionLabel(tr("Fijn afstellen", "Fine-tune"))
    SyncStepper(tr("Ondertitels verschuiven (later = +)", "Shift subtitles (later = +)"), state.sync.subtitleOffsetMs, { actions.setSync(state.sync.copy(subtitleOffsetMs = it.coerceIn(-10_000, 10_000))); shifted = null }, small = 50, large = 250)
    Text(syncNote(state), style = OsdText.sub.copy(fontSize = 12.sp), modifier = Modifier.padding(top = 8.dp))
}

private fun styleSummary(s: SubtitleSettings) =
    if (s.useSystemStyle) tr("systeeminstellingen", "system settings") else listOf(s.size.label, s.color.label, s.background.label).joinToString(" · ").lowercase()

/** Grootte en stijl van ondertitels, live toegepast (dezelfde instellingen als onder Ik → Ondertitels). */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SubtitleStylePanel(state: PlayerUiState, actions: PlayerActions, focus: PlayerFocus) {
    val s = state.subtitleStyle
    ChoiceRow(tr("Gebruik systeeminstellingen", "Use system settings"), tr("Android → Toegankelijkheid → Ondertiteling", "Android → Accessibility → Captions"), s.useSystemStyle,
        { actions.setSubtitleStyle(s.copy(useSystemStyle = !s.useSystemStyle)) }, Modifier.focusRequester(focus.panel))
    if (!s.useSystemStyle) {
        SectionLabel(tr("Grootte", "Size"))
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            SubtitleSize.entries.forEach { z -> OsdChip(z.label, s.size == z, { actions.setSubtitleStyle(s.copy(size = z)) }) }
        }
        SectionLabel(tr("Tekstkleur", "Text colour"))
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            SubtitleColor.entries.forEach { c -> OsdChip(c.label, s.color == c, { actions.setSubtitleStyle(s.copy(color = c)) }) }
        }
        SectionLabel(tr("Achtergrond", "Background"))
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            SubtitleBackground.entries.forEach { b -> OsdChip(b.label, s.background == b, { actions.setSubtitleStyle(s.copy(background = b)) }) }
        }
    }
    Text(tr("ASS-ondertitels houden hun eigen opmaak; alleen de grootte schaalt mee.", "ASS subtitles keep their own styling; only the size scales."), style = OsdText.sub.copy(fontSize = 12.sp), modifier = Modifier.padding(top = 14.dp))
    ChoiceRow(tr("← Terug naar ondertitels", "← Back to subtitles"), null, false, { state.panel = Panel.SUBTITLES }, Modifier.padding(top = 8.dp))
}

/** Kwaliteit voor deze sessie; de standaard staat onder Ik → Afspelen. */
@Composable
private fun QualityPanel(state: PlayerUiState, actions: PlayerActions, focus: PlayerFocus) {
    val current = state.quality
    val choices = state.qualityChoices.ifEmpty { Quality.entries.toList() }
    // Dataverbruik per uur alleen tonen als je nu op mobiele data zit
    val ctx = androidx.compose.ui.platform.LocalContext.current
    val mobile = androidx.compose.runtime.remember { nl.haidonovan.haimedia.player.Network.isOnMobileData(ctx) }
    choices.forEach { q ->
        ChoiceRow(q.label, q.detail(showData = mobile), q == current, { actions.selectQuality(q) },
            if (q == current || (current !in choices && q == Quality.ORIGINAL)) Modifier.focusRequester(focus.panel) else Modifier)
    }
    state.sourceLabel?.let { Text(tr("Bron: $it", "Source: $it"), style = OsdText.monoSmall.copy(color = HaiColors.Nevel), modifier = Modifier.padding(top = 12.dp)) }
    Text(tr("Geldt voor deze keer kijken. De standaard (thuis en mobiel) stel je in onder Ik → Afspelen.", "Applies to this viewing. Set the default (home and mobile) under Me → Playback."),
        style = OsdText.sub.copy(fontSize = 12.sp), modifier = Modifier.padding(top = 8.dp))
}

private fun syncNote(state: PlayerUiState) =
    if (state.meta?.isEpisode == true) tr("Onthouden voor deze serie.", "Remembered for this show.") else tr("Onthouden voor deze film.", "Remembered for this movie.")

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SpeedPanel(state: PlayerUiState, actions: PlayerActions, focus: PlayerFocus) {
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        SPEEDS.forEach { s ->
            OsdChip(speedLabel(s), state.speed == s, { actions.setSpeed(s) },
                if (s == state.speed) Modifier.focusRequester(focus.panel) else Modifier, mono = true)
        }
    }
    TimeText.endsAtLabel(state.nowMs, state.durationMs, state.positionMs, state.speed)?.let {
        Text(tr("Bij deze snelheid: $it", "At this speed: $it"), style = OsdText.sub, modifier = Modifier.padding(top = 14.dp))
    }
}

@Composable
private fun ChaptersPanel(state: PlayerUiState, actions: PlayerActions, focus: PlayerFocus) {
    val chapters = state.meta?.chapters.orEmpty()
    val current = chapters.lastOrNull { it.startMs <= state.positionMs }
    val meta = state.meta
    if (meta != null && meta.hidesSpoilers()) {
        OsdChip(tr("Toon namen en beelden", "Show names and images"), false, { Spoilers.reveal(meta.itemId) }, Modifier.padding(bottom = 6.dp))
    }
    chapters.forEachIndexed { i, c ->
        val shape = RoundedCornerShape(14.dp)
        Row(
            Modifier.fillMaxWidth().then(if (c == current || (current == null && i == 0)) Modifier.focusRequester(focus.panel) else Modifier)
                .haiFocus(shape, 1.02f).clip(shape)
                .background(if (c == current) HaiColors.Diep2 else Color.Transparent)
                .clickable { actions.seekTo(c.startMs); state.panel = null }
                .padding(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            ChapterThumb(c, Modifier.width(96.dp).aspectRatio(16f / 9f), meta?.hidesSpoilers() == true)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(c.spoilerSafeName(meta), style = OsdText.button.copy(color = if (c == current) HaiColors.Biolicht else HaiColors.Schuim), maxLines = 2, overflow = TextOverflow.Ellipsis)
                Text(TimeText.timecode(c.startMs), style = OsdText.monoSmall.copy(color = HaiColors.Nevel))
            }
        }
    }
}

@Composable
private fun ChapterThumb(c: ChapterMark, modifier: Modifier, hide: Boolean) {
    Box(modifier.clip(RoundedCornerShape(10.dp)).background(HaiColors.Diep2), contentAlignment = Alignment.Center) {
        if (c.imageUrl != null) NetThumb(if (hide) Spoilers.lowRes(c.imageUrl)!! else c.imageUrl, Modifier.fillMaxSize().spoilerBlur(hide))
        else Text("${c.index + 1}", style = OsdText.mono.copy(color = HaiColors.Nevel))
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun MorePanel(state: PlayerUiState, actions: PlayerActions, focus: PlayerFocus) {
    // Snelheid staat sinds 0.14.1 niet meer in de onderbalk (te vol), maar hier bovenaan
    SectionLabel(tr("Snelheid", "Speed"))
    ChoiceRow(tr("Afspeelsnelheid", "Playback speed"), if (state.speed != 1f) speedLabel(state.speed) else tr("Normaal", "Normal"), state.speed != 1f, { state.panel = Panel.SPEED })
    SectionLabel(tr("Slaaptimer", "Sleep timer"))
    val sleepLeft = state.sleepEndsAt?.let { ((it - state.nowMs) / 60_000).coerceAtLeast(0) + 1 }
    if (sleepLeft != null) Text(tr("Pauzeert over ± $sleepLeft min", "Pauses in ± $sleepLeft min"), style = OsdText.sub)
    if (state.sleepAfterItem) Text(tr("Stopt na dit item", "Stops after this item"), style = OsdText.sub)
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(top = 6.dp)) {
        OsdChip(tr("Uit", "Off"), state.sleepEndsAt == null && !state.sleepAfterItem, { actions.setSleep(null) }, Modifier.focusRequester(focus.panel))
        listOf(15, 30, 45, 60, 90).forEach { m -> OsdChip("$m min", false, { actions.setSleep(m) }) }
        OsdChip(if (state.meta?.isEpisode == true) tr("Einde aflevering", "End of episode") else tr("Einde film", "End of movie"), state.sleepAfterItem, { actions.setSleep(null, afterItem = true) })
    }
    // Hoofdstukken: weinig gebruikt, dus niet meer in de onderbalk; de streepjes op de tijdbalk blijven
    if (state.chapterStarts.isNotEmpty()) {
        SectionLabel(tr("Hoofdstukken", "Chapters"))
        ChoiceRow(tr("Naar een hoofdstuk", "Go to a chapter"), plural(state.chapterStarts.size, "hoofdstuk", "hoofdstukken", "chapter", "chapters"), false, { state.panel = Panel.CHAPTERS })
    }
    SectionLabel(tr("Speler", "Player"))
    state.engine?.let { e -> Text(tr("Speelt nu met ${e.label}", "Now playing with ${e.label}"), style = OsdText.sub) }
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(top = 6.dp)) {
        nl.haidonovan.haimedia.player.EngineChoice.entries.forEach { c ->
            OsdChip(c.label, state.engineChoice == c, { actions.selectEngine(c) })
        }
    }
    SectionLabel(tr("Beeld", "Picture"))
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        OsdChip(tr("Passend", "Fit"), !state.zoom, { actions.setZoom(false) })
        OsdChip(tr("Vullen", "Fill"), state.zoom, { actions.setZoom(true) })
        if (!state.isTv) OsdChip(tr("Beeld-in-beeld", "Picture-in-picture"), false, { state.panel = null; actions.enterPip() })
    }
    SectionLabel(tr("Automatisch overslaan", "Skip automatically"))
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        listOf(SegmentKind.INTRO, SegmentKind.RECAP, SegmentKind.OUTRO, SegmentKind.PREVIEW, SegmentKind.COMMERCIAL).forEach { k ->
            val on = k in state.autoSkip
            OsdChip((if (on) "✓ " else "") + k.label, on, { actions.setAutoSkip(k, !on) })
        }
    }
    SectionLabel(tr("Volgende aflevering", "Next episode"))
    ChoiceRow(tr("Automatisch afspelen na aftellen", "Autoplay after countdown"), null, state.autoPlayNext, { actions.setAutoPlayNext(!state.autoPlayNext) })
    SectionLabel("Info")
    ChoiceRow(tr("Afspeelinfo", "Playback info"), tr("waarom het zo speelt", "why it plays this way"), false, { state.panel = Panel.STATS })
    if (BuildConfig.DEBUG) {
        SectionLabel("Test (debug)")
        ChoiceRow(tr("Nep-segmenten en hoofdstukken", "Fake segments and chapters"), tr("intro 0:20–1:20, aftiteling laatste 90 s", "intro 0:20–1:20, credits last 90 s"), false, { actions.loadDebugSegments(); state.panel = null })
        ChoiceRow(tr("Nep-decoderfout (Media3)", "Fake decoder error (Media3)"), tr("test de terugval naar mpv", "test the fallback to mpv"), false, { actions.simulateDecoderError(); state.panel = null })
    }
}

/** Afspeelinfo in Diepte: signaalpad bovenaan, data in Mono, past op een telefoon. */
@Composable
private fun StatsPanel(state: PlayerUiState, focus: PlayerFocus) {
    SignalStrip(state.signal, {}, Modifier.focusRequester(focus.panel))
    Spacer(Modifier.height(8.dp))
    val (data, why) = state.statsText.split("\n\n", limit = 2).let { it[0] to it.getOrNull(1) }
    Text(data, style = OsdText.mono.copy(fontSize = 12.sp, lineHeight = 17.sp))
    if (why != null) {
        Spacer(Modifier.height(12.dp))
        Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(Color(0x26FF8A7A)).padding(12.dp)) {
            Text(why, style = OsdText.sub.copy(color = HaiColors.Schuim, fontSize = 13.sp, lineHeight = 18.sp))
        }
    }
}

// --- TV: infokaart (omhoog) ----------------------------------------------------------------

@Composable
internal fun InfoCard(state: PlayerUiState, actions: PlayerActions, focus: PlayerFocus) {
    LaunchedEffect(state.infoCard, state.interaction) {
        if (state.infoCard) { delay(7_000); state.infoCard = false }
    }
    Box(Modifier.fillMaxSize().padding(28.dp), contentAlignment = Alignment.TopStart) {
        AnimatedVisibility(state.infoCard && state.panel == null, enter = fadeIn() + slideInVertically { -it / 4 }, exit = fadeOut() + slideOutVertically { -it / 4 }) {
            Column(Modifier.width(520.dp).clip(RoundedCornerShape(24.dp)).background(Color(0xEB11252E)).padding(20.dp)) {
                Text(state.meta?.title?.ifBlank { null } ?: state.title, style = OsdText.title.copy(fontSize = 26.sp, lineHeight = 30.sp), maxLines = 2, overflow = TextOverflow.Ellipsis)
                state.meta?.subtitle?.let { Text(it, style = OsdText.sub.copy(fontSize = 15.sp)) }
                Spacer(Modifier.height(10.dp))
                Text(
                    listOfNotNull(clockNow(state.nowMs), TimeText.endsAtLabel(state.nowMs, state.durationMs, state.positionMs, state.speed), TimeText.remainingLabel(state.durationMs, state.positionMs, state.speed)).joinToString("  ·  "),
                    style = OsdText.mono,
                )
                Spacer(Modifier.height(8.dp))
                WaterlineTrack(state.positionMs.toFloat() / state.durationMs.coerceAtLeast(1), height = 18.dp, showFin = true, buffered = state.bufferedMs.toFloat() / state.durationMs.coerceAtLeast(1))
                Spacer(Modifier.height(8.dp))
                SignalStrip(state.signal, { state.panel = Panel.STATS }, Modifier.focusRequester(focus.infoCard))
            }
            LaunchedEffect(Unit) { delay(80); runCatching { focus.infoCard.requestFocus() } }
        }
    }
}

// --- Onder water ---------------------------------------------------------------------------

private enum class Tab(private val nl: String, private val en: String) {
    CHAPTERS(tr("Hoofdstukken", "Chapters"), "Chapters"), EPISODES(tr("Afleveringen", "Episodes"), "Episodes"), TRACKS(tr("Audio & ondertitels", "Audio & subtitles"), "Audio & subtitles"), CAST("Cast", "Cast");
    val label: String get() = tr(nl, en)
}

/**
 * "Onder water": de video krimpt naar boven en speelt door; hieronder hoofdstukken, afleveringen,
 * sporen en cast. Omhoog vegen of Terug = boven komen.
 */
@Composable
internal fun OnderWater(state: PlayerUiState, actions: PlayerActions, focus: PlayerFocus, modifier: Modifier) {
    val meta = state.meta
    val tabs = buildList {
        if (meta?.chapters?.isNotEmpty() == true) add(Tab.CHAPTERS)
        if (meta?.episodes?.isNotEmpty() == true) add(Tab.EPISODES)
        add(Tab.TRACKS)
        if (meta?.cast?.isNotEmpty() == true) add(Tab.CAST)
    }
    var sel by rememberSaveable { mutableIntStateOf(0) }
    val tab = tabs.getOrElse(sel) { tabs.first() }
    Column(
        modifier.background(androidx.compose.ui.graphics.Brush.verticalGradient(listOf(Color(0xFF0A1B25), HaiColors.Abyss)))
            .padding(top = 6.dp)
    ) {
        WaterlineTrack(state.positionMs.toFloat() / state.durationMs.coerceAtLeast(1), height = 14.dp, showFin = true, modifier = Modifier.padding(horizontal = 20.dp))
        Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(meta?.title?.ifBlank { null } ?: state.title, style = OsdText.title.copy(fontSize = 18.sp), maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(
                    listOfNotNull(TimeText.timecode(state.positionMs), TimeText.endsAtLabel(state.nowMs, state.durationMs, state.positionMs, state.speed)).joinToString("  ·  "),
                    style = OsdText.monoSmall.copy(color = HaiColors.Nevel),
                )
            }
            tabs.forEachIndexed { i, t ->
                OsdChip(t.label, i == sel, { sel = i }, (if (i == 0) Modifier.focusRequester(focus.onderWater) else Modifier).padding(start = 6.dp))
            }
        }
        Box(Modifier.fillMaxWidth().weight(1f)) {
            when (tab) {
                Tab.CHAPTERS -> LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    items(meta?.chapters.orEmpty()) { c ->
                        val current = meta?.chapters?.lastOrNull { it.startMs <= state.positionMs } == c
                        UnderCard(c.spoilerSafeName(meta), TimeText.timecode(c.startMs), current, { actions.seekTo(c.startMs) }) {
                            ChapterThumb(c, Modifier.fillMaxSize(), meta?.hidesSpoilers() == true)
                        }
                    }
                }
                Tab.EPISODES -> LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    items(meta?.episodes.orEmpty()) { e ->
                        UnderCard(e.spoilerSafeLine(), e.runtimeMs?.let { "${it / 60_000} min" } ?: "", e.isCurrent, { if (!e.isCurrent) actions.playEpisode(e.id) }) {
                            Box(Modifier.fillMaxSize().background(HaiColors.Diep2)) {
                                e.spoilerSafeImage()?.let { NetThumb(it, Modifier.fillMaxSize().spoilerBlur(e.hidesSpoilers())) }
                                if (e.playedFraction > 0f) WaterlineTrack(e.playedFraction, Modifier.align(Alignment.BottomCenter).padding(horizontal = 6.dp), height = 8.dp, amplitude = 0.7.dp)
                            }
                        }
                    }
                }
                Tab.TRACKS -> Row(Modifier.fillMaxSize().padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                    Column(Modifier.weight(1f).verticalScroll(rememberScrollState())) {
                        SectionLabel("Audio")
                        state.audioTracks.forEach { t -> ChoiceRow(t.label, t.detail, t.index == state.currentAudio, { t.index?.let(actions::selectAudio) }) }
                    }
                    Column(Modifier.weight(1f).verticalScroll(rememberScrollState())) {
                        SectionLabel(tr("Ondertitels", "Subtitles"))
                        ChoiceRow(tr("Uit", "Off"), null, state.currentSubtitle == null, { actions.selectSubtitle(null) })
                        state.subtitleTracks.forEach { t -> ChoiceRow(t.label, t.detail, t.index == state.currentSubtitle, { actions.selectSubtitle(t.index) }) }
                    }
                }
                Tab.CAST -> LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                    items(meta?.cast.orEmpty()) { p ->
                        Column(Modifier.width(96.dp).padding(top = 8.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                            Box(Modifier.size(72.dp).clip(CircleShape).background(HaiColors.Diep2), contentAlignment = Alignment.Center) {
                                if (p.imageUrl != null) NetThumb(p.imageUrl, Modifier.fillMaxSize())
                                else Text(p.name.take(1), style = OsdText.title)
                            }
                            Text(p.name, style = OsdText.button.copy(fontSize = 13.sp), maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 6.dp))
                            p.role?.let { Text(it, style = OsdText.sub.copy(fontSize = 11.sp), maxLines = 1, overflow = TextOverflow.Ellipsis) }
                        }
                    }
                }
            }
        }
    }
    LaunchedEffect(Unit) { delay(120); runCatching { focus.onderWater.requestFocus() } }
}

@Composable
private fun UnderCard(title: String, meta: String, current: Boolean, onClick: () -> Unit, image: @Composable () -> Unit) {
    val shape = RoundedCornerShape(18.dp)
    Column(Modifier.width(200.dp).padding(top = 6.dp)) {
        Box(
            Modifier.fillMaxWidth().aspectRatio(16f / 9f).haiFocus(shape).clip(shape).clickable(onClick = onClick)
        ) {
            image()
            if (current) Box(Modifier.align(Alignment.TopStart).padding(8.dp).clip(RoundedCornerShape(50)).background(HaiColors.Biolicht).padding(horizontal = 8.dp, vertical = 2.dp)) {
                Text(tr("NU", "NOW"), style = OsdText.monoSmall.copy(color = HaiColors.Abyss))
            }
        }
        Text(title, style = OsdText.button.copy(fontSize = 14.sp, color = if (current) HaiColors.Biolicht else HaiColors.Schuim), maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 6.dp))
        if (meta.isNotBlank()) Text(meta, style = OsdText.monoSmall.copy(color = HaiColors.Nevel))
    }
}
