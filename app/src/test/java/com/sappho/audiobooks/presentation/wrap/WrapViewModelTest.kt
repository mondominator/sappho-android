package com.sappho.audiobooks.presentation.wrap

import com.google.common.truth.Truth.assertThat
import com.sappho.audiobooks.data.remote.SapphoApi
import com.sappho.audiobooks.data.repository.UserPreferencesRepository
import com.sappho.audiobooks.domain.model.User
import com.sappho.audiobooks.domain.model.Wrap
import com.sappho.audiobooks.domain.model.WrapWindow
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.After
import org.junit.Before
import org.junit.Test
import retrofit2.Response
import java.io.IOException

@OptIn(ExperimentalCoroutinesApi::class)
class WrapViewModelTest {

    private val testDispatcher = StandardTestDispatcher()
    private lateinit var api: SapphoApi
    private lateinit var prefs: UserPreferencesRepository
    private val dismissed = mutableSetOf<Int>()

    @Before
    fun setup() {
        Dispatchers.setMain(testDispatcher)
        api = mockk(relaxed = true)
        prefs = mockk(relaxed = true)
        every { prefs.isWrapDismissed(any()) } answers { firstArg<Int>() in dismissed }
        every { prefs.dismissWrap(any()) } answers { dismissed += firstArg<Int>() }
        coEvery { api.getProfile() } returns Response.success(User(id = 1, isAdmin = 0))
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    private fun wrap(year: Int = 2026, open: Boolean = true, eligible: Boolean = true) = Wrap(
        year = year,
        window = WrapWindow("$year-12-01", "${year + 1}-01-07", open),
        eligible = eligible,
        totalSeconds = 7200
    )

    private fun viewModel() = WrapViewModel(api, prefs, timeZoneId = { "America/Denver" })

    @Test
    fun `passes the device time zone and shows banner and profile entry`() = runTest {
        coEvery { api.getWrap(null, "America/Denver") } returns Response.success(wrap())

        val vm = viewModel()
        advanceUntilIdle()

        coVerify { api.getWrap(null, "America/Denver") }
        assertThat(vm.state.value.showBanner).isTrue()
        assertThat(vm.state.value.showProfileEntry).isTrue()
        assertThat(vm.state.value.wrap?.year).isEqualTo(2026)
    }

    @Test
    fun `dismissing hides the banner for that year but keeps the profile entry`() = runTest {
        coEvery { api.getWrap(any(), any()) } returns Response.success(wrap())
        val vm = viewModel()
        advanceUntilIdle()

        vm.dismissBanner()

        assertThat(vm.state.value.showBanner).isFalse()
        assertThat(vm.state.value.showProfileEntry).isTrue()
        assertThat(dismissed).containsExactly(2026)
    }

    @Test
    fun `last year's dismissal does not hide this year's banner`() = runTest {
        dismissed += 2025
        coEvery { api.getWrap(any(), any()) } returns Response.success(wrap(year = 2026))

        val vm = viewModel()
        advanceUntilIdle()

        assertThat(vm.state.value.showBanner).isTrue()
    }

    @Test
    fun `this year's dismissal survives a new view model`() = runTest {
        dismissed += 2026
        coEvery { api.getWrap(any(), any()) } returns Response.success(wrap(year = 2026))

        val vm = viewModel()
        advanceUntilIdle()

        assertThat(vm.state.value.showBanner).isFalse()
        assertThat(vm.state.value.showProfileEntry).isTrue()
    }

    @Test
    fun `members see nothing outside the window`() = runTest {
        coEvery { api.getWrap(any(), any()) } returns Response.success(wrap(open = false))

        val vm = viewModel()
        advanceUntilIdle()

        assertThat(vm.state.value.showBanner).isFalse()
        assertThat(vm.state.value.showProfileEntry).isFalse()
    }

    @Test
    fun `admins see an eligible wrap outside the window`() = runTest {
        coEvery { api.getProfile() } returns Response.success(User(id = 1, isAdmin = 1))
        coEvery { api.getWrap(any(), any()) } returns Response.success(wrap(open = false))

        val vm = viewModel()
        advanceUntilIdle()

        assertThat(vm.state.value.showBanner).isTrue()
        assertThat(vm.state.value.showProfileEntry).isTrue()
    }

    @Test
    fun `ineligible wrap shows nothing`() = runTest {
        coEvery { api.getWrap(any(), any()) } returns Response.success(wrap(eligible = false))

        val vm = viewModel()
        advanceUntilIdle()

        assertThat(vm.state.value.showBanner).isFalse()
        assertThat(vm.state.value.showProfileEntry).isFalse()
    }

    @Test
    fun `older server without the endpoint hides everything`() = runTest {
        coEvery { api.getWrap(any(), any()) } returns Response.error(404, "".toResponseBody(null))

        val vm = viewModel()
        advanceUntilIdle()

        assertThat(vm.state.value).isEqualTo(WrapUiState())
    }

    @Test
    fun `network failure hides everything`() = runTest {
        coEvery { api.getWrap(any(), any()) } throws IOException("offline")

        val vm = viewModel()
        advanceUntilIdle()

        assertThat(vm.state.value).isEqualTo(WrapUiState())
    }

    @Test
    fun `profile failure still shows an in-window wrap`() = runTest {
        coEvery { api.getProfile() } throws IOException("offline")
        coEvery { api.getWrap(any(), any()) } returns Response.success(wrap())

        val vm = viewModel()
        advanceUntilIdle()

        assertThat(vm.state.value.showProfileEntry).isTrue()
    }
}
