package com.index.app

import com.index.app.data.remote.HttpClientFactory
import com.index.app.data.remote.TmdbClient
import com.index.app.domain.model.MediaType
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TmdbClientParserTest {

    private val client = TmdbClient()

    @Test
    fun parsesMovieDetailsWithOverviewGenresDirectorAndBestTrailer() {
        val raw = """
            {
              "title": "Dune: Part Two",
              "release_date": "2024-03-01",
              "poster_path": "/dune2.jpg",
              "runtime": 166,
              "imdb_id": "tt15239678",
              "status": "Released",
              "overview": "Paul Atreides unites with the Fremen.",
              "genres": [{"id": 878, "name": "Science Fiction"}, {"id": 12, "name": "Adventure"}],
              "credits": {
                "crew": [
                  {"name": "Greig Fraser", "job": "Director of Photography"},
                  {"name": "Denis Villeneuve", "job": "Director"}
                ]
              },
              "videos": {
                "results": [
                  {"site": "Vimeo", "type": "Trailer", "official": true, "key": "vimeo1"},
                  {"site": "YouTube", "type": "Teaser", "official": true, "key": "teaser1"},
                  {"site": "YouTube", "type": "Trailer", "official": false, "key": "fan_trailer"},
                  {"site": "YouTube", "type": "Trailer", "official": true, "key": "official_yt_trailer"}
                ]
              }
            }
        """.trimIndent()

        val obj = HttpClientFactory.json.parseToJsonElement(raw).jsonObject
        val detail = client.parseMovieDetails(obj, 693134)

        assertEquals(MediaType.MOVIE, detail.mediaType)
        assertEquals("Paul Atreides unites with the Fremen.", detail.overview)
        assertEquals(listOf("Science Fiction", "Adventure"), detail.genres)
        assertEquals("Denis Villeneuve", detail.directorOrCreator)
        assertEquals("https://www.youtube.com/watch?v=official_yt_trailer", detail.trailerUrl)
        assertEquals("tt15239678", detail.imdbId)
    }

    @Test
    fun parsesTvDetailsAndIgnoresSeasonZeroSpecials() {
        val raw = """
            {
              "name": "Severance",
              "first_air_date": "2022-02-18",
              "poster_path": "/sev.jpg",
              "episode_run_time": [50],
              "number_of_seasons": 2,
              "status": "Returning Series",
              "overview": "Mark leads a team of office workers whose memories have been surgically divided.",
              "genres": [{"id": 18, "name": "Drama"}, {"id": 9648, "name": "Mystery"}],
              "created_by": [{"name": "Dan Erickson"}],
              "seasons": [
                {"season_number": 0, "episode_count": 3},
                {"season_number": 1, "episode_count": 9},
                {"season_number": 2, "episode_count": 10}
              ],
              "videos": {
                "results": [
                  {"site": "YouTube", "type": "Teaser", "official": true, "key": "sev_teaser"}
                ]
              },
              "external_ids": {"imdb_id": "tt11280740"}
            }
        """.trimIndent()

        val obj = HttpClientFactory.json.parseToJsonElement(raw).jsonObject
        val detail = client.parseTvDetails(obj, 95396)

        assertEquals(MediaType.TV, detail.mediaType)
        assertEquals(listOf("Drama", "Mystery"), detail.genres)
        assertEquals("Dan Erickson", detail.directorOrCreator)
        assertEquals("https://www.youtube.com/watch?v=sev_teaser", detail.trailerUrl)
        assertEquals(mapOf(1 to 9, 2 to 10), detail.seasonEpisodeCounts)
        assertFalse(detail.seasonEpisodeCounts.containsKey(0))
        assertTrue(detail.overview?.startsWith("Mark leads") == true)
    }
}
