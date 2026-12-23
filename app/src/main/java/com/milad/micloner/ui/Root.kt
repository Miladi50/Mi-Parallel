package com.milad.micloner.ui

import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import com.milad.micloner.MiParallelApp
import com.milad.micloner.R
import com.milad.micloner.core.AppGraph
import com.milad.micloner.core.Notifications
import com.milad.micloner.data.AppSettings
import com.milad.micloner.ui.logs.LogsScreen
import com.milad.micloner.ui.settings.SettingsScreen
import com.milad.micloner.ui.space.AddProgressSheet
import com.milad.micloner.ui.space.SpaceScreen
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

val LocalGraph = staticCompositionLocalOf<AppGraph> { error("no graph") }

/** Deep link into the app: screen ("logs", "updates", "pick_apk", "settings") with an optional app / crash file. */
data class OpenRequest(val open: String, val pkg: String? = null, val file: String? = null, val user: Int = -1)

/** Filter handed to the Logs screen when it is opened for one app or one crash report. */
data class LogsTarget(val pkg: String? = null, val file: String? = null, val nonce: Int = 0)

private enum class Tab(val icon: Int, val label: Int) {
    SPACE(R.drawable.ms_layers, R.string.tab_space),
    LOGS(R.drawable.ms_description, R.string.tab_logs),
    SETTINGS(R.drawable.ms_settings, R.string.tab_settings),
}

@Composable
fun MiParallelRoot(
    settings: AppSettings,
    incomingApk: Uri?,
    onIncomingConsumed: () -> Unit,
    openRequest: OpenRequest?,
    onOpenConsumed: () -> Unit,
) {
    val context = LocalContext.current
    val graph = LocalGraph.current
    val store = (context.applicationContext as MiParallelApp).space
    var unlocked by rememberSaveable { mutableStateOf(false) }
    var stoppedAt by rememberSaveable { mutableStateOf(0L) }
    val lifecycleOwner = androidx.lifecycle.compose.LocalLifecycleOwner.current
    val currentAutoLock by androidx.compose.runtime.rememberUpdatedState(settings.autoLockSec)
    val currentPin by androidx.compose.runtime.rememberUpdatedState(settings.lockPin)
    androidx.compose.runtime.DisposableEffect(lifecycleOwner) {
        val obs = androidx.lifecycle.LifecycleEventObserver { _, event ->
            when (event) {
                androidx.lifecycle.Lifecycle.Event.ON_STOP -> {
                    // Skip configuration changes (rotation) so rotating the phone doesn't trigger auto-lock.
                    var ctx: android.content.Context? = context
                    while (ctx is android.content.ContextWrapper && ctx !is android.app.Activity) ctx = ctx.baseContext
                    val act = ctx as? android.app.Activity
                    if (act?.isChangingConfigurations != true && unlocked && currentPin != null && currentAutoLock != 0) {
                        stoppedAt = android.os.SystemClock.elapsedRealtime()
                    }
                }
                androidx.lifecycle.Lifecycle.Event.ON_START -> {
                    val t = stoppedAt
                    if (t > 0L && currentPin != null && currentAutoLock != 0) {
                        val elapsedMs = android.os.SystemClock.elapsedRealtime() - t
                        val limitMs = if (currentAutoLock < 0) 0L else currentAutoLock * 1000L
                        if (elapsedMs < 0L || elapsedMs >= limitMs) unlocked = false
                    }
                    stoppedAt = 0L
                }
                else -> {}
            }
        }
        lifecycleOwner.lifecycle.addObserver(obs)
        onDispose { lifecycleOwner.lifecycle.removeObserver(obs) }
    }
    val pin = settings.lockPin
    if (pin != null && !unlocked) {
        LockGate(pin) { unlocked = true }
        return
    }
    var tab by rememberSaveable { mutableStateOf(Tab.SPACE) }
    var logsTarget by remember { mutableStateOf(LogsTarget()) }
    var nonce by remember { mutableIntStateOf(0) }
    var progressOpen by rememberSaveable { mutableStateOf(false) }
    var pickApk by remember { mutableStateOf(false) }
    var openPerms by remember { mutableStateOf(false) }
    var openApp by remember { mutableStateOf<Pair<String, Int>?>(null) }
    val viewLog: (String?, String?) -> Unit = { pkg, file -> nonce++; logsTarget = LogsTarget(pkg, file, nonce); progressOpen = false; tab = Tab.LOGS }

    LaunchedEffect(openRequest) {
        val r = openRequest ?: return@LaunchedEffect
        when (r.open) {
            Notifications.OPEN_LOGS -> viewLog(r.pkg, r.file)
            Notifications.OPEN_UPDATES, "settings" -> tab = Tab.SETTINGS
            "pick_apk" -> { tab = Tab.SPACE; pickApk = true }
            // 1.12: Permission check (home row, Settings, the "Tap to open" notification) and an app's page in a space
            "permissions" -> { tab = Tab.SPACE; openPerms = true }
            "app" -> { if (r.pkg != null) { tab = Tab.SPACE; openApp = r.pkg to r.user.coerceAtLeast(0) } }
        }
        onOpenConsumed()
    }
    // "Open with Mi Parallel" on an APK / XAPK / APKS / APKM: add it to the selected space
    LaunchedEffect(incomingApk) {
        val uri = incomingApk ?: return@LaunchedEffect
        onIncomingConsumed()
        if (store == null || !store.available) { Toast.makeText(context, R.string.space_unavailable_short, Toast.LENGTH_LONG).show(); return@LaunchedEffect }
        when (val prep = withContext(Dispatchers.IO) { com.milad.micloner.space.SplitBundleInstaller.prepare(context, uri) }) {
            is com.milad.micloner.space.SplitBundleInstaller.PrepareResult.Ready -> {
                tab = Tab.SPACE
                withContext(Dispatchers.IO) { store.queue.enqueueApk(prep.apk, store.selectedSpace) }
                progressOpen = true
            }
            is com.milad.micloner.space.SplitBundleInstaller.PrepareResult.Error -> {
                val res = when (prep.reasonKey) {
                    "no_base" -> R.string.bundle_no_base
                    "too_large" -> R.string.bundle_too_large
                    else -> R.string.bundle_bad_zip
                }
                Toast.makeText(context, res, Toast.LENGTH_LONG).show()
            }
        }
    }

    BackHandler(enabled = tab != Tab.SPACE) { tab = Tab.SPACE }

    Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
        AnimatedContent(tab, transitionSpec = { fadeIn(tween(180)) togetherWith fadeOut(tween(120)) }, label = "tab") { t ->
            when (t) {
                Tab.SPACE -> SpaceScreen(
                    onShowProgress = { progressOpen = true },
                    onViewLog = { viewLog(it, null) },
                    pickApk = pickApk,
                    onPickApkConsumed = { pickApk = false },
                    openPerms = openPerms,
                    onOpenPermsConsumed = { openPerms = false },
                    openApp = openApp,
                    onOpenAppConsumed = { openApp = null },
                )
                Tab.LOGS -> LogsScreen(logsTarget)
                Tab.SETTINGS -> SettingsScreen(settings, onOpenLogs = { viewLog(null, null) }, onOpenPermissions = { tab = Tab.SPACE; openPerms = true })
            }
        }
        NavBar(tab, Modifier.align(Alignment.BottomCenter)) { tab = it }
    }
    if (progressOpen && store != null) AddProgressSheet(store, onDismiss = { progressOpen = false }, onViewLog = { viewLog(it, null) })
    SelfUpdatePrompt(graph)
    var whatsNew by remember { mutableStateOf(WhatsNew.shouldShow(context)) }
    val wnOpen by WhatsNew.open.collectAsState()
    if (whatsNew || wnOpen) WhatsNew.Sheet(onDismiss = { whatsNew = false; WhatsNew.open.value = false; WhatsNew.markSeen(context) })
}

