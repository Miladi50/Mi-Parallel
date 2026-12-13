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
    runCatching { context.startActivity(store.launchIntent(app.packageName, app.userId)) }
        .onFailure { Toast.makeText(context, R.string.space_launch_failed, Toast.LENGTH_LONG).show() }
}

/**
 * Mi Parallel's home: the parallel space. A grid of the apps added to the selected space — tap to open, long-press for
 * options, "+" to add apps — with space chips on top and a progress card while apps are being added.
 */
@OptIn(ExperimentalFoundationApi::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun SpaceScreen(onShowProgress: () -> Unit, onViewLog: (String?) -> Unit, pickApk: Boolean = false, onPickApkConsumed: () -> Unit = {}) {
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
    var launchError by remember { mutableStateOf<SpaceApp?>(null) }
    var addError by remember { mutableStateOf<com.milad.micloner.space.AddJob?>(null) }
    var selected by remember { mutableStateOf(store.selectedSpace) }
    if (spaces.isNotEmpty() && spaces.none { it.id == selected }) selected = spaces.first().id
    val space = spaces.firstOrNull { it.id == selected } ?: SpaceInfo(0, "", 0)
    var showHidden by remember { mutableStateOf(store.showHidden) }
    val apps = allApps?.get(selected).orEmpty().filter { showHidden || !it.hidden }
    val hiddenCount = allApps?.get(selected).orEmpty().count { it.hidden }

    var adding by remember { mutableStateOf(false) }
    var optionsFor by remember { mutableStateOf<SpaceApp?>(null) }
    var spaceSettings by remember { mutableStateOf(false) }
    var newSpace by remember { mutableStateOf(false) }
    var onboarding by remember { mutableStateOf(!store.onboardingDone) }

    LaunchedEffect(Unit) { store.refresh() }
    // When every add finished fine, the rings already showed it on the icons: drop the summary card after a moment.
    LaunchedEffect(jobs) {
        if (jobs.isNotEmpty() && jobs.all { it.stage == com.milad.micloner.space.AddStage.DONE }) {
            kotlinx.coroutines.delay(2500)
            store.queue.clearFinished()
        }
    }
    LaunchedEffect(pickApk) { if (pickApk) { adding = true; onPickApkConsumed() } }

    Box(Modifier.fillMaxSize().background(c.background)) {
        Canvas(Modifier.fillMaxWidth().height(380.dp)) {
            val tint = spaceColor(space.color)
            drawCircle(Brush.radialGradient(listOf(tint.copy(alpha = if (ex.isDark) 0.22f else 0.16f), Color.Transparent), Offset(size.width * 0.85f, 0f), size.width), size.width, Offset(size.width * 0.85f, 0f))
            drawCircle(Brush.radialGradient(listOf(ex.glow.copy(alpha = ex.glow.alpha * 1.8f), Color.Transparent), Offset(0f, size.height * 0.4f), size.width * 0.8f), size.width * 0.8f, Offset(0f, size.height * 0.4f))
        }
        LazyVerticalGrid(
            columns = GridCells.Adaptive(84.dp),
            modifier = Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.statusBars),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 12.dp, bottom = navClearance()),
            verticalArrangement = Arrangement.spacedBy(14.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            item(span = { GridItemSpan(maxLineSpan) }, key = "header") {
                SpaceHeader(space, apps.size, onSettings = { spaceSettings = true })
            }
            item(span = { GridItemSpan(maxLineSpan) }, key = "chips") {
                SpaceChips(spaces, selected, onSelect = { selected = it; store.selectedSpace = it }, onNew = { newSpace = true }, enabled = store.available)
            }
            if (!store.available) {
                item(span = { GridItemSpan(maxLineSpan) }, key = "unavailable") { UnavailableCard(store.unavailableReason) { onViewLog(null) } }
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
                items(apps, key = { it.key }) { app ->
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
                        ring = spaceColor(space.color),
                        ringState = rs,
                        ringProgress = rp,
                        modifier = Modifier.animateItem(),
                        onClick = {
                            if (l != null && l.failed) launchError = app
                            else if (l == null) launchInSpace(context, store, app)
                        },
                        onLongClick = { haptics.performHapticFeedback(HapticFeedbackType.LongPress); optionsFor = app },
                    )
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
    }

    if (adding) AddAppsSheet(store, space, onDismiss = { adding = false }, onStarted = {})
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
        AppOptionsSheet(store, app, spaces, onDismiss = { optionsFor = null }, onViewLog = { optionsFor = null; onViewLog(app.packageName) })
    }
    if (spaceSettings) SpaceSettingsSheet(store, space, onDismiss = { spaceSettings = false })
    if (newSpace) NameDialog(
        title = stringResource(R.string.space_new_title),
        initial = stringResource(R.string.space_default_name, (spaces.maxOfOrNull { it.id } ?: 0) + 2),
        onDismiss = { newSpace = false },
        onOk = { name -> newSpace = false; scope.launch { val id = store.createSpace(name); selected = id; store.selectedSpace = id } },
    )
}

@Composable
private fun SpaceHeader(space: SpaceInfo, count: Int, onSettings: () -> Unit) {
    val c = MaterialTheme.colorScheme
    Row(Modifier.fillMaxWidth().padding(top = 8.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(48.dp).clip(RoundedCornerShape(16.dp)).background(spaceColor(space.color).copy(alpha = 0.16f)), contentAlignment = Alignment.Center) {
            Icon(painterResource(R.drawable.ms_layers), null, tint = spaceColor(space.color), modifier = Modifier.size(26.dp))
        }
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Text(stringResource(R.string.app_name), style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.SemiBold, color = c.onBackground)
            Text(
                "${spaceTitle(space)} · " + androidx.compose.ui.res.pluralStringResource(R.plurals.space_app_count, count, count),
                style = MaterialTheme.typography.bodyMedium, color = c.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
        }
        IconButton(onClick = onSettings) { Icon(painterResource(R.drawable.ms_tune), stringResource(R.string.space_settings), tint = c.onSurfaceVariant) }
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
private fun SpaceTile(app: SpaceApp, ring: Color, ringState: RingState, ringProgress: Float, modifier: Modifier, onClick: () -> Unit, onLongClick: () -> Unit) {
    val c = MaterialTheme.colorScheme
    val enter = remember { Animatable(0.8f) }
    LaunchedEffect(Unit) { enter.animateTo(1f, spring(dampingRatio = 0.55f, stiffness = 420f)) }
    Column(
        modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp))
            .combinedClickable(onClick = onClick, onLongClick = onLongClick)
            .padding(vertical = 8.dp)
            .graphicsLayer { scaleX = enter.value; scaleY = enter.value; alpha = if (app.hidden) 0.5f else 1f },
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        RingedIcon(app.icon, ringState, ringProgress, badge = {
            // space badge: a small ring in the space colour (the "parallel" mark)
            Box(
                Modifier.offset(x = (-2).dp, y = (-2).dp).size(20.dp).clip(CircleShape)
                    .background(c.surface).padding(2.dp).clip(CircleShape).background(ring),
                contentAlignment = Alignment.Center,
            ) {
                Icon(painterResource(if (app.locked) R.drawable.ms_lock else R.drawable.ms_layers), null, tint = Color.White, modifier = Modifier.size(11.dp))
            }
        })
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
