package org.opira.book.domain.usecase

import io.kotest.core.spec.style.BehaviorSpec
import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.collections.shouldContainExactly
import io.kotest.matchers.collections.shouldContainExactlyInAnyOrder
import io.kotest.matchers.shouldBe
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.opira.book.application.ports.outbound.book.ArchivedCoverFinder
import org.opira.book.application.ports.outbound.book.CoverArchiver
import org.opira.book.application.usecase.collection.archiveCovers
import org.opira.book.application.usecase.collection.coverCopiesOf
import org.opira.book.domain.model.book.model.CoverSource
import org.opira.book.domain.model.book.model.coverSourceOf
import org.opira.book.domain.model.book.scraped.BookInfo
import org.opira.book.domain.model.book.scraped.BookInfo.ApiBookInfo
import org.opira.book.domain.model.book.scraped.BookInfo.ScrapedBookInfo

private const val GUTENBERG_LINK = "https://www.gutenberg.org/cache/epub/1342/pg1342.cover.medium.jpg"
private const val OPEN_LIBRARY_LINK = "https://covers.openlibrary.org/b/id/8231856-L.jpg"
private const val GOOGLE_LINK = "http://books.google.com/books/content?id=abc&printsec=frontcover&img=1"

private fun storedPath(hashCharacter: Char) = "/storage/v1/object/public/images/books-cover/${"$hashCharacter".repeat(64)}.jpg"

private val GUTENBERG_COPY = storedPath('a')
private val OPEN_LIBRARY_COPY = storedPath('b')

/** No cover was copied before. */
private val NO_COPIES = ArchivedCoverFinder { emptyMap() }

/**
 * An archiver that remembers every link it is asked for and answers its copy in [copies], or null when absent; and a
 * finder that remembers what it is asked and answers the [known] copies.
 */
private class RecordingArchiver(
    private val copies: Map<String, String> = mapOf(GUTENBERG_LINK to GUTENBERG_COPY, OPEN_LIBRARY_LINK to OPEN_LIBRARY_COPY),
    private val known: Map<String, String> = emptyMap(),
) {
    private val lock = Mutex()
    val requested = mutableListOf<String>()
    val lookedUp = mutableListOf<Set<String>>()
    val finder = ArchivedCoverFinder { links ->
        lookedUp += links
        known
    }

    // Covers are copied several at a time, so the list is only touched under the lock.
    val archiver = CoverArchiver { link ->
        lock.withLock { requested += link }
        copies[link]
    }
}

