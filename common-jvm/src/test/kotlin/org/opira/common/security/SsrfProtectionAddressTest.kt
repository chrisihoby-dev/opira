package org.opira.common.security

import io.kotest.core.spec.style.BehaviorSpec
import io.kotest.matchers.shouldBe

// Only IP literals and names that are rejected before any lookup are used, so these cases never touch the network.
class SsrfProtectionAddressTest : BehaviorSpec({

    Given("IPv4 addresses inside private, loopback, link-local and carrier-grade ranges") {
        val blocked = listOf(
            "http://0.0.0.0/",
            "http://0.1.2.3/",
            "http://10.0.0.1/",
            "http://10.255.255.255/",
            "http://127.0.0.1/",
            "http://127.8.8.8:8080/admin",
            "http://169.254.169.254/latest/meta-data/",
            "http://172.16.0.1/",
            "http://172.31.255.254/",
            "http://192.168.0.1/",
            "http://192.168.255.255/",
            "http://100.64.0.1/",
            "http://100.127.255.254/",
        )

        When("each one is checked") {
            val verdicts = blocked.associateWith { isSafePublicUrl(it) }

            Then("every one is refused") {
                verdicts.filterValues { it } shouldBe emptyMap()
            }
        }
    }

    Given("public IPv4 addresses next to the blocked ranges") {
        val allowed = listOf(
            "http://8.8.8.8/",
            "https://1.1.1.1:8443/path?q=1",
            "http://172.15.255.255/",
            "http://172.32.0.1/",
            "http://100.63.255.255/",
            "http://100.128.0.1/",
            "http://192.167.1.1/",
            "http://11.0.0.1/",
        )

        When("each one is checked") {
            val verdicts = allowed.associateWith { isSafePublicUrl(it) }

            Then("every one is accepted, so the range edges are exact") {
                verdicts.filterValues { !it } shouldBe emptyMap()
            }
        }
    }

    Given("IPv6 addresses") {
        When("loopback, unique local, link-local and unspecified addresses are checked") {
            val verdicts = listOf("http://[::1]/", "http://[fc00::1]/", "http://[fd12:3456:789a::1]/", "http://[fe80::1]/", "http://[::]/")
                .associateWith { isSafePublicUrl(it) }

            Then("they are refused") {
                verdicts.filterValues { it } shouldBe emptyMap()
            }
        }

        When("a public global address is checked") {
            val accepted = isSafePublicUrl("http://[2606:4700:4700::1111]/")

            Then("it is accepted") {
                accepted shouldBe true
            }
        }

        When("IPv4-mapped addresses are checked") {
            val privateMapped = isSafePublicUrl("http://[::ffff:10.0.0.1]/")
            val metadataMapped = isSafePublicUrl("http://[::ffff:169.254.169.254]/")
            val publicMapped = isSafePublicUrl("http://[::ffff:8.8.8.8]/")

            Then("the mapped IPv4 decides: private and metadata are refused, public is accepted") {
                privateMapped shouldBe false
                metadataMapped shouldBe false
                publicMapped shouldBe true
            }
        }
    }

    Given("host names that are refused before any lookup") {
        val blockedNames = listOf(
            "http://localhost/",
            "http://LOCALHOST:3000/",
            "http://metadata.google.internal/computeMetadata/v1/",
            "http://metadata/",
            "http://instance-data/latest/",
            "http://printer.local/",
            "http://service.internal/",
            "http://1.0.0.127.in-addr.arpa/",
            "http://app.localhost/",
        )

        When("each one is checked") {
            val verdicts = blockedNames.associateWith { isSafePublicUrl(it) }

            Then("every one is refused") {
                verdicts.filterValues { it } shouldBe emptyMap()
            }
        }
    }

    Given("strings that are not a plain HTTP or HTTPS URL") {
        val notHttp = listOf(
            "ftp://8.8.8.8/file",
            "file:///etc/passwd",
            "gopher://8.8.8.8/",
            "javascript:alert(1)",
            "8.8.8.8",
            "//8.8.8.8/path",
            "http:///no-host",
            "http://[",
            "",
            "   ",
        )

        When("each one is checked") {
            val verdicts = notHttp.associateWith { isSafePublicUrl(it) }

            Then("every one is refused") {
                verdicts.filterValues { it } shouldBe emptyMap()
            }
        }
    }

    Given("a public URL written with unusual casing and padding") {
        When("it is checked") {
            val padded = isSafePublicUrl("   https://8.8.8.8/   ")
            val upperScheme = isSafePublicUrl("HTTP://8.8.8.8/")

            Then("surrounding whitespace is ignored and the scheme is case-insensitive") {
                padded shouldBe true
                upperScheme shouldBe true
            }
        }
    }
})
