package ru.vibemoments.vmtis.design

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.SystemUpdateAlt
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.SystemUpdateAlt
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularWavyProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearWavyProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp

enum class VmtisTab(
    val title: String,
    val filled: ImageVector,
    val outlined: ImageVector,
) {
    HOME("Главная", Icons.Filled.Home, Icons.Outlined.Home),
    UPDATES("Обновления", Icons.Filled.SystemUpdateAlt, Icons.Outlined.SystemUpdateAlt),
    SETTINGS("Другое", Icons.Filled.Settings, Icons.Outlined.Settings),
}

@Composable
fun VmtisFloatingDock(
    current: VmtisTab,
    updateCount: Int,
    onSelect: (VmtisTab) -> Unit,
    modifier: Modifier = Modifier,
) {
    androidx.compose.material3.NavigationBar(
        modifier = modifier, containerColor = MaterialTheme.colorScheme.surfaceContainerLowest, tonalElevation = 0.dp,
    ) {
        VmtisTab.entries.forEach { tab ->
            val selected = current == tab
            NavigationBarItem(
                selected = selected,
                onClick = { onSelect(tab) },
                icon = {
                    androidx.compose.material3.BadgedBox(badge = {
                        if (tab == VmtisTab.UPDATES && updateCount > 0) {
                            androidx.compose.material3.Badge(containerColor = Color(0xFFD62236), contentColor = Color.White) {
                                Text(updateCount.toString())
                            }
                        }
                    }) { Icon(if (selected) tab.filled else tab.outlined, null) }
                },
                label = { Text(tab.title) },
                colors = androidx.compose.material3.NavigationBarItemDefaults.colors(
                    indicatorColor = MaterialTheme.colorScheme.primaryContainer,
                    selectedTextColor = MaterialTheme.colorScheme.primary,
                    selectedIconColor = MaterialTheme.colorScheme.onPrimaryContainer,
                ),
            )
        }
    }
}

/** Brand-mark tile echoing Krasava's app icon language. */
@Composable
fun VmtisMark(size: androidx.compose.ui.unit.Dp = 40.dp) {
    Box(Modifier.size(size).clip(RoundedCornerShape(size * 0.28f))) {
        androidx.compose.foundation.Image(
            androidx.compose.ui.res.painterResource(ru.vibemoments.vmtis.R.drawable.vmtis_ocean),
            contentDescription = null, modifier = Modifier.matchParentSize(),
        )
        androidx.compose.foundation.Image(
            androidx.compose.ui.res.painterResource(ru.vibemoments.vmtis.R.drawable.vmtis_mark),
            contentDescription = null, modifier = Modifier.matchParentSize(),
        )
    }
}

/** Screen heading with semantic heading marker, card-free editorial voice. */
@Composable
fun VmtisScreenTitle(
    title: String,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
) {
    Column(modifier = modifier.fillMaxWidth()) {
        Text(
            title,
            style = MaterialTheme.typography.headlineLarge,
            color = MaterialTheme.colorScheme.onBackground,
            modifier = Modifier.semantics { heading() },
        )
        if (subtitle != null) {
            Text(
                subtitle,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 2.dp),
            )
        }
    }
}

/** Section label above a group of cards (from Krasava's SettingsGroup). */
@Composable
fun VmtisSectionLabel(
    title: String,
    modifier: Modifier = Modifier,
) {
    Text(
        title,
        style = MaterialTheme.typography.titleSmall,
        fontWeight = FontWeight.SemiBold,
        color = MaterialTheme.colorScheme.primary,
        modifier = modifier
            .fillMaxWidth()
            .semantics { heading() }
            .padding(start = 4.dp, bottom = 6.dp),
    )
}

/** An always-visible single choice. The indicator moves without resizing the labels. */
@Composable
fun ChoiceStrip(
    labels: List<String>,
    selected: Int,
    enabled: Boolean = true,
    onSelect: (Int) -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val position by animateFloatAsState(selected.toFloat(), tween(160), label = "selection")
    Box(Modifier.fillMaxWidth().clip(MaterialTheme.shapes.large).background(colors.surfaceContainer).padding(4.dp)) {
        Row(Modifier.fillMaxWidth().selectableGroup().height(IntrinsicSize.Min).drawBehind {
            val width = size.width / labels.size
            val index = if (layoutDirection == LayoutDirection.Ltr) position else labels.lastIndex - position
            drawRoundRect(colors.surfaceContainerLowest, Offset(index * width, 0f),
                Size(width, size.height), CornerRadius(12.dp.toPx()))
        }) {
            labels.forEachIndexed { index, label ->
                val active = index == selected
                val color by animateColorAsState(
                    if (active) colors.primary else colors.onSurfaceVariant, tween(120), label = "label",
                )
                Box(
                    Modifier.weight(1f).fillMaxHeight().heightIn(min = 48.dp)
                        .clip(MaterialTheme.shapes.medium)
                        .selectable(active, enabled, Role.RadioButton) { if (!active) onSelect(index) }
                        .padding(vertical = 8.dp, horizontal = 3.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        if (active && androidx.compose.ui.platform.LocalDensity.current.fontScale <= 1.15f) {
                            Icon(Icons.Filled.Check, null, Modifier.size(16.dp), tint = color)
                            Spacer(Modifier.width(4.dp))
                        }
                        Text(label, style = MaterialTheme.typography.labelLarge, color = color,
                            textAlign = TextAlign.Center, fontWeight = if (active) FontWeight.Bold else FontWeight.Medium)
                    }
                }
            }
        }
    }
}

