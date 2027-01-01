package com.sappho.audiobooks.presentation.components

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import com.sappho.audiobooks.data.remote.Collection
import com.sappho.audiobooks.data.remote.CollectionDetail
import com.sappho.audiobooks.domain.model.Audiobook
import com.sappho.audiobooks.presentation.theme.SapphoIconDefault
import com.sappho.audiobooks.presentation.theme.SapphoInfo
import com.sappho.audiobooks.presentation.theme.SapphoProgressTrack
import com.sappho.audiobooks.presentation.theme.SapphoText
import com.sappho.audiobooks.presentation.theme.Spacing

/**
 * The collections to offer for a book that is already in [containing]: those this
 * person may add to, and those to take it out of. An older server doesn't say
 * who may add, so all of them.
 */
fun pickableCollections(collections: List<Collection>, containing: Set<Int> = emptySet()): List<Collection> =
    collections.filter { it.canAdd != 0 || it.id in containing }

/** Rename, reorder and delete are for the owner and admins. */
fun canManageCollection(isOwner: Int?, isAdmin: Boolean): Boolean = isOwner != 0 || isAdmin

fun CollectionDetail.canRemove(book: Audiobook, isAdmin: Boolean): Boolean =
    book.canRemove?.let { it == 1 } ?: canManageCollection(isOwner, isAdmin)

/** Who may change it, in a few words. Null for a private collection and from an older server. */
val CollectionDetail.sharingLabel: String?
    get() = when {
        isPublic != 1 || allowAdds == null -> null
        allowAdds == 1 -> "Public · anyone can add"
        else -> "Public · read only"
    }

/** The owner's second switch of a public collection. */
@Composable
internal fun AllowAddsSwitch(
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    checkedTrackColor: Color = SapphoInfo
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .toggleable(value = checked, role = Role.Switch, onValueChange = onCheckedChange),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f).padding(end = Spacing.S)) {
            Text(
                text = "Let others add books",
                style = MaterialTheme.typography.bodyMedium,
                color = SapphoText
            )
            Text(
                text = if (checked) "Everyone can add books and remove the ones they added"
                       else "Everyone can see it, only you can change it",
                style = MaterialTheme.typography.labelMedium,
                color = SapphoIconDefault
            )
        }
        Switch(
            checked = checked,
            onCheckedChange = null,
            colors = SwitchDefaults.colors(
                checkedThumbColor = Color.White,
                checkedTrackColor = checkedTrackColor,
                uncheckedThumbColor = SapphoIconDefault,
                uncheckedTrackColor = SapphoProgressTrack
            )
        )
    }
}
