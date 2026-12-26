package com.sappho.audiobooks.presentation.wishlist

import android.app.Application
import android.content.ComponentName
import androidx.activity.ComponentActivity
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import androidx.test.core.app.ApplicationProvider
import com.google.common.truth.Truth.assertThat
import com.sappho.audiobooks.data.remote.Collection
import com.sappho.audiobooks.data.remote.SapphoApi
import com.sappho.audiobooks.data.remote.Wishlist
import com.sappho.audiobooks.data.remote.WishlistItem
import com.sappho.audiobooks.data.remote.WishlistItemRequest
import com.sappho.audiobooks.data.remote.WishlistOrderRequest
import com.sappho.audiobooks.data.remote.WishlistResponse
import com.sappho.audiobooks.data.remote.WishlistSettingsRequest
import com.sappho.audiobooks.presentation.collections.CollectionsScreen
import com.sappho.audiobooks.presentation.collections.CollectionsViewModel
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.mockk
import java.io.IOException
import kotlinx.coroutines.CompletableDeferred
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Rule
import org.junit.Test
import org.junit.rules.RuleChain
import org.junit.rules.TestWatcher
import org.junit.runner.Description
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import retrofit2.Response

/** What admins and other people see and can do, on the wishlist and among the collections. */
@RunWith(RobolectricTestRunner::class)
class WishlistScreenTest {

    private val rule = createComposeRule()

    // See AllBooksFilterRowTest: the release unit tests need the activity registered.
    @get:Rule
    val rules: RuleChain = RuleChain
        .outerRule(object : TestWatcher() {
            override fun starting(description: Description) {
                val app = ApplicationProvider.getApplicationContext<Application>()
                Shadows.shadowOf(app.packageManager).addActivityIfNotPresent(
                    ComponentName(app.packageName, ComponentActivity::class.java.name)
                )
            }
        })
        .around(rule)

    private val api = mockk<SapphoApi>()
    private var wentBack = 0
    private var opened = 0

    private fun list(canManage: Boolean, isPublic: Boolean = true) = Wishlist(
        name = "Wishlist",
        isPublic = isPublic,
        canManage = canManage,
        items = listOf(
            WishlistItem(1, "Tin Harbour", "Ann", canEdit = canManage),
            WishlistItem(2, "Salt and Lantern", "Bob", canEdit = true)
        )
    )

    private fun serverHas(wishlist: Wishlist?, canCreate: Boolean = false) {
        coEvery { api.getWishlist() } returns Response.success(WishlistResponse(wishlist, canCreate))
    }

    private fun showWishlist() {
        val viewModel = WishlistViewModel(api, mockk(relaxed = true))
        rule.setContent { WishlistScreen(onBackClick = { wentBack++ }, viewModel = viewModel) }
        rule.waitForIdle()
    }

    private fun showCollections(collections: List<Collection> = emptyList()) {
        coEvery { api.getCollections() } returns Response.success(collections)
        val viewModel = CollectionsViewModel(api, mockk(relaxed = true))
        val wishlistViewModel = WishlistViewModel(api, mockk(relaxed = true))
        rule.setContent {
            CollectionsScreen(
                onWishlistClick = { opened++ },
                viewModel = viewModel,
                wishlistViewModel = wishlistViewModel
            )
        }
        rule.waitForIdle()
    }

    private fun text(text: String) = rule.onNodeWithText(text)
    private fun button(description: String) = rule.onNodeWithContentDescription(description)

    @Test
    fun `other people add lines and change only their own`() {
        serverHas(list(canManage = false))
        coEvery { api.addWishlistItem(any()) } returns Response.success(WishlistItem(3, "New", "Bob", true))
        showWishlist()

        text("Ann").assertIsDisplayed()
        button("Options for Salt and Lantern").assertIsDisplayed()
        button("Options for Tin Harbour").assertDoesNotExist()
        button("Drag to move Tin Harbour").assertDoesNotExist()
        button("Wishlist options").assertDoesNotExist()

        text("Add").assertIsNotEnabled()
        text("Add a book or author").performTextInput("New")
        text("Add").performClick()
        coVerify { api.addWishlistItem(WishlistItemRequest("New")) }
        button("Options for New").assertIsDisplayed()
        text("Add a book or author").assertIsDisplayed()
    }

    @Test
    fun `a new line at the end of a long list comes into view`() {
        val many = (1..40).map { WishlistItem(it, "Book $it", "Ann", canEdit = false) }
        serverHas(list(canManage = false).copy(items = many))
        coEvery { api.addWishlistItem(any()) } returns Response.success(WishlistItem(41, "New", "Bob", true))
        showWishlist()
        text("Book 1").assertIsDisplayed()

        text("Add a book or author").performTextInput("New")
        text("Add").performClick()
        text("New").assertIsDisplayed()
    }

    @Test
    fun `an admin moves, edits and removes any line`() {
        serverHas(list(canManage = true))
        coEvery { api.reorderWishlist(any()) } returns Response.success(Unit)
        coEvery { api.updateWishlistItem(1, any()) } returns
            Response.success(WishlistItem(1, "Tin Harbour, Cy Holt", "Ann", true))
        coEvery { api.removeWishlistItem(2) } returns Response.success(Unit)
        showWishlist()

        button("Drag to move Tin Harbour").assertIsDisplayed()
        button("Options for Salt and Lantern").performClick()
        text("Move down").assertDoesNotExist()
        text("Move up").performClick()
        coVerify { api.reorderWishlist(WishlistOrderRequest(listOf(2, 1))) }

        button("Options for Tin Harbour").performClick()
        text("Edit").performClick()
        text("Book or author").performTextInput("Mr. ")
        text("Save").performClick()
        coVerify { api.updateWishlistItem(1, any()) }
        text("Tin Harbour, Cy Holt").assertIsDisplayed()

        button("Options for Salt and Lantern").performClick()
        text("Remove").performClick()
        text("Remove this line?").assertIsDisplayed()
        text("Remove").performClick()
        text("Salt and Lantern").assertDoesNotExist()
        // One line left: no order to change.
        button("Drag to move Tin Harbour, Cy Holt").assertDoesNotExist()
    }

