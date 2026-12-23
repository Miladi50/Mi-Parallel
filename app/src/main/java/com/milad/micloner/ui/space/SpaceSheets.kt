package com.milad.micloner.ui.space

import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.widget.Toast
import top.niunaijun.blackbox.utils.SpaceLog
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.milad.micloner.R
import com.milad.micloner.space.SpaceApp
import com.milad.micloner.space.SpaceEngine
import com.milad.micloner.space.SpaceInfo
import com.milad.micloner.space.SpaceStore
import com.milad.micloner.space.DeviceCatalog
import com.milad.micloner.ui.LocalGraph
import com.milad.micloner.ui.components.AppIcon
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

/** "+": pick phone apps (multi-select) or an APK file and add them to the space. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AddAppsSheet(store: SpaceStore, space: SpaceInfo, onDismiss: () -> Unit, onStarted: () -> Unit) {
    val context = LocalContext.current
    val graph = LocalGraph.current
    val c = MaterialTheme.colorScheme
    val scope = rememberCoroutineScope()
    val state = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val installed by graph.apps.apps.collectAsState()
    var query by remember { mutableStateOf("") }
    var showSystem by remember { mutableStateOf(false) }
    val picked = remember { mutableStateListOf<String>() }
    val launchable by produceState<Set<String>?>(null, installed) {
        value = withContext(Dispatchers.IO) {
            val pm = context.packageManager
            val i = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
            @Suppress("DEPRECATION")
            runCatching { pm.queryIntentActivities(i, 0).map { it.activityInfo.packageName }.toSet() }.getOrDefault(emptySet())
        }
    }
    val list = remember(installed, launchable, query, showSystem) {
        installed.orEmpty().asSequence()
            .filter { it.packageName != context.packageName }
            .filter { launchable?.contains(it.packageName) != false }
            .filter { showSystem || !it.isSystem }
            .filter { query.isBlank() || it.label.contains(query, true) || it.packageName.contains(query, true) }
            .sortedBy { it.label.lowercase() }.toList()
    }
    val apkPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
        if (uri == null) return@rememberLauncherForActivityResult
        onStarted()
        onDismiss()
        // Run on the durable app scope, never the sheet's composition scope: dismissing the sheet
        // cancels rememberCoroutineScope(), which would silently drop the copy + enqueue.
        graph.scope.launch {
            when (val prep = withContext(Dispatchers.IO) { com.milad.micloner.space.SplitBundleInstaller.prepare(context, uri) }) {
                is com.milad.micloner.space.SplitBundleInstaller.PrepareResult.Ready -> {
                    store.queue.enqueueApk(prep.apk, space.id)
                }
                is com.milad.micloner.space.SplitBundleInstaller.PrepareResult.Error -> {
                    SpaceLog.e("install_failed", uri.toString(), space.id, "bundle prepare failed: ${prep.reasonKey}", RuntimeException(prep.reasonKey))
                    val msg = when (prep.reasonKey) {
                        "no_base" -> R.string.bundle_no_base
                        "too_large" -> R.string.bundle_too_large
                        else -> R.string.bundle_bad_zip
                    }
                    withContext(Dispatchers.Main) { Toast.makeText(context, msg, Toast.LENGTH_LONG).show() }
                }
            }
        }
    }

    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = state) {
        Column(Modifier.fillMaxHeight(0.92f).padding(horizontal = 20.dp)) {
            Text(stringResource(R.string.space_add_to, spaceTitle(space)), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold)
            Spacer(Modifier.height(4.dp))
            Text(stringResource(R.string.space_add_hint), style = MaterialTheme.typography.bodyMedium, color = c.onSurfaceVariant)
            Spacer(Modifier.height(12.dp))
            OutlinedTextField(
                value = query, onValueChange = { query = it }, singleLine = true, modifier = Modifier.fillMaxWidth(),
                placeholder = { Text(stringResource(R.string.space_search)) },
                leadingIcon = { Icon(painterResource(R.drawable.ms_search), null) },
                shape = CircleShape,
            )
            Spacer(Modifier.height(8.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                FilterChip(selected = showSystem, onClick = { showSystem = !showSystem }, label = { Text(stringResource(R.string.space_show_system)) })
                Spacer(Modifier.width(8.dp))
                FilterChip(selected = false, onClick = {
                    apkPicker.launch(arrayOf("application/vnd.android.package-archive", "application/zip", "application/x-zip-compressed", "application/octet-stream"))
                }, label = { Text(stringResource(R.string.space_from_apk_bundle)) },
                    leadingIcon = { Icon(painterResource(R.drawable.ms_upload_file), null, Modifier.size(18.dp)) })
            }
            Spacer(Modifier.height(4.dp))
            LazyColumn(Modifier.weight(1f), contentPadding = PaddingValues(vertical = 4.dp)) {
                items(list, key = { it.packageName }) { a ->
                    val already = store.isAdded(a.packageName, space.id)
                    val sel = a.packageName in picked
                    Row(
                        Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp))
                            .clickable(enabled = !already) { if (sel) picked.remove(a.packageName) else picked.add(a.packageName) }
                            .padding(horizontal = 8.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        AppIcon(a.packageName, 40.dp)
                        Spacer(Modifier.width(12.dp))
                        Column(Modifier.weight(1f)) {
                            Text(a.label, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(
                                if (already) stringResource(R.string.space_already_added) else (a.versionName ?: a.packageName),
                                style = MaterialTheme.typography.bodySmall, color = if (already) c.primary else c.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis,
                            )
                        }
                        if (already) Icon(painterResource(R.drawable.ms_check), null, tint = c.primary)
                        else Checkbox(checked = sel, onCheckedChange = { if (it) picked.add(a.packageName) else picked.remove(a.packageName) })
                    }
                }
            }
            Button(
                onClick = {
                    val todo = picked.toList()
                    if (todo.isEmpty()) return@Button
                    val labels = installed.orEmpty().associate { it.packageName to it.label }
                    // Enqueue placeholder jobs synchronously so the progress sheet always shows a ring for
                    // every tap, then fill icons on the durable app scope. Doing the whole thing on the
                    // sheet's rememberCoroutineScope() meant a quick dismiss cancelled it: tap, nothing added.
                    store.queue.enqueueInstalled(todo.map { pkg -> Triple(pkg, labels[pkg] ?: pkg, null as Bitmap?) }, space.id)
                    onStarted()
                    onDismiss()
                    graph.scope.launch {
                        val icons = withContext(Dispatchers.IO) { todo.associateWith { pkg -> graph.apps.iconBitmap(pkg, 144) } }
                        store.queue.setIcons(space.id, icons)
                    }
                },
                enabled = picked.isNotEmpty(),
                modifier = Modifier.fillMaxWidth().padding(vertical = 12.dp).navigationBarsPadding(),
                shape = CircleShape,
            ) {
                Text(
                    if (picked.isEmpty()) stringResource(R.string.space_add_apps)
                    else androidx.compose.ui.res.pluralStringResource(R.plurals.space_add_n, picked.size, picked.size)
                )
            }
        }
    }
}

/** Long-press on an app in the space. */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun AppOptionsSheet(store: SpaceStore, app: SpaceApp, spaces: List<SpaceInfo>, onDismiss: () -> Unit, onViewLog: () -> Unit, onSelectMode: () -> Unit = {}) {
    val context = LocalContext.current
    val c = MaterialTheme.colorScheme
    val scope = rememberCoroutineScope()
    val space = spaces.firstOrNull { it.id == app.userId }
    val spaceName = space?.let { spaceTitle(it) }
    var rename by remember { mutableStateOf(false) }
    var customize by remember { mutableStateOf(false) }
    var location by remember { mutableStateOf(false) }
    var confirm by remember { mutableStateOf<String?>(null) }
    var antiDetect by remember(app.key) { mutableStateOf(store.isAntiDetect(app.packageName, app.userId)) }
    var deviceProfile by remember(app.key) { mutableStateOf(store.deviceProfile(app.packageName, app.userId)) }
    var profilePicker by remember { mutableStateOf(false) }
    var notifOn by remember(app.key) { mutableStateOf(store.notificationsOn(app)) }
    val appBackupLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/zip")) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        val appCtx = context.applicationContext
        store.launchDetached {
            store.setBusy(appCtx.getString(R.string.bk_working_export))
            val res = try {
                runCatching {
                    withContext(Dispatchers.IO) {
                        com.milad.micloner.space.SpaceBackup.export(appCtx, store, app.userId, app.packageName, uri)
                    }
                }
            } finally {
                store.setBusy(null)
            }
            res.onSuccess {
                Toast.makeText(appCtx, appCtx.getString(R.string.bk_export_done, it.appCount, fmtBytes(it.bytesWritten)), Toast.LENGTH_LONG).show()
            }.onFailure {
                Toast.makeText(appCtx, appCtx.getString(R.string.bk_export_failed, it.message ?: it.javaClass.simpleName), Toast.LENGTH_LONG).show()
            }
        }
    }
    // 1.11: storage used by the app in this space (computed off the main thread when the sheet opens)
    var storage by remember(app.key) { mutableStateOf<com.milad.micloner.space.SpaceStore.AppStorage?>(null) }
    var storageDialog by remember { mutableStateOf(false) }
    LaunchedEffect(app.key) { storage = store.storageOf(app) }

    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 20.dp).padding(bottom = 24.dp).navigationBarsPadding()) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                val bmp = app.icon
                if (bmp != null) Image(bmp.asImageBitmap(), null, Modifier.size(52.dp).clip(RoundedCornerShape(16.dp)))
                Spacer(Modifier.width(14.dp))
                Column(Modifier.weight(1f)) {
                    Text(app.title, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(
                        listOfNotNull(spaceName, app.versionName, app.packageName).joinToString(" · "),
                        style = MaterialTheme.typography.bodySmall, color = c.onSurfaceVariant, maxLines = 2, overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            Spacer(Modifier.height(18.dp))
            FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(10.dp), maxItemsInEachRow = 4) {
                Action(R.drawable.ms_play_arrow, R.string.space_open, Modifier.weight(1f)) { onDismiss(); launchInSpace(context, store, app) }
                Action(R.drawable.ms_home, R.string.space_shortcut, Modifier.weight(1f)) {
                    val ok = store.pinShortcut(app, spaceName)
                    Toast.makeText(context, if (ok) R.string.space_shortcut_done else R.string.space_shortcut_unsupported, Toast.LENGTH_SHORT).show()
                }
                Action(if (app.locked) R.drawable.ms_lock_open else R.drawable.ms_lock, if (app.locked) R.string.space_unlock else R.string.space_lock, Modifier.weight(1f)) {
                    store.launchDetached { store.setLocked(app, !app.locked) }; onDismiss()
                }
                Action(R.drawable.ms_edit, R.string.space_rename, Modifier.weight(1f)) { rename = true }
            }
            Spacer(Modifier.height(14.dp))
            HorizontalDivider(color = c.outlineVariant.copy(alpha = 0.5f))
            OptionRow(R.drawable.ms_layers, stringResource(R.string.custom_title), stringResource(R.string.custom_sub)) { customize = true }
            OptionRow(if (app.hidden) R.drawable.ms_visibility else R.drawable.ms_visibility_off, stringResource(if (app.hidden) R.string.space_unhide else R.string.space_hide), stringResource(R.string.space_hide_sub)) {
                store.launchDetached { store.setHidden(app, !app.hidden) }; onDismiss()
            }
            SwitchLine(R.drawable.ms_lock, stringResource(R.string.space_antidetect), stringResource(R.string.space_antidetect_sub), antiDetect) { on ->
                antiDetect = on
                store.launchDetached { store.setAntiDetect(app, on) }
                Toast.makeText(context, R.string.space_antidetect_applied, Toast.LENGTH_SHORT).show()
            }
            // 1.12: notifications of this app in this space on/off (Multi Cloner's "notification management")
            SwitchLine(R.drawable.ms_notifications, stringResource(R.string.nf_app_title),
                stringResource(if (notifOn) R.string.nf_app_on_sub else R.string.nf_app_off_sub), notifOn) { on ->
                notifOn = on
                store.setNotificationsOn(app, on)
            }
            // 1.12: the app's "App info" opens this page; its runtime permissions are Mi Parallel's own (one uid)
            OptionRow(R.drawable.ms_shield, stringResource(R.string.nf_perms_title), stringResource(R.string.nf_perms_sub)) {
                runCatching {
                    context.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:" + context.packageName)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                }
            }
            OptionRow(R.drawable.ms_public, stringResource(R.string.space_device_profile),
                store.profileNameOf(deviceProfile) ?: stringResource(R.string.space_device_profile_off)) { profilePicker = true }
            OptionRow(R.drawable.ms_location_on, stringResource(R.string.space_fake_location),
                app.fakeLocation?.let { "%.5f, %.5f".format(java.util.Locale.US, it.first, it.second) } ?: stringResource(R.string.space_fake_location_off)) { location = true }
            OptionRow(R.drawable.ms_folder_open, stringResource(R.string.st_title),
                storage?.let { stringResource(R.string.st_summary, fmtBytes(it.total), fmtBytes(it.cache)) } ?: stringResource(R.string.st_measuring)) { storageDialog = true }
            OptionRow(R.drawable.ms_upload_file, stringResource(R.string.bk_export_app), stringResource(R.string.bk_export_app_sub)) {
                appBackupLauncher.launch(com.milad.micloner.space.SpaceBackup.defaultFileName(app.packageName))
            }
            OptionRow(R.drawable.ms_power_settings_new, stringResource(R.string.space_stop), stringResource(R.string.space_stop_sub)) {
                store.launchDetached { store.stop(app) }; Toast.makeText(context, R.string.space_stopped, Toast.LENGTH_SHORT).show(); onDismiss()
            }
            OptionRow(R.drawable.ms_cleaning_services, stringResource(R.string.space_clear), stringResource(R.string.space_clear_sub)) { confirm = "clear" }
            OptionRow(R.drawable.ms_restart_alt, stringResource(R.string.space_reset), stringResource(R.string.space_reset_sub), danger = true) { confirm = "reset" }
            OptionRow(R.drawable.ms_checklist, stringResource(R.string.space_select_more), stringResource(R.string.space_select_count, 1)) { onDismiss(); onSelectMode() }
            OptionRow(R.drawable.ms_description, stringResource(R.string.logs_view), stringResource(R.string.space_logs_sub)) { onViewLog() }
            OptionRow(R.drawable.ms_delete, stringResource(R.string.space_remove), stringResource(R.string.space_remove_sub), danger = true) { confirm = "remove" }
        }
    }

    if (rename) NameDialog(stringResource(R.string.space_rename), app.title, onDismiss = { rename = false }) { n ->
        rename = false; store.launchDetached { store.rename(app, n.takeIf { it != app.label }) }; onDismiss()
    }
    if (customize) CustomizeAppDialog(store = store, app = app, spaceColorIdx = space?.color ?: app.userId, onDismiss = { customize = false })
    if (profilePicker) {
        DevicePickerSheet(
            current = deviceProfile,
            onDismiss = { profilePicker = false },
            onPick = { model ->
                profilePicker = false
                val id = model?.let { DeviceCatalog.spec(app.packageName, it) } ?: "off"
                deviceProfile = id
                store.launchDetached { store.setDeviceProfile(app, id) }
                Toast.makeText(context, R.string.space_antidetect_applied, Toast.LENGTH_SHORT).show()
            },
        )
    }
    if (storageDialog) {
        val st = storage
        AlertDialog(
            onDismissRequest = { storageDialog = false },
            icon = { Icon(painterResource(R.drawable.ms_folder_open), null) },
            title = { Text(stringResource(R.string.st_title)) },
            text = {
                Column {
                    Text(app.title, style = MaterialTheme.typography.titleSmall)
                    Spacer(Modifier.height(10.dp))
                    StorageLine(stringResource(R.string.st_data), st?.let { fmtBytes(it.appData) })
                    StorageLine(stringResource(R.string.st_cache), st?.let { fmtBytes(it.cache) })
                    StorageLine(stringResource(R.string.st_external), st?.let { fmtBytes(it.external) })
                    HorizontalDivider(Modifier.padding(vertical = 8.dp), color = c.outlineVariant.copy(alpha = 0.5f))
                    StorageLine(stringResource(R.string.st_total), st?.let { fmtBytes(it.total) }, bold = true)
                    Spacer(Modifier.height(10.dp))
                    Text(stringResource(R.string.st_cache_hint), style = MaterialTheme.typography.bodySmall, color = c.onSurfaceVariant)
                }
            },
            confirmButton = {
                TextButton(enabled = (st?.cache ?: 0L) > 0L, onClick = {
                    storageDialog = false
                    store.launchDetached {
                        val freed = store.clearCache(app)
                        Toast.makeText(context.applicationContext, context.getString(R.string.st_cache_cleared, fmtBytes(freed)), Toast.LENGTH_SHORT).show()
                        storage = store.storageOf(app)
                    }
                }) { Text(stringResource(R.string.st_clear_cache)) }
            },
            dismissButton = { TextButton(onClick = { storageDialog = false }) { Text(stringResource(R.string.launch_close)) } },
        )
    }
    if (location) LocationDialog(app.fakeLocation, onDismiss = { location = false }) { ll ->
        location = false; store.launchDetached { store.setFakeLocation(app, ll) }; onDismiss()
    }
    confirm?.let { what ->
        AlertDialog(
            onDismissRequest = { confirm = null },
            title = {
                Text(when (what) {
                    "clear" -> stringResource(R.string.space_clear)
                    "reset" -> stringResource(R.string.space_reset_title, app.title)
                    else -> stringResource(R.string.space_remove)
                })
            },
            text = {
                Text(when (what) {
                    "clear" -> stringResource(R.string.space_clear_confirm, app.title)
                    "reset" -> stringResource(R.string.space_reset_body)
                    else -> stringResource(R.string.space_remove_confirm, app.title)
                })
            },
            confirmButton = {
                TextButton(onClick = {
                    confirm = null
                    store.launchDetached {
                        when (what) {
                            "clear" -> store.clearData(app)
                            "reset" -> {
                                store.resetToFactory(app)
                                Toast.makeText(context.applicationContext, context.getString(R.string.space_reset_done, app.title), Toast.LENGTH_LONG).show()
                            }
                            else -> store.remove(app)
                        }
                    }
                    onDismiss()
                }) {
                    Text(when (what) {
                        "clear" -> stringResource(R.string.space_clear)
                        "reset" -> stringResource(R.string.space_reset_go)
                        else -> stringResource(R.string.space_remove)
                    }, color = c.error)
                }
            },
            dismissButton = { TextButton(onClick = { confirm = null }) { Text(stringResource(R.string.cancel)) } },
        )
    }
}

