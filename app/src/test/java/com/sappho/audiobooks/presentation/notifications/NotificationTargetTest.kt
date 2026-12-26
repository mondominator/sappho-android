package com.sappho.audiobooks.presentation.notifications

import androidx.compose.material3.Text
import androidx.navigation.NavHostController
import androidx.navigation.compose.ComposeNavigator
import androidx.navigation.compose.composable
import androidx.navigation.createGraph
import androidx.navigation.testing.TestNavHostController
import androidx.test.core.app.ApplicationProvider
import com.google.common.truth.Truth.assertThat
import com.sappho.audiobooks.presentation.main.open
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** Where a tap on a notification leads. */
@RunWith(RobolectricTestRunner::class)
class NotificationTargetTest {

    @Test
    fun `the wishlist needs no metadata`() {
        assertThat(NotificationTarget.of("wishlist_added", null)).isEqualTo(NotificationTarget.Wishlist)
        assertThat(NotificationTarget.of("wishlist_added", """{"audiobook_id":7}""")).isEqualTo(NotificationTarget.Wishlist)
    }

    @Test
    fun `books and collections lead where they did`() {
        assertThat(NotificationTarget.of("new_audiobook", """{"audiobook_id":7}""")).isEqualTo(NotificationTarget.Book(7))
        assertThat(NotificationTarget.of("new_public_collection", """{"collection_id":3}""")).isEqualTo(NotificationTarget.Collection(3))
        assertThat(NotificationTarget.of("collection_item_added", """{"collection_id":3,"audiobook_id":7}""")).isEqualTo(NotificationTarget.Book(7))
    }

    @Test
    fun `an unknown kind or broken metadata leads nowhere`() {
        for (metadata in listOf(null, "", "x", "[]", "{}", """{"audiobook_id":-1}""")) {
            assertThat(NotificationTarget.of("something_new", metadata)).isNull()
        }
    }

    @Test
    fun `the wishlist opens above the collections, once`() {
        val nav = navController()
        nav.open(NotificationTarget.Wishlist)
        val first = nav.currentBackStackEntry?.id
        assertThat(nav.routes()).containsExactly("home", "collections", "wishlist").inOrder()

        nav.open(NotificationTarget.Wishlist)
        assertThat(nav.routes()).containsExactly("home", "collections", "wishlist").inOrder()
        assertThat(nav.currentBackStackEntry?.id).isNotEqualTo(first)
    }

    private fun navController() = TestNavHostController(ApplicationProvider.getApplicationContext()).apply {
        navigatorProvider.addNavigator(ComposeNavigator())
        graph = createGraph(startDestination = "home") {
            for (route in listOf("home", "collections", "wishlist")) composable(route) { Text(route) }
        }
    }

    private fun NavHostController.routes() = currentBackStack.value.mapNotNull { it.destination.route }
}
