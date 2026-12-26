package com.sappho.audiobooks.presentation.wishlist

import com.google.common.truth.Truth.assertThat
import com.sappho.audiobooks.data.remote.SapphoApi
import com.sappho.audiobooks.data.remote.Wishlist
import com.sappho.audiobooks.data.remote.WishlistItem
import com.sappho.audiobooks.data.remote.WishlistItemRequest
import com.sappho.audiobooks.data.remote.WishlistOrderRequest
import com.sappho.audiobooks.data.remote.WishlistResponse
import com.sappho.audiobooks.data.remote.WishlistSettingsRequest
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.mockk
import java.io.IOException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.After
import org.junit.Before
import org.junit.Test
import retrofit2.Response

/** The server's one wishlist: hidden when there is none to see, and only what was changed is sent. */
@OptIn(ExperimentalCoroutinesApi::class)
class WishlistViewModelTest {

    private val api = mockk<SapphoApi>()
    private val mine = WishlistItem(1, "Tin Harbour", "Ann", canEdit = true)
    private val list = Wishlist(
        name = "Wishlist",
        isPublic = true,
        canManage = true,
        items = listOf(
            mine,
            WishlistItem(2, "Anything by Bo Marsh", "Bob", canEdit = true),
            WishlistItem(3, "Salt and Lantern", null, canEdit = true)
        )
    )
    private var saved = 0

