# Lab 9: Testing, CI, and CD

You have been writing tests since Lab 1, and the app already has a healthy spread of them. This lab does three things. It names the strategy behind those tests (the **testing pyramid**) and fills the one gap (a **UI test**). It makes the whole suite run **automatically on every change** with a **continuous integration** pipeline. And it takes the first step past CI toward **continuous delivery**: producing a release build automatically, and understanding how a build travels from your machine to testers and, eventually, the Play Store.

The app barely changes. You add a test and a workflow. The real content is understanding *why* the tests are shaped the way they are, *why* automating them is what turns a pile of tests into a safety net, and *how* a release actually ships.

Time: about three hours.

---

## Part 1: Before you start

### What you already have
Open `posts-app` and look at its tests. There are two kinds, and that is the whole point of this lab:

- **JVM unit tests** in `app/src/test/` (`PostsRepositoryTest`, `PostsViewModelTest`): pure logic over fakes, run on your computer in milliseconds, no device.
- **Instrumented tests** in `app/src/androidTest/` (`PostsDaoTest`, `RefreshWorkerTest`): real Android (real SQLite, a real worker), run on a device or emulator, slower.

```bash
./gradlew testDebugUnitTest          # the fast ones, no device
./gradlew connectedDebugAndroidTest  # the slower ones, device/emulator needed
```

Both are green. You will add one more test and a CI pipeline.

Pinned tooling (verified Aug 2026): the Compose UI-test libraries (`androidx.compose.ui:ui-test-junit4`, from the Compose BOM) for the new UI test, and GitHub Actions for CI.

### The one production concern: AUTOMATE THE CHECKS AS A GATE

A test only protects you if it actually runs. Tests that live on one developer's machine and are run "when I remember" do not stop a broken change from being merged on a Friday afternoon. The move that matters is to make the checks **automatic and blocking**: every push and every pull request triggers the suite on a clean machine, and a red result blocks the merge. The tests stop being a personal habit and become a **gate** the whole team relies on. That gate is only affordable if most of it is fast, which is exactly what the pyramid is for.

---

## Part 2: What you need to know

### The testing pyramid

Not all tests are equal in speed, fidelity, or cost, so you do not want equal numbers of each. The **testing pyramid** is the standard shape:

```
        /\        few   UI / end-to-end tests   (slow, high fidelity, brittle; a device)
       /  \
      /----\      some  integration tests        (a real DB, a real component)
     /      \
    /--------\    many  unit tests                (pure logic + fakes; milliseconds, no device)
```

- **Unit tests (the wide base).** They test one piece of logic in isolation, with its dependencies faked. They are fast (no device, no I/O), so you can have hundreds and run them on every save. Your `PostsRepositoryTest` and `PostsViewModelTest` are here: a fake DAO and a fake API, virtual time, plain construction. This is where most of your testing effort goes.
- **Integration tests (the middle).** They check that a real component behaves against a real dependency. `PostsDaoTest` runs your actual SQL against a real (in-memory) Room database, which a fake DAO cannot verify; `RefreshWorkerTest` runs the real worker.
- **UI / end-to-end tests (the narrow top).** They drive the real UI on a device and check what the user sees. High fidelity (this is closest to a real user) but slow and more brittle, so you keep them few and focused on the important flows.

The pyramid is a budget: put most tests where they are cheap and fast, a few where you genuinely need real Android, and very few driving the whole UI. An **inverted** pyramid, mostly slow UI tests, gives a suite that takes an hour and fails for flaky reasons, so no one trusts it. This app leans on the base (unit tests) precisely because the architecture from Labs 4 to 8 (logic behind interfaces, dependencies injected) makes the logic testable without a device.

### Where tests run: JVM unit tests vs instrumented tests

The pyramid sorts tests by *what they check*. There is a second, more mechanical split that decides *where a test physically runs*, and it is the one that shapes your project layout, your Gradle tasks, and your CI. Android has exactly two homes for test code:

**JVM unit tests** live in **`app/src/test/`**. They compile to ordinary Java bytecode and run on the **JVM on your own computer** (or the CI runner), like any plain Kotlin program. There is no Android device and no emulator involved. That is why they are fast: no packaging into an APK, no install, no boot, just run the class. The catch is that the real Android framework is **not there**. The `android.jar` you compile against is a stub whose methods throw "not mocked" if you call them, so a JVM test can only touch code that does not actually depend on Android at runtime. Our `PostsRepositoryTest` and `PostsViewModelTest` qualify because Lab 4 to 8 kept the logic in plain classes (a repository, a ViewModel) behind interfaces, with fakes standing in for the DAO and the API. Run them with:

