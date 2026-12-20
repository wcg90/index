package com.index.app.data.local

import androidx.room.TypeConverter
import com.index.app.domain.model.BookFormat
import com.index.app.domain.model.BookShelf
import com.index.app.domain.model.MediaType
import com.index.app.domain.model.RadarAlertType
import com.index.app.domain.model.WatchShelf

class IndexTypeConverters {
    @TypeConverter
    fun fromBookShelf(value: BookShelf): String = value.name

    @TypeConverter
    fun toBookShelf(value: String): BookShelf =
        runCatching { BookShelf.valueOf(value) }.getOrDefault(BookShelf.BACKLOG)

    @TypeConverter
    fun fromBookFormat(value: BookFormat): String = value.name

    @TypeConverter
    fun toBookFormat(value: String): BookFormat =
        runCatching { BookFormat.valueOf(value) }.getOrDefault(BookFormat.KINDLE)

    @TypeConverter
    fun fromMediaType(value: MediaType): String = value.name

    @TypeConverter
    fun toMediaType(value: String): MediaType =
        runCatching { MediaType.valueOf(value) }.getOrDefault(MediaType.MOVIE)

    @TypeConverter
    fun fromWatchShelf(value: WatchShelf): String = value.name

    @TypeConverter
    fun toWatchShelf(value: String): WatchShelf =
        runCatching { WatchShelf.valueOf(value) }.getOrDefault(WatchShelf.WATCHLIST)

    @TypeConverter
    fun fromRadarAlertType(value: RadarAlertType): String = value.name

    @TypeConverter
    fun toRadarAlertType(value: String): RadarAlertType =
        runCatching { RadarAlertType.valueOf(value) }.getOrDefault(RadarAlertType.UPCOMING_RELEASE)
}
