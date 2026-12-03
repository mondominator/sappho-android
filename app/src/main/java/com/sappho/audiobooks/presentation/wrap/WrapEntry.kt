package com.sappho.audiobooks.presentation.wrap

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import com.sappho.audiobooks.presentation.theme.IconSize
import com.sappho.audiobooks.presentation.theme.Spacing
import com.sappho.audiobooks.presentation.theme.WrapIntroBackground
import com.sappho.audiobooks.presentation.theme.WrapIntroSecondary
import com.sappho.audiobooks.presentation.theme.WrapIntroText

private val EntryShape = RoundedCornerShape(Spacing.S)

/** Dismissible Home banner. Dismissal is per year (see [WrapViewModel.dismissBanner]). */
@Composable
fun WrapBanner(year: Int, onOpen: () -> Unit, onDismiss: () -> Unit, modifier: Modifier = Modifier) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .clip(EntryShape)
            .background(WrapIntroBackground)
            .clickable(onClickLabel = "Open your $year, wrapped", onClick = onOpen)
            .padding(start = Spacing.M, top = Spacing.XS, bottom = Spacing.XS),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(Icons.Default.AutoAwesome, contentDescription = null, tint = WrapIntroSecondary, modifier = Modifier.size(IconSize.Standard))
        Spacer(Modifier.width(Spacing.S))
        Column(modifier = Modifier.weight(1f).padding(vertical = Spacing.XS)) {
            Text(
                "Your $year, wrapped",
                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                color = WrapIntroText
            )
            Text("See your year in listening", style = MaterialTheme.typography.bodyMedium, color = WrapIntroSecondary)
        }
        IconButton(onClick = onDismiss) {
            Icon(Icons.Default.Close, contentDescription = "Dismiss", tint = WrapIntroSecondary)
        }
    }
}

/** Permanent Profile entry while the window is open (always for admins). */
@Composable
fun WrapProfileEntry(year: Int, onOpen: () -> Unit, modifier: Modifier = Modifier) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .clip(EntryShape)
            .background(WrapIntroBackground)
            .clickable(onClick = onOpen)
            .padding(Spacing.M),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(Icons.Default.AutoAwesome, contentDescription = null, tint = WrapIntroSecondary, modifier = Modifier.size(IconSize.Standard))
        Spacer(Modifier.width(Spacing.S))
        Text(
            "Your $year, wrapped",
            style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
            color = WrapIntroText,
            modifier = Modifier.weight(1f)
        )
        Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null, tint = WrapIntroSecondary)
    }
}
