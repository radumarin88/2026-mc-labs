package mobile.posts

import com.google.firebase.Firebase
import com.google.firebase.ai.ai
import com.google.firebase.ai.type.GenerativeBackend
import javax.inject.Inject

/**
 * The CLOUD implementation of [PostTranslator] (Lab 10 exercise 3).
 *
 * It calls Gemini through Firebase AI Logic: the text is sent over the network to a large general model
 * that is prompted to translate. Contrast [MlKitTranslator], which runs a dedicated translation model
 * entirely ON the device. Same interface, opposite placement: this one needs the network, sends the
 * post's text off the device, and costs per call, but reaches far more languages and higher quality.
 *
 * This class compiles without any Firebase setup; a live call needs your own Firebase project (a
 * google-services.json and App Check, see docs/lab10.md exercise 8). The app binds [MlKitTranslator] by
 * default; swap the binding in AppModule to run this one.
 */
class FirebaseTranslator @Inject constructor() : PostTranslator {

    // Firebase.ai(...) uses the free Gemini Developer API backend. gemini-3.7-flash is the current
    // default fast model (verify the id before a run; Firebase ships roughly monthly).
    private val model = Firebase.ai(backend = GenerativeBackend.googleAI())
        .generativeModel("gemini-3.7-flash")

    override suspend fun identifyLanguage(text: String): String {
        val response = model.generateContent(
            "Identify the language of the text below. Reply with only its BCP-47 code " +
                "(for example 'en' or 'es'), nothing else.\n\n$text"
        )
        return response.text?.trim() ?: "und"
    }

    override suspend fun translate(text: String, targetLanguage: String): TranslationResult {
        val source = identifyLanguage(text)
        val response = model.generateContent(
            "Translate the text below into the language with BCP-47 code '$targetLanguage'. " +
                "Reply with only the translation, no quotes and no explanation.\n\n$text"
        )
        return TranslationResult(sourceLanguage = source, translatedText = response.text?.trim().orEmpty())
    }
}
