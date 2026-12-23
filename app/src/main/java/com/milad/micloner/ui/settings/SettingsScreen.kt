package com.milad.micloner.ui.settings

import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.BackHandler
import androidx.appcompat.app.AppCompatDelegate
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.painter.BitmapPainter
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.core.os.LocaleListCompat
import com.milad.micloner.BuildConfigShim
import com.milad.micloner.R
import com.milad.micloner.core.Notifications
import com.milad.micloner.core.PinHash
import com.milad.micloner.core.update.SelfUpdate
import com.milad.micloner.core.update.SelfUpdater
import com.milad.micloner.data.AppSettings
import com.milad.micloner.ui.LocalGraph
import com.milad.micloner.ui.WhatsNew
import com.milad.micloner.ui.components.SectionCard
import com.milad.micloner.ui.components.SetPinFlow
import com.milad.micloner.ui.components.SwitchRow
import com.milad.micloner.ui.components.navClearance
import com.milad.micloner.ui.theme.LocalMiExtras
import com.milad.micloner.ui.theme.LocalMiLayout
import kotlinx.coroutines.launch

private data class Category(val key: String, val icon: Int, val title: Int, val sub: Int)

private val CATEGORIES = listOf(
    Category("appearance", R.drawable.ms_palette, R.string.set_appearance, R.string.set_appearance_sub),
    Category("security", R.drawable.ms_lock, R.string.set_security, R.string.set_security_sub),
    Category("permissions", R.drawable.ms_checklist, R.string.pc_title, R.string.pc_settings_sub),
    Category("notifications", R.drawable.ms_notifications, R.string.set_notifications, R.string.set_notifications_sub),
    Category("updates", R.drawable.ms_system_update, R.string.set_updates, R.string.set_updates_sub),
    Category("logs", R.drawable.ms_description, R.string.logs_title, R.string.set_logs_sub),
    Category("about", R.drawable.ms_info, R.string.set_about, R.string.set_about_sub),
)

/** Settings: categories, each opening one page with all of its settings. */
@Composable
fun SettingsScreen(settings: AppSettings, onOpenLogs: () -> Unit, onOpenPermissions: () -> Unit = {}) {
    val c = MaterialTheme.colorScheme
    val glow = LocalMiExtras.current.glow
    var page by rememberSaveable { mutableStateOf<String?>(null) }
    BackHandler(page != null) { page = null }
    AnimatedContent(page, transitionSpec = { fadeIn() togetherWith fadeOut() }, label = "settingsPage") { pg ->
        Column(
            Modifier.fillMaxSize().background(Brush.verticalGradient(0f to glow, 0.35f to c.background))
                .verticalScroll(rememberScrollState())
                .windowInsetsPadding(WindowInsets.statusBars)
                .padding(horizontal = 16.dp).padding(bottom = navClearance()),
            verticalArrangement = Arrangement.spacedBy(LocalMiLayout.current.sp(14.dp)),
        ) {
            if (pg == null) {
                Text(stringResource(R.string.settings_title), style = MaterialTheme.typography.displaySmall, modifier = Modifier.padding(top = 28.dp, start = 8.dp, end = 8.dp, bottom = 4.dp))
                Column(Modifier.clip(MaterialTheme.shapes.large), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    CATEGORIES.forEach { cat ->
                        CategoryRow(cat) { when (cat.key) { "logs" -> onOpenLogs(); "permissions" -> onOpenPermissions(); else -> page = cat.key } }
                    }
                }
            } else {
                Row(Modifier.padding(top = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = { page = null }) { Icon(painterResource(R.drawable.ms_arrow_back), stringResource(R.string.back)) }
                    Text(stringResource(CATEGORIES.first { it.key == pg }.title), style = MaterialTheme.typography.headlineSmall)
                }
                when (pg) {
                    "appearance" -> AppearancePage(settings)
                    "security" -> SecurityPage(settings)
                    "notifications" -> NotificationsPage()
                    "updates" -> UpdatesPage(settings)
                    "about" -> AboutPage()
                }
            }
        }
    }
}

