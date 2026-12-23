package com.milad.micloner.ui.logs

import android.content.Context
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import android.graphics.Bitmap
import android.text.format.DateUtils
import android.widget.Toast
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.milad.micloner.MiParallelApp
import com.milad.micloner.R
import com.milad.micloner.core.CrashReport
import com.milad.micloner.core.LogEvent
import com.milad.micloner.core.LogStore
import com.milad.micloner.space.SpaceStore
import com.milad.micloner.ui.LogsTarget
import com.milad.micloner.ui.components.AppIcon
import com.milad.micloner.ui.components.BitmapIcon
import com.milad.micloner.ui.components.EmptyHint
import com.milad.micloner.ui.components.navClearance
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.text.SimpleDateFormat
import java.util.Locale

/*
 * 1.8: the Reports screen, redesigned.
 *
 * Before, every entry showed a raw package name ("ir.sep.sesoot") and an engine event code ("process_died") in
 * monospace, and crash cards read "724 · java · #0" — the user could not tell which entry belonged to which app.
 * Now every entry carries the app's real name and icon (package name small underneath), the screen opens on one card
 * per app with a status badge, events have plain titles and a one-line summary, and the technical text sits under an
 * expandable "Technical details" with a copy button. The shared report zip keeps its format.
 */

private data class LogsData(val events: List<LogEvent>, val crashes: List<CrashInfo>)

/** A crash report plus the exception it ends with, read once from the file. */
private data class CrashInfo(val report: CrashReport, val exType: String, val reason: String)

private enum class Health { OK, CRASHED, HANG, NOT_STARTING, IDLE }

private data class AppSummary(
    val pkg: String,
    val userId: Int,
    val health: Health,
    val lastLaunch: Long,
    val lastActivity: Long,
    val crashes: Int,
    val hangs: Int,
    val events: Int,
    val problem: String?,
)

/** How an app is shown: name and icon from the space, else from the phone, else the package name. */
private data class Who(val label: String, val icon: Bitmap?)

/** Engine event types that only matter when debugging; hidden unless "Technical events" is on. */
private val TECHNICAL = setOf("classpath", "apk_probe", "locale", "process_bind", "stub_activity", "launch_request", "add_queue", "install_start")

private val TIME_FMT = object : ThreadLocal<SimpleDateFormat>() {
    override fun initialValue() = SimpleDateFormat("yyyy-MM-dd HH:mm:ss.SSS", Locale.US)
}