@Composable
private fun Action(icon: Int, label: Int, modifier: Modifier = Modifier, onClick: () -> Unit) {
    val c = MaterialTheme.colorScheme
    Column(
        modifier.clip(RoundedCornerShape(20.dp)).background(c.surfaceContainerHigh).clickable(onClick = onClick).padding(vertical = 14.dp, horizontal = 4.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Icon(painterResource(icon), null, tint = c.primary, modifier = Modifier.size(24.dp))
        Spacer(Modifier.height(6.dp))
        Text(stringResource(label), style = MaterialTheme.typography.labelMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
private fun OptionRow(icon: Int, title: String, sub: String?, danger: Boolean = false, onClick: () -> Unit) {
    val c = MaterialTheme.colorScheme
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).clickable(onClick = onClick).padding(vertical = 12.dp, horizontal = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(painterResource(icon), null, tint = if (danger) c.error else c.onSurfaceVariant, modifier = Modifier.size(22.dp))
        Spacer(Modifier.width(16.dp))
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge, color = if (danger) c.error else c.onSurface)
            if (sub != null) Text(sub, style = MaterialTheme.typography.bodySmall, color = c.onSurfaceVariant)
        }
    }
}

@Composable
fun NameDialog(title: String, initial: String, onDismiss: () -> Unit, onOk: (String) -> Unit) {
    var text by remember { mutableStateOf(initial) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = { OutlinedTextField(value = text, onValueChange = { text = it.take(40) }, singleLine = true, modifier = Modifier.fillMaxWidth()) },
        confirmButton = { TextButton(onClick = { onOk(text.trim()) }, enabled = text.isNotBlank()) { Text(stringResource(R.string.space_ok)) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } },
    )
}

@Composable
private fun LocationDialog(current: Pair<Double, Double>?, onDismiss: () -> Unit, onOk: (Pair<Double, Double>?) -> Unit) {
    var lat by remember { mutableStateOf(current?.first?.toString() ?: "") }
    var lng by remember { mutableStateOf(current?.second?.toString() ?: "") }
    val la = lat.trim().replace('٫', '.').toDoubleOrNull()
    val ln = lng.trim().replace('٫', '.').toDoubleOrNull()
    val valid = la != null && ln != null && la in -90.0..90.0 && ln in -180.0..180.0
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.space_fake_location)) },
        text = {
            Column {
                Text(stringResource(R.string.space_fake_location_hint), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Spacer(Modifier.height(10.dp))
                // 1.11: one-tap cities; a "lat, lng" pair pasted into either field (as copied from a map) is split
                Text(stringResource(R.string.loc_presets), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
                Spacer(Modifier.height(6.dp))
                androidx.compose.foundation.lazy.LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(LOCATION_PRESETS.size) { i ->
                        val p = LOCATION_PRESETS[i]
                        val picked = la == p.lat && ln == p.lng
                        androidx.compose.material3.FilterChip(
                            selected = picked,
                            onClick = { lat = p.lat.toString(); lng = p.lng.toString() },
                            label = { Text(stringResource(p.name)) },
                        )
                    }
                }
                Spacer(Modifier.height(10.dp))
                OutlinedTextField(lat, { v -> splitPair(v)?.let { lat = it.first; lng = it.second } ?: run { lat = v } }, label = { Text(stringResource(R.string.space_latitude)) }, singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), modifier = Modifier.fillMaxWidth())
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(lng, { v -> splitPair(v)?.let { lat = it.first; lng = it.second } ?: run { lng = v } }, label = { Text(stringResource(R.string.space_longitude)) }, singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), modifier = Modifier.fillMaxWidth())
            }
        },
        confirmButton = { TextButton(onClick = { onOk(la!! to ln!!) }, enabled = valid) { Text(stringResource(R.string.space_ok)) } },
        dismissButton = {
            Row {
                if (current != null) TextButton(onClick = { onOk(null) }) { Text(stringResource(R.string.space_fake_location_clear)) }
                TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) }
            }
        },
    )
}

