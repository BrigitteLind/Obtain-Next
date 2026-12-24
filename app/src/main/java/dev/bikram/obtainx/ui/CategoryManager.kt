package dev.bikram.obtainx.ui

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.clearText
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import dev.bikram.obtainx.R
import dev.bikram.obtainx.data.Categories
import dev.bikram.obtainx.data.TrackedApp
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TextButton
import top.yukonga.miuix.kmp.glass.GlassDialog
import top.yukonga.miuix.kmp.glass.GlassDialogButtonRole
import top.yukonga.miuix.kmp.glass.GlassTextField
import top.yukonga.miuix.kmp.preference.ArrowPreference
import top.yukonga.miuix.kmp.preference.SwitchPreference
import top.yukonga.miuix.kmp.theme.MiuixTheme

/** A final typed label also counts when the user saves without tapping Add. */
internal fun List<String>.withPendingName(state: TextFieldState): List<String> =
    Categories.normalize(this + state.text.toString())

@Composable
internal fun CategoryPicker(
    state: TextFieldState,
    apps: List<TrackedApp>,
    selected: List<String>,
    onChange: (List<String>) -> Unit,
    enabled: Boolean = true,
) {
    val choices = remember(apps, selected) { (apps.flatMap { it.categories } + selected).distinct().sorted() }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(
            text = stringResource(R.string.categories_picker),
            style = MiuixTheme.textStyles.footnote1,
            color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
        )
        if (choices.isNotEmpty()) {
            Row(
                modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                choices.forEach { name ->
                    val active = name in selected
                    FilterChip(
                        text = name,
                        selected = active,
                        onClick = { if (enabled) onChange(Categories.setMember(selected, name, !active)) },
                        modifier = Modifier.semantics { this.selected = active },
                    )
                }
            }
        }
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            GlassTextField(
                state = state,
                label = stringResource(R.string.categories_new),
                lineLimits = TextFieldLineLimits.SingleLine,
                modifier = Modifier.weight(1f),
                enabled = enabled,
            )
            TopBarIconButton(
                icon = AppSymbols.Add,
                contentDescription = stringResource(R.string.categories_new),
                enabled = enabled && state.text.isNotBlank(),
                onClick = {
                    onChange(selected.withPendingName(state))
                    state.clearText()
                },
            )
        }
    }
}

private enum class CategoryPage { List, Create, Members, Rename, Delete }

