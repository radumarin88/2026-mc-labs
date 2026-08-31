package mobile.posts

import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import androidx.test.ext.junit.runners.AndroidJUnit4

@RunWith(AndroidJUnit4::class)
class MlKitTranslatorTest {
    private val translator = MlKitTranslator()

    @Test
    fun identifiesSpanish() = runTest {
        val tag = translator.identifyLanguage("Hola, donde esta la biblioteca")
        assertEquals("es", tag)
    }

    @Test
    fun identifiesEnglish() = runTest {
        val tag = translator.identifyLanguage("The quick brown fox jumps over the lazy dog")
        assertEquals("en", tag)
    }
}
