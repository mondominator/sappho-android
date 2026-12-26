package com.sappho.audiobooks.presentation.wishlist

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Checklist
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.sappho.audiobooks.data.remote.Wishlist
import com.sappho.audiobooks.presentation.theme.IconSize
import com.sappho.audiobooks.presentation.theme.LegacyGreen
import com.sappho.audiobooks.presentation.theme.SapphoIconDefault
import com.sappho.audiobooks.presentation.theme.SapphoSurfaceLight
import com.sappho.audiobooks.presentation.theme.SapphoText
import com.sappho.audiobooks.presentation.theme.SapphoTextMuted
import com.sappho.audiobooks.presentation.theme.SapphoWarning
import com.sappho.audiobooks.presentation.theme.Spacing

private const val PREVIEW_LINES = 3

/** The wishlist among the collections: the size of a collection, marked as a wishlist, no covers. */
@Composable
fun WishlistCard(wishlist: Wishlist, onClick: () -> Unit) {
    Card(
        onClick = onClick,
        modifier = Modifier
            .fillMaxWidth()
            .aspectRatio(0.85f)
            .border(1.dp, SapphoWarning.copy(alpha = 0.35f), RoundedCornerShape(12.dp)),
        shape = RoundedCornerShape(12.dp),
        colors = CardDefaults.cardColors(containerColor = SapphoSurfaceLight)
    ) {
        Column(
            modifier = Modifier
                .weight(1f)
                .padding(Spacing.S),
            verticalArrangement = Arrangement.spacedBy(Spacing.XS)
        ) {
            Icon(
                imageVector = Icons.Default.Checklist,
                contentDescription = null,
                tint = SapphoWarning,
                modifier = Modifier.size(IconSize.Large)
            )
            wishlist.items.take(PREVIEW_LINES).forEach { item ->
                Text(
                    text = item.text,
                    style = MaterialTheme.typography.bodySmall,
                    color = SapphoIconDefault,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
        Column(
            modifier = Modifier.padding(Spacing.S),
            verticalArrangement = Arrangement.spacedBy(Spacing.XXS)
        ) {
            Text(
                text = wishlist.name,
                style = MaterialTheme.typography.labelLarge,
                color = SapphoText,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Row(horizontalArrangement = Arrangement.spacedBy(Spacing.XXS)) {
                Tag("Wishlist", SapphoWarning)
                if (wishlist.isPublic) Tag("Public", LegacyGreen) else Tag("Private", SapphoIconDefault)
            }
            Text(
                text = if (wishlist.items.size == 1) "1 line" else "${wishlist.items.size} lines",
                style = MaterialTheme.typography.labelSmall,
                color = SapphoTextMuted
            )
        }
    }
}

@Composable
private fun Tag(text: String, color: Color) {
    Text(
        text = text,
        style = MaterialTheme.typography.labelSmall,
        color = color,
        maxLines = 1,
        modifier = Modifier
            .background(color.copy(alpha = 0.2f), RoundedCornerShape(4.dp))
            .padding(horizontal = Spacing.XXS)
    )
}
