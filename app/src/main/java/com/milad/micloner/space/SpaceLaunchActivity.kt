package com.milad.micloner.space

import android.content.Intent
import android.graphics.Bitmap
import android.os.Bundle
import android.os.SystemClock
import android.widget.Toast
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.appcompat.app.AppCompatActivity
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricManager.Authenticators.BIOMETRIC_WEAK
import androidx.biometric.BiometricManager.Authenticators.DEVICE_CREDENTIAL
import androidx.biometric.BiometricPrompt
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import com.milad.micloner.MainActivity
import com.milad.micloner.MiParallelApp
import com.milad.micloner.R
import com.milad.micloner.core.Notifications
import com.milad.micloner.core.PinHash
import com.milad.micloner.data.AppSettings
import com.milad.micloner.ui.components.PinPad
import com.milad.micloner.ui.theme.MiParallelTheme
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import top.niunaijun.blackbox.utils.SpaceLog
import java.io.File

/**
 * Opens an app inside its parallel space (grid, home-screen shortcuts). Enforces Mi Parallel's PIN lock when opened
 * from outside Mi Parallel (e.g. a home-screen shortcut) and the app's own biometric / screen lock (with PIN fallback,
 * never fail-open). While the app starts, a splash with its icon and the current stage is shown; it closes as soon as
 * the app's first screen is up, and turns into an error with "View log" when the start fails, crashes or takes too long.
 */
class SpaceLaunchActivity : AppCompatActivity() {
    companion object {
        const val ACTION = "com.milad.miparallel.space.LAUNCH"
        const val EXTRA_PKG = "space_pkg"
        const val EXTRA_USER = "space_user"
        /** Set by SpaceScreen when the user already passed Mi Parallel's global PIN gate (never bypasses per-app lock). */
        const val EXTRA_APP_PIN_UNLOCKED = "space_pin_unlocked"
        private const val STATE_AUTH_DONE = "auth_done"
        const val TIMEOUT_MS = 25_000L
    }

    private enum class Phase { PIN, LOCKED, STARTING, SLOW, FAILED }

