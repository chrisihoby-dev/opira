package org.opira.scrapapi.scraper.adapters.outbound.bookstoscrape

/** CSS selectors of `books.toscrape.com`, a demo bookstore built for scraping practice. */
data class BooksToScrapeSelectorsConfig(
    // Catalogue: categories, book links and pagination
    val categoryLinksSelector: String = "div.side_categories ul li ul li a",
    val bookLinksSelector: String = "article.product_pod h3 a",
    val nextPageSelector: String = "ul.pager li.next a",

    // Book page
    val titleSelector: String = "div.product_main h1",
    val coverSelector: String = "#product_gallery img",
    val categorySelector: String = "ul.breadcrumb li:nth-child(3) a",
    val descriptionSelector: String = "div#product_description + p",
)