private fun LogEvent.millis(): Long = runCatching { TIME_FMT.get()!!.parse(time)?.time }.getOrNull() ?: 0L

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LogsScreen(target: LogsTarget) {
    val context = LocalContext.current
    val c = MaterialTheme.colorScheme
    val scope = rememberCoroutineScope()
    val store = (context.applicationContext as MiParallelApp).space
    justNow = stringResource(R.string.rp_just_now)
    val appsFlow = remember(store) { store?.apps ?: kotlinx.coroutines.flow.MutableStateFlow<Map<Int, List<com.milad.micloner.space.SpaceApp>>?>(null) }
    val storeApps by appsFlow.collectAsState()
    var reload by remember { mutableIntStateOf(0) }
    val data by produceState<LogsData?>(null, reload) {
        value = withContext(Dispatchers.IO) {
            LogsData(LogStore.events(context).asReversed(), LogStore.crashes(context).map { readCrash(it) })
        }
    }
    var tab by remember(target) { mutableIntStateOf(if (target.pkg != null || target.file != null) 1 else 0) }
    var query by remember { mutableStateOf("") }
    var pkg by remember(target) { mutableStateOf(target.pkg) }
    var space by remember { mutableStateOf<Int?>(null) }
    var minLevel by remember { mutableIntStateOf(0) }
    var technical by remember { mutableStateOf(false) }
    var openCrash by remember { mutableStateOf<File?>(null) }
    var confirmClear by remember { mutableStateOf(false) }
    var sharing by remember { mutableStateOf(false) }
    // 1.9: "Save to device" — the same zip, written where the user picks (ACTION_CREATE_DOCUMENT, no permission)
    var saving by remember { mutableStateOf(false) }
    val snackbar = remember { SnackbarHostState() }
    val saveLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/zip")) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        saving = true
        scope.launch {
            val ok = withContext(Dispatchers.IO) {
                runCatching { LogStore.saveTo(context, LogStore.buildReport(context, summary(store)), uri) }.isSuccess
            }
            saving = false
            snackbar.showSnackbar(context.getString(if (ok) R.string.rp_save_done else R.string.rp_save_failed))
        }
    }
    LaunchedEffect(target) {
        val f = target.file ?: return@LaunchedEffect
        if (f.isBlank() || f.contains('/') || f.contains('\\') || f.contains("..") || f.contains('\u0000')) return@LaunchedEffect
        val base = runCatching { File(LogStore.root(context), "crashes").canonicalFile }.getOrNull() ?: return@LaunchedEffect
        val file = runCatching { File(base, f).canonicalFile }.getOrNull() ?: return@LaunchedEffect
        if (file.path.startsWith(base.path + File.separator) && file.isFile) openCrash = file
    }

    val d = data
    val allPkgs = remember(d) {
        d?.events?.mapNotNull { it.pkg }?.plus(d.crashes.map { it.report.pkg })?.filter { it != "host" }?.distinct()?.sorted().orEmpty()
    }
    // names and icons for every package in the log, resolved off the main thread
    val who by produceState<Map<String, Who>>(emptyMap(), allPkgs, storeApps) {
        value = withContext(Dispatchers.IO) { allPkgs.associateWith { resolveWho(context, store, it) } }
    }
    fun whoOf(p: String?): Who = when {
        p == null || p == "host" -> Who(context.getString(R.string.rp_mi_parallel), null)
        else -> who[p] ?: Who(p, null)
    }
    fun spaceLabel(u: Int): String = store?.spaceName(u) ?: context.getString(R.string.rp_space, u + 1)

    val summaries = remember(d) { d?.let { summarize(it) }.orEmpty() }
    val spaces = remember(d) { d?.events?.map { it.userId }?.filter { it >= 0 }?.distinct()?.sorted().orEmpty() }
    val events = remember(d, query, pkg, space, minLevel, technical, who) {
        d?.events.orEmpty().filter { e ->
            (pkg == null || e.pkg == pkg) && (space == null || e.userId == space) && e.levelRank >= minLevel &&
                (technical || e.type !in TECHNICAL || e.levelRank >= 3) &&
                (query.isBlank() || e.message.contains(query, true) || e.type.contains(query, true) ||
                    (e.pkg?.contains(query, true) == true) || (e.pkg != null && who[e.pkg]?.label?.contains(query, true) == true))
        }
    }
    val crashes = remember(d, pkg, space) { d?.crashes.orEmpty().filter { (pkg == null || it.report.pkg == pkg) && (space == null || it.report.userId == space) } }
    val okCount = summaries.count { it.health == Health.OK || it.health == Health.IDLE }
    val issueCount = summaries.size - okCount

    Box(Modifier.fillMaxSize().background(c.background).windowInsetsPadding(WindowInsets.statusBars)) {
        LazyColumn(
            Modifier.fillMaxSize(),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = navClearance() + 24.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            item(key = "header") {
                Row(Modifier.fillMaxWidth().padding(start = 4.dp, top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(stringResource(R.string.logs_title), style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold)
                        Text(stringResource(R.string.logs_sub), style = MaterialTheme.typography.bodySmall, color = c.onSurfaceVariant)
                    }
                    IconButton(onClick = { reload++ }) { Icon(painterResource(R.drawable.ms_refresh), stringResource(R.string.logs_refresh)) }
                    IconButton(onClick = { confirmClear = true }) { Icon(painterResource(R.drawable.ms_delete), stringResource(R.string.logs_clear)) }
                }
            }
            item(key = "stats") {
                Row(Modifier.fillMaxWidth().padding(top = 6.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    StatTile(okCount, stringResource(R.string.rp_stat_ok), okContainer(), onOk(), R.drawable.ms_check, Modifier.weight(1f))
                    StatTile(issueCount, stringResource(R.string.rp_stat_issues), if (issueCount > 0) c.errorContainer else c.surfaceContainerHigh,
                        if (issueCount > 0) c.onErrorContainer else c.onSurfaceVariant, R.drawable.ms_warning, Modifier.weight(1f))
                    StatTile(d?.crashes?.size ?: 0, stringResource(R.string.rp_stat_crashes), c.surfaceContainerHigh, c.onSurface, R.drawable.ms_bug_report, Modifier.weight(1f))
                }
            }
            item(key = "share") {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilledTonalButton(
                        enabled = !sharing,
                        onClick = {
                            sharing = true
                            scope.launch {
                                val f = withContext(Dispatchers.IO) { runCatching { LogStore.buildReport(context, summary(store)) }.getOrNull() }
                                sharing = false
                                if (f == null) Toast.makeText(context, R.string.logs_share_failed, Toast.LENGTH_LONG).show()
                                else runCatching { LogStore.share(context, f, context.getString(R.string.logs_share)) }
                            }
                        },
                        shape = CircleShape, modifier = Modifier.weight(1f).height(48.dp),
                    ) {
                        Icon(painterResource(R.drawable.ms_share), null, Modifier.size(18.dp)); Spacer(Modifier.width(8.dp))
                        Text(stringResource(if (sharing) R.string.logs_preparing else R.string.logs_share), maxLines = 1)
                    }
                    OutlinedButton(
                        enabled = !saving,
                        onClick = { runCatching { saveLauncher.launch(LogStore.saveName()) }.onFailure {
                            scope.launch { snackbar.showSnackbar(context.getString(R.string.rp_save_failed)) }
                        } },
                        shape = CircleShape, modifier = Modifier.weight(1f).height(48.dp),
                    ) {
                        Icon(painterResource(R.drawable.ms_download), null, Modifier.size(18.dp)); Spacer(Modifier.width(8.dp))
                        Text(stringResource(if (saving) R.string.logs_preparing else R.string.rp_save), maxLines = 1)
                    }
                }
            }
            item(key = "tabs") {
                SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth().padding(top = 4.dp)) {
                    listOf(R.string.rp_tab_apps to R.drawable.ms_apps, R.string.rp_tab_events to R.drawable.ms_description).forEachIndexed { i, (res, icon) ->
                        SegmentedButton(
                            selected = tab == i, onClick = { tab = i },
                            shape = SegmentedButtonDefaults.itemShape(i, 2),
                            icon = { SegmentedButtonDefaults.Icon(tab == i) { Icon(painterResource(icon), null, Modifier.size(18.dp)) } },
                        ) { Text(stringResource(res), maxLines = 1) }
                    }
                }
            }
            if (d == null) {
                item(key = "loading") { Box(Modifier.fillMaxWidth().padding(48.dp), contentAlignment = Alignment.Center) { CircularProgressIndicator() } }
                return@LazyColumn
            }
            if (tab == 0) {
                if (summaries.isEmpty()) item(key = "apps-empty") { EmptyHint(R.drawable.ms_apps, stringResource(R.string.rp_apps_empty)) }
                items(summaries, key = { "a" + it.userId + "/" + it.pkg }) { s ->
                    AppCard(s, whoOf(s.pkg), spaceLabel(s.userId), showSpace = spaces.size > 1 || s.userId > 0) {
                        pkg = s.pkg; space = s.userId; tab = 1
                    }
                }
            } else {
                if (pkg != null) {
                    item(key = "selected") {
                        val s = summaries.firstOrNull { it.pkg == pkg && (space == null || it.userId == space) }
                        SelectedAppHeader(pkg!!, whoOf(pkg), s, onClear = { pkg = null; space = null })
                    }
                }
                item(key = "filters") {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(
                            value = query, onValueChange = { query = it }, singleLine = true, modifier = Modifier.fillMaxWidth(),
                            placeholder = { Text(stringResource(R.string.logs_search)) },
                            leadingIcon = { Icon(painterResource(R.drawable.ms_search), null) },
                            trailingIcon = { if (query.isNotEmpty()) IconButton(onClick = { query = "" }) { Icon(painterResource(R.drawable.ms_close), null) } },
                            shape = CircleShape,
                        )
                        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                            AppPicker(pkg, allPkgs, ::whoOf) { pkg = it }
                            if (spaces.size > 1) Picker(
                                label = space?.let { spaceLabel(it) } ?: stringResource(R.string.logs_all_spaces),
                                selected = space != null,
                                options = listOf<Pair<Int?, String>>(null to stringResource(R.string.logs_all_spaces)) + spaces.map { it to spaceLabel(it) },
                                onPick = { space = it },
                            )
                            listOf(0 to R.string.logs_level_all, 3 to R.string.logs_level_warn, 4 to R.string.logs_level_error).forEach { (lv, label) ->
                                FilterChip(selected = minLevel == lv, onClick = { minLevel = lv }, label = { Text(stringResource(label)) })
                            }
                            FilterChip(selected = technical, onClick = { technical = !technical }, label = { Text(stringResource(R.string.rp_show_technical)) },
                                leadingIcon = { Icon(painterResource(R.drawable.ms_code), null, Modifier.size(18.dp)) })
                        }
                    }
                }
                if (crashes.isNotEmpty()) {
                    item(key = "ch") { SectionLabel(stringResource(R.string.logs_crashes, crashes.size)) }
                    items(crashes.take(30), key = { "c" + it.report.file.name }) { cr ->
                        CrashCard(cr, whoOf(cr.report.pkg), spaceLabel(cr.report.userId)) { openCrash = cr.report.file }
                    }
                }
                item(key = "eh") { SectionLabel(stringResource(R.string.logs_events, events.size)) }
                if (events.isEmpty()) item(key = "empty") { EmptyHint(R.drawable.ms_description, stringResource(R.string.rp_events_empty)) }
                items(events.take(1500), key = null) { e -> EventCard(e, whoOf(e.pkg), showApp = pkg == null) }
            }
        }
        SnackbarHost(snackbar, Modifier.align(Alignment.BottomCenter).padding(bottom = navClearance() + 8.dp))
    }

    openCrash?.let { f ->
        TextSheet(
            title = remember(f) { CrashWatcherName.title(context, f, ::whoOf) },
            body = remember(f) { runCatching { f.readText() }.getOrDefault("") },
            onDismiss = { openCrash = null },
            onShare = { runCatching { LogStore.share(context, LogStore.shareable(context, f), context.getString(R.string.logs_share)) } },
        )
    }
    if (confirmClear) AlertDialog(
        onDismissRequest = { confirmClear = false },
        title = { Text(stringResource(R.string.logs_clear)) },
        text = { Text(stringResource(R.string.logs_clear_confirm)) },
        confirmButton = { TextButton(onClick = { confirmClear = false; scope.launch { withContext(Dispatchers.IO) { LogStore.clear(context) }; reload++ } }) { Text(stringResource(R.string.logs_clear), color = c.error) } },
        dismissButton = { TextButton(onClick = { confirmClear = false }) { Text(stringResource(R.string.cancel)) } },
    )
}

