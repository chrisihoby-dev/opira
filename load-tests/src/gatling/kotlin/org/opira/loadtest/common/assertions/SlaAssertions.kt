package org.opira.loadtest.common.assertions

import io.gatling.javaapi.core.CoreDsl.slo
import io.gatling.javaapi.core.Slo

object SlaAssertions {
    fun successRateGreaterThan(minSuccessPercentage: Double): Slo =
        slo.requests().successRatio().gt(minSuccessPercentage)

    fun percentileLessThan(percentile: Double, maxLatencyMs: Int): Slo =
        slo.requests().responseTime().percentile(percentile).lt(maxLatencyMs.toDouble())
}
