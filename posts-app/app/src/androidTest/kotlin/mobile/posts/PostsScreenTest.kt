package mobile.posts

/*
 * Exercise 1. The missing UI test (the top of the pyramid). See docs/lab9.md, Part 2 "The gap" and
 * exercise 1.
 *
 * First add the Compose UI-test dependencies (see the guide): compose-ui-test-junit4 and
 * compose-ui-test-manifest, plus the compose BOM platform for androidTest.
 *
 * Then write a `@RunWith(AndroidJUnit4::class) class PostsScreenTest` with a
 * `@get:Rule val rule = createAndroidComposeRule<ComponentActivity>()`. PostsScreen is stateless, so
 * render it with a state and assert the UI:
 *   - success: rule.setContent { AppTheme { PostsScreen(state = PostsUiState(posts =
 *       listOf(Post(1, "A headline", "the body")), isLoading = false), onQueryChange = {},
 *       onShowBookmarkedOnlyChange = {}, onToggleBookmark = {}, onRetry = {}) } } then
 *       rule.onNodeWithText("A headline").assertIsDisplayed() (and the body);
 *   - error: state = PostsUiState(errorMessage = "Boom", isLoading = false); "Retry" is displayed and
 *       performClick() calls your onRetry (capture a Boolean);
 *   - save: a post is shown; performClick() on "Save" calls onToggleBookmark with the post's id.
 *
 * (Imports: androidx.compose.ui.test.*, androidx.compose.ui.test.junit4.v2.createAndroidComposeRule,
 * androidx.activity.ComponentActivity, androidx.test.ext.junit.runners.AndroidJUnit4, org.junit.*.)
 */
