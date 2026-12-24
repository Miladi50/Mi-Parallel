package com.milad.micloner.ui.space

import android.content.Context
import android.widget.Toast
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.spring
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularWavyProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.unit.sp
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.milad.micloner.MiParallelApp
import com.milad.micloner.R
import com.milad.micloner.space.SpaceApp
import com.milad.micloner.space.SpaceInfo
import com.milad.micloner.space.SpaceLaunchActivity
import com.milad.micloner.space.SpaceStore
import com.milad.micloner.ui.components.navClearance
import com.milad.micloner.ui.theme.Brand
import com.milad.micloner.ui.theme.LocalMiExtras
import kotlinx.coroutines.launch

/**
 * Colours of the spaces (badge ring on icons, chips). The first six are the originals (lapis, turquoise, saffron,
 * pomegranate, forest, violet); kept at their original indices so existing spaces keep their colour. The rest are a
 * rich Material-tone palette. Indices are persisted, so only append — never reorder or remove.
 */
val SpacePalette = listOf(
    Brand.Lapis,          // 0  lapis
    Brand.Firouzeh,       // 1  turquoise
    Brand.Saffron,        // 2  saffron
    Color(0xFFC2414B),    // 3  pomegranate
    Color(0xFF2E7D4F),    // 4  forest
    Color(0xFF7A4FC2),    // 5  violet
    Color(0xFF1E88E5),    // 6  blue
    Color(0xFF00ACC1),    // 7  cyan
    Color(0xFF00897B),    // 8  teal
    Color(0xFF43A047),    // 9  green
    Color(0xFF7CB342),    // 10 lime
    Color(0xFFC0CA33),    // 11 citron
    Color(0xFFFDD835),    // 12 yellow
    Color(0xFFFB8C00),    // 13 orange
    Color(0xFFF4511E),    // 14 deep orange
    Color(0xFF6D4C41),    // 15 brown
    Color(0xFFE53935),    // 16 red
    Color(0xFFD81B60),    // 17 pink
    Color(0xFFEC407A),    // 18 rose
    Color(0xFF8E24AA),    // 19 purple
    Color(0xFF5E35B1),    // 20 deep purple
    Color(0xFF3949AB),    // 21 indigo
    Color(0xFF546E7A),    // 22 blue grey
    Color(0xFF78909C),    // 23 slate
)

fun spaceColor(i: Int): Color = SpacePalette[((i % SpacePalette.size) + SpacePalette.size) % SpacePalette.size]

@Composable
fun spaceTitle(s: SpaceInfo): String = s.name.ifBlank { stringResource(R.string.space_default_name, s.id + 1) }

/**
 * Opens an app inside its space. 1.3: an unlocked app starts right from the grid with a progress ring on its icon (no
 * full-screen splash); a locked app still goes through [SpaceLaunchActivity], which asks for the fingerprint first.
 */
fun launchInSpace(context: Context, store: SpaceStore, app: SpaceApp) {
    if (!app.locked) {
        store.launches.launch(app.packageName, app.userId)
        return
    }
    runCatching {
        context.startActivity(
            store.launchIntent(app.packageName, app.userId)
                .putExtra(com.milad.micloner.space.SpaceLaunchActivity.EXTRA_APP_PIN_UNLOCKED, true)
        )
    }.onFailure { Toast.makeText(context, R.string.space_launch_failed, Toast.LENGTH_LONG).show() }
}

/**
 * Mi Parallel's home: the parallel space. A grid of the apps added to the selected space — tap to open, long-press for
 * options, "+" to add apps — with space chips on top and a progress card while apps are being added.
 */
