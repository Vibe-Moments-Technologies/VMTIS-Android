package ru.vibemoments.vmtis.design

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Apps
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Update
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import coil.request.ImageRequest
import ru.vibemoments.vmtis.catalog.AndroidRelease
import ru.vibemoments.vmtis.catalog.Channel
import ru.vibemoments.vmtis.catalog.IconRefresh
import ru.vibemoments.vmtis.core.UpdateStatus
import ru.vibemoments.vmtis.ui.AppRowUi

/** App icon tile tinted from the feed's tintColor when available. */
@Composable
fun AppIconTile(release: AndroidRelease, size: androidx.compose.ui.unit.Dp = 56.dp) {
    if (release.packageName == ru.vibemoments.vmtis.BuildConfig.APPLICATION_ID) {
        VmtisMark(size)
        return
    }
    val tint = release.tintColor?.let { runCatching { Color(0xFF000000L or it.toLong(16)) }.getOrNull() }
    val bg = tint ?: MaterialTheme.colorScheme.primaryContainer
    val fg = if (tint != null) Color.White else MaterialTheme.colorScheme.onPrimaryContainer
    Box(
        modifier = Modifier
            .size(size)
            .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(size * 0.24f))
            .clip(RoundedCornerShape(size * 0.24f))
            .background(bg),
        contentAlignment = Alignment.Center,
    ) {
        if (release.iconUrl != null) {
            val context = LocalContext.current
            // Decode once at the largest displayed size, including on the catalog screen.
            val pixels = with(LocalDensity.current) { 88.dp.roundToPx() }
            val request = remember(context, release.iconUrl, pixels) {
                ImageRequest.Builder(context).data(release.iconUrl).memoryCacheKey(release.iconUrl).size(pixels).build()
            }
            key(IconRefresh.revisions.collectAsState().value[release.iconUrl]) {
                AsyncImage(
                    model = request,
                    contentDescription = null,
                    modifier = Modifier.size(size),
                    contentScale = androidx.compose.ui.layout.ContentScale.Crop,
                )
            }
        } else {
            Icon(
                Icons.Filled.Apps,
                contentDescription = null,
                tint = fg,
                modifier = Modifier.size(size * 0.52f),
            )
        }
    }
}

internal fun AndroidRelease.cleanName() = name.replace(Regex("""(?i)\s*\((stable|beta|dev|preview)\)$"""), "")
internal fun AndroidRelease.summary() = description?.substringBefore("\n\nКанал:")?.trim()?.takeIf { it.isNotBlank() }

@Composable
fun VmtisAppCard(row: AppRowUi, onOpen: () -> Unit) {
    val info = row.app.byChannel[Channel.STABLE] ?: row.app.byChannel.values.first()
    val colors = MaterialTheme.colorScheme
    val type = MaterialTheme.typography
    VmtisCard(onClick = onOpen) {
        Row(Modifier.fillMaxWidth().padding(18.dp), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            AppIconTile(info, 60.dp)
            Column(Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(info.cleanName(), style = type.titleLarge, modifier = Modifier.weight(1f))
                    Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null, tint = colors.onSurfaceVariant)
                }
                info.summary()?.let {
                    Text(it, Modifier.padding(top = 5.dp), style = type.bodyMedium,
                        color = colors.onSurfaceVariant, maxLines = 3, overflow = TextOverflow.Ellipsis)
                }
                if (row.installed != null) {
                    val update = row.status == UpdateStatus.UPDATE_AVAILABLE &&
                        (row.release?.minSdk ?: 1) <= android.os.Build.VERSION.SDK_INT
                    val tint = if (update) colors.primary else colors.tertiary
                    Row(Modifier.padding(top = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                        Icon(if (update) Icons.Filled.Update else Icons.Filled.CheckCircle, null, Modifier.size(16.dp), tint)
                        Spacer(Modifier.width(6.dp))
                        Text(if (update) "Есть обновление" else "Установлено", style = type.labelMedium, color = tint)
                    }
                }
            }
        }
    }
}
