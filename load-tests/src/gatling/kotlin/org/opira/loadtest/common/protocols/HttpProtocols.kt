package org.opira.loadtest.common.protocols

import io.gatling.javaapi.http.HttpDsl.http
import io.gatling.javaapi.http.HttpProtocolBuilder
import org.opira.loadtest.common.config.LoadTestConfig

import org.opira.common.utils.accessToken
import org.opira.common.utils.expiredAccessToken

private const val JSON_CONTENT_TYPE = "application/json"
private const val HEADER_LOAD_TEST = "X-Load-Test"
private const val HEADER_LOAD_TEST_VALUE = "true"
private const val BEARER_PREFIX = "Bearer "
private const val PROP_ADMIN_TOKEN = "adminToken"

object HttpProtocols {
    fun defaultHttpProtocol(url: String = LoadTestConfig.baseUrl): HttpProtocolBuilder =
        http
            .baseUrl(url)
            .acceptHeader(JSON_CONTENT_TYPE)
            .contentTypeHeader(JSON_CONTENT_TYPE)
            .header(HEADER_LOAD_TEST, HEADER_LOAD_TEST_VALUE)

    fun authenticatedAdminHttpProtocol(
        url: String = LoadTestConfig.baseUrl,
        token: String = System.getProperty(PROP_ADMIN_TOKEN) ?: accessToken.orEmpty()
    ): HttpProtocolBuilder =
        defaultHttpProtocol(url)
            .authorizationHeader("$BEARER_PREFIX$token")

    fun expiredAdminHttpProtocol(
        url: String = LoadTestConfig.baseUrl,
        token: String = expiredAccessToken.orEmpty()
    ): HttpProtocolBuilder =
        defaultHttpProtocol(url)
            .authorizationHeader("$BEARER_PREFIX$token")
}