/** Settings of one space plus the engine switches shared by all spaces. */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun SpaceSettingsSheet(store: SpaceStore, space: SpaceInfo, onDismiss: () -> Unit) {
    val context = LocalContext.current
    val c = MaterialTheme.colorScheme
    val scope = rememberCoroutineScope()
    var confirmClearAll by remember { mutableStateOf(false) }
    var confirmResetSpace by remember { mutableStateOf(false) }
    val prefs = remember { context.getSharedPreferences(SpaceEngine.PREFS, android.content.Context.MODE_PRIVATE) }
    var rename by remember { mutableStateOf(false) }
    var confirmDelete by remember { mutableStateOf(false) }
    var hideRoot by remember { mutableStateOf(prefs.getBoolean("hide_root", false)) }
    var screenshots by remember { mutableStateOf(prefs.getBoolean("allow_screenshots", false)) }
    var keepAlive by remember { mutableStateOf(prefs.getBoolean("keep_alive", true)) }
    var gms by remember { mutableStateOf(store.gmsInstalled(space.id)) }
    var notifLabel by remember { mutableStateOf(store.notificationLabel) }
    var spaceMuted by remember(space.id) { mutableStateOf(store.isSpaceMuted(space.id)) }
    var spoofIds by remember { mutableStateOf(store.engineFlag(top.niunaijun.blackbox.core.env.SpaceUiConfig.FLAG_SPOOF_IDS, true)) }
    var spoofAndroidId by remember { mutableStateOf(store.engineFlag(top.niunaijun.blackbox.core.env.SpaceUiConfig.FLAG_SPOOF_ANDROID_ID, false)) }
    var hideDevOptions by remember { mutableStateOf(store.engineFlag(top.niunaijun.blackbox.core.env.SpaceUiConfig.FLAG_HIDE_DEV_OPTIONS, false)) }
    var hideVpn by remember { mutableStateOf(store.engineFlag(top.niunaijun.blackbox.core.env.SpaceUiConfig.FLAG_HIDE_VPN, false)) }
    var hideMock by remember { mutableStateOf(store.engineFlag(top.niunaijun.blackbox.core.env.SpaceUiConfig.FLAG_HIDE_MOCK_LOCATION, false)) }
    var hideCapture by remember { mutableStateOf(store.engineFlag(top.niunaijun.blackbox.core.env.SpaceUiConfig.FLAG_HIDE_CAPTURE_DETECT, false)) }
    var incognitoKb by remember { mutableStateOf(store.engineFlag(top.niunaijun.blackbox.core.env.SpaceUiConfig.FLAG_INCOGNITO_KEYBOARD, false)) }
    var forceDark by remember { mutableStateOf(store.engineFlag(top.niunaijun.blackbox.core.env.SpaceUiConfig.FLAG_FORCE_DARK, false)) }
    var blockAutostart by remember { mutableStateOf(store.engineFlag(top.niunaijun.blackbox.core.env.SpaceUiConfig.FLAG_BLOCK_AUTOSTART, false)) }
    var hideContacts by remember { mutableStateOf(store.engineFlag(top.niunaijun.blackbox.core.env.SpaceUiConfig.FLAG_HIDE_CONTACTS, false)) }
    var hideSmsCal by remember { mutableStateOf(store.engineFlag(top.niunaijun.blackbox.core.env.SpaceUiConfig.FLAG_HIDE_SMS_CALENDAR, false)) }
    var blockCamMic by remember { mutableStateOf(store.engineFlag(top.niunaijun.blackbox.core.env.SpaceUiConfig.FLAG_BLOCK_CAMERA_MIC, false)) }
    var normalizeStats by remember { mutableStateOf(store.engineFlag(top.niunaijun.blackbox.core.env.SpaceUiConfig.FLAG_NORMALIZE_STATS, false)) }
    var protectClipboard by remember { mutableStateOf(store.engineFlag(top.niunaijun.blackbox.core.env.SpaceUiConfig.FLAG_PROTECT_CLIPBOARD, false)) }
    var isolateApps by remember { mutableStateOf(store.engineFlag(top.niunaijun.blackbox.core.env.SpaceUiConfig.FLAG_ISOLATE_SPACE_APPS, false)) }
    var skipSplash by remember { mutableStateOf(prefs.getBoolean("skip_splash", false)) }
    var disableVibration by remember { mutableStateOf(store.engineFlag(top.niunaijun.blackbox.core.env.SpaceUiConfig.FLAG_DISABLE_VIBRATION, false)) }
    var allowSleep by remember { mutableStateOf(store.engineFlag(top.niunaijun.blackbox.core.env.SpaceUiConfig.FLAG_ALLOW_SCREEN_SLEEP, false)) }
    var blockWakelocks by remember { mutableStateOf(store.engineFlag(top.niunaijun.blackbox.core.env.SpaceUiConfig.FLAG_BLOCK_WAKELOCKS, true)) }
    var bgAlerts by remember { mutableStateOf(store.engineFlag(top.niunaijun.blackbox.core.env.SpaceUiConfig.FLAG_BG_START_ALERTS, true)) }
    var sharePictures by remember { mutableStateOf(store.engineFlag(top.niunaijun.blackbox.core.env.SpaceUiConfig.FLAG_SHARE_PICTURES, true)) }
    var shareDcim by remember { mutableStateOf(store.engineFlag(top.niunaijun.blackbox.core.env.SpaceUiConfig.FLAG_SHARE_DCIM, false)) }
    var shareDownload by remember { mutableStateOf(store.engineFlag(top.niunaijun.blackbox.core.env.SpaceUiConfig.FLAG_SHARE_DOWNLOAD, false)) }
    var spaceLang by remember(space.id) { mutableStateOf(store.spaceLang(space.id)) }
    var spaceTz by remember(space.id) { mutableStateOf(store.spaceTz(space.id)) }
    var spaceOrient by remember(space.id) { mutableStateOf(store.spaceOrientation(space.id)) }
    var spaceFont by remember(space.id) { mutableStateOf(store.spaceFontScale(space.id)) }
    var spaceLocation by remember { mutableStateOf(false) }
    var pendingRestoreUri by remember { mutableStateOf<Uri?>(null) }

    val exportSpaceLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/zip")) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        val appCtx = context.applicationContext
        store.launchDetached {
            store.setBusy(appCtx.getString(R.string.bk_working_export))
            val res = try {
                runCatching {
                    withContext(Dispatchers.IO) {
                        com.milad.micloner.space.SpaceBackup.export(appCtx, store, space.id, null, uri)
                    }
                }
            } finally {
                store.setBusy(null)
            }
            res.onSuccess {
                Toast.makeText(appCtx, appCtx.getString(R.string.bk_export_done, it.appCount, fmtBytes(it.bytesWritten)), Toast.LENGTH_LONG).show()
            }.onFailure {
                Toast.makeText(appCtx, appCtx.getString(R.string.bk_export_failed, it.message ?: it.javaClass.simpleName), Toast.LENGTH_LONG).show()
            }
        }
    }
    val importSpaceLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) pendingRestoreUri = uri
    }

    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 20.dp).padding(bottom = 24.dp).navigationBarsPadding()) {
            Text(spaceTitle(space), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold)
            Text(stringResource(R.string.space_settings_sub), style = MaterialTheme.typography.bodyMedium, color = c.onSurfaceVariant)
            Spacer(Modifier.height(14.dp))
            Text(stringResource(R.string.space_color), style = MaterialTheme.typography.labelLarge, color = c.onSurfaceVariant)
            Spacer(Modifier.height(8.dp))
            // 1.3: one horizontal row the user scrolls sideways through, instead of a tall grid of swatches.
            androidx.compose.foundation.lazy.LazyRow(
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                contentPadding = androidx.compose.foundation.layout.PaddingValues(vertical = 2.dp),
                modifier = Modifier.fillMaxWidth(),
            ) {
                itemsIndexed(SpacePalette) { i, col ->
                    Box(
                        Modifier.size(40.dp).clip(CircleShape).background(col).clickable { store.launchDetached { store.recolorSpace(space.id, i) } },
                        contentAlignment = Alignment.Center,
                    ) { if (space.color == i) Icon(painterResource(R.drawable.ms_check), null, tint = Color.White, modifier = Modifier.size(22.dp)) }
                }
            }
            Spacer(Modifier.height(10.dp))
            OptionRow(R.drawable.ms_edit, stringResource(R.string.space_rename_space), null) { rename = true }
            SwitchLine(
                R.drawable.ms_notifications,
                stringResource(R.string.nf_space_mute_title),
                stringResource(if (spaceMuted) R.string.nf_space_mute_on_sub else R.string.nf_space_mute_off_sub),
                spaceMuted,
            ) { on ->
                spaceMuted = on
                store.setSpaceMuted(space.id, on)
            }
            if (store.gmsSupported) {
                SwitchLine(R.drawable.ms_public, stringResource(R.string.space_gms), stringResource(R.string.space_gms_sub), gms) { on ->
                    val appCtx = context.applicationContext
                    store.launchDetached {
                        val reason = if (on) store.installGms(space.id) else store.removeGms(space.id)
                        gms = store.gmsInstalled(space.id)
                        if (reason != null) Toast.makeText(appCtx, appCtx.getString(R.string.space_gms_failed_reason, reason), Toast.LENGTH_LONG).show()
                    }
                }
            }
            HorizontalDivider(Modifier.padding(vertical = 8.dp), color = c.outlineVariant.copy(alpha = 0.5f))
            Text(stringResource(R.string.bk_section), style = MaterialTheme.typography.labelLarge, color = c.onSurfaceVariant, modifier = Modifier.padding(vertical = 6.dp))
            val curSpaceName = spaceTitle(space)
            OptionRow(R.drawable.ms_upload_file, stringResource(R.string.bk_export_space), stringResource(R.string.bk_export_space_sub)) {
                if (store.apps.value?.get(space.id).isNullOrEmpty()) {
                    Toast.makeText(context, R.string.bk_empty_space, Toast.LENGTH_SHORT).show()
                } else {
                    exportSpaceLauncher.launch(com.milad.micloner.space.SpaceBackup.defaultFileName(curSpaceName))
                }
            }
            OptionRow(R.drawable.ms_folder_open, stringResource(R.string.bk_import_space), stringResource(R.string.bk_import_space_sub)) {
                importSpaceLauncher.launch(arrayOf("application/zip", "application/x-zip-compressed", "application/octet-stream"))
            }
            HorizontalDivider(Modifier.padding(vertical = 8.dp), color = c.outlineVariant.copy(alpha = 0.5f))
            Text(stringResource(R.string.space_engine_section), style = MaterialTheme.typography.labelLarge, color = c.onSurfaceVariant, modifier = Modifier.padding(vertical = 6.dp))
            SwitchLine(R.drawable.ms_bolt, stringResource(R.string.space_keep_alive), stringResource(R.string.space_keep_alive_sub), keepAlive) { keepAlive = it; prefs.edit().putBoolean("keep_alive", it).apply() }
            SwitchLine(R.drawable.ms_notifications, stringResource(R.string.nf_label_title), stringResource(R.string.nf_label_sub), notifLabel) { notifLabel = it; store.notificationLabel = it }
            SwitchLine(R.drawable.ms_screenshot_monitor, stringResource(R.string.space_screenshots), stringResource(R.string.space_screenshots_sub), screenshots) { screenshots = it; prefs.edit().putBoolean("allow_screenshots", it).apply() }
            SwitchLine(R.drawable.ms_shield, stringResource(R.string.space_hide_root), stringResource(R.string.space_hide_root_sub), hideRoot) { hideRoot = it; prefs.edit().putBoolean("hide_root", it).apply() }
            SwitchLine(R.drawable.ms_smartphone, stringResource(R.string.eng_spoof_ids_title), stringResource(R.string.eng_spoof_ids_sub), spoofIds) { spoofIds = it; store.setEngineFlag(top.niunaijun.blackbox.core.env.SpaceUiConfig.FLAG_SPOOF_IDS, it) }
            SwitchLine(R.drawable.ms_shield, stringResource(R.string.eng_android_id_title), stringResource(R.string.eng_android_id_sub), spoofAndroidId) { spoofAndroidId = it; store.setEngineFlag(top.niunaijun.blackbox.core.env.SpaceUiConfig.FLAG_SPOOF_ANDROID_ID, it) }
            SwitchLine(R.drawable.ms_code, stringResource(R.string.eng_hide_dev_title), stringResource(R.string.eng_hide_dev_sub), hideDevOptions) { hideDevOptions = it; store.setEngineFlag(top.niunaijun.blackbox.core.env.SpaceUiConfig.FLAG_HIDE_DEV_OPTIONS, it) }
            SwitchLine(R.drawable.ms_public, stringResource(R.string.eng_hide_vpn_title), stringResource(R.string.eng_hide_vpn_sub), hideVpn) { hideVpn = it; store.setEngineFlag(top.niunaijun.blackbox.core.env.SpaceUiConfig.FLAG_HIDE_VPN, it) }
            SwitchLine(R.drawable.ms_location_on, stringResource(R.string.eng_hide_mock_title), stringResource(R.string.eng_hide_mock_sub), hideMock) { hideMock = it; store.setEngineFlag(top.niunaijun.blackbox.core.env.SpaceUiConfig.FLAG_HIDE_MOCK_LOCATION, it) }
            SwitchLine(R.drawable.ms_screenshot_monitor, stringResource(R.string.eng_hide_capture_title), stringResource(R.string.eng_hide_capture_sub), hideCapture) { hideCapture = it; store.setEngineFlag(top.niunaijun.blackbox.core.env.SpaceUiConfig.FLAG_HIDE_CAPTURE_DETECT, it) }
            SwitchLine(R.drawable.ms_key, stringResource(R.string.eng_incognito_kb_title), stringResource(R.string.eng_incognito_kb_sub), incognitoKb) { incognitoKb = it; store.setEngineFlag(top.niunaijun.blackbox.core.env.SpaceUiConfig.FLAG_INCOGNITO_KEYBOARD, it) }
            SwitchLine(R.drawable.ms_dark_mode, stringResource(R.string.eng_force_dark_title), stringResource(R.string.eng_force_dark_sub), forceDark) { forceDark = it; store.setEngineFlag(top.niunaijun.blackbox.core.env.SpaceUiConfig.FLAG_FORCE_DARK, it) }
            SwitchLine(R.drawable.ms_power_settings_new, stringResource(R.string.eng_block_autostart_title), stringResource(R.string.eng_block_autostart_sub), blockAutostart) { blockAutostart = it; store.setEngineFlag(top.niunaijun.blackbox.core.env.SpaceUiConfig.FLAG_BLOCK_AUTOSTART, it) }
            SwitchLine(R.drawable.ms_visibility_off, stringResource(R.string.eng_hide_contacts_title), stringResource(R.string.eng_hide_contacts_sub), hideContacts) { hideContacts = it; store.setEngineFlag(top.niunaijun.blackbox.core.env.SpaceUiConfig.FLAG_HIDE_CONTACTS, it) }
            SwitchLine(R.drawable.ms_visibility_off, stringResource(R.string.eng_hide_sms_cal_title), stringResource(R.string.eng_hide_sms_cal_sub), hideSmsCal) { hideSmsCal = it; store.setEngineFlag(top.niunaijun.blackbox.core.env.SpaceUiConfig.FLAG_HIDE_SMS_CALENDAR, it) }
            SwitchLine(R.drawable.ms_shield_lock, stringResource(R.string.eng_block_cam_mic_title), stringResource(R.string.eng_block_cam_mic_sub), blockCamMic) { blockCamMic = it; store.setEngineFlag(top.niunaijun.blackbox.core.env.SpaceUiConfig.FLAG_BLOCK_CAMERA_MIC, it) }
            SwitchLine(R.drawable.ms_tune, stringResource(R.string.eng_normalize_stats_title), stringResource(R.string.eng_normalize_stats_sub), normalizeStats) { normalizeStats = it; store.setEngineFlag(top.niunaijun.blackbox.core.env.SpaceUiConfig.FLAG_NORMALIZE_STATS, it) }
            SwitchLine(R.drawable.ms_shield_lock, stringResource(R.string.eng_protect_clipboard_title), stringResource(R.string.eng_protect_clipboard_sub), protectClipboard) { protectClipboard = it; store.setEngineFlag(top.niunaijun.blackbox.core.env.SpaceUiConfig.FLAG_PROTECT_CLIPBOARD, it) }
            SwitchLine(R.drawable.ms_visibility_off, stringResource(R.string.eng_isolate_apps_title), stringResource(R.string.eng_isolate_apps_sub), isolateApps) { isolateApps = it; store.setEngineFlag(top.niunaijun.blackbox.core.env.SpaceUiConfig.FLAG_ISOLATE_SPACE_APPS, it) }
            SwitchLine(R.drawable.ms_play_arrow, stringResource(R.string.eng_skip_splash_title), stringResource(R.string.eng_skip_splash_sub), skipSplash) { skipSplash = it; prefs.edit().putBoolean("skip_splash", it).apply() }
            SwitchLine(R.drawable.ms_touch_app, stringResource(R.string.eng_disable_vibration_title), stringResource(R.string.eng_disable_vibration_sub), disableVibration) { disableVibration = it; store.setEngineFlag(top.niunaijun.blackbox.core.env.SpaceUiConfig.FLAG_DISABLE_VIBRATION, it) }
            SwitchLine(R.drawable.ms_dark_mode, stringResource(R.string.eng_allow_sleep_title), stringResource(R.string.eng_allow_sleep_sub), allowSleep) { allowSleep = it; store.setEngineFlag(top.niunaijun.blackbox.core.env.SpaceUiConfig.FLAG_ALLOW_SCREEN_SLEEP, it) }
            SwitchLine(R.drawable.ms_power_settings_new, stringResource(R.string.eng_block_wakelocks_title), stringResource(R.string.eng_block_wakelocks_sub), blockWakelocks) { blockWakelocks = it; store.setEngineFlag(top.niunaijun.blackbox.core.env.SpaceUiConfig.FLAG_BLOCK_WAKELOCKS, it) }
            SwitchLine(R.drawable.ms_notifications, stringResource(R.string.eng_bg_alerts_title), stringResource(R.string.eng_bg_alerts_sub), bgAlerts) { bgAlerts = it; store.setEngineFlag(top.niunaijun.blackbox.core.env.SpaceUiConfig.FLAG_BG_START_ALERTS, it) }
            if (Build.VERSION.SDK_INT >= 30) {
                OptionRow(R.drawable.ms_folder_open, stringResource(R.string.space_files_access), stringResource(R.string.space_files_access_sub)) {
                    runCatching {
                        context.startActivity(Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION, Uri.parse("package:" + context.packageName)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                    }
                }
            }
            HorizontalDivider(Modifier.padding(vertical = 8.dp), color = c.outlineVariant.copy(alpha = 0.5f))
            Text(stringResource(R.string.space_prefs_section), style = MaterialTheme.typography.labelLarge, color = c.onSurfaceVariant, modifier = Modifier.padding(vertical = 6.dp))
            Text(stringResource(R.string.space_lang_label), style = MaterialTheme.typography.labelMedium, color = c.onSurfaceVariant)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp), modifier = Modifier.padding(vertical = 4.dp)) {
                listOf("" to stringResource(R.string.space_lang_auto), "fa" to "فارسی", "en" to "EN", "ar" to "العربية", "tr" to "TR", "de" to "DE", "ru" to "RU").forEach { (code, label) ->
                    FilterChip(selected = spaceLang == code, onClick = { spaceLang = code; store.setSpaceLang(space.id, code) }, label = { Text(label) })
                }
            }
            Text(stringResource(R.string.space_tz_label), style = MaterialTheme.typography.labelMedium, color = c.onSurfaceVariant)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp), modifier = Modifier.padding(vertical = 4.dp)) {
                listOf("" to stringResource(R.string.space_tz_auto), "UTC" to "UTC", "Asia/Tehran" to "Tehran", "Europe/Istanbul" to "Istanbul", "Europe/Berlin" to "Berlin", "Asia/Dubai" to "Dubai", "America/New_York" to "NY").forEach { (tz, label) ->
                    FilterChip(selected = spaceTz == tz, onClick = { spaceTz = tz; store.setSpaceTz(space.id, tz) }, label = { Text(label) })
                }
            }
            Text(stringResource(R.string.space_orient_label), style = MaterialTheme.typography.labelMedium, color = c.onSurfaceVariant)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp), modifier = Modifier.padding(vertical = 4.dp)) {
                listOf(0 to stringResource(R.string.space_orient_auto), 1 to stringResource(R.string.space_orient_portrait), 2 to stringResource(R.string.space_orient_landscape)).forEach { (m, label) ->
                    FilterChip(selected = spaceOrient == m, onClick = { spaceOrient = m; store.setSpaceOrientation(space.id, m) }, label = { Text(label) })
                }
            }
            Text(stringResource(R.string.space_font_label), style = MaterialTheme.typography.labelMedium, color = c.onSurfaceVariant)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp), modifier = Modifier.padding(vertical = 4.dp)) {
                listOf(0f to stringResource(R.string.space_font_auto), 0.85f to "85%", 1.0f to "100%", 1.15f to "115%", 1.3f to "130%").forEach { (fs, label) ->
                    FilterChip(selected = kotlin.math.abs(spaceFont - fs) < 0.01f, onClick = { spaceFont = fs; store.setSpaceFontScale(space.id, fs) }, label = { Text(label) })
                }
            }
            HorizontalDivider(Modifier.padding(vertical = 8.dp), color = c.outlineVariant.copy(alpha = 0.5f))
            Text(stringResource(R.string.eng_shared_folders), style = MaterialTheme.typography.labelLarge, color = c.onSurfaceVariant, modifier = Modifier.padding(vertical = 6.dp))
            SwitchLine(R.drawable.ms_folder_open, stringResource(R.string.eng_share_pictures), stringResource(R.string.eng_share_pictures_sub), sharePictures) { sharePictures = it; store.setEngineFlag(top.niunaijun.blackbox.core.env.SpaceUiConfig.FLAG_SHARE_PICTURES, it) }
            SwitchLine(R.drawable.ms_folder_open, stringResource(R.string.eng_share_dcim), stringResource(R.string.eng_share_dcim_sub), shareDcim) { shareDcim = it; store.setEngineFlag(top.niunaijun.blackbox.core.env.SpaceUiConfig.FLAG_SHARE_DCIM, it) }
            SwitchLine(R.drawable.ms_download, stringResource(R.string.eng_share_download), stringResource(R.string.eng_share_download_sub), shareDownload) { shareDownload = it; store.setEngineFlag(top.niunaijun.blackbox.core.env.SpaceUiConfig.FLAG_SHARE_DOWNLOAD, it) }
            Text(stringResource(R.string.space_restart_note), style = MaterialTheme.typography.bodySmall, color = c.onSurfaceVariant, modifier = Modifier.padding(vertical = 6.dp))
            HorizontalDivider(Modifier.padding(vertical = 8.dp), color = c.outlineVariant.copy(alpha = 0.5f))
            OptionRow(R.drawable.ms_location_on, stringResource(R.string.space_fake_loc_title), stringResource(R.string.space_fake_loc_sub)) {
                spaceLocation = true
            }
            OptionRow(R.drawable.ms_power_settings_new, stringResource(R.string.space_freeze_title), stringResource(R.string.space_freeze_sub)) {
                val appCtx = context.applicationContext
                store.launchDetached {
                    val n = store.freezeSpace(space.id)
                    Toast.makeText(appCtx, appCtx.getString(R.string.space_freeze_done, n), Toast.LENGTH_SHORT).show()
                }
            }
            // 1.5: lock every app in this space behind the PIN in one go.
            OptionRow(R.drawable.ms_lock, stringResource(R.string.space_lock_all), stringResource(R.string.space_lock_all_sub)) {
                val appCtx = context.applicationContext
                store.launchDetached {
                    val apps = store.apps.value?.get(space.id).orEmpty()
                    val n = store.lockAll(apps)
                    Toast.makeText(appCtx, appCtx.getString(R.string.space_lock_all_done, n), Toast.LENGTH_SHORT).show()
                }
            }
            // 1.5: empty every app in this space in one go, without removing any of them.
            OptionRow(R.drawable.ms_cleaning_services, stringResource(R.string.space_clear_all), stringResource(R.string.space_clear_all_sub), danger = true) { confirmClearAll = true }
            // 1.10: the per-app "Reset to factory" (data + accounts) for every app in this space at once.
            OptionRow(R.drawable.ms_restart_alt, stringResource(R.string.space_reset_space), stringResource(R.string.space_reset_space_sub), danger = true) {
                if (store.apps.value?.get(space.id).isNullOrEmpty()) Toast.makeText(context, R.string.space_reset_space_empty, Toast.LENGTH_SHORT).show()
                else confirmResetSpace = true
            }
            OptionRow(R.drawable.ms_delete, stringResource(if (space.id == 0) R.string.space_empty_space else R.string.space_delete), stringResource(R.string.space_delete_sub), danger = true) { confirmDelete = true }
        }
    }
    if (spaceLocation) {
        val currentLoc = store.apps.value?.get(space.id)?.firstOrNull()?.fakeLocation
        LocationDialog(currentLoc, onDismiss = { spaceLocation = false }) { ll ->
            spaceLocation = false
            val appCtx = context.applicationContext
            store.launchDetached {
                val n = store.setSpaceFakeLocation(space.id, ll)
                Toast.makeText(appCtx, appCtx.getString(R.string.space_fake_loc_done, n), Toast.LENGTH_SHORT).show()
            }
        }
    }
    pendingRestoreUri?.let { uri ->
        AlertDialog(
            onDismissRequest = { pendingRestoreUri = null },
            icon = { Icon(painterResource(R.drawable.ms_folder_open), null) },
            title = { Text(stringResource(R.string.bk_confirm_title, spaceTitle(space))) },
            text = { Text(stringResource(R.string.bk_confirm_body)) },
            confirmButton = {
                TextButton(onClick = {
                    pendingRestoreUri = null
                    val appCtx = context.applicationContext
                    store.launchDetached {
                        store.setBusy(appCtx.getString(R.string.bk_working_import))
                        val res = try {
                            runCatching {
                                withContext(Dispatchers.IO) {
                                    com.milad.micloner.space.SpaceBackup.import(appCtx, store, space.id, uri)
                                }
                            }
                        } finally {
                            store.setBusy(null)
                        }
                        res.onSuccess {
                            val msg = if (it.skipped == 0) appCtx.getString(R.string.bk_import_done, it.restored)
                            else appCtx.getString(R.string.bk_import_partial, it.restored, it.skipped)
                            Toast.makeText(appCtx, msg, Toast.LENGTH_LONG).show()
                        }.onFailure {
                            Toast.makeText(appCtx, appCtx.getString(R.string.bk_import_failed, it.message ?: it.javaClass.simpleName), Toast.LENGTH_LONG).show()
                        }
                    }
                    onDismiss()
                }) { Text(stringResource(R.string.bk_restore_btn)) }
            },
            dismissButton = { TextButton(onClick = { pendingRestoreUri = null }) { Text(stringResource(R.string.cancel)) } },
        )
    }
    if (confirmClearAll) {
        val apps = store.apps.collectAsState().value?.get(space.id).orEmpty()
        AlertDialog(
            onDismissRequest = { confirmClearAll = false },
            icon = { Icon(painterResource(R.drawable.ms_cleaning_services), null, tint = c.error) },
            title = { Text(stringResource(R.string.space_group_clear_title, apps.size)) },
            text = { Text(stringResource(R.string.space_group_clear_body)) },
            confirmButton = {
                TextButton(onClick = {
                    confirmClearAll = false
                    store.launchDetached {
                        val n = store.clearAll(apps)
                        Toast.makeText(context.applicationContext, context.getString(R.string.space_group_cleared, n), Toast.LENGTH_SHORT).show()
                    }
                    onDismiss()
                }) { Text(stringResource(R.string.space_group_clear), color = c.error) }
            },
            dismissButton = { TextButton(onClick = { confirmClearAll = false }) { Text(stringResource(R.string.cancel)) } },
        )
    }
    if (confirmResetSpace) {
        val count = store.apps.collectAsState().value?.get(space.id).orEmpty().size
        AlertDialog(
            onDismissRequest = { confirmResetSpace = false },
            icon = { Icon(painterResource(R.drawable.ms_restart_alt), null, tint = c.error) },
            title = { Text(stringResource(R.string.space_reset_space_title, spaceTitle(space))) },
            text = { Text(stringResource(R.string.space_reset_space_body, count)) },
            confirmButton = {
                TextButton(onClick = {
                    confirmResetSpace = false
                    // app scope: the sheet closes now; progress and the result show on the space screen
                    store.launchDetached { store.resetSpace(space.id) }
                    onDismiss()
                }) { Text(stringResource(R.string.space_reset_space_go), color = c.error) }
            },
            dismissButton = { TextButton(onClick = { confirmResetSpace = false }) { Text(stringResource(R.string.cancel)) } },
        )
    }
    if (rename) NameDialog(stringResource(R.string.space_rename_space), spaceTitle(space), onDismiss = { rename = false }) { n ->
        rename = false; store.launchDetached { store.renameSpace(space.id, n) }
    }
    if (confirmDelete) AlertDialog(
        onDismissRequest = { confirmDelete = false },
        title = { Text(stringResource(if (space.id == 0) R.string.space_empty_space else R.string.space_delete)) },
        text = { Text(stringResource(R.string.space_delete_confirm, spaceTitle(space))) },
        confirmButton = { TextButton(onClick = { confirmDelete = false; onDismiss(); store.launchDetached { store.deleteSpace(space.id) } }) { Text(stringResource(R.string.space_delete_go), color = c.error) } },
        dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text(stringResource(R.string.cancel)) } },
    )
}

