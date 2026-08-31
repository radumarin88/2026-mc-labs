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
 * UI tests for the stateless detail screen (Lab 10): the on-device translation lives here now. The
 * screen is stateless, so the test passes a post + translation state in and checks what appears and what
 * a tap reports. Run: `./gradlew connectedDebugAndroidTest`.
 */
@RunWith(AndroidJUnit4::class)
class PostDetailScreenTest {

    @get:Rule
    val rule = createAndroidComposeRule<ComponentActivity>()

    private val samplePost = Post(3, "A headline", "the body")

    private fun render(
        translation: TranslationUiState? = null,
        onTranslate: () -> Unit = {},
    ) = rule.setContent {
        AppTheme {
            PostDetailScreen(
                post = samplePost,
                bookmarked = false,
                translation = translation,
                onToggleBookmark = {},
                onTranslate = onTranslate,
                onBack = {},
            )
        }
    }

    @Test
    fun shows_the_full_post() {
        render()
        rule.onNodeWithText("A headline").assertIsDisplayed()
        rule.onNodeWithText("the body").assertIsDisplayed()
    }

    @Test
    fun tapping_translate_reports_the_event() {
        var translated = false
        render(onTranslate = { translated = true })
        rule.onNodeWithText("Translate").performClick()
        assertEquals(true, translated)
    }

    @Test
    fun a_finished_translation_is_shown() {
        render(translation = TranslationUiState.Done(sourceLanguage = "en", text = "el cuerpo"))
        rule.onNodeWithText("From en: el cuerpo").assertIsDisplayed()
    }
}