```bash
./gradlew testDebugUnitTest   # compiles + runs on your machine's JVM; no device
```

**Instrumented tests** live in **`app/src/androidTest/`**. They are compiled into their own small **test APK**, installed onto a **real device or an emulator** alongside your app, and run *there*, inside a real Android process, driven by an on-device test runner (`AndroidJUnitRunner`, the one named in `build.gradle.kts`). Because a real framework is present, these tests can use things a JVM test cannot: real **SQLite** (so `PostsDaoTest` runs your actual Room SQL), a real **WorkManager** (so `RefreshWorkerTest` runs the real worker), real **Context**, and the real Compose UI toolkit (your upcoming `PostsScreenTest`). The price is everything the JVM tests skip: build the test APK, boot an emulator, install, run over ADB. That is why they are measured in seconds-to-minutes, not milliseconds. Run them with:

```bash
./gradlew connectedDebugAndroidTest   # builds a test APK, needs a running device/emulator
```

| | JVM unit tests | Instrumented tests |
|---|---|---|
| Folder | `app/src/test/` | `app/src/androidTest/` |
| Runs on | your machine's JVM | a real device or emulator |
| Android framework | stubbed (not real) | real |
| Gradle task | `testDebugUnitTest` | `connectedDebugAndroidTest` |
| Dependency config | `testImplementation` | `androidTestImplementation` |
| Speed | milliseconds | seconds to minutes |
| Good for | pure logic over fakes | real SQLite, real Worker, real UI |
| In CI | the fast gate (no device) | the slow gate (emulator on the runner) |

The two source sets even take their dependencies through **different Gradle configurations**: a library only your JVM tests need goes in `testImplementation`, one only your device tests need goes in `androidTestImplementation` (that is why, in exercise 1, the Compose UI-test libraries are added as `androidTestImplementation`, not `testImplementation`). Keeping the split straight is the single most common source of "why won't my test see this class?" confusion, so it is worth fixing in your head now: **where the file lives decides where it runs, which decides what it is allowed to touch.**

Note that "instrumented" and "UI test" are not the same thing: `PostsDaoTest` is an instrumented *integration* test (middle of the pyramid), while `PostsScreenTest` will be an instrumented *UI* test (top). Both need a device; they differ in what they exercise, not in where they run.

### Test doubles: fakes and mocks

To test a class in isolation you replace its real collaborators with stand-ins, "test doubles". Two common kinds:

- A **fake** is a real, working, simpler implementation. `FakePostsDao` genuinely stores posts in memory and its flows emit; `FakePostsApi` returns whatever you set. Your test drives real behaviour through a lightweight substitute.
- A **mock** is a hollow object that records calls and returns whatever you told it to, usually via a library. It is good for "was this method called with this argument?".

This course uses **fakes**, because they read like real code, do not need a mocking library, and tend to break less when you refactor. Either way, test doubles are only easy to slot in because the classes take their dependencies through the constructor (Lab 8). Untestable code and hand-wired code are the same disease.

#### Mocking libraries, and a MockK walkthrough

You will meet **mocking libraries** constantly in real Android code, so it is worth knowing how they work even though we prefer fakes. On the JVM the two you will see are **Mockito** (Java-first, with `mockito-kotlin` helpers) and **MockK**, which is written in Kotlin and handles coroutines, `object`s, and final classes (Kotlin classes are final by default) without ceremony. On Android, **MockK** is the usual choice.

A mock is created empty: you then *stub* the methods you care about (say what they return) and, afterwards, *verify* the calls you care about. Take a small class with two dependencies:

```kotlin
class Checkout(
    private val orders: OrderRepository,
    private val payments: PaymentGateway,
) {
    suspend fun pay(orderId: String): Boolean {
        val order = orders.find(orderId) ?: return false
        return payments.charge(order.total)
    }
}
```

A MockK test of it (add `testImplementation("io.mockk:mockk:<version>")`):

```kotlin
@Test
fun `pay charges the order total and reports success`() = runTest {
    val orders = mockk<OrderRepository>()
    val payments = mockk<PaymentGateway>()

    coEvery { orders.find("A1") } returns Order(total = 4200)  // stub a suspend fun
    coEvery { payments.charge(4200) } returns true

    val checkout = Checkout(orders, payments)
    val paid = checkout.pay("A1")

    assertTrue(paid)
    coVerify(exactly = 1) { payments.charge(4200) }            // assert the interaction
}
```