@Composable
private fun SwitchLine(icon: Int, title: String, sub: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    val c = MaterialTheme.colorScheme
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).clickable { onChange(!checked) }.padding(vertical = 10.dp, horizontal = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(painterResource(icon), null, tint = c.onSurfaceVariant, modifier = Modifier.size(22.dp))
        Spacer(Modifier.width(16.dp))
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge)
            Text(sub, style = MaterialTheme.typography.bodySmall, color = c.onSurfaceVariant)
        }
        Spacer(Modifier.width(8.dp))
        Switch(checked = checked, onCheckedChange = onChange)
    }
}

/** Per-app progress of the add queue: icon, stage, progress; success / failure with "View log"; retry. */
@OptIn(ExperimentalMaterial3Api::class, androidx.compose.material3.ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun AddProgressSheet(store: SpaceStore, onDismiss: () -> Unit, onViewLog: (String) -> Unit) {
    val c = MaterialTheme.colorScheme
    val context = LocalContext.current
    val jobs by store.queue.jobs.collectAsState()
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(Modifier.padding(horizontal = 20.dp).padding(bottom = 16.dp).navigationBarsPadding()) {
            val active = jobs.count { !it.stage.finished }
            Text(stringResource(if (active > 0) R.string.queue_title_running else R.string.queue_title_done), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold)
            Text(
                stringResource(R.string.queue_summary, jobs.count { it.stage == com.milad.micloner.space.AddStage.DONE }, jobs.size),
                style = MaterialTheme.typography.bodyMedium, color = c.onSurfaceVariant,
            )
            Spacer(Modifier.height(12.dp))
            if (jobs.isEmpty()) Text(stringResource(R.string.queue_empty), style = MaterialTheme.typography.bodyMedium, color = c.onSurfaceVariant, modifier = Modifier.padding(vertical = 24.dp))
            LazyColumn(Modifier.weight(1f, fill = false), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                items(jobs, key = { it.id }) { j -> JobRow(j, onViewLog = { onViewLog(j.packageName) }, onRetry = { store.queue.retry(j) }, onOpen = {
                    onDismiss(); runCatching { context.startActivity(store.launchIntent(j.packageName, j.userId)) }
                }) }
            }
            Spacer(Modifier.height(12.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                if (jobs.any { it.stage.finished }) TextButton(onClick = { store.queue.clearFinished(); if (store.queue.jobs.value.isEmpty()) onDismiss() }) { Text(stringResource(R.string.queue_clear)) }
                Spacer(Modifier.width(8.dp))
                Button(onClick = onDismiss, shape = CircleShape) { Text(stringResource(if (active > 0) R.string.queue_background else R.string.space_ok)) }
            }
        }
    }
}

@OptIn(androidx.compose.material3.ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun JobRow(j: com.milad.micloner.space.AddJob, onViewLog: () -> Unit, onRetry: () -> Unit, onOpen: () -> Unit) {
    val c = MaterialTheme.colorScheme
    val st = j.stage
    val anim by androidx.compose.animation.core.animateFloatAsState(st.progress, label = "jp")
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(c.surfaceContainerHigh).padding(14.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            val b = j.icon
            if (b != null) Image(b.asImageBitmap(), null, Modifier.size(44.dp).clip(RoundedCornerShape(12.dp)))
            else Box(Modifier.size(44.dp).clip(RoundedCornerShape(12.dp)).background(c.surfaceContainerHighest))
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(j.label, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(
                    stageText(st) + if (st == com.milad.micloner.space.AddStage.DONE && j.finishedAt > j.startedAt && j.startedAt > 0) " · " + "%.1f s".format(java.util.Locale.US, (j.finishedAt - j.startedAt) / 1000f) else "",
                    style = MaterialTheme.typography.bodySmall,
                    color = when (st) { com.milad.micloner.space.AddStage.FAILED -> c.error; com.milad.micloner.space.AddStage.DONE -> c.primary; else -> c.onSurfaceVariant },
                )
            }
            when (st) {
                com.milad.micloner.space.AddStage.DONE -> Icon(painterResource(R.drawable.ms_check), null, tint = c.primary)
                com.milad.micloner.space.AddStage.FAILED -> Icon(painterResource(R.drawable.ms_warning), null, tint = c.error)
                else -> {}
            }
        }
        if (!st.finished) {
            Spacer(Modifier.height(10.dp))
            if (st == com.milad.micloner.space.AddStage.WAITING) androidx.compose.material3.LinearProgressIndicator(progress = { 0f }, modifier = Modifier.fillMaxWidth())
            else androidx.compose.material3.LinearWavyProgressIndicator(progress = { anim }, modifier = Modifier.fillMaxWidth())
        }
        if (st == com.milad.micloner.space.AddStage.FAILED) {
            j.error?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = c.onSurfaceVariant, maxLines = 3, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 6.dp)) }
            Row(Modifier.fillMaxWidth().padding(top = 4.dp), horizontalArrangement = Arrangement.End) {
                if (j.apk == null || j.apk.isFile) TextButton(onClick = onRetry) { Text(stringResource(R.string.launch_retry)) }
                TextButton(onClick = onViewLog) { Text(stringResource(R.string.logs_view)) }
            }
        }
        if (st == com.milad.micloner.space.AddStage.DONE) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) { TextButton(onClick = onOpen) { Text(stringResource(R.string.space_open)) } }
        }
    }
}

