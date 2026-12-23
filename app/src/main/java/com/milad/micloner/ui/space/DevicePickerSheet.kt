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
import androidx.compose.foundation.layout.Box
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

    var attempt by remember { mutableStateOf(0) }
    val loadState by produceState(if (DeviceCatalog.loaded) 1 else 0, attempt) {
        value = if (DeviceCatalog.loaded) 1 else 0
        if (!DeviceCatalog.loaded) {
            val ok = withContext(Dispatchers.IO) { DeviceCatalog.load(context) }
            value = if (ok) 1 else -1
        }
    }
    val loaded = loadState == 1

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

            if (loadState == -1) {
                Column(Modifier.padding(vertical = 24.dp)) {
                    Text(stringResource(R.string.space_device_load_failed), style = MaterialTheme.typography.bodyMedium, color = c.error)
                    Spacer(Modifier.height(8.dp))
                    TextButton(onClick = { attempt++ }) { Text(stringResource(R.string.launch_retry)) }
                }
                return@Column
            }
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
                            leading = { BrandBadge(b, 40) },
                            title = brandLook(b).name,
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
                            leading = { BrandBadge(m.brand, 34) },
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
private fun PickRow(icon: Int, title: String, subtitle: String, selected: Boolean, chevron: Boolean = false, leading: (@Composable () -> Unit)? = null, onClick: () -> Unit) {
    val c = MaterialTheme.colorScheme
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).clickable(onClick = onClick).padding(horizontal = 8.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (leading != null) {
            Box(contentAlignment = Alignment.BottomEnd) {
                leading()
                if (selected) Box(Modifier.size(18.dp).clip(androidx.compose.foundation.shape.CircleShape).background(c.surface).padding(2.dp)
                    .clip(androidx.compose.foundation.shape.CircleShape).background(c.primary), contentAlignment = Alignment.Center) {
                    Icon(painterResource(R.drawable.ms_check), null, tint = c.onPrimary, modifier = Modifier.size(11.dp))
                }
            }
        } else {
            Icon(painterResource(if (selected) R.drawable.ms_check else icon), null, tint = if (selected) c.primary else c.onSurfaceVariant, modifier = Modifier.size(22.dp))
        }
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge, color = if (selected) c.primary else c.onSurface, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(subtitle, style = MaterialTheme.typography.bodySmall, color = c.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        if (chevron) Text("›", style = MaterialTheme.typography.titleLarge, color = c.onSurfaceVariant)
    }
}


/**
 * 1.11: brand look in the device picker — the same scheme as Mi Cloner's picker (the user's own app): brand colour and a
 * monochrome logo where an openly licensed one exists (Simple Icons, CC0-1.0, res/drawable/ic_brand_*.xml, copied from
 * Mi Cloner), otherwise a styled lettermark.
 */
data class BrandLook(val name: String, val mono: String, val color: androidx.compose.ui.graphics.Color, val onColor: androidx.compose.ui.graphics.Color = androidx.compose.ui.graphics.Color.White, val logo: Int? = null)

fun brandLook(key: String): BrandLook {
    val C = { v: Long -> androidx.compose.ui.graphics.Color(v) }
    return when (key) {
        "Samsung" -> BrandLook("Samsung", "S", C(0xFF1428A0), logo = R.drawable.ic_brand_samsung)
        "Xiaomi" -> BrandLook("Xiaomi", "mi", C(0xFFFF6900), logo = R.drawable.ic_brand_xiaomi)
        "Redmi" -> BrandLook("Redmi", "R", C(0xFFE4002B))
        "POCO", "Poco" -> BrandLook("POCO", "P", C(0xFFFFD600), C(0xFF1A1A1A))
        "Huawei" -> BrandLook("Huawei", "HW", C(0xFFCF0A2C), logo = R.drawable.ic_brand_huawei)
        "Google" -> BrandLook("Google Pixel", "G", C(0xFF4285F4), logo = R.drawable.ic_brand_google)
        "Nokia" -> BrandLook("Nokia", "N", C(0xFF005AFF), logo = R.drawable.ic_brand_nokia)
        "HMD" -> BrandLook("HMD", "hmd", C(0xFF00205B))
        "Honor" -> BrandLook("Honor", "H", C(0xFF00A3E0), logo = R.drawable.ic_brand_honor)
        "OnePlus" -> BrandLook("OnePlus", "1+", C(0xFFEB0028), logo = R.drawable.ic_brand_oneplus)
        "Oppo", "OPPO" -> BrandLook("OPPO", "O", C(0xFF008F5A), logo = R.drawable.ic_brand_oppo)
        "Vivo", "vivo" -> BrandLook("vivo", "v", C(0xFF415FFF), logo = R.drawable.ic_brand_vivo)
        "iQOO" -> BrandLook("iQOO", "iQ", C(0xFF1F2A44))
        "Realme", "realme" -> BrandLook("realme", "r", C(0xFFFFC915), C(0xFF1C1E2B))
        "Motorola" -> BrandLook("Motorola", "M", C(0xFF0058A3), logo = R.drawable.ic_brand_motorola)
        "Nothing" -> BrandLook("Nothing", "( )", C(0xFF111111))
        "Tecno", "TECNO" -> BrandLook("TECNO", "T", C(0xFF0D47A1))
        "Infinix" -> BrandLook("Infinix", "X", C(0xFF00C853), C(0xFF0B1F12))
        "itel" -> BrandLook("itel", "it", C(0xFFE53935))
        "Sony" -> BrandLook("Sony", "SO", C(0xFF26282E), logo = R.drawable.ic_brand_sony)
        "Asus", "ASUS" -> BrandLook("Asus", "A", C(0xFF00539B), logo = R.drawable.ic_brand_asus)
        "ZTE" -> BrandLook("ZTE", "Z", C(0xFF008ED3))
        "nubia" -> BrandLook("nubia · REDMAGIC", "n", C(0xFFD7262C))
        else -> BrandLook(key, key.take(1), C(0xFF3B3F4E))
    }
}

@Composable
fun BrandBadge(key: String, size: Int = 40) {
    val look = brandLook(key)
    Box(
        Modifier.size(size.dp).clip(androidx.compose.foundation.shape.CircleShape)
            .background(androidx.compose.ui.graphics.Brush.linearGradient(listOf(look.color, look.color.copy(alpha = 0.78f)))),
        contentAlignment = Alignment.Center,
    ) {
        if (look.logo != null) {
            Icon(painterResource(look.logo), contentDescription = look.name, tint = look.onColor, modifier = Modifier.size((size * 0.56f).dp))
        } else {
            Text(look.mono, color = look.onColor, fontWeight = androidx.compose.ui.text.font.FontWeight.Black,
                fontSize = androidx.compose.ui.unit.TextUnit(size * (if (look.mono.length > 2) 0.26f else 0.36f), androidx.compose.ui.unit.TextUnitType.Sp),
                style = MaterialTheme.typography.titleMedium.copy(textDirection = androidx.compose.ui.text.style.TextDirection.Ltr), maxLines = 1)
        }
    }
}
