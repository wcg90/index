package com.index.app.domain.model

data class TvAdvanceResult(
    val nextSeason: Int,
    val nextEpisode: Int,
    val reachedSeriesFinale: Boolean,
)

data class TvProgressSummary(
    val watchedEpisodes: Int,
    val totalEpisodes: Int,
    val fraction: Float,
)

object TvProgressHelper {

    fun advanceEpisode(
        currentSeason: Int?,
        currentEpisode: Int?,
        seasonEpisodeCounts: Map<Int, Int>,
        seasonCount: Int? = null,
    ): TvAdvanceResult {
        val validSeasons = seasonEpisodeCounts.filterKeys { it > 0 }.filterValues { it > 0 }
        val maxKnownSeason = validSeasons.keys.maxOrNull()
        val effectiveMaxSeason = listOfNotNull(maxKnownSeason, seasonCount?.takeIf { it > 0 }).maxOrNull()

        if (currentSeason == null || currentEpisode == null) {
            val startSeason = 1
            val startEp = 1
            val epCountInFirst = validSeasons[startSeason]
            val reachedFinale = epCountInFirst != null &&
                startEp >= epCountInFirst &&
                (effectiveMaxSeason == null || startSeason >= effectiveMaxSeason)
            return TvAdvanceResult(
                nextSeason = startSeason,
                nextEpisode = startEp,
                reachedSeriesFinale = reachedFinale,
            )
        }

        val season = currentSeason.coerceAtLeast(1)
        val episode = currentEpisode.coerceAtLeast(0)
        val epCountInSeason = validSeasons[season]

        if (epCountInSeason != null) {
            if (episode < epCountInSeason) {
                val nextEp = episode + 1
                val noHigherSeason = validSeasons.keys.none { it > season } &&
                    (seasonCount == null || season >= seasonCount)
                return TvAdvanceResult(
                    nextSeason = season,
                    nextEpisode = nextEp,
                    reachedSeriesFinale = (nextEp == epCountInSeason && noHigherSeason),
                )
            } else {
                val nextKnownSeason = validSeasons.keys.sorted().firstOrNull { it > season }
                return when {
                    nextKnownSeason != null -> TvAdvanceResult(
                        nextSeason = nextKnownSeason,
                        nextEpisode = 1,
                        reachedSeriesFinale = false,
                    )
                    seasonCount != null && season < seasonCount -> TvAdvanceResult(
                        nextSeason = season + 1,
                        nextEpisode = 1,
                        reachedSeriesFinale = false,
                    )
                    else -> TvAdvanceResult(
                        nextSeason = season,
                        nextEpisode = epCountInSeason,
                        reachedSeriesFinale = true,
                    )
                }
            }
        }

        return TvAdvanceResult(
            nextSeason = season,
            nextEpisode = episode + 1,
            reachedSeriesFinale = false,
        )
    }

    fun calculateProgress(
        currentSeason: Int?,
        currentEpisode: Int?,
        seasonEpisodeCounts: Map<Int, Int>,
    ): TvProgressSummary? {
        val validSeasons = seasonEpisodeCounts.filterKeys { it > 0 }.filterValues { it > 0 }
        if (validSeasons.isEmpty()) return null
        val total = validSeasons.values.sum()
        if (total <= 0) return null

        val watched = if (currentSeason == null || currentEpisode == null) {
            0
        } else {
            val completedPrior = validSeasons
                .filterKeys { it < currentSeason }
                .values
                .sum()
            val inCurrentMax = validSeasons[currentSeason] ?: currentEpisode.coerceAtLeast(0)
            val inCurrent = currentEpisode.coerceIn(0, inCurrentMax)
            (completedPrior + inCurrent).coerceIn(0, total)
        }

        return TvProgressSummary(
            watchedEpisodes = watched,
            totalEpisodes = total,
            fraction = watched.toFloat() / total.toFloat(),
        )
    }
}
