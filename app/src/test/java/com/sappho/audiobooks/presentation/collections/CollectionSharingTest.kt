package com.sappho.audiobooks.presentation.collections

import android.app.Application
import android.content.ComponentName
import androidx.activity.ComponentActivity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isToggleable
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTouchInput
import androidx.test.core.app.ApplicationProvider
import com.google.common.truth.Truth.assertThat
import com.sappho.audiobooks.data.remote.Collection
import com.sappho.audiobooks.data.remote.CollectionDetail
import com.sappho.audiobooks.data.remote.SapphoApi
import com.sappho.audiobooks.data.remote.UpdateCollectionRequest
import com.sappho.audiobooks.domain.model.Audiobook
import com.sappho.audiobooks.presentation.detail.AddToCollectionDialog
import com.sappho.audiobooks.presentation.detail.FinishedMenuItem
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.mockk
import org.junit.Rule
import org.junit.Test
import org.junit.rules.RuleChain
import org.junit.rules.TestWatcher
import org.junit.runner.Description
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import retrofit2.Response

/** Who sees which switch, label and button of a collection, and what is sent for it. */
@RunWith(RobolectricTestRunner::class)
class CollectionSharingTest {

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

    private fun text(text: String) = rule.onNodeWithText(text)
    // The dialogs are taller than the small screen of these tests
    private fun press(button: String) = text(button).performScrollTo().performClick()
    private fun allowAdds() = rule.onNode(isToggleable() and hasText("Let others add books"))
    // The Public switch of these dialogs carries no text of its own
    private fun public() = rule.onNode(
        isToggleable() and SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Switch) and
            !hasText("Let others add books")
    )

    private fun book(id: Int, title: String, canRemove: Int?) = Audiobook(
        id = id, title = title, author = null, narrator = null, series = null, seriesPosition = null,
        duration = 60, genre = null, publishYear = null, isbn = null, asin = null, description = null,
        coverImage = null, progress = null, canRemove = canRemove
    )

    private fun showCollection(
        isOwner: Int,
        allowAdds: Int?,
        isAdmin: Boolean = false,
        isPublic: Int = 1,
        books: List<Audiobook> = emptyList()
    ) {
        coEvery { api.getCollection(1) } returns Response.success(
            CollectionDetail(
                id = 1, name = "Sea stories", description = null, userId = 2, books = books, isPublic = isPublic,
                isOwner = isOwner, creatorUsername = "ann", createdAt = null, updatedAt = null, allowAdds = allowAdds
            )
        )
        coEvery { api.updateCollection(any(), any()) } returns Response.success(mockk(relaxed = true))
        val viewModel = CollectionDetailViewModel(api, mockk(relaxed = true))
        rule.setContent { CollectionDetailScreen(collectionId = 1, isAdmin = isAdmin, viewModel = viewModel) }
        rule.waitForIdle()
    }

    private fun editAndSave(change: () -> Unit = {}) {
        rule.onNodeWithContentDescription("Edit Collection").performClick()
        change()
        press("Save")
        rule.waitForIdle()
    }

    private fun verifySaved(isPublic: Boolean, allowAdds: Boolean?) {
        coVerify(exactly = 1) {
            api.updateCollection(1, UpdateCollectionRequest("Sea stories", null, isPublic, allowAdds))
        }
    }

    @Test
    fun `a new public collection is open unless its owner says no`() {
        val created = mutableListOf<Pair<Boolean, Boolean>>()
        rule.setContent {
            CreateCollectionDialog(isCreating = false, onDismiss = {}, onCreate = { _, _, isPublic, allowAdds ->
                created += isPublic to allowAdds
            })
        }
        text("Name").performTextInput("Sea stories")
        allowAdds().assertDoesNotExist()

        public().performScrollTo().performClick()
        allowAdds().assertIsOn()
        allowAdds().assert(hasText("Everyone can add books and remove the ones they added"))
        press("Create")

        allowAdds().performScrollTo().performClick()
        allowAdds().assert(hasText("Everyone can see it, only you can change it"))
        press("Create")

        assertThat(created).containsExactly(true to true, true to false).inOrder()
    }

    @Test
    fun `the owner sees the stored choice and can change it`() {
        showCollection(isOwner = 1, allowAdds = 0)
        text("Public · read only").assertIsDisplayed()

        editAndSave {
            allowAdds().assertIsOff()
            allowAdds().performScrollTo().performClick()
        }

        verifySaved(isPublic = true, allowAdds = true)
    }

    @Test
    fun `a private collection that goes public starts open`() {
        showCollection(isOwner = 1, allowAdds = 0, isPublic = 0)

        editAndSave {
            allowAdds().assertDoesNotExist()
            public().performScrollTo().performClick()
            allowAdds().assertIsOn()
        }

        verifySaved(isPublic = true, allowAdds = true)
    }

    @Test
    fun `an admin renames somebody's collection without the switches, and sends them unchanged`() {
        showCollection(isOwner = 0, allowAdds = 1, isAdmin = true)
        text("Public · anyone can add").assertIsDisplayed()

        editAndSave { rule.onNode(isToggleable()).assertDoesNotExist() }

        verifySaved(isPublic = true, allowAdds = true)
    }

    @Test
    fun `an older server gets and shows nothing new`() {
        showCollection(isOwner = 1, allowAdds = null)
        rule.onNodeWithText("Public ·", substring = true).assertDoesNotExist()

        editAndSave { allowAdds().assertDoesNotExist() }

        verifySaved(isPublic = true, allowAdds = null)
    }

    @Test
    fun `other people can't edit, and select only the books they may remove`() {
        showCollection(
            isOwner = 0, allowAdds = 1,
            books = listOf(book(5, "Aa", canRemove = 1), book(6, "Bb", canRemove = 0))
        )
        rule.onNodeWithContentDescription("Edit Collection").assertDoesNotExist()

        text("BB").performTouchInput { longClick() }
        text("1 selected").assertDoesNotExist()

        text("AA").performTouchInput { longClick() }
        text("1 selected").assertIsDisplayed()
        text("BB").performClick()
        text("1 selected").assertIsDisplayed()
    }

    @Test
    fun `the picker shows a book somebody else added as ticked and fixed`() {
        fun collection(id: Int, name: String) = Collection(
            id = id, name = name, description = null, userId = 2, bookCount = 1, firstCover = null, bookIds = null,
            isPublic = 1, isOwner = 0, creatorUsername = null, createdAt = null, updatedAt = null
        )
        rule.setContent {
            AddToCollectionDialog(
                collections = listOf(collection(1, "Mine"), collection(2, "Theirs")),
                bookCollections = setOf(2),
                lockedCollections = setOf(2),
                isLoading = false,
                onDismiss = {},
                onToggleCollection = {},
                onCreateCollection = { _, _, _ -> }
            )
        }

        text("Mine").assertIsEnabled()
        text("Theirs").assertIsNotEnabled()
        rule.onNodeWithContentDescription("In collection", useUnmergedTree = true).assertExists()
    }

    @Test
    fun `the finished item of a finished book takes the mark off`() {
        val clicked = mutableListOf<String>()
        rule.setContent {
            FinishedMenuItem(
                isFinished = true,
                onMarkFinished = { clicked += "finished" },
                onMarkNotFinished = { clicked += "not finished" }
            )
        }

        text("Mark Finished").assertDoesNotExist()
        text("Mark as not finished").performClick()

        assertThat(clicked).containsExactly("not finished")
    }
}