@Composable
private fun stageText(s: com.milad.micloner.space.AddStage): String = stringResource(when (s) {
    com.milad.micloner.space.AddStage.WAITING -> R.string.stage_waiting
    com.milad.micloner.space.AddStage.PREPARING -> R.string.stage_preparing
    com.milad.micloner.space.AddStage.VERIFY -> R.string.stage_verify
    com.milad.micloner.space.AddStage.COPY -> R.string.stage_copy
    com.milad.micloner.space.AddStage.REGISTER -> R.string.stage_register
    com.milad.micloner.space.AddStage.DONE -> R.string.stage_done
    com.milad.micloner.space.AddStage.FAILED -> R.string.stage_failed
})


/** 1.11: city shortcuts for the fake location (centre coordinates). */
private data class LocPreset(val name: Int, val lat: Double, val lng: Double)

private val LOCATION_PRESETS = listOf(
    LocPreset(R.string.city_tehran, 35.6892, 51.3890),
    LocPreset(R.string.city_mashhad, 36.2972, 59.6067),
    LocPreset(R.string.city_isfahan, 32.6539, 51.6660),
    LocPreset(R.string.city_shiraz, 29.5918, 52.5837),
    LocPreset(R.string.city_tabriz, 38.0800, 46.2919),
    LocPreset(R.string.city_kish, 26.5326, 53.9802),
    LocPreset(R.string.city_istanbul, 41.0082, 28.9784),
    LocPreset(R.string.city_dubai, 25.2048, 55.2708),
    LocPreset(R.string.city_london, 51.5074, -0.1278),
    LocPreset(R.string.city_paris, 48.8566, 2.3522),
    LocPreset(R.string.city_berlin, 52.5200, 13.4050),
    LocPreset(R.string.city_newyork, 40.7128, -74.0060),
    LocPreset(R.string.city_tokyo, 35.6762, 139.6503),
)

