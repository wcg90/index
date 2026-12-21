package com.index.app

import com.index.app.data.remote.HardcoverClient
import com.index.app.domain.model.BookShelf
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class HardcoverClientParserTest {

    @Test
    fun parsesUserBooksWithNullFieldsAndArrayMe() {
        val body = """
            {
              "data": {
                "me": [
                  {
                    "user_books": [
                      {
                        "id": 101,
                        "book_id": 55,
                        "status_id": 3,
                        "rating": null,
                        "book": {
                          "title": "Hyperion",
                          "slug": "hyperion",
                          "pages": null,
                          "release_year": 1989,
                          "image": null,
                          "contributions": [{ "author": null }]
                        }
                      },
                      {
                        "id": 102,
                        "book_id": 77,
                        "status_id": 2,
                        "rating": 4.5,
                        "book": {
                          "title": "Dune",
                          "slug": "dune",
                          "pages": 688,
                          "release_year": 1965,
                          "image": { "url": "https://assets.hardcover.app/dune.jpg" },
                          "contributions": [{ "author": { "name": "Frank Herbert" } }]
                        }
                      }
                    ]
                  }
                ]
              }
            }
        """.trimIndent()

        val books = HardcoverClient.parseUserBooksResponse(body)
        assertEquals(2, books.size)

        assertEquals("Hyperion", books[0].title)
        assertEquals(BookShelf.FINISHED, books[0].toShelf())
        assertNull(books[0].rating)
        assertNull(books[0].coverUrl)
        assertNull(books[0].pages)
        assertEquals("", books[0].author)

        assertEquals("Dune", books[1].title)
        assertEquals(BookShelf.READING, books[1].toShelf())
        assertEquals(4.5, books[1].rating ?: 0.0, 0.001)
        assertEquals("Frank Herbert", books[1].author)
    }

    @Test
    fun parsesUserBooksWhenMeIsObject() {
        val body = """
            {
              "data": {
                "me": {
                  "user_books": [
                    {
                      "id": 201,
                      "book_id": 88,
                      "status_id": 1,
                      "rating": null,
                      "book": {
                        "title": "Piranesi",
                        "slug": "piranesi",
                        "pages": 272,
                        "release_year": 2020,
                        "image": null,
                        "contributions": [{ "author": { "name": "Susanna Clarke" } }]
                      }
                    }
                  ]
                }
              }
            }
        """.trimIndent()

        val books = HardcoverClient.parseUserBooksResponse(body)
        assertEquals(1, books.size)
        assertEquals("Piranesi", books[0].title)
        assertEquals("Susanna Clarke", books[0].author)
        assertEquals(BookShelf.BACKLOG, books[0].toShelf())
    }

    @Test
    fun parsesSearchResponseWithNullImageAndSeries() {
        val body = """
            {
              "data": {
                "search": {
                  "results": {
                    "hits": [
                      {
                        "document": {
                          "id": "99",
                          "slug": "exhalation",
                          "title": "Exhalation",
                          "author_names": ["Ted Chiang"],
                          "isbns": ["9781101947883"],
                          "image": null,
                          "featured_series": null,
                          "pages": 368,
                          "release_year": 2019,
                          "rating": 4.4
                        }
                      }
                    ]
                  }
                }
              }
            }
        """.trimIndent()

        val results = HardcoverClient.parseSearchResponse(body)
        assertEquals(1, results.size)
        assertEquals("Exhalation", results[0].title)
        assertEquals("Ted Chiang", results[0].author)
        assertEquals("9781101947883", results[0].isbn13)
        assertNull(results[0].coverUrl)
        assertNull(results[0].seriesName)
        assertEquals("Hardcover", results[0].communityRatingSource)
    }
}