@OptIn(ExperimentalFoundationApi::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun SpaceScreen(
    onShowProgress: () -> Unit, onViewLog: (String?) -> Unit, pickApk: Boolean = false, onPickApkConsumed: () -> Unit = {},
    openPerms: Boolean = false, onOpenPermsConsumed: () -> Unit = {},
    openApp: Pair<String, Int>? = null, onOpenAppConsumed: () -> Unit = {},
) {
    val context = LocalContext.current
    val store = (context.applicationContext as MiParallelApp).space ?: return
    val c = MaterialTheme.colorScheme
    val ex = LocalMiExtras.current
    val scope = rememberCoroutineScope()
    val haptics = LocalHapticFeedback.current
    val spaces by store.spaces.collectAsState()
    val allApps by store.apps.collectAsState()
    val busy by store.busy.collectAsState()
    val jobs by store.queue.jobs.collectAsState()
    val launching by store.launches.states.collectAsState()
    val spaceReset by store.spaceReset.collectAsState()
    val homeLayout by store.homeLayout.collectAsState()
    val notifCounts by store.notifCounts.collectAsState()
    val mutedSpaces by store.mutedSpaces.collectAsState()
    val lifecycleOwner = androidx.lifecycle.compose.LocalLifecycleOwner.current
    androidx.compose.runtime.DisposableEffect(lifecycleOwner) {
        val obs = androidx.lifecycle.LifecycleEventObserver { _, event ->
            if (event == androidx.lifecycle.Lifecycle.Event.ON_RESUME) store.refreshNotifCountsAsync()
        }
        lifecycleOwner.lifecycle.addObserver(obs)
        onDispose { lifecycleOwner.lifecycle.removeObserver(obs) }
    }
    val cardsLayout = homeLayout == com.milad.micloner.space.LAYOUT_CARDS
    var renameTarget by remember { mutableStateOf<SpaceInfo?>(null) }
    val snackbar = remember { androidx.compose.material3.SnackbarHostState() }
    var launchError by remember { mutableStateOf<SpaceApp?>(null) }
    var addError by remember { mutableStateOf<com.milad.micloner.space.AddJob?>(null) }
    var selected by remember { mutableStateOf(store.selectedSpace) }
    if (spaces.isNotEmpty() && spaces.none { it.id == selected }) selected = spaces.first().id
    val space = spaces.firstOrNull { it.id == selected } ?: SpaceInfo(0, "", 0)
    var showHidden by remember { mutableStateOf(store.showHidden) }
    val apps = allApps?.get(selected).orEmpty().filter { showHidden || !it.hidden }
    val regularApps = remember(apps) { apps.filter { !isGooglePackage(it.packageName) || it.gmsUnfoldered } }
    val gmsInFolder = remember(apps) { apps.filter { isGooglePackage(it.packageName) && !it.gmsUnfoldered } }
    val hiddenCount = allApps?.get(selected).orEmpty().count { it.hidden }

    var adding by remember { mutableStateOf(false) }
    var optionsFor by remember { mutableStateOf<SpaceApp?>(null) }
    var gmsFolderSpace by remember { mutableStateOf<Int?>(null) }
    var spaceSettings by remember { mutableStateOf(false) }
    var newSpace by remember { mutableStateOf(false) }
    var onboarding by remember { mutableStateOf(!store.onboardingDone) }
    // 1.5: selection mode on the grid — group remove / force stop / clear data.
    var selection by remember { mutableStateOf<Set<String>>(emptySet()) }
    var selecting by remember { mutableStateOf(false) }
    var groupConfirm by remember { mutableStateOf<String?>(null) }
    val selectedApps = regularApps.filter { it.key in selection }
    fun exitSelect() { selecting = false; selection = emptySet() }

    LaunchedEffect(Unit) { store.refresh() }
    // When every add finished fine, the rings already showed it on the icons: drop the summary card after a moment.
    LaunchedEffect(jobs) {
        if (jobs.isNotEmpty() && jobs.all { it.stage == com.milad.micloner.space.AddStage.DONE }) {
            kotlinx.coroutines.delay(2500)
            store.queue.clearFinished()
        }
    }
    LaunchedEffect(pickApk) { if (pickApk) { adding = true; onPickApkConsumed() } }
    // 1.12: "Permission check" row + checklist
    val permItems by com.milad.micloner.ui.perm.rememberPermissionItems()
    val permPending = permItems.count { it.pending }
    var permSheet by remember { mutableStateOf(false) }
    LaunchedEffect(openPerms) { if (openPerms) { permSheet = true; onOpenPermsConsumed() } }
    // 1.12: an app's own "App info" inside the space opens this app's page here (engine SettingsRoute)
    LaunchedEffect(openApp, allApps) {
        val (pkg, user) = openApp ?: return@LaunchedEffect
        val list = allApps ?: return@LaunchedEffect
        val app = list[user]?.firstOrNull { it.packageName == pkg } ?: list.values.flatten().firstOrNull { it.packageName == pkg }
        if (app != null) { selected = app.userId; store.selectedSpace = app.userId; optionsFor = app }
        onOpenAppConsumed()
    }

    Box(Modifier.fillMaxSize().background(c.background)) {
        Canvas(Modifier.fillMaxWidth().height(380.dp)) {
            val tint = spaceColor(space.color)
            drawCircle(Brush.radialGradient(listOf(tint.copy(alpha = if (ex.isDark) 0.22f else 0.16f), Color.Transparent), Offset(size.width * 0.85f, 0f), size.width), size.width, Offset(size.width * 0.85f, 0f))
            drawCircle(Brush.radialGradient(listOf(ex.glow.copy(alpha = ex.glow.alpha * 1.8f), Color.Transparent), Offset(0f, size.height * 0.4f), size.width * 0.8f), size.width * 0.8f, Offset(0f, size.height * 0.4f))
        }
        if (cardsLayout) {
            val totalApps = allApps?.values?.sumOf { list -> list.count { showHidden || !it.hidden } } ?: 0
            androidx.compose.foundation.lazy.LazyColumn(
                modifier = Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.statusBars),
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 12.dp, bottom = navClearance()),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                item(key = "header") {
                    SpaceHeader(
                        space, totalApps,
                        onSettings = { spaceSettings = true },
                        subtitle = androidx.compose.ui.res.pluralStringResource(R.plurals.cards_space_count, spaces.size, spaces.size) + " · " +
                            androidx.compose.ui.res.pluralStringResource(R.plurals.space_app_count, totalApps, totalApps),
                        cards = true,
                        onToggleLayout = { store.setHomeLayout(com.milad.micloner.space.LAYOUT_GRID) },
                    )
                }
                if (!store.available) item(key = "unavailable") { UnavailableCard(store.unavailableReason) { onViewLog(null) } }
                if (permPending > 0 && store.available) item(key = "perm") { com.milad.micloner.ui.perm.PermissionCheckRow(permPending, onClick = { permSheet = true }) }
                if (onboarding && store.available) item(key = "onboarding") {
                    OnboardingCard(onDone = { onboarding = false; store.onboardingDone = true }, onAdd = { adding = true; onboarding = false; store.onboardingDone = true })
                }
                if (jobs.isNotEmpty()) item(key = "queue") { QueueCard(jobs, onClick = onShowProgress) }
                spaces.forEachIndexed { index, s ->
                    item(key = "space_" + s.id) {
                        val list = allApps?.get(s.id).orEmpty().filter { showHidden || !it.hidden }
                        SpaceCard(
                            space = s, number = index + 1, apps = list, launching = launching, available = store.available,
                            muted = s.id in mutedSpaces,
                            notifCounts = notifCounts,
                            onLaunch = { app ->
                                val l = launching[com.milad.micloner.space.LaunchTracker.key(app.packageName, app.userId)]
                                if (l != null && l.failed) launchError = app else if (l == null) launchInSpace(context, store, app)
                            },
                            onOptions = { app -> haptics.performHapticFeedback(HapticFeedbackType.LongPress); optionsFor = app },
                            onAdd = { selected = s.id; store.selectedSpace = s.id; adding = true },
                            onSettings = { selected = s.id; store.selectedSpace = s.id; spaceSettings = true },
                            onRename = { renameTarget = s },
                            onOpenGrid = { selected = s.id; store.selectedSpace = s.id; store.setHomeLayout(com.milad.micloner.space.LAYOUT_GRID) },
                            onOpenGmsFolder = { gmsFolderSpace = s.id },
                            modifier = Modifier.animateItem(),
                        )
                    }
                }
                if (store.available) item(key = "new_space") { NewSpaceCard { newSpace = true } }
                if (hiddenCount > 0 || (allApps?.values?.any { l -> l.any { it.hidden } } == true)) item(key = "hidden") {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Center) {
                        TextButton(onClick = { showHidden = !showHidden; store.showHidden = showHidden }) {
                            Icon(painterResource(if (showHidden) R.drawable.ms_visibility_off else R.drawable.ms_visibility), null, Modifier.size(18.dp))
                            Spacer(Modifier.width(8.dp))
                            val n = allApps?.values?.sumOf { l -> l.count { it.hidden } } ?: 0
                            Text(stringResource(if (showHidden) R.string.space_hide_hidden else R.string.space_show_hidden, n))
                        }
                    }
                }
            }
        } else
        LazyVerticalGrid(
            columns = GridCells.Adaptive(84.dp),
            modifier = Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.statusBars),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 12.dp, bottom = navClearance()),
            verticalArrangement = Arrangement.spacedBy(14.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            item(span = { GridItemSpan(maxLineSpan) }, key = "header") {
                SpaceHeader(
                    space, apps.size,
                    onSettings = { spaceSettings = true },
                    selecting = selecting,
                    onToggleSelect = { if (selecting) exitSelect() else selecting = true },
                    canSelect = regularApps.isNotEmpty(),
                    onToggleLayout = { exitSelect(); store.setHomeLayout(com.milad.micloner.space.LAYOUT_CARDS) },
                )
            }
            item(span = { GridItemSpan(maxLineSpan) }, key = "chips") {
                SpaceChips(spaces, selected, onSelect = { selected = it; store.selectedSpace = it }, onNew = { newSpace = true }, enabled = store.available)
            }
            if (!store.available) {
                item(span = { GridItemSpan(maxLineSpan) }, key = "unavailable") { UnavailableCard(store.unavailableReason) { onViewLog(null) } }
            }
            if (permPending > 0 && store.available && !selecting) {
                item(span = { GridItemSpan(maxLineSpan) }, key = "perm") { com.milad.micloner.ui.perm.PermissionCheckRow(permPending, onClick = { permSheet = true }) }
            }
            if (onboarding && store.available) {
                item(span = { GridItemSpan(maxLineSpan) }, key = "onboarding") {
                    OnboardingCard(onDone = { onboarding = false; store.onboardingDone = true }, onAdd = { adding = true; onboarding = false; store.onboardingDone = true })
                }
            }
            if (busy != null) {
                item(span = { GridItemSpan(maxLineSpan) }, key = "busy") {
                    Row(
                        Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(c.secondaryContainer).padding(horizontal = 16.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        CircularWavyProgressIndicator(modifier = Modifier.size(28.dp))
                        Spacer(Modifier.width(12.dp))
                        Text(stringResource(R.string.space_adding, "\u2068${busy}\u2069"), color = c.onSecondaryContainer, style = MaterialTheme.typography.bodyMedium, maxLines = 2)
                    }
                }
            }
            if (jobs.isNotEmpty()) {
                item(span = { GridItemSpan(maxLineSpan) }, key = "queue") { QueueCard(jobs, onClick = onShowProgress) }
            }
            if (store.available) {
                val pkgsHere = apps.map { it.packageName }.toSet()
                items(regularApps, key = { it.key }) { app ->
                    val lk = com.milad.micloner.space.LaunchTracker.key(app.packageName, app.userId)
                    val l = launching[lk]
                    val job = jobs.lastOrNull { it.userId == app.userId && it.packageName == app.packageName }
                    val (rs, rp) = when {
                        l != null && l.failed -> RingState.FAILED to 1f
                        l != null -> RingState.WORKING to l.progress
                        job != null && job.stage == com.milad.micloner.space.AddStage.DONE &&
                            System.currentTimeMillis() - job.finishedAt < 2500 -> RingState.SUCCESS to 1f
                        job != null && !job.stage.finished -> RingState.WORKING to job.stage.progress
                        else -> RingState.NONE to 0f
                    }
                    SpaceTile(
                        app = app,
                        ring = spaceColor(app.ringColor ?: space.color),
                        ringState = rs,
                        ringProgress = rp,
                        modifier = Modifier.animateItem(),
                        selectable = selecting,
                        selected = app.key in selection,
                        notifCount = notifCounts[app.key] ?: 0,
                        onClick = {
                            if (selecting) {
                                selection = if (app.key in selection) selection - app.key else selection + app.key
                            } else if (l != null && l.failed) launchError = app
                            else if (l == null) launchInSpace(context, store, app)
                        },
                        onLongClick = {
                            haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                            // long-press is the usual way into selection mode; it still opens the options
                            // sheet when nothing is selected yet, which is what it has always done.
                            if (selecting) selection = selection + app.key else optionsFor = app
                        },
                    )
                }
                if (gmsInFolder.isNotEmpty()) {
                    item(key = "gms_folder_$selected") {
                        GoogleFolderTile(
                            apps = gmsInFolder,
                            accent = spaceColor(space.color),
                            notifCount = gmsInFolder.sumOf { notifCounts[it.key] ?: 0 },
                            selecting = selecting,
                            modifier = Modifier.animateItem(),
                            onClick = { gmsFolderSpace = selected },
                        )
                    }
                }
                // apps still being added (or that failed) get a tile of their own with the ring around the icon
                val pending = jobs.filter { it.userId == selected && it.stage != com.milad.micloner.space.AddStage.DONE && it.packageName !in pkgsHere }
                items(pending, key = { "job_" + it.id }) { j ->
                    JobTile(j, modifier = Modifier.animateItem(), onClick = { if (j.stage == com.milad.micloner.space.AddStage.FAILED) addError = j else onShowProgress() })
                }
                item(key = "add") { AddTile(onClick = { adding = true }) }
                if (apps.isEmpty() && busy == null && jobs.isEmpty()) {
                    item(span = { GridItemSpan(maxLineSpan) }, key = "empty") {
                        com.milad.micloner.ui.components.EmptyHint(
                            R.drawable.ms_layers, stringResource(R.string.space_empty),
                            actionLabel = stringResource(R.string.space_add_apps), onAction = { adding = true },
                        )
                    }
                }
                if (hiddenCount > 0) {
                    item(span = { GridItemSpan(maxLineSpan) }, key = "hidden") {
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Center) {
                            TextButton(onClick = { showHidden = !showHidden; store.showHidden = showHidden }) {
                                Icon(painterResource(if (showHidden) R.drawable.ms_visibility_off else R.drawable.ms_visibility), null, Modifier.size(18.dp))
                                Spacer(Modifier.width(8.dp))
                                Text(stringResource(if (showHidden) R.string.space_hide_hidden else R.string.space_show_hidden, hiddenCount))
                            }
                        }
                    }
                }
            }
        }
        androidx.compose.material3.SnackbarHost(snackbar, Modifier.align(Alignment.BottomCenter).padding(bottom = navClearance() + 8.dp))
        // 1.5: the selection bar floats over the grid while selection mode is on.
        androidx.compose.animation.AnimatedVisibility(
            visible = selecting,
            modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = navClearance()),
            enter = androidx.compose.animation.fadeIn() + androidx.compose.animation.slideInVertically { it },
            exit = androidx.compose.animation.fadeOut() + androidx.compose.animation.slideOutVertically { it },
        ) {
            SelectionBar(
                count = selection.size,
                onAll = { selection = regularApps.map { it.key }.toSet() },
                onNone = { selection = emptySet() },
                onStop = {
                    val targets = selectedApps
                    exitSelect()
                    store.launchDetached {
                        val n = store.stopAll(targets)
                        Toast.makeText(context.applicationContext, context.getString(R.string.space_group_stopped, n), Toast.LENGTH_SHORT).show()
                    }
                },
                onClear = { groupConfirm = "clear" },
                onRemove = { groupConfirm = "remove" },
                onClose = { exitSelect() },
            )
        }
    }

    if (adding) AddAppsSheet(store, space, onDismiss = { adding = false }, onStarted = {})
    if (permSheet) com.milad.micloner.ui.perm.PermissionCheckSheet(onDismiss = { permSheet = false })
    groupConfirm?.let { what ->
        val n = selection.size
        val targets = selectedApps
        androidx.compose.material3.AlertDialog(
            onDismissRequest = { groupConfirm = null },
            icon = { Icon(painterResource(if (what == "remove") R.drawable.ms_delete else R.drawable.ms_cleaning_services), null, tint = c.error) },
            title = { Text(stringResource(if (what == "remove") R.string.space_group_remove_title else R.string.space_group_clear_title, n)) },
            text = { Text(stringResource(if (what == "remove") R.string.space_group_remove_body else R.string.space_group_clear_body)) },
            confirmButton = {
                TextButton(onClick = {
                    groupConfirm = null
                    exitSelect()
                    store.launchDetached {
                        if (what == "remove") {
                            store.removeAll(targets)
                        } else {
                            val done = store.clearAll(targets)
                            Toast.makeText(context.applicationContext, context.getString(R.string.space_group_cleared, done), Toast.LENGTH_SHORT).show()
                        }
                    }
                }) { Text(stringResource(if (what == "remove") R.string.space_group_remove else R.string.space_group_clear), color = c.error) }
            },
            dismissButton = { TextButton(onClick = { groupConfirm = null }) { Text(stringResource(R.string.cancel)) } },
        )
    }
    launchError?.let { app ->
        val l = launching[com.milad.micloner.space.LaunchTracker.key(app.packageName, app.userId)]
        androidx.compose.material3.AlertDialog(
            onDismissRequest = { launchError = null; store.launches.dismiss(app.packageName, app.userId) },
            icon = { Icon(painterResource(R.drawable.ms_warning), null, tint = c.error) },
            title = { Text(stringResource(R.string.launch_failed_title)) },
            text = { Text("${app.title}\n\n" + (l?.error ?: stringResource(R.string.space_launch_failed)), maxLines = 8, overflow = TextOverflow.Ellipsis) },
            confirmButton = {
                TextButton(onClick = { launchError = null; store.launches.dismiss(app.packageName, app.userId); onViewLog(app.packageName) }) { Text(stringResource(R.string.logs_view)) }
            },
            dismissButton = {
                Row {
                    TextButton(onClick = { launchError = null; store.launches.dismiss(app.packageName, app.userId) }) { Text(stringResource(R.string.launch_close)) }
                    TextButton(onClick = { launchError = null; store.launches.dismiss(app.packageName, app.userId); launchInSpace(context, store, app) }) { Text(stringResource(R.string.launch_retry)) }
                }
            },
        )
    }
    addError?.let { j ->
        androidx.compose.material3.AlertDialog(
            onDismissRequest = { addError = null },
            icon = { Icon(painterResource(R.drawable.ms_warning), null, tint = c.error) },
            title = { Text(stringResource(R.string.add_failed_title, "\u2068${j.label}\u2069")) },
            text = { Text(stringResource(R.string.add_failed_body) + (j.error?.let { "\n\n$it" } ?: ""), maxLines = 8, overflow = TextOverflow.Ellipsis) },
            confirmButton = {
                TextButton(onClick = { addError = null; onViewLog(j.packageName) }) { Text(stringResource(R.string.logs_view)) }
            },
            dismissButton = {
                Row {
                    TextButton(onClick = { addError = null; store.queue.remove(j) }) { Text(stringResource(R.string.add_remove_tile)) }
                    if (j.apk == null || j.apk.isFile) TextButton(onClick = { addError = null; store.queue.retry(j) }) { Text(stringResource(R.string.launch_retry)) }
                }
            },
        )
    }
    optionsFor?.let { app ->
        AppOptionsSheet(
            store, app, spaces,
            onDismiss = { optionsFor = null },
            onViewLog = { optionsFor = null; onViewLog(app.packageName) },
            onSelectMode = { optionsFor = null; selecting = true; selection = setOf(app.key) },
            allowSelectMode = !isGooglePackage(app.packageName) || app.gmsUnfoldered,
        )
    }
    gmsFolderSpace?.let { folderUserId ->
        val folderApps = allApps?.get(folderUserId).orEmpty()
            .filter { (showHidden || !it.hidden) && isGooglePackage(it.packageName) && !it.gmsUnfoldered }
        LaunchedEffect(folderUserId, folderApps.isEmpty()) {
            if (folderApps.isEmpty()) gmsFolderSpace = null
        }
        if (folderApps.isNotEmpty()) {
            GoogleFolderSheet(
                apps = folderApps,
                onDismiss = { gmsFolderSpace = null },
                onLaunch = { app ->
                    gmsFolderSpace = null
                    val l = launching[com.milad.micloner.space.LaunchTracker.key(app.packageName, app.userId)]
                    if (l != null && l.failed) launchError = app else if (l == null) launchInSpace(context, store, app)
                },
                onOptions = { app ->
                    haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                    gmsFolderSpace = null
                    optionsFor = app
                },
                onEject = { app ->
                    store.launchDetached { store.setGmsUnfoldered(app, true) }
                    Toast.makeText(context, context.getString(R.string.gms_folder_ejected, app.title), Toast.LENGTH_SHORT).show()
                },
            )
        }
    }
    if (spaceSettings) SpaceSettingsSheet(store, space, onDismiss = { spaceSettings = false })
    // 1.10: "Reset space to factory" progress, then a snackbar with the result
    spaceReset?.let { r ->
        val name = spaces.firstOrNull { it.id == r.userId }?.let { spaceTitle(it) } ?: stringResource(R.string.space_default_name, r.userId + 1)
        if (!r.finished) {
            androidx.compose.material3.AlertDialog(
                onDismissRequest = {},
                properties = androidx.compose.ui.window.DialogProperties(dismissOnBackPress = false, dismissOnClickOutside = false),
                icon = { Icon(painterResource(R.drawable.ms_restart_alt), null, tint = c.error) },
                title = { Text(stringResource(R.string.space_reset_space_progress_title, name)) },
                text = {
                    Column {
                        androidx.compose.material3.LinearProgressIndicator(
                            progress = { if (r.total > 0) r.done.toFloat() / r.total else 0f },
                            modifier = Modifier.fillMaxWidth(),
                        )
                        Spacer(Modifier.height(12.dp))
                        Text(stringResource(R.string.space_reset_space_progress, (r.done + 1).coerceAtMost(r.total), r.total, r.current ?: ""),
                            maxLines = 2, overflow = TextOverflow.Ellipsis)
                    }
                },
                confirmButton = {},
            )
        } else {
            val msg = if (r.failed == 0) stringResource(R.string.space_reset_space_done, name, r.reset, r.accounts)
                else stringResource(R.string.space_reset_space_partial, r.reset, r.total, r.failed)
            LaunchedEffect(r) {
                snackbar.showSnackbar(msg, withDismissAction = true)
                store.dismissSpaceReset()
            }
        }
    }
    renameTarget?.let { t ->
        NameDialog(
            title = stringResource(R.string.space_rename),
            initial = spaceTitle(t),
            onDismiss = { renameTarget = null },
            onOk = { name -> renameTarget = null; store.launchDetached { store.renameSpace(t.id, name) } },
        )
    }
    if (newSpace) NameDialog(
        title = stringResource(R.string.space_new_title),
        initial = stringResource(R.string.space_default_name, (spaces.maxOfOrNull { it.id } ?: 0) + 2),
        onDismiss = { newSpace = false },
        onOk = { name ->
            newSpace = false
            store.launchDetached {
                val id = store.createSpace(name)
                if (id >= 0) { selected = id; store.selectedSpace = id }
                else Toast.makeText(context.applicationContext, R.string.space_unavailable_short, Toast.LENGTH_SHORT).show()
            }
        },
    )
}

