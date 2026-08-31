package mobile.posts

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

/**
 * The per-post state of the on-device translation feature (Lab 10). A post is untranslated until the
 * user asks; then it is in progress, then either translated (with the language ML Kit detected) or
 * failed. Kept per-post so each row translates independently.
 */
sealed interface TranslationUiState {
    data object InProgress : TranslationUiState
    data class Done(val sourceLanguage: String, val text: String) : TranslationUiState
    data class Failed(val message: String) : TranslationUiState
}

/**
 * The complete, immutable screen state. The posts and the bookmarked ids now come from the database
 * (Lab 6); the search query and filter are transient UI state. [visiblePosts] and [bookmarkCount] are
 * DERIVED. [isLoading] / [errorMessage] describe the network refresh. [translations] holds the
 * on-device translation state per post id (Lab 10); [targetLanguage] is the language to translate into.
 */
data class PostsUiState(
    val posts: List<Post> = emptyList(),
    val bookmarkedIds: Set<Int> = emptySet(),
    val query: String = "",
    val showBookmarkedOnly: Boolean = false,
    val isLoading: Boolean = false,
    val errorMessage: String? = null,
    val targetLanguage: String = "es",
    val translations: Map<Int, TranslationUiState> = emptyMap(),
) {
    val visiblePosts: List<Post>
        get() = posts.filter { post ->
            (!showBookmarkedOnly || post.id in bookmarkedIds) &&
                post.title.contains(query.trim(), ignoreCase = true)
        }

    val bookmarkCount: Int
        get() = bookmarkedIds.size
}

/**
 * Exercise 3. The ViewModel now OBSERVES the database (Lab 6).
 *
 * Instead of holding the posts itself, it collects the repository's Flows and copies each new value
 * into the state. So a write anywhere (a network refresh, a bookmark toggle) flows through Room and
 * back into the UI automatically. The database is the single source of truth; the ViewModel is just a
 * lens onto it.
 *
 * Implement the four TODOs:
 *   - in init, launch a coroutine that collects repository.observePosts() and copies each list into
 *     state.posts; and another that collects observeBookmarkIds() into state.bookmarkedIds.
 *   - refresh(): set isLoading, try repository.refresh(), catch into errorMessage, clear isLoading.
 *   - toggleBookmark(id): ask the repository to flip the bookmark (add it if it is not currently in
 *     bookmarkedIds, remove it otherwise). The change comes back through the Flow.
 */
@HiltViewModel
class PostsViewModel @Inject constructor(
    private val repository: PostsRepository,
    private val translator: PostTranslator,
) : ViewModel() {

    private val _uiState = MutableStateFlow(PostsUiState(isLoading = true))
    val uiState: StateFlow<PostsUiState> = _uiState.asStateFlow()

    init {
        viewModelScope.launch {
            repository.observePosts().collect { posts ->
                _uiState.update { it.copy(posts = posts) }
            }
        }
        viewModelScope.launch {
            repository.observeBookmarkIds().collect { ids ->
                _uiState.update { it.copy(bookmarkedIds = ids) }
            }
        }
        refresh()
    }

    fun refresh() {
        viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true, errorMessage = null) }
            try {
                repository.refresh()
                _uiState.update { it.copy(isLoading = false) }
            } catch (e: Exception) {
                _uiState.update { it.copy(isLoading = false, errorMessage = e.message ?: "Something went wrong") }
            }
        }
    }

    fun toggleBookmark(id: Int) {
        viewModelScope.launch {
            repository.setBookmarked(id, bookmarked = id !in _uiState.value.bookmarkedIds)
        }
    }

    /**
     * Translate one post's body ON-DEVICE into [PostsUiState.targetLanguage] (Lab 10). The heavy work
     * happens behind the [PostTranslator] interface, so this ViewModel neither knows nor cares that the
     * computation runs on the device rather than in the cloud; that placement is chosen in the graph.
     */
    fun translate(postId: Int) {
        val post = _uiState.value.posts.firstOrNull { it.id == postId } ?: return
        viewModelScope.launch {
            _uiState.update { it.copy(translations = it.translations + (postId to TranslationUiState.InProgress)) }
            val outcome = try {
                val result = translator.translate(post.body, _uiState.value.targetLanguage)
                TranslationUiState.Done(result.sourceLanguage, result.translatedText)
            } catch (e: Exception) {
                TranslationUiState.Failed(e.message ?: "Could not translate")
            }
            _uiState.update { it.copy(translations = it.translations + (postId to outcome)) }
        }
    }

    fun setQuery(query: String) {
        _uiState.update { it.copy(query = query) }
    }

    fun setShowBookmarkedOnly(only: Boolean) {
        _uiState.update { it.copy(showBookmarkedOnly = only) }
    }
}