fun copyApk(context: android.content.Context, uri: Uri): File? = runCatching {
    val dir = File(context.cacheDir, "space-import").apply { mkdirs() }
    val out = File(dir, "import_${System.currentTimeMillis()}.apk")
    context.contentResolver.openInputStream(uri)!!.use { i -> out.outputStream().use { o -> i.copyTo(o) } }
    out
}.getOrNull()

@Composable
private fun NavBar(current: Tab, modifier: Modifier, onSelect: (Tab) -> Unit) {
    val c = MaterialTheme.colorScheme
    Surface(
        modifier = modifier.navigationBarsPadding().padding(bottom = 14.dp),
        shape = CircleShape, color = c.surfaceContainer, shadowElevation = 6.dp, tonalElevation = 3.dp,
    ) {
        Row(Modifier.padding(6.dp).height(60.dp), horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
            Tab.entries.forEach { t ->
                val sel = t == current
                val bg by animateColorAsState(if (sel) c.secondaryContainer else c.surfaceContainer, label = "navbg")
                Row(
                    Modifier.height(48.dp).background(bg, CircleShape)
                        .selectable(selected = sel, role = Role.Tab, onClick = { onSelect(t) })
                        .padding(horizontal = 18.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(painterResource(t.icon), null, tint = if (sel) c.onSecondaryContainer else c.onSurfaceVariant, modifier = Modifier.size(22.dp))
                    if (sel) {
                        Spacer(Modifier.width(8.dp))
                        Text(stringResource(t.label), style = MaterialTheme.typography.labelLarge, color = c.onSecondaryContainer, maxLines = 1)
                    }
                }
            }
        }
    }
}

/** Mi Parallel's own lock (Settings → App lock): the PIN before anything is shown. */
@Composable
private fun LockGate(stored: String, onOk: () -> Unit) {
    val graph = LocalGraph.current
    Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background).navigationBarsPadding(), verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) {
        com.milad.micloner.ui.components.VerifiedPinPad(
            stored = stored,
            title = stringResource(R.string.lock_enter_pin),
            subtitle = stringResource(R.string.app_name),
            length = 4,
            onUpgrade = { newHash -> graph.scope.launch { graph.settings.setLockPin(newHash) } },
            onVerified = onOk,
        )
    }
}
