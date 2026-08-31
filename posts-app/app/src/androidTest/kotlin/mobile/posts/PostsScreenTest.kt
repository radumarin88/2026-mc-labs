package mobile.posts

import androidx.activity.ComponentActivity
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * A UI test: the top of the testing pyramid. It renders the real stateless PostsScreen with a given
 * state on a device or emulator and checks what the user sees and what a tap reports. Because the
 * screen is stateless (Lab 4), the test just passes a state in, no ViewModel, no Hilt, no network.
 * Do not edit the test. Run: `./gradlew connectedDebugAndroidTest`.
 */
@RunWith(AndroidJUnit4::class)
class PostsScreenTest {

    @get:Rule
    val rule = createAndroidComposeRule<ComponentActivity>()

    private fun render(
        state: PostsUiState,
        onToggleBookmark: (Int) -> Unit = {},
        onOpenPost: (Int) -> Unit = {},
        onRetry: () -> Unit = {},
    ) = rule.setContent {
        AppTheme {
            PostsScreen(
                state = state,
                onQueryChange = {},
                onShowBookmarkedOnlyChange = {},
                onToggleBookmark = onToggleBookmark,
                onOpenPost = onOpenPost,
                onRetry = onRetry,
            )
        }
    }

    @Test
    fun success_state_shows_the_posts() {
        render(PostsUiState(posts = listOf(Post(1, "A headline", "the body")), isLoading = false))
        rule.onNodeWithText("A headline").assertIsDisplayed()
        rule.onNodeWithText("the body").assertIsDisplayed()
    }

    @Test
    fun error_state_shows_a_retry_that_reports_the_event() {
        var retried = false
        render(PostsUiState(errorMessage = "Boom", isLoading = false), onRetry = { retried = true })
        rule.onNodeWithText("Retry").assertIsDisplayed()
        rule.onNodeWithText("Retry").performClick()
        assertEquals(true, retried)
    }

    @Test
    fun tapping_save_reports_the_post_id() {
        var toggled: Int? = null
        render(
            PostsUiState(posts = listOf(Post(7, "Save me", "body")), isLoading = false),
            onToggleBookmark = { toggled = it },
        )
        rule.onNodeWithText("Save").performClick()
        assertEquals(7, toggled)
    }

    @Test
    fun tapping_a_row_opens_that_post() {
        var opened: Int? = null
        render(
            PostsUiState(posts = listOf(Post(4, "Open me", "the body")), isLoading = false),
            onOpenPost = { opened = it },
        )
        rule.onNodeWithText("Open me").performClick()
        assertEquals(4, opened)
    }
}
