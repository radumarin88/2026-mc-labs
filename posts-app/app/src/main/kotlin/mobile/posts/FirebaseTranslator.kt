package mobile.posts

import javax.inject.Inject

/**
 * Exercise 3. The CLOUD implementation of [PostTranslator], for the side-by-side comparison.
 *
 * Implement it with Firebase AI Logic (add the Firebase dependencies in exercise 1 first):
 *   - get a model: Firebase.ai(backend = GenerativeBackend.googleAI()).generativeModel("gemini-3.7-flash")
 *   - identifyLanguage(text): prompt the model to reply with only the text's BCP-47 code; read response.text.
 *   - translate(text, targetLanguage): prompt the model to translate the text into targetLanguage; read
 *     response.text. Return TranslationResult(sourceLanguage, translatedText).
 *
 * This class compiles once the Firebase deps are added; a LIVE call needs your own Firebase project
 * (exercise 8, see docs/lab10.md, Part 2 "Setting up Firebase AI Logic"). Contrast [MlKitTranslator],
 * which runs entirely ON the device. Same interface, opposite placement.
 */
class FirebaseTranslator @Inject constructor() : PostTranslator {

    override suspend fun identifyLanguage(text: String): String =
        TODO("Lab 10 exercise 3: identify the language with Gemini via Firebase AI Logic")

    override suspend fun translate(text: String, targetLanguage: String): TranslationResult =
        TODO("Lab 10 exercise 3: translate with Gemini via Firebase AI Logic")
}
