package com.milad.micloner.ui.perm

import android.app.Activity
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.milad.micloner.R
import com.milad.micloner.core.PermissionCheck
import com.milad.micloner.core.PermissionCheck.Id
import com.milad.micloner.core.PermissionCheck.State as PState

/** The permission list, re-read every time Mi Parallel comes back to the front (e.g. from a settings screen). */
@Composable
fun rememberPermissionItems(): MutableState<List<PermissionCheck.Item>> {
    val ctx = LocalContext.current
    val items = remember { mutableStateOf(PermissionCheck.check(ctx)) }
    val owner = LocalLifecycleOwner.current
    DisposableEffect(owner) {
        val obs = LifecycleEventObserver { _, e -> if (e == Lifecycle.Event.ON_RESUME) items.value = PermissionCheck.check(ctx) }
        owner.lifecycle.addObserver(obs)
        onDispose { owner.lifecycle.removeObserver(obs) }
    }
    return items
}

/** Home row: "Permission check · N pending ›" (hidden when nothing is pending). */
@Composable
fun PermissionCheckRow(pending: Int, onClick: () -> Unit, modifier: Modifier = Modifier) {
    if (pending <= 0) return
    val c = MaterialTheme.colorScheme
    Surface(
        shape = RoundedCornerShape(22.dp), color = c.tertiaryContainer,
        modifier = modifier.fillMaxWidth().clip(RoundedCornerShape(22.dp)).clickable(onClick = onClick),
    ) {
        Row(Modifier.padding(horizontal = 16.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(36.dp).clip(CircleShape).background(c.onTertiaryContainer.copy(alpha = 0.12f)), contentAlignment = Alignment.Center) {
                Icon(painterResource(R.drawable.ms_checklist), null, tint = c.onTertiaryContainer, modifier = Modifier.size(20.dp))
            }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(stringResource(R.string.pc_title), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold, color = c.onTertiaryContainer)
                Text(pluralStringResource(R.plurals.pc_pending, pending, pending), style = MaterialTheme.typography.bodySmall, color = c.onTertiaryContainer.copy(alpha = 0.85f))
            }
            Icon(painterResource(R.drawable.ms_chevron_right), null, tint = c.onTertiaryContainer, modifier = Modifier.size(22.dp))
        }
    }
}

private fun iconOf(id: Id) = when (id) {
    Id.NOTIFICATIONS -> R.drawable.ms_notifications
    Id.BATTERY -> R.drawable.ms_bolt
    Id.AUTOSTART -> R.drawable.ms_power_settings_new
    Id.BG_POPUP -> R.drawable.ms_layers
    Id.OVERLAY -> R.drawable.ms_view_agenda
    Id.STORAGE -> R.drawable.ms_folder_open
}

private fun titleOf(id: Id) = when (id) {
    Id.NOTIFICATIONS -> R.string.pc_notif
    Id.BATTERY -> R.string.pc_battery
    Id.AUTOSTART -> R.string.pc_autostart
    Id.BG_POPUP -> R.string.pc_bgpopup
    Id.OVERLAY -> R.string.pc_overlay
    Id.STORAGE -> R.string.pc_storage
}

private fun whyOf(id: Id) = when (id) {
    Id.NOTIFICATIONS -> R.string.pc_notif_why
    Id.BATTERY -> R.string.pc_battery_why
    Id.AUTOSTART -> R.string.pc_autostart_why
    Id.BG_POPUP -> R.string.pc_bgpopup_why
    Id.OVERLAY -> R.string.pc_overlay_why
    Id.STORAGE -> R.string.pc_storage_why
}

