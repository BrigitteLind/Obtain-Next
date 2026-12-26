package dev.bikram.obtainnext.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.bikram.obtainnext.data.CustomIconStore
import dev.bikram.obtainnext.data.InstalledIconCache
import dev.bikram.obtainnext.data.TrackedApp
import dev.bikram.obtainnext.data.rememberRemoteImage
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.squircle.squircleBackground
import top.yukonga.miuix.kmp.squircle.squircleClip
import top.yukonga.miuix.kmp.theme.MiuixTheme

private val AppIconCorner = 16.dp

/**
 * Resolves the icon that should be shown for [app]: custom icon > installed launcher icon >
 * remote iconUrl. The custom icon is observed through [CustomIconStore.versions], so setting or
 * resetting an icon refreshes every caller (lists, detail header, color extraction) immediately.
 */
@Composable
fun rememberEffectiveAppIcon(app: TrackedApp): ImageBitmap? {
    val context = LocalContext.current
    val store = remember { CustomIconStore.get(context) }
    val versions by store.versions.collectAsState()
    val key = remember(app.packageName, app.url) {
        CustomIconStore.keyFor(app.packageName, app.url, app.id)
    }
    val version = versions[key] ?: 0L
    var custom by remember(key, version) {
        mutableStateOf(if (version > 0L) store.peekBitmap(key, version) else null)
    }
    LaunchedEffect(key, version) {
        custom = if (version > 0L) {
            store.peekBitmap(key, version) ?: store.loadBitmap(key, version)
        } else {
            null
        }
    }
    val installed = remember(app.packageName, app.installedVersion) {
        InstalledIconCache.get(context, app.packageName)
    }
    val remote = rememberRemoteImage(if (custom == null && installed == null) app.iconUrl else null)
    return custom ?: installed ?: remote
}

/** App icon: custom icon > installed launcher icon > remote icon > monogram fallback, clipped to a squircle. */
@Composable
fun AppIcon(app: TrackedApp, size: Dp = 52.dp, cornerRadius: Dp = AppIconCorner) {
    val bitmap = rememberEffectiveAppIcon(app)
    Box(
        modifier = Modifier
            .size(size)
            .squircleClip(cornerRadius)
            .squircleBackground(MiuixTheme.colorScheme.secondaryContainer, cornerRadius),
        contentAlignment = Alignment.Center,
    ) {
        if (bitmap != null) {
            Image(
                bitmap = bitmap,
                contentDescription = app.name,
                modifier = Modifier.size(size),
                contentScale = ContentScale.Crop,
            )
        } else {
            Text(
                text = app.name.trim().take(1).uppercase().ifBlank { "?" },
                style = MiuixTheme.textStyles.title3,
                color = MiuixTheme.colorScheme.onSecondaryContainer,
            )
        }
    }
}

@Composable
fun StatusBadge(text: String, container: Color, content: Color, modifier: Modifier = Modifier) {
    Box(
        modifier = modifier
            .squircleBackground(container, 100.dp)
            .padding(horizontal = 8.dp, vertical = 3.dp),
    ) {
        Text(text = text, style = MiuixTheme.textStyles.footnote2, color = content, maxLines = 1)
    }
}
