package com.index.app.domain.model

import kotlinx.serialization.Serializable

@Serializable
data class OverDriveFormatAvailability(
    val overdriveId: String,
    val isAvailable: Boolean = false,
    val availableCopies: Int = 0,
    val ownedCopies: Int = 0,
    val holdsCount: Int = 0,
    val estimatedWaitDays: Int? = null,
)

@Serializable
data class LibraryAvailability(
    val libraryKey: String,
    val ebook: OverDriveFormatAvailability? = null,
    val audiobook: OverDriveFormatAvailability? = null,
    val checkedAtEpochMs: Long = 0L,
)

enum class RadarAlertType(val displayName: String) {
    LIBBY_AVAILABLE("Libby Available"),
    STREAMING_DROP("Streaming Now"),
    UPCOMING_RELEASE("Upcoming Release"),
    LETTERBOXD_SYNCED("Letterboxd Synced"),
}

@Serializable
data class ConfiguredLibbyLibrary(
    val key: String,
    val displayName: String,
) {
    companion object {
        val DEFAULT_LIBRARIES: List<ConfiguredLibbyLibrary> = listOf(
            ConfiguredLibbyLibrary(key = "gadd", displayName = "PINES (GADD)"),
            ConfiguredLibbyLibrary(key = "afpls", displayName = "Fulton County"),
        )
    }
}

enum class RadarFrequency(val displayName: String, val intervalHours: Long) {
    DAILY("Daily", 24L),
    WEEKLY("Weekly", 168L),
}

object RadarAlertTargetKind {
    const val BOOK = "BOOK"
    const val MOVIE = "MOVIE"
    const val TV = "TV"
}
