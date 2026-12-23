package com.milad.micloner

import android.animation.ValueAnimator
import android.app.Application
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.os.SystemClock
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.first
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.app.AppCompatDelegate
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.unit.dp
import androidx.core.os.LocaleListCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.milad.micloner.core.AppGraph
import com.milad.micloner.data.AppSettings
import com.milad.micloner.ui.LocalGraph
import com.milad.micloner.ui.MiParallelRoot
import com.milad.micloner.ui.theme.Brand
import com.milad.micloner.ui.theme.LocalMiExtras
import com.milad.micloner.ui.theme.MiParallelTheme

class MiParallelApp : Application(), androidx.work.Configuration.Provider {
    override val workManagerConfiguration: androidx.work.Configuration
        get() = androidx.work.Configuration.Builder().setMinimumLoggingLevel(android.util.Log.WARN).build()

    lateinit var graph: AppGraph
        private set

    /** The parallel space (null outside the main process). */
    var space: com.milad.micloner.space.SpaceStore? = null
        private set

    override fun attachBaseContext(base: android.content.Context) {
        super.attachBaseContext(base)
        // Parallel-space runtime: must hook in before anything else runs, in every process (main, :black, :pN).
        runCatching { com.milad.micloner.space.SpaceEngine.attach(this, base) }
    }

    override fun onCreate() {
        super.onCreate()
        runCatching { com.milad.micloner.space.SpaceEngine.create() }
        val proc = com.milad.micloner.space.SpaceEngine.processName(this)
        // The space server (":black") lives as long as apps in the space run: it turns their crash reports into
        // "<app> stopped · View log" notifications. The app processes (":pN") need nothing of Mi Parallel's UI.
        if (proc.endsWith(":black")) { runCatching { com.milad.micloner.core.CrashWatcher.start(this) }; return }
        if (com.milad.micloner.space.SpaceEngine.isEngineProcess(this)) return
        // Mi Parallel's own crashes (with stack trace) go into the same log (Settings → Logs).
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { th, e ->
            runCatching { com.milad.micloner.core.DiagnosticsLog.event(this, "crash", "uncaught in ${th.name}", e) }
            previous?.uncaughtException(th, e)
        }
        graph = AppGraph(this)
        space = com.milad.micloner.space.SpaceStore(this, graph.scope).also { it.refreshAsync() }
        graph.scope.launch(kotlinx.coroutines.Dispatchers.IO) {
            runCatching { com.milad.micloner.core.Notifications.createChannels(this@MiParallelApp) }
            runCatching { com.milad.micloner.core.CrashWatcher.start(this@MiParallelApp) }
        }
    }
}

class MainActivity : AppCompatActivity() {
    /** An APK opened from a file manager ("Open with Mi Parallel"). */
    private var incomingApk by mutableStateOf<Uri?>(null)
    /** Deep link from a notification ("updates" / "progress"). */
    private var openRequest by mutableStateOf<com.milad.micloner.ui.OpenRequest?>(null)
    /** 1.2.2: flips when the splash starts its exit; the home content then slides up + fades in. */
    private var revealed by mutableStateOf(false)
    /** Set as soon as the system hands us the splash for its exit (none is shown e.g. on an in-app relaunch). */
    @Volatile private var exitStarted = false

    override fun onResume() { super.onResume(); com.milad.micloner.core.AppVisibility.resumed++ }
    override fun onPause() { com.milad.micloner.core.AppVisibility.resumed--; super.onPause() }

