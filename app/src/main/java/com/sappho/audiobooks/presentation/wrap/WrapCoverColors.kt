package com.sappho.audiobooks.presentation.wrap

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow

/** ARGB colours for one story card. */
data class WrapCardArgb(val background: Int, val text: Int, val secondary: Int)

/**
 * Turns a cover's palette swatch into book-of-the-year card colours: the
 * swatch darkened until light text reads on it, text tinted with its hue.
 * Pure maths so it runs in JVM tests.
 */
object WrapCoverColors {
    private const val MAX_BACKGROUND_LIGHTNESS = 0.2f
    private const val MAX_BACKGROUND_SATURATION = 0.7f
    private const val TEXT_LIGHTNESS = 0.95f
    private const val SECONDARY_LIGHTNESS = 0.8f
    private const val TEXT_SATURATION = 0.6f

    fun fromSwatch(argb: Int): WrapCardArgb {
        val (h, s, l) = toHsl(argb)
        val background = if (l <= MAX_BACKGROUND_LIGHTNESS) {
            argb or 0xFF000000.toInt()
        } else {
            fromHsl(h, min(s, MAX_BACKGROUND_SATURATION), MAX_BACKGROUND_LIGHTNESS)
        }
        val tint = min(s, TEXT_SATURATION)
        return WrapCardArgb(
            background = background,
            text = fromHsl(h, tint, TEXT_LIGHTNESS),
            secondary = fromHsl(h, tint, SECONDARY_LIGHTNESS)
        )
    }

    fun lightness(argb: Int): Float = toHsl(argb)[2]

    /** WCAG contrast ratio between two opaque colours. */
    fun contrast(a: Int, b: Int): Double {
        val la = luminance(a)
        val lb = luminance(b)
        return (max(la, lb) + 0.05) / (min(la, lb) + 0.05)
    }

    private fun luminance(argb: Int): Double {
        fun channel(c: Int): Double {
            val v = c / 255.0
            return if (v <= 0.03928) v / 12.92 else ((v + 0.055) / 1.055).pow(2.4)
        }
        return 0.2126 * channel((argb shr 16) and 0xFF) +
            0.7152 * channel((argb shr 8) and 0xFF) +
            0.0722 * channel(argb and 0xFF)
    }

    private fun toHsl(argb: Int): FloatArray {
        val r = ((argb shr 16) and 0xFF) / 255f
        val g = ((argb shr 8) and 0xFF) / 255f
        val b = (argb and 0xFF) / 255f
        val maxC = max(r, max(g, b))
        val minC = min(r, min(g, b))
        val l = (maxC + minC) / 2f
        val d = maxC - minC
        if (d == 0f) return floatArrayOf(0f, 0f, l)
        val s = d / (1f - abs(2f * l - 1f))
        val h = when (maxC) {
            r -> ((g - b) / d).mod(6f)
            g -> (b - r) / d + 2f
            else -> (r - g) / d + 4f
        } * 60f
        return floatArrayOf(h, s, l)
    }

    private fun fromHsl(h: Float, s: Float, l: Float): Int {
        val c = (1f - abs(2f * l - 1f)) * s
        val x = c * (1f - abs((h / 60f).mod(2f) - 1f))
        val m = l - c / 2f
        val (r, g, b) = when {
            h < 60f -> Triple(c, x, 0f)
            h < 120f -> Triple(x, c, 0f)
            h < 180f -> Triple(0f, c, x)
            h < 240f -> Triple(0f, x, c)
            h < 300f -> Triple(x, 0f, c)
            else -> Triple(c, 0f, x)
        }
        fun byte(v: Float) = ((v + m) * 255f).toInt().coerceIn(0, 255)
        return (0xFF shl 24) or (byte(r) shl 16) or (byte(g) shl 8) or byte(b)
    }
}
