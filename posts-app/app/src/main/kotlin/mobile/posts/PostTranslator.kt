package mobile.posts

import javax.inject.Inject

/** The result of translating a post: the translated text, plus the language ML Kit detected. Provided. */
data class TranslationResult(
    val sourceLanguage: String,
    val translatedText: String,
)

/**
 * The on-device INTELLIGENCE boundary (provided). The rest of the app depends on this interface, not
 * on ML Kit, so the placement of the computation (on-device here, but it could be a cloud call behind
 * the same interface) is a single swappable decision, and unit tests can use a fake with no device.
 */
interface PostTranslator {
    /** BCP-47 tag of the text's language ("en", "es", ...), or "und" if ML Kit cannot tell. */
    suspend fun identifyLanguage(text: String): String

    /** Translate [text] into [targetLanguage] on-device, downloading the model on first use. */
    suspend fun translate(text: String, targetLanguage: String): TranslationResult
}

/**
 * Exercise 2. The ML Kit implementation: runs entirely on the device.
 *
 * Implement the two members with ML Kit (add the dependencies in exercise 1 first):
 *   - identifyLanguage(text): return LanguageIdentification.getClient().identifyLanguage(text).await().
 *     Its model is BUNDLED, so this needs no download and no network.
 *   - translate(text, targetLanguage): identify the source language; build a translator with
 *     Translation.getClient(TranslatorOptions.Builder().setSourceLanguage(...).setTargetLanguage(...)
 *     .build()), where the languages come from TranslateLanguage.fromLanguageTag(tag); then
 *     downloadModelIfNeeded().await() (downloads once, then offline) and translate(text).await().
 *     Return TranslationResult(sourceLanguage, translatedText). Close the client with use { }.
 *
 * The .await() bridge comes from kotlinx-coroutines-play-services (kotlinx.coroutines.tasks.await).
 */
class MlKitTranslator @Inject constructor() : PostTranslator {

    override suspend fun identifyLanguage(text: String): String =
        TODO("Lab 10 exercise 2: identify the language on-device with ML Kit")

    override suspend fun translate(text: String, targetLanguage: String): TranslationResult =
        TODO("Lab 10 exercise 2: translate on-device with ML Kit")
}
