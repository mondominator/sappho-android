package com.sappho.audiobooks.debug

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.ui.Modifier
import com.sappho.audiobooks.presentation.theme.SapphoBackground
import com.sappho.audiobooks.presentation.theme.SapphoText
import com.sappho.audiobooks.presentation.theme.SapphoTheme
import com.sappho.audiobooks.presentation.theme.Spacing
import com.sappho.audiobooks.presentation.wrap.WrapBanner
import com.sappho.audiobooks.presentation.wrap.WrapProfileEntry

/**
 * Debug-only: shows the Wrap Home banner and Profile entry without a server.
 * adb shell am start -n com.sappho.audiobooks/.debug.WrapEntriesPreviewActivity
 */
class WrapEntriesPreviewActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            SapphoTheme {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(SapphoBackground)
                        .windowInsetsPadding(WindowInsets.safeDrawing)
                        .padding(Spacing.M),
                    verticalArrangement = Arrangement.spacedBy(Spacing.M)
                ) {
                    Text("Home banner", style = MaterialTheme.typography.titleMedium, color = SapphoText)
                    WrapBanner(year = 2026, onOpen = {}, onDismiss = {})
                    Text("Profile entry", style = MaterialTheme.typography.titleMedium, color = SapphoText)
                    WrapProfileEntry(year = 2026, onOpen = {})
                }
            }
        }
    }
}
