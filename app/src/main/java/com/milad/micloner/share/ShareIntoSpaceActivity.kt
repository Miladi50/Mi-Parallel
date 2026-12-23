package com.milad.micloner.share

import android.content.ClipData
import android.content.ComponentName
import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.widget.Toast
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.appcompat.app.AppCompatActivity
import androidx.compose.foundation.Image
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricManager.Authenticators.BIOMETRIC_WEAK
import androidx.biometric.BiometricManager.Authenticators.DEVICE_CREDENTIAL
import androidx.biometric.BiometricPrompt
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import com.milad.micloner.MiParallelApp
import com.milad.micloner.R
import com.milad.micloner.core.PinHash
import com.milad.micloner.data.AppSettings
import com.milad.micloner.space.SpaceStore
import com.milad.micloner.ui.components.PinPad
import com.milad.micloner.ui.space.spaceColor
import com.milad.micloner.ui.theme.MiParallelTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import top.niunaijun.blackbox.BlackBoxCore
import top.niunaijun.blackbox.utils.SpaceLog

/**
 * 1.12: "Share to an app in Mi Parallel". The phone's share sheet cannot see the apps in the spaces (the system does
 * not know them), so Mi Parallel is the share target and asks which app in which space should get the item: one row
 * per app × space that accepts it (Telegram · Space 2). The chosen app gets the same intent the share sheet gave us;
 * files of a phone app's provider are copied into Mi Parallel (ShareCopyProvider); MediaStore items keep their read
 * grant, carried to the app's screen by the engine (ActivityStack.carryUriGrants).
 */
class ShareIntoSpaceActivity : AppCompatActivity() {
    data class Target(val pkg: String, val activity: String, val userId: Int, val label: String, val icon: Bitmap?,
                      val spaceTitle: String, val spaceColor: Int, val spaceNumber: Int)

