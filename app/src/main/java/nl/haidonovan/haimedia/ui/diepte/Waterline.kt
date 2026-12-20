package nl.haidonovan.haimedia.ui.diepte

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import nl.haidonovan.haimedia.ui.HaiColors
import kotlin.math.PI
import kotlin.math.sin

/**
 * De "waterlijn": signatuur-element van Diepte. Een horizontale lijn met een zachte golf;
 * het afgespeelde deel in Biolicht, met een kleine vin als afspeelkop.
 * Gebruikt voor voortgang op kaarten (klein, zonder vin) en als basis van de scrubber in de speler.
 *
 * @param progress 0..1
 * @param amplitude golfhoogte; 0 = rechte lijn (bv. op TV of in "rustige" modus)
 * @param phase verschuift de golf (animeer dit voor een kalme beweging; 0 = stil)
 */
@Composable
fun Waterline(
    progress: Float,
    modifier: Modifier = Modifier,
    height: Dp = 10.dp,
    amplitude: Dp = 1.5.dp,
    wavelength: Dp = 40.dp,
    phase: Float = 0f,
    showFin: Boolean = false,
    played: Color = HaiColors.Biolicht,
    rest: Color = HaiColors.Waterlijn,
    strokeWidth: Dp = 2.dp,
) {
    Canvas(modifier.fillMaxWidth().height(height)) {
        val p = progress.coerceIn(0f, 1f)
        val midY = size.height * (if (showFin) 0.72f else 0.5f)
        val amp = amplitude.toPx()
        val wl = wavelength.toPx().coerceAtLeast(1f)
        val sw = strokeWidth.toPx()
        val xEnd = size.width * p
        drawWave(0f, size.width, midY, amp, wl, phase, rest, sw * 0.75f)
        if (xEnd > 0f) drawWave(0f, xEnd, midY, amp, wl, phase, played, sw)
        if (showFin) drawFin(Offset(xEnd, midY - waveY(xEnd, amp, wl, phase)), size.height * 0.62f, played)
    }
}

internal fun waveY(x: Float, amp: Float, wl: Float, phase: Float): Float =
    amp * sin((x / wl) * 2f * PI.toFloat() + phase)

internal fun DrawScope.drawWave(from: Float, to: Float, midY: Float, amp: Float, wl: Float, phase: Float, color: Color, sw: Float) {
    val path = Path()
    var x = from
    path.moveTo(x, midY - waveY(x, amp, wl, phase))
    val step = 3f
    while (x < to) {
        x = (x + step).coerceAtMost(to)
        path.lineTo(x, midY - waveY(x, amp, wl, phase))
    }
    drawPath(path, color, style = Stroke(width = sw, cap = StrokeCap.Round))
}

/** Rugvin die naar rechts zwemt (zoals in het app-icoon): lange bolle voorkant rechts, punt en holle achterkant links. */
fun DrawScope.drawFin(base: Offset, finHeight: Float, color: Color) {
    val w = finHeight * 1.05f
    val path = Path().apply {
        moveTo(base.x + w * 0.55f, base.y)
        cubicTo(base.x + w * 0.25f, base.y - finHeight * 0.25f, base.x + w * 0.05f, base.y - finHeight * 0.7f, base.x - w * 0.25f, base.y - finHeight)
        cubicTo(base.x - w * 0.18f, base.y - finHeight * 0.6f, base.x - w * 0.25f, base.y - finHeight * 0.25f, base.x - w * 0.45f, base.y)
        close()
    }
    drawPath(path, color)
}

/** Een gekleurde band op de waterlijn (bv. intro/aftiteling), als fracties 0..1. */
data class WaterBand(val start: Float, val end: Float, val color: Color)

/**
 * Scrubber-variant van de waterlijn voor de speler: gebufferd deel in een lichtere tint,
 * hoofdstuk-streepjes, segmentbanden en de vin als afspeelkop.
 * Alle posities als fractie 0..1. De vin zit op [finAt] (meestal = [progress], tijdens scrubben het doel).
 */
@Composable
fun WaterlineTrack(
    progress: Float,
    modifier: Modifier = Modifier,
    buffered: Float = 0f,
    finAt: Float = progress,
    ticks: List<Float> = emptyList(),
    bands: List<WaterBand> = emptyList(),
    height: Dp = 28.dp,
    amplitude: Dp = 1.5.dp,
    wavelength: Dp = 56.dp,
    phase: Float = 0f,
    showFin: Boolean = true,
    finScale: Float = 1f,
    played: Color = HaiColors.Biolicht,
    rest: Color = HaiColors.Waterlijn,
    bufferedColor: Color = Color(0x99E6F1F2),
    strokeWidth: Dp = 2.5.dp,
) {
    Canvas(modifier.fillMaxWidth().height(height)) {
        val midY = size.height * 0.7f
        val amp = amplitude.toPx()
        val wl = wavelength.toPx().coerceAtLeast(1f)
        val sw = strokeWidth.toPx()
        val w = size.width
        // Segmentbanden: zachte balk onder de lijn
        bands.forEach { b ->
            val x0 = w * b.start.coerceIn(0f, 1f)
            val x1 = w * b.end.coerceIn(0f, 1f)
            if (x1 > x0) drawRoundRect(
                b.color, topLeft = Offset(x0, midY + sw * 1.6f),
                size = androidx.compose.ui.geometry.Size(x1 - x0, sw * 1.6f),
                cornerRadius = androidx.compose.ui.geometry.CornerRadius(sw),
            )
        }
        drawWave(0f, w, midY, amp, wl, phase, rest, sw * 0.7f)
        val xb = w * buffered.coerceIn(0f, 1f)
        val xp = w * progress.coerceIn(0f, 1f)
        if (xb > xp) drawWave(xp, xb, midY, amp, wl, phase, bufferedColor, sw * 0.8f)
        if (xp > 0f) drawWave(0f, xp, midY, amp, wl, phase, played, sw)
        // Hoofdstukken: korte verticale streepjes door de lijn
        ticks.forEach { t ->
            val x = w * t.coerceIn(0f, 1f)
            if (x <= 1f) return@forEach
            val y = midY - waveY(x, amp, wl, phase)
            drawLine(HaiColors.Schuim.copy(alpha = 0.75f), Offset(x, y - sw * 2.2f), Offset(x, y + sw * 2.2f), strokeWidth = sw * 0.6f, cap = StrokeCap.Round)
        }
        if (showFin) {
            val xf = w * finAt.coerceIn(0f, 1f)
            // De vin rijdt op de golf: hij volgt de hoogte én kantelt mee met de helling (surft)
            val slope = -(waveY(xf + 1f, amp, wl, phase) - waveY(xf - 1f, amp, wl, phase)) / 2f
            val tilt = Math.toDegrees(kotlin.math.atan(slope.toDouble())).toFloat().coerceIn(-28f, 28f) * 1.6f
            val base = Offset(xf, midY - waveY(xf, amp, wl, phase))
            rotate(tilt.coerceIn(-30f, 30f), pivot = base) {
                drawFin(base, size.height * 0.5f * finScale, played)
            }
        }
    }
}