private object CrashWatcherName {
    fun title(context: Context, f: File, whoOf: (String?) -> Who): String {
        val n = com.milad.micloner.core.CrashWatcher.parse(f.name) ?: return f.name
        return whoOf(n.pkg).label + " · " + context.getString(R.string.rp_crash)
    }
}

// ---- data -----------------------------------------------------------------------------------------------------

private fun resolveWho(context: Context, store: SpaceStore?, pkg: String): Who {
    store?.apps?.value?.values?.flatten()?.firstOrNull { it.packageName == pkg }?.let { return Who(it.title, it.icon) }
    val pm = context.packageManager
    runCatching {
        val ai = pm.getApplicationInfo(pkg, 0)
        return Who(pm.getApplicationLabel(ai).toString(), null)
    }
    runCatching {
        val ai = top.niunaijun.blackbox.BlackBoxCore.getBPackageManager().getApplicationInfo(pkg, 0, 0)
        if (ai != null) return Who(top.niunaijun.blackbox.BlackBoxCore.getPackageManager().getApplicationLabel(ai).toString(), null)
    }
    return Who(pkg, null)
}

/** Reads the exception a crash report ends with: the deepest "Caused by:", else the first exception line. */
private fun readCrash(r: CrashReport): CrashInfo {
    val lines = runCatching { r.file.bufferedReader().useLines { s -> s.take(400).toList() } }.getOrDefault(emptyList())
    val body = lines.dropWhile { it.isNotBlank() }.dropWhile { it.isBlank() }
    val first = body.firstOrNull { it.isNotBlank() && !it.startsWith("\t") && !it.startsWith(" ") }
    val cause = body.lastOrNull { it.startsWith("Caused by: ") }?.removePrefix("Caused by: ")
    // a wrapper with nothing useful ("…UncaughtExceptionException: Native stack trace:") gives way to its cause
    val pick = when {
        first == null -> cause
        cause != null && (first.contains("UncaughtExceptionException") || first.endsWith(":") || first.contains("RemoteException")) -> cause
        else -> first
    } ?: return CrashInfo(r, r.kind, "")
    val cls = pick.substringBefore(':').trim()
    val msg = pick.substringAfter(':', "").trim()
    val simple = cls.substringAfterLast('.').substringAfterLast('$')
    return CrashInfo(r, simple.ifBlank { r.kind }, msg.take(160))
}

