package com.sappho.audiobooks.presentation.wishlist

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.DragHandle
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.sappho.audiobooks.data.remote.Wishlist
import com.sappho.audiobooks.data.remote.WishlistItem
import com.sappho.audiobooks.presentation.theme.IconSize
import com.sappho.audiobooks.presentation.theme.SapphoBackground
import com.sappho.audiobooks.presentation.theme.SapphoError
import com.sappho.audiobooks.presentation.theme.SapphoIconDefault
import com.sappho.audiobooks.presentation.theme.SapphoInfo
import com.sappho.audiobooks.presentation.theme.SapphoProgressTrack
import com.sappho.audiobooks.presentation.theme.SapphoSurfaceLight
import com.sappho.audiobooks.presentation.theme.SapphoText
import com.sappho.audiobooks.presentation.theme.SapphoTextMuted
import com.sappho.audiobooks.presentation.theme.Spacing
import sh.calvin.reorderable.ReorderableItem
import sh.calvin.reorderable.rememberReorderableLazyListState

/** The server's one wishlist: a field to add a line, then the lines. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun WishlistScreen(
    onBackClick: () -> Unit = {},
    viewModel: WishlistViewModel = hiltViewModel()
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val wishlist = state.wishlist
    var editing by remember { mutableStateOf<WishlistItem?>(null) }
    var removing by remember { mutableStateOf<WishlistItem?>(null) }
    var settingsOf by remember { mutableStateOf<Wishlist?>(null) }
    var showDelete by remember { mutableStateOf(false) }
    var linesAdded by remember { mutableIntStateOf(0) }

    // Deleted, or private for this person now: there is nothing to show here.
    val isGone = state.hasAnswered && wishlist == null && state.loadError == null
    LaunchedEffect(isGone) {
        if (isGone) onBackClick()
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(SapphoBackground)
            .imePadding()
    ) {
        Header(
            wishlist = wishlist,
            onBackClick = onBackClick,
            onSettings = { settingsOf = wishlist },
            onDelete = { showDelete = true }
        )
        if (wishlist != null) {
            AddLine(isAdding = state.isAdding, onAdd = { text, onSaved ->
                viewModel.add(text) {
                    onSaved()
                    linesAdded++
                }
            })
            PullToRefreshBox(
                isRefreshing = false,
                onRefresh = viewModel::load,
                modifier = Modifier.fillMaxSize()
            ) {
                Lines(
                    wishlist = wishlist,
                    linesAdded = linesAdded,
                    onEdit = { editing = it },
                    onRemove = { removing = it },
                    onMove = viewModel::move,
                    onMoved = viewModel::saveOrder
                )
            }
        } else {
            state.loadError?.let { LoadFailed(reason = it, onRetry = viewModel::load) }
        }
    }

    editing?.let { item ->
        EditLineDialog(
            item = item,
            isSaving = state.isSaving,
            error = state.error,
            onDismiss = {
                viewModel.clearError()
                editing = null
            },
            onSave = { text -> viewModel.edit(item, text) { if (editing?.id == item.id) editing = null } }
        )
    }
    removing?.let { item ->
        ConfirmDialog(
            title = "Remove this line?",
            text = item.text,
            action = "Remove",
            onDismiss = { removing = null },
            onConfirm = { viewModel.remove(item) }
        )
    }
    if (showDelete) {
        ConfirmDialog(
            title = "Delete Wishlist?",
            text = "All its lines are deleted too. This cannot be undone.",
            action = "Delete",
            onDismiss = { showDelete = false },
            onConfirm = viewModel::delete
        )
    }
    val opened = settingsOf
    if (opened != null) {
        WishlistSettingsDialog(opened = opened, viewModel = viewModel, onDismiss = { settingsOf = null })
    } else if (editing == null) {
        state.error?.let { message ->
            WishlistDialog(
                title = "Something went wrong",
                onDismiss = viewModel::clearError,
                confirmButton = { TextButton(onClick = viewModel::clearError) { Text("OK") } }
            ) { Text(message) }
        }
    }
}

@Composable
private fun Header(
    wishlist: Wishlist?,
    onBackClick: () -> Unit,
    onSettings: () -> Unit,
    onDelete: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(Spacing.M),
        verticalAlignment = Alignment.CenterVertically
    ) {
        IconButton(onClick = onBackClick) {
            Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back", tint = SapphoText)
        }
        Text(
            text = wishlist?.name ?: "Wishlist",
            style = MaterialTheme.typography.headlineLarge,
            color = SapphoText,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier
                .weight(1f)
                .padding(start = Spacing.S)
        )
        if (wishlist?.canManage == true) {
            MoreMenu(description = "Wishlist options") { close ->
                DropdownMenuItem(text = { Text("Settings") }, onClick = { close(); onSettings() })
                DropdownMenuItem(
                    text = { Text("Delete Wishlist", color = SapphoError) },
                    onClick = { close(); onDelete() }
                )
            }
        }
    }
}

@Composable
private fun LoadFailed(reason: String, onRetry: () -> Unit) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(Spacing.L),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(Spacing.M, Alignment.CenterVertically)
    ) {
        Text(
            text = "The wishlist could not be loaded.",
            style = MaterialTheme.typography.titleMedium,
            color = SapphoText,
            textAlign = TextAlign.Center
        )
        Text(
            text = reason,
            style = MaterialTheme.typography.bodyMedium,
            color = SapphoIconDefault,
            textAlign = TextAlign.Center
        )
        Button(onClick = onRetry, colors = ButtonDefaults.buttonColors(containerColor = SapphoInfo)) {
            Text("Retry")
        }
    }
}

/** The text is cleared only once it is saved, and not if something else was typed meanwhile. */
@Composable
private fun AddLine(isAdding: Boolean, onAdd: (String, () -> Unit) -> Unit) {
    var text by rememberSaveable { mutableStateOf("") }
    val canAdd = text.isNotBlank() && !isAdding
    val add = {
        val sent = text
        if (canAdd) onAdd(sent) { if (text == sent) text = "" }
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = Spacing.M),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(Spacing.S)
    ) {
        OutlinedTextField(
            value = text,
            onValueChange = { text = it },
            placeholder = { Text("Add a book or author") },
            singleLine = true,
            colors = wishlistFieldColors(),
            keyboardOptions = KeyboardOptions(
                capitalization = KeyboardCapitalization.Sentences,
                imeAction = ImeAction.Done
            ),
            keyboardActions = KeyboardActions(onDone = { add() }),
            modifier = Modifier.weight(1f)
        )
        Button(
            onClick = add,
            enabled = canAdd,
            colors = ButtonDefaults.buttonColors(containerColor = SapphoInfo),
            shape = RoundedCornerShape(8.dp)
        ) {
            Text("Add")
        }
    }
}

