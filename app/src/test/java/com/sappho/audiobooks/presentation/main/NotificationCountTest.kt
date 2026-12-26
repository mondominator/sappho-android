package com.sappho.audiobooks.presentation.main

import com.google.common.truth.Truth.assertThat
import com.sappho.audiobooks.data.remote.NotificationItem
import com.sappho.audiobooks.data.remote.SapphoApi
import com.sappho.audiobooks.data.remote.UnreadCount
import io.mockk.coEvery
import io.mockk.mockk
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Before
import org.junit.Test
import retrofit2.Response

/** The number on the bell counts what is unread, and nothing else changes it. */
@OptIn(ExperimentalCoroutinesApi::class)
class NotificationCountTest {

    private val dispatcher = UnconfinedTestDispatcher()
    private val api = mockk<SapphoApi>(relaxed = true)

    @Before
    fun setup() {
        Dispatchers.setMain(dispatcher)
        coEvery { api.getUnreadNotificationCount() } returns Response.success(UnreadCount(2))
        coEvery { api.getNotifications(any()) } returns
            Response.success(listOf(item(3), item(2), item(1, isRead = 1)))
        coEvery { api.markNotificationRead(any()) } returns Response.success(Unit)
    }

    @After
    fun tearDown() = Dispatchers.resetMain()

    private fun item(id: Int, isRead: Int = 0) = NotificationItem(
        id = id, type = "new_audiobook", title = "New", message = "Book $id",
        metadata = null, createdAt = "2026-12-26 10:00:00", isRead = isRead
    )

    private fun viewModel() = MainViewModel(
        api, mockk(relaxed = true), mockk(relaxed = true), mockk(relaxed = true),
        mockk(relaxed = true), mockk(relaxed = true), mockk(relaxed = true), mockk(relaxed = true)
    ).apply { loadNotifications() }

    @Test
    fun `an unread one lowers it, once`() {
        val viewModel = viewModel()
        assertThat(viewModel.unreadNotificationCount.value).isEqualTo(2)
        repeat(2) { viewModel.markNotificationRead(3) }
        assertThat(viewModel.unreadNotificationCount.value).isEqualTo(1)
    }

    @Test
    fun `one that was read already does not lower it`() {
        val viewModel = viewModel()
        viewModel.markNotificationRead(1)
        assertThat(viewModel.unreadNotificationCount.value).isEqualTo(2)
    }
}