@Composable
private fun SpaceHeader(
    space: SpaceInfo,
    count: Int,
    onSettings: () -> Unit,
    selecting: Boolean = false,
    canSelect: Boolean = false,
    onToggleSelect: () -> Unit = {},
    subtitle: String? = null,
    cards: Boolean = false,
    onToggleLayout: (() -> Unit)? = null,
) {
    val c = MaterialTheme.colorScheme
    Row(Modifier.fillMaxWidth().padding(top = 8.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(48.dp).clip(RoundedCornerShape(16.dp)).background(spaceColor(space.color).copy(alpha = 0.16f)), contentAlignment = Alignment.Center) {
            Icon(painterResource(R.drawable.ms_layers), null, tint = spaceColor(space.color), modifier = Modifier.size(26.dp))
        }
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Text(stringResource(R.string.app_name), style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.SemiBold, color = c.onBackground)
            Text(
                subtitle ?: ("${spaceTitle(space)} · " + androidx.compose.ui.res.pluralStringResource(R.plurals.space_app_count, count, count)),
                style = MaterialTheme.typography.bodyMedium, color = c.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
        }
        if (canSelect) {
            IconButton(onClick = onToggleSelect) {
                Icon(
                    painterResource(if (selecting) R.drawable.ms_close else R.drawable.ms_checklist),
                    stringResource(R.string.space_select),
                    tint = if (selecting) c.primary else c.onSurfaceVariant,
                )
            }
        }
        if (onToggleLayout != null) {
            IconButton(onClick = onToggleLayout) {
                Icon(
                    painterResource(if (cards) R.drawable.ms_apps else R.drawable.ms_view_agenda),
                    stringResource(if (cards) R.string.layout_grid else R.string.layout_cards),
                    tint = c.onSurfaceVariant,
                )
            }
        }
        if (!cards) IconButton(onClick = onSettings) { Icon(painterResource(R.drawable.ms_tune), stringResource(R.string.space_settings), tint = c.onSurfaceVariant) }
    }
}