    @Test
    fun `an admin makes it private, then deletes it`() {
        serverHas(list(canManage = true))
        coEvery { api.updateWishlist(any()) } returns
            Response.success(WishlistResponse(list(canManage = true, isPublic = false), canCreate = false))
        coEvery { api.deleteWishlist() } returns Response.success(Unit)
        showWishlist()

        button("Wishlist options").performClick()
        text("Settings").performClick()
        text("Everyone with an account", substring = true).assertIsDisplayed()
        text("Public Wishlist").performClick()
        text("Only admins can see this wishlist.").assertIsDisplayed()
        text("Save").performClick()
        coVerify { api.updateWishlist(WishlistSettingsRequest(isPublic = false)) }
        // Only admins see it now, so the names say nothing.
        text("Ann").assertDoesNotExist()

        button("Wishlist options").performClick()
        text("Delete Wishlist").performClick()
        text("Delete").performClick()
        rule.waitForIdle()
        assertThat(wentBack).isEqualTo(1)
    }

    @Test
    fun `goes back when there is nothing to show, and says why a change failed`() {
        serverHas(list(canManage = false))
        coEvery { api.addWishlistItem(any()) } returns
            Response.error(409, """{"error": "The wishlist is full"}""".toResponseBody())
        showWishlist()
        text("Add a book or author").performTextInput("New")
        text("Add").performClick()
        text("The wishlist is full").assertIsDisplayed()
        text("OK").performClick()
        text("The wishlist is full").assertDoesNotExist()
        text("New").assertIsDisplayed()
        assertThat(wentBack).isEqualTo(0)

        serverHas(null)
        text("Add").performClick()
        rule.waitForIdle()
        assertThat(wentBack).isEqualTo(1)
    }

    @Test
    fun `text typed during a slow add stays`() {
        serverHas(list(canManage = false))
        val answer = CompletableDeferred<Response<WishlistItem>>()
        coEvery { api.addWishlistItem(any()) } coAnswers { answer.await() }
        showWishlist()
        text("Add a book or author").performTextInput("First")
        text("Add").performClick()
        text("Add").assertIsNotEnabled()
        rule.onNode(hasSetTextAction()).performTextReplacement("Second")
        answer.complete(Response.success(WishlistItem(3, "First", "Bob", true)))
        text("First").assertIsDisplayed()
        text("Second").assertIsDisplayed()
        text("Add").assertIsEnabled()
    }

    @Test
    fun `a failed edit keeps what was typed`() {
        serverHas(list(canManage = false))
        coEvery { api.updateWishlistItem(2, any()) } returns
            Response.error(500, """{"error": "The server is busy"}""".toResponseBody())
        showWishlist()
        button("Options for Salt and Lantern").performClick()
        text("Edit").performClick()
        text("Book or author").performTextReplacement("Salt, Lantern, Sea")
        text("Save").performClick()
        text("The server is busy").assertIsDisplayed()
        text("Salt, Lantern, Sea").assertIsDisplayed()

        coEvery { api.updateWishlistItem(2, any()) } returns
            Response.success(WishlistItem(2, "Salt, Lantern, Sea", "Bob", true))
        text("Save").performClick()
        text("Edit Line").assertDoesNotExist()
        button("Options for Salt, Lantern, Sea").assertIsDisplayed()
    }

    @Test
    fun `offline it says why nothing opened`() {
        coEvery { api.getWishlist() } throws IOException("Unable to resolve host")
        showWishlist()
        text("The wishlist could not be loaded.").assertIsDisplayed()
        assertThat(wentBack).isEqualTo(0)

        serverHas(list(canManage = false))
        text("Retry").performClick()
        text("Tin Harbour").assertIsDisplayed()
    }

    @Test
    fun `an admin without collections can make the wishlist`() {
        serverHas(null, canCreate = true)
        coEvery { api.createWishlist(any()) } returns
            Response.success(WishlistResponse(list(canManage = true, isPublic = false), canCreate = false))
        showCollections()

        text("Create Wishlist").performClick()
        text("Create").performClick()
        coVerify { api.createWishlist(WishlistSettingsRequest("Wishlist", false)) }
        text("2 lines", substring = true).performClick()
        assertThat(opened).isEqualTo(1)
        button("Create Collection").performClick()
        text("New Wishlist").assertDoesNotExist()
    }

    @Test
    fun `the plus offers both while there is no wishlist yet`() {
        serverHas(null, canCreate = true)
        showCollections()
        button("Create").performClick()
        text("New Wishlist").performClick()
        text("Only admins can see this wishlist.").assertIsDisplayed()
    }

    @Test
    fun `nothing about a wishlist on an older server`() {
        coEvery { api.getWishlist() } returns Response.error(404, "{}".toResponseBody())
        showCollections()
        text("No collections yet").assertIsDisplayed()
        rule.onNodeWithText("ishlist", substring = true).assertDoesNotExist()
        button("Create Collection").assertIsDisplayed()
    }

    private fun text(text: String, substring: Boolean) = rule.onNodeWithText(text, substring = substring)
}
