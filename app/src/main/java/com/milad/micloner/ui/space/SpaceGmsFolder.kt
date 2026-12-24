package com.milad.micloner.ui.space

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.milad.micloner.R
import com.milad.micloner.space.SpaceApp
import top.niunaijun.blackbox.core.GmsCore

/** True when [pkg] is a Google app or background service managed by [GmsCore]. */
fun isGooglePackage(pkg: String): Boolean =
    runCatching { GmsCore.isGoogleAppOrService(pkg) }.getOrDefault(false)

@Composable
private fun FolderMiniPreview(apps: List<SpaceApp>, size: Dp) {
    val c = MaterialTheme.colorScheme
    val cell = (size - 16.dp) / 2
    val topFour = apps.take(4)
    Box(
        modifier = Modifier
            .size(size)
            .clip(RoundedCornerShape(16.dp))
            .background(c.surfaceContainerHigh)
            .border(1.dp, c.outlineVariant.copy(alpha = 0.45f), RoundedCornerShape(16.dp))
            .padding(6.dp),
        contentAlignment = Alignment.Center,
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            for (r in 0..1) {
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    for (col in 0..1) {
                        val idx = r * 2 + col
                        val item = topFour.getOrNull(idx)
                        if (item != null && item.icon != null) {
                            Image(
                                bitmap = item.icon.asImageBitmap(),
                                contentDescription = null,
                                modifier = Modifier
                                    .size(cell)
                                    .clip(RoundedCornerShape(6.dp)),
                            )
                        } else if (item != null) {
                            Box(
                                Modifier
                                    .size(cell)
                                    .clip(RoundedCornerShape(6.dp))
                                    .background(c.surfaceContainerHighest),
                                contentAlignment = Alignment.Center,
                            ) {
                                Icon(
                                    painterResource(R.drawable.ms_public),
                                    null,
                                    tint = c.onSurfaceVariant,
                                    modifier = Modifier.size(cell * 0.65f),
                                )
                            }
                        } else {
                            Spacer(Modifier.size(cell))
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun GoogleFolderTile(
    apps: List<SpaceApp>,
    accent: Color,
    notifCount: Int,
    selecting: Boolean,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    val c = MaterialTheme.colorScheme
    Column(
        modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(18.dp))
            .combinedClickable(enabled = !selecting, onClick = onClick)
            .padding(vertical = 8.dp)
            .graphicsLayer { alpha = if (selecting) 0.5f else 1f },
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(Modifier.size(64.dp), contentAlignment = Alignment.Center) {
            FolderMiniPreview(apps, size = 56.dp)
            Box(
                Modifier
                    .align(Alignment.BottomEnd)
                    .offset(x = (-2).dp, y = (-2).dp)
                    .height(20.dp)
                    .defaultMinSize(minWidth = 20.dp)
                    .clip(CircleShape)
                    .background(c.surface)
                    .padding(2.dp)
                    .clip(CircleShape)
                    .background(accent)
                    .padding(horizontal = 4.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    "${apps.size}",
                    color = Color.White,
                    fontSize = 9.sp,
                    lineHeight = 10.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                )
            }
            if (notifCount > 0 && !selecting) {
                Box(
                    Modifier
                        .align(Alignment.TopEnd)
                        .offset(x = (-2).dp, y = 2.dp)
                        .height(18.dp)
                        .defaultMinSize(minWidth = 18.dp)
                        .clip(CircleShape)
                        .background(c.surface)
                        .padding(1.5.dp)
                        .clip(CircleShape)
                        .background(c.error)
                        .padding(horizontal = 3.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        if (notifCount > 9) "9+" else "$notifCount",
                        color = c.onError,
                        fontSize = 9.sp,
                        lineHeight = 10.sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                    )
                }
            }
        }
        Spacer(Modifier.height(6.dp))
        Text(
            stringResource(R.string.gms_folder_title),
            style = MaterialTheme.typography.labelMedium,
            color = c.onSurface,
            maxLines = 2,
            minLines = 2,
            overflow = TextOverflow.Ellipsis,
            textAlign = TextAlign.Center,
            modifier = Modifier.padding(horizontal = 4.dp),
        )
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun CardGoogleFolderCell(
    apps: List<SpaceApp>,
    accent: Color,
    notifCount: Int,
    onClick: () -> Unit,
) {
    val c = MaterialTheme.colorScheme
    Column(
        Modifier
            .width(72.dp)
            .clip(RoundedCornerShape(16.dp))
            .combinedClickable(onClick = onClick)
            .padding(vertical = 4.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(Modifier.size(52.dp), contentAlignment = Alignment.Center) {
            FolderMiniPreview(apps, size = 46.dp)
            Box(
                Modifier
                    .align(Alignment.BottomEnd)
                    .height(18.dp)
                    .defaultMinSize(minWidth = 18.dp)
                    .clip(CircleShape)
                    .background(c.surface)
                    .padding(2.dp)
                    .clip(CircleShape)
                    .background(accent)
                    .padding(horizontal = 3.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    "${apps.size}",
                    color = Color.White,
                    fontSize = 8.sp,
                    lineHeight = 9.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                )
            }
            if (notifCount > 0) {
                Box(
                    Modifier
                        .align(Alignment.TopEnd)
                        .height(16.dp)
                        .defaultMinSize(minWidth = 16.dp)
                        .clip(CircleShape)
                        .background(c.surface)
                        .padding(1.5.dp)
                        .clip(CircleShape)
                        .background(c.error)
                        .padding(horizontal = 3.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        if (notifCount > 9) "9+" else "$notifCount",
                        color = c.onError,
                        fontSize = 8.sp,
                        lineHeight = 9.sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                    )
                }
            }
        }
        Spacer(Modifier.height(4.dp))
        Text(
            stringResource(R.string.gms_folder_title),
            style = MaterialTheme.typography.labelSmall,
            color = c.onSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            textAlign = TextAlign.Center,
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)
@Composable
fun GoogleFolderSheet(
    apps: List<SpaceApp>,
    onDismiss: () -> Unit,
    onLaunch: (SpaceApp) -> Unit,
    onOptions: (SpaceApp) -> Unit,
    onEject: (SpaceApp) -> Unit,
) {
    val c = MaterialTheme.colorScheme
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
    ) {
        Column(
            Modifier
                .fillMaxHeight(0.75f)
                .padding(horizontal = 20.dp)
                .navigationBarsPadding(),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                FolderMiniPreview(apps, size = 48.dp)
                Spacer(Modifier.width(14.dp))
                Column(Modifier.weight(1f)) {
                    Text(
                        stringResource(R.string.gms_folder_title),
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Text(
                        pluralStringResource(R.plurals.space_app_count, apps.size, apps.size) +
                            " · " + stringResource(R.string.gms_folder_hint),
                        style = MaterialTheme.typography.bodySmall,
                        color = c.onSurfaceVariant,
                    )
                }
            }
            Spacer(Modifier.height(14.dp))
            LazyColumn(
                modifier = Modifier.weight(1f),
                contentPadding = PaddingValues(bottom = 16.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                items(apps, key = { it.key }) { app ->
                    val ejecting = androidx.compose.runtime.remember(app.key) { androidx.compose.runtime.mutableStateOf(false) }
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(16.dp))
                            .combinedClickable(
                                onClick = { onLaunch(app) },
                                onLongClick = { onOptions(app) },
                            )
                            .padding(horizontal = 8.dp, vertical = 10.dp)
                            .graphicsLayer { alpha = if (app.hidden) 0.5f else 1f },
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        if (app.icon != null) {
                            Image(
                                bitmap = app.icon.asImageBitmap(),
                                contentDescription = null,
                                modifier = Modifier
                                    .size(44.dp)
                                    .clip(RoundedCornerShape(12.dp)),
                            )
                        } else {
                            Box(
                                Modifier
                                    .size(44.dp)
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(c.surfaceContainerHighest),
                                contentAlignment = Alignment.Center,
                            ) {
                                Icon(painterResource(R.drawable.ms_public), null, tint = c.onSurfaceVariant)
                            }
                        }
                        Spacer(Modifier.width(12.dp))
                        Column(Modifier.weight(1f)) {
                            Text(
                                app.title,
                                style = MaterialTheme.typography.bodyLarge,
                                fontWeight = FontWeight.Medium,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                listOfNotNull(app.versionName, app.packageName).joinToString(" · "),
                                style = MaterialTheme.typography.bodySmall,
                                color = c.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        Spacer(Modifier.width(6.dp))
                        TextButton(
                            enabled = !ejecting.value,
                            onClick = {
                                if (!ejecting.value) {
                                    ejecting.value = true
                                    onEject(app)
                                }
                            },
                        ) {
                            Text(
                                stringResource(R.string.gms_folder_eject_short),
                                maxLines = 1,
                            )
                        }
                    }
                }
            }
        }
    }
}