    @Before
    fun setup() {
        Dispatchers.setMain(UnconfinedTestDispatcher())
        serverHas(WishlistResponse(list, canCreate = false))
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    private fun serverHas(answer: WishlistResponse) {
        coEvery { api.getWishlist() } returns Response.success(answer)
    }

    private fun <T> refused(code: Int, error: String): Response<T> =
        Response.error(code, """{"error": "$error"}""".toResponseBody())

    private fun WishlistViewModel.texts() = state.value.wishlist?.items?.map { it.text }

    @Test
    fun `an older server has nothing to show or make, and says so without an error`() {
        coEvery { api.getWishlist() } returns refused(404, "Not found")

        val state = WishlistViewModel(api).state.value

        assertThat(state).isEqualTo(WishlistUiState(hasAnswered = true))
    }

    @Test
    fun `a private list is hidden, and an admin without one may make it`() {
        serverHas(WishlistResponse(wishlist = null, canCreate = false))
        val viewModel = WishlistViewModel(api)
        assertThat(viewModel.state.value).isEqualTo(WishlistUiState(hasAnswered = true))

        serverHas(WishlistResponse(wishlist = null, canCreate = true))
        viewModel.load()
        assertThat(viewModel.state.value.wishlist).isNull()
        assertThat(viewModel.state.value.canCreate).isTrue()
    }

    @Test
    fun `a failed reload keeps what is on screen`() {
        val viewModel = WishlistViewModel(api)

        coEvery { api.getWishlist() } throws IOException("offline")
        viewModel.load()
        coEvery { api.getWishlist() } returns refused(500, "Internal server error")
        viewModel.load()

        assertThat(viewModel.state.value).isEqualTo(WishlistUiState(wishlist = list, hasAnswered = true))
    }

    @Test
    fun `an admin makes the wishlist`() {
        serverHas(WishlistResponse(wishlist = null, canCreate = true))
        coEvery { api.createWishlist(any()) } returns Response.success(WishlistResponse(list, canCreate = false))
        val viewModel = WishlistViewModel(api)

        viewModel.create(" Wishlist ", isPublic = true) { saved++ }

        coVerify { api.createWishlist(WishlistSettingsRequest("Wishlist", true)) }
        assertThat(viewModel.state.value).isEqualTo(WishlistUiState(wishlist = list, hasAnswered = true))
        assertThat(saved).isEqualTo(1)
    }

    @Test
    fun `settings send only what was changed, and nothing when nothing was`() {
        // Another admin made it private since; a rename must not make it public again.
        val renamed = list.copy(name = "Wishes", isPublic = false)
        coEvery { api.updateWishlist(any()) } returns Response.success(WishlistResponse(renamed, canCreate = false))
        val viewModel = WishlistViewModel(api)

        viewModel.saveSettings("Wishlist", true, opened = list) { saved++ }
        coVerify(exactly = 0) { api.updateWishlist(any()) }

        viewModel.saveSettings("Wishes ", true, opened = list) { saved++ }
        viewModel.saveSettings("Wishlist", false, opened = list) { saved++ }
        coVerify(exactly = 1) { api.updateWishlist(WishlistSettingsRequest(name = "Wishes", isPublic = null)) }
        coVerify(exactly = 1) { api.updateWishlist(WishlistSettingsRequest(name = null, isPublic = false)) }
        assertThat(viewModel.state.value.wishlist).isEqualTo(renamed)
        assertThat(saved).isEqualTo(3)
    }

    @Test
    fun `lines are added, edited and removed`() {
        coEvery { api.addWishlistItem(any()) } returns Response.success(WishlistItem(4, "New", "Ann", true))
        coEvery { api.updateWishlistItem(1, any()) } returns Response.success(mine.copy(text = "Tin Harbor"))
        coEvery { api.removeWishlistItem(2) } returns Response.success(Unit)
        val viewModel = WishlistViewModel(api)

        viewModel.add("  New ") { saved++ }
        viewModel.edit(mine, " Tin Harbor ")
        viewModel.edit(mine, "Tin Harbour ")
        viewModel.remove(list.items[1])

        assertThat(viewModel.texts()).containsExactly("Tin Harbor", "Salt and Lantern", "New").inOrder()
        coVerify(exactly = 1) { api.addWishlistItem(WishlistItemRequest("New")) }
        coVerify(exactly = 1) { api.updateWishlistItem(1, WishlistItemRequest("Tin Harbor")) }
        assertThat(saved).isEqualTo(1)
    }

    @Test
    fun `a drag is sent once, when it is over`() {
        coEvery { api.reorderWishlist(any()) } returns Response.success(Unit)
        val viewModel = WishlistViewModel(api)

        viewModel.move(2, 1)
        viewModel.move(1, 0)
        viewModel.move(0, 9)
        coVerify(exactly = 0) { api.reorderWishlist(any()) }
        viewModel.saveOrder()

        coVerify(exactly = 1) { api.reorderWishlist(WishlistOrderRequest(listOf(3, 1, 2))) }
        assertThat(viewModel.state.value.wishlist?.items?.map { it.id }).containsExactly(3, 1, 2).inOrder()
    }

    @Test
    fun `deleting hides it`() {
        coEvery { api.deleteWishlist() } returns Response.success(Unit)
        val viewModel = WishlistViewModel(api)

        viewModel.delete()
        viewModel.saveOrder()

        assertThat(viewModel.state.value.wishlist).isNull()
        assertThat(viewModel.state.value.error).isNull()
    }

    @Test
    fun `a failed change says why and shows what the server has`() {
        val viewModel = WishlistViewModel(api)

        coEvery { api.reorderWishlist(any()) } throws IOException("offline")
        viewModel.move(2, 0)
        viewModel.saveOrder()
        assertThat(viewModel.state.value.error).isEqualTo("offline")
        assertThat(viewModel.state.value.wishlist).isEqualTo(list)
        viewModel.clearError()
        assertThat(viewModel.state.value.error).isNull()

        // Made private meanwhile: it disappears for this person.
        coEvery { api.addWishlistItem(any()) } returns refused(404, "Wishlist not found")
        serverHas(WishlistResponse(wishlist = null, canCreate = false))
        viewModel.add("New") { saved++ }
        assertThat(viewModel.state.value)
            .isEqualTo(WishlistUiState(hasAnswered = true, error = "Wishlist not found"))
        assertThat(saved).isEqualTo(0)
    }
}
