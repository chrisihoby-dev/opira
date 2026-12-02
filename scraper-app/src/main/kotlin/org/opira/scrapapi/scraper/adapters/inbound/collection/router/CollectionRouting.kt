package org.opira.scrapapi.scraper.adapters.inbound.collection.router

import io.github.smiley4.ktoropenapi.config.RouteConfig
import io.github.smiley4.ktoropenapi.resources.get
import io.github.smiley4.ktoropenapi.resources.post
import io.github.smiley4.ktoropenapi.route
import io.ktor.server.auth.authenticate
import io.ktor.server.routing.Route
import io.ktor.server.websocket.webSocket
import org.opira.common.ktor.plugins.withRoles
import org.opira.common.routes.CollectionRoute.Session.Pause
import org.opira.common.routes.CollectionRoute.Session.Resume
import org.opira.common.routes.CollectionRoute.Session.Start
import org.opira.common.routes.CollectionRoute.Session.Status
import org.opira.common.routes.CollectionRoute.Sessions
import org.opira.common.routes.CollectionRoute.UrlsToScrap
import org.opira.scrapapi.scraper.adapters.inbound.collection.handler.CollectionHandler
import org.opira.scrapapi.scraper.adapters.inbound.documentation.collectionSessionPauseDoc
import org.opira.scrapapi.scraper.adapters.inbound.documentation.collectionSessionProgressStreamDoc
import org.opira.scrapapi.scraper.adapters.inbound.documentation.collectionSessionResumeDoc
import org.opira.scrapapi.scraper.adapters.inbound.documentation.collectionSessionStartDoc
import org.opira.scrapapi.scraper.adapters.inbound.documentation.collectionSessionStatusDoc
import org.opira.scrapapi.scraper.adapters.inbound.documentation.collectionSessionsDoc
import org.opira.scrapapi.scraper.adapters.inbound.documentation.collectionUrlsToScrapDoc

fun Route.collectionRoutes(collectionHandler: CollectionHandler) {
    authenticate("auth-jwt") {
        withRoles("admin") {
            post<UrlsToScrap>(RouteConfig::collectionUrlsToScrapDoc, collectionHandler.handleUrlsToScrap())

            post<Start>(RouteConfig::collectionSessionStartDoc, collectionHandler.handleStartSession())
            post<Pause>(RouteConfig::collectionSessionPauseDoc, collectionHandler.handlePauseSession())
            post<Resume>(RouteConfig::collectionSessionResumeDoc, collectionHandler.handleResumeSession())
            get<Status>(RouteConfig::collectionSessionStatusDoc, collectionHandler.handleGetSessionStatus())
            get<Sessions>(RouteConfig::collectionSessionsDoc, collectionHandler.handleListSessions())

            route("/collection/session/{sessionId}/progress", RouteConfig::collectionSessionProgressStreamDoc) {
                webSocket(handler = collectionHandler.handleSessionProgressWebSocket())
            }
        }
    }
}