/** "35.68, 51.38" / "35.68,51.38" / "geo:35.68,51.38" / "…@35.68,51.38,15z" -> the two numbers, else null. */
private fun splitPair(v: String): Pair<String, String>? {
    val m = Regex("(-?\\d{1,3}(?:[.٫]\\d+)?)\\s*[,،]\\s*(-?\\d{1,3}(?:[.٫]\\d+)?)").find(v) ?: return null
    if (!v.contains(',') && !v.contains('،')) return null
    return m.groupValues[1].replace('٫', '.') to m.groupValues[2].replace('٫', '.')
}

fun fmtBytes(b: Long): String {
    val u = arrayOf("B", "KB", "MB", "GB")
    var v = b.toDouble(); var i = 0
    while (v >= 1024 && i < u.size - 1) { v /= 1024; i++ }
    return "\u2066" + (if (i == 0) "${b} B" else String.format(java.util.Locale.US, "%.1f %s", v, u[i])) + "\u2069"
}

@Composable
private fun StorageLine(label: String, value: String?, bold: Boolean = false) {
    Row(Modifier.fillMaxWidth().padding(vertical = 3.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(label, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f),
            fontWeight = if (bold) FontWeight.SemiBold else FontWeight.Normal)
        Text(value ?: "…", style = MaterialTheme.typography.bodyMedium, fontWeight = if (bold) FontWeight.SemiBold else FontWeight.Normal)
    }
}