/** Card shell with consistent surface and expressive radius. */
@Composable
fun VmtisCard(
    modifier: Modifier = Modifier,
    onClick: (() -> Unit)? = null,
    content: @Composable () -> Unit,
) {
    val colors = CardDefaults.cardColors(
        containerColor = MaterialTheme.colorScheme.surfaceContainerLowest,
    )
    if (onClick != null) {
        Card(
            onClick = onClick,
            modifier = modifier.fillMaxWidth(),
            shape = MaterialTheme.shapes.large,
            colors = colors,
        ) { content() }
    } else {
        Card(
            modifier = modifier.fillMaxWidth(),
            shape = MaterialTheme.shapes.large,
            colors = colors,
        ) { content() }
    }
}

/** Settings row adapted from Krasava's SettingsPageScaffold + Compose-Settings tiles. */
@Composable
fun VmtisSettingsTile(
    icon: ImageVector,
    title: String,
    subtitle: String? = null,
    checked: Boolean? = null,
    enabled: Boolean = true,
    onCheckedChange: (Boolean) -> Unit = {},
    onClick: (() -> Unit)? = null,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .then(when {
                checked != null -> Modifier.toggleable(checked, enabled, Role.Switch, onValueChange = onCheckedChange)
                onClick != null -> Modifier.clickable(onClick = onClick)
                else -> Modifier
            })
            .padding(horizontal = 16.dp, vertical = 13.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, null, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(23.dp))
        Spacer(Modifier.width(16.dp))
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurface)
            if (subtitle != null) {
                Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        Spacer(Modifier.width(10.dp))
        if (checked != null) {
            Switch(checked = checked, onCheckedChange = null, enabled = enabled)
        } else if (onClick != null) {
            Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

/** Beautiful empty / error / loading state inspired by Jetcaster + Accrescent ErrorBox. */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun VmtisStatePanel(
    icon: ImageVector,
    title: String,
    description: String,
    actionLabel: String? = null,
    onAction: (() -> Unit)? = null,
    loading: Boolean = false,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 24.dp, vertical = 48.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Box(
            modifier = Modifier
                .size(80.dp)
                .clip(RoundedCornerShape(26.dp))
                .background(MaterialTheme.colorScheme.primaryContainer),
            contentAlignment = Alignment.Center,
        ) {
            if (loading) {
                CircularWavyProgressIndicator(modifier = Modifier.size(44.dp))
            } else {
                Icon(icon, contentDescription = null, tint = MaterialTheme.colorScheme.onPrimaryContainer, modifier = Modifier.size(36.dp))
            }
        }
        Text(title, style = MaterialTheme.typography.titleLarge, textAlign = TextAlign.Center)
        Text(
            description,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
        )
        if (actionLabel != null && onAction != null) {
            Spacer(Modifier.height(4.dp))
            Button(onClick = onAction) { Text(actionLabel) }
        }
    }
}

/** Linear wavy progress for APK download (M3E). */
@Composable
fun VmtisDownloadProgress(fraction: Float, label: String, modifier: Modifier = Modifier) {
    Column(modifier = modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        LinearWavyProgressIndicator(progress = { fraction.coerceIn(0f, 1f) }, modifier = Modifier.fillMaxWidth())
        Text(label, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

/** Primary / tonal action buttons sized per M3E. */
@Composable
fun VmtisPrimaryButton(text: String, onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true) {
    Button(
        onClick = onClick,
        enabled = enabled,
        modifier = modifier.heightIn(min = 52.dp),
        contentPadding = PaddingValues(horizontal = 24.dp),
        shape = RoundedCornerShape(16.dp),
    ) { Text(text, style = MaterialTheme.typography.labelLarge, textAlign = TextAlign.Center) }
}

@Composable
fun VmtisTonalButton(text: String, onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true) {
    FilledTonalButton(
        onClick = onClick,
        enabled = enabled,
        modifier = modifier.heightIn(min = 52.dp),
        contentPadding = PaddingValues(horizontal = 20.dp),
        shape = RoundedCornerShape(16.dp),
    ) { Text(text, style = MaterialTheme.typography.labelLarge, textAlign = TextAlign.Center) }
}

@Composable
fun VmtisOutlinedButton(text: String, onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true) {
    OutlinedButton(
        onClick = onClick,
        enabled = enabled,
        modifier = modifier.heightIn(min = 52.dp),
        contentPadding = PaddingValues(horizontal = 20.dp),
        shape = RoundedCornerShape(16.dp),
    ) { Text(text, style = MaterialTheme.typography.labelLarge, textAlign = TextAlign.Center) }
}
