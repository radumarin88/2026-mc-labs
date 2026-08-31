# Lab 10: On-device AI and where computation runs

This is the capstone. Every lab so far added a production layer to a plain CRUD client: architecture, networking, a local database, offline sync, dependency injection, tests, and a CI/CD pipeline. This lab adds the one **integrated mobile-computing concept** that makes the app more than a reader: it runs **AI inference on the device**. You will add an on-device translator so a reader can translate any post into another language, with the model running locally, no server.

But the feature is the vehicle, not the point. The point is a **systems decision** you will meet in every real mobile project: *where should a computation run, on the device, at the edge, or in the cloud?* On-device AI is where that question is sharpest right now, so you will build **both** placements behind one interface, the on-device path (ML Kit) and the cloud path (Firebase AI Logic and Gemini), run them against each other, and be able to defend the one you chose as the default.

Time: about three to four hours.

---

## Part 1: Before you start

### What you already have
Open `posts-app`. It is the productionised reader you built across Labs 4 to 9: a ViewModel and unidirectional data flow, a Retrofit network layer, a Room database as the offline-first single source of truth, a WorkManager background refresh, a Hilt dependency graph, and a test suite gated by CI. This lab adds one feature on top of all of that, and leans on every layer to do it cleanly.

### The one production concern: PLACE THE COMPUTATION DELIBERATELY

Adding "an AI feature" is easy to say and easy to do badly. The engineering decision underneath it is **where the computation runs**, and it is a real trade, not a default:

- **On-device** inference keeps user data on the phone (privacy), works with no network (offline), and costs you nothing per call, but it is limited by the phone's compute and memory, and by smaller models.
- **Cloud** inference gives you the largest, most capable models and no device limits, but every call needs the network, sends user data off the device, and costs money per request.

The move that matters is to make that choice **on purpose**, for a stated reason, and to structure the code so the choice is **swappable** rather than smeared through the app. In this lab you place the translation on-device, for privacy and offline use, and you put it behind an interface so the placement is a single line in the dependency graph. That is the whole concern: not "we bolted on AI," but "we chose where this computation runs, and we can defend it."

---

## Part 2: What you need to know

### The device to edge to cloud continuum

A mobile workload can run in several places, and they form a continuum:

```
   on-device            near-edge (MEC)              cloud
   (the phone)      (a nearby server / 5G edge)   (a datacentre)
   |------------------------|-------------------------|
   low latency                                    high capability
   private                                        shared / logged
   works offline                                  needs network
   free per call                                  paid per call
   limited compute                                near-unlimited compute
```

The **placement decision** is choosing a point on that line for a given workload, and you choose by weighing four axes:

- **Latency**: on-device has no network round-trip, so it responds even with no signal; a cloud call adds the round-trip and depends on connectivity.
- **Energy**: on-device inference spends the phone's battery and heats the device; offloading spends radio energy to send the request instead. Neither is free; which is cheaper depends on the model size and the network.
- **Privacy**: on-device, the user's text never leaves the phone. A cloud call ships it to a server that may log it. For a reader translating a private note, that difference is the whole product decision.
- **Bandwidth and cost**: a cloud model costs money per call and bytes over the network; an on-device model is free to call but costs a one-time model download and app size.

Translation is a good workload to reason about because it is genuinely borderline: an on-device model is smaller and lower quality but private, offline, and free; a cloud model is higher quality and supports more languages but needs the network and sends the text away. You will pick on-device here **for a reason** (privacy and offline), and that reason is exactly what you should be able to state in the defense.

### Google's decision guide, in one picture

