package com.sappho.audiobooks.presentation.wrap

import com.google.common.truth.Truth.assertThat
import org.junit.Test

class WrapCoverColorsTest {

    private val swatches = listOf(
        0xFFFFE135.toInt(), // bright yellow
        0xFF1E88E5.toInt(), // mid blue
        0xFFFFFFFF.toInt(), // white cover
        0xFF000000.toInt(), // black cover
        0xFF808080.toInt(), // grey, no hue
        0xFFE53935.toInt()  // red
    )

    @Test
    fun `background is dark and text is legible for any swatch`() {
        for (swatch in swatches) {
            val colors = WrapCoverColors.fromSwatch(swatch)

            assertThat(WrapCoverColors.lightness(colors.background)).isAtMost(0.22f)
            assertThat(WrapCoverColors.contrast(colors.text, colors.background)).isAtLeast(7.0)
            assertThat(WrapCoverColors.contrast(colors.secondary, colors.background)).isAtLeast(4.5)
        }
    }

    @Test
    fun `background keeps the cover's hue`() {
        val colors = WrapCoverColors.fromSwatch(0xFF1E88E5.toInt())

        val bg = colors.background
        val r = (bg shr 16) and 0xFF
        val g = (bg shr 8) and 0xFF
        val b = bg and 0xFF
        assertThat(b).isGreaterThan(r)
        assertThat(b).isGreaterThan(g)
    }

    @Test
    fun `already dark swatch is kept as is`() {
        val dark = 0xFF2A1A0A.toInt()

        assertThat(WrapCoverColors.fromSwatch(dark).background).isEqualTo(dark)
    }
}
