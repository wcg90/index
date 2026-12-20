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