private fun summarize(d: LogsData): List<AppSummary> {
    val byApp = d.events.filter { it.pkg != null && it.pkg != "host" }.groupBy { it.pkg!! to it.userId.coerceAtLeast(0) }
    val crashByApp = d.crashes.groupBy { it.report.pkg to it.report.userId.coerceAtLeast(0) }
    val keys = (byApp.keys + crashByApp.keys).filter { it.first != "host" }.toSet()
    return keys.map { key ->
        val evs = byApp[key].orEmpty()                       // newest first
        val crs = crashByApp[key].orEmpty()
        val lastLaunch = evs.firstOrNull { it.type == "launch_ring" || it.type == "launch_request" }?.millis() ?: 0L
        val since = evs.filter { it.millis() >= lastLaunch }
        val crashSince = if (lastLaunch > 0) since.firstOrNull { it.type == "crash" } else null
        val crashFileSince = crs.firstOrNull { it.report.time >= lastLaunch && lastLaunch > 0 }
        val failed = since.firstOrNull { it.type in setOf("app_create_failed", "launch_failed", "process_start_failed") }
        val hang = since.firstOrNull { it.type == "hang" }
        val hangEnd = since.firstOrNull { it.type == "hang_end" }
        val started = since.any { it.type == "activity_create" || it.type == "app_created" }
        val health = when {
            crashSince != null || crashFileSince != null -> Health.CRASHED
            failed != null -> Health.NOT_STARTING
            hang != null && (hangEnd == null || hangEnd.millis() < hang.millis()) -> Health.HANG
            started -> Health.OK
            lastLaunch > 0 && System.currentTimeMillis() - lastLaunch > 30_000 -> Health.NOT_STARTING
            lastLaunch > 0 -> Health.OK
            else -> Health.IDLE
        }
        val problem = when (health) {
            Health.CRASHED -> crashFileSince?.let { it.exType + if (it.reason.isNotBlank()) ": " + it.reason else "" }
                ?: crashSince?.message?.lineSequence()?.firstOrNull()?.removePrefix("uncaught ")?.substringBefore(" on ")?.take(140)
            Health.NOT_STARTING -> failed?.message?.lineSequence()?.firstOrNull()?.take(140)
            Health.HANG -> hang?.message?.lineSequence()?.firstOrNull()?.take(140)
            else -> null
        }
        AppSummary(
            pkg = key.first, userId = key.second, health = health, lastLaunch = lastLaunch,
            lastActivity = maxOf(evs.firstOrNull()?.millis() ?: 0L, crs.firstOrNull()?.report?.time ?: 0L),
            crashes = maxOf(crs.size, evs.count { it.type == "crash" }), hangs = evs.count { it.type == "hang" }, events = evs.size,
            problem = problem,
        )
    }.sortedWith(compareBy<AppSummary> { if (it.health == Health.OK || it.health == Health.IDLE) 1 else 0 }.thenByDescending { it.lastActivity })
}

