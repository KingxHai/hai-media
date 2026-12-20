package nl.haidonovan.haimedia.player.ui

import nl.haidonovan.haimedia.i18n.tr

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import nl.haidonovan.haimedia.player.SubtitleBackground
import nl.haidonovan.haimedia.player.SubtitleSettings
import nl.haidonovan.haimedia.ui.HaiColors

/** Eén keuze in een [ChoiceDialog]. */
data class Choice<T>(val value: T, val label: String, val detail: String? = null)

/** Keuzelijst met rondjes in een dialoog (werkt met aanraking en D-pad). */
@Composable
fun <T> ChoiceDialog(title: String, choices: List<Choice<T>>, selected: T, onPick: (T) -> Unit, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        confirmButton = {},
        dismissButton = { TextButton(onClick = onDismiss) { Text(tr("Annuleren", "Cancel")) } },
        title = { Text(title) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                choices.forEach { c ->
                    Row(
                        Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp))
                            .selectable(selected = c.value == selected) { onPick(c.value); onDismiss() }
                            .padding(vertical = 10.dp, horizontal = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        RadioButton(selected = c.value == selected, onClick = null)
                        Column(Modifier.padding(start = 12.dp)) {
                            Text(c.label)
                            c.detail?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = HaiColors.TextMuted) }
                        }
                    }
                }
            }
        },
    )
}

/**
 * Live voorbeeld van de ondertitelstijl: een verloop als "video" met een regel voorbeeldtekst.
 * Benadert wat Media3's SubtitleView tekent (grootte ≈ 5,33 % van de beeldhoogte × schaal).
 */
@Composable
fun SubtitlePreview(s: SubtitleSettings, modifier: Modifier = Modifier) {
    val shape = RoundedCornerShape(18.dp)
    Box(
        modifier.fillMaxWidth().aspectRatio(16f / 9f).clip(shape)
            .background(Brush.linearGradient(listOf(Color(0xFF1B4B5A), Color(0xFF0B1F2A), Color(0xFF3A2A1E)))),
        contentAlignment = Alignment.BottomCenter,
    ) {
        // Wat lichtvlekken, zodat te zien is hoe de tekst op een lichte ondergrond leest.
        Box(Modifier.fillMaxWidth().aspectRatio(16f / 9f).background(
            Brush.radialGradient(listOf(Color(0x55FFE9B0), Color.Transparent), center = Offset(520f, 120f), radius = 420f)
        ))
        val system = s.useSystemStyle
        val fg = if (system) Color.White else Color(s.color.argb)
        val size = (15 * (if (system) 1f else s.size.scale)).sp
        val base = TextStyle(color = fg, fontSize = size, fontWeight = FontWeight.Medium, textAlign = TextAlign.Center, lineHeight = size * 1.2f)
        val text = tr("Ik zie je morgen bij de haven.", "I'll see you at the harbour tomorrow.")
        Box(Modifier.padding(bottom = 18.dp, start = 16.dp, end = 16.dp)) {
            when {
                system -> Text(text, style = base.copy(background = Color(0xCC000000)))
                s.background == SubtitleBackground.BOX ->
                    Text(text, style = base, modifier = Modifier.background(Color(0x99000000)).padding(horizontal = 6.dp, vertical = 2.dp))
                s.background == SubtitleBackground.OUTLINE -> Box {
                    Text(text, style = base.copy(color = Color.Black, drawStyle = Stroke(width = 5f)))
                    Text(text, style = base)
                }
                else -> Text(text, style = base.copy(shadow = Shadow(Color.Black, Offset(2f, 2f), 4f)))
            }
        }
        if (system) Text(
            tr("Stijl van Android", "Android style"), style = MaterialTheme.typography.labelSmall, color = HaiColors.TextMuted,
            modifier = Modifier.align(Alignment.TopStart).padding(10.dp),
        )
    }
}
