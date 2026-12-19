package io.harnesscontrol.app.voice

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** (E2E n2, C): the provider dialog accepted http://127.0.0.1 but Android's network config let only `localhost` through in clear text, so the request never left the app and the error was a misleading one. */
class ProviderCleartextTest {
    private val config = File("src/main/res/xml/network_security_config.xml").let { if (it.exists()) it else File("app/" + it.path) }.readText()
    private val domains = Regex("""<domain[^>]*>([^<]+)</domain>""").findAll(config).map { it.groupValues[1].trim() }.toSet()

    @Test fun everyAddressTheDialogTakesOverPlainHttpIsOneAndroidLetsThrough() {
        for (u in listOf("http://localhost:8080/v1", "http://127.0.0.1:8080/v1", "http://192.168.1.5/v1", "http://example.org/v1")) {
            if (checkBaseUrl(u) == UrlCheck.OK) assertTrue("$u is accepted but not in network_security_config ($domains)", java.net.URI(u).host.removeSurrounding("[", "]") in domains)
        }
    }
    @Test fun otherHostsStayRefusedOverPlainHttp() { assertEquals(UrlCheck.NOT_HTTPS, checkBaseUrl("http://192.168.1.5/v1")); assertEquals(UrlCheck.NOT_HTTPS, checkBaseUrl("http://example.org/v1")) }
}
