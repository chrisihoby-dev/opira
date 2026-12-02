package org.opira.scrapapi.scraper.adapters.inbound

import io.github.smiley4.ktoropenapi.openApi
import io.github.smiley4.ktoropenapi.route
import io.github.smiley4.ktorredoc.redoc
import io.github.smiley4.ktorswaggerui.swaggerUI
import io.ktor.http.ContentType
import io.ktor.http.HttpStatusCode
import io.ktor.server.application.Application
import io.ktor.server.plugins.di.dependencies
import io.ktor.server.response.respondText
import io.ktor.server.routing.get
import io.ktor.server.routing.route
import io.ktor.server.routing.routing
import org.opira.scrapapi.scraper.adapters.inbound.collection.handler.CollectionHandler
import org.opira.scrapapi.scraper.adapters.inbound.collection.router.collectionRoutes

private const val API_ENDPOINT_JSON = "/api.json"
private const val ASYNCAPI_ENDPOINT = "/asyncapi.yaml"

fun Application.configureScraperRouting() {
    val collectionHandler: CollectionHandler by dependencies
    routing {
        route(API_ENDPOINT_JSON) { openApi() }
        route("/swagger") { swaggerUI(API_ENDPOINT_JSON) }
        route("/redoc") { redoc(API_ENDPOINT_JSON) }


        // Serve AsyncAPI specification for WebSocket documentation
        get(ASYNCAPI_ENDPOINT) {
            val asyncApiSpec = this::class.java.classLoader.getResource("asyncapi.yaml")?.readText()
            if (asyncApiSpec != null) {
                call.respondText(asyncApiSpec, ContentType.Text.Plain, HttpStatusCode.OK)
            } else {
                call.respondText("AsyncAPI specification not found", ContentType.Text.Plain, HttpStatusCode.NotFound)
            }
        }

        // Serve AsyncAPI UI (similar to Swagger UI)
        get("/asyncapi") {
            val asyncApiUI = this::class.java.classLoader.getResource("asyncapi-ui.html")?.readText()
            if (asyncApiUI != null) {
                call.respondText(asyncApiUI, ContentType.Text.Html, HttpStatusCode.OK)
            } else {
                call.respondText("AsyncAPI UI not found", ContentType.Text.Html, HttpStatusCode.NotFound)
            }
        }

        // Serve WebSocket interactive tester
        get("/ws-tester") {
            val wsTester = this::class.java.classLoader.getResource("websocket-tester.html")?.readText()
            if (wsTester != null) {
                call.respondText(wsTester, ContentType.Text.Html, HttpStatusCode.OK)
            } else {
                call.respondText("WebSocket tester not found", ContentType.Text.Html, HttpStatusCode.NotFound)
            }
        }

        route({
            tags = listOf("Collection API")
            description = "Endpoints for collecting books"
        }) {
            collectionRoutes(collectionHandler)
        }
    }
}


