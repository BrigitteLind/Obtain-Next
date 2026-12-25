package dev.bikram.obtainnext.data

/**
 * Fixed home-list order: pinned apps first, then apps with an update, then installed apps,
 * then apps that are not installed. Each group is ordered by name (case-insensitive).
 */
private fun UpdateStatus.sortRank(): Int = when (this) {
    UpdateStatus.UPDATE_AVAILABLE -> 0
    UpdateStatus.UP_TO_DATE -> 1
    UpdateStatus.NOT_INSTALLED -> 2
}

private val homeOrder = compareByDescending<AppUiState> { it.app.pinned }
    .thenBy { it.status.sortRank() }
    .thenBy(String.CASE_INSENSITIVE_ORDER) { it.app.name }

/** Stable for equal names, even after importing a backup with newly generated IDs. */
fun sortApps(states: List<AppUiState>): List<AppUiState> = states.sortedWith(homeOrder)
