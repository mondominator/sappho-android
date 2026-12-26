package com.sappho.audiobooks.presentation.wishlist

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.sappho.audiobooks.data.remote.Wishlist
import com.sappho.audiobooks.presentation.theme.SapphoError
import com.sappho.audiobooks.presentation.theme.SapphoIconDefault
import com.sappho.audiobooks.presentation.theme.SapphoInfo
import com.sappho.audiobooks.presentation.theme.SapphoProgressTrack
import com.sappho.audiobooks.presentation.theme.SapphoSurfaceLight
import com.sappho.audiobooks.presentation.theme.SapphoText
import com.sappho.audiobooks.presentation.theme.Spacing

/** Makes the wishlist, or changes the name and visibility of [opened]. Admins only. */
@Composable
fun WishlistSettingsDialog(
    opened: Wishlist?,
    viewModel: WishlistViewModel,
    onDismiss: () -> Unit
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    var name by rememberSaveable { mutableStateOf(opened?.name ?: "Wishlist") }
    var isPublic by rememberSaveable { mutableStateOf(opened?.isPublic ?: false) }
    val close = {
        viewModel.clearError()
        onDismiss()
    }

    AlertDialog(
        onDismissRequest = close,
        title = { Text(if (opened == null) "New Wishlist" else "Wishlist Settings") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(Spacing.M)) {
                if (opened == null) {
                    Text("A list of books to look out for. There is one for this Sappho, and any admin can manage it.")
                }
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text("Name") },
                    singleLine = true,
                    colors = wishlistFieldColors(),
                    modifier = Modifier.fillMaxWidth()
                )
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .fillMaxWidth()
                        .toggleable(value = isPublic, role = Role.Switch, onValueChange = { isPublic = it })
                ) {
                    Text(
                        text = "Public Wishlist",
                        style = MaterialTheme.typography.bodyLarge,
                        color = SapphoText,
                        modifier = Modifier.weight(1f)
                    )
                    Switch(
                        checked = isPublic,
                        onCheckedChange = null,
                        colors = SwitchDefaults.colors(
                            checkedThumbColor = Color.White,
                            checkedTrackColor = SapphoInfo,
                            uncheckedThumbColor = SapphoIconDefault,
                            uncheckedTrackColor = SapphoProgressTrack,
                            uncheckedBorderColor = SapphoIconDefault
                        )
                    )
                }
                Text(
                    text = if (isPublic) {
                        "Everyone with an account on this Sappho can see it and add to it. " +
                            "Only admins can change its name, its order or other people's lines."
                    } else {
                        "Only admins can see this wishlist."
                    },
                    style = MaterialTheme.typography.bodySmall
                )
                state.error?.let { Text(text = it, color = SapphoError, style = MaterialTheme.typography.bodyMedium) }
            }
        },
        confirmButton = {
            TextButton(
                enabled = name.isNotBlank() && !state.isSaving,
                onClick = {
                    if (opened == null) viewModel.create(name, isPublic, close)
                    else viewModel.saveSettings(name, isPublic, opened, close)
                }
            ) {
                Text(if (opened == null) "Create" else "Save")
            }
        },
        dismissButton = { TextButton(onClick = close) { Text("Cancel") } },
        containerColor = SapphoSurfaceLight,
        titleContentColor = SapphoText,
        textContentColor = SapphoIconDefault
    )
}
