package dev.onairtv.app.ui

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.keyframes
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.unit.Dp
import androidx.tv.material3.MaterialTheme

/** Side of the square the logo is drawn in, as in `ic_launcher_foreground.xml`. */
private const val LOGO_SIZE = 64f

private const val WAVES =
    "M23,12H20A14,14 0,0 0,6 26V38A14,14 0,0 0,20 52H23M41,12H44A14,14 0,0 1,58 26V38A14,14 0,0 1,44 52H41"

/**
 * The app's logo in the theme's colours. [pulse] goes from 0 (dim, small dot) to 1 (as designed); it's
 * read only while drawing, so animating it never recomposes anything.
 */
@Composable
internal fun Logo(size: Dp, modifier: Modifier = Modifier, pulse: () -> Float = { 1f }) {
    val waves = remember { PathParser().parsePathString(WAVES).toPath() }
    val waveColor = MaterialTheme.colorScheme.onSurface
    val dotColor = MaterialTheme.colorScheme.primary
    Canvas(modifier.size(size)) {
        val p = pulse()
        scale(this.size.minDimension / LOGO_SIZE, pivot = Offset.Zero) {
            drawPath(
                waves,
                waveColor,
                alpha = 0.45f + 0.55f * p,
                style = Stroke(width = 7f, cap = StrokeCap.Round),
            )
            drawCircle(dotColor, radius = 5f + 4f * p, center = Offset(LOGO_SIZE / 2, LOGO_SIZE / 2))
        }
    }
}

/** The [Logo] with its live dot pulsing, while something loads. */
@Composable
internal fun LoadingLogo(size: Dp, modifier: Modifier = Modifier) {
    // Starts and ends on the logo as designed: it carries on from the launch screen, and rests there
    // when the TV has animations turned off.
    val pulse = rememberInfiniteTransition(label = "loading").animateFloat(
        initialValue = 1f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            keyframes {
                durationMillis = 1400
                1f at 0 using FastOutSlowInEasing
                0f at 700 using FastOutSlowInEasing
            },
        ),
        label = "pulse",
    )
    Logo(size, modifier) { pulse.value }
}
