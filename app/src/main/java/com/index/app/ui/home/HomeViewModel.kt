package com.index.app.ui.home

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.index.app.IndexAppContainer
import com.index.app.data.local.BookEntity
import com.index.app.data.local.RadarAlertEntity
import com.index.app.data.local.WatchItemEntity
import com.index.app.data.preferences.SettingsRepository
import com.index.app.data.repository.IndexRepository
import com.index.app.domain.model.ActivityEntry
import com.index.app.domain.model.BookShelf
import com.index.app.domain.model.CompletionHistoryHelper
import com.index.app.domain.model.HomeStats
import com.index.app.domain.model.HomeStatsCalculator
import com.index.app.domain.model.TvProgressHelper
import com.index.app.domain.model.WatchShelf
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.time.LocalDate

data class HomeUiState(
    val currentlyReadingBooks: List<BookEntity> = emptyList(),
    val currentlyWatchingItems: List<WatchItemEntity> = emptyList(),
    val upNextBooks: List<BookEntity> = emptyList(),
    val upNextWatchItems: List<WatchItemEntity> = emptyList(),
    val topAlerts: List<RadarAlertEntity> = emptyList(),
    val activeAlertCount: Int = 0,
    val stats: HomeStats = HomeStats(
        year = LocalDate.now().year,
        totalBooks = 0,
        totalMovies = 0,
        totalTv = 0,
        booksFinishedThisYear = 0,
        moviesWatchedThisYear = 0,
        tvWatchedThisYear = 0,
        averagePersonalRating = null,
        ratedCount = 0,
        ratingBuckets = mapOf(1 to 0, 2 to 0, 3 to 0, 4 to 0, 5 to 0),
        topGenres = emptyList(),
    ),
    val yearlyBookGoal: Int = 0,
    val yearlyMovieGoal: Int = 0,
    val yearlyTvGoal: Int = 0,
    val recentActivity: List<ActivityEntry> = emptyList(),
    val allActivity: List<ActivityEntry> = emptyList(),
    val statusMessage: String? = null,
)

