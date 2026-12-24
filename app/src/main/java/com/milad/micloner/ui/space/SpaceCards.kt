package com.milad.micloner.ui.space

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.sp
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.milad.micloner.R
import com.milad.micloner.space.LaunchTracker
import com.milad.micloner.space.SpaceApp
import com.milad.micloner.space.SpaceInfo
import com.milad.micloner.ui.theme.LocalMiExtras

/**
 * 1.11 "Spaces as cards" home layout: every space is one card down the page — its colour, number, name and app count,
 * the apps inside it as a small icon grid (two rows, then "+N" expands the card), its own Add button and a menu.
 * The page scrolls with any number of spaces; a dashed card at the end makes a new one.
 */
@Composable
fun SpaceCard(
    space: SpaceInfo,
    number: Int,
    apps: List<SpaceApp>,
    launching: Map<String, com.milad.micloner.space.LaunchUi>,
    available: Boolean,
    onLaunch: (SpaceApp) -> Unit,
    onOptions: (SpaceApp) -> Unit,
    onAdd: () -> Unit,
    onSettings: () -> Unit,
    onRename: () -> Unit,
    onOpenGrid: () -> Unit,
    modifier: Modifier = Modifier,
    muted: Boolean = false,
    notifCounts: Map<String, Int> = emptyMap(),
    onOpenGmsFolder: () -> Unit = {},
) {
    val c = MaterialTheme.colorScheme
    val ex = LocalMiExtras.current
    val accent = spaceColor(space.color)
    var expanded by rememberSaveable(space.id) { mutableStateOf(false) }
    var menu by remember { mutableStateOf(false) }
    val enter = remember { Animatable(0.94f) }
    LaunchedEffect(Unit) { enter.animateTo(1f, spring(dampingRatio = 0.62f, stiffness = Spring.StiffnessMediumLow)) }

    Surface(
        shape = RoundedCornerShape(28.dp),
        color = c.surfaceContainerLow,
        tonalElevation = 1.dp,
        modifier = modifier.fillMaxWidth().graphicsLayer { scaleX = enter.value; scaleY = enter.value; alpha = (enter.value - 0.9f) * 10f },
    ) {
        Box {
            // soft wash of the space's colour from the top corner, so every card reads as "its" space at a glance
            Canvas(Modifier.matchParentSize()) {
                val r = size.width * 0.9f
                drawCircle(
                    Brush.radialGradient(listOf(accent.copy(alpha = if (ex.isDark) 0.20f else 0.13f), Color.Transparent), Offset(size.width, 0f), r),
                    r, Offset(size.width, 0f),
                )
            }
            Column(Modifier.animateContentSize(tween(260)).padding(start = 16.dp, end = 8.dp, top = 14.dp, bottom = 12.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(
                        Modifier.size(40.dp).clip(RoundedCornerShape(14.dp)).background(accent),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text("$number", color = Color.White, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                    }
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text(spaceTitle(space), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold,
                            color = c.onSurface, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        val countText = pluralStringResource(R.plurals.space_app_count, apps.size, apps.size)
                        Text(
                            if (muted) "$countText · ${stringResource(R.string.nf_space_muted_chip)}" else countText,
                            style = MaterialTheme.typography.bodySmall, color = c.onSurfaceVariant, maxLines = 1,
                        )
                    }
                    if (available) {
                        FilledTonalButton(onClick = onAdd, shape = CircleShape,
                            contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 14.dp, vertical = 6.dp)) {
                            Icon(painterResource(R.drawable.ms_add), null, Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(stringResource(R.string.space_add))
                        }
                    }
                    Box {
                        IconButton(onClick = { menu = true }) {
                            Icon(painterResource(R.drawable.ms_more_vert), stringResource(R.string.cards_menu), tint = c.onSurfaceVariant)
                        }
                        DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                            DropdownMenuItem(
                                text = { Text(stringResource(R.string.cards_open_grid)) },
                                leadingIcon = { Icon(painterResource(R.drawable.ms_apps), null) },
                                onClick = { menu = false; onOpenGrid() },
                            )
                            DropdownMenuItem(
                                text = { Text(stringResource(R.string.space_rename)) },
                                leadingIcon = { Icon(painterResource(R.drawable.ms_edit), null) },
                                onClick = { menu = false; onRename() },
                            )
                            DropdownMenuItem(
                                text = { Text(stringResource(R.string.space_settings)) },
                                leadingIcon = { Icon(painterResource(R.drawable.ms_tune), null) },
                                onClick = { menu = false; onSettings() },
                            )
                        }
                    }
                }
                Spacer(Modifier.height(10.dp))
                if (apps.isEmpty()) {
                    EmptySpaceStrip(accent, enabled = available, onAdd = onAdd)
                } else {
                    val gmsInFolder = remember(apps) { apps.filter { isGooglePackage(it.packageName) && !it.gmsUnfoldered } }
                    val regularApps = remember(apps) { apps.filter { !isGooglePackage(it.packageName) || it.gmsUnfoldered } }
                    val allEntries: List<Any> = remember(regularApps, gmsInFolder) {
                        if (gmsInFolder.isNotEmpty()) regularApps + GmsFolderCell(gmsInFolder) else regularApps
                    }
                    val gmsNotifTotal = gmsInFolder.sumOf { notifCounts[it.key] ?: 0 }
                    BoxWithConstraints(Modifier.fillMaxWidth().padding(end = 8.dp)) {
                        val cols = (maxWidth / 76.dp).toInt().coerceIn(3, 8)
                        val collapsedMax = cols * 2
                        val showAll = expanded || allEntries.size <= collapsedMax
                        val visible = if (showAll) allEntries else allEntries.take(collapsedMax - 1)
                        val rest = allEntries.size - visible.size
                        val cells: List<Any> = visible + (if (rest > 0) listOf(MoreCell(rest)) else emptyList())
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            cells.chunked(cols).forEach { row ->
                                Row(Modifier.fillMaxWidth()) {
                                    row.forEach { cell ->
                                        Box(Modifier.weight(1f), contentAlignment = Alignment.TopCenter) {
                                            when (cell) {
                                                is SpaceApp -> CardAppCell(
                                                    cell,
                                                    cell.ringColor?.let { spaceColor(it) } ?: accent,
                                                    launching[LaunchTracker.key(cell.packageName, cell.userId)],
                                                    notifCount = notifCounts[cell.key] ?: 0,
                                                    onClick = { onLaunch(cell) },
                                                    onLongClick = { onOptions(cell) },
                                                )
                                                is GmsFolderCell -> CardGoogleFolderCell(
                                                    apps = cell.apps,
                                                    accent = accent,
                                                    notifCount = gmsNotifTotal,
                                                    onClick = onOpenGmsFolder,
                                                )
                                                is MoreCell -> MoreAppsCell(cell.count, accent) { expanded = true }
                                            }
                                        }
                                    }
                                    repeat(cols - row.size) { Spacer(Modifier.weight(1f)) }
                                }
                            }
                        }
                    }
                    AnimatedVisibility(expanded && allEntries.size > 0, enter = fadeIn() + expandVertically(), exit = fadeOut() + shrinkVertically()) {
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                            androidx.compose.material3.TextButton(onClick = { expanded = false }) { Text(stringResource(R.string.cards_show_less)) }
                        }
                    }
                }
            }
        }
    }
}

