package com.index.app.data.repository

import android.content.Context
import android.net.Uri
import androidx.room.withTransaction
import com.index.app.data.backup.BackupPreferences
import com.index.app.data.backup.IndexBackupPayload
import com.index.app.data.backup.RestoreSummary
import com.index.app.data.backup.toBackupAuthor
import com.index.app.data.backup.toBackupBook
import com.index.app.data.backup.toBackupWatchItem
import com.index.app.data.backup.toEntityOrNull
import com.index.app.data.importer.BookDeduplicator
import com.index.app.data.importer.DuplicateBooksPreview
import com.index.app.data.importer.DuplicateMergeSummary
import com.index.app.data.importer.DuplicateWatchMergeSummary
import com.index.app.data.importer.DuplicateWatchPreview
import com.index.app.data.importer.ImportSummary
import com.index.app.data.importer.LetterboxdImportParser
import com.index.app.data.importer.ParsedLetterboxdFilm
import com.index.app.data.importer.WatchDeduplicator
import com.index.app.data.local.BookEntity
import com.index.app.data.local.FollowedAuthorEntity
import com.index.app.data.local.IndexDatabase
import com.index.app.data.local.RadarAlertEntity
import com.index.app.data.local.WatchItemEntity
import com.index.app.data.remote.BookMetadataClient
import com.index.app.data.remote.HardcoverClient
import com.index.app.data.remote.HardcoverReleaseInfo
import com.index.app.data.remote.HttpClientFactory
import com.index.app.data.remote.LetterboxdRssClient
import com.index.app.data.remote.OmdbClient
import com.index.app.data.remote.OverDriveClient
import com.index.app.data.remote.TmdbClient
import com.index.app.domain.model.BookSearchResult
import com.index.app.domain.model.BookShelf
import com.index.app.domain.model.ConfiguredLibbyLibrary
import com.index.app.domain.model.LibraryAvailability
import com.index.app.domain.model.MediaType
import com.index.app.domain.model.StreamingProvider
import com.index.app.domain.model.WatchSearchResult
import com.index.app.domain.model.WatchShelf
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.withContext
import kotlinx.serialization.encodeToString
import java.net.URLEncoder
import java.util.Locale

data class LetterboxdRssSyncSummary(
    val entriesParsed: Int,
    val importedCount: Int,
    val updatedCount: Int,
    val unchangedCount: Int,
)

data class BatchRefreshSummary(
    val checked: Int,
    val updated: Int,
    val highlighted: Int = 0,
    val failed: Int = 0,
)