@Composable
private fun CustomizeAppDialog(
    store: SpaceStore,
    app: SpaceApp,
    spaceColorIdx: Int,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    val c = MaterialTheme.colorScheme
    var ringIdx by remember(app.key) { mutableStateOf(app.ringColor) }
    var badge by remember(app.key) { mutableStateOf(app.badge.orEmpty()) }
    var hasCustomIcon by remember(app.key) { mutableStateOf(store.customIconFile(app.userId, app.packageName).isFile) }
    var pendingIconUri by remember(app.key) { mutableStateOf<Uri?>(null) }
    var pendingResetIcon by remember(app.key) { mutableStateOf(false) }
    var previewBmp by remember(app.key) { mutableStateOf<android.graphics.Bitmap?>(app.icon) }

    val iconPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        pendingIconUri = uri
        pendingResetIcon = false
        hasCustomIcon = true
    }

    LaunchedEffect(pendingIconUri, pendingResetIcon) {
        val uri = pendingIconUri
        if (uri != null) {
            val bmp = withContext(Dispatchers.IO) {
                SpaceStore.decodeBoundedBitmap(maxPx = 192) { context.contentResolver.openInputStream(uri) }
            }
            if (bmp != null) {
                previewBmp = bmp
            } else {
                pendingIconUri = null
                hasCustomIcon = store.customIconFile(app.userId, app.packageName).isFile
                Toast.makeText(context, R.string.custom_icon_failed, Toast.LENGTH_SHORT).show()
            }
        } else if (pendingResetIcon) {
            previewBmp = withContext(Dispatchers.IO) {
                runCatching {
                    val pm = context.packageManager
                    val ai = pm.getApplicationInfo(app.packageName, 0)
                    SpaceStore.toBitmap(pm.getApplicationIcon(ai), 144)
                }.getOrNull()
            }
        } else {
            previewBmp = app.icon
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.custom_title)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                Text(stringResource(R.string.custom_sub), style = MaterialTheme.typography.bodySmall, color = c.onSurfaceVariant)
                Spacer(Modifier.height(12.dp))
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    val previewRing = spaceColor(ringIdx ?: spaceColorIdx)
                    Box(Modifier.size(56.dp), contentAlignment = Alignment.Center) {
                        val bmp = previewBmp
                        if (bmp != null) {
                            Image(
                                bmp.asImageBitmap(),
                                null,
                                Modifier.size(52.dp).clip(RoundedCornerShape(14.dp))
                                    .then(if (ringIdx != null) Modifier.padding(2.dp) else Modifier),
                            )
                        }
                        val t = SpaceStore.trimBadge(badge)
                        Box(
                            Modifier.align(Alignment.BottomEnd).height(20.dp)
                                .defaultMinSize(minWidth = 20.dp)
                                .clip(CircleShape)
                                .background(c.surface).padding(2.dp).clip(CircleShape).background(previewRing)
                                .padding(horizontal = if (t != null) 4.dp else 0.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            if (t != null) {
                                Text(t, color = Color.White, style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold, maxLines = 1)
                            } else {
                                Icon(painterResource(R.drawable.ms_layers), null, tint = Color.White, modifier = Modifier.size(11.dp))
                            }
                        }
                    }
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        androidx.compose.material3.FilledTonalButton(
                            onClick = { iconPicker.launch(arrayOf("image/*")) },
                            shape = CircleShape,
                        ) { Text(stringResource(R.string.custom_icon_pick)) }
                        if (hasCustomIcon) {
                            TextButton(onClick = {
                                pendingIconUri = null
                                pendingResetIcon = true
                                hasCustomIcon = false
                            }) { Text(stringResource(R.string.custom_icon_reset)) }
                        }
                    }
                }
                Spacer(Modifier.height(14.dp))
                Text(stringResource(R.string.custom_ring_color), style = MaterialTheme.typography.labelLarge, color = c.onSurfaceVariant)
                Spacer(Modifier.height(8.dp))
                androidx.compose.foundation.lazy.LazyRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    item {
                        FilterChip(
                            selected = ringIdx == null,
                            onClick = { ringIdx = null },
                            label = { Text(stringResource(R.string.custom_ring_default)) },
                        )
                    }
                    itemsIndexed(SpacePalette) { i, col ->
                        Box(
                            Modifier.size(34.dp).clip(CircleShape).background(col).clickable { ringIdx = i },
                            contentAlignment = Alignment.Center,
                        ) {
                            if (ringIdx == i) Icon(painterResource(R.drawable.ms_check), null, tint = Color.White, modifier = Modifier.size(18.dp))
                        }
                    }
                }
                Spacer(Modifier.height(14.dp))
                OutlinedTextField(
                    value = badge,
                    onValueChange = { raw -> badge = SpaceStore.trimBadge(raw) ?: "" },
                    singleLine = true,
                    label = { Text(stringResource(R.string.custom_badge_label)) },
                    placeholder = { Text(stringResource(R.string.custom_badge_hint)) },
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        },
        dismissButton = {
            Row {
                TextButton(onClick = {
                    store.launchDetached {
                        store.setAppearance(app, null, null)
                        store.clearCustomIcon(app)
                    }
                    onDismiss()
                }) { Text(stringResource(R.string.custom_reset_all)) }
                TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) }
            }
        },
        confirmButton = {
            TextButton(onClick = {
                val appCtx = context.applicationContext
                val iconUri = pendingIconUri
                val resetIcon = pendingResetIcon
                val finalRing = ringIdx
                val finalBadge = SpaceStore.trimBadge(badge)
                store.launchDetached {
                    if (iconUri != null) {
                        val ok = store.saveCustomIcon(app, iconUri)
                        if (!ok) Toast.makeText(appCtx, R.string.custom_icon_failed, Toast.LENGTH_SHORT).show()
                    } else if (resetIcon) {
                        store.clearCustomIcon(app)
                    }
                    store.setAppearance(app, finalRing, finalBadge)
                }
                onDismiss()
            }) { Text(stringResource(R.string.custom_save)) }
        },
    )
}