private data class GmsFolderCell(val apps: List<SpaceApp>)

private data class MoreCell(val count: Int)

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun CardAppCell(
    app: SpaceApp,
    accent: Color,
    l: com.milad.micloner.space.LaunchUi?,
    notifCount: Int = 0,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
) {
    val c = MaterialTheme.colorScheme
    val (rs, rp) = when {
        l != null && l.failed -> RingState.FAILED to 1f
        l != null -> RingState.WORKING to l.progress
        else -> RingState.NONE to 0f
    }
    Column(
        Modifier.width(72.dp).clip(RoundedCornerShape(16.dp))
            .combinedClickable(onClick = onClick, onLongClick = onLongClick)
            .padding(vertical = 4.dp)
            .graphicsLayer { alpha = if (app.hidden) 0.5f else 1f },
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        val customBadge = app.badge?.takeIf { it.isNotBlank() }
        Box(contentAlignment = Alignment.Center) {
            RingedIcon(app.icon, rs, rp, box = 52.dp, iconSize = 46.dp, badge = if (app.locked || customBadge != null) ({
                Box(
                    Modifier.height(18.dp).defaultMinSize(minWidth = 18.dp).clip(CircleShape)
                        .background(c.surface).padding(2.dp).clip(CircleShape).background(accent)
                        .padding(horizontal = if (customBadge != null) 3.dp else 0.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    if (customBadge != null) {
                        Text(customBadge, color = Color.White, fontSize = 8.sp, lineHeight = 9.sp, fontWeight = FontWeight.Bold, maxLines = 1)
                    } else {
                        Icon(painterResource(R.drawable.ms_lock), null, tint = Color.White, modifier = Modifier.size(10.dp))
                    }
                }
            }) else null)
            if (notifCount > 0) {
                Box(
                    Modifier.align(Alignment.TopEnd).height(16.dp).defaultMinSize(minWidth = 16.dp).clip(CircleShape)
                        .background(c.surface).padding(1.5.dp).clip(CircleShape).background(c.error)
                        .padding(horizontal = 3.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(if (notifCount > 9) "9+" else "$notifCount", color = c.onError, fontSize = 8.sp, lineHeight = 9.sp, fontWeight = FontWeight.Bold, maxLines = 1)
                }
            }
        }
        Spacer(Modifier.height(4.dp))
        Text(app.title, style = MaterialTheme.typography.labelSmall, color = c.onSurface, maxLines = 1,
            overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center, modifier = Modifier.padding(horizontal = 2.dp))
    }
}

@Composable
private fun MoreAppsCell(count: Int, accent: Color, onClick: () -> Unit) {
    Column(
        Modifier.width(72.dp).clip(RoundedCornerShape(16.dp)).clickable(onClick = onClick).padding(vertical = 4.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(Modifier.size(52.dp), contentAlignment = Alignment.Center) {
            Box(Modifier.size(46.dp).clip(RoundedCornerShape(16.dp)).background(accent.copy(alpha = 0.16f)), contentAlignment = Alignment.Center) {
                Text("+$count", color = accent, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
            }
        }
        Spacer(Modifier.height(4.dp))
        Text(stringResource(R.string.cards_more), style = MaterialTheme.typography.labelSmall, color = accent, maxLines = 1)
    }
}

@Composable
private fun EmptySpaceStrip(accent: Color, enabled: Boolean, onAdd: () -> Unit) {
    val c = MaterialTheme.colorScheme
    Row(
        Modifier.fillMaxWidth().padding(end = 8.dp).clip(RoundedCornerShape(18.dp))
            .background(accent.copy(alpha = 0.07f))
            .clickable(enabled = enabled, onClick = onAdd)
            .padding(horizontal = 14.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(painterResource(R.drawable.ms_layers), null, tint = accent, modifier = Modifier.size(22.dp))
        Spacer(Modifier.width(10.dp))
        Text(stringResource(R.string.cards_empty), style = MaterialTheme.typography.bodyMedium, color = c.onSurfaceVariant)
    }
}

/** The dashed card at the end of the list: "New space". */
@Composable
fun NewSpaceCard(onClick: () -> Unit) {
    val c = MaterialTheme.colorScheme
    val outline = c.outline
    Box(
        Modifier.fillMaxWidth().height(76.dp).clip(RoundedCornerShape(28.dp)).clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Canvas(Modifier.matchParentSize()) {
            val s = 1.5.dp.toPx()
            drawRoundRect(
                color = outline.copy(alpha = 0.7f),
                cornerRadius = androidx.compose.ui.geometry.CornerRadius(28.dp.toPx()),
                style = Stroke(width = s, pathEffect = PathEffect.dashPathEffect(floatArrayOf(14f, 10f))),
                topLeft = Offset(s / 2, s / 2),
                size = androidx.compose.ui.geometry.Size(size.width - s, size.height - s),
            )
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(painterResource(R.drawable.ms_add), null, tint = c.primary, modifier = Modifier.size(22.dp))
            Spacer(Modifier.width(8.dp))
            Text(stringResource(R.string.space_new), color = c.primary, style = MaterialTheme.typography.titleSmall)
        }
    }
}
