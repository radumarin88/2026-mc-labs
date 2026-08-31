package mobile.posts

import com.google.mlkit.nl.languageid.LanguageIdentification
import com.google.mlkit.nl.translate.TranslateLanguage
import com.google.mlkit.nl.translate.Translation
import com.google.mlkit.nl.translate.TranslatorOptions
import kotlinx.coroutines.tasks.await
import javax.inject.Inject

/** The result of translating a post: the translated text, plus the language ML Kit detected. */
data class TranslationResult(
    val sourceLanguage: String,
    val translatedText: String,
)

/**
 * The on-device INTELLIGENCE boundary. The rest of the app depends on this interface, not on ML Kit,
 * so the placement of the computation (on-device here, but it could be a cloud call behind the same
 * interface) is a single swappable decision, and unit tests can use a fake with no device.
 */
interface PostTranslator {
    /** BCP-47 tag of the text's language ("en", "es", ...), or "und" if ML Kit cannot tell. */
    suspend fun identifyLanguage(text: String): String

    /** Translate [text] into [targetLanguage] on-device, downloading the model on first use. */
    suspend fun translate(text: String, targetLanguage: String): TranslationResult
}

/** ML Kit implementation: runs entirely on the device. Language ID is bundled; translation downloads a per-language model once, then works offline. */
class MlKitTranslator @Inject constructor() : PostTranslator {

    override suspend fun identifyLanguage(text: String): String =
        LanguageIdentification.getClient().identifyLanguage(text).await()

    override suspend fun translate(text: String, targetLanguage: String): TranslationResult {
        val sourceTag = identifyLanguage(text)
        val source = TranslateLanguage.fromLanguageTag(sourceTag) ?: TranslateLanguage.ENGLISH
        val client = Translation.getClient(
            TranslatorOptions.Builder()
                .setSourceLanguage(source)
                .setTargetLanguage(targetLanguage)
                .build()
        )
        return client.use { translator ->
            translator.downloadModelIfNeeded().await()
            val translated = translator.translate(text).await()
            TranslationResult(sourceLanguage = sourceTag, translatedText = translated)
        }
    }
}
