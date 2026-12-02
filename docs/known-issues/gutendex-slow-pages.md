# Known Issue: Gutendex Answers Uncached Pages in About 100 Seconds

> **Status**: open (mitigated 2026-11-23: Gutendex timeout raised to 120 s)  
> **Area**: `scraper-app`, Gutenberg API collection (`ResilientGutendexApiBooksPageFetcher`, `ApiCollectionModule`)  
> **Severity**: a Gutenberg collection is slow and may need one or more resumes; no data is lost and nothing is recorded wrongly

## Symptom

A Gutenberg collection stores its first page (32 books) within seconds, then pauses with:

> 2 pages could not be fetched: Gutendex did not answer in time. Resume the session to retry them.

## Cause

Gutendex (`gutendex.com`) is a free, volunteer-run API. It answers queries it has cached at once (a popular search's first page) and the others in about 100 s. Measured on 2026-11-23 for `search=austen`, five requests in parallel:

| Request | Answer | Time |
| :--- | :--- | :--- |
| page 2, no filters | 200 | 103 s |
| page 2, `copyright=false&mime_type=application/epub` | 503 | 103 s |
| page 2, `copyright=false` | 503 | 103 s |
| page 2, `mime_type=application/epub` | none | over 120 s |
| page 3, both filters (past the last page) | 404 | 103 s |

So the filters are not the cause, and answers near 100 s are either a result or a 503. The adapter's 60 s timeout cut them all off.

Earlier the same day, every Gutendex search hung for over an hour, while its plain pages answered: the service's capacity varies.

Evening of 2026-11-23, later: none of five popular searches ("Pride and Prejudice", "Frankenstein", "Sherlock Holmes", "Alice in Wonderland", "Moby Dick") nor four queries without a search term answered within 30 to 40 s, and a fresh "Dickens" collection got HTTP 522 (Cloudflare: origin did not answer) then 503. Only the unfiltered default page, lookups by id and single books answered (under 0.25 s). So there was no cached query to use for a live run.

## Mitigation in place

- Request and socket timeouts raised to 120 s, past the ~100 s answers.
- A page that still fails (timeout, 503) is a fatal error: the session pauses with the reason, the page goes back to the queue, and a resume fetches it again. Books are never recorded from a failed page.
- `ApiFetchResult.Success.isLastPage` (set from Gutendex's `next == null`): the engine no longer queues pages past the last one, which Gutendex answers with a 404 only after about 100 s. The first batch of a session still asks for `concurrency` pages at once (3 by default), so a search with fewer pages than that still pays for the pages beyond its last, once.

## Possible fix (not decided)

Run a self-hosted Gutendex in the one-command stack. Gutendex is open source (Django and Postgres); it needs an import of the Project Gutenberg catalogue, which takes a while and would have to be scheduled or shipped as a seed. The adapter only needs `GUTENDEX_URL`.

## How to reproduce

Start a Gutenberg collection for a query whose later pages Gutendex has not cached, or time a page directly:

```bash
curl -s -o /dev/null -w "%{http_code} %{time_total}s\n" "https://gutendex.com/books/?search=austen&copyright=false&mime_type=application%2Fepub&page=2"
```