Google publishes a decision guide for exactly this choice: [**Find the right AI/ML solution** (`developer.android.com/ai/overview`)](https://developer.android.com/ai/overview). Read it; it maps to the continuum above. Its tiers, from most-managed to most-custom:

1. **Generative AI, on-device**: the ML Kit GenAI APIs (summarise, rewrite, proofread), powered by **Gemini Nano** through Android's **AICore** system service. Best for private, offline generative features, but only on **supported high-end devices** (a hard hardware gate), and still early.
2. **Generative AI, cloud**: the **Firebase AI Logic** SDK calling Gemini in the cloud. Best when you need the largest models and complex reasoning; needs the network and a Firebase project, and the data leaves the device.
3. **Traditional / task ML**: **ML Kit**'s ready-made on-device APIs (translation, language identification, entity extraction, and more), **LiteRT** for your own custom on-device models, and **MediaPipe** for perception and on-device LLMs.

For this lab you use tier 3, ML Kit's on-device translation and language identification, because it is the rung that runs on **any** device (including the CI emulator), needs no cloud key, and is stable. The GenAI/Gemini Nano rungs are the frontier, but they require special hardware and cannot run on a plain emulator, so they are for you to know about, not to build here.

### ML Kit: on-device APIs with no server

**ML Kit** is Google's library of pre-trained, on-device ML features. You call a Kotlin API; the inference runs on the device. Two of its APIs give you the whole feature:

- **Language identification** (`com.google.mlkit:language-id`): give it text, it returns a BCP-47 language tag (`"en"`, `"es"`, `"fr"`, ...) or `"und"` if it cannot tell. Its model is **bundled into your app**, so it needs **no download and no network, ever**. That makes it the reliable, deterministic part (and the part your CI test asserts).
- **Translation** (`com.google.mlkit:translate`): translates text between languages on-device. Each language pair uses a model that is **downloaded once** (tens of MB), over the network, on first use; after that, translation runs **offline**. This download-once-then-offline shape is the same idea as your Room cache from Lab 6, applied to a model.

Together: identify the post's language, then translate it into the target language. The privacy property is real: the post text is passed to a local model and never sent anywhere.

### Asynchronous work, the ML Kit way

ML Kit calls return a `Task<T>` (Google Play services' async type), not a coroutine. You bridge it with `kotlinx-coroutines-play-services`, whose `.await()` extension suspends until the `Task` completes:

```kotlin
val tag: String = LanguageIdentification.getClient().identifyLanguage(text).await()
```

This keeps everything on your existing coroutine machinery (Lab 5), so translation is just another `suspend` call. **Main-thread safety** matters here as it did with Room and Retrofit: model download and inference must not run on the main thread. Because you call them from a `suspend` function inside `viewModelScope`, and ML Kit does its heavy work off the main thread internally, the UI stays responsive; you just `await` the result and update state.

### Why it hides behind an interface

You will define the feature as an interface and inject it:

```kotlin
interface PostTranslator {
    suspend fun identifyLanguage(text: String): String
    suspend fun translate(text: String, targetLanguage: String): TranslationResult
}
```

This is the payoff of everything from Labs 4, 8, and 10 arriving at once:

- **Placement is one line.** The ViewModel depends on `PostTranslator`, not on ML Kit. Where the computation runs is decided in the Hilt module, by which implementation you bind. You will write **two** implementations of that one interface, `MlKitTranslator` (on-device) and `FirebaseTranslator` (cloud); swap which one the module binds and nothing in the ViewModel changes. The placement decision lives in one `@Provides`.
- **Tests stay fast.** Your JVM ViewModel tests inject a `FakePostTranslator` and never touch ML Kit or a device (Lab 9's pyramid base). A separate instrumented test exercises the **real** ML Kit implementation on an emulator. Same split you already know.
- **Composition over inheritance.** The ViewModel *has a* translator; it does not *extend* one. The behaviour is assembled from small injected pieces, which is why it is testable and swappable at all.

### The cloud path: Firebase AI Logic (Gemini)

The on-device path is not the only one, and the point of the placement decision is that you can hold both in your head. The cloud path on Android is **Firebase AI Logic** (`com.google.firebase:firebase-ai`), which calls **Gemini** in the cloud. You will write it as a second implementation of the same interface, `FirebaseTranslator`, next to the on-device one:

```kotlin
class FirebaseTranslator @Inject constructor() : PostTranslator {
    private val model = Firebase.ai(backend = GenerativeBackend.googleAI())
        .generativeModel("gemini-3.7-flash")

    override suspend fun translate(text: String, targetLanguage: String): TranslationResult {
        val source = identifyLanguage(text)
        val response = model.generateContent(
            "Translate the text below into the language with BCP-47 code '$targetLanguage'. " +
                "Reply with only the translation.\n\n$text"
        )
        return TranslationResult(source, response.text?.trim().orEmpty())
    }
    // ...
}
```

Look at what changed and what did not. The *interface* is identical, so the ViewModel, the UI, and the tests do not know the difference. The *implementation* is a different world: instead of a dedicated on-device translation model, it sends the text over the network to a large general model (Gemini) and asks it, in a prompt, to translate. That difference is the whole placement decision made concrete. Note also that the class **compiles with no Firebase setup at all**, the code just references the SDK; it only reaches the cloud once you set up a project and actually bind it (exercise 8), which is why the on-device path stays the default and the app still builds and tests green without any credentials.

#### Setting up Firebase AI Logic, and where the API key really lives

Here is the correction that matters, because it is a common misconception: **with the Firebase AI Logic SDK you do NOT paste a Gemini API key into the app.** Google's own words: "When using Firebase AI Logic client SDKs with the Gemini Developer API, you do not need a Gemini API key." Firebase's proxy keeps the key **on the server** and injects it there, precisely so a secret is never shipped inside your APK (where anyone could extract it, which is exactly what Google's API-key security guidance tells you not to do).

So where does **Google AI Studio** come in? The key the service uses *is* a Gemini **Developer API** key, the same class of credential you would create at [aistudio.google.com/apikey](https://aistudio.google.com/apikey), and it lives in the same Google Cloud project, so you can see it there. The difference is that the Firebase console **provisions and manages it for you, server-side**, instead of you copying a raw string into the app. (If you ever wanted to hand-hold a raw AI Studio key on Android, that is the older, now-**deprecated** standalone Google AI client SDK, and it means embedding a secret in the app, so do not; use the managed Firebase path.)

The setup, a few free minutes in the [Firebase console](https://console.firebase.google.com/):

1. **Create a Firebase project** (or reuse one), then **add an Android app** to it with this package name: `mobile.posts`.
2. **Download the generated `google-services.json`** into the app module (`posts-app/app/`), and apply the Google Services Gradle plugin (`com.google.gms.google-services`) in the app `build.gradle.kts`. This file identifies your app to Firebase; it is how the app authenticates without a pasted key.
3. In the console open **AI Logic** (under *AI Services*) and run **Get started**. When it asks for a Gemini API provider, choose the **Gemini Developer API**, which the guide notes "lets you get started quickly at no cost." This provisions the server-side key; you never see or embed it.
4. **App Check is required** (since early July 2026 the setup enforces it to protect the API). For development, add the debug provider and register its token: with `firebase-appcheck-debug` on the classpath, install it once in `PostsApp.onCreate()`:
   ```kotlin
   Firebase.initialize(context = this)
   Firebase.appCheck.installAppCheckProviderFactory(DebugAppCheckProviderFactory.getInstance())
   ```
   Run the app once, copy the debug token it prints to Logcat, and register it in the console under **App Check → your app → Manage debug tokens**.

The free tier is genuine (no billing needed to start); the exact per-minute limits are shown live in AI Studio rather than as a fixed published number, so check them there.

### On-device vs cloud, side by side

The two implementations of `PostTranslator`, compared on the axes from the start of Part 2:

| | On-device (ML Kit) | Cloud (Firebase AI Logic / Gemini) |
|---|---|---|
| Where it runs | the phone | Google's servers |
| Network | none after the model downloads | required, every call |
| Privacy | text never leaves the device | text is sent to a server |
| Latency | no round-trip; instant offline | a network round-trip per call |
| Cost | free per call; a one-time model download | usage-based (a free tier exists) |
| Quality / languages | good, a fixed set of languages | higher, far more languages, understands context |
| Setup | a dependency | a Firebase project, `google-services.json`, App Check (no key in the app) |
| Fails when | the model is not yet downloaded | offline, or the quota is exhausted |

Neither wins outright; the "right" one depends on the feature. For translating a reader's possibly-private posts, offline, at no cost, **on-device is the better default**, which is why this app binds `MlKitTranslator`. For a feature that needed forty languages and nuanced, context-aware output, you would move it to the cloud, and the move would be a one-line change to the `@Provides`. Being able to say which, and why, is the capstone.

### LiteRT: the middle tier (know it, no exercise)

Between "a ready-made ML Kit API" and "a cloud model" sits a third option worth recognising: **LiteRT** (`com.google.ai.edge.litert:litert`, formerly TensorFlow Lite), Google's on-device inference runtime. The difference from ML Kit is *who owns the model*: ML Kit hands you Google's models behind a high-level task API, while with LiteRT you **bring your own** `.tflite` model (one you trained or converted) and run inference on it yourself. You reach for LiteRT when no high-level API covers your need, a custom or proprietary model that is specific to your product.

Because it runs on-device, LiteRT sits on the same private/offline end of the continuum as ML Kit, but with more control and more work. It accelerates inference through **delegates** that target the phone's heterogeneous chip: the **CPU** (default), the **GPU**, and the **NPU/NNAPI**; an op the GPU cannot run falls back to the CPU. (Practical note, not an official guarantee: the CPU path runs on an emulator, but the GPU/NNAPI delegates are unreliable there, so custom-model work is best verified on a real device.) You will not build a LiteRT model here, but it is the tier you would grow into when ML Kit's fixed catalogue runs out.

### Gotchas

- **The first translation needs the network.** The language-pair model downloads once. Handle the wait (show progress), and know that after the download the feature works offline. If you want to avoid a mobile-data download, ML Kit lets you require Wi-Fi via download conditions.
- **The sample data is real prose (DummyJSON).** From Lab 10 the posts come from `dummyjson.com` instead of JSONPlaceholder, specifically so translation produces real output: JSONPlaceholder's lorem-ipsum is nonsense Latin that ML Kit returns as gibberish. Only the network boundary changed (a `PostsResponse` wrapper and the base URL); the domain model and everything downstream are identical, and it is the same mechanism you apply to your own app's real text.
- **Close the translator.** An ML Kit `Translator` holds native resources; call `close()` (or use Kotlin's `use { }`) when done so you do not leak them.
- **Do not reach for Gemini Nano / MediaPipe LLM here.** They need AICore or a high-end device and will not run on the CI emulator. Staying on ML Kit's task APIs is what keeps this lab runnable everywhere.

---

## Part 3: The exercises

This lab follows the build-it-up pattern: the starter does **not** compile until you add the dependencies and write the integration. The `PostTranslator` interface, the `TranslationResult` and `TranslationUiState` types, the `PostsUiState` fields, the fake translator, and the tests are provided; you write **both** implementations of the interface (on-device and cloud) and the wiring that make them pass.

### 1 · Add the dependencies

In `gradle/libs.versions.toml` and `app/build.gradle.kts` add, as `implementation`:
- the on-device ML Kit libraries: `com.google.mlkit:translate` (**17.0.3**), `com.google.mlkit:language-id` (**17.0.6**), and `org.jetbrains.kotlinx:kotlinx-coroutines-play-services` (same version as your other coroutines libs);
- the cloud Firebase AI Logic libraries, BoM-managed: `platform("com.google.firebase:firebase-bom:34.18.0")`, then `com.google.firebase:firebase-ai` and `com.google.firebase:firebase-appcheck-debug` (both versionless, from the BoM).

The Firebase libraries compile with no project configured; only a live call (exercise 8) needs one.

### 2 · Implement `MlKitTranslator` (the on-device path)

In `PostTranslator.kt`, implement the provided `MlKitTranslator : PostTranslator`:
- `identifyLanguage(text)`: use `LanguageIdentification.getClient().identifyLanguage(text).await()`.
- `translate(text, targetLanguage)`: identify the source language, build a `Translation.getClient(TranslatorOptions...)` with the source and target languages (`TranslateLanguage.fromLanguageTag(...)`), `downloadModelIfNeeded().await()`, then `translate(text).await()`. Return a `TranslationResult(sourceLanguage, translatedText)`. Close the client (`use { }`).

**Make pass (instrumented):** `MlKitTranslatorTest` (it asserts the real on-device language identifier tags English and Spanish correctly, no network).

### 3 · Implement `FirebaseTranslator` (the cloud path)

In `FirebaseTranslator.kt`, implement `FirebaseTranslator : PostTranslator` with Firebase AI Logic (see Part 2 for the shape). Get the model with `Firebase.ai(backend = GenerativeBackend.googleAI()).generativeModel("gemini-3.7-flash")`, and implement `identifyLanguage` and `translate` by prompting the model and reading `response.text`. This class **compiles now**; you will run it for real in exercise 8. Same interface as `MlKitTranslator`, opposite placement.

### 4 · Place the computation: bind the on-device path through Hilt

In `AppModule`, add a `@Provides` that binds `PostTranslator` to `MlKitTranslator`. This single line **is** the placement decision: of the two implementations you just wrote, it chooses the on-device one as the app's default. Until you bind one, Hilt cannot build the graph (the ViewModel asks for `PostTranslator`, and now *two* classes implement it but neither is bound), a sharper echo of Lab 8: DI does not guess, you decide.

### 5 · Wire the ViewModel

`PostsUiState` already has `targetLanguage` and a `translations: Map<Int, TranslationUiState>`. Implement `PostsViewModel.translate(postId)`: set that post's entry to `InProgress`, call the injected `translator.translate(post.body, targetLanguage)`, and store `Done(sourceLanguage, text)` on success or `Failed(message)` on error. Do not block; use `viewModelScope`.

**Make pass (JVM):** the two provided `PostsViewModelTest` translation cases.

### 6 · Add the UI

Translation lives on the **detail screen** (`PostDetailScreen`), not the list: the `onTranslate` callback and the `translation` state are already plumbed to it from `PostsNavHost`. In `PostDetailScreen`, below the Save button, add a **Translate** button that calls `onTranslate()`, and render the `translation` (`TranslationUiState?`): a spinner while `InProgress`, the translated text labelled with the detected source language (`"From <lang>: <text>"`) when `Done`, and the message when `Failed`.

**Make pass (instrumented):** the provided `PostDetailScreenTest` translation cases (a tap reports the event; a finished translation is shown).

### 7 · Run the whole suite

Everything green, on device and off. This runs the **on-device** path (the bound default):
```bash
./gradlew testDebugUnitTest
./gradlew connectedDebugAndroidTest
```

### 8 · Run the cloud path and compare

Now run the implementation you wrote in exercise 3 for real. Set up Firebase AI Logic following Part 2 ("Setting up Firebase AI Logic"): create a free project, add `google-services.json` and the Google Services plugin, run the console **AI Logic → Get started** (Gemini Developer API), and register an App Check debug token. Then change **one line** in `AppModule`: bind `PostTranslator` to `FirebaseTranslator` instead of `MlKitTranslator`. Rebuild, tap **Translate** on a post, and watch the request go to the cloud. Then answer, in a few lines: *what did you actually have to change to move the computation (was it more than the one line, once the project existed?), and on the axes from Part 2, latency, privacy, offline, cost, quality, how did the two differ in practice?* Switch the binding back to on-device when you are done.

**Docs:** [Find the right AI/ML solution](https://developer.android.com/ai/overview) · [ML Kit Translation](https://developers.google.com/ml-kit/language/translation/android) · [ML Kit Language ID](https://developers.google.com/ml-kit/language/identification/android) · [Firebase AI Logic: get started](https://firebase.google.com/docs/ai-logic/get-started) · [LiteRT for Android](https://developers.google.com/edge/litert/android)

---

## Part 4: Extend it

Do at least one.

1. **Choose the target language in the UI.** Add a small picker for `targetLanguage` (English, Spanish, French, ...) instead of the fixed default. Which languages are available, and what happens on first use of a new one?
2. **Require Wi-Fi for the download.** Use ML Kit's `DownloadConditions` to only fetch a model on Wi-Fi. What does that cost the user, and what does it save them?
3. **A third placement.** The app has an on-device and a cloud translator; write a *third* `PostTranslator` (a fake that returns a canned string, or one that calls a different service) and bind it. Notice again that only the `@Provides` changes. What does that tell you about where the placement decision should live?
4. **Measure the placement.** Time the first translation (with download) and a later one (offline), and, if you did exercise 8, a cloud call. Where does the latency go in each, and how does that map onto the device/edge/cloud trade?

For each, write one line: *what did the placement buy the user, and what did it cost?*

---

## Part 5: You are done when

```bash
./gradlew testDebugUnitTest          # unit tests pass, including the two translation cases
./gradlew connectedDebugAndroidTest  # instrumented tests pass, including the real ML Kit language ID
./gradlew assembleRelease            # the release build still compiles
```

And the app runs: tapping **Translate** on a post shows an on-device translation, labelled with the language ML Kit detected, working offline once the model has downloaded. You have written *both* placements, on-device and cloud, behind one interface, and chosen the on-device one as the default for stated reasons. The deliverable is not "an AI feature," it is a computation you placed on purpose, tested at both levels, that you can defend, and could move with one line.

Commit your work:
```bash
git add -A && git commit -m "Lab 10 complete"
```

---

## Apply it to your app

Your project milestone, and the capstone of the whole course: add the **one integrated mobile-computing concept** your app calls for, on top of the productionised base you have built. It does not have to be translation, or even AI; it is whatever makes your app more than a CRUD client and exercises a real placement decision: an on-device model, a sensor stream, device-to-device communication, an edge offload. Whatever you choose, put it behind an interface, test it at both levels, and be ready to answer the systems question: *why does this computation run where it runs, and what would make you move it?* Work it through the **five questions** you use for every design decision this course - the same frame you meet in Course 6, on the written exam, and in the project defence: *What binds? · What will you do? · What are you giving up? · What breaks? · What would change your mind?*

## Using AI on this lab

Good uses: the exact ML Kit call for a `Task`, the coroutines `await` bridge, a Compose state pattern. Reason unaided about the real decision: *why on-device rather than cloud for this feature? what do you trade in latency, energy, privacy, and bandwidth? when would you move it, and what code would that touch?* If you cannot defend your placement, you have not finished the capstone.

## What's next

That is the course: from a rotate-and-lose-your-state prototype to an architected, networked, offline-capable, dependency-injected, tested, CI/CD-gated app with an integrated on-device intelligence feature you can reason about as a system. Take the same spine to your own project, and defend the decisions.

*This lab adapts ideas from [Google's on-device AI guidance](https://developer.android.com/ai) and the [ML Kit](https://developers.google.com/ml-kit) documentation.*
