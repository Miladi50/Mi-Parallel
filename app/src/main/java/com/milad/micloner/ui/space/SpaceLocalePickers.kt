package com.milad.micloner.ui.space

import androidx.compose.foundation.clickable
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
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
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
import com.milad.micloner.R
import java.util.Locale
import java.util.TimeZone
import kotlin.math.abs

/** One selectable language for a parallel space. */
data class SpaceLanguageOption(val tag: String, val nativeName: String, val englishName: String)

val SPACE_LANGUAGES: List<SpaceLanguageOption> = listOf(
    SpaceLanguageOption("fa", "فارسی", "Persian"),
    SpaceLanguageOption("en", "English", "English"),
    SpaceLanguageOption("en-GB", "English (UK)", "English (United Kingdom)"),
    SpaceLanguageOption("ar", "العربية", "Arabic"),
    SpaceLanguageOption("tr", "Türkçe", "Turkish"),
    SpaceLanguageOption("ku", "کوردی", "Kurdish"),
    SpaceLanguageOption("az", "Azərbaycan", "Azerbaijani"),
    SpaceLanguageOption("ps", "پښتو", "Pashto"),
    SpaceLanguageOption("ur", "اردو", "Urdu"),
    SpaceLanguageOption("de", "Deutsch", "German"),
    SpaceLanguageOption("fr", "Français", "French"),
    SpaceLanguageOption("es", "Español", "Spanish"),
    SpaceLanguageOption("it", "Italiano", "Italian"),
    SpaceLanguageOption("pt", "Português", "Portuguese"),
    SpaceLanguageOption("pt-BR", "Português (Brasil)", "Portuguese (Brazil)"),
    SpaceLanguageOption("ru", "Русский", "Russian"),
    SpaceLanguageOption("uk", "Українська", "Ukrainian"),
    SpaceLanguageOption("pl", "Polski", "Polish"),
    SpaceLanguageOption("nl", "Nederlands", "Dutch"),
    SpaceLanguageOption("sv", "Svenska", "Swedish"),
    SpaceLanguageOption("no", "Norsk", "Norwegian"),
    SpaceLanguageOption("da", "Dansk", "Danish"),
    SpaceLanguageOption("fi", "Suomi", "Finnish"),
    SpaceLanguageOption("cs", "Čeština", "Czech"),
    SpaceLanguageOption("sk", "Slovenčina", "Slovak"),
    SpaceLanguageOption("ro", "Română", "Romanian"),
    SpaceLanguageOption("hu", "Magyar", "Hungarian"),
    SpaceLanguageOption("bg", "Български", "Bulgarian"),
    SpaceLanguageOption("el", "Ελληνικά", "Greek"),
    SpaceLanguageOption("he", "עברית", "Hebrew"),
    SpaceLanguageOption("hi", "हिन्दी", "Hindi"),
    SpaceLanguageOption("bn", "বাংলা", "Bengali"),
    SpaceLanguageOption("pa", "ਪੰਜਾਬੀ", "Punjabi"),
    SpaceLanguageOption("uz", "Oʻzbek", "Uzbek"),
    SpaceLanguageOption("kk", "Қазақ", "Kazakh"),
    SpaceLanguageOption("zh-CN", "简体中文", "Chinese (Simplified)"),
    SpaceLanguageOption("zh-TW", "繁體中文", "Chinese (Traditional)"),
    SpaceLanguageOption("ja", "日本語", "Japanese"),
    SpaceLanguageOption("ko", "한국어", "Korean"),
    SpaceLanguageOption("id", "Bahasa Indonesia", "Indonesian"),
    SpaceLanguageOption("ms", "Bahasa Melayu", "Malay"),
    SpaceLanguageOption("th", "ไทย", "Thai"),
    SpaceLanguageOption("vi", "Tiếng Việt", "Vietnamese"),
    SpaceLanguageOption("tl", "Tagalog", "Filipino"),
    SpaceLanguageOption("sw", "Kiswahili", "Swahili"),
)

private val POPULAR_TZ_IDS = listOf(
    "Asia/Tehran",
    "UTC",
    "Asia/Dubai",
    "Europe/Istanbul",
    "Europe/Berlin",
    "Europe/London",
    "Europe/Paris",
    "Europe/Moscow",
    "America/New_York",
    "America/Los_Angeles",
    "America/Toronto",
    "Asia/Tokyo",
    "Asia/Shanghai",
    "Asia/Singapore",
)

private data class TimeZoneEntry(
    val id: String,
    val city: String,
    val offsetLabel: String,
    val offsetMs: Int,
    val popular: Boolean,
)

