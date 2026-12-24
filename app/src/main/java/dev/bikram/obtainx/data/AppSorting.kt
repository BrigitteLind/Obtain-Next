package dev.bikram.obtainx.data

/** How the home app list is ordered. Pinned apps always stay at the top, in every mode. */
enum class AppSort(val id: String) {
    NAME_ASC("name_asc"),
    NAME_DESC("name_desc"),
    RECENTLY_ADDED("recently_added"),
    RECENTLY_CHECKED("recently_checked"),
    UPDATE_AVAILABLE_FIRST("update_available_first"),
    ;

    companion object {
        val DEFAULT = NAME_ASC

        /** Retired beta mode; it was identical to [NAME_ASC] because pinned apps always sort first. */
        const val LEGACY_PINNED_FIRST_ID = "pinned_first"

        /** Migrates the retired pinned-first id and falls back to [DEFAULT] for unknown values. */
        fun fromId(id: String?): AppSort = when (id) {
            LEGACY_PINNED_FIRST_ID -> NAME_ASC
            else -> entries.firstOrNull { it.id == id } ?: DEFAULT
        }
    }
}

private fun UpdateStatus.sortRank(): Int = when (this) {
    UpdateStatus.UPDATE_AVAILABLE -> 0
    UpdateStatus.NOT_INSTALLED -> 1
    UpdateStatus.UP_TO_DATE -> 2
}

/** Returns a sorted copy of [states]; the input order is never mutated. */
fun sortApps(states: List<AppUiState>, sort: AppSort): List<AppUiState> {
    val byName = compareBy<AppUiState> { it.app.name.lowercase() }.thenBy { it.app.id }
    val order: Comparator<AppUiState> = when (sort) {
        AppSort.NAME_ASC -> byName
        AppSort.NAME_DESC -> compareByDescending<AppUiState> { it.app.name.lowercase() }.thenBy { it.app.id }
        AppSort.RECENTLY_ADDED -> compareByDescending<AppUiState> { it.app.addedAt }.then(byName)
        AppSort.RECENTLY_CHECKED -> compareBy<AppUiState> { it.app.lastCheckedAt == null }
            .thenByDescending { it.app.lastCheckedAt ?: 0L }
            .then(byName)
        AppSort.UPDATE_AVAILABLE_FIRST -> compareBy<AppUiState> { it.status.sortRank() }.then(byName)
    }
    return states.sortedWith(compareByDescending<AppUiState> { it.app.pinned }.then(order))
}
