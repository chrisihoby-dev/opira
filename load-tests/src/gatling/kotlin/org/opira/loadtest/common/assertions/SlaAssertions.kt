package org.opira.loadtest.common.assertions

import io.gatling.javaapi.core.Assertion
import io.gatling.javaapi.core.CoreDsl.global

object SlaAssertions {
    fun successRateGreaterThan(minSuccessPercentage: Double): Assertion =
        global().successfulRequests().percent().gt(minSuccessPercentage)

    fun percentileLessThan(percentile: Double, maxLatencyMs: Int): Assertion =
        global().responseTime().percentile(percentile).lt(maxLatencyMs)
}