private fun summary(store: SpaceStore?): String = buildString {
    append("Spaces and apps:\n")
    val apps = store?.apps?.value.orEmpty()
    store?.spaces?.value.orEmpty().forEach { s ->
        append("  space ").append(s.id).append(if (s.name.isNotBlank()) " (" + s.name + ")" else "").append(":\n")
        apps[s.id].orEmpty().forEach { a ->
            append("    ").append(a.packageName).append(' ').append(a.versionName ?: "")
            if (a.title.isNotBlank() && a.title != a.packageName) append("  \"").append(a.title).append('"')
            append(if (a.fakeLocation != null) " [fake location]" else "").append('\n')
        }
    }
}

// ---- human text -----------------------------------------------------------------------------------------------

private fun eventTitle(context: Context, type: String): String {
    val id = when (type) {
        "process_died" -> R.string.rp_ev_process_died; "crash" -> R.string.rp_ev_crash; "hang" -> R.string.rp_ev_hang
        "hang_end" -> R.string.rp_ev_hang_end; "app_created" -> R.string.rp_ev_app_created; "activity_create" -> R.string.rp_ev_activity_create
        "launch_ring" -> R.string.rp_ev_launch_ring; "launch_request" -> R.string.rp_ev_launch_request; "process_start" -> R.string.rp_ev_process_start
        "process_bind" -> R.string.rp_ev_process_bind; "classpath" -> R.string.rp_ev_classpath; "apk_probe" -> R.string.rp_ev_apk_probe
        "locale" -> R.string.rp_ev_locale; "play_route" -> R.string.rp_ev_play_route; "install_start" -> R.string.rp_ev_install_start
        "install_ok" -> R.string.rp_ev_install_ok; "install_failed" -> R.string.rp_ev_install_failed; "add_queue" -> R.string.rp_ev_add_queue
        "app_updated" -> R.string.rp_ev_app_updated; "app_update" -> R.string.rp_ev_app_update; "app_create_failed" -> R.string.rp_ev_app_create_failed
        "crash_loop" -> R.string.rp_ev_crash_loop; "stub_activity" -> R.string.rp_ev_stub_activity; "launch_failed" -> R.string.rp_ev_launch_failed
        "process_start_failed" -> R.string.rp_ev_process_start_failed; "bind_refused" -> R.string.rp_ev_bind_refused
        "stale_service" -> R.string.rp_ev_stale_service; "slot_conflict" -> R.string.rp_ev_slot_conflict
        "activity_resumed" -> R.string.rp_ev_activity_resumed
        "bg_start_blocked" -> R.string.rp_ev_bg_start_blocked; "notif_muted" -> R.string.rp_ev_notif_muted
        "notif_fix" -> R.string.rp_ev_notif_fix; "settings_route" -> R.string.rp_ev_settings_route
        "share_into" -> R.string.rp_ev_share_into; "app_permission_fix" -> R.string.rp_ev_permission_fix
        else -> 0
    }
    return if (id != 0) context.getString(id) else type.replace('_', ' ').replaceFirstChar { it.uppercase() }
}

/** "com.x:sandboxed_process0 (stub :p9) died" -> "helper process sandboxed_process0" / "main process". */
private fun processPart(context: Context, e: LogEvent): String? {
    val p = e.pkg ?: return null
    val i = e.message.indexOf(p)
    if (i < 0) return null
    var j = i + p.length
    if (j < e.message.length && e.message[j] == ':') {
        val start = j + 1
        j = start
        while (j < e.message.length && (e.message[j].isLetterOrDigit() || e.message[j] == '_' || e.message[j] == '.')) j++
        val sub = e.message.substring(start, j)
        if (sub.isNotEmpty()) return context.getString(R.string.rp_process_sub, sub)
    }
    return context.getString(R.string.rp_process_main)
}

private fun exPlain(context: Context, type: String): String = context.getString(
    when {
        type.contains("Security") -> R.string.rp_ex_security
        type.contains("NullPointer") -> R.string.rp_ex_npe
        type.contains("ClassNotFound") || type.contains("NoClassDef") -> R.string.rp_ex_cnf
        type.contains("UnsatisfiedLink") -> R.string.rp_ex_link
        type.contains("OutOfMemory") -> R.string.rp_ex_oom
        type.contains("IllegalState") -> R.string.rp_ex_state
        type.contains("IllegalArgument") -> R.string.rp_ex_arg
        type.contains("Runtime") -> R.string.rp_ex_runtime
        else -> R.string.rp_ex_other
    },
)

private fun eventSummary(context: Context, e: LogEvent): String {
    val first = e.message.lineSequence().firstOrNull().orEmpty()
    return when (e.type) {
        "process_died", "process_start", "process_bind" -> processPart(context, e) ?: first
        "app_created" -> Regex("""in (\d+ ms)""").find(first)?.let { context.getString(R.string.rp_sum_started_in, it.groupValues[1]) } ?: first
        "hang" -> Regex("""for (\d+) ms""").find(first)?.let {
            context.getString(R.string.rp_sum_hang, String.format(Locale.getDefault(), "%.1f", it.groupValues[1].toLong() / 1000.0))
        } ?: first
        "play_route" -> if (first.contains("result=1") || first.contains("result=true")) context.getString(R.string.rp_sum_play_ok) else context.getString(R.string.rp_sum_play_no)
        "crash" -> {
            val ex = first.removePrefix("uncaught ").substringBefore(" on ").substringBefore(" → ")
            val cls = ex.substringBefore(':').substringAfterLast('.').substringAfterLast('$')
            exPlain(context, cls) + " · " + cls
        }
        "activity_create" -> first.substringBefore(" in ").substringAfterLast('.')
        else -> first.take(120)
    }
}