    override fun onCreate(savedInstanceState: Bundle?) {
        // Android 12 splash (back-ported to 26+): animated icon on 31+, static below.
        val splash = installSplashScreen()
        super.onCreate(savedInstanceState)
        val graph = (application as MiParallelApp).graph
        // "Remove animations" (animator duration scale 0) → no exit animation, content shown as-is.
        val motion = ValueAnimator.areAnimatorsEnabled()
        if (savedInstanceState != null || !motion) revealed = true
        // 1.3.0: no minimum on-screen time. Hold the splash only while the cached app list is not published yet
        // (usually a few ms on a warm start); capped so a first run without a cache never stalls on it.
        val shownAt = SystemClock.uptimeMillis()
        splash.setKeepOnScreenCondition { graph.apps.apps.value == null && SystemClock.uptimeMillis() - shownAt < 500 }
        splash.setOnExitAnimationListener { provider ->
            exitStarted = true
            com.milad.micloner.ui.SplashExit.run(provider, motion) { revealed = true }
        }
        if (savedInstanceState == null) {
            incomingApk = incomingUri(intent)
            openRequest = openRequestOf(intent)
        }
        setContent {
            val settings by graph.settings.settings.collectAsStateWithLifecycle(AppSettings())
            // v1.5.0 #69 theme presets / My themes, #70 in-app text size
            val themeId by graph.v150.theme.collectAsStateWithLifecycle()
            val myThemes by graph.v150.myThemes.collectAsStateWithLifecycle()
            val textScale by graph.v150.textScale.collectAsStateWithLifecycle()
            val appsLayout by graph.v150.appsLayout.collectAsStateWithLifecycle()
            val density by graph.v150.density.collectAsStateWithLifecycle()
            val corners by graph.v150.corners.collectAsStateWithLifecycle()
            val cards by graph.v150.cards.collectAsStateWithLifecycle()
            val layout = androidx.compose.runtime.remember(appsLayout, density, corners, cards) {
                com.milad.micloner.ui.theme.MiLayout(density, corners, cards, appsLayout == "list")
            }
            // v2.1.0 contrast, motion and font
            val contrast by graph.v150.contrast.collectAsStateWithLifecycle()
            val motion by graph.v150.motion.collectAsStateWithLifecycle()
            val font by graph.v150.font.collectAsStateWithLifecycle()
            val appearance = androidx.compose.runtime.remember(contrast, motion, font) { com.milad.micloner.ui.theme.MiAppearance(contrast, motion, font) }
            MiParallelTheme(settings, themeId, myThemes, textScale, layout, appearance) {
                val dark = LocalMiExtras.current.isDark
                LaunchedEffect(dark) {
                    enableEdgeToEdge(
                        statusBarStyle = if (dark) SystemBarStyle.dark(0) else SystemBarStyle.light(0, Brand.Midnight.toArgb()),
                        navigationBarStyle = if (dark) SystemBarStyle.dark(0) else SystemBarStyle.light(0, Brand.Midnight.toArgb()),
                    )
                }
                // Safety net: no splash was shown (or an OEM never calls the exit listener) → show the content anyway.
                LaunchedEffect(Unit) {
                    val t0 = SystemClock.uptimeMillis()
                    while (graph.apps.apps.value == null && SystemClock.uptimeMillis() - t0 < 500) delay(16)
                    delay(120)
                    if (!exitStarted) revealed = true
                }
                val reveal by animateFloatAsState(
                    targetValue = if (revealed) 1f else 0f,
                    animationSpec = tween(com.milad.micloner.ui.SplashExit.CONTENT_MS, easing = CubicBezierEasing(0.2f, 0f, 0f, 1f)),
                    label = "splashReveal",
                )
                CompositionLocalProvider(LocalGraph provides graph) {
                    Box(
                        Modifier.fillMaxSize().graphicsLayer {
                            alpha = reveal
                            translationY = (1f - reveal) * 24.dp.toPx()
                        }
                    ) {
                        MiParallelRoot(
                            settings = settings,
                            incomingApk = incomingApk,
                            onIncomingConsumed = { incomingApk = null },
                            openRequest = openRequest,
                            onOpenConsumed = { openRequest = null },
                        )
                    }
                }
            }
        }
    }

    /** v1.3.1 S5: "Open with" (VIEW) or the share sheet (SEND with one stream). */
    private fun incomingUri(i: Intent?): Uri? = when (i?.action) {
        Intent.ACTION_VIEW -> i.data
        Intent.ACTION_SEND -> if (android.os.Build.VERSION.SDK_INT >= 33) i.getParcelableExtra(Intent.EXTRA_STREAM, Uri::class.java)
            else @Suppress("DEPRECATION") i.getParcelableExtra(Intent.EXTRA_STREAM)
        else -> null
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        incomingUri(intent)?.let { incomingApk = it }
        openRequestOf(intent)?.let { openRequest = it }
    }

    /** Deep link: OpenRequest(screen, pkg, crash file) from a notification, the launch splash or a shortcut. */
    private fun openRequestOf(i: Intent?): com.milad.micloner.ui.OpenRequest? {
        val open = i?.getStringExtra(com.milad.micloner.core.Notifications.EXTRA_OPEN) ?: return null
        val rawFile = i.getStringExtra(com.milad.micloner.core.Notifications.EXTRA_LOG_FILE)
        val safeFile = rawFile?.takeIf { it.isNotBlank() && !it.contains('/') && !it.contains('\\') && !it.contains("..") && !it.contains('\u0000') }
        return com.milad.micloner.ui.OpenRequest(
            open,
            i.getStringExtra(com.milad.micloner.core.Notifications.EXTRA_LOG_PKG),
            safeFile,
            i.getIntExtra("space_user", -1),
        )
    }
}