The vocabulary: `mockk<T>()` makes an empty mock; **`every { } returns`** stubs a normal call and **`coEvery { }`** stubs a `suspend` one; **`verify { }`** / **`coVerify { }`** assert a call happened (with `exactly`, `atLeast`, and so on); `mockk(relaxed = true)` auto-stubs every method to a sane default so you only stub what matters; `just Runs` stubs a `Unit`-returning call.

**When to reach for a mock over a fake.** A mock shines when the point of the test *is the interaction*, "did we call `charge` exactly once, with the right amount?", or when the dependency is a hollow boundary you would rather not implement (a payment gateway, an analytics sink). A fake shines when the dependency has *behaviour and state* you want to drive through, like our in-memory `FakePostsDao` whose flows really emit. The risk with mocks is over-stubbing: a test that mocks everything ends up asserting your implementation's call sequence rather than its behaviour, and then it breaks on every harmless refactor. Prefer fakes for stateful collaborators; reach for MockK when you are verifying an interaction or stubbing a boundary.

**Docs:** [MockK official guide](https://mockk.io/) · [MockK on GitHub](https://github.com/mockk/mockk)

### The gap: a UI test

The app has unit and integration tests but nothing at the top of the pyramid, no test that renders the screen and checks it. You will add one. Because `PostsScreen` is **stateless** (Lab 4), a UI test is easy: hand it a `PostsUiState` and assert what appears, no ViewModel, no Hilt, no network. This is why statelessness pays off, the UI is a pure function of state, so you test it by passing state.

### What continuous integration is

**Continuous integration (CI)** means every change is automatically built and tested on a neutral machine, continuously, as it is proposed. In practice, a service (here **GitHub Actions**) watches your repository; on every push and pull request it checks out the code on a fresh runner, sets up the toolchain, and runs your build and tests. If anything fails, the pull request is marked red and (if you require it) cannot be merged. The value is not the running of tests, you could do that locally, it is that it is **unmissable and uniform**: it runs for everyone, on a clean environment, every time, so "it works on my machine" and "I forgot to run the tests" stop being able to break the main branch.

### Anatomy of a GitHub Actions workflow

A workflow is a YAML file under **`.github/workflows/`**. GitHub reads it from the repository root (so in your own project it sits at the top; here it is inside `posts-app`, which is the project you would push). Its parts:

- **`on:`** the triggers, which events run it. Here: every push to `main`, and every pull request.
- **`jobs:`** independent units of work, each on its own fresh runner (they run in parallel).
- **`steps:`** the ordered commands in a job. A step either **uses** a prewritten **action** (`actions/checkout` to get your code, `actions/setup-java` for a JDK, `gradle/actions/setup-gradle` which also caches Gradle so later runs are faster) or **runs** a shell command (`./gradlew testDebugUnitTest`).

We split the work into two jobs on purpose:

- **`unit-tests`**: JVM unit tests plus `lintDebug`. This is the fast gate; it needs no device and finishes in a few minutes, so it gives quick feedback on every PR.
- **`instrumented-tests`**: the device tests, run on an emulator spun up by the `reactivecircus/android-emulator-runner` action (the runner needs hardware virtualisation, which GitHub's Linux runners provide). It is slower, so it is a separate job that does not hold up the fast one.

### Will this run on a free GitHub account?

Yes, comfortably. GitHub Actions is free within generous limits, and this pipeline fits well inside them:

- A **public** repository gets **unlimited** free Actions minutes on the standard runners. If your project repo is public, cost is a non-issue.
- A **private** repository on the Free plan gets **2,000 free minutes per month** (billed only for Linux, and Linux is the 1x rate; macOS runners cost 10x, which is why we use `ubuntu-latest`). A full run here is a few minutes for `unit-tests` and roughly five to ten for `instrumented-tests`, so a busy week of pull requests stays well under the cap.
- The emulator job needs **hardware acceleration (KVM)**, and GitHub's standard Linux runners provide it, so `android-emulator-runner` works out of the box with no special plan.

In short, nothing here requires a paid account. If you ever did run low on private-repo minutes, the usual move is to keep the fast `unit-tests` gate on every PR and run the slower emulator job less often (say, only on pushes to `main`).

### Lint: the other automatic check

Tests catch wrong behaviour; a **linter** catches suspicious or non-idiomatic code without running it, an unused resource, a likely bug, an accessibility problem, a hardcoded string. Android's built-in lint runs with `./gradlew lintDebug`. Putting it in CI alongside the tests means the gate enforces a baseline of code health, not just correctness. (Bigger projects add more static analysis, for example Detekt for Kotlin style; lint is the built-in starting point.)

---

## Part 3: The exercises

### 1 · Add the missing UI test: `PostsScreenTest.kt`

First add the Compose UI-test dependencies (you own your dependencies now):
- in `gradle/libs.versions.toml`, add libraries `compose-ui-test-junit4` (`androidx.compose.ui:ui-test-junit4`) and `compose-ui-test-manifest` (`androidx.compose.ui:ui-test-manifest`), both versionless (the Compose BOM sets the version);
- in `app/build.gradle.kts`, add `androidTestImplementation(platform(libs.compose.bom))`, `androidTestImplementation(libs.compose.ui.test.junit4)`, and `debugImplementation(libs.compose.ui.test.manifest)`.

Then write `PostsScreenTest` in `app/src/androidTest/`. Using `createAndroidComposeRule<ComponentActivity>()`, render `PostsScreen` with a state and assert:
- a success state (`PostsUiState(posts = listOf(Post(1, "A headline", "the body")))`) shows the post's title and body;
- an error state (`PostsUiState(errorMessage = "Boom")`) shows a "Retry" button, and tapping it calls `onRetry`;
- tapping "Save" on a post calls `onToggleBookmark` with that post's id.

Since the screen is stateless, you pass the state and the callbacks directly, no ViewModel.

**Make pass (instrumented):** your three `PostsScreenTest` cases.

**Docs:** [Test your Compose layout](https://developer.android.com/develop/ui/compose/testing) · [Compose testing cheatsheet](https://developer.android.com/develop/ui/compose/testing/testing-cheatsheet)

### 2 · Add the CI pipeline: `.github/workflows/ci.yml`

Create `.github/workflows/ci.yml` with a workflow that runs on every push to `main` and every pull request, with three jobs:
- **`unit-tests`**: checkout, set up JDK 21 (Temurin), set up Gradle, then `./gradlew testDebugUnitTest` and `./gradlew lintDebug`;
- **`instrumented-tests`**: checkout, JDK, Gradle, then run `./gradlew connectedDebugAndroidTest` inside the `reactivecircus/android-emulator-runner` action (api-level 35);
- **`release-build`**: checkout, JDK, Gradle, then `./gradlew assembleRelease`. This proves the app still builds in *release* mode (which shrinks and, once you configure it, signs the code, and can fail where the debug build does not). Part 4 explains what a release build is; here you just make CI check that it assembles.

Use `actions/checkout`, `actions/setup-java` (with `distribution: temurin`, `java-version: '21'`), and `gradle/actions/setup-gradle`. When you push this to a GitHub repo, open the **Actions** tab to watch it run, and open a pull request to see the checks reported on it.

**Docs:** [GitHub Actions for Android](https://docs.github.com/en/actions/tutorials/build-and-test-code/building-and-testing-java-with-gradle) · [android-emulator-runner](https://github.com/ReactiveCircus/android-emulator-runner)

### 3 · Wire up delivery: the Firebase App Distribution plugin

CI proves the code is good; the first step of **delivery** is turning a passing build into something a tester can install. Add the **Firebase App Distribution Gradle plugin** so your project gains a real `./gradlew appDistributionUploadRelease` task (Part 4 explains what it does and how to run it for real). You are wiring the plugin, not standing up a Firebase project, so this is verifiable with no account:

- in `gradle/libs.versions.toml`, add a version `firebaseAppdistribution = "5.3.0"` and a `[plugins]` entry `firebase-appdistribution = { id = "com.google.firebase.appdistribution", version.ref = "firebaseAppdistribution" }`;
- in the **root** `build.gradle.kts`, add `alias(libs.plugins.firebase.appdistribution) apply false`;
- in `app/build.gradle.kts`, add `alias(libs.plugins.firebase.appdistribution)` to the `plugins { }` block, and a `firebaseAppDistributionDefault { }` config block (see Part 4) that reads `appId` from the environment so nothing secret is committed.

Applying the plugin is **build-safe**: with no Firebase project, `assembleRelease`, `testDebugUnitTest`, and `lintDebug` all stay green. Only the upload task itself needs credentials.

Then make the pipeline actually *deliver*: add a **`distribute`** job to `.github/workflows/ci.yml` that runs `./gradlew assembleRelease appDistributionUploadRelease`. Two touches keep it honest:
- `needs: release-build` and `if: github.ref == 'refs/heads/main'`, so it delivers only a build that passed, and only from the trunk (not every PR);
- **gate the upload on the secret being present** so it does not redden CI before you have a Firebase project: put `FIREBASE_APP_ID: ${{ secrets.FIREBASE_APP_ID }}` in the job's `env`, and guard the upload step with `if: env.FIREBASE_APP_ID != ''`. With no secret the step is skipped and the job is green; add `FIREBASE_APP_ID` and `FIREBASE_SERVICE_ACCOUNT` (Part 4) and it distributes for real. See Part 4 for the full job.

**Verify:** the task exists and fails cleanly, not the build:
```bash
./gradlew tasks --all | grep appDistributionUploadRelease   # the task is registered
./gradlew appDistributionUploadRelease                      # fails with "Missing app id" (expected: no project yet)
```

Actually shipping to real testers needs your own (free) Firebase project and the two secrets, so that is the optional payoff in Part 4 and extend-it; the wiring itself is the deliverable here.

**Docs:** [Distribute with Gradle](https://firebase.google.com/docs/app-distribution/android/distribute-gradle)

---

## Part 4: From CI to CD

Continuous **Integration** proves the code is good. Continuous **Delivery** takes the code that passed and turns it into something a real person can install. Same machinery (a workflow triggered automatically), one step further: build a shippable artifact, and hand it to testers or the store. You have already touched CD in the exercises: the release-build job (exercise 2) and the App Distribution plugin (exercise 3). This part explains what they are for.

### The release build

Everything you have run so far is a **debug** build. Debug is for developing: it is signed with a throwaway debug key that every machine shares, it is not shrunk, and it is debuggable. You cannot ship it. A **release** build is what goes to users, and it differs in three ways that matter.

**1 · Shrinking and obfuscation (R8).** Release builds can run **R8**, which removes unused code and resources (smaller APK) and renames what is left (harder to reverse-engineer). It is off in this project (`isMinifyEnabled = false` in `app/build.gradle.kts`) so the starter always builds, but turning it on is the single highest-value release setting, and it is where release-only breakage shows up: R8 can strip code that is only reached by reflection (JSON models, DI, anything looked up by name), so a release build can crash where debug ran fine. That is exactly why the `release-build` CI job earns its keep, and why the real bar is `bundleRelease` with minify on, not just `assembleRelease`. The fix when R8 is too aggressive is a **keep rule** in `proguard-rules.pro`; most libraries (Room, Retrofit, Hilt) already ship their own.

**2 · Signing.** Android will only install an app signed with a certificate. Debug uses a shared debug key; release must be signed with **your** key, held in a **keystore** file you generate once and guard, because the store identifies your app by that key forever. You never commit the keystore or its passwords; the build reads them from the **environment** instead. This project's `app/build.gradle.kts` does exactly that: it defines a release `signingConfig` only when `KEYSTORE_FILE` (and the passwords) are set, so a build with a keystore is signed and installable, and a build with none stays unsigned but still succeeds. That is the pattern that keeps CI green with no secrets: the `release-build` job (no keystore) produces an *unsigned* APK that proves the app assembles, while the `distribute` job supplies the keystore from secrets so the build it ships is **signed and installable**.

To sign for real you need a keystore. Generate one once:
```bash
keytool -genkeypair -v -keystore release.jks -alias upload -keyalg RSA -keysize 2048 -validity 10000
```
Then store it and its passwords as secrets (an APK can only carry a keystore as text, so base64-encode the file):
```bash
base64 -i release.jks | pbcopy   # macOS; on Linux: base64 -w0 release.jks
```
Add four secrets alongside the Firebase ones (next section): `KEYSTORE_BASE64` (that encoded string), `KEYSTORE_PASSWORD`, `KEY_ALIAS` (here `upload`), and `KEY_PASSWORD`. The `distribute` job decodes `KEYSTORE_BASE64` back to a file, points `KEYSTORE_FILE` at it, and the `signingConfig` does the rest. Guard the `release.jks` file and never commit it.

**3 · APK versus AAB.** `assembleRelease` produces an **APK**, the installable file. `bundleRelease` produces an **AAB** (Android App Bundle), which is what you upload to Google Play; Play then generates per-device APKs from it so each user downloads only the code and resources their device needs. Rule of thumb: **APK** for sideloading and Firebase App Distribution, **AAB** for the Play Store.

**Docs:** [Shrink your code (R8)](https://developer.android.com/build/shrink-code) · [Sign your app](https://developer.android.com/studio/publish/app-signing) · [About Android App Bundles](https://developer.android.com/guide/app-bundle)

### Delivering to testers: Firebase App Distribution

Before an app reaches a store it goes to a handful of trusted testers. **Firebase App Distribution** is the low-friction way to do that: CI builds a release APK, uploads it to Firebase, and your testers get an email or an in-app prompt to install the new build, no store review, no wait. It is the natural next job after `release-build`: on a push to `main`, build the APK and distribute it.

The distribution is done by a **first-party Gradle plugin**, `com.google.firebase.appdistribution`, which you added in exercise 3. Applying it registers a real Gradle task, **`appDistributionUploadRelease`**, that takes your built release artifact and uploads it. Applying the plugin is **build-safe**: with no Firebase project configured, `assembleRelease`, `testDebugUnitTest`, and the whole build stay green; only the `appDistributionUpload...` task itself needs credentials, and only when you actually run it. That is why it can sit in the committed build without a secret in sight.

The config block you add in `app/build.gradle.kts` reads everything from the environment so nothing secret is committed. Use `firebaseAppDistributionDefault { }` (the current app-level block; the older top-level `firebaseAppDistribution { }` name is deprecated and also trips lint):

```kotlin
firebaseAppDistributionDefault {
    appId = System.getenv("FIREBASE_APP_ID") ?: ""   // your Firebase App ID
    groups = "testers"                                // the tester group to notify
    artifactType = "APK"
}
```

The upload task does **not** build the app first, so you chain the two: `./gradlew assembleRelease appDistributionUploadRelease`. This is the **`distribute`** job you add in exercise 3. It writes the service-account key to a file (the plugin reads it via `GOOGLE_APPLICATION_CREDENTIALS`), decodes the keystore from `KEYSTORE_BASE64` so the release is **signed** (see the signing section above), and gates the whole thing on the Firebase secret so the job stays green until you opt in:

```yaml
  distribute:
    name: Distribute to testers
    needs: release-build
    runs-on: ubuntu-latest
    if: github.ref == 'refs/heads/main'
    env:
      FIREBASE_APP_ID: ${{ secrets.FIREBASE_APP_ID }}
      GOOGLE_APPLICATION_CREDENTIALS: ${{ github.workspace }}/service-account.json
    steps:
      - uses: actions/checkout@v4
      - uses: actions/setup-java@v4
        with: { distribution: temurin, java-version: '21' }
      - uses: gradle/actions/setup-gradle@v4
      - name: Build a signed release and distribute it to testers
        if: env.FIREBASE_APP_ID != ''      # skipped (job still green) until you add the secrets
        env:
          KEYSTORE_BASE64: ${{ secrets.KEYSTORE_BASE64 }}
          KEYSTORE_PASSWORD: ${{ secrets.KEYSTORE_PASSWORD }}
          KEY_ALIAS: ${{ secrets.KEY_ALIAS }}
          KEY_PASSWORD: ${{ secrets.KEY_PASSWORD }}
        run: |
          echo '${{ secrets.FIREBASE_SERVICE_ACCOUNT }}' > "$GOOGLE_APPLICATION_CREDENTIALS"
          if [ -n "$KEYSTORE_BASE64" ]; then
            echo "$KEYSTORE_BASE64" | base64 --decode > "$RUNNER_TEMP/release.jks"
            export KEYSTORE_FILE="$RUNNER_TEMP/release.jks"
          fi
          ./gradlew assembleRelease appDistributionUploadRelease
```

Notice the patterns that make it CD and not just CI: `needs: release-build` (only distribute what built), `if: github.ref == 'refs/heads/main'` (deliver only from the trunk, not from every PR), every secret written to a file or env at runtime rather than committed, the `if: env.FIREBASE_APP_ID != ''` step-gate so the pipeline is green for everyone and *delivers* only once you have opted in, and the `if [ -n "$KEYSTORE_BASE64" ]` guard so the build signs when a keystore is provided and stays unsigned otherwise. The actual work is a Gradle task you could also run from your own machine.

#### Setting it up in the Firebase console

The job needs two things that only exist once you have created the project in the [Firebase console](https://console.firebase.google.com/): the app's **App ID** (the `FIREBASE_APP_ID` secret) and a **service-account key** (the `FIREBASE_SERVICE_ACCOUNT` secret). It is free, and the whole setup is a few minutes:

1. **Create a Firebase project.** In the console, *Add project*, give it a name (you can skip Google Analytics for this). A "project" is just the Firebase container that holds your app and its testers.
2. **Register your Android app in it.** Inside the project, add an Android app and enter your **package name**, which must match `applicationId` in `app/build.gradle.kts` (here `mobile.posts`). Firebase then shows you an **App ID** that looks like `1:1234567890:android:abcdef`, and that is the value for the `FIREBASE_APP_ID` secret. (The App Distribution plugin only needs this App ID; you do not need `google-services.json` for it, which is why the config block sets `appId` directly.)
3. **Turn on App Distribution.** In the left menu, under *Release & Monitor*, open **App Distribution** and accept the terms once. This is the dashboard where uploaded builds and their testers show up.
4. **Create a tester group.** In App Distribution, open the **Testers & Groups** tab, create a group named `testers` (to match the `groups = "testers"` line in the config block) and add tester emails to it. A **group** is just a named list of people; the task pushes each build to the group, and everyone in it gets the install invite. Groups are how you separate, say, `qa` from `internal` without editing the build.
5. **Make a service account for CI.** CI cannot log in as you, so it authenticates as a **service account** (a robot account with a permission). In the **Google Cloud console** for the same project, create a service account, give it the *Firebase App Distribution Admin* role, create a **JSON key** for it, and download that file. You will paste its contents into a GitHub secret next.

#### Adding the GitHub secrets that flip the pipeline on

The `distribute` job reads two values as **GitHub Actions secrets**, `FIREBASE_APP_ID` and `FIREBASE_SERVICE_ACCOUNT`. A secret is an encrypted value stored on the repository, injected into a workflow run as `${{ secrets.NAME }}`, masked in the logs, and never written into your code. Adding these two is the switch that turns the pipeline from "green but idle" (the upload step is skipped, remember the `if: env.FIREBASE_APP_ID != ''` gate) into "delivering."

On GitHub, open your repository and go to **Settings → Secrets and variables → Actions → New repository secret**, and add two:

1. **`FIREBASE_APP_ID`**: the App ID from step 2 (for example `1:1234567890:android:abcdef`). It is not really sensitive, but keeping it out of the committed file is what lets the same workflow stay green for anyone who has not set it, and lets a teammate point it at their own project.
2. **`FIREBASE_SERVICE_ACCOUNT`**: paste the **entire contents** of the service-account JSON key from step 5 (open the file, copy everything, paste it as the value). This one *is* sensitive; a secret is the only place it should ever live. At runtime the job writes it back out to the file that `GOOGLE_APPLICATION_CREDENTIALS` points at.

For the distributed build to be **installable**, add the four signing secrets from the signing section too: **`KEYSTORE_BASE64`**, **`KEYSTORE_PASSWORD`**, **`KEY_ALIAS`**, and **`KEY_PASSWORD`**. With just the two Firebase secrets the job still uploads, but an unsigned APK cannot be installed, so testers need the signed one. (These are optional in the sense that CI stays green without them; they are required for a build a person can actually run.)

Two things to know: secrets you add here are **per-repository** (organisations and per-environment scopes also exist), and for security **GitHub does not expose secrets to workflow runs triggered by pull requests from forks**, so distribution only happens on pushes to your own `main`, which is exactly what the job's `if: github.ref == 'refs/heads/main'` already restricts it to.

With both secrets set and a tester group named `testers`, the `distribute` job runs end to end: push to `main`, and minutes later your testers get an email with the new build. To try the same thing from your own machine, export `FIREBASE_APP_ID` and `GOOGLE_APPLICATION_CREDENTIALS` and run `./gradlew assembleRelease appDistributionUploadRelease`. Nothing here is billed, so this is a realistic thing to actually try (extend-it exercise 2).

**Docs:** [Distribute with Gradle](https://firebase.google.com/docs/app-distribution/android/distribute-gradle) · [Using secrets in GitHub Actions](https://docs.github.com/en/actions/security-guides/using-secrets-in-github-actions) · [Firebase App Distribution](https://firebase.google.com/docs/app-distribution) · [Get started (Android)](https://firebase.google.com/docs/app-distribution/android/distribute-console) · [Manage testers and groups](https://firebase.google.com/docs/app-distribution/manage-testers)

### The last mile: the Play Store release tracks (primer, no exercise)

When an app is ready for the public it goes through **Google Play**, which does not just have "published/unpublished" but a ladder of **tracks**, each a wider audience:

- **Internal testing**: up to 100 testers you list; available in minutes, the fastest ring, for your own team.
- **Closed testing**: a larger invited group (by email list or a Google Group); this is where you gather real feedback before opening up. Play now requires new personal-developer accounts to run a closed test with a minimum number of testers before they can go to production.
- **Open testing**: anyone with the link can join; a public beta.
- **Production**: everyone on the store. You can do a **staged rollout**: release to 5%, then 20%, then 100%, watching crash rates and reviews, and **halt** the rollout if something breaks, so a bad build reaches only a fraction of users.

Each promotion up the ladder can be automated. The same GitHub Actions idea extends to the store: an action such as `r0adkll/upload-google-play` (or a **Fastlane** lane) takes your signed **AAB** and a **Play service-account** key (again a repository secret) and uploads it to a chosen track. So a full pipeline reads: PR → CI gate (Part 3) → merge to `main` → build signed AAB → upload to the *internal* track → a human promotes it up the tracks as confidence grows. You will not build this here (it needs a paid Play Console account and a registered app), but you should recognise it: CD is the same workflow-with-secrets pattern, aimed at the store instead of at an emulator.

**Docs:** [Set up an open, closed, or internal test](https://support.google.com/googleplay/android-developer/answer/9845334) · [Releases and rollouts overview](https://support.google.com/googleplay/android-developer/answer/9859654) · [upload-google-play action](https://github.com/r0adkll/upload-google-play)

---

## Part 5: Extend it

Do at least one.

1. **Turn on R8.** Set `isMinifyEnabled = true` (and `isShrinkResources = true`) on the release build type, then `./gradlew assembleRelease`. Does it still build? Install it and check nothing that uses reflection (the JSON parsing, the DI graph) crashes. If it does, find the keep rule that fixes it. This is the real reason a release-build gate exists.
2. **Distribute to yourself.** Create a free Firebase project, add a tester group of one (you), and run the App Distribution Gradle task, either locally (`export FIREBASE_APP_ID=...` and `GOOGLE_APPLICATION_CREDENTIALS=...`, then `./gradlew assembleRelease appDistributionUploadRelease`) or by adding the `distribute` job above with your own secrets. Install the build from the email. You have now run a delivery pipeline end to end.
3. **Fail the build on a warning.** Configure lint to treat a chosen issue as an error (`lint { }` in Gradle), introduce that issue, and watch the `unit-tests` job go red. A gate is only as strong as what it refuses to let through.
4. **Cache and speed.** Read what `gradle/actions/setup-gradle` caches, then look at your job run times. Which job is the bottleneck, and what makes the emulator job slow?
5. **A status badge.** Add the workflow's status badge to the project README, so the health of `main` is visible at a glance. (Where does the badge's truth come from?)

For each, write one line: *what did the gate start catching, or start delivering, and who benefits?*

---

## Part 6: You are done when

```bash
./gradlew testDebugUnitTest              # unit tests pass
./gradlew lintDebug                      # lint passes (including after wiring the App Distribution plugin)
./gradlew connectedDebugAndroidTest      # instrumented tests, including your new PostsScreenTest, pass
./gradlew assembleRelease                # the release build compiles
./gradlew tasks --all | grep appDistributionUploadRelease   # the App Distribution task is wired
```

And `.github/workflows/ci.yml` exists and is valid, with the three jobs (`unit-tests`, `instrumented-tests`, `release-build`), so that when the project is pushed to GitHub, every push and pull request runs the suite automatically. That is the deliverable: not more tests for their own sake, but a machine that runs them for you, every time, and blocks what is broken.

Commit your work:
```bash
git add -A && git commit -m "Lab 9 complete"
```

---

## Apply it to your app

Your project milestone: add a CI workflow to your team's repository that runs your unit tests and lint on every pull request (and, if you can, your instrumented tests on an emulator), and turn on the branch protection that requires it to pass before merging. From now on your reviewed per-lab pull requests are gated by green checks. Then answer: *which of your tests belong in the fast gate, and why?*

## Using AI on this lab

Good uses: the exact YAML for a workflow step, a Compose test matcher, a lint configuration option. Reason unaided about the real decisions: *which tests should be unit and which must be instrumented, and why? what belongs in the fast gate versus the slow one? what should the gate refuse to merge?* If you cannot justify the shape of your pyramid and your pipeline, you have not finished the lab.

## What's next

Lab 10 is the capstone: you add the one **integrated mobile-computing concept** that makes your app more than a CRUD client, an on-device model, a sensor, device-to-device, whatever your project calls for, on top of the productionised base (architecture, networking, persistence, offline sync, DI, and now a CI gate) you have spent the course building.

*This lab adapts ideas from [Test apps on Android](https://developer.android.com/training/testing) and [GitHub Actions](https://docs.github.com/en/actions) documentation.*
