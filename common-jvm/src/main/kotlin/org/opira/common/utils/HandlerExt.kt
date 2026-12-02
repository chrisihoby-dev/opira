package org.opira.common.utils

import io.ktor.server.routing.RoutingContext
import io.ktor.server.websocket.DefaultWebSocketServerSession

typealias KtorTypedRequestHandlerFn<T> = suspend RoutingContext.(T) -> Unit
typealias KtorWebSocketHandlerFn = suspend DefaultWebSocketServerSession.() -> Unit
