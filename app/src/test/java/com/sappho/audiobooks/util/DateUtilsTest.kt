package com.sappho.audiobooks.util

import com.google.common.truth.Truth.assertThat
import org.junit.Test
import java.time.Instant
import java.time.temporal.ChronoUnit

class DateUtilsTest {

    private val threeHoursAgo = Instant.now().minus(3, ChronoUnit.HOURS).truncatedTo(ChronoUnit.SECONDS)

    @Test
    fun `reads the server's times, with and without a zone`() {
        val iso = threeHoursAgo.toString()
        assertThat(formatRelativeTime(iso)).isEqualTo("3 hours ago")
        assertThat(formatRelativeTime(iso.replace('T', ' ').removeSuffix("Z"))).isEqualTo("3 hours ago")
    }

    @Test
    fun `says nothing about what is no time`() {
        assertThat(listOf(null, "", "soon").map(::formatRelativeTime)).containsExactly("", "", "")
    }
}
