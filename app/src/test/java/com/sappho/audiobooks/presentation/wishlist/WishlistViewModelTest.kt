package com.sappho.audiobooks.presentation.wishlist

import com.google.common.truth.Truth.assertThat
import com.sappho.audiobooks.data.remote.SapphoApi
import com.sappho.audiobooks.data.remote.Wishlist
import com.sappho.audiobooks.data.remote.WishlistItem
import com.sappho.audiobooks.data.remote.WishlistItemRequest
import com.sappho.audiobooks.data.remote.WishlistOrderRequest
import com.sappho.audiobooks.data.remote.WishlistResponse
import com.sappho.audiobooks.data.remote.WishlistSettingsRequest
import com.sappho.audiobooks.data.repository.AuthRepository
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import java.io.IOException
import kotlinx.coroutines.CompletableDeferred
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
    private val authRepository = mockk<AuthRepository> {
        every { getCachedDisplayName() } returns "Ann"
        every { getCachedUsername() } returns "ann1"
        every { currentSession() } returns null
    }
    private fun wishlistViewModel() = WishlistViewModel(api, authRepository)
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

        val state = wishlistViewModel().state.value

        assertThat(state).isEqualTo(WishlistUiState(hasAnswered = true))
    }

    @Test
    fun `a private list is hidden, and an admin without one may make it`() {
        serverHas(WishlistResponse(wishlist = null, canCreate = false))
        val viewModel = wishlistViewModel()
        assertThat(viewModel.state.value).isEqualTo(WishlistUiState(hasAnswered = true))

        serverHas(WishlistResponse(wishlist = null, canCreate = true))
        viewModel.load()
        assertThat(viewModel.state.value.wishlist).isNull()
        assertThat(viewModel.state.value.canCreate).isTrue()
    }

    @Test
    fun `a failed reload keeps what is on screen`() {
        val viewModel = wishlistViewModel()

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
        val viewModel = wishlistViewModel()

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
        val viewModel = wishlistViewModel()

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
        val viewModel = wishlistViewModel()

        viewModel.add("  New ") { saved++ }
        viewModel.edit(mine, " Tin Harbor ") { saved++ }
        viewModel.edit(mine, "Tin Harbour ") { saved++ }
        viewModel.remove(list.items[1])

        assertThat(viewModel.texts()).containsExactly("Tin Harbor", "Salt and Lantern", "New").inOrder()
        coVerify(exactly = 1) { api.addWishlistItem(WishlistItemRequest("New")) }
        coVerify(exactly = 1) { api.updateWishlistItem(1, WishlistItemRequest("Tin Harbor")) }
        assertThat(saved).isEqualTo(3)
    }

    @Test
    fun `a drag is sent once, when it is over`() {
        coEvery { api.reorderWishlist(any()) } returns Response.success(Unit)
        val viewModel = wishlistViewModel()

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
        val viewModel = wishlistViewModel()

        viewModel.delete()
        viewModel.saveOrder()

        assertThat(viewModel.state.value.wishlist).isNull()
        assertThat(viewModel.state.value.error).isNull()
    }

    @Test
    fun `a failed change says why and shows what the server has`() {
        val viewModel = wishlistViewModel()

        coEvery { api.reorderWishlist(any()) } throws IOException("offline")
        viewModel.move(2, 0)
        viewModel.saveOrder()
        assertThat(viewModel.state.value.error).isEqualTo(NO_CONNECTION)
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

    // Slow and lost answers

    private fun line(id: Int, text: String, by: String? = "Ann") = WishlistItem(id, text, by, canEdit = true)
    private fun serverHasAlso(item: WishlistItem) =
        serverHas(WishlistResponse(list.copy(items = list.items + item), canCreate = false))
    private fun adds(times: Int) = coVerify(exactly = times) { api.addWishlistItem(any()) }

    @Test
    fun `a line whose answer was lost is not added again`() {
        val viewModel = wishlistViewModel()
        coEvery { api.addWishlistItem(any()) } throws IOException("timeout")
        serverHasAlso(line(4, "Red Kite"))

        viewModel.add("Red  Kite ") { saved++ }

        assertThat(saved).isEqualTo(1)
        assertThat(viewModel.state.value.error).isNull()
        assertThat(viewModel.state.value.wishlist?.items?.last()).isEqualTo(line(4, "Red Kite"))
    }

    @Test
    fun `while the list cannot be loaded, the next add of the same text looks first`() {
        val viewModel = wishlistViewModel()
        coEvery { api.addWishlistItem(any()) } throws IOException("timeout")
        coEvery { api.getWishlist() } throws IOException("timeout")
        viewModel.add("Red Kite") { saved++ }
        viewModel.add("Red Kite") { saved++ }
        assertThat(viewModel.state.value.error).isEqualTo(NO_CONNECTION)
        assertThat(saved).isEqualTo(0)
        adds(1)

        serverHasAlso(line(4, "Red Kite"))
        viewModel.add("Red Kite") { saved++ }
        assertThat(saved).isEqualTo(1)
        assertThat(viewModel.state.value.error).isNull()
        adds(1)

        // Wanted a second time, now that the first one is known.
        coEvery { api.addWishlistItem(any()) } returns Response.success(line(5, "Red Kite"))
        viewModel.add("Red Kite") { saved++ }
        assertThat(saved).isEqualTo(2)
        adds(2)
    }

    @Test
    fun `only a new line of this person counts as saved`() {
        val viewModel = wishlistViewModel()
        coEvery { api.addWishlistItem(any()) } throws IOException("timeout")
        viewModel.add(mine.text) { saved++ }
        serverHasAlso(line(4, "Red Kite", by = "Bob"))
        viewModel.add("Red Kite") { saved++ }
        assertThat(saved).isEqualTo(0)

        coEvery { api.addWishlistItem(any()) } returns Response.success(line(5, "Red Kite"))
        viewModel.add("Red Kite") { saved++ }
        assertThat(saved).isEqualTo(1)
        adds(3)
    }

    @Test
    fun `a reload during a slow add shows the line once`() {
        val viewModel = wishlistViewModel()
        val answer = CompletableDeferred<Response<WishlistItem>>()
        coEvery { api.addWishlistItem(any()) } coAnswers { answer.await() }
        viewModel.add("New") { saved++ }
        serverHasAlso(line(4, "New"))
        viewModel.load()
        answer.complete(Response.success(line(4, "New")))

        assertThat(viewModel.state.value.wishlist?.items?.map { it.id }).containsExactly(1, 2, 3, 4).inOrder()
        assertThat(saved).isEqualTo(1)
    }

    @Test
    fun `a reload older than an add does not hide the line`() {
        val viewModel = wishlistViewModel()
        val old = CompletableDeferred<Response<WishlistResponse>>()
        coEvery { api.getWishlist() } coAnswers { old.await() }
        coEvery { api.addWishlistItem(any()) } returns Response.success(line(4, "New"))
        viewModel.load()
        serverHasAlso(line(4, "New"))
        viewModel.add("New") { saved++ }
        old.complete(Response.success(WishlistResponse(list, canCreate = false)))

        assertThat(viewModel.state.value.wishlist?.items?.map { it.id }).containsExactly(1, 2, 3, 4).inOrder()
    }

    @Test
    fun `finishing another change does not allow a second add`() {
        val viewModel = wishlistViewModel()
        val answer = CompletableDeferred<Response<WishlistItem>>()
        coEvery { api.addWishlistItem(any()) } coAnswers { answer.await() }
        coEvery { api.removeWishlistItem(2) } returns Response.success(Unit)
        viewModel.add("New") { saved++ }
        viewModel.remove(list.items[1])
        assertThat(viewModel.state.value.isAdding).isTrue()
        assertThat(viewModel.state.value.isSaving).isFalse()

        viewModel.add("New") { saved++ }
        answer.complete(Response.success(line(4, "New")))
        assertThat(viewModel.state.value.isAdding).isFalse()
        adds(1)
    }

    @Test
    fun `offline says why there is nothing, until there is an answer`() {
        coEvery { api.getWishlist() } throws IOException("Unable to resolve host")
        val viewModel = wishlistViewModel()
        assertThat(viewModel.state.value)
            .isEqualTo(WishlistUiState(hasAnswered = true, loadError = NO_CONNECTION))
        coEvery { api.getWishlist() } returns Response.error(502, "<html>".toResponseBody())
        viewModel.load()
        assertThat(viewModel.state.value.loadError).contains("502")

        serverHas(WishlistResponse(list, canCreate = false))
        viewModel.load()
        assertThat(viewModel.state.value).isEqualTo(WishlistUiState(wishlist = list, hasAnswered = true))
    }

    private companion object {
        const val NO_CONNECTION = "Can't reach the server. Check your connection."
    }
}