// ---- pieces ---------------------------------------------------------------------------------------------------

@Composable
private fun okContainer(): Color = if (MaterialTheme.colorScheme.background.luminanceSafe() < 0.5f) Color(0xFF1E3A2A) else Color(0xFFD5F2DF)

@Composable
private fun onOk(): Color = if (MaterialTheme.colorScheme.background.luminanceSafe() < 0.5f) Color(0xFFA8E6BF) else Color(0xFF0F5132)

private fun Color.luminanceSafe(): Float = 0.2126f * red + 0.7152f * green + 0.0722f * blue

@Composable
private fun healthColors(h: Health): Pair<Color, Color> {
    val c = MaterialTheme.colorScheme
    return when (h) {
        Health.OK -> okContainer() to onOk()
        Health.IDLE -> c.surfaceContainerHighest to c.onSurfaceVariant
        Health.CRASHED, Health.NOT_STARTING -> c.errorContainer to c.onErrorContainer
        Health.HANG -> Color(0xFFFFE08A) to Color(0xFF5A4300)
    }
}

@Composable
private fun healthLabel(h: Health): String = stringResource(
    when (h) {
        Health.OK -> R.string.rp_status_ok; Health.IDLE -> R.string.rp_status_idle; Health.CRASHED -> R.string.rp_status_crashed
        Health.HANG -> R.string.rp_status_hang; Health.NOT_STARTING -> R.string.rp_status_not_starting
    },
)

@Composable
private fun HealthBadge(h: Health) {
    val (bg, fg) = healthColors(h)
    Row(Modifier.clip(CircleShape).background(bg).padding(horizontal = 10.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(7.dp).clip(CircleShape).background(fg))
        Spacer(Modifier.width(6.dp))
        Text(healthLabel(h), style = MaterialTheme.typography.labelMedium, color = fg, maxLines = 1, softWrap = false)
    }
}

@Composable
private fun AppAvatar(pkg: String?, who: Who, size: Dp) {
    when {
        who.icon != null -> BitmapIcon(who.icon, size)
        pkg != null && pkg != "host" -> AppIcon(pkg, size)
        else -> Box(Modifier.size(size).clip(CircleShape).background(MaterialTheme.colorScheme.primaryContainer), contentAlignment = Alignment.Center) {
            Icon(painterResource(R.drawable.ms_layers), null, tint = MaterialTheme.colorScheme.onPrimaryContainer, modifier = Modifier.size(size * 0.55f))
        }
    }
}

@Composable
private fun PkgLine(pkg: String) {
    Text(pkg, style = MaterialTheme.typography.labelSmall.copy(textDirection = TextDirection.Ltr), color = MaterialTheme.colorScheme.outline,
        maxLines = 1, overflow = TextOverflow.Ellipsis)
}