    private var targets by mutableStateOf<List<Target>?>(null)
    private var opening by mutableStateOf<String?>(null)
    private var pinPrompt by mutableStateOf<String?>(null)
    private var pinError by mutableStateOf<String?>(null)
    private var pinVerified = false
    private var pendingAfterPin: (() -> Unit)? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        val app = application as MiParallelApp
        val store = app.space
        val src = intent
        if (store == null || !store.available || src == null || (src.action != Intent.ACTION_SEND && src.action != Intent.ACTION_SEND_MULTIPLE)) {
            Toast.makeText(this, R.string.space_unavailable_short, Toast.LENGTH_LONG).show()
            finish(); return
        }
        lifecycleScope.launch {
            val s = app.graph.settings.settings.first()
            if (s.lockPin != null) {
                pinPrompt = s.lockPin
                pendingAfterPin = { lifecycleScope.launch { targets = withContext(Dispatchers.IO) { findTargets(store, src) } } }
            } else {
                targets = withContext(Dispatchers.IO) { findTargets(store, src) }
            }
        }
        setContent {
            val settings by app.graph.settings.settings.collectAsStateWithLifecycle(AppSettings())
            val themeId by app.graph.v150.theme.collectAsStateWithLifecycle()
            val myThemes by app.graph.v150.myThemes.collectAsStateWithLifecycle()
            MiParallelTheme(settings, themeId, myThemes) {
                val requiredPin = pinPrompt
                if (requiredPin != null) {
                    PinOverlay(requiredPin, onOk = {
                        pinVerified = true
                        pinPrompt = null
                        pinError = null
                        val next = pendingAfterPin
                        pendingAfterPin = null
                        next?.invoke()
                    }, onCancel = { finish() })
                } else {
                    Picker(onDismiss = { if (opening == null) finish() }, onPick = { t -> confirmAndOpen(store, settings.lockPin, src, t) })
                }
            }
        }
    }

    private fun confirmAndOpen(store: SpaceStore, globalPin: String?, src: Intent, t: Target) {
        if (opening != null) return
        if (!store.isLocked(t.pkg, t.userId)) {
            open(src, t)
            return
        }
        val auth = BIOMETRIC_WEAK or DEVICE_CREDENTIAL
        if (BiometricManager.from(this).canAuthenticate(auth) != BiometricManager.BIOMETRIC_SUCCESS) {
            when {
                pinVerified -> open(src, t)
                globalPin != null -> {
                    pinPrompt = globalPin
                    pendingAfterPin = { open(src, t) }
                }
                else -> {
                    Toast.makeText(this, R.string.space_lock_no_screen_lock, Toast.LENGTH_LONG).show()
                    finish()
                }
            }
            return
        }
        val prompt = BiometricPrompt(this, ContextCompat.getMainExecutor(this), object : BiometricPrompt.AuthenticationCallback() {
            override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) { open(src, t) }
            override fun onAuthenticationError(errorCode: Int, errString: CharSequence) {
                // Keep picker open only on cancel; deny launch.
            }
        })
        prompt.authenticate(
            BiometricPrompt.PromptInfo.Builder()
                .setTitle(getString(R.string.space_lock_title))
                .setSubtitle(t.label)
                .setAllowedAuthenticators(auth)
                .build()
        )
    }

    private suspend fun findTargets(store: SpaceStore, src: Intent): List<Target> {
        store.refresh()
        val probe = Intent(src.action).setType(src.type ?: "*/*")
        val out = ArrayList<Target>()
        val spaces = store.spaces.value
        spaces.forEachIndexed { index, s ->
            // the engine answers implicit queries per package only: ask each app of the space
            val ris = store.apps.value?.get(s.id).orEmpty().flatMap { app ->
                runCatching { BlackBoxCore.getBPackageManager().queryIntentActivities(Intent(probe).setPackage(app.packageName), 0, probe.type, s.id) }
                    .getOrNull().orEmpty()
            }
            val seen = HashSet<String>()
            for (ri in ris) {
                val ai = ri.activityInfo ?: continue
                if (ai.packageName == packageName || !seen.add(ai.packageName + "/" + ai.name)) continue
                val app = store.find(ai.packageName, s.id)
                val label = app?.title ?: runCatching { ai.applicationInfo.loadLabel(packageManager).toString() }.getOrDefault(ai.packageName)
                val activityLabel = runCatching { ri.loadLabel(packageManager).toString() }.getOrNull()
                val shown = if (activityLabel != null && activityLabel.isNotBlank() && activityLabel != label) "$label · $activityLabel" else label
                val title = s.name.ifBlank { getString(R.string.space_default_name, s.id + 1) }
                out += Target(ai.packageName, ai.name, s.id, shown, app?.icon, title, s.color, index + 1)
            }
        }
        return out
    }

    private fun open(src: Intent, t: Target) {
        if (opening != null) return
        opening = t.label
        lifecycleScope.launch {
            val ok = withContext(Dispatchers.IO) {
                runCatching {
                    val target = buildTarget(src, t)
                    val reuse = BlackBoxCore.getBActivityManager().startActivity(target, t.userId)
                    SpaceLog.i("share_into", t.pkg, t.userId, "shared ${src.type ?: "?"} (${target.clipData?.itemCount ?: 0} item(s)) to ${t.activity}" + if (reuse > 0) " (existing task $reuse)" else "")
                    if (reuse > 0) withContext(Dispatchers.Main) { bringToFront(reuse) }
                    true
                }.getOrElse { e -> SpaceLog.e("share_into", t.pkg, t.userId, "share failed", e); false }
            }
            if (!ok) Toast.makeText(this@ShareIntoSpaceActivity, R.string.share_failed, Toast.LENGTH_LONG).show()
            // keep this screen (and the share sheet's read grant) alive until the app's screen holds its own grant
            delay(if (ok) 4000 else 0)
            finish()
        }
    }

    private fun isBlockedHostAuthority(authority: String): Boolean {
        val norm = authority.substringAfterLast('@').substringBefore(':').lowercase(java.util.Locale.ROOT)
        val hostPkg = packageName.lowercase(java.util.Locale.ROOT)
        val copyAuth = ShareCopyProvider.authority(this).lowercase(java.util.Locale.ROOT)
        if (norm == copyAuth) return false
        return norm == hostPkg || norm.startsWith("$hostPkg.")
    }

    /**
     * The intent for the chosen app: the share sheet's intent, with every shared file of a phone app's provider
     * copied into Mi Parallel (ShareCopyProvider) - the app in the space cannot reach the phone app's provider, and
     * when that app is in the space too, its authority would point at the space's copy. MediaStore items stay as
     * they are (the space reaches MediaStore; the read grant is carried by the engine). Host-private authorities
     * (e.g. FileProvider reports/update APKs) are strictly refused to prevent confused-deputy exfiltration.
     */
    private fun buildTarget(src: Intent, t: Target): Intent {
        ShareCopyProvider.prune(this)
        val copied = HashMap<Uri, Uri>()
        var readOnlyOnly = false
        val copyAuth = ShareCopyProvider.authority(this).lowercase(java.util.Locale.ROOT)
        fun map(u: Uri): Uri? {
            val scheme = u.scheme?.lowercase(java.util.Locale.ROOT)
            val auth = u.authority
            if (scheme == "content" && auth != null && isBlockedHostAuthority(auth)) {
                SpaceLog.w("share_into", t.pkg, t.userId, "blocked host-private URI authority: $auth", null)
                readOnlyOnly = true
                return null
            }
            val normAuth = auth?.substringAfterLast('@')?.substringBefore(':')?.lowercase(java.util.Locale.ROOT)
            if (scheme != "content" || normAuth == null || normAuth == "media" || normAuth == copyAuth) return u
            copied[u]?.let { return it }
            val c = ShareCopyProvider.copyIn(this, u, src.type)
            if (c == null) {
                SpaceLog.w("share_into", t.pkg, t.userId, "could not copy $auth item, passing it as is", null)
                readOnlyOnly = true
                return u
            }
            copied[u] = c
            readOnlyOnly = true
            return c
        }
        val target = Intent(src.action)
        target.type = src.type
        src.extras?.let { raw ->
            val safe = Bundle(raw)
            val drop = safe.keySet().filter {
                it == Intent.EXTRA_STREAM || it.startsWith("_B_|") || it.startsWith("_Black_|") || it.startsWith("com.milad.")
            }
            drop.forEach { safe.remove(it) }
            target.putExtras(safe)
        }
        val uris = ArrayList<Uri>()
        if (src.action == Intent.ACTION_SEND) {
            streamOf(src)?.let { s ->
                val m = map(s)
                if (m != null) { uris += m; target.putExtra(Intent.EXTRA_STREAM, m) }
            }
        } else {
            streamsOf(src)?.let { l ->
                val m = ArrayList(l.mapNotNull { map(it) })
                uris += m
                if (m.isNotEmpty()) target.putParcelableArrayListExtra(Intent.EXTRA_STREAM, m)
            }
        }
        var clip: ClipData? = null
        val srcClip = src.clipData
        if (srcClip != null) {
            for (k in 0 until srcClip.itemCount) {
                val it0 = srcClip.getItemAt(k)
                val item = if (it0.uri != null) {
                    val mapped = map(it0.uri) ?: continue
                    ClipData.Item(it0.text, null, mapped)
                } else {
                    if (it0.text == null && it0.htmlText == null) continue
                    ClipData.Item(it0.text, it0.htmlText)
                }
                clip = clip?.also { it.addItem(item) } ?: ClipData(srcClip.description, item)
            }
        } else {
            for (u in uris) clip = clip?.also { it.addItem(ClipData.Item(u)) } ?: ClipData("share", arrayOf(src.type ?: "*/*"), ClipData.Item(u))
        }
        if (clip != null) target.clipData = clip
        target.component = ComponentName(t.pkg, t.activity)
        val grantFlags = if (readOnlyOnly || copied.isNotEmpty()) {
            src.flags and Intent.FLAG_GRANT_READ_URI_PERMISSION
        } else {
            src.flags and (Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
        }
        target.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or grantFlags)
        if (clip != null) target.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        if (copied.isNotEmpty()) SpaceLog.i("share_into", t.pkg, t.userId, "copied ${copied.size} file(s) from the phone app's provider into Mi Parallel")
        return target
    }

    private fun bringToFront(taskId: Int) {
        runCatching {
            val am = getSystemService(android.app.ActivityManager::class.java)
            val t = am.appTasks.firstOrNull { (if (Build.VERSION.SDK_INT >= 29) it.taskInfo?.taskId else @Suppress("DEPRECATION") it.taskInfo?.id) == taskId }
            if (t != null) t.moveToFront() else am.moveTaskToFront(taskId, 0)
        }
    }

    @Suppress("DEPRECATION")
    private fun streamOf(i: Intent): Uri? =
        if (Build.VERSION.SDK_INT >= 33) i.getParcelableExtra(Intent.EXTRA_STREAM, Uri::class.java) else i.getParcelableExtra(Intent.EXTRA_STREAM)

    @Suppress("DEPRECATION")
    private fun streamsOf(i: Intent): List<Uri>? =
        if (Build.VERSION.SDK_INT >= 33) i.getParcelableArrayListExtra(Intent.EXTRA_STREAM, Uri::class.java) else i.getParcelableArrayListExtra(Intent.EXTRA_STREAM)

    @OptIn(ExperimentalMaterial3Api::class)
    @Composable
    private fun PinOverlay(stored: String, onOk: () -> Unit, onCancel: () -> Unit) {
        val wrong = stringResource(R.string.lock_wrong_pin)
        ModalBottomSheet(onDismissRequest = onCancel, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
            Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 12.dp).navigationBarsPadding(), horizontalAlignment = Alignment.CenterHorizontally) {
                PinPad(
                    title = stringResource(R.string.lock_enter_pin),
                    subtitle = stringResource(R.string.share_title),
                    length = 4,
                    error = pinError,
                    onSubmit = { pin -> if (PinHash.verify(pin, stored)) { onOk(); true } else { pinError = wrong; false } },
                )
            }
        }
    }

    @OptIn(ExperimentalMaterial3Api::class)
    @Composable
    private fun Picker(onDismiss: () -> Unit, onPick: (Target) -> Unit) {
        val c = MaterialTheme.colorScheme
        ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
            Column(Modifier.padding(horizontal = 20.dp).padding(bottom = 16.dp).navigationBarsPadding()) {
                Text(stringResource(R.string.share_title), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold)
                Text(stringResource(R.string.share_sub), style = MaterialTheme.typography.bodyMedium, color = c.onSurfaceVariant)
                Spacer(Modifier.height(12.dp))
                val list = targets
                val op = opening
                when {
                    op != null -> Row(Modifier.fillMaxWidth().padding(vertical = 24.dp), horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically) {
                        CircularProgressIndicator(Modifier.size(22.dp), strokeWidth = 2.dp)
                        Spacer(Modifier.width(12.dp))
                        Text(stringResource(R.string.share_opening, op), style = MaterialTheme.typography.bodyMedium)
                    }
                    list == null -> Box(Modifier.fillMaxWidth().padding(vertical = 32.dp), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
                    list.isEmpty() -> Text(stringResource(R.string.share_none), style = MaterialTheme.typography.bodyMedium, color = c.onSurfaceVariant, modifier = Modifier.padding(vertical = 24.dp))
                    else -> LazyColumn(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        items(list, key = { it.userId.toString() + "/" + it.pkg + "/" + it.activity }) { t -> TargetRow(t) { onPick(t) } }
                    }
                }
            }
        }
    }

    @Composable
    private fun TargetRow(t: Target, onClick: () -> Unit) {
        val c = MaterialTheme.colorScheme
        val tint = spaceColor(t.spaceColor)
        Row(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(c.surfaceContainerLow).clickable(onClick = onClick).padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box {
                if (t.icon != null) Image(t.icon.asImageBitmap(), null, Modifier.size(44.dp).clip(RoundedCornerShape(12.dp)))
                else Icon(painterResource(R.drawable.ms_apps), null, Modifier.size(44.dp), tint = c.onSurfaceVariant)
                Box(Modifier.align(Alignment.BottomEnd).size(18.dp).clip(CircleShape).background(tint), contentAlignment = Alignment.Center) {
                    Text(t.spaceNumber.toString(), style = MaterialTheme.typography.labelSmall, color = androidx.compose.ui.graphics.Color.White)
                }
            }
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f)) {
                Text(t.label, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(t.spaceTitle, style = MaterialTheme.typography.bodySmall, color = tint, maxLines = 1)
            }
            Icon(painterResource(R.drawable.ms_send_to_mobile), null, tint = c.onSurfaceVariant, modifier = Modifier.size(20.dp))
        }
    }
}
