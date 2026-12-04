package org.opira.book.maintenance

import io.kotest.core.spec.style.BehaviorSpec
import io.kotest.matchers.nulls.shouldNotBeNull
import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldContain
import org.opira.book.domain.model.book.model.CoverSource
import org.opira.bookapi.maintenance.covers.CoverBackfillCommand
import org.opira.bookapi.maintenance.covers.DEFAULT_COVER_LIMIT
import org.opira.bookapi.maintenance.covers.parseCoverBackfillArgs

class CoverBackfillArgsTest : BehaviorSpec({

    Given("a source and nothing else") {
        Then("it is a dry run of that source, with the default limit, on books-db") {
            parseCoverBackfillArgs(arrayOf("--source=Gutenberg")).getOrNull() shouldBe
                CoverBackfillCommand.Copy("books-db", CoverSource.GUTENBERG, DEFAULT_COVER_LIMIT, apply = false, resumeRunId = null)
        }
    }

    Given("every option of a copy") {
        Then("each is read") {
            parseCoverBackfillArgs(arrayOf("--source=open-library", "--limit=50", "--database=other", "--apply")).getOrNull() shouldBe
                CoverBackfillCommand.Copy("other", CoverSource.OPEN_LIBRARY, 50, apply = true, resumeRunId = null)
            parseCoverBackfillArgs(arrayOf("--resume=run-1", "--apply")).getOrNull() shouldBe
                CoverBackfillCommand.Copy("books-db", null, DEFAULT_COVER_LIMIT, apply = true, resumeRunId = "run-1")
            parseCoverBackfillArgs(arrayOf("--undo=run-1")).getOrNull() shouldBe CoverBackfillCommand.Undo("books-db", "run-1")
        }
    }

    Given("a command line that cannot be read") {
        Then("it is an error that says why, never a wider run") {
            mapOf(
                arrayOf("--source=gutenberg", "--limt=5") to "Unknown option: --limt",
                arrayOf("--source") to "--source needs a value",
                arrayOf("--limit=5") to "Name the source to copy",
                arrayOf("--source=bookshop") to "Unknown --source: bookshop",
                arrayOf("--source=gutenberg", "--limit=0") to "--limit must be a positive number",
                arrayOf("--source=gutenberg", "--limit=many") to "--limit must be a positive number",
                arrayOf("--resume=run-1") to "--resume needs --apply",
                arrayOf("--resume=run-1", "--source=gutenberg", "--apply") to "leave --source out",
                arrayOf("--undo=run-1", "--source=gutenberg") to "--undo takes no other option",
                arrayOf("--undo=run-1", "--apply") to "--undo takes no other option",
            ).forEach { (args, reason) -> parseCoverBackfillArgs(args).leftOrNull().shouldNotBeNull() shouldContain reason }
        }
    }
})