@Composable
private fun StatTile(n: Int, label: String, bg: Color, fg: Color, icon: Int, modifier: Modifier) {
    Column(modifier.clip(RoundedCornerShape(22.dp)).background(bg).padding(horizontal = 14.dp, vertical = 12.dp)) {
        Icon(painterResource(icon), null, tint = fg, modifier = Modifier.size(20.dp))
        Spacer(Modifier.height(6.dp))
        Text(String.format(Locale.getDefault(), "%d", n), style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold, color = fg)
        Text(label, style = MaterialTheme.typography.labelMedium, color = fg, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

private var justNow: String = "Just now"

private fun relative(t: Long): String = when {
    t <= 0 -> ""
    System.currentTimeMillis() - t in 0 until 60_000 -> justNow
    else -> DateUtils.getRelativeTimeSpanString(t, System.currentTimeMillis(), DateUtils.MINUTE_IN_MILLIS).toString()
}

@Composable
private fun AppCard(s: AppSummary, who: Who, spaceName: String, showSpace: Boolean, onClick: () -> Unit) {
    val c = MaterialTheme.colorScheme
    val context = LocalContext.current
    Column(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(24.dp)).background(c.surfaceContainerLow).clickable(onClick = onClick)
            .padding(14.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            AppAvatar(s.pkg, who, 48.dp)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(who.label, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                PkgLine(s.pkg)
            }
            Spacer(Modifier.width(8.dp))
            HealthBadge(s.health)
        }
        Spacer(Modifier.height(10.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (showSpace) {
                Text(spaceName, style = MaterialTheme.typography.labelMedium, color = c.onSecondaryContainer,
                    modifier = Modifier.clip(CircleShape).background(c.secondaryContainer).padding(horizontal = 8.dp, vertical = 2.dp))
                Spacer(Modifier.width(8.dp))
            }
            Text(
                if (s.lastLaunch > 0) stringResource(R.string.rp_last_launch, relative(s.lastLaunch)) else stringResource(R.string.rp_never_launched),
                style = MaterialTheme.typography.bodySmall, color = c.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f),
            )
            Icon(painterResource(R.drawable.ms_chevron_right), null, tint = c.onSurfaceVariant, modifier = Modifier.size(20.dp).mirrorForRtl())
        }
        Text(context.getString(R.string.rp_counts, s.crashes, s.hangs, s.events), style = MaterialTheme.typography.labelSmall, color = c.outline,
            modifier = Modifier.padding(top = 2.dp))
        if (s.problem != null) {
            Spacer(Modifier.height(8.dp))
            Text(
                s.problem, style = MaterialTheme.typography.bodySmall.copy(textDirection = TextDirection.Ltr),
                color = c.onErrorContainer, maxLines = 2, overflow = TextOverflow.Ellipsis,
                modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(c.errorContainer.copy(alpha = 0.45f)).padding(horizontal = 10.dp, vertical = 6.dp),
            )
        }
    }
}

@Composable
private fun Modifier.mirrorForRtl(): Modifier =
    if (androidx.compose.ui.platform.LocalLayoutDirection.current == androidx.compose.ui.unit.LayoutDirection.Rtl) this.rotate(180f) else this

@Composable
private fun SelectedAppHeader(pkg: String, who: Who, s: AppSummary?, onClear: () -> Unit) {
    val c = MaterialTheme.colorScheme
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(24.dp)).background(c.primaryContainer.copy(alpha = 0.55f)).padding(start = 14.dp, end = 4.dp, top = 10.dp, bottom = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        AppAvatar(pkg, who, 40.dp)
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(who.label, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold, color = c.onPrimaryContainer, maxLines = 2, overflow = TextOverflow.Ellipsis)
            PkgLine(pkg)
        }
        if (s != null) HealthBadge(s.health)
        IconButton(onClick = onClear) { Icon(painterResource(R.drawable.ms_close), stringResource(R.string.rp_back_all), tint = c.onPrimaryContainer) }
    }
}

@Composable
private fun AppPicker(pkg: String?, pkgs: List<String>, whoOf: (String?) -> Who, onPick: (String?) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box {
        val lead: (@Composable () -> Unit)? = if (pkg != null) { { AppAvatar(pkg, whoOf(pkg), 20.dp) } } else null
        FilterChip(
            selected = pkg != null, onClick = { open = true },
            leadingIcon = lead,
            label = { Text(pkg?.let { whoOf(it).label } ?: stringResource(R.string.logs_all_apps), maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.widthIn(max = 160.dp)) },
            trailingIcon = { Icon(painterResource(R.drawable.ms_arrow_down), null, Modifier.size(18.dp)) },
        )
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            DropdownMenuItem(text = { Text(stringResource(R.string.logs_all_apps)) }, onClick = { open = false; onPick(null) },
                leadingIcon = { Icon(painterResource(R.drawable.ms_apps), null, Modifier.size(24.dp)) })
            pkgs.sortedBy { whoOf(it).label.lowercase() }.forEach { p ->
                val w = whoOf(p)
                DropdownMenuItem(
                    leadingIcon = { AppAvatar(p, w, 28.dp) },
                    text = {
                        Column {
                            Text(w.label, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            if (w.label != p) PkgLine(p)
                        }
                    },
                    onClick = { open = false; onPick(p) },
                )
            }
        }
    }
}

@Composable
private fun <T> Picker(label: String, selected: Boolean, options: List<Pair<T, String>>, onPick: (T) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box {
        FilterChip(
            selected = selected, onClick = { open = true },
            label = { Text(label, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.widthIn(max = 140.dp)) },
            trailingIcon = { Icon(painterResource(R.drawable.ms_arrow_down), null, Modifier.size(18.dp)) },
        )
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            options.forEach { (v, l) -> DropdownMenuItem(text = { Text(l, maxLines = 1, overflow = TextOverflow.Ellipsis) }, onClick = { open = false; onPick(v) }) }
        }
    }
}

@Composable
private fun SectionLabel(text: String) {
    Text(text, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.primary,
        modifier = Modifier.padding(top = 10.dp, bottom = 2.dp, start = 4.dp))
}

@Composable
private fun levelColor(l: Char): Color {
    val c = MaterialTheme.colorScheme
    return when (l) { 'E' -> c.error; 'W' -> Color(0xFFE0A100); 'I' -> c.primary; else -> c.outline }
}