    private var phase by mutableStateOf(Phase.STARTING)
    private var pinStored by mutableStateOf<String?>(null)
    private var pinError by mutableStateOf<String?>(null)
    private var stage by mutableStateOf("")
    private var error by mutableStateOf<String?>(null)
    private var crashFile by mutableStateOf<String?>(null)
    private var watcher: Job? = null
    private var authDone = false
    private var pkg = ""
    private var user = 0

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putBoolean(STATE_AUTH_DONE, authDone)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        pkg = intent.getStringExtra(EXTRA_PKG).orEmpty()
        user = intent.getIntExtra(EXTRA_USER, 0)
        authDone = savedInstanceState?.getBoolean(STATE_AUTH_DONE, false) ?: false
        val app = application as MiParallelApp
        val store = app.space
        if (pkg.isBlank() || store == null || !store.available) {
            Toast.makeText(this, R.string.space_unavailable_short, Toast.LENGTH_LONG).show()
            finish(); return
        }
        val spaceApp = store.find(pkg, user)
        val label = spaceApp?.title ?: com.milad.micloner.core.CrashWatcher.labelOf(this, pkg, user)
        val icon: Bitmap? = spaceApp?.icon ?: runCatching { SpaceStore.toBitmap(packageManager.getApplicationIcon(pkg), 192) }.getOrNull()
        val spaceName = store.spaceName(user)
        setContent {
            val settings by app.graph.settings.settings.collectAsStateWithLifecycle(AppSettings())
            val themeId by app.graph.v150.theme.collectAsStateWithLifecycle()
            val myThemes by app.graph.v150.myThemes.collectAsStateWithLifecycle()
            MiParallelTheme(settings, themeId, myThemes) {
                Splash(label, icon, spaceName, store)
            }
        }
        if (authDone) {
            open(store)
            return
        }
        phase = Phase.LOCKED
        lifecycleScope.launch {
            val settings = app.graph.settings.settings.first()
            val globalPin = settings.lockPin
            val needPin = globalPin != null && !intent.getBooleanExtra(EXTRA_APP_PIN_UNLOCKED, false)
            val needAppLock = store.isLocked(pkg, user)
            when {
                needPin -> {
                    pinStored = globalPin
                    phase = Phase.PIN
                }
                needAppLock -> {
                    phase = Phase.LOCKED
                    unlockAppLock(globalPin, pinVerified = false) {
                        authDone = true
                        open(store)
                    }
                }
                else -> {
                    authDone = true
                    open(store)
                }
            }
        }
    }

    private fun stateFile() = SpaceLog.root()?.let { File(File(it, "state"), "${user}_$pkg.launch") }

    private fun open(store: SpaceStore) {
        phase = Phase.STARTING; error = null; crashFile = null
        stage = getString(R.string.launch_stage_starting)
        val start = System.currentTimeMillis()
        watcher?.cancel()
        watcher = lifecycleScope.launch {
            val ok = store.launch(pkg, user)
            if (!ok) { fail(readState(start)?.second ?: getString(R.string.space_launch_failed)); return@launch }
            val t0 = SystemClock.uptimeMillis()
            while (true) {
                val st = readState(start)
                when (st?.first) {
                    "activity_resumed" -> { finish(); overridePendingTransition(0, 0); return@launch }
                    "failed" -> { fail(st.second); return@launch }
                    "crashed" -> {
                        val parts = st.second.split('|', limit = 2)
                        crashFile = parts.getOrNull(1)
                        fail(parts[0]); return@launch
                    }
                    "requested" -> stage = getString(R.string.launch_stage_requested)
                    "process_start", "binding" -> stage = getString(R.string.launch_stage_process)
                    "app_created" -> stage = getString(R.string.launch_stage_app)
                }
                if (phase == Phase.STARTING && SystemClock.uptimeMillis() - t0 > TIMEOUT_MS) phase = Phase.SLOW
                delay(100)
            }
        }
    }

    private fun fail(msg: String) {
        error = msg.ifBlank { getString(R.string.space_launch_failed) }
        phase = Phase.FAILED
        SpaceLog.w("launch_splash", pkg, user, "start failed: $msg", null)
    }

    /** (state, detail) of the launch state file when it was written after [since]. */
    private fun readState(since: Long): Pair<String, String>? {
        val f = stateFile() ?: return null
        if (!f.isFile) return null
        val l = runCatching { f.readLines() }.getOrNull() ?: return null
        val ts = l.getOrNull(0)?.toLongOrNull() ?: return null
        if (ts + 50 < since) return null
        return (l.getOrNull(1) ?: return null) to l.getOrNull(2).orEmpty()
    }

    private fun viewLog() {
        startActivity(
            Intent(this, MainActivity::class.java).putExtra(Notifications.EXTRA_OPEN, Notifications.OPEN_LOGS)
                .putExtra(Notifications.EXTRA_LOG_PKG, pkg)
                .apply { crashFile?.let { putExtra(Notifications.EXTRA_LOG_FILE, it) } }
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        )
        finish()
    }

    @Composable
    private fun Splash(label: String, icon: Bitmap?, spaceName: String?, store: SpaceStore) {
        val c = MaterialTheme.colorScheme
        if (phase == Phase.PIN && pinStored != null) {
            val stored = pinStored!!
            val wrong = stringResource(R.string.lock_wrong_pin)
            Box(Modifier.fillMaxSize().background(c.background).padding(24.dp), contentAlignment = Alignment.Center) {
                PinPad(
                    title = stringResource(R.string.lock_enter_pin),
                    subtitle = label,
                    length = 4,
                    error = pinError,
                    onSubmit = { pin ->
                        if (PinHash.verify(pin, stored)) {
                            pinError = null
                            if (store.isLocked(pkg, user)) {
                                phase = Phase.LOCKED
                                unlockAppLock(stored, pinVerified = true) {
                                    authDone = true
                                    open(store)
                                }
                            } else {
                                authDone = true
                                open(store)
                            }
                            true
                        } else {
                            pinError = wrong
                            false
                        }
                    },
                )
            }
            return
        }
        val pulse = rememberInfiniteTransition(label = "pulse")
        val s by pulse.animateFloat(0.96f, 1.04f, infiniteRepeatable(tween(900), RepeatMode.Reverse), label = "s")
        Box(Modifier.fillMaxSize().background(c.background).padding(32.dp), contentAlignment = Alignment.Center) {
            Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.fillMaxWidth()) {
                val busy = phase == Phase.STARTING || phase == Phase.SLOW || phase == Phase.LOCKED
                Box(Modifier.size(112.dp).graphicsLayer { if (busy) { scaleX = s; scaleY = s } }, contentAlignment = Alignment.Center) {
                    if (icon != null) Image(icon.asImageBitmap(), null, Modifier.size(96.dp).clip(RoundedCornerShape(28.dp)))
                    else Box(Modifier.size(96.dp).clip(RoundedCornerShape(28.dp)).background(c.surfaceContainerHighest))
                }
                Spacer(Modifier.height(20.dp))
                Text(label, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.SemiBold, color = c.onBackground, textAlign = TextAlign.Center)
                Text(
                    if (spaceName != null) stringResource(R.string.launch_in_space_named, spaceName) else stringResource(R.string.launch_in_space),
                    style = MaterialTheme.typography.bodyMedium, color = c.onSurfaceVariant, textAlign = TextAlign.Center,
                )
                Spacer(Modifier.height(28.dp))
                AnimatedContent(phase, label = "phase") { ph ->
                    Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.fillMaxWidth()) {
                        when (ph) {
                            Phase.PIN, Phase.LOCKED -> Text(stringResource(R.string.space_lock_title), style = MaterialTheme.typography.bodyMedium, color = c.onSurfaceVariant)
                            Phase.STARTING, Phase.SLOW -> {
                                LinearProgressIndicator(Modifier.width(180.dp).clip(CircleShape))
                                Spacer(Modifier.height(12.dp))
                                Text(stage, style = MaterialTheme.typography.bodySmall, color = c.onSurfaceVariant, textAlign = TextAlign.Center)
                                if (ph == Phase.SLOW) {
                                    Spacer(Modifier.height(16.dp))
                                    Text(stringResource(R.string.launch_slow), style = MaterialTheme.typography.bodyMedium, color = c.onSurface, textAlign = TextAlign.Center)
                                    Spacer(Modifier.height(12.dp))
                                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                        TextButton(onClick = { finish() }) { Text(stringResource(R.string.launch_close)) }
                                        OutlinedButton(onClick = { viewLog() }, shape = CircleShape) { Text(stringResource(R.string.logs_view)) }
                                    }
                                }
                            }
                            Phase.FAILED -> {
                                Text(stringResource(R.string.launch_failed_title), style = MaterialTheme.typography.titleMedium, color = c.error, textAlign = TextAlign.Center)
                                Spacer(Modifier.height(6.dp))
                                Text(error.orEmpty(), style = MaterialTheme.typography.bodySmall, color = c.onSurfaceVariant, textAlign = TextAlign.Center, maxLines = 4)
                                Spacer(Modifier.height(16.dp))
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    TextButton(onClick = { finish() }) { Text(stringResource(R.string.launch_close)) }
                                    OutlinedButton(onClick = { (application as MiParallelApp).space?.let { open(it) } }, shape = CircleShape) { Text(stringResource(R.string.launch_retry)) }
                                    Button(onClick = { viewLog() }, shape = CircleShape) { Text(stringResource(R.string.logs_view)) }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    private fun unlockAppLock(fallbackPin: String?, pinVerified: Boolean, onOk: () -> Unit) {
        val auth = BIOMETRIC_WEAK or DEVICE_CREDENTIAL
        if (BiometricManager.from(this).canAuthenticate(auth) != BiometricManager.BIOMETRIC_SUCCESS) {
            // Never fail open: accept an already-verified global PIN, fall back to PIN when configured, otherwise refuse.
            when {
                pinVerified -> onOk()
                fallbackPin != null -> {
                    pinStored = fallbackPin
                    phase = Phase.PIN
                }
                else -> {
                    Toast.makeText(this, R.string.space_lock_no_screen_lock, Toast.LENGTH_LONG).show()
                    finish()
                }
            }
            return
        }
        val prompt = BiometricPrompt(this, ContextCompat.getMainExecutor(this), object : BiometricPrompt.AuthenticationCallback() {
            override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) { onOk() }
            override fun onAuthenticationError(errorCode: Int, errString: CharSequence) { finish() }
        })
        prompt.authenticate(
            BiometricPrompt.PromptInfo.Builder()
                .setTitle(getString(R.string.space_lock_title))
                .setSubtitle(getString(R.string.app_name))
                .setAllowedAuthenticators(auth)
                .build()
        )
    }
}
