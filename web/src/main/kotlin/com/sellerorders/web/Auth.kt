package com.sellerorders.web

import io.ktor.http.Parameters
import io.ktor.server.application.ApplicationCall
import io.ktor.server.request.path
import io.ktor.server.request.receiveParameters
import io.ktor.server.response.respondRedirect
import io.ktor.server.sessions.clear
import io.ktor.server.sessions.get
import io.ktor.server.sessions.sessions
import io.ktor.server.sessions.set
import java.security.MessageDigest

/** Angemeldeter Benutzer mit seiner Sitzung. */
class Ctx(val user: User, val session: WebSession, val flash: String?, val flashError: Boolean) {
    val csrf get() = session.csrf
}

fun ApplicationCall.flash(message: String, error: Boolean = false) {
    val s = sessions.get<WebSession>() ?: return
    sessions.set(s.copy(flash = message.take(500), flashError = error))
}

/**
 * Liefert den angemeldeten Benutzer oder leitet zur Anmeldung um (dann null).
 * Prüft, ob das Konto noch aktiv ist und das Passwort seit der Anmeldung nicht geändert wurde.
 */
suspend fun ApplicationCall.ctx(service: AppService, admin: Boolean = false): Ctx? {
    val s = sessions.get<WebSession>()
    val now = System.currentTimeMillis()
    val user = s?.let { service.users.byId(it.userId) }
    if (s == null || user == null || !user.active || user.sessionVersion != s.version || now - s.lastSeenEpochMs > SESSION_IDLE_MS) {
        sessions.clear<WebSession>()
        respondRedirect("/anmelden")
        return null
    }
    if (user.mustChangePassword && request.path() != "/konto") {
        respondRedirect("/konto")
        return null
    }
    if (admin && !user.isAdmin) {
        flash("Diese Seite ist nur für Administratoren.", true)
        respondRedirect("/")
        return null
    }
    // Flash-Nachricht nur einmal anzeigen; „zuletzt aktiv“ höchstens minütlich erneuern.
    if (s.flash != null || now - s.lastSeenEpochMs > 60_000) {
        sessions.set(s.copy(flash = null, flashError = false, lastSeenEpochMs = now))
    }
    return Ctx(user, s, s.flash, s.flashError)
}

/** Liest ein Formular und prüft das CSRF-Token. Bei Fehler: Umleitung und null. */
suspend fun ApplicationCall.form(ctx: Ctx, back: String): Parameters? {
    val params = receiveParameters()
    val token = params["_csrf"].orEmpty()
    if (!MessageDigest.isEqual(token.toByteArray(), ctx.csrf.toByteArray())) {
        flash("Sicherheitsprüfung fehlgeschlagen – bitte die Seite neu laden und erneut versuchen.", true)
        respondRedirect(back)
        return null
    }
    return params
}
