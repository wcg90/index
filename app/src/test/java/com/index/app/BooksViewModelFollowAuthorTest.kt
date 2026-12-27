package com.index.app

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.index.app.data.local.BookEntity
import com.index.app.data.local.IndexDatabase
import com.index.app.data.preferences.NoOpSecretCipher
import com.index.app.data.preferences.SettingsRepository
import com.index.app.data.repository.IndexRepository
import com.index.app.domain.model.BookFormat
import com.index.app.domain.model.BookShelf
import com.index.app.ui.books.BooksViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = android.app.Application::class)
class BooksViewModelFollowAuthorTest {

    private lateinit var context: Context
    private lateinit var database: IndexDatabase
    private lateinit var repository: IndexRepository
    private lateinit var settingsRepository: SettingsRepository
    private lateinit var viewModel: BooksViewModel
    private val testDispatcher = UnconfinedTestDispatcher()

    @Before
    fun setUp() = runBlocking {
        Dispatchers.setMain(testDispatcher)
        context = ApplicationProvider.getApplicationContext()
        database = Room.inMemoryDatabaseBuilder(context, IndexDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        repository = IndexRepository(database)
        settingsRepository = SettingsRepository(context, NoOpSecretCipher)
        settingsRepository.setHardcoverToken("")
        viewModel = BooksViewModel(
            repository = repository,
            settingsRepository = settingsRepository,
            seedFollowedAuthorOnFollow = false,
        )
    }

    @After
    fun tearDown() = runBlocking {
        settingsRepository.setHardcoverToken("")
        database.close()
        Dispatchers.resetMain()
    }

    @Test
    fun toggleFollowAuthor_withoutHardcoverToken_normalizesNameAndExplainsTokenRequirement() = runBlocking {
        val collector = launch { viewModel.uiState.collect {} }
        try {
            viewModel.toggleFollowAuthor("  Brandon   Sanderson  ")

            val state = withTimeout(5_000L) {
                viewModel.uiState.first {
                    it.isAuthorFollowed("brandon sanderson") && it.statusMessage != null
                }
            }
            assertTrue(state.isAuthorFollowed("Brandon Sanderson"))
            assertTrue(state.isAuthorFollowed("  brandon   sanderson "))
            assertEquals("Brandon Sanderson", state.findFollowedAuthor("BRANDON SANDERSON")?.name)
            assertFalse(state.hasHardcoverToken)
            assertEquals(
                "Following Brandon Sanderson (add a Hardcover token in Settings for release alerts)",
                state.statusMessage,
            )
            assertFalse(state.canUndoDelete)
            assertTrue(state.canUndoFollow)
        } finally {
            collector.cancel()
        }
    }

    @Test
    fun toggleFollowAuthor_withHardcoverToken_showsRadarStatusMessage() = runBlocking {
        settingsRepository.setHardcoverToken("hc_test_token_123")
        val collector = launch { viewModel.uiState.collect {} }
        try {
            withTimeout(5_000L) {
                viewModel.uiState.first { it.hasHardcoverToken }
            }

            viewModel.toggleFollowAuthor("Ursula K. Le Guin")

            val state = withTimeout(5_000L) {
                viewModel.uiState.first {
                    it.isAuthorFollowed("Ursula K. Le Guin") && it.statusMessage != null
                }
            }
            assertTrue(state.hasHardcoverToken)
            assertNotNull(state.findFollowedAuthor("ursula k. le guin"))
            assertEquals("Following Ursula K. Le Guin on Radar", state.statusMessage)
        } finally {
            collector.cancel()
        }
    }

    @Test
    fun toggleFollowAuthor_whenAlreadyFollowedWithDifferentCasing_unfollowsAuthor() = runBlocking {
        val collector = launch { viewModel.uiState.collect {} }
        try {
            viewModel.toggleFollowAuthor("N. K. Jemisin")
            withTimeout(5_000L) {
                viewModel.uiState.first { it.isAuthorFollowed("N. K. Jemisin") }
            }

            viewModel.clearStatusMessage()
            viewModel.toggleFollowAuthor("  n. k.   jemisin  ")

            val state = withTimeout(5_000L) {
                viewModel.uiState.first {
                    !it.isAuthorFollowed("N. K. Jemisin") && it.statusMessage != null
                }
            }
            assertTrue(state.followedAuthorsByKey.isEmpty())
            assertNull(state.findFollowedAuthor("N. K. Jemisin"))
            assertEquals("Unfollowed N. K. Jemisin", state.statusMessage)
        } finally {
            collector.cancel()
        }
    }

    @Test
    fun toggleFollowAuthor_blankName_isNoOp() = runBlocking {
        val collector = launch { viewModel.uiState.collect {} }
        try {
            viewModel.toggleFollowAuthor("   \t  ")
            val state = withTimeout(5_000L) {
                viewModel.uiState.first()
            }
            assertTrue(state.followedAuthorsByKey.isEmpty())
            assertTrue(repository.getFollowedAuthorsSnapshot().isEmpty())
            assertNull(state.statusMessage)
            assertFalse(state.canUndoFollow)
        } finally {
            collector.cancel()
        }
    }

    @Test
    fun undoFollowAuthor_revertsFollowAndUnfollow() = runBlocking {
        val collector = launch { viewModel.uiState.collect {} }
        try {
            // Follow, then undo -> unfollowed
            viewModel.toggleFollowAuthor("Ted Chiang")
            withTimeout(5_000L) {
                viewModel.uiState.first { it.isAuthorFollowed("Ted Chiang") && it.canUndoFollow }
            }

            viewModel.undoFollowAuthor()
            val afterUndoFollow = withTimeout(5_000L) {
                viewModel.uiState.first {
                    !it.isAuthorFollowed("Ted Chiang") &&
                        !it.canUndoFollow &&
                        it.statusMessage == "Unfollowed Ted Chiang"
                }
            }
            assertEquals("Unfollowed Ted Chiang", afterUndoFollow.statusMessage)

            // Follow again, then unfollow, then undo -> re-followed
            viewModel.toggleFollowAuthor("Ted Chiang")
            withTimeout(5_000L) {
                viewModel.uiState.first { it.isAuthorFollowed("Ted Chiang") && it.canUndoFollow }
            }
            viewModel.toggleFollowAuthor("Ted Chiang")
            withTimeout(5_000L) {
                viewModel.uiState.first { !it.isAuthorFollowed("Ted Chiang") && it.canUndoFollow }
            }

            viewModel.undoFollowAuthor()
            val afterUndoUnfollow = withTimeout(5_000L) {
                viewModel.uiState.first {
                    it.isAuthorFollowed("Ted Chiang") &&
                        !it.canUndoFollow &&
                        it.statusMessage == "Following Ted Chiang again"
                }
            }
            assertEquals("Following Ted Chiang again", afterUndoUnfollow.statusMessage)
        } finally {
            collector.cancel()
        }
    }

    @Test
    fun toggleFollowedAuthorsOnly_filtersBooksByFollowedAuthorsCaseInsensitively() = runBlocking {
        repository.saveBook(BookEntity(title = "Dune", author = "Frank Herbert"))
        repository.saveBook(BookEntity(title = "Mistborn", author = "  Brandon   Sanderson "))
        repository.saveBook(BookEntity(title = "Solaris", author = "Stanislaw Lem"))
        repository.addFollowedAuthor("brandon sanderson")

        val collector = launch { viewModel.uiState.collect {} }
        try {
            withTimeout(5_000L) {
                viewModel.uiState.first { it.allBooks.size == 3 && it.isAuthorFollowed("Brandon Sanderson") }
            }

            viewModel.toggleFollowedAuthorsOnly()
            val filtered = withTimeout(5_000L) {
                viewModel.uiState.first { it.followedAuthorsOnly && it.filteredBooks.size == 1 }
            }
            assertEquals(listOf("Mistborn"), filtered.filteredBooks.map { it.title })

            viewModel.toggleFollowedAuthorsOnly()
            val unfiltered = withTimeout(5_000L) {
                viewModel.uiState.first { !it.followedAuthorsOnly && it.filteredBooks.size == 3 }
            }
            assertEquals(3, unfiltered.filteredBooks.size)
        } finally {
            collector.cancel()
        }
    }

    @Test
    fun filterBooksByAuthor_clearsActiveFiltersAndSetsSearchQuery() = runBlocking {
        repository.saveBook(
            BookEntity(
                title = "The Fifth Season",
                author = "N. K. Jemisin",
                shelf = BookShelf.FINISHED,
                preferredFormat = BookFormat.KINDLE,
            ),
        )
        repository.saveBook(
            BookEntity(
                title = "The Obelisk Gate",
                author = "N. K. Jemisin",
                shelf = BookShelf.BACKLOG,
                preferredFormat = BookFormat.PRINT,
            ),
        )
        repository.saveBook(
            BookEntity(
                title = "Piranesi",
                author = "Susanna Clarke",
                shelf = BookShelf.UP_NEXT,
                preferredFormat = BookFormat.AUDIBLE,
            ),
        )

        val collector = launch { viewModel.uiState.collect {} }
        try {
            withTimeout(5_000L) { viewModel.uiState.first { it.allBooks.size == 3 } }

            viewModel.selectShelf(BookShelf.UP_NEXT)
            viewModel.selectFormat(BookFormat.AUDIBLE)
            viewModel.selectTag("favorites")
            viewModel.toggleLibbyAvailableOnly()
            viewModel.toggleFollowedAuthorsOnly()

            viewModel.filterBooksByAuthor("  N. K.   Jemisin  ")

            val state = withTimeout(5_000L) {
                viewModel.uiState.first {
                    it.searchQuery == "N. K. Jemisin" && it.filteredBooks.size == 2
                }
            }
            assertNull(state.selectedShelf)
            assertNull(state.selectedFormat)
            assertNull(state.selectedTag)
            assertFalse(state.libbyAvailableOnly)
            assertFalse(state.followedAuthorsOnly)
            assertEquals(
                setOf("The Fifth Season", "The Obelisk Gate"),
                state.filteredBooks.map { it.title }.toSet(),
            )
        } finally {
            collector.cancel()
        }
    }
}