@Composable
private fun CategoryRow(cat: Category, onClick: () -> Unit) {
    val c = MaterialTheme.colorScheme
    Row(
        Modifier.fillMaxWidth().background(c.surfaceContainerLow).clickable(onClick = onClick).padding(horizontal = 18.dp, vertical = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(40.dp).clip(RoundedCornerShape(14.dp)).background(c.primaryContainer.copy(alpha = 0.75f)), contentAlignment = Alignment.Center) {
            Icon(painterResource(cat.icon), null, tint = c.onPrimaryContainer, modifier = Modifier.size(21.dp))
        }
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Text(stringResource(cat.title), style = MaterialTheme.typography.titleMedium)
            Text(stringResource(cat.sub), style = MaterialTheme.typography.bodySmall, color = c.onSurfaceVariant)
        }
        Icon(painterResource(R.drawable.ms_chevron_right), null, tint = c.onSurfaceVariant)
    }
}

@Composable
private fun AppearancePage(settings: AppSettings) {
    val graph = LocalGraph.current
    val scope = rememberCoroutineScope()
    HomeLayoutCard()
    AppearancePreviewCard(settings)
    ThemeStudioCard(settings.dynamicColor && Build.VERSION.SDK_INT >= 31) { scope.launch { graph.settings.setDynamic(false) } }
    LayoutStyleCard()
    ReadabilityCard()
    TextSizeCard()
    SectionCard(stringResource(R.string.settings_language), icon = R.drawable.ms_language) {
        val appLocales = AppCompatDelegate.getApplicationLocales()
        val shown = if (!appLocales.isEmpty) appLocales[0]?.language.orEmpty() else LocalConfiguration.current.locales[0]?.language.orEmpty()
        val effective = if (shown.startsWith("fa")) "fa" else "en"
        val langs = listOf("fa" to R.string.lang_fa, "en" to R.string.lang_en)
        SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
            langs.forEachIndexed { i, (tag, res) ->
                SegmentedButton(
                    selected = effective == tag,
                    onClick = { if (effective != tag || appLocales.isEmpty) AppCompatDelegate.setApplicationLocales(LocaleListCompat.forLanguageTags(tag)) },
                    shape = SegmentedButtonDefaults.itemShape(i, langs.size),
                ) { Text(stringResource(res)) }
            }
        }
        TextButton(onClick = { AppCompatDelegate.setApplicationLocales(LocaleListCompat.getEmptyLocaleList()) }) { Text(stringResource(R.string.lang_system)) }
    }
    ResetAppearanceRow()
}