@Composable
private fun Lines(
    wishlist: Wishlist,
    linesAdded: Int,
    onEdit: (WishlistItem) -> Unit,
    onRemove: (WishlistItem) -> Unit,
    onMove: (Int, Int) -> Unit,
    onMoved: () -> Unit
) {
    val listState = rememberLazyListState()
    val reorderableState = rememberReorderableLazyListState(listState) { from, to -> onMove(from.index, to.index) }
    val canOrder = wishlist.canManage && wishlist.items.size > 1

    // A new line goes to the end, perhaps out of sight.
    LaunchedEffect(linesAdded) {
        if (linesAdded > 0) listState.animateScrollToItem(wishlist.items.lastIndex)
    }

    LazyColumn(
        state = listState,
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(Spacing.M),
        verticalArrangement = Arrangement.spacedBy(Spacing.XS)
    ) {
        if (wishlist.items.isEmpty()) {
            item {
                Text(
                    text = "Nothing here yet. Type the name of a book above.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = SapphoIconDefault,
                    modifier = Modifier.padding(vertical = Spacing.L)
                )
            }
        }
        itemsIndexed(wishlist.items, key = { _, item -> item.id }) { index, item ->
            ReorderableItem(reorderableState, key = item.id) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(SapphoSurfaceLight, RoundedCornerShape(12.dp))
                        .padding(start = Spacing.M),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    LineText(item, showsName = wishlist.isPublic, modifier = Modifier.weight(1f))
                    if (canOrder) {
                        Icon(
                            imageVector = Icons.Default.DragHandle,
                            contentDescription = "Drag to move ${item.text}",
                            tint = SapphoIconDefault,
                            modifier = Modifier
                                .draggableHandle(onDragStopped = onMoved)
                                .padding(Spacing.S)
                                .size(IconSize.Standard)
                        )
                    }
                    if (item.canEdit) {
                        LineMenu(
                            item = item,
                            onEdit = { onEdit(item) },
                            onRemove = { onRemove(item) },
                            onMoveUp = { onMove(index, index - 1); onMoved() }.takeIf { canOrder && index > 0 },
                            onMoveDown = { onMove(index, index + 1); onMoved() }
                                .takeIf { canOrder && index < wishlist.items.lastIndex }
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun LineText(item: WishlistItem, showsName: Boolean, modifier: Modifier) {
    Column(modifier = modifier.padding(vertical = Spacing.S)) {
        Text(text = item.text, style = MaterialTheme.typography.bodyLarge, color = SapphoText)
        if (showsName && item.addedBy != null) {
            Text(text = item.addedBy, style = MaterialTheme.typography.bodySmall, color = SapphoTextMuted)
        }
    }
}

/** Moving is here too, for people who cannot drag. */
@Composable
private fun LineMenu(
    item: WishlistItem,
    onEdit: () -> Unit,
    onRemove: () -> Unit,
    onMoveUp: (() -> Unit)?,
    onMoveDown: (() -> Unit)?
) {
    MoreMenu(description = "Options for ${item.text}") { close ->
        DropdownMenuItem(text = { Text("Edit") }, onClick = { close(); onEdit() })
        onMoveUp?.let { DropdownMenuItem(text = { Text("Move up") }, onClick = { close(); it() }) }
        onMoveDown?.let { DropdownMenuItem(text = { Text("Move down") }, onClick = { close(); it() }) }
        DropdownMenuItem(text = { Text("Remove", color = SapphoError) }, onClick = { close(); onRemove() })
    }
}

@Composable
private fun MoreMenu(description: String, items: @Composable (close: () -> Unit) -> Unit) {
    var expanded by remember { mutableStateOf(false) }
    Box {
        IconButton(onClick = { expanded = true }) {
            Icon(Icons.Default.MoreVert, contentDescription = description, tint = SapphoIconDefault)
        }
        DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            items { expanded = false }
        }
    }
}

/** Closes only once the text is saved, so what was typed is never lost. */
@Composable
private fun EditLineDialog(
    item: WishlistItem,
    isSaving: Boolean,
    error: String?,
    onDismiss: () -> Unit,
    onSave: (String) -> Unit
) {
    var text by rememberSaveable { mutableStateOf(item.text) }
    WishlistDialog(
        title = "Edit Line",
        onDismiss = onDismiss,
        confirmButton = {
            TextButton(onClick = { onSave(text) }, enabled = text.isNotBlank() && !isSaving) { Text("Save") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } }
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(Spacing.S)) {
            OutlinedTextField(
                value = text,
                onValueChange = { text = it },
                label = { Text("Book or author") },
                colors = wishlistFieldColors(),
                modifier = Modifier.fillMaxWidth()
            )
            error?.let { Text(text = it, color = SapphoError, style = MaterialTheme.typography.bodyMedium) }
        }
    }
}

@Composable
private fun ConfirmDialog(
    title: String,
    text: String,
    action: String,
    onDismiss: () -> Unit,
    onConfirm: () -> Unit
) {
    WishlistDialog(
        title = title,
        onDismiss = onDismiss,
        confirmButton = {
            TextButton(onClick = { onDismiss(); onConfirm() }) { Text(action, color = SapphoError) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } }
    ) { Text(text) }
}

@Composable
private fun WishlistDialog(
    title: String,
    onDismiss: () -> Unit,
    confirmButton: @Composable () -> Unit,
    dismissButton: @Composable (() -> Unit)? = null,
    content: @Composable () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = content,
        confirmButton = confirmButton,
        dismissButton = dismissButton,
        containerColor = SapphoSurfaceLight,
        titleContentColor = SapphoText,
        textContentColor = SapphoIconDefault
    )
}

@Composable
internal fun wishlistFieldColors() = OutlinedTextFieldDefaults.colors(
    focusedTextColor = SapphoText,
    unfocusedTextColor = SapphoText,
    focusedBorderColor = SapphoInfo,
    unfocusedBorderColor = SapphoProgressTrack,
    focusedLabelColor = SapphoInfo,
    unfocusedLabelColor = SapphoIconDefault
)
