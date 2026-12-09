package com.sellerorders.web

import io.ktor.http.HttpStatusCode
import io.ktor.server.application.Application
import io.ktor.server.application.ApplicationCallPipeline
import io.ktor.server.application.install
import io.ktor.server.plugins.calllogging.CallLogging
import io.ktor.server.plugins.forwardedheaders.XForwardedHeaders
import io.ktor.server.plugins.ratelimit.RateLimit
import io.ktor.server.plugins.ratelimit.RateLimitName
import io.ktor.server.plugins.origin
import io.ktor.server.plugins.statuspages.StatusPages
import io.ktor.server.request.path
import io.ktor.server.response.respondText
import io.ktor.server.sessions.SessionTransportTransformerEncrypt
import io.ktor.server.sessions.Sessions
import io.ktor.server.sessions.cookie
import kotlinx.serialization.Serializable
import org.slf4j.LoggerFactory
import org.slf4j.event.Level
import kotlin.time.Duration.Companion.minutes

private val log = LoggerFactory.getLogger("Web")

val LOGIN_LIMIT = RateLimitName("login")

@Serializable
data class WebSession(
    val userId: String,
    val version: Int,
    val csrf: String,
    val createdAtEpochMs: Long,
    val lastSeenEpochMs: Long,
    val flash: String? = null,
    val flashError: Boolean = false,
)

/** Sitzungen enden nach 12 Stunden ohne Aktivität. */
const val SESSION_IDLE_MS = 12 * 3600_000L

fun Application.installPlugins(crypto: Crypto, config: WebConfig) {
    if (config.trustProxy) install(XForwardedHeaders)
    install(CallLogging) {
        level = Level.INFO
        filter { !it.request.path().startsWith("/static") }
    }
    install(Sessions) {
        cookie<WebSession>("ob_session") {
            cookie.path = "/"
            cookie.httpOnly = true
            cookie.secure = config.secureCookies
            cookie.extensions["SameSite"] = "Strict"
            transform(SessionTransportTransformerEncrypt(crypto.derive("session-enc", 16), crypto.derive("session-sign")))
        }
    }
    install(RateLimit) {
        register(LOGIN_LIMIT) {
            rateLimiter(limit = 10, refillPeriod = 5.minutes)
            requestKey { call -> call.request.origin.remoteAddress }
        }
    }
    install(StatusPages) {
        exception<Throwable> { call, cause ->
            log.error("Fehler bei ${call.request.path()}", cause)
            call.respondText("Interner Fehler. Details stehen im Server-Log.", status = HttpStatusCode.InternalServerError)
        }
        status(HttpStatusCode.TooManyRequests) { call, _ ->
            call.respondText("Zu viele Anmeldeversuche. Bitte ein paar Minuten warten.", status = HttpStatusCode.TooManyRequests)
        }
    }
    // Sicherheits-Header für alle Antworten
    intercept(ApplicationCallPipeline.Plugins) {
        val h = context.response.headers
        h.append("Content-Security-Policy",
            "default-src 'self'; img-src 'self' data:; style-src 'self'; script-src 'self'; form-action 'self'; frame-ancestors 'none'; base-uri 'none'")
        h.append("X-Content-Type-Options", "nosniff")
        h.append("X-Frame-Options", "DENY")
        h.append("Referrer-Policy", "same-origin")
        h.append("Cache-Control", "no-store")
        if (config.secureCookies) h.append("Strict-Transport-Security", "max-age=31536000")
    }
}