class ArchiveCoversTest : BehaviorSpec({

    Given("a scraped and an API book whose sources are switched on") {
        val recording = RecordingArchiver()
        val books = listOf(
            ScrapedBookInfo(id = "s", cover = GUTENBERG_LINK),
            ApiBookInfo(id = "a", cover = OPEN_LIBRARY_LINK),
        )

        When("their covers are archived") {
            val archived = archiveCovers(
                archiveCover = recording.archiver,
                findCopies = NO_COPIES,
                books = books,
                copiedSources = setOf(CoverSource.GUTENBERG, CoverSource.OPEN_LIBRARY),
            )

            Then("each gets the stored path as its cover and keeps the source's link as its original cover") {
                archived.map(BookInfo::cover) shouldContainExactly listOf(GUTENBERG_COPY, OPEN_LIBRARY_COPY)
                archived.map(BookInfo::originalCover) shouldContainExactly listOf(GUTENBERG_LINK, OPEN_LIBRARY_LINK)
            }
            Then("the books keep their kind and their order") {
                archived.map { it::class } shouldContainExactly listOf(ScrapedBookInfo::class, ApiBookInfo::class)
                archived.map(BookInfo::id) shouldContainExactly listOf("s", "a")
            }
        }
    }

    Given("a book whose cover cannot be copied") {
        val recording = RecordingArchiver(copies = emptyMap())
        val book = ScrapedBookInfo(id = "s", cover = GUTENBERG_LINK)

        When("its cover is archived") {
            val archived = archiveCovers(
                archiveCover = recording.archiver,
                findCopies = NO_COPIES,
                books = listOf(book),
                copiedSources = setOf(CoverSource.GUTENBERG),
            )

            Then("it was asked for, and the book is unchanged: it keeps the source's link and has no original cover") {
                recording.requested shouldContainExactly listOf(GUTENBERG_LINK)
                archived shouldContainExactly listOf(book)
            }
        }
    }

    Given("books whose sources are not switched on") {
        val recording = RecordingArchiver()
        val books = listOf(
            ScrapedBookInfo(id = "g", cover = GUTENBERG_LINK),
            ApiBookInfo(id = "o", cover = OPEN_LIBRARY_LINK),
            ApiBookInfo(id = "b", cover = GOOGLE_LINK),
        )

        When("no source is switched on, as by default") {
            val archived = archiveCovers(
                archiveCover = recording.archiver,
                findCopies = recording.finder,
                books = books,
                copiedSources = emptySet(),
            )

            Then("no request is sent, no copy is looked up, and the books are unchanged") {
                recording.requested.shouldBeEmpty()
                recording.lookedUp.shouldBeEmpty()
                archived shouldContainExactly books
            }
        }

        When("only another source is switched on") {
            val archived = archiveCovers(
                archiveCover = recording.archiver,
                findCopies = NO_COPIES,
                books = books,
                copiedSources = setOf(CoverSource.BOOKS_TO_SCRAPE),
            )

            Then("no request is sent to theirs and the books are unchanged") {
                recording.requested.shouldBeEmpty()
                archived shouldContainExactly books
            }
        }
    }

    Given("books whose cover is not a link to a known source") {
        val recording = RecordingArchiver()
        val books = listOf(
            ScrapedBookInfo(id = "unknown host", cover = "https://images-eu.bookshop.org/cover.jpg"),
            ScrapedBookInfo(id = "already stored", cover = GUTENBERG_COPY),
            ScrapedBookInfo(id = "data", cover = "data:image/png;base64,iVBORw0KGgo="),
            ScrapedBookInfo(id = "blank", cover = "  "),
            ScrapedBookInfo(id = "none", cover = null),
        )

        When("their covers are archived with every source switched on") {
            val archived = archiveCovers(
                archiveCover = recording.archiver,
                findCopies = NO_COPIES,
                books = books,
                copiedSources = CoverSource.entries.toSet(),
            )

            Then("no request is sent and the books are unchanged") {
                recording.requested.shouldBeEmpty()
                archived shouldContainExactly books
            }
        }
    }

    Given("cover links and the source each belongs to") {
        val expected = mapOf(
            GUTENBERG_LINK to CoverSource.GUTENBERG,
            "https://gutenberg.org/cover.jpg" to CoverSource.GUTENBERG,
            "HTTPS://WWW.GUTENBERG.ORG:443/cover.jpg" to CoverSource.GUTENBERG,
            OPEN_LIBRARY_LINK to CoverSource.OPEN_LIBRARY,
            GOOGLE_LINK to CoverSource.GOOGLE_BOOKS,
            "https://books.google.com?id=abc" to CoverSource.GOOGLE_BOOKS,
            "https://books.toscrape.com/media/cache/2c/da/cover.jpg" to CoverSource.BOOKS_TO_SCRAPE,
            "https://evilgutenberg.org/cover.jpg" to null,
            "https://www.gutenberg.org.evil.example/cover.jpg" to null,
            "https://openlibrary.org/b/id/1-L.jpg" to null,
            "https://books.google.com@evil.example/cover.jpg" to null,
            "https://evil.example@books.google.com/cover.jpg" to null,
            "https://books.google.com:443@evil.example/cover.jpg" to null,
            "ftp://www.gutenberg.org/cover.jpg" to null,
            "www.gutenberg.org/cover.jpg" to null,
            "https://evil.example/?u=https://www.gutenberg.org/" to null,
        )

        When("each link's source is read") {
            val sources = expected.keys.associateWith(::coverSourceOf)

            Then("only the source's own host and its subdomains belong to it") {
                sources shouldBe expected
            }
        }
    }

    Given("a cover that was copied before") {
        When("its book is collected again") {
            val recording = RecordingArchiver(known = mapOf(GUTENBERG_LINK to GUTENBERG_COPY))
            val archived = archiveCovers(
                archiveCover = recording.archiver,
                findCopies = recording.finder,
                books = listOf(ScrapedBookInfo(id = "g", cover = GUTENBERG_LINK)),
                copiedSources = setOf(CoverSource.GUTENBERG),
            )

            Then("the copy is reused and no request is sent to the source") {
                recording.requested.shouldBeEmpty()
                archived.map { it.cover to it.originalCover } shouldContainExactly listOf(GUTENBERG_COPY to GUTENBERG_LINK)
            }
        }

        When("what is found for it is not the path of a stored cover") {
            val recording = RecordingArchiver(known = mapOf(GUTENBERG_LINK to "https://evil.example/cover.jpg"))
            val archived = archiveCovers(
                archiveCover = recording.archiver,
                findCopies = recording.finder,
                books = listOf(ScrapedBookInfo(id = "g", cover = GUTENBERG_LINK)),
                copiedSources = setOf(CoverSource.GUTENBERG),
            )

            Then("it is not used: the cover is copied") {
                recording.requested shouldContainExactly listOf(GUTENBERG_LINK)
                archived.map(BookInfo::cover) shouldContainExactly listOf(GUTENBERG_COPY)
            }
        }
    }

    Given("books of a switched-on source and of another one") {
        When("their covers are archived") {
            val recording = RecordingArchiver()
            archiveCovers(
                archiveCover = recording.archiver,
                findCopies = recording.finder,
                books = listOf(ScrapedBookInfo(id = "g", cover = GUTENBERG_LINK), ApiBookInfo(id = "o", cover = OPEN_LIBRARY_LINK)),
                copiedSources = setOf(CoverSource.GUTENBERG),
            )

            Then("copies are looked up once, for the switched-on source's link only") {
                recording.lookedUp shouldContainExactly listOf(setOf(GUTENBERG_LINK))
            }
        }
    }

    Given("two books with the same cover") {
        When("their covers are archived") {
            val recording = RecordingArchiver()
            val archived = archiveCovers(
                archiveCover = recording.archiver,
                findCopies = recording.finder,
                books = listOf(ScrapedBookInfo(id = "1", cover = GUTENBERG_LINK), ApiBookInfo(id = "2", cover = GUTENBERG_LINK)),
                copiedSources = setOf(CoverSource.GUTENBERG),
            )

            Then("the cover is downloaded once, and both books get the copy") {
                recording.requested shouldContainExactly listOf(GUTENBERG_LINK)
                archived.map(BookInfo::cover) shouldContainExactly listOf(GUTENBERG_COPY, GUTENBERG_COPY)
            }
        }
    }

    Given("links of which one was copied before, one copies and one fails") {
        val missing = "https://www.gutenberg.org/cache/epub/2/pg2.cover.medium.jpg"
        When("their copies are asked for, as the backfill does") {
            val recording = RecordingArchiver(known = mapOf(OPEN_LIBRARY_LINK to OPEN_LIBRARY_COPY))
            val copies = coverCopiesOf(
                archiveCover = recording.archiver,
                findCopies = recording.finder,
                links = setOf(GUTENBERG_LINK, OPEN_LIBRARY_LINK, missing),
            )

            Then("the copy made before is reused without a request, the new one is told apart, the failed one is left out") {
                copies.reused shouldBe mapOf(OPEN_LIBRARY_LINK to OPEN_LIBRARY_COPY)
                copies.copied shouldBe mapOf(GUTENBERG_LINK to GUTENBERG_COPY)
                recording.requested shouldContainExactlyInAnyOrder listOf(GUTENBERG_LINK, missing)
            }
        }

        When("no link is given") {
            val recording = RecordingArchiver()
            val copies = coverCopiesOf(archiveCover = recording.archiver, findCopies = recording.finder, links = emptySet())

            Then("nothing is looked up or requested") {
                copies.paths shouldBe emptyMap()
                recording.lookedUp.shouldBeEmpty()
                recording.requested.shouldBeEmpty()
            }
        }
    }
})