@Composable
internal fun CategoryManager(
    show: Boolean,
    categories: List<String>,
    apps: List<TrackedApp>,
    onDismiss: () -> Unit,
    onRename: (String, String) -> Unit,
    onDelete: (String) -> Unit,
    onSetMembers: (String, Set<String>) -> Unit,
) {
    var page by rememberSaveable(show) { mutableStateOf(CategoryPage.List) }
    var current by rememberSaveable(show) { mutableStateOf("") }
    val title = when (page) {
        CategoryPage.List -> stringResource(R.string.categories_manage)
        CategoryPage.Create -> stringResource(R.string.categories_new)
        CategoryPage.Members -> current
        CategoryPage.Rename -> stringResource(R.string.categories_rename)
        CategoryPage.Delete -> stringResource(R.string.categories_delete, current)
    }
    val back: () -> Unit = {
        when (page) {
            CategoryPage.List -> onDismiss()
            CategoryPage.Create, CategoryPage.Members -> page = CategoryPage.List
            CategoryPage.Rename, CategoryPage.Delete -> page = CategoryPage.Members
        }
    }
    GlassDialog(
        show = show,
        backdrop = LocalPageBackdrop.current,
        title = title,
        onDismissRequest = back,
    ) {
        key(show, page == CategoryPage.List) {
            // Keep unsaved membership changes when returning from a cancelled rename/delete.
            var selectedIds by rememberSaveable {
                mutableStateOf(apps.filter { current in it.categories }.map { it.id })
            }
            when (page) {
                CategoryPage.List -> {
                    val counts = remember(apps) { apps.flatMap { it.categories }.groupingBy { it }.eachCount() }
                    Column(Modifier.heightIn(max = 300.dp).verticalScroll(rememberScrollState())) {
                        if (categories.isEmpty()) {
                            Text(
                                text = stringResource(R.string.categories_empty),
                                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                            )
                        }
                        categories.forEach { name ->
                            ArrowPreference(
                                title = name,
                                summary = stringResource(R.string.categories_members, counts[name] ?: 0),
                                onClick = {
                                    current = name
                                    page = CategoryPage.Members
                                },
                            )
                        }
                    }
                    CategoryActions(stringResource(R.string.categories_new), onCancel = onDismiss) {
                        current = ""
                        page = CategoryPage.Create
                    }
                }
                CategoryPage.Delete -> {
                    Text(
                        text = stringResource(R.string.categories_delete_note),
                        color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                    )
                    CategoryActions(stringResource(R.string.common_remove), onCancel = back, destructive = true) {
                        onDelete(current)
                        page = CategoryPage.List
                    }
                }
                else -> {
                    val editingMembers = page != CategoryPage.Rename
                    val nameState = key(page) { rememberTextFieldState(current) }
                    val name = if (page == CategoryPage.Members) current else nameState.text.toString().trim()
                    val duplicate = name != current && name in categories
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        if (page == CategoryPage.Members) {
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                TextButton(
                                    text = stringResource(R.string.categories_rename),
                                    modifier = Modifier.weight(1f),
                                    onClick = { page = CategoryPage.Rename },
                                )
                                TextButton(
                                    text = stringResource(R.string.common_remove),
                                    modifier = Modifier.weight(1f),
                                    onClick = { page = CategoryPage.Delete },
                                )
                            }
                        } else {
                            GlassTextField(
                                state = nameState,
                                label = stringResource(R.string.field_category),
                                modifier = Modifier.fillMaxWidth(),
                                lineLimits = TextFieldLineLimits.SingleLine,
                            )
                            if (duplicate) {
                                Text(text = stringResource(R.string.categories_duplicate), color = MiuixTheme.colorScheme.error)
                            }
                        }
                        if (editingMembers) {
                            Text(
                                text = stringResource(R.string.categories_pick_members),
                                style = MiuixTheme.textStyles.footnote1,
                                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                            )
                            Column(Modifier.heightIn(max = 250.dp).verticalScroll(rememberScrollState())) {
                                apps.forEach { app ->
                                    key(app.id) {
                                        SwitchPreference(
                                            title = app.name,
                                            summary = app.packageName ?: app.url,
                                            checked = app.id in selectedIds,
                                            onCheckedChange = { checked ->
                                                selectedIds = if (checked) selectedIds + app.id else selectedIds - app.id
                                            },
                                        )
                                    }
                                }
                            }
                        }
                        CategoryActions(
                            label = stringResource(R.string.common_save),
                            onCancel = back,
                            enabled = name.isNotEmpty() && !duplicate &&
                                (if (editingMembers) selectedIds.isNotEmpty() else name != current),
                        ) {
                            if (editingMembers) {
                                onSetMembers(name, selectedIds.toSet())
                                page = CategoryPage.List
                            } else {
                                onRename(current, name)
                                current = name
                                page = CategoryPage.Members
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun CategoryActions(
    label: String,
    onCancel: () -> Unit,
    enabled: Boolean = true,
    destructive: Boolean = false,
    onConfirm: () -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(top = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        GlassDialogTextButton(
            text = stringResource(R.string.common_cancel),
            onClick = onCancel,
            modifier = Modifier.weight(1f),
        )
        GlassDialogTextButton(
            text = label,
            onClick = onConfirm,
            modifier = Modifier.weight(1f),
            enabled = enabled,
            role = if (destructive) GlassDialogButtonRole.Destructive else GlassDialogButtonRole.Primary,
        )
    }
}