private fun formatOffset(ms: Int): String {
    val sign = if (ms >= 0) "+" else "-"
    val totalMin = abs(ms) / 60_000
    val h = totalMin / 60
    val m = totalMin % 60
    return String.format(Locale.US, "UTC%s%02d:%02d", sign, h, m)
}

private fun buildTimeZoneList(): List<TimeZoneEntry> {
    val now = System.currentTimeMillis()
    val popularSet = POPULAR_TZ_IDS.toSet()
    val ids = TimeZone.getAvailableIDs()
        .asSequence()
        .filter { id ->
            id == "UTC" || (id.contains('/') && !id.startsWith("Etc/") && !id.startsWith("SystemV/") && !id.startsWith("US/"))
        }
        .distinct()
        .toList()

    return ids.map { id ->
        val tz = TimeZone.getTimeZone(id)
        val off = tz.getOffset(now)
        val city = if (id == "UTC") "UTC" else id.substringAfterLast('/').replace('_', ' ')
        TimeZoneEntry(
            id = id,
            city = city,
            offsetLabel = formatOffset(off),
            offsetMs = off,
            popular = id in popularSet,
        )
    }.sortedWith(compareBy<TimeZoneEntry>({ it.offsetMs }, { it.city.lowercase(Locale.US) }))
}

@Composable
fun spaceLanguageLabel(tag: String): String {
    if (tag.isBlank()) return stringResource(R.string.space_lang_auto)
    val opt = SPACE_LANGUAGES.firstOrNull { it.tag.equals(tag, ignoreCase = true) }
    return opt?.let { "${it.nativeName} · \u2066${it.tag}\u2069" } ?: "\u2066$tag\u2069"
}

