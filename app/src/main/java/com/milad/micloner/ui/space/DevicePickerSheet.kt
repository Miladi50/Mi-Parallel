package com.milad.micloner.ui.space

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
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
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.platform.LocalContext
import com.milad.micloner.R
import com.milad.micloner.space.DeviceCatalog
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * The per-app "device profile" picker: pick the phone a guest app should believe it is running on.
 *
 * Two levels, because the catalogue carries 939 real models across 23 brands: brands first, then that brand's
 * models, with a search box that cuts straight across everything. "Real device" at the top turns the spoof off.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DevicePickerSheet(current: String, onDismiss: () -> Unit, onPick: (DeviceCatalog.Model?) -> Unit) {
    val c = MaterialTheme.colorScheme
    val context = LocalContext.current
    var query by remember { mutableStateOf("") }
    var brand by remember { mutableStateOf<String?>(null) }
    val currentName = DeviceCatalog.displayOf(current)

    val loaded by produceState(DeviceCatalog.loaded) {
        if (!DeviceCatalog.loaded) withContext(Dispatchers.IO) { DeviceCatalog.load(context) }
        value = DeviceCatalog.loaded
    }

    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(Modifier.fillMaxHeight(0.92f).padding(horizontal = 20.dp)) {
            Text(stringResource(R.string.space_device_pick), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold)
            Spacer(Modifier.height(4.dp))
            Text(stringResource(R.string.space_device_note), style = MaterialTheme.typography.bodySmall, color = c.onSurfaceVariant)
            Spacer(Modifier.height(12.dp))
            OutlinedTextField(
                value = query, onValueChange = { query = it; if (it.isNotBlank()) brand = null }, singleLine = true,
                modifier = Modifier.fillMaxWidth(), shape = CircleShape,
                placeholder = { Text(stringResource(R.string.space_device_search)) },
                leadingIcon = { Icon(painterResource(R.drawable.ms_search), null) },
            )
            Spacer(Modifier.height(8.dp))

            if (!loaded) {
                Text(stringResource(R.string.space_device_loading), style = MaterialTheme.typography.bodyMedium, color = c.onSurfaceVariant, modifier = Modifier.padding(vertical = 24.dp))
                return@Column
            }

            val results = remember(query, loaded) { if (query.isBlank()) emptyList() else DeviceCatalog.search(query) }
            val models = remember(brand, query, loaded) {
                when {
                    query.isNotBlank() -> results
                    brand != null -> DeviceCatalog.models(brand!!)
                    else -> emptyList()
                }
            }

            LazyColumn(Modifier.weight(1f), contentPadding = PaddingValues(vertical = 4.dp)) {
                if (query.isBlank() && brand == null) {
                    item {
                        PickRow(
                            icon = R.drawable.ms_smartphone,
                            title = stringResource(R.string.space_device_real),
                            subtitle = stringResource(R.string.space_device_real_sub),
                            selected = currentName == null,
                        ) { onPick(null) }
                        HorizontalDivider(color = c.outlineVariant.copy(alpha = 0.4f))
                    }
                    items(DeviceCatalog.brands) { b ->
                        PickRow(
                            icon = R.drawable.ms_public,
                            title = b,
                            subtitle = stringResource(R.string.space_device_count, DeviceCatalog.models(b).size),
                            selected = currentName?.startsWith("$b ") == true,
                            chevron = true,
                        ) { brand = b }
                    }
                } else {
                    if (brand != null) {
                        item {
                            TextButton(onClick = { brand = null }) { Text("‹ " + stringResource(R.string.space_device_pick)) }
                        }
                    }
                    if (models.isEmpty()) {
                        item { Text(stringResource(R.string.space_device_none), color = c.onSurfaceVariant, modifier = Modifier.padding(vertical = 16.dp)) }
                    }
                    items(models, key = { it.brand + "/" + it.model }) { m ->
                        PickRow(
                            icon = R.drawable.ms_smartphone,
                            title = if (query.isBlank()) m.name else "${m.brand} ${m.name}",
                            subtitle = m.subtitle,
                            selected = currentName == "${m.brand} ${m.name}",
                        ) { onPick(m) }
                    }
                }
            }
            TextButton(onClick = onDismiss, modifier = Modifier.fillMaxWidth().navigationBarsPadding()) { Text(stringResource(R.string.cancel)) }
        }
    }
}

@Composable
private fun PickRow(icon: Int, title: String, subtitle: String, selected: Boolean, chevron: Boolean = false, onClick: () -> Unit) {
    val c = MaterialTheme.colorScheme
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).clickable(onClick = onClick).padding(horizontal = 8.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(painterResource(if (selected) R.drawable.ms_check else icon), null, tint = if (selected) c.primary else c.onSurfaceVariant, modifier = Modifier.size(22.dp))
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge, color = if (selected) c.primary else c.onSurface, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(subtitle, style = MaterialTheme.typography.bodySmall, color = c.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        if (chevron) Text("›", style = MaterialTheme.typography.titleLarge, color = c.onSurfaceVariant)
    }
}