class HomeViewModel(
    private val repository: IndexRepository,
    private val settingsRepository: SettingsRepository,
) : ViewModel() {

    private val statusMessage = MutableStateFlow<String?>(null)

    val uiState: StateFlow<HomeUiState> = combine(
        repository.observeBooks(),
        repository.observeAllWatchItems(),
        repository.observeActiveRadarAlerts(),
        settingsRepository.settingsFlow,
        statusMessage,
    ) { books, watchItems, alerts, settings, msg ->
        val stats = HomeStatsCalculator.calculate(books, watchItems)
        val activity = HomeStatsCalculator.buildActivityTimeline(books, watchItems)
        HomeUiState(
            currentlyReadingBooks = books.filter { it.shelf == BookShelf.READING },
            currentlyWatchingItems = watchItems.filter { it.shelf == WatchShelf.WATCHING },
            upNextBooks = books.filter { it.shelf == BookShelf.UP_NEXT }.take(8),
            upNextWatchItems = watchItems.filter { it.shelf == WatchShelf.UP_NEXT }.take(8),
            topAlerts = alerts.take(3),
            activeAlertCount = alerts.size,
            stats = stats,
            yearlyBookGoal = settings.yearlyBookGoal,
            yearlyMovieGoal = settings.yearlyMovieGoal,
            yearlyTvGoal = settings.yearlyTvGoal,
            recentActivity = activity.take(5),
            allActivity = activity,
            statusMessage = msg,
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), HomeUiState())

    fun advanceBookPages(book: BookEntity, delta: Int = 25) {
        viewModelScope.launch {
            val nextRaw = (book.currentPage ?: 0) + delta
            val clamped = if (book.pageCount != null && book.pageCount > 0) {
                nextRaw.coerceIn(0, book.pageCount)
            } else {
                nextRaw.coerceAtLeast(0)
            }
            val now = System.currentTimeMillis()
            val finished = book.pageCount != null && book.pageCount > 0 && clamped >= book.pageCount
            val (datesJson, latestFinished) = if (finished && book.shelf != BookShelf.FINISHED) {
                CompletionHistoryHelper.recordCompletionIfNewDay(book.completedDatesJson, book.finishedAtEpochMs, now)
            } else {
                book.completedDatesJson to (if (finished) book.finishedAtEpochMs ?: now else book.finishedAtEpochMs)
            }
            repository.saveBook(
                book.copy(
                    currentPage = clamped,
                    shelf = if (finished) BookShelf.FINISHED else BookShelf.READING,
                    startedAtEpochMs = book.startedAtEpochMs ?: now,
                    finishedAtEpochMs = latestFinished,
                    completedDatesJson = datesJson,
                ),
            )
            statusMessage.value = if (finished) {
                "Finished ${book.title}!"
            } else {
                "Updated ${book.title} to page $clamped"
            }
        }
    }

    fun markBookFinished(book: BookEntity) {
        viewModelScope.launch {
            val now = System.currentTimeMillis()
            val (datesJson, latestFinished) = if (book.shelf != BookShelf.FINISHED) {
                CompletionHistoryHelper.recordCompletionIfNewDay(book.completedDatesJson, book.finishedAtEpochMs, now)
            } else {
                book.completedDatesJson to (book.finishedAtEpochMs ?: now)
            }
            repository.saveBook(
                book.copy(
                    shelf = BookShelf.FINISHED,
                    currentPage = book.pageCount ?: book.currentPage,
                    startedAtEpochMs = book.startedAtEpochMs ?: now,
                    finishedAtEpochMs = latestFinished,
                    completedDatesJson = datesJson,
                ),
            )
            statusMessage.value = "Finished ${book.title}!"
        }
    }

    fun startBook(book: BookEntity) {
        viewModelScope.launch {
            val now = System.currentTimeMillis()
            repository.saveBook(
                book.copy(
                    shelf = BookShelf.READING,
                    startedAtEpochMs = book.startedAtEpochMs ?: now,
                ),
            )
            statusMessage.value = "Started ${book.title}"
        }
    }

    fun incrementEpisode(item: WatchItemEntity) {
        viewModelScope.launch {
            val counts = IndexRepository.decodeIntMap(item.seasonEpisodeCountsJson)
            val advance = TvProgressHelper.advanceEpisode(
                currentSeason = item.currentSeason,
                currentEpisode = item.currentEpisode,
                seasonEpisodeCounts = counts,
                seasonCount = item.seasonCount,
            )
            repository.saveWatchItem(
                item.copy(
                    currentSeason = advance.nextSeason,
                    currentEpisode = advance.nextEpisode,
                    shelf = WatchShelf.WATCHING,
                ),
            )
            statusMessage.value = if (advance.reachedSeriesFinale) {
                "Finished final episode of ${item.title}! Tap Watched to complete."
            } else {
                "${item.title}: S${advance.nextSeason} E${advance.nextEpisode}"
            }
        }
    }

    fun markWatchWatched(item: WatchItemEntity) {
        viewModelScope.launch {
            val now = System.currentTimeMillis()
            val (datesJson, latestWatched) = if (item.shelf != WatchShelf.WATCHED) {
                CompletionHistoryHelper.recordCompletionIfNewDay(item.completedDatesJson, item.watchedAtEpochMs, now)
            } else {
                item.completedDatesJson to (item.watchedAtEpochMs ?: now)
            }
            repository.saveWatchItem(
                item.copy(
                    shelf = WatchShelf.WATCHED,
                    watchedAtEpochMs = latestWatched,
                    completedDatesJson = datesJson,
                ),
            )
            statusMessage.value = "Marked ${item.title} as Watched"
        }
    }

    fun startWatch(item: WatchItemEntity) {
        viewModelScope.launch {
            repository.saveWatchItem(item.copy(shelf = WatchShelf.WATCHING))
            statusMessage.value = "Started ${item.title}"
        }
    }

    fun saveYearlyGoals(books: Int, movies: Int, tv: Int) {
        viewModelScope.launch {
            settingsRepository.setYearlyGoals(books, movies, tv)
            statusMessage.value = "Saved yearly goals"
        }
    }

    fun clearStatusMessage() {
        statusMessage.value = null
    }

    companion object {
        fun factory(container: IndexAppContainer): ViewModelProvider.Factory =
            object : ViewModelProvider.Factory {
                @Suppress("UNCHECKED_CAST")
                override fun <T : ViewModel> create(modelClass: Class<T>): T =
                    HomeViewModel(container.repository, container.settingsRepository) as T
            }
    }
}