/** The checklist: one row per item with its state, why it matters and a button to the right settings screen. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PermissionCheckSheet(onDismiss: () -> Unit) {
    val ctx = LocalContext.current
    val c = MaterialTheme.colorScheme
    val itemsState = rememberPermissionItems()
    val items by itemsState
    val storage = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { res ->
        itemsState.value = PermissionCheck.check(ctx)
        if (res.values.any { !it }) {
            val act = ctx as? Activity
            val permanentlyDenied = act != null && PermissionCheck.storagePermissions().none { act.shouldShowRequestPermissionRationale(it) }
            if (permanentlyDenied && !PermissionCheck.open(ctx, Id.STORAGE)) Toast.makeText(ctx, R.string.pc_no_screen, Toast.LENGTH_LONG).show()
        }
    }
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 20.dp).padding(bottom = 24.dp).navigationBarsPadding()) {
            Text(stringResource(R.string.pc_title), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold)
            Spacer(Modifier.height(4.dp))
            Text(stringResource(R.string.pc_intro), style = MaterialTheme.typography.bodyMedium, color = c.onSurfaceVariant)
            Spacer(Modifier.height(14.dp))
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                items.forEach { item ->
                    PermRow(
                        item,
                        onFix = {
                            if (item.id == Id.STORAGE) storage.launch(PermissionCheck.storagePermissions())
                            else if (!PermissionCheck.open(ctx, item.id)) Toast.makeText(ctx, R.string.pc_no_screen, Toast.LENGTH_LONG).show()
                        },
                        onConfirm = { on ->
                            PermissionCheck.confirm(ctx, item.id, on)
                            itemsState.value = PermissionCheck.check(ctx)
                        },
                    )
                }
            }
            if (PermissionCheck.isXiaomi()) {
                Spacer(Modifier.height(12.dp))
                Text(stringResource(R.string.pc_xiaomi_note), style = MaterialTheme.typography.bodySmall, color = c.onSurfaceVariant)
            }
        }
    }
}

@Composable
private fun PermRow(item: PermissionCheck.Item, onFix: () -> Unit, onConfirm: (Boolean) -> Unit) {
    val c = MaterialTheme.colorScheme
    val ok = item.state == PState.OK || (item.state == PState.UNKNOWN && item.confirmed)
    val (pillBg, pillFg, pillText) = when {
        item.state == PState.OK -> Triple(okBg(), okFg(), stringResource(R.string.pc_state_ok))
        item.state == PState.UNKNOWN && item.confirmed -> Triple(okBg(), okFg(), stringResource(R.string.pc_state_confirmed))
        item.state == PState.UNKNOWN -> Triple(c.secondaryContainer, c.onSecondaryContainer, stringResource(R.string.pc_state_unknown))
        else -> Triple(c.errorContainer, c.onErrorContainer, stringResource(R.string.pc_state_missing))
    }
    Surface(shape = RoundedCornerShape(20.dp), color = c.surfaceContainerLow, modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(14.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(36.dp).clip(CircleShape).background(if (ok) okBg() else c.primaryContainer), contentAlignment = Alignment.Center) {
                    Icon(painterResource(if (ok) R.drawable.ms_check else iconOf(item.id)), null, tint = if (ok) okFg() else c.onPrimaryContainer, modifier = Modifier.size(20.dp))
                }
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text(stringResource(titleOf(item.id)), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                    Text(stringResource(if (item.required) R.string.pc_required else R.string.pc_recommended), style = MaterialTheme.typography.labelSmall, color = c.onSurfaceVariant)
                }
                Box(Modifier.clip(CircleShape).background(pillBg).padding(horizontal = 10.dp, vertical = 4.dp)) {
                    Text(pillText, style = MaterialTheme.typography.labelMedium, color = pillFg)
                }
            }
            Spacer(Modifier.height(6.dp))
            Text(stringResource(whyOf(item.id)), style = MaterialTheme.typography.bodySmall, color = c.onSurfaceVariant)
            if (!ok || item.state == PState.UNKNOWN) {
                Spacer(Modifier.height(8.dp))
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End, verticalAlignment = Alignment.CenterVertically) {
                    if (item.state == PState.UNKNOWN) {
                        TextButton(onClick = { onConfirm(!item.confirmed) }) {
                            Text(stringResource(if (item.confirmed) R.string.pc_undo_confirm else R.string.pc_confirm))
                        }
                        Spacer(Modifier.width(6.dp))
                    }
                    FilledTonalButton(onClick = onFix, shape = CircleShape) { Text(stringResource(if (item.id == Id.STORAGE) R.string.pc_allow else R.string.pc_fix)) }
                }
            }
        }
    }
}

@Composable
private fun okBg(): Color = if (MaterialTheme.colorScheme.background.let { 0.2126f * it.red + 0.7152f * it.green + 0.0722f * it.blue } < 0.5f) Color(0xFF1E3A2A) else Color(0xFFD5F2DF)

@Composable
private fun okFg(): Color = if (MaterialTheme.colorScheme.background.let { 0.2126f * it.red + 0.7152f * it.green + 0.0722f * it.blue } < 0.5f) Color(0xFFA8E6BF) else Color(0xFF0F5132)