@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
private fun SecurityPage(settings: AppSettings) {
    val graph = LocalGraph.current
    val scope = rememberCoroutineScope()
    val c = MaterialTheme.colorScheme
    var pinDialog by remember { mutableStateOf(false) }
    // null | "change" | "remove"
    var confirmAction by remember { mutableStateOf<String?>(null) }
    SectionCard(stringResource(R.string.lock_section), icon = R.drawable.ms_lock) {
        Text(stringResource(R.string.lock_settings_desc), style = MaterialTheme.typography.bodyMedium, color = c.onSurfaceVariant)
        Spacer(Modifier.height(12.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilledTonalButton(onClick = {
                if (settings.lockPin != null) confirmAction = "change" else pinDialog = true
            }, shape = CircleShape) {
                Icon(painterResource(R.drawable.ms_key), null, Modifier.size(18.dp)); Spacer(Modifier.width(6.dp))
                Text(stringResource(if (settings.lockPin == null) R.string.lock_set_pin else R.string.lock_change_pin))
            }
            if (settings.lockPin != null) TextButton(onClick = { confirmAction = "remove" }) {
                Text(stringResource(R.string.lock_remove_pin))
            }
        }
    }
    if (settings.lockPin != null) {
        SectionCard(stringResource(R.string.lock_auto_title), icon = R.drawable.ms_lock) {
            Text(stringResource(R.string.lock_auto_desc), style = MaterialTheme.typography.bodyMedium, color = c.onSurfaceVariant)
            Spacer(Modifier.height(10.dp))
            val opts = listOf(
                0 to R.string.lock_auto_off,
                -1 to R.string.lock_auto_now,
                60 to R.string.lock_auto_1m,
                300 to R.string.lock_auto_5m,
            )
            androidx.compose.foundation.layout.FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                opts.forEach { (sec, labelRes) ->
                    androidx.compose.material3.FilterChip(
                        selected = settings.autoLockSec == sec,
                        onClick = { scope.launch { graph.settings.setAutoLockSec(sec) } },
                        label = { Text(stringResource(labelRes)) },
                    )
                }
            }
        }
    }
    SectionCard(stringResource(R.string.set_app_lock_space), icon = R.drawable.ms_shield_lock) {
        Text(stringResource(R.string.set_app_lock_space_desc), style = MaterialTheme.typography.bodyMedium, color = c.onSurfaceVariant)
    }
    val currentHash = settings.lockPin
    val pendingAction = confirmAction
    if (pendingAction != null && currentHash != null) AlertDialog(
        onDismissRequest = { confirmAction = null },
        confirmButton = {},
        dismissButton = { TextButton(onClick = { confirmAction = null }) { Text(stringResource(R.string.cancel)) } },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                com.milad.micloner.ui.components.VerifiedPinPad(
                    stored = currentHash,
                    title = stringResource(R.string.lock_confirm_current),
                    length = 4,
                    onUpgrade = if (pendingAction == "remove") null else { newHash -> graph.scope.launch { graph.settings.setLockPin(newHash) } },
                    onVerified = {
                        val act = pendingAction
                        confirmAction = null
                        if (act == "remove") {
                            scope.launch { graph.settings.setLockPin(null) }
                        } else {
                            pinDialog = true
                        }
                    },
                )
            }
        },
    )
    if (pinDialog) AlertDialog(
        onDismissRequest = { pinDialog = false },
        confirmButton = {},
        dismissButton = { TextButton(onClick = { pinDialog = false }) { Text(stringResource(R.string.cancel)) } },
        text = {
            SetPinFlow(stringResource(R.string.lock_choose_pin), stringResource(R.string.lock_confirm_pin), stringResource(R.string.lock_mismatch)) { pin ->
                pinDialog = false
                scope.launch {
                    val hash = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) { PinHash.make(pin) }
                    graph.settings.setLockPin(hash)
                }
            }
        },
    )
}

@Composable
private fun NotificationsPage() {
    val ctx = LocalContext.current
    val c = MaterialTheme.colorScheme
    SectionCard(stringResource(R.string.set_notifications), icon = R.drawable.ms_notifications) {
        Text(stringResource(R.string.set_notifications_desc), style = MaterialTheme.typography.bodyMedium, color = c.onSurfaceVariant)
        Spacer(Modifier.height(8.dp))
        Text(
            stringResource(if (Notifications.canPost(ctx)) R.string.set_notifications_on else R.string.set_notifications_off),
            style = MaterialTheme.typography.labelLarge, color = if (Notifications.canPost(ctx)) c.primary else c.error,
        )
        Spacer(Modifier.height(10.dp))
        FilledTonalButton(onClick = {
            runCatching {
                ctx.startActivity(
                    if (Build.VERSION.SDK_INT >= 26) Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, ctx.packageName)
                    else Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:" + ctx.packageName))
                )
            }
        }, shape = CircleShape) { Text(stringResource(R.string.set_notifications_open)) }
    }
}