class IndexRepository(
    private val database: IndexDatabase,
    private val tmdbClient: TmdbClient = TmdbClient(),
    private val omdbClient: OmdbClient = OmdbClient(),
    private val bookMetadataClient: BookMetadataClient = BookMetadataClient(),
    private val hardcoverClient: HardcoverClient = HardcoverClient(),
    private val overDriveClient: OverDriveClient = OverDriveClient(),
    private val letterboxdRssClient: LetterboxdRssClient = LetterboxdRssClient(),
) {
    private val bookDao = database.bookDao()
    private val watchItemDao = database.watchItemDao()
    private val followedAuthorDao = database.followedAuthorDao()
    private val radarAlertDao = database.radarAlertDao()

    // --- Books ---

    fun observeBooks(): Flow<List<BookEntity>> = bookDao.observeAll()

    suspend fun getAllBooksSnapshot(): List<BookEntity> = bookDao.getAllSnapshot()

    suspend fun saveBook(book: BookEntity): Long =
        if (book.id == 0L) bookDao.insert(book) else {
            bookDao.update(book)
            book.id
        }

    suspend fun deleteBook(book: BookEntity) = bookDao.delete(book)

    suspend fun searchBooks(query: String, hardcoverToken: String = ""): Result<List<BookSearchResult>> {
        val cleanToken = HardcoverClient.normalizeToken(hardcoverToken)
        if (cleanToken.isNotBlank()) {
            val hcResults = hardcoverClient.searchBooks(cleanToken, query)
            if (hcResults.isSuccess && !hcResults.getOrNull().isNullOrEmpty()) {
                return hcResults
            }
        }
        return bookMetadataClient.searchBooks(query)
    }

    suspend fun syncHardcoverTwoWay(rawToken: String): Result<String> = runCatching {
        val token = HardcoverClient.normalizeToken(rawToken)
        require(token.isNotBlank()) { "Add your Hardcover Personal Access Token in Settings first." }

        val remoteBooks = hardcoverClient.fetchUserBooks(token).getOrThrow()
        val localBooks = bookDao.getAllSnapshot().toMutableList()
        var pulled = 0
        var updatedLocal = 0
        var pushed = 0

        for (remote in remoteBooks) {
            val hcId = remote.bookId.toString()
            val match = localBooks.firstOrNull { it.hardcoverId == hcId }
                ?: localBooks.firstOrNull {
                    val remoteBase = BookDeduplicator.normalizeBaseTitle(remote.title)
                    remoteBase.isNotEmpty() && BookDeduplicator.normalizeBaseTitle(it.title) == remoteBase
                }
                ?: localBooks.firstOrNull {
                    bookKey(it.title, it.author) == bookKey(remote.title, remote.author)
                }

            if (match == null) {
                val inserted = BookEntity(
                    title = remote.title,
                    author = remote.author,
                    coverUrl = remote.coverUrl,
                    pageCount = remote.pages,
                    releaseDate = remote.releaseYear,
                    shelf = remote.toShelf(),
                    personalRating = remote.rating,
                    hardcoverId = hcId,
                    hardcoverSlug = remote.slug,
                    hardcoverUserBookId = remote.userBookId,
                    finishedAtEpochMs = null,
                )
                val id = bookDao.insert(inserted)
                localBooks.add(inserted.copy(id = id))
                pulled++
            } else {
                val updated = match.copy(
                    hardcoverId = hcId,
                    hardcoverSlug = match.hardcoverSlug ?: remote.slug,
                    hardcoverUserBookId = remote.userBookId,
                    personalRating = match.personalRating ?: remote.rating,
                    coverUrl = match.coverUrl ?: remote.coverUrl,
                )
                if (updated != match) {
                    bookDao.update(updated)
                    updatedLocal++
                }
            }
        }

        // Push local books linked to Hardcover IDs
        val latestLocal = bookDao.getAllSnapshot()
        for (local in latestLocal) {
            val hcBookId = local.hardcoverId?.toIntOrNull() ?: continue
            val remoteMatch = remoteBooks.firstOrNull { it.bookId == hcBookId }
            val desiredStatus = HardcoverClient.shelfToStatusId(local.shelf)
            if (remoteMatch == null || remoteMatch.statusId != desiredStatus ||
                (local.personalRating != null && local.personalRating != remoteMatch.rating)
            ) {
                hardcoverClient.upsertUserBook(token, hcBookId, local.shelf, local.personalRating)
                    .onSuccess { ubId ->
                        pushed++
                        if (ubId != null && local.hardcoverUserBookId != ubId) {
                            bookDao.update(local.copy(hardcoverUserBookId = ubId))
                        }
                    }
            }
        }

        "Hardcover synced: $pulled imported, $updatedLocal linked, $pushed pushed."
    }

    suspend fun pushBookToHardcoverIfEnabled(
        book: BookEntity,
        rawToken: String,
        autoSyncEnabled: Boolean,
    ) {
        if (!autoSyncEnabled) return
        val token = HardcoverClient.normalizeToken(rawToken)
        if (token.isBlank()) return
        val hcBookId = book.hardcoverId?.toIntOrNull() ?: return
        runCatching {
            hardcoverClient.upsertUserBook(token, hcBookId, book.shelf, book.personalRating)
                .onSuccess { ubId ->
                    if (ubId != null && book.id > 0L && book.hardcoverUserBookId != ubId) {
                        val latest = bookDao.getById(book.id) ?: return@onSuccess
                        bookDao.update(latest.copy(hardcoverUserBookId = ubId))
                    }
                }
        }
    }

    suspend fun refreshBookMetadata(
        book: BookEntity,
        hardcoverToken: String,
    ): Result<BookEntity> = runCatching {
        val queries = buildList {
            book.isbn13?.trim()?.takeIf { it.isNotEmpty() }?.let { add(it) }
            val titleAuthor = listOf(book.title.trim(), book.author.trim())
                .filter { it.isNotEmpty() }
                .joinToString(" ")
            if (titleAuthor.isNotEmpty()) add(titleAuthor)
        }
        val baseTitle = BookDeduplicator.normalizeBaseTitle(book.title)
        var bestMatch: BookSearchResult? = null
        for (q in queries) {
            val results = searchBooks(q, hardcoverToken).getOrNull().orEmpty()
            val match = results.firstOrNull { r ->
                !book.isbn13.isNullOrBlank() && r.isbn13 == book.isbn13
            } ?: results.firstOrNull { r ->
                baseTitle.isNotEmpty() && BookDeduplicator.normalizeBaseTitle(r.title) == baseTitle
            } ?: results.firstOrNull()
            if (match != null) {
                bestMatch = match
                break
            }
        }
        val now = System.currentTimeMillis()
        val updated = if (bestMatch != null) {
            book.copy(
                coverUrl = book.coverUrl?.takeIf { it.isNotBlank() } ?: bestMatch.coverUrl,
                pageCount = book.pageCount?.takeIf { it > 0 } ?: bestMatch.pageCount,
                releaseDate = book.releaseDate?.takeIf { it.isNotBlank() } ?: bestMatch.releaseDate,
                isbn13 = book.isbn13?.takeIf { it.isNotBlank() } ?: bestMatch.isbn13,
                seriesName = book.seriesName?.takeIf { it.isNotBlank() } ?: bestMatch.seriesName,
                seriesPosition = book.seriesPosition ?: bestMatch.seriesPosition,
                communityRating = book.communityRating ?: bestMatch.communityRating,
                communityRatingSource = book.communityRatingSource ?: bestMatch.communityRatingSource,
                hardcoverId = book.hardcoverId?.takeIf { it.isNotBlank() } ?: bestMatch.hardcoverId,
                hardcoverSlug = book.hardcoverSlug?.takeIf { it.isNotBlank() } ?: bestMatch.hardcoverSlug,
                synopsis = book.synopsis?.takeIf { it.isNotBlank() } ?: bestMatch.synopsis,
                genresJson = book.genresJson?.takeIf { it.isNotBlank() } ?: encodeStringList(bestMatch.genres),
                metadataUpdatedAtEpochMs = now,
            )
        } else {
            book.copy(metadataUpdatedAtEpochMs = now)
        }
        bookDao.update(updated)
        updated
    }

    suspend fun refreshMissingBookMetadata(
        hardcoverToken: String,
        onProgress: (current: Int, total: Int) -> Unit = { _, _ -> },
    ): Result<BatchRefreshSummary> = runCatching {
        val candidates = bookDao.getAllSnapshot().filter { book ->
            book.metadataUpdatedAtEpochMs == null && (
                book.coverUrl.isNullOrBlank() ||
                    book.synopsis.isNullOrBlank() ||
                    book.pageCount == null ||
                    book.genresJson.isNullOrBlank()
                )
        }
        var updated = 0
        var failed = 0
        candidates.forEachIndexed { idx, book ->
            onProgress(idx + 1, candidates.size)
            refreshBookMetadata(book, hardcoverToken).fold(
                onSuccess = { result ->
                    if (result.coverUrl != book.coverUrl ||
                        result.synopsis != book.synopsis ||
                        result.pageCount != book.pageCount ||
                        result.genresJson != book.genresJson
                    ) {
                        updated++
                    }
                },
                onFailure = { failed++ },
            )
            if (idx < candidates.lastIndex) delay(200L)
        }
        BatchRefreshSummary(
            checked = candidates.size,
            updated = updated,
            failed = failed,
        )
    }

    suspend fun checkLibbyForActiveBooks(
        libraries: List<ConfiguredLibbyLibrary>,
        force: Boolean = false,
        onProgress: (current: Int, total: Int) -> Unit = { _, _ -> },
    ): BatchRefreshSummary {
        val targets = bookDao.getAllSnapshot()
            .filter { it.shelf == BookShelf.UP_NEXT || it.shelf == BookShelf.READING }
        var updated = 0
        var availableNow = 0
        var failed = 0

        targets.forEachIndexed { idx, book ->
            onProgress(idx + 1, targets.size)
            val result = checkBookLibbyAvailability(
                book = book,
                libraries = libraries,
                force = force,
            )
            result.fold(
                onSuccess = { checked ->
                    if (checked.libbyCheckedAtEpochMs != book.libbyCheckedAtEpochMs) updated++
                    val availMap = resolveLibbyAvailabilityMap(checked, libraries)
                    val isAvail = availMap.values.any { avail ->
                        avail.ebook?.isAvailable == true || avail.audiobook?.isAvailable == true
                    }
                    if (isAvail) availableNow++
                },
                onFailure = { failed++ },
            )
            if (idx < targets.lastIndex) delay(200L)
        }

        return BatchRefreshSummary(
            checked = targets.size,
            updated = updated,
            highlighted = availableNow,
            failed = failed,
        )
    }

    suspend fun checkLibbyForActiveBooks(
        pinesKey: String,
        fultonKey: String,
        force: Boolean = false,
        onProgress: (current: Int, total: Int) -> Unit = { _, _ -> },
    ): BatchRefreshSummary = checkLibbyForActiveBooks(
        libraries = listOfNotNull(
            pinesKey.trim().takeIf { it.isNotEmpty() }?.let { ConfiguredLibbyLibrary(it, "PINES") },
            fultonKey.trim().takeIf { it.isNotEmpty() }?.let { ConfiguredLibbyLibrary(it, "Fulton") },
        ),
        force = force,
        onProgress = onProgress,
    )

    suspend fun checkBookLibbyAvailability(
        book: BookEntity,
        libraries: List<ConfiguredLibbyLibrary>,
        force: Boolean = false,
    ): Result<BookEntity> = runCatching {
        val now = System.currentTimeMillis()
        if (!force && OverDriveClient.isCacheFresh(book.libbyCheckedAtEpochMs, now)) {
            return@runCatching book
        }

        val cleanLibs = libraries
            .map { it.copy(key = it.key.trim().lowercase(Locale.ROOT)) }
            .filter { it.key.isNotEmpty() }
            .distinctBy { it.key }
        if (cleanLibs.isEmpty()) return@runCatching book

        val mergedMap = resolveLibbyAvailabilityMap(book, cleanLibs).toMutableMap()
        cleanLibs.forEachIndexed { idx, lib ->
            if (idx > 0) delay(OverDriveClient.THROTTLE_DELAY_MS)
            val avail = overDriveClient.checkAvailability(
                libraryKey = lib.key,
                title = book.title,
                author = book.author,
                isbn13 = book.isbn13,
                nowEpochMs = now,
            ).getOrNull()
            if (avail != null) {
                mergedMap[lib.key] = avail
            }
        }

        val pinesKey = cleanLibs.firstOrNull { it.key == "gadd" }?.key ?: cleanLibs.getOrNull(0)?.key
        val fultonKey = cleanLibs.firstOrNull { it.key == "afpls" }?.key ?: cleanLibs.getOrNull(1)?.key
        val pinesAvail = pinesKey?.let { mergedMap[it] }
        val fultonAvail = fultonKey?.let { mergedMap[it] }

        val updated = book.copy(
            libbyAvailabilityMapJson = if (mergedMap.isNotEmpty()) encodeLibbyAvailabilityMap(mergedMap) else book.libbyAvailabilityMapJson,
            libbyPinesStatus = pinesAvail?.let { OverDriveClient.formatStatusSummary(it) } ?: book.libbyPinesStatus,
            libbyFultonStatus = fultonAvail?.let { OverDriveClient.formatStatusSummary(it) } ?: book.libbyFultonStatus,
            libbyPinesAvailabilityJson = pinesAvail?.let { encodeLibraryAvailability(it) } ?: book.libbyPinesAvailabilityJson,
            libbyFultonAvailabilityJson = fultonAvail?.let { encodeLibraryAvailability(it) } ?: book.libbyFultonAvailabilityJson,
            libbyCheckedAtEpochMs = now,
        )
        bookDao.update(updated)
        updated
    }

    suspend fun checkBookLibbyAvailability(
        book: BookEntity,
        pinesKey: String,
        fultonKey: String,
        force: Boolean = false,
    ): Result<BookEntity> = checkBookLibbyAvailability(
        book = book,
        libraries = listOfNotNull(
            pinesKey.trim().takeIf { it.isNotEmpty() }?.let { ConfiguredLibbyLibrary(it, "PINES") },
            fultonKey.trim().takeIf { it.isNotEmpty() }?.let { ConfiguredLibbyLibrary(it, "Fulton") },
        ),
        force = force,
    )

    suspend fun previewDuplicateBooks(): DuplicateBooksPreview {
        val books = bookDao.getAllSnapshot()
        val groups = BookDeduplicator.findDuplicateGroups(books)
        val extraRows = groups.sumOf { it.size - 1 }
        return DuplicateBooksPreview(groupCount = groups.size, duplicateRowCount = extraRows)
    }

    suspend fun mergeDuplicateBooks(): DuplicateMergeSummary = database.withTransaction {
        val books = bookDao.getAllSnapshot()
        val groups = BookDeduplicator.findDuplicateGroups(books)
        val groupedIds = mutableSetOf<Long>()
        var rowsRemoved = 0

        for (group in groups) {
            val plan = BookDeduplicator.mergeGroup(group)
            bookDao.update(plan.merged)
            plan.idsToDelete.forEach { id ->
                bookDao.deleteById(id)
                rowsRemoved++
            }
            group.forEach { groupedIds.add(it.id) }
        }

        var authorsNormalized = 0
        for (book in books) {
            if (book.id in groupedIds) continue
            val cleanAuthor = BookDeduplicator.normalizeAuthor(book.author)
            if (cleanAuthor != book.author) {
                bookDao.update(book.copy(author = cleanAuthor))
                authorsNormalized++
            }
        }

        DuplicateMergeSummary(
            groupsMerged = groups.size,
            rowsRemoved = rowsRemoved,
            authorsNormalized = authorsNormalized,
        )
    }

    suspend fun importBooks(parsedBooks: List<BookEntity>, sourceName: String): ImportSummary {
        val existing = bookDao.getAllSnapshot()
        val existingIsbns = existing.mapNotNull { it.isbn13?.takeIf { s -> s.isNotBlank() } }.toMutableSet()
        val existingHardcoverIds = existing.mapNotNull { it.hardcoverId?.takeIf { s -> s.isNotBlank() } }.toMutableSet()
        val existingBaseTitles = existing.mapNotNull { BookDeduplicator.normalizeBaseTitle(it.title).takeIf { s -> s.isNotEmpty() } }.toMutableSet()

        val toInsert = mutableListOf<BookEntity>()
        var duplicates = 0

        for (book in parsedBooks) {
            val normalizedBook = book.copy(author = BookDeduplicator.normalizeAuthor(book.author))
            val isbn = normalizedBook.isbn13?.takeIf { it.isNotBlank() }
            val hcId = normalizedBook.hardcoverId?.takeIf { it.isNotBlank() }
            val baseTitle = BookDeduplicator.normalizeBaseTitle(normalizedBook.title)
            if ((isbn != null && isbn in existingIsbns) ||
                (hcId != null && hcId in existingHardcoverIds) ||
                (baseTitle.isNotEmpty() && baseTitle in existingBaseTitles)
            ) {
                duplicates++
                continue
            }
            if (isbn != null) existingIsbns.add(isbn)
            if (hcId != null) existingHardcoverIds.add(hcId)
            if (baseTitle.isNotEmpty()) existingBaseTitles.add(baseTitle)
            toInsert.add(normalizedBook)
        }

        if (toInsert.isNotEmpty()) {
            bookDao.insertAll(toInsert)
        }

        return ImportSummary(
            sourceName = sourceName,
            totalParsed = parsedBooks.size,
            importedCount = toInsert.size,
            duplicateCount = duplicates,
        )
    }

    // --- Movies & TV ---

    fun observeAllWatchItems(): Flow<List<WatchItemEntity>> = watchItemDao.observeAll()

    fun observeWatchItems(mediaType: MediaType): Flow<List<WatchItemEntity>> =
        watchItemDao.observeByType(mediaType)

    suspend fun getAllWatchItemsSnapshot(): List<WatchItemEntity> = watchItemDao.getAllSnapshot()

    suspend fun getMoviesSnapshot(): List<WatchItemEntity> = watchItemDao.getSnapshotByType(MediaType.MOVIE)

    suspend fun saveWatchItem(item: WatchItemEntity): Long =
        if (item.id == 0L) watchItemDao.insert(item) else {
            watchItemDao.update(item)
            item.id
        }

    suspend fun deleteWatchItem(item: WatchItemEntity) = watchItemDao.delete(item)

    suspend fun previewDuplicateWatchItems(): DuplicateWatchPreview {
        val items = watchItemDao.getAllSnapshot()
        val groups = WatchDeduplicator.findDuplicateGroups(items)
        val extraRows = groups.sumOf { it.size - 1 }
        return DuplicateWatchPreview(groupCount = groups.size, duplicateRowCount = extraRows)
    }

    suspend fun mergeDuplicateWatchItems(): DuplicateWatchMergeSummary = database.withTransaction {
        val items = watchItemDao.getAllSnapshot()
        val groups = WatchDeduplicator.findDuplicateGroups(items)
        var rowsRemoved = 0
        for (group in groups) {
            val plan = WatchDeduplicator.mergeGroup(group)
            watchItemDao.update(plan.merged)
            plan.idsToDelete.forEach { id ->
                watchItemDao.deleteById(id)
                rowsRemoved++
            }
        }
        DuplicateWatchMergeSummary(
            groupsMerged = groups.size,
            rowsRemoved = rowsRemoved,
        )
    }

    suspend fun searchWatchMedia(
        apiKey: String,
        mediaType: MediaType,
        query: String,
        year: Int? = null,
    ): Result<List<WatchSearchResult>> =
        if (mediaType == MediaType.MOVIE) {
            tmdbClient.searchMovies(apiKey, query, year)
        } else {
            tmdbClient.searchTv(apiKey, query, year)
        }

    suspend fun searchWatchMulti(apiKey: String, query: String): Result<List<WatchSearchResult>> =
        tmdbClient.searchMulti(apiKey, query)

    suspend fun findByImdbId(apiKey: String, imdbId: String): Result<WatchSearchResult?> =
        tmdbClient.findByImdbId(apiKey, imdbId)

    suspend fun syncLetterboxdRss(
        username: String,
        tmdbApiKey: String,
        omdbApiKey: String,
    ): Result<LetterboxdRssSyncSummary> = runCatching {
        val entries = letterboxdRssClient.fetchFeed(username).getOrThrow()
        val existingMovies = watchItemDao.getSnapshotByType(MediaType.MOVIE).toMutableList()
        var imported = 0
        var updated = 0
        var unchanged = 0

        for (entry in entries) {
            val existing = existingMovies.firstOrNull { !it.letterboxdGuid.isNullOrBlank() && it.letterboxdGuid == entry.guid }
                ?: entry.tmdbMovieId?.let { tid -> existingMovies.firstOrNull { it.tmdbId == tid } }
                ?: existingMovies.firstOrNull {
                    watchKey(MediaType.MOVIE, it.title, it.releaseYear) ==
                        watchKey(MediaType.MOVIE, entry.title, entry.releaseYear)
                }

            if (existing != null) {
                // Preserve existing local notes/reviews when RSS entry has none.
                val mergedNotes = entry.review?.takeIf { it.isNotBlank() } ?: existing.notes
                val merged = existing.copy(
                    shelf = WatchShelf.WATCHED,
                    tmdbId = existing.tmdbId ?: entry.tmdbMovieId,
                    letterboxdGuid = entry.guid,
                    personalRating = entry.rating ?: existing.personalRating,
                    watchedAtEpochMs = entry.watchedDateEpochMs ?: existing.watchedAtEpochMs,
                    notes = mergedNotes,
                )
                if (merged != existing) {
                    watchItemDao.update(merged)
                    val idx = existingMovies.indexOfFirst { it.id == existing.id }
                    if (idx >= 0) existingMovies[idx] = merged
                    updated++
                } else {
                    unchanged++
                }
            } else {
                val entity = if (entry.tmdbMovieId != null && tmdbApiKey.isNotBlank()) {
                    buildEnrichedWatchItem(
                        tmdbId = entry.tmdbMovieId,
                        mediaType = MediaType.MOVIE,
                        fallbackTitle = entry.title,
                        fallbackYear = entry.releaseYear,
                        fallbackPoster = null,
                        tmdbApiKey = tmdbApiKey,
                        omdbApiKey = omdbApiKey,
                        shelf = WatchShelf.WATCHED,
                        onGoogleTv = false,
                        personalRating = entry.rating,
                        notes = entry.review,
                        watchedAtEpochMs = entry.watchedDateEpochMs,
                    ).copy(letterboxdGuid = entry.guid)
                } else {
                    WatchItemEntity(
                        mediaType = MediaType.MOVIE,
                        tmdbId = entry.tmdbMovieId,
                        title = entry.title,
                        releaseYear = entry.releaseYear,
                        shelf = WatchShelf.WATCHED,
                        personalRating = entry.rating,
                        letterboxdGuid = entry.guid,
                        notes = entry.review,
                        watchedAtEpochMs = entry.watchedDateEpochMs ?: System.currentTimeMillis(),
                    )
                }
                val newId = watchItemDao.insert(entity)
                existingMovies.add(entity.copy(id = newId))
                imported++
            }
        }

        LetterboxdRssSyncSummary(
            entriesParsed = entries.size,
            importedCount = imported,
            updatedCount = updated,
            unchangedCount = unchanged,
        )
    }

    suspend fun addWatchItemFromTmdb(
        result: WatchSearchResult,
        tmdbApiKey: String,
        omdbApiKey: String,
        shelf: WatchShelf = WatchShelf.WATCHLIST,
        onGoogleTv: Boolean = false,
        personalRating: Double? = null,
        notes: String? = null,
        watchedAtEpochMs: Long? = null,
    ): Result<WatchItemEntity> = addWatchItemFromTmdbWithStatus(
        result = result,
        tmdbApiKey = tmdbApiKey,
        omdbApiKey = omdbApiKey,
        shelf = shelf,
        onGoogleTv = onGoogleTv,
        personalRating = personalRating,
        notes = notes,
        watchedAtEpochMs = watchedAtEpochMs,
    ).map { it.first }

    /**
     * Inserts a TMDB-resolved item if not already present (by `tmdbId` or normalized title+year).
     * Returns `(entity, isNewlyInserted)`.
     */
    suspend fun addWatchItemFromTmdbWithStatus(
        result: WatchSearchResult,
        tmdbApiKey: String,
        omdbApiKey: String,
        shelf: WatchShelf = WatchShelf.WATCHLIST,
        onGoogleTv: Boolean = false,
        personalRating: Double? = null,
        notes: String? = null,
        watchedAtEpochMs: Long? = null,
    ): Result<Pair<WatchItemEntity, Boolean>> = runCatching {
        val existingById = watchItemDao.findByTmdbId(result.tmdbId, result.mediaType)
        if (existingById != null) return@runCatching existingById to false

        val existingByTitle = watchItemDao.getSnapshotByType(result.mediaType).firstOrNull {
            watchKey(it.mediaType, it.title, it.releaseYear) ==
                watchKey(result.mediaType, result.title, result.releaseYear)
        }
        if (existingByTitle != null) return@runCatching existingByTitle to false

        val enriched = buildEnrichedWatchItem(
            tmdbId = result.tmdbId,
            mediaType = result.mediaType,
            fallbackTitle = result.title,
            fallbackYear = result.releaseYear,
            fallbackPoster = result.posterUrl,
            tmdbApiKey = tmdbApiKey,
            omdbApiKey = omdbApiKey,
            shelf = shelf,
            onGoogleTv = onGoogleTv,
            personalRating = personalRating,
            notes = notes,
            watchedAtEpochMs = watchedAtEpochMs,
        )
        val id = watchItemDao.insert(enriched)
        enriched.copy(id = id) to true
    }

    suspend fun refreshMissingWatchMetadata(
        mediaType: MediaType?,
        tmdbApiKey: String,
        omdbApiKey: String,
        onProgress: (current: Int, total: Int) -> Unit = { _, _ -> },
    ): Result<BatchRefreshSummary> = runCatching {
        require(tmdbApiKey.isNotBlank()) { "Add your TMDB API key in Settings first." }
        val all = if (mediaType != null) {
            watchItemDao.getSnapshotByType(mediaType)
        } else {
            watchItemDao.getAllSnapshot()
        }
        val candidates = all.filter { item ->
            item.tmdbId == null ||
                item.posterUrl.isNullOrBlank() ||
                item.streamingProvidersJson.isNullOrBlank() ||
                (item.metadataUpdatedAtEpochMs == null && item.overview.isNullOrBlank()) ||
                (item.mediaType == MediaType.TV && item.seasonEpisodeCountsJson.isNullOrBlank()) ||
                (omdbApiKey.isNotBlank() && OmdbClient.shouldRefreshOmdb(item))
        }

        var updated = 0
        var failed = 0
        candidates.forEachIndexed { idx, item ->
            onProgress(idx + 1, candidates.size)
            val targetItem = if (item.tmdbId == null) {
                val results = searchWatchMedia(tmdbApiKey, item.mediaType, item.title, item.releaseYear)
                    .getOrNull().orEmpty()
                val match = results.firstOrNull {
                    item.releaseYear == null || it.releaseYear == item.releaseYear
                } ?: results.firstOrNull()
                if (match != null) {
                    val linked = item.copy(tmdbId = match.tmdbId, posterUrl = item.posterUrl ?: match.posterUrl)
                    watchItemDao.update(linked)
                    linked
                } else {
                    null
                }
            } else {
                item
            }

            if (targetItem != null) {
                refreshWatchMetadata(
                    item = targetItem,
                    tmdbApiKey = tmdbApiKey,
                    omdbApiKey = omdbApiKey,
                    forceOmdb = false,
                ).fold(
                    onSuccess = { updated++ },
                    onFailure = { failed++ },
                )
            }
            if (idx < candidates.lastIndex) delay(150L)
        }

        BatchRefreshSummary(
            checked = candidates.size,
            updated = updated,
            failed = failed,
        )
    }

    suspend fun refreshWatchMetadata(
        item: WatchItemEntity,
        tmdbApiKey: String,
        omdbApiKey: String,
        forceOmdb: Boolean = false,
    ): Result<WatchItemEntity> = runCatching {
        val tmdbId = item.tmdbId ?: error("No TMDB ID linked to this title.")
        require(tmdbApiKey.isNotBlank()) { "Add your TMDB API key in Settings first." }

        val detail = if (item.mediaType == MediaType.MOVIE) {
            tmdbClient.getMovieDetails(tmdbApiKey, tmdbId).getOrThrow()
        } else {
            tmdbClient.getTvDetails(tmdbApiKey, tmdbId).getOrThrow()
        }

        val now = System.currentTimeMillis()
        val updatedBase = item.copy(
            imdbId = detail.imdbId ?: item.imdbId,
            title = detail.title.ifBlank { item.title },
            releaseYear = detail.releaseYear ?: item.releaseYear,
            posterUrl = detail.posterUrl ?: item.posterUrl,
            runtimeMinutes = detail.runtimeMinutes ?: item.runtimeMinutes,
            seasonCount = detail.seasonCount ?: item.seasonCount,
            showStatus = detail.showStatus ?: item.showStatus,
            streamingProvidersJson = encodeProviders(detail.streamingProviders),
            inTheaters = detail.inTheaters,
            nextReleaseDate = detail.nextReleaseDate ?: item.nextReleaseDate,
            metadataUpdatedAtEpochMs = now,
            overview = detail.overview ?: item.overview,
            genresJson = encodeStringList(detail.genres) ?: item.genresJson,
            directorOrCreator = detail.directorOrCreator ?: item.directorOrCreator,
            trailerUrl = detail.trailerUrl ?: item.trailerUrl,
            seasonEpisodeCountsJson = encodeIntMap(detail.seasonEpisodeCounts) ?: item.seasonEpisodeCountsJson,
        )

        val shouldFetchOmdb = omdbApiKey.isNotBlank() &&
            (forceOmdb || OmdbClient.shouldRefreshOmdb(updatedBase, now))

        val finalItem = if (shouldFetchOmdb && !updatedBase.imdbId.isNullOrBlank()) {
            val ratings = omdbClient.fetchRatings(omdbApiKey, updatedBase.imdbId).getOrNull()
            if (ratings != null) {
                updatedBase.copy(
                    rtScore = ratings.rtScore ?: updatedBase.rtScore,
                    imdbScore = ratings.imdbScore ?: updatedBase.imdbScore,
                    metacriticScore = ratings.metacriticScore ?: updatedBase.metacriticScore,
                )
            } else {
                updatedBase
            }
        } else {
            updatedBase
        }

        watchItemDao.update(finalItem)
        finalItem
    }

    suspend fun importWatchItems(items: List<WatchItemEntity>, sourceName: String): ImportSummary {
        val existing = watchItemDao.getAllSnapshot()
        val existingTmdbKeys = existing.mapNotNull { it.tmdbId?.let { id -> "${it.mediaType.name}:$id" } }.toMutableSet()
        val existingTitleKeys = existing.map { watchKey(it.mediaType, it.title, it.releaseYear) }.toMutableSet()

        val toInsert = mutableListOf<WatchItemEntity>()
        var duplicates = 0

        for (item in items) {
            val tmdbKey = item.tmdbId?.let { "${item.mediaType.name}:$it" }
            val titleKey = watchKey(item.mediaType, item.title, item.releaseYear)
            if ((tmdbKey != null && tmdbKey in existingTmdbKeys) || titleKey in existingTitleKeys) {
                duplicates++
                continue
            }
            if (tmdbKey != null) existingTmdbKeys.add(tmdbKey)
            existingTitleKeys.add(titleKey)
            toInsert.add(item)
        }

        if (toInsert.isNotEmpty()) {
            watchItemDao.insertAll(toInsert)
        }

        return ImportSummary(
            sourceName = sourceName,
            totalParsed = items.size,
            importedCount = toInsert.size,
            duplicateCount = duplicates,
        )
    }

    /**
     * Strictly scoped to [MediaType.MOVIE]. Matches films to TMDB by Name + Year when a TMDB API
     * key is configured, skips duplicates, and works offline when no API key is present.
     */
    suspend fun importLetterboxd(
        films: List<ParsedLetterboxdFilm>,
        tmdbApiKey: String,
        omdbApiKey: String,
        onProgress: (current: Int, total: Int) -> Unit = { _, _ -> },
    ): ImportSummary {
        val existingMovies = watchItemDao.getSnapshotByType(MediaType.MOVIE)
        val existingTmdbIds = existingMovies.mapNotNull { it.tmdbId }.toMutableSet()
        val existingTitleKeys = existingMovies.map { watchKey(MediaType.MOVIE, it.title, it.releaseYear) }.toMutableSet()

        val hasTmdbKey = tmdbApiKey.isNotBlank()
        var imported = 0
        var duplicates = 0
        var unmatched = 0
        var failed = 0

        films.forEachIndexed { index, film ->
            onProgress(index + 1, films.size)
            val preKey = watchKey(MediaType.MOVIE, film.title, film.year)
            if (preKey in existingTitleKeys) {
                duplicates++
                return@forEachIndexed
            }

            try {
                val match = if (hasTmdbKey) {
                    val results = tmdbClient.searchMovies(tmdbApiKey, film.title, film.year).getOrNull().orEmpty()
                    results.firstOrNull {
                        film.year == null || it.releaseYear == film.year
                    } ?: results.firstOrNull()
                } else {
                    null
                }

                if (hasTmdbKey && match == null) {
                    unmatched++
                }

                if (match != null && match.tmdbId in existingTmdbIds) {
                    duplicates++
                    return@forEachIndexed
                }

                val entity = if (match != null) {
                    buildEnrichedWatchItem(
                        tmdbId = match.tmdbId,
                        mediaType = MediaType.MOVIE,
                        fallbackTitle = match.title,
                        fallbackYear = match.releaseYear ?: film.year,
                        fallbackPoster = match.posterUrl,
                        tmdbApiKey = tmdbApiKey,
                        omdbApiKey = omdbApiKey,
                        shelf = film.shelf,
                        onGoogleTv = false,
                        personalRating = film.rating,
                        notes = film.review,
                        watchedAtEpochMs = film.watchedDateEpochMs,
                    )
                } else {
                    WatchItemEntity(
                        mediaType = MediaType.MOVIE,
                        title = film.title,
                        releaseYear = film.year,
                        shelf = film.shelf,
                        personalRating = film.rating,
                        notes = film.review,
                        watchedAtEpochMs = film.watchedDateEpochMs,
                    )
                }

                watchItemDao.insert(entity)
                entity.tmdbId?.let { existingTmdbIds.add(it) }
                existingTitleKeys.add(watchKey(MediaType.MOVIE, entity.title, entity.releaseYear))
                existingTitleKeys.add(preKey)
                imported++
            } catch (_: Exception) {
                failed++
            }
        }

        return ImportSummary(
            sourceName = "Letterboxd",
            totalParsed = films.size,
            importedCount = imported,
            duplicateCount = duplicates,
            unmatchedCount = unmatched,
            failedCount = failed,
        )
    }

    suspend fun exportLetterboxdCsvToUri(context: Context, uri: Uri): Result<Int> =
        withContext(Dispatchers.IO) {
            runCatching {
                val movies = watchItemDao.getSnapshotByType(MediaType.MOVIE)
                val watchedCount = movies.count { it.shelf == WatchShelf.WATCHED }
                val csv = LetterboxdImportParser.exportMoviesToLetterboxdCsv(movies)
                context.contentResolver.openOutputStream(uri)?.use { out ->
                    out.write(csv.toByteArray(Charsets.UTF_8))
                    out.flush()
                } ?: error("Unable to open CSV destination for writing.")
                watchedCount
            }
        }

    private suspend fun buildEnrichedWatchItem(
        tmdbId: Int,
        mediaType: MediaType,
        fallbackTitle: String,
        fallbackYear: Int?,
        fallbackPoster: String?,
        tmdbApiKey: String,
        omdbApiKey: String,
        shelf: WatchShelf,
        onGoogleTv: Boolean,
        personalRating: Double?,
        notes: String?,
        watchedAtEpochMs: Long?,
    ): WatchItemEntity {
        val now = System.currentTimeMillis()
        val detail = if (tmdbApiKey.isNotBlank()) {
            runCatching {
                if (mediaType == MediaType.MOVIE) {
                    tmdbClient.getMovieDetails(tmdbApiKey, tmdbId).getOrThrow()
                } else {
                    tmdbClient.getTvDetails(tmdbApiKey, tmdbId).getOrThrow()
                }
            }.getOrNull()
        } else {
            null
        }

        val imdbId = detail?.imdbId
        val ratings = if (omdbApiKey.isNotBlank() && !imdbId.isNullOrBlank()) {
            omdbClient.fetchRatings(omdbApiKey, imdbId).getOrNull()
        } else {
            null
        }

        return WatchItemEntity(
            mediaType = mediaType,
            tmdbId = tmdbId,
            imdbId = imdbId,
            title = detail?.title?.ifBlank { fallbackTitle } ?: fallbackTitle,
            releaseYear = detail?.releaseYear ?: fallbackYear,
            posterUrl = detail?.posterUrl ?: fallbackPoster,
            runtimeMinutes = detail?.runtimeMinutes,
            seasonCount = detail?.seasonCount,
            currentSeason = if (mediaType == MediaType.TV && shelf == WatchShelf.WATCHING) 1 else null,
            currentEpisode = if (mediaType == MediaType.TV && shelf == WatchShelf.WATCHING) 1 else null,
            showStatus = detail?.showStatus,
            shelf = shelf,
            personalRating = personalRating,
            rtScore = ratings?.rtScore,
            imdbScore = ratings?.imdbScore,
            metacriticScore = ratings?.metacriticScore,
            streamingProvidersJson = detail?.streamingProviders?.let { encodeProviders(it) },
            inTheaters = detail?.inTheaters ?: false,
            onGoogleTv = onGoogleTv,
            notes = notes,
            addedAtEpochMs = now,
            watchedAtEpochMs = if (shelf == WatchShelf.WATCHED) (watchedAtEpochMs ?: now) else watchedAtEpochMs,
            metadataUpdatedAtEpochMs = if (detail != null) now else null,
            overview = detail?.overview,
            genresJson = detail?.genres?.let { encodeStringList(it) },
            directorOrCreator = detail?.directorOrCreator,
            trailerUrl = detail?.trailerUrl,
            seasonEpisodeCountsJson = detail?.seasonEpisodeCounts?.let { encodeIntMap(it) },
        )
    }

    // --- Followed Authors ---

    fun observeFollowedAuthors(): Flow<List<FollowedAuthorEntity>> = followedAuthorDao.observeAll()

    suspend fun getFollowedAuthorsSnapshot(): List<FollowedAuthorEntity> = followedAuthorDao.getAllSnapshot()

    suspend fun addFollowedAuthor(name: String): Long {
        val clean = name.trim()
        if (clean.isEmpty()) return -1L
        return followedAuthorDao.insert(FollowedAuthorEntity(name = clean))
    }

    suspend fun deleteFollowedAuthor(author: FollowedAuthorEntity) = followedAuthorDao.delete(author)

    suspend fun checkFollowedAuthorRelease(
        author: FollowedAuthorEntity,
        hardcoverToken: String,
    ): Result<HardcoverReleaseInfo?> = runCatching {
        val latest = hardcoverClient.fetchAuthorLatestRelease(hardcoverToken, author.name).getOrThrow()
        if (latest != null) {
            followedAuthorDao.insert(
                author.copy(
                    latestKnownBookTitle = latest.title,
                    latestKnownReleaseDate = latest.releaseDate,
                    lastCheckedAtEpochMs = System.currentTimeMillis(),
                ),
            )
        }
        latest
    }

    // --- Radar Alerts ---

    fun observeActiveRadarAlerts(): Flow<List<RadarAlertEntity>> = radarAlertDao.observeActive()

    fun observeActiveRadarAlertCount(): Flow<Int> = radarAlertDao.observeActiveCount()

    fun observeAllRadarAlerts(): Flow<List<RadarAlertEntity>> = radarAlertDao.observeAllIncludingDismissed()

    suspend fun getUnnotifiedRadarAlerts(): List<RadarAlertEntity> = radarAlertDao.getUnnotifiedActive()

    suspend fun insertRadarAlert(alert: RadarAlertEntity): Long = radarAlertDao.insertIgnore(alert)

    suspend fun markRadarAlertsNotified(ids: List<Long>) {
        if (ids.isNotEmpty()) radarAlertDao.markNotified(ids)
    }

    suspend fun dismissRadarAlert(id: Long) = radarAlertDao.dismiss(id)

    suspend fun clearRadarAlerts() = radarAlertDao.clearAll()

    // --- Backups ---

    suspend fun buildBackupPayload(
        exportedAtUtc: String,
        preferences: BackupPreferences? = null,
    ): IndexBackupPayload = IndexBackupPayload(
        schemaVersion = 2,
        app = "Index",
        exportedAtUtc = exportedAtUtc,
        books = bookDao.getAllSnapshot().map { it.toBackupBook() },
        watchItems = watchItemDao.getAllSnapshot().map { it.toBackupWatchItem() },
        followedAuthors = followedAuthorDao.getAllSnapshot().map { it.toBackupAuthor() },
        preferences = preferences,
    )

    suspend fun restoreFromBackup(payload: IndexBackupPayload): RestoreSummary {
        var skipped = 0

        val parsedBooks = payload.books.mapNotNull {
            it.toEntityOrNull() ?: run {
                skipped++
                null
            }
        }
        val bookSummary = importBooks(parsedBooks, "Backup Books")

        val parsedWatch = payload.watchItems.mapNotNull {
            it.toEntityOrNull() ?: run {
                skipped++
                null
            }
        }
        val watchSummary = importWatchItems(parsedWatch, "Backup Watch")

        val existingAuthors = followedAuthorDao.getAllSnapshot().map { it.name.lowercase().trim() }.toMutableSet()
        var restoredAuthors = 0
        val authorsToInsert = mutableListOf<FollowedAuthorEntity>()
        for (backupAuthor in payload.followedAuthors) {
            val entity = backupAuthor.toEntityOrNull()
            if (entity == null) {
                skipped++
                continue
            }
            val key = entity.name.lowercase().trim()
            if (key in existingAuthors) {
                skipped++
                continue
            }
            existingAuthors.add(key)
            authorsToInsert.add(entity)
            restoredAuthors++
        }
        if (authorsToInsert.isNotEmpty()) {
            followedAuthorDao.insertAll(authorsToInsert)
        }

        return RestoreSummary(
            restoredBooks = bookSummary.importedCount,
            restoredWatchItems = watchSummary.importedCount,
            restoredAuthors = restoredAuthors,
            skippedCount = skipped + bookSummary.duplicateCount + watchSummary.duplicateCount,
        )
    }

    companion object {
        fun googleTvSearchUrl(title: String, releaseYear: Int?): String {
            val query = if (releaseYear != null) "$title $releaseYear" else title
            val encoded = URLEncoder.encode(query.trim(), Charsets.UTF_8.name())
            return "https://www.google.com/search?q=$encoded"
        }

        fun encodeProviders(providers: List<StreamingProvider>): String =
            HttpClientFactory.json.encodeToString(providers)

        fun decodeProviders(rawJson: String?): List<StreamingProvider> {
            if (rawJson.isNullOrBlank()) return emptyList()
            return runCatching {
                HttpClientFactory.json.decodeFromString<List<StreamingProvider>>(rawJson)
            }.getOrDefault(emptyList())
        }

        fun encodeLibraryAvailability(availability: LibraryAvailability): String =
            HttpClientFactory.json.encodeToString(availability)

        fun decodeLibraryAvailability(rawJson: String?): LibraryAvailability? {
            if (rawJson.isNullOrBlank()) return null
            return runCatching {
                HttpClientFactory.json.decodeFromString<LibraryAvailability>(rawJson)
            }.getOrNull()
        }

        fun encodeLibbyAvailabilityMap(map: Map<String, LibraryAvailability>): String =
            HttpClientFactory.json.encodeToString(map)

        fun decodeLibbyAvailabilityMap(rawJson: String?): Map<String, LibraryAvailability> {
            if (rawJson.isNullOrBlank()) return emptyMap()
            return runCatching {
                HttpClientFactory.json.decodeFromString<Map<String, LibraryAvailability>>(rawJson)
            }.getOrDefault(emptyMap())
        }

        /**
         * Returns the unified map of libraryKey -> LibraryAvailability, merging the new dynamic
         * map JSON with legacy PINES/Fulton JSON columns when migrating existing books.
         */
        fun resolveLibbyAvailabilityMap(
            book: BookEntity,
            libraries: List<ConfiguredLibbyLibrary> = emptyList(),
        ): Map<String, LibraryAvailability> {
            val result = decodeLibbyAvailabilityMap(book.libbyAvailabilityMapJson)
                .mapKeys { it.key.trim().lowercase(Locale.ROOT) }
                .toMutableMap()
            listOf(book.libbyPinesAvailabilityJson, book.libbyFultonAvailabilityJson).forEach { raw ->
                val legacy = decodeLibraryAvailability(raw) ?: return@forEach
                val key = legacy.libraryKey.trim().lowercase(Locale.ROOT)
                if (key.isNotEmpty() && key !in result) {
                    result[key] = legacy
                }
            }
            return result
        }

        fun encodeStringList(values: List<String>): String? {
            val clean = values.map { it.trim() }.filter { it.isNotEmpty() }.distinct()
            return if (clean.isEmpty()) null else HttpClientFactory.json.encodeToString(clean)
        }

        fun decodeStringList(rawJson: String?): List<String> {
            if (rawJson.isNullOrBlank()) return emptyList()
            return runCatching {
                HttpClientFactory.json.decodeFromString<List<String>>(rawJson)
            }.getOrDefault(emptyList())
        }

        fun encodeIntMap(map: Map<Int, Int>): String? {
            val clean = map.filterKeys { it > 0 }.filterValues { it > 0 }
            return if (clean.isEmpty()) null else HttpClientFactory.json.encodeToString(clean)
        }

        fun decodeIntMap(rawJson: String?): Map<Int, Int> {
            if (rawJson.isNullOrBlank()) return emptyMap()
            return runCatching {
                HttpClientFactory.json.decodeFromString<Map<Int, Int>>(rawJson)
            }.getOrDefault(emptyMap())
        }

        private fun bookKey(title: String, author: String): String =
            "${title.lowercase().trim()}|${author.lowercase().trim()}"

        private fun watchKey(type: MediaType, title: String, year: Int?): String =
            "${type.name}|${title.lowercase().trim()}|${year ?: ""}"
    }
}
