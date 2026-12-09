package com.sellerorders.web

import io.ktor.client.request.forms.submitForm
import io.ktor.client.request.get
import io.ktor.client.statement.bodyAsText
import io.ktor.http.HttpStatusCode
import io.ktor.http.parameters
import io.ktor.server.testing.testApplication
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.file.Files

class WebTest {
    private fun tempDir() = Files.createTempDirectory("obweb").toFile()

    @Test
    fun cryptoRoundTripAndTamperDetection() {
        val c = Crypto(ByteArray(32) { it.toByte() })
        val enc = c.encrypt("Geheim äöü".toByteArray())
        assertEquals("Geheim äöü", c.decrypt(enc).decodeToString())
        enc[enc.size - 1] = (enc.last() + 1).toByte()
        assertTrue(runCatching { c.decrypt(enc) }.isFailure)
    }

    @Test
    fun passwordsHashAndVerify() {
        val h = Passwords.hash("einLangesPasswort")
        assertTrue(Passwords.verify("einLangesPasswort", h))
        assertFalse(Passwords.verify("falsch", h))
        assertNotNull(Passwords.problem("kurz"))
    }

    @Test
    fun loginLocksAfterFiveFailures() {
        val dir = tempDir()
        val users = UserStore(dir, Crypto.load(dir, null))
        users.create("lager", "", Role.STAFF, "RichtigesPasswort1", mustChange = false)
        repeat(5) { assertNull(users.login("lager", "falsch").user) }
        val locked = users.login("lager", "RichtigesPasswort1")
        assertNull(locked.user)
        assertTrue(locked.error!!.contains("gesperrt"))
    }

    @Test
    fun storedFilesAreEncrypted() {
        val dir = tempDir()
        val store = WebSettingsStore(dir, Crypto.load(dir, null))
        store.saveStored(StoredSettings(clientSecret = "sehr-geheim-123"))
        assertFalse(java.io.File(dir, "settings.bin").readText(Charsets.ISO_8859_1).contains("sehr-geheim"))
        assertEquals("sehr-geheim-123", store.stored().clientSecret)
    }

    @Test
    fun onlyLocalRedirects() {
        assertEquals("/artikel?q=a", sameOriginPath("/artikel?q=a"))
        assertEquals("/x", sameOriginPath("http://localhost:8080/x"))
        assertEquals("/x", sameOriginPath("//evil.example/x")) // nur der Pfad wird übernommen
        assertNull(sameOriginPath("javascript:alert(1)"))
    }

    @Test
    fun pagesRequireLoginAndCsrf() = testApplication {
        val dir = tempDir()
        val crypto = Crypto.load(dir, null)
        val service = AppService(dir, crypto)
        createInitialAdmin(service, "admin", "Startpasswort123")
        application { module(service, crypto, WebConfig(dir, 0, secureCookies = false, trustProxy = false)) }
        val client = createClient { followRedirects = false; install(io.ktor.client.plugins.cookies.HttpCookies) }

        val anon = client.get("/")
        assertEquals(HttpStatusCode.Found, anon.status)
        assertEquals("/anmelden", anon.headers["Location"])

        val bad = client.submitForm("/anmelden", parameters { append("username", "admin"); append("password", "nein") })
        assertEquals(HttpStatusCode.Unauthorized, bad.status)

        val ok = client.submitForm("/anmelden", parameters { append("username", "admin"); append("password", "Startpasswort123") })
        assertEquals("/konto", ok.headers["Location"]) // Startpasswort muss geändert werden
        assertEquals(HttpStatusCode.Found, client.get("/einstellungen").status)

        // Ohne CSRF-Token wird nichts geändert
        val noCsrf = client.submitForm("/konto", parameters { append("current", "Startpasswort123"); append("new", "NeuesPasswort1"); append("repeat", "NeuesPasswort1") })
        assertEquals(HttpStatusCode.Found, noCsrf.status)
        assertTrue(service.users.byName("admin")!!.mustChangePassword)

        val page = client.get("/konto").bodyAsText()
        val csrf = Regex("""name="_csrf" value="([^"]+)"""").find(page)!!.groupValues[1]
        val changed = client.submitForm("/konto", parameters {
            append("_csrf", csrf); append("current", "Startpasswort123"); append("new", "NeuesPasswort1"); append("repeat", "NeuesPasswort1")
        })
        assertEquals("/", changed.headers["Location"])
        assertFalse(service.users.byName("admin")!!.mustChangePassword)
        assertEquals(HttpStatusCode.OK, client.get("/einstellungen").status)
    }
}