@Composable
private fun UpdatesPage(settings: AppSettings) {
    val graph = LocalGraph.current
    val scope = rememberCoroutineScope()
    val ctx = LocalContext.current
    val c = MaterialTheme.colorScheme
    val st by SelfUpdater.state.collectAsState()
    SectionCard(stringResource(R.string.set_updates), icon = R.drawable.ms_system_update) {
        SwitchRow(stringResource(R.string.set_update_checks), stringResource(R.string.set_update_checks_sub), settings.updateChecks, { v -> scope.launch { graph.settings.setUpdateChecks(v) } })
        Spacer(Modifier.height(8.dp))
        Text(
            when (val s = st) {
                SelfUpdater.State.Checking -> stringResource(R.string.upd_checking)
                SelfUpdater.State.UpToDate -> stringResource(R.string.upd_up_to_date, BuildConfigShim.versionName(ctx))
                is SelfUpdater.State.Available -> stringResource(R.string.upd_available, s.release.version)
                is SelfUpdater.State.Downloading -> stringResource(R.string.upd_downloading, (s.fraction * 100).toInt())
                is SelfUpdater.State.Installing -> stringResource(R.string.upd_installing)
                is SelfUpdater.State.Failed -> stringResource(R.string.upd_failed, s.reason)
                SelfUpdater.State.Idle -> stringResource(R.string.upd_current, BuildConfigShim.versionName(ctx))
            },
            style = MaterialTheme.typography.bodyMedium, color = c.onSurfaceVariant,
        )
        Spacer(Modifier.height(10.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilledTonalButton(onClick = { scope.launch { SelfUpdater.check(graph, manual = true) } }, enabled = st != SelfUpdater.State.Checking, shape = CircleShape) {
                Text(stringResource(R.string.upd_check_now))
            }
            TextButton(onClick = { runCatching { ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(SelfUpdate.RELEASES_PAGE))) } }) { Text(stringResource(R.string.upd_releases)) }
        }
        Spacer(Modifier.height(8.dp))
        Text(stringResource(R.string.net_mi_body), style = MaterialTheme.typography.bodySmall, color = c.onSurfaceVariant)
    }
}

@Composable
private fun AboutPage() {
    val ctx = LocalContext.current
    val c = MaterialTheme.colorScheme
    var licenses by remember { mutableStateOf(false) }
    SectionCard(null) {
        Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
            val icon = remember {
                runCatching { com.milad.micloner.space.SpaceStore.toBitmap(ctx.packageManager.getApplicationIcon(ctx.packageName), 288).asImageBitmap() }.getOrNull()
            }
            if (icon != null) Image(BitmapPainter(icon), null, Modifier.size(96.dp).clip(RoundedCornerShape(28.dp)))
            Spacer(Modifier.height(12.dp))
            Text(stringResource(R.string.app_name), style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.SemiBold)
            Text(stringResource(R.string.about_version, BuildConfigShim.versionName(ctx), BuildConfigShim.versionCode(ctx).toInt()), style = MaterialTheme.typography.bodyMedium, color = c.onSurfaceVariant)
            Spacer(Modifier.height(10.dp))
            Text(stringResource(R.string.about_tagline), style = MaterialTheme.typography.bodyMedium, textAlign = TextAlign.Center, color = c.onSurface)
        }
    }
    SectionCard(stringResource(R.string.set_about), icon = R.drawable.ms_info) {
        LinkRow(R.drawable.ms_auto_awesome, stringResource(R.string.wn_title)) { WhatsNew.open.value = true }
        LinkRow(R.drawable.ms_code, stringResource(R.string.about_source)) { runCatching { ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://github.com/" + SelfUpdate.REPO))) } }
        LinkRow(R.drawable.ms_gavel, stringResource(R.string.about_licenses)) { licenses = true }
        Spacer(Modifier.height(6.dp))
        Text(stringResource(R.string.about_privacy), style = MaterialTheme.typography.bodySmall, color = c.onSurfaceVariant)
    }
    if (licenses) AlertDialog(
        onDismissRequest = { licenses = false },
        title = { Text(stringResource(R.string.about_licenses)) },
        text = { Text(stringResource(R.string.about_licenses_body), style = MaterialTheme.typography.bodySmall, modifier = Modifier.verticalScroll(rememberScrollState())) },
        confirmButton = { TextButton(onClick = { licenses = false }) { Text(stringResource(R.string.space_ok)) } },
    )
}

@Composable
private fun LinkRow(icon: Int, title: String, onClick: () -> Unit) {
    val c = MaterialTheme.colorScheme
    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).clickable(onClick = onClick).padding(vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(painterResource(icon), null, tint = c.primary, modifier = Modifier.size(22.dp))
        Spacer(Modifier.width(14.dp))
        Text(title, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
        Icon(painterResource(R.drawable.ms_chevron_right), null, tint = c.onSurfaceVariant)
    }
}
