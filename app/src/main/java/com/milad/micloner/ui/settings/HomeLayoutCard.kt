package com.milad.micloner.ui.settings

import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.milad.micloner.MiParallelApp
import com.milad.micloner.R
import com.milad.micloner.space.LAYOUT_CARDS
import com.milad.micloner.space.LAYOUT_GRID
import com.milad.micloner.ui.components.SectionCard
import com.milad.micloner.ui.space.spaceColor

/** 1.11: Settings → Appearance → Home layout: the app grid (default) or every space as a card. */
@Composable
fun HomeLayoutCard() {
    val store = (LocalContext.current.applicationContext as MiParallelApp).space ?: return
    val layout by store.homeLayout.collectAsState()
    SectionCard(stringResource(R.string.layout_title), icon = R.drawable.ms_view_agenda) {
        Text(stringResource(R.string.layout_desc), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Spacer(Modifier.height(12.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            LayoutTile(stringResource(R.string.layout_grid), stringResource(R.string.layout_grid_sub), layout == LAYOUT_GRID, Modifier.weight(1f),
                onClick = { store.setHomeLayout(LAYOUT_GRID) }) { GridPreview() }
            LayoutTile(stringResource(R.string.layout_cards), stringResource(R.string.layout_cards_sub), layout == LAYOUT_CARDS, Modifier.weight(1f),
                onClick = { store.setHomeLayout(LAYOUT_CARDS) }) { CardsPreview() }
        }
    }
}

@Composable
private fun LayoutTile(title: String, sub: String, selected: Boolean, modifier: Modifier, onClick: () -> Unit, preview: @Composable () -> Unit) {
    val c = MaterialTheme.colorScheme
    val border by animateColorAsState(if (selected) c.primary else c.outlineVariant, label = "layoutBorder")
    Column(
        modifier.clip(RoundedCornerShape(22.dp)).border(if (selected) 2.dp else 1.dp, border, RoundedCornerShape(22.dp))
            .background(if (selected) c.primaryContainer.copy(alpha = 0.35f) else c.surfaceContainerLow)
            .clickable(onClick = onClick).padding(10.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(Modifier.fillMaxWidth().height(116.dp).clip(RoundedCornerShape(14.dp)).background(c.surface).padding(8.dp)) { preview() }
        Spacer(Modifier.height(8.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (selected) {
                Box(Modifier.size(18.dp).clip(CircleShape).background(c.primary), contentAlignment = Alignment.Center) {
                    Icon(painterResource(R.drawable.ms_check), null, tint = c.onPrimary, modifier = Modifier.size(12.dp))
                }
                Spacer(Modifier.width(6.dp))
            }
            Text(title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center)
        }
        Text(sub, style = MaterialTheme.typography.bodySmall, color = c.onSurfaceVariant, textAlign = TextAlign.Center, maxLines = 2)
    }
}

@Composable
private fun GridPreview() {
    val c = MaterialTheme.colorScheme
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            Box(Modifier.width(30.dp).height(10.dp).clip(CircleShape).background(spaceColor(0)))
            Box(Modifier.width(30.dp).height(10.dp).clip(CircleShape).background(c.surfaceContainerHighest))
        }
        repeat(3) { r ->
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                repeat(4) { k -> Box(Modifier.size(16.dp).clip(RoundedCornerShape(5.dp)).background(spaceColor(r * 4 + k + 6).copy(alpha = 0.75f))) }
            }
        }
    }
}

@Composable
private fun CardsPreview() {
    val c = MaterialTheme.colorScheme
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        repeat(3) { r ->
            Row(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp)).background(c.surfaceContainerHigh).padding(5.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(Modifier.size(12.dp).clip(RoundedCornerShape(4.dp)).background(spaceColor(r)), contentAlignment = Alignment.Center) {
                    Text("${r + 1}", color = Color.White, style = MaterialTheme.typography.labelSmall.copy(fontSize = MaterialTheme.typography.labelSmall.fontSize * 0.6f))
                }
                Spacer(Modifier.width(5.dp))
                repeat(3 - r % 2) { k -> Box(Modifier.padding(end = 3.dp).size(11.dp).clip(RoundedCornerShape(3.dp)).background(spaceColor(k + 7 + r).copy(alpha = 0.7f))) }
            }
        }
    }
}