@Composable
private fun SpaceChips(spaces: List<SpaceInfo>, selected: Int, onSelect: (Int) -> Unit, onNew: () -> Unit, enabled: Boolean) {
    val c = MaterialTheme.colorScheme
    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp), contentPadding = PaddingValues(vertical = 2.dp)) {
        items(spaces, key = { it.id }) { s ->
            val sel = s.id == selected
            val col = spaceColor(s.color)
            Row(
                Modifier.clip(CircleShape)
                    .background(if (sel) col else c.surfaceContainerHigh)
                    .clickable { onSelect(s.id) }
                    .animateContentSize()
                    .padding(horizontal = 14.dp, vertical = 9.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(Modifier.size(10.dp).clip(CircleShape).background(if (sel) Color.White else col))
                Spacer(Modifier.width(8.dp))
                Text(spaceTitle(s), color = if (sel) Color.White else c.onSurface, style = MaterialTheme.typography.labelLarge, maxLines = 1)
            }
        }
        if (enabled) item(key = "new") {
            Row(
                Modifier.clip(CircleShape).border(1.dp, c.outlineVariant, CircleShape).clickable(onClick = onNew).padding(horizontal = 12.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(painterResource(R.drawable.ms_add), null, Modifier.size(18.dp), tint = c.primary)
                Spacer(Modifier.width(6.dp))
                Text(stringResource(R.string.space_new), color = c.primary, style = MaterialTheme.typography.labelLarge)
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun SpaceTile(
    app: SpaceApp,
    ring: Color,
    ringState: RingState,
    ringProgress: Float,
    modifier: Modifier,
    selectable: Boolean = false,
    selected: Boolean = false,
    notifCount: Int = 0,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
) {
    val c = MaterialTheme.colorScheme
    val enter = remember { Animatable(0.8f) }
    LaunchedEffect(Unit) { enter.animateTo(1f, spring(dampingRatio = 0.55f, stiffness = 420f)) }
    Column(
        modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp))
            .combinedClickable(onClick = onClick, onLongClick = onLongClick)
            .padding(vertical = 8.dp)
            .graphicsLayer {
                val s = enter.value * (if (selectable && selected) 0.92f else 1f)
                scaleX = s; scaleY = s
                alpha = when {
                    app.hidden -> 0.5f
                    selectable && !selected -> 0.65f
                    else -> 1f
                }
            },
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        val customBadge = app.badge?.takeIf { it.isNotBlank() }
        Box(contentAlignment = Alignment.Center) {
            RingedIcon(app.icon, ringState, ringProgress, badge = {
                // in selection mode the badge becomes the tick, so the icon never grows a second marker
                Box(
                    Modifier.offset(x = (-2).dp, y = (-2).dp)
                        .height(20.dp)
                        .defaultMinSize(minWidth = 20.dp)
                        .clip(CircleShape)
                        .background(c.surface).padding(2.dp).clip(CircleShape)
                        .background(if (selectable && selected) c.primary else if (selectable) c.surfaceVariant else ring)
                        .padding(horizontal = if (customBadge != null && !selectable) 4.dp else 0.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    when {
                        selectable && selected -> Icon(painterResource(R.drawable.ms_check), null, tint = Color.White, modifier = Modifier.size(11.dp))
                        selectable -> Icon(painterResource(R.drawable.ms_checklist), null, tint = c.onSurfaceVariant, modifier = Modifier.size(11.dp))
                        customBadge != null -> Text(customBadge, color = Color.White, fontSize = 9.sp, lineHeight = 10.sp, fontWeight = FontWeight.Bold, maxLines = 1)
                        app.locked -> Icon(painterResource(R.drawable.ms_lock), null, tint = Color.White, modifier = Modifier.size(11.dp))
                        else -> Icon(painterResource(R.drawable.ms_layers), null, tint = Color.White, modifier = Modifier.size(11.dp))
                    }
                }
            })
            if (notifCount > 0 && !selectable) {
                Box(
                    Modifier.align(Alignment.TopEnd).offset(x = (-2).dp, y = 2.dp)
                        .height(18.dp)
                        .defaultMinSize(minWidth = 18.dp)
                        .clip(CircleShape)
                        .background(c.surface).padding(1.5.dp).clip(CircleShape).background(c.error)
                        .padding(horizontal = 3.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(if (notifCount > 9) "9+" else "$notifCount", color = c.onError, fontSize = 9.sp, lineHeight = 10.sp, fontWeight = FontWeight.Bold, maxLines = 1)
                }
            }
        }
        Spacer(Modifier.height(6.dp))
        Text(
            app.title, style = MaterialTheme.typography.labelMedium, color = c.onSurface, maxLines = 2, minLines = 2,
            overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center, modifier = Modifier.padding(horizontal = 4.dp),
        )
    }
}

/** An app that is being added (ring shows the add stage) or that could not be added (error ring; tap for details). */
@Composable
private fun JobTile(job: com.milad.micloner.space.AddJob, modifier: Modifier, onClick: () -> Unit) {
    val c = MaterialTheme.colorScheme
    val failed = job.stage == com.milad.micloner.space.AddStage.FAILED
    Column(
        modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).clickable(onClick = onClick).padding(vertical = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        RingedIcon(
            job.icon,
            if (failed) RingState.FAILED else RingState.WORKING,
            if (failed) 1f else if (job.stage == com.milad.micloner.space.AddStage.WAITING) null else job.stage.progress,
        )
        Spacer(Modifier.height(6.dp))
        Text(
            if (failed) stringResource(R.string.add_failed_short) else job.label,
            style = MaterialTheme.typography.labelMedium, color = if (failed) c.error else c.onSurfaceVariant, maxLines = 2, minLines = 2,
            overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center, modifier = Modifier.padding(horizontal = 4.dp),
        )
    }
}

@Composable
private fun AddTile(onClick: () -> Unit) {
    val c = MaterialTheme.colorScheme
    Column(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).clickable(onClick = onClick).padding(vertical = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(Modifier.size(64.dp), contentAlignment = Alignment.Center) {
            Box(
                Modifier.size(56.dp).clip(RoundedCornerShape(16.dp)).background(c.primaryContainer),
                contentAlignment = Alignment.Center,
            ) { Icon(painterResource(R.drawable.ms_add), stringResource(R.string.space_add_apps), tint = c.onPrimaryContainer, modifier = Modifier.size(28.dp)) }
        }
        Spacer(Modifier.height(6.dp))
        Text(stringResource(R.string.space_add), style = MaterialTheme.typography.labelMedium, color = c.primary, maxLines = 2, minLines = 2, textAlign = TextAlign.Center)
    }
}

@Composable
private fun OnboardingCard(onDone: () -> Unit, onAdd: () -> Unit) {
    val c = MaterialTheme.colorScheme
    Surface(shape = RoundedCornerShape(28.dp), color = c.surfaceContainerLow, modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(20.dp)) {
            Text(stringResource(R.string.space_onb_title), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold)
            Spacer(Modifier.height(4.dp))
            Text(stringResource(R.string.space_onb_body), style = MaterialTheme.typography.bodyMedium, color = c.onSurfaceVariant)
            Spacer(Modifier.height(14.dp))
            Step(1, R.drawable.ms_add, R.string.space_onb_s1)
            Step(2, R.drawable.ms_touch_app, R.string.space_onb_s2)
            Step(3, R.drawable.ms_shield_lock, R.string.space_onb_s3)
            Spacer(Modifier.height(12.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End, verticalAlignment = Alignment.CenterVertically) {
                TextButton(onClick = onDone) { Text(stringResource(R.string.space_onb_later)) }
                Spacer(Modifier.width(8.dp))
                FilledTonalButton(onClick = onAdd, shape = CircleShape) { Text(stringResource(R.string.space_add_apps)) }
            }
        }
    }
}

@Composable
private fun Step(n: Int, icon: Int, text: Int) {
    val c = MaterialTheme.colorScheme
    Row(Modifier.fillMaxWidth().padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(36.dp).clip(CircleShape).background(spaceColor(n - 1).copy(alpha = 0.16f)), contentAlignment = Alignment.Center) {
            Icon(painterResource(icon), null, tint = spaceColor(n - 1), modifier = Modifier.size(20.dp))
        }
        Spacer(Modifier.width(12.dp))
        Text(stringResource(text), style = MaterialTheme.typography.bodyMedium, color = c.onSurface)
    }
}

@Composable
private fun UnavailableCard(reason: String?, onViewLog: () -> Unit) {
    val c = MaterialTheme.colorScheme
    Surface(shape = RoundedCornerShape(24.dp), color = c.errorContainer.copy(alpha = 0.6f), modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(18.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(painterResource(R.drawable.ms_warning), null, tint = c.onErrorContainer)
                Spacer(Modifier.width(10.dp))
                Text(stringResource(R.string.space_unavailable_title), style = MaterialTheme.typography.titleMedium, color = c.onErrorContainer)
            }
            Spacer(Modifier.height(6.dp))
            Text(
                stringResource(when (reason) {
                    "android_old" -> R.string.space_unavailable_android
                    "abi" -> R.string.space_unavailable_abi
                    else -> R.string.space_unavailable_failed
                }),
                style = MaterialTheme.typography.bodyMedium, color = c.onErrorContainer,
            )
            Spacer(Modifier.height(10.dp))
            FilledTonalButton(onClick = onViewLog, shape = CircleShape) { Text(stringResource(R.string.logs_view)) }
        }
    }
}

/** Apps being added: stacked icons, "Adding 2 of 5" / "3 added · 1 failed"; tap for the per-app progress sheet. */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun QueueCard(jobs: List<com.milad.micloner.space.AddJob>, onClick: () -> Unit) {
    val c = MaterialTheme.colorScheme
    val done = jobs.count { it.stage == com.milad.micloner.space.AddStage.DONE }
    val failed = jobs.count { it.stage == com.milad.micloner.space.AddStage.FAILED }
    val active = jobs.firstOrNull { !it.stage.finished }
    val overall = jobs.sumOf { it.stage.progress.toDouble() }.toFloat() / jobs.size.coerceAtLeast(1)
    Surface(shape = RoundedCornerShape(24.dp), color = if (active == null && failed > 0) c.errorContainer.copy(alpha = 0.7f) else c.secondaryContainer, modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.clickable(onClick = onClick).padding(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.width((40 + 14 * (jobs.size.coerceAtMost(3) - 1)).dp).height(40.dp)) {
                    jobs.take(3).forEachIndexed { i, j ->
                        val b = j.icon
                        Box(Modifier.offset(x = (14 * i).dp).size(40.dp).clip(RoundedCornerShape(12.dp)).background(c.surface).padding(2.dp)) {
                            if (b != null) Image(b.asImageBitmap(), null, Modifier.fillMaxSize().clip(RoundedCornerShape(10.dp)))
                        }
                    }
                }
                Spacer(Modifier.width(14.dp))
                Column(Modifier.weight(1f)) {
                    Text(
                        if (active != null) stringResource(R.string.queue_adding, "\u2068${active.label}\u2069") else stringResource(R.string.queue_finished),
                        style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        stringResource(R.string.queue_summary, done, jobs.size) + if (failed > 0) " · " + stringResource(R.string.queue_failed_n, failed) else "",
                        style = MaterialTheme.typography.bodySmall, color = c.onSurfaceVariant,
                    )
                }
                Icon(painterResource(R.drawable.ms_chevron_right), null, tint = c.onSurfaceVariant)
            }
            if (active != null) {
                Spacer(Modifier.height(12.dp))
                androidx.compose.material3.LinearWavyProgressIndicator(progress = { overall }, modifier = Modifier.fillMaxWidth())
            }
        }
    }
}


/** The bar that appears while apps are selected on the grid: how many, and what can be done to all of them. */
@Composable
private fun SelectionBar(
    count: Int,
    onAll: () -> Unit,
    onNone: () -> Unit,
    onStop: () -> Unit,
    onClear: () -> Unit,
    onRemove: () -> Unit,
    onClose: () -> Unit,
) {
    val c = MaterialTheme.colorScheme
    Surface(
        shape = RoundedCornerShape(28.dp),
        color = c.surfaceContainerHigh,
        tonalElevation = 6.dp,
        shadowElevation = 8.dp,
        modifier = Modifier.padding(horizontal = 16.dp),
    ) {
        Column(Modifier.padding(horizontal = 12.dp, vertical = 10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = onClose) { Icon(painterResource(R.drawable.ms_close), stringResource(R.string.cancel), tint = c.onSurfaceVariant) }
                Text(
                    stringResource(R.string.space_select_count, count),
                    style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold, color = c.onSurface,
                    modifier = Modifier.weight(1f).padding(start = 4.dp),
                )
                TextButton(onClick = if (count == 0) onAll else onNone) {
                    Text(stringResource(if (count == 0) R.string.space_select_all else R.string.space_select_clear))
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                BarAction(R.drawable.ms_power_settings_new, R.string.space_group_stop, Modifier.weight(1f), count > 0, onStop)
                BarAction(R.drawable.ms_cleaning_services, R.string.space_group_clear, Modifier.weight(1f), count > 0, onClear)
                BarAction(R.drawable.ms_delete, R.string.space_group_remove, Modifier.weight(1f), count > 0, onRemove, danger = true)
            }
        }
    }
}

@Composable
private fun BarAction(icon: Int, label: Int, modifier: Modifier, enabled: Boolean, onClick: () -> Unit, danger: Boolean = false) {
    val c = MaterialTheme.colorScheme
    val tint = if (!enabled) c.onSurfaceVariant.copy(alpha = 0.4f) else if (danger) c.error else c.onSurface
    Column(
        modifier.clip(RoundedCornerShape(18.dp)).clickable(enabled = enabled, onClick = onClick).padding(vertical = 10.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Icon(painterResource(icon), null, tint = tint, modifier = Modifier.size(22.dp))
        Spacer(Modifier.height(4.dp))
        Text(stringResource(label), style = MaterialTheme.typography.labelMedium, color = tint, maxLines = 1)
    }
}
