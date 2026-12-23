package com.milad.micloner.ui.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.rememberCoroutineScope
import com.milad.micloner.R
import com.milad.micloner.core.PinBackoff
import com.milad.micloner.core.PinHash
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Numeric PIN pad with animated dots and a spring "shake" on a wrong entry.
 * [onSubmit] returns true when the PIN is accepted; false shakes and clears.
 */
@Composable
fun PinPad(
    title: String,
    subtitle: String? = null,
    length: Int = 4,
    error: String? = null,
    resetKey: Any? = null,
    enabled: Boolean = true,
    shakeTrigger: Int = 0,
    onSubmit: (String) -> Boolean,
) {
    val c = MaterialTheme.colorScheme
    var pin by remember(resetKey) { mutableStateOf("") }
    var wrong by remember { mutableIntStateOf(0) }
    val shake = remember { Animatable(0f) }
    val haptics = LocalHapticFeedback.current
    LaunchedEffect(wrong, shakeTrigger) {
        if (wrong > 0 || shakeTrigger > 0) {
            shake.snapTo(1f)
            shake.animateTo(0f, spring(dampingRatio = 0.2f, stiffness = 900f))
        }
    }
    fun press(d: String) {
        if (!enabled || pin.length >= length) return
        pin += d
        if (pin.length == length) {
            val ok = onSubmit(pin)
            if (!ok) { wrong++; haptics.performHapticFeedback(HapticFeedbackType.LongPress) }
            pin = ""
        }
    }
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Text(title, style = MaterialTheme.typography.headlineSmall, color = c.onSurface, textAlign = TextAlign.Center)
        if (subtitle != null) {
            Spacer(Modifier.height(4.dp))
            Text(subtitle, style = MaterialTheme.typography.bodyMedium, color = c.onSurfaceVariant, textAlign = TextAlign.Center)
        }
        Spacer(Modifier.height(24.dp))
        // Digits are entered left-to-right in every locale.
        CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
            Row(
                Modifier.graphicsLayer { translationX = shake.value * 18.dp.toPx() },
                horizontalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                repeat(length) { i ->
                    val filled = i < pin.length
                    val scale by animateFloatAsState(if (filled) 1.15f else 1f, spring(dampingRatio = 0.4f, stiffness = 800f), label = "d")
                    val col by animateColorAsState(if (filled) c.primary else c.outlineVariant, spring(stiffness = 1200f), label = "c")
                    Box(Modifier.size(14.dp).graphicsLayer { scaleX = scale; scaleY = scale }.clip(CircleShape).background(col))
                }
            }
        }
        Spacer(Modifier.height(10.dp))
        Text(error ?: " ", style = MaterialTheme.typography.bodySmall, color = c.error)
        Spacer(Modifier.height(14.dp))
        CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                listOf(listOf("1", "2", "3"), listOf("4", "5", "6"), listOf("7", "8", "9"), listOf("", "0", "<")).forEach { row ->
                    Row(horizontalArrangement = Arrangement.spacedBy(18.dp)) {
                        row.forEach { k ->
                            when (k) {
                                "" -> Spacer(Modifier.size(72.dp))
                                "<" -> PadKey(enabled = enabled, onClick = { pin = pin.dropLast(1) }) {
                                    Icon(
                                        painterResource(R.drawable.ms_backspace),
                                        null,
                                        tint = if (enabled) c.onSurfaceVariant else c.onSurfaceVariant.copy(alpha = 0.38f),
                                    )
                                }
                                else -> PadKey(enabled = enabled, onClick = { press(k) }) {
                                    Text(
                                        String.format(java.util.Locale.getDefault(), "%d", k.toInt()),
                                        style = MaterialTheme.typography.headlineSmall,
                                        color = if (enabled) c.onSurface else c.onSurface.copy(alpha = 0.38f),
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

/**
 * Shared PIN verification pad with persisted cooldown backoff, off-main-thread PBKDF2
 * verification, and transparent upgrade from legacy SHA-256 hashes on successful unlock.
 */
@Composable
fun VerifiedPinPad(
    stored: String,
    title: String,
    subtitle: String? = null,
    length: Int = 4,
    onUpgrade: ((String) -> Unit)? = null,
    onVerified: () -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val haptics = LocalHapticFeedback.current
    val wrong = stringResource(R.string.lock_wrong_pin)
    var waitSec by remember { mutableIntStateOf(PinBackoff.remainingSeconds(context)) }
    var wrongShown by remember { mutableStateOf(false) }
    var verifying by remember { mutableStateOf(false) }
    var shakeCount by remember { mutableIntStateOf(0) }

    val coolingDown = waitSec > 0
    LaunchedEffect(coolingDown) {
        while (waitSec > 0) {
            delay(500L)
            waitSec = PinBackoff.remainingSeconds(context)
        }
    }

    val error = when {
        waitSec > 0 -> stringResource(R.string.lock_wait_seconds, waitSec)
        wrongShown -> wrong
        else -> null
    }

    PinPad(
        title = title,
        subtitle = subtitle,
        length = length,
        error = error,
        enabled = !coolingDown && !verifying,
        shakeTrigger = shakeCount,
        onSubmit = { pin ->
            if (verifying || PinBackoff.remainingSeconds(context) > 0) {
                waitSec = PinBackoff.remainingSeconds(context)
                return@PinPad false
            }
            verifying = true
            scope.launch {
                val (ok, upgraded) = withContext(Dispatchers.Default) {
                    val matched = PinHash.verify(pin, stored)
                    val newHash = if (matched && onUpgrade != null && PinHash.needsUpgrade(stored)) {
                        runCatching { PinHash.make(pin) }.getOrNull()
                    } else null
                    matched to newHash
                }
                verifying = false
                if (ok) {
                    wrongShown = false
                    waitSec = 0
                    PinBackoff.reset(context)
                    if (upgraded != null) onUpgrade?.invoke(upgraded)
                    onVerified()
                } else {
                    wrongShown = true
                    shakeCount++
                    haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                    val cooldown = PinBackoff.recordFailure(context)
                    if (cooldown > 0) waitSec = cooldown
                }
            }
            true
        },
    )
}

@Composable
private fun PadKey(enabled: Boolean = true, onClick: () -> Unit, content: @Composable () -> Unit) {
    val src = remember { MutableInteractionSource() }
    val pressed by src.collectIsPressedAsState()
    val scale by animateFloatAsState(if (enabled && pressed) 0.88f else 1f, spring(dampingRatio = 0.5f, stiffness = 900f), label = "k")
    Box(
        Modifier.size(72.dp).graphicsLayer { scaleX = scale; scaleY = scale }.clip(CircleShape)
            .background(MaterialTheme.colorScheme.surfaceContainerHigh)
            .clickable(src, androidx.compose.material3.ripple(), enabled = enabled, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) { content() }
}

/** Two-step "choose a PIN" flow (enter, then confirm). */
@Composable
fun SetPinFlow(title: String, confirmTitle: String, mismatch: String, length: Int = 4, onDone: (String) -> Unit) {
    var first by remember { mutableStateOf<String?>(null) }
    var err by remember { mutableStateOf<String?>(null) }
    val f = first
    PinPad(
        title = if (f == null) title else confirmTitle,
        error = err,
        length = length,
        resetKey = f,
        onSubmit = { p ->
            if (f == null) { first = p; err = null; true }
            else if (p == f) { onDone(p); true }
            else { first = null; err = mismatch; false }
        },
    )
}
