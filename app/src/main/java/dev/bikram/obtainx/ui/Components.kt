package dev.bikram.obtainx.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.bikram.obtainx.R
import dev.bikram.obtainx.data.AppSort
import dev.bikram.obtainx.data.InstalledIconCache
import dev.bikram.obtainx.data.TrackedApp
import dev.bikram.obtainx.data.rememberRemoteImage
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.squircle.squircleBackground
import top.yukonga.miuix.kmp.squircle.squircleClip
import top.yukonga.miuix.kmp.squircle.squircleSurface
import top.yukonga.miuix.kmp.theme.MiuixTheme

private val AppIconCorner = 16.dp

/** App icon: installed launcher icon > remote icon > monogram fallback, clipped to a squircle. */
@Composable
fun AppIcon(app: TrackedApp, size: Dp = 52.dp, cornerRadius: Dp = AppIconCorner) {
    val context = LocalContext.current
    val installed = remember(app.packageName, app.installedVersion) {
        InstalledIconCache.get(context, app.packageName)
    }
    val remote = rememberRemoteImage(if (installed == null) app.iconUrl else null)
    val bitmap = installed ?: remote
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

/** Localized label for a home list ordering mode. */
@Composable
fun appSortLabel(sort: AppSort): String = stringResource(
    when (sort) {
        AppSort.NAME_ASC -> R.string.sort_name_asc
        AppSort.NAME_DESC -> R.string.sort_name_desc
        AppSort.RECENTLY_ADDED -> R.string.sort_recently_added
        AppSort.RECENTLY_CHECKED -> R.string.sort_recently_checked
        AppSort.UPDATE_AVAILABLE_FIRST -> R.string.sort_update_first
    },
)

/** Compact pill used for sort choices in dialogs. */
@Composable
fun FilterChip(text: String, selected: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val colors = MiuixTheme.colorScheme
    Box(
        modifier = modifier
            .squircleSurface(
                color = if (selected) colors.primary else colors.secondaryContainer,
                cornerRadius = 14.dp,
            )
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 7.dp),
    ) {
        Text(
            text = text,
            style = MiuixTheme.textStyles.footnote1,
            color = if (selected) colors.onPrimary else colors.onSecondaryContainer,
        )
    }
}
