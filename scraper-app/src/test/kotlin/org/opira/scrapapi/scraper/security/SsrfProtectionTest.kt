package org.opira.scrapapi.scraper.security

import io.kotest.core.spec.style.BehaviorSpec
import io.kotest.matchers.shouldBe
import org.opira.common.security.isSafePublicUrl

class SsrfProtectionTest : BehaviorSpec({
    Given("an SSRF protection URL validator") {
        When("validating non-http/https schemes") {
            Then("it should reject file, javascript, ftp and gopher schemes") {
                isSafePublicUrl("file:///etc/passwd") shouldBe false
                isSafePublicUrl("javascript:alert(1)") shouldBe false
                isSafePublicUrl("ftp://example.com/file.txt") shouldBe false
                isSafePublicUrl("gopher://127.0.0.1:6379/_") shouldBe false
                isSafePublicUrl("data:text/html;base64,PHNjcmlwdD4=") shouldBe false
                isSafePublicUrl("not-a-url") shouldBe false
                isSafePublicUrl("") shouldBe false
            }
        }

        When("validating localhost and loopback targets") {
            Then("it should reject localhost, 127.0.0.1, and ::1") {
                isSafePublicUrl("http://localhost") shouldBe false
                isSafePublicUrl("http://localhost:8080/api") shouldBe false
                isSafePublicUrl("http://127.0.0.1") shouldBe false
                isSafePublicUrl("http://127.0.0.1:8080") shouldBe false
                isSafePublicUrl("http://127.0.1.1") shouldBe false
                isSafePublicUrl("http://[::1]") shouldBe false
                isSafePublicUrl("http://[::ffff:127.0.0.1]") shouldBe false
            }
        }

        When("validating cloud metadata service endpoints") {
            Then("it should reject 169.254.169.254 and cloud metadata hostnames") {
                isSafePublicUrl("http://169.254.169.254/latest/meta-data/") shouldBe false
                isSafePublicUrl("http://metadata.google.internal/computeMetadata/v1/") shouldBe false
                isSafePublicUrl("http://metadata/computeMetadata/v1/") shouldBe false
                isSafePublicUrl("http://instance-data/latest/meta-data/") shouldBe false
                isSafePublicUrl("http://[::ffff:169.254.169.254]") shouldBe false
            }
        }

        When("validating RFC 1918 private networks") {
            Then("it should reject 10.0.0.0/8, 172.16.0.0/12, and 192.168.0.0/16") {
                isSafePublicUrl("http://10.0.0.1") shouldBe false
                isSafePublicUrl("http://10.255.255.255") shouldBe false
                isSafePublicUrl("http://172.16.0.1") shouldBe false
                isSafePublicUrl("http://172.31.255.255") shouldBe false
                isSafePublicUrl("http://192.168.0.1") shouldBe false
                isSafePublicUrl("http://192.168.1.100") shouldBe false
                isSafePublicUrl("http://[::ffff:192.168.1.1]") shouldBe false
            }
        }

        When("validating Carrier-Grade NAT and internal domain suffixes") {
            Then("it should reject 100.64.0.0/10 and internal suffixes") {
                isSafePublicUrl("http://100.64.0.1") shouldBe false
                isSafePublicUrl("http://100.127.255.255") shouldBe false
                isSafePublicUrl("http://service.local/api") shouldBe false
                isSafePublicUrl("http://cluster.internal/status") shouldBe false
            }
        }

        When("validating IPv6 Unique Local Addresses") {
            Then("it should reject fc00::/7 (ULA)") {
                isSafePublicUrl("http://[fc00::1]") shouldBe false
                isSafePublicUrl("http://[fd12:3456:789a::1]") shouldBe false
            }
        }

        When("validating public routable IP addresses") {
            Then("it should allow public IPs") {
                isSafePublicUrl("http://8.8.8.8") shouldBe true
                isSafePublicUrl("https://1.1.1.1/dns-query") shouldBe true
            }
        }
    }
})
