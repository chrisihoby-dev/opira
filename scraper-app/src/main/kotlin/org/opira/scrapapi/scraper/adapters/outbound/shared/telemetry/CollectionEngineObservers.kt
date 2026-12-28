package org.opira.scrapapi.scraper.adapters.outbound.shared.telemetry

import org.opira.book.application.ports.outbound.collection.observer.BatchScrapedObserver
import org.opira.book.application.ports.outbound.collection.observer.HarvestCompletedObserver
import org.opira.book.application.ports.outbound.collection.observer.SessionCompletedObserver
import org.opira.book.application.ports.outbound.collection.observer.SessionPausedObserver
import org.opira.book.application.ports.outbound.collection.observer.SessionStartedObserver

/** What the scraping engine reports. */
interface ScrapingEngineObserver :
    SessionStartedObserver,
    HarvestCompletedObserver,
    BatchScrapedObserver,
    SessionCompletedObserver,
    SessionPausedObserver

/** What the API engine reports. */
interface ApiIntegrationEngineObserver :
    SessionStartedObserver,
    BatchScrapedObserver,
    SessionCompletedObserver,
    SessionPausedObserver