@Composable
private fun CrashCard(cr: CrashInfo, who: Who, spaceName: String, onClick: () -> Unit) {
    val c = MaterialTheme.colorScheme
    val context = LocalContext.current
    Column(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(24.dp)).background(c.errorContainer.copy(alpha = 0.6f)).clickable(onClick = onClick).padding(14.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            AppAvatar(cr.report.pkg, who, 40.dp)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(who.label, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold, color = c.onErrorContainer, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(
                    relative(cr.report.time) + (if (cr.report.userId >= 0) " · $spaceName" else ""),
                    style = MaterialTheme.typography.labelSmall, color = c.onErrorContainer.copy(alpha = 0.8f), maxLines = 1,
                )
            }
            Icon(painterResource(R.drawable.ms_bug_report), null, tint = c.onErrorContainer)
        }
        Spacer(Modifier.height(10.dp))
        Text(exPlain(context, cr.exType) + " · " + cr.exType, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold, color = c.onErrorContainer,
            maxLines = 1, overflow = TextOverflow.Ellipsis)
        if (cr.reason.isNotBlank()) Text(
            cr.reason, style = MaterialTheme.typography.bodySmall.copy(textDirection = TextDirection.Ltr), color = c.onErrorContainer.copy(alpha = 0.85f),
            maxLines = 2, overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun EventCard(e: LogEvent, who: Who, showApp: Boolean) {
    val c = MaterialTheme.colorScheme
    val context = LocalContext.current
    var open by remember(e) { mutableStateOf(false) }
    val turn by animateFloatAsState(if (open) 180f else 0f, spring(stiffness = Spring.StiffnessMediumLow), label = "turn")
    val t = remember(e) { e.millis() }
    Column(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(c.surfaceContainerLow).clickable { open = !open }
            .animateContentSize(spring(stiffness = Spring.StiffnessMediumLow)).padding(horizontal = 14.dp, vertical = 11.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(9.dp).clip(CircleShape).background(levelColor(e.level)))
            Spacer(Modifier.width(10.dp))
            Text(eventTitle(context, e.type), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold, maxLines = 1,
                overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
            Spacer(Modifier.width(8.dp))
            Text(relative(t).ifBlank { e.time.substringAfter(' ').take(8) }, style = MaterialTheme.typography.labelSmall, color = c.onSurfaceVariant, maxLines = 1)
        }
        if (showApp && e.pkg != null) {
            Row(Modifier.padding(top = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                AppAvatar(e.pkg, who, 20.dp)
                Spacer(Modifier.width(6.dp))
                Text(who.label, style = MaterialTheme.typography.labelMedium, color = c.tertiary, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        Text(remember(e) { eventSummary(context, e) }, style = MaterialTheme.typography.bodySmall, color = c.onSurfaceVariant, maxLines = 1,
            overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 4.dp))
        Row(Modifier.padding(top = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(stringResource(R.string.rp_technical), style = MaterialTheme.typography.labelSmall, color = c.primary)
            Icon(painterResource(R.drawable.ms_arrow_down), null, tint = c.primary, modifier = Modifier.size(16.dp).rotate(turn))
        }
        AnimatedVisibility(open, enter = expandVertically() + fadeIn(), exit = shrinkVertically() + fadeOut()) {
            val raw = "${e.time}  ${e.level}  ${e.type}\n${e.process} (pid ${e.pid})  user ${e.userId}  ${e.pkg ?: "-"}\n\n${e.message}"
            Column(Modifier.padding(top = 8.dp)) {
                Box(Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(c.surfaceContainerHighest)) {
                    SelectionContainer {
                        Text(
                            raw.take(6000),
                            style = MaterialTheme.typography.bodySmall.copy(textDirection = TextDirection.Ltr, fontFamily = FontFamily.Monospace, fontSize = 11.sp),
                            modifier = Modifier.horizontalScroll(rememberScrollState()).padding(10.dp),
                        )
                    }
                }
                TextButton(onClick = { copy(context, raw) }, modifier = Modifier.align(Alignment.End)) {
                    Text(stringResource(R.string.rp_copy))
                }
            }
        }
    }
}

private fun copy(context: Context, text: String) {
    val cm = context.getSystemService(android.content.ClipboardManager::class.java)
    cm?.setPrimaryClip(android.content.ClipData.newPlainText("Mi Parallel log", text))
    Toast.makeText(context, R.string.logs_copied, Toast.LENGTH_SHORT).show()
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun TextSheet(title: String, body: String, onDismiss: () -> Unit, onShare: (() -> Unit)?) {
    val c = MaterialTheme.colorScheme
    val context = LocalContext.current
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(Modifier.fillMaxHeight(0.9f).padding(horizontal = 20.dp).navigationBarsPadding()) {
            Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis,
                modifier = Modifier.fillMaxWidth())
            Spacer(Modifier.height(10.dp))
            Box(Modifier.weight(1f).fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(c.surfaceContainerHigh)) {
                SelectionContainer {
                    Text(
                        body,
                        style = MaterialTheme.typography.bodySmall.copy(textDirection = TextDirection.Ltr, fontFamily = FontFamily.Monospace, fontSize = 11.sp),
                        modifier = Modifier.verticalScroll(rememberScrollState()).horizontalScroll(rememberScrollState()).padding(12.dp),
                    )
                }
            }
            Row(Modifier.fillMaxWidth().padding(vertical = 10.dp), horizontalArrangement = Arrangement.End) {
                TextButton(onClick = { copy(context, body) }) { Text(stringResource(R.string.logs_copy)) }
                if (onShare != null) {
                    Spacer(Modifier.width(8.dp))
                    OutlinedButton(onClick = onShare, shape = CircleShape) { Text(stringResource(R.string.logs_share)) }
                }
            }
        }
    }
}
