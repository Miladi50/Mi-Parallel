package com.milad.micloner.ui.space

import android.graphics.Bitmap
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.milad.micloner.R

/** State of the Play-Store-style ring drawn around an app icon. */
enum class RingState { NONE, WORKING, SUCCESS, FAILED }

/**
 * An app icon with a Play-Store-style circular progress ring around it: while WORKING the icon shrinks into a circle
 * and a thin arc sweeps around it (determinate when [progress] is known, with a slow spin so it never looks frozen);
 * SUCCESS fills the ring and shows a check badge; FAILED turns the ring red with a "!" badge.
 */
@Composable
fun RingedIcon(
    icon: Bitmap?,
    state: RingState,
    progress: Float?,
    modifier: Modifier = Modifier,
    box: Dp = 64.dp,
    iconSize: Dp = 56.dp,
    badge: (@Composable () -> Unit)? = null,
) {
    val c = MaterialTheme.colorScheme
    val active = state != RingState.NONE
    val scale by animateFloatAsState(if (active) 0.72f else 1f, tween(260), label = "iconScale")
    val corner by animateFloatAsState(if (active) 50f else 28f, tween(260), label = "corner")
    val shown by animateFloatAsState((progress ?: 0f).coerceIn(0f, 1f), tween(380), label = "progress")
    val spin = rememberInfiniteTransition(label = "spin")
    val rot by spin.animateFloat(0f, 360f, infiniteRepeatable(tween(1400, easing = LinearEasing)), label = "rot")
    val ringColor = when (state) {
        RingState.FAILED -> c.error
        RingState.SUCCESS -> Color(0xFF2E9E5B)
        else -> c.primary
    }
    Box(modifier.size(box), contentAlignment = Alignment.Center) {
        val shape = RoundedCornerShape(percent = corner.toInt().coerceIn(0, 50))
        val sz = iconSize * scale
        if (icon != null) Image(icon.asImageBitmap(), null, Modifier.size(sz).clip(shape))
        else Box(Modifier.size(sz).clip(shape).background(c.surfaceContainerHighest))
        if (active) {
            Canvas(Modifier.fillMaxSize().padding(3.dp)) {
                val stroke = 3.6.dp.toPx()
                val inset = stroke / 2
                val arcSize = androidx.compose.ui.geometry.Size(size.width - stroke, size.height - stroke)
                val tl = androidx.compose.ui.geometry.Offset(inset, inset)
                // track
                drawArc(ringColor.copy(alpha = 0.18f), 0f, 360f, false, tl, arcSize, style = Stroke(stroke))
                when (state) {
                    RingState.WORKING -> {
                        if (progress == null) {
                            rotate(rot) { drawArc(ringColor, -90f, 90f, false, tl, arcSize, style = Stroke(stroke, cap = StrokeCap.Round)) }
                        } else {
                            val sweep = (shown * 360f).coerceAtLeast(18f)
                            // a slow spin on the start angle keeps it alive while a stage takes a while
                            rotate(rot * 0.25f) { drawArc(ringColor, -90f, sweep, false, tl, arcSize, style = Stroke(stroke, cap = StrokeCap.Round)) }
                        }
                    }
                    else -> drawArc(ringColor, -90f, 360f, false, tl, arcSize, style = Stroke(stroke))
                }
            }
        }
        when (state) {
            RingState.FAILED -> StatusBadge(c.error, R.drawable.ms_warning, Modifier.align(Alignment.BottomEnd))
            RingState.SUCCESS -> StatusBadge(Color(0xFF2E9E5B), R.drawable.ms_check, Modifier.align(Alignment.BottomEnd))
            else -> badge?.let { Box(Modifier.align(Alignment.BottomEnd)) { it() } }
        }
    }
}

@Composable
private fun StatusBadge(color: Color, icon: Int, modifier: Modifier) {
    val c = MaterialTheme.colorScheme
    Box(
        modifier.offset(x = (-1).dp, y = (-1).dp).size(22.dp).clip(CircleShape).background(c.surface).padding(2.dp).clip(CircleShape).background(color),
        contentAlignment = Alignment.Center,
    ) { Icon(painterResource(icon), null, tint = Color.White, modifier = Modifier.size(13.dp)) }
}
