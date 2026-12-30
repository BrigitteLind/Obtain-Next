package dev.bikram.obtainnext.ui

import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.symbol.Add
import top.yukonga.miuix.kmp.icon.symbol.Backup
import top.yukonga.miuix.kmp.icon.symbol.ChevronBackward
import top.yukonga.miuix.kmp.icon.symbol.Close
import top.yukonga.miuix.kmp.icon.symbol.Delete
import top.yukonga.miuix.kmp.icon.symbol.Download
import top.yukonga.miuix.kmp.icon.symbol.Filter
import top.yukonga.miuix.kmp.icon.symbol.GridView
import top.yukonga.miuix.kmp.icon.symbol.Install
import top.yukonga.miuix.kmp.icon.symbol.Ok
import top.yukonga.miuix.kmp.icon.symbol.Pin
import top.yukonga.miuix.kmp.icon.symbol.Refresh
import top.yukonga.miuix.kmp.icon.symbol.Search
import top.yukonga.miuix.kmp.icon.symbol.SettingsFill
import top.yukonga.miuix.kmp.icon.symbol.Update
import top.yukonga.miuix.kmp.symbol.toImageVector

/** 28.dp symbol icons shared by the top bar, navigation bars and rows. */
object AppSymbols {
    val Add by lazy { MiuixIcons.Symbol.Add.toImageVector(defaultSize = 28.dp) }
    val Backup by lazy { MiuixIcons.Symbol.Backup.toImageVector(defaultSize = 28.dp) }
    val ChevronBackward by lazy { MiuixIcons.Symbol.ChevronBackward.toImageVector(defaultSize = 28.dp) }
    val Close1 by lazy { MiuixIcons.Symbol.Close.toImageVector(defaultSize = 28.dp) }
    val Delete by lazy { MiuixIcons.Symbol.Delete.toImageVector(defaultSize = 28.dp) }
    val Download by lazy { MiuixIcons.Symbol.Download.toImageVector(defaultSize = 28.dp) }
    val Filter by lazy { MiuixIcons.Symbol.Filter.toImageVector(defaultSize = 28.dp) }
    val GridView by lazy { MiuixIcons.Symbol.GridView.toImageVector(defaultSize = 28.dp) }
    val Install by lazy { MiuixIcons.Symbol.Install.toImageVector(defaultSize = 28.dp) }
    val Ok by lazy { MiuixIcons.Symbol.Ok.toImageVector(defaultSize = 28.dp) }
    val Pin by lazy { MiuixIcons.Symbol.Pin.toImageVector(defaultSize = 28.dp) }
    val Refresh by lazy { MiuixIcons.Symbol.Refresh.toImageVector(defaultSize = 28.dp) }
    val Search by lazy { MiuixIcons.Symbol.Search.toImageVector(defaultSize = 28.dp) }
    val Settings by lazy { MiuixIcons.Symbol.SettingsFill.toImageVector(defaultSize = 28.dp) }
    val Update by lazy { MiuixIcons.Symbol.Update.toImageVector(defaultSize = 28.dp) }
}

internal fun Modifier.mirrorInRtl(layoutDirection: LayoutDirection): Modifier =
    if (layoutDirection == LayoutDirection.Rtl) graphicsLayer { scaleX = -1f } else this