@Composable
fun spaceTimeZoneLabel(tzId: String): String {
    if (tzId.isBlank()) return stringResource(R.string.space_tz_auto)
    val now = remember { System.currentTimeMillis() }
    val off = remember(tzId) { formatOffset(TimeZone.getTimeZone(tzId).getOffset(now)) }
    val city = if (tzId == "UTC") "UTC" else tzId.substringAfterLast('/').replace('_', ' ')
    return "\u2066$city · $off\u2069"
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LanguagePickerSheet(
    current: String,
    onDismiss: () -> Unit,
    onPick: (String) -> Unit,
) {
    val c = MaterialTheme.colorScheme
    var query by remember { mutableStateOf("") }
    val filtered = remember(query) {
        val q = query.trim()
        if (q.isEmpty()) SPACE_LANGUAGES
        else SPACE_LANGUAGES.filter {
            it.nativeName.contains(q, ignoreCase = true) ||
                it.englishName.contains(q, ignoreCase = true) ||
                it.tag.contains(q, ignoreCase = true)
        }
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
    ) {
        Column(
            Modifier
                .fillMaxHeight(0.82f)
                .padding(horizontal = 20.dp)
                .navigationBarsPadding(),
        ) {
            Text(
                stringResource(R.string.space_lang_label),
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.SemiBold,
            )
            Spacer(Modifier.height(4.dp))
            Text(
                stringResource(R.string.picker_lang_hint),
                style = MaterialTheme.typography.bodySmall,
                color = c.onSurfaceVariant,
            )
            Spacer(Modifier.height(12.dp))
            OutlinedTextField(
                value = query,
                onValueChange = { query = it },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
                placeholder = { Text(stringResource(R.string.picker_search_lang)) },
                leadingIcon = { Icon(painterResource(R.drawable.ms_search), null) },
                shape = CircleShape,
            )
            Spacer(Modifier.height(8.dp))
            LazyColumn(
                modifier = Modifier.weight(1f),
                contentPadding = PaddingValues(bottom = 16.dp),
            ) {
                if (query.isBlank()) {
                    item(key = "default") {
                        PickerRow(
                            title = stringResource(R.string.space_lang_auto),
                            subtitle = stringResource(R.string.picker_follow_system),
                            selected = current.isBlank(),
                            onClick = { onPick("") },
                        )
                        HorizontalDivider(Modifier.padding(vertical = 4.dp), color = c.outlineVariant.copy(alpha = 0.5f))
                    }
                }
                items(filtered, key = { it.tag }) { lang ->
                    PickerRow(
                        title = lang.nativeName,
                        subtitle = "\u2066${lang.englishName} · ${lang.tag}\u2069",
                        selected = current.equals(lang.tag, ignoreCase = true),
                        onClick = { onPick(lang.tag) },
                    )
                }
                if (filtered.isEmpty()) {
                    item(key = "empty") {
                        Text(
                            stringResource(R.string.picker_no_results),
                            style = MaterialTheme.typography.bodyMedium,
                            color = c.onSurfaceVariant,
                            modifier = Modifier.padding(vertical = 24.dp, horizontal = 8.dp),
                        )
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TimeZonePickerSheet(
    current: String,
    onDismiss: () -> Unit,
    onPick: (String) -> Unit,
) {
    val c = MaterialTheme.colorScheme
    var query by remember { mutableStateOf("") }
    val allZones = remember { buildTimeZoneList() }
    val popular = remember(allZones) {
        POPULAR_TZ_IDS.mapNotNull { id -> allZones.firstOrNull { it.id == id } }
    }
    val filtered = remember(query, allZones) {
        val q = query.trim()
        if (q.isEmpty()) allZones
        else allZones.filter {
            it.id.contains(q, ignoreCase = true) ||
                it.city.contains(q, ignoreCase = true) ||
                it.offsetLabel.contains(q, ignoreCase = true)
        }
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
    ) {
        Column(
            Modifier
                .fillMaxHeight(0.85f)
                .padding(horizontal = 20.dp)
                .navigationBarsPadding(),
        ) {
            Text(
                stringResource(R.string.space_tz_label),
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.SemiBold,
            )
            Spacer(Modifier.height(4.dp))
            Text(
                stringResource(R.string.picker_tz_count, allZones.size),
                style = MaterialTheme.typography.bodySmall,
                color = c.onSurfaceVariant,
            )
            Spacer(Modifier.height(12.dp))
            OutlinedTextField(
                value = query,
                onValueChange = { query = it },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
                placeholder = { Text(stringResource(R.string.picker_search_tz)) },
                leadingIcon = { Icon(painterResource(R.drawable.ms_search), null) },
                shape = CircleShape,
            )
            Spacer(Modifier.height(8.dp))
            LazyColumn(
                modifier = Modifier.weight(1f),
                contentPadding = PaddingValues(bottom = 16.dp),
            ) {
                if (query.isBlank()) {
                    item(key = "default") {
                        PickerRow(
                            title = stringResource(R.string.space_tz_auto),
                            subtitle = stringResource(R.string.picker_follow_system),
                            selected = current.isBlank(),
                            onClick = { onPick("") },
                        )
                    }
                    item(key = "popular_hdr") {
                        Text(
                            stringResource(R.string.picker_popular),
                            style = MaterialTheme.typography.labelLarge,
                            color = c.primary,
                            modifier = Modifier.padding(start = 8.dp, end = 8.dp, top = 12.dp, bottom = 4.dp),
                        )
                    }
                    items(popular, key = { "pop_" + it.id }) { tz ->
                        PickerRow(
                            title = tz.city,
                            subtitle = "\u2066${tz.id} · ${tz.offsetLabel}\u2069",
                            selected = current == tz.id,
                            onClick = { onPick(tz.id) },
                        )
                    }
                    item(key = "all_hdr") {
                        HorizontalDivider(Modifier.padding(vertical = 8.dp), color = c.outlineVariant.copy(alpha = 0.5f))
                        Text(
                            stringResource(R.string.picker_all_zones),
                            style = MaterialTheme.typography.labelLarge,
                            color = c.onSurfaceVariant,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                        )
                    }
                }
                items(filtered, key = { it.id }) { tz ->
                    PickerRow(
                        title = tz.city,
                        subtitle = "\u2066${tz.id} · ${tz.offsetLabel}\u2069",
                        selected = current == tz.id,
                        onClick = { onPick(tz.id) },
                    )
                }
                if (filtered.isEmpty()) {
                    item(key = "empty") {
                        Text(
                            stringResource(R.string.picker_no_results),
                            style = MaterialTheme.typography.bodyMedium,
                            color = c.onSurfaceVariant,
                            modifier = Modifier.padding(vertical = 24.dp, horizontal = 8.dp),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun PickerRow(
    title: String,
    subtitle: String,
    selected: Boolean,
    onClick: () -> Unit,
) {
    val c = MaterialTheme.colorScheme
    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(
                title,
                style = MaterialTheme.typography.bodyLarge,
                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                color = if (selected) c.primary else c.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = c.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        if (selected) {
            Spacer(Modifier.width(8.dp))
            Icon(
                painterResource(R.drawable.ms_check),
                contentDescription = null,
                tint = c.primary,
                modifier = Modifier.size(20.dp),
            )
        }
    }
}
