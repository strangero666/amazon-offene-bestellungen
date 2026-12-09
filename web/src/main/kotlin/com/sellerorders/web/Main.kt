package com.sellerorders.web

import io.ktor.server.application.Application
import io.ktor.server.engine.embeddedServer
import io.ktor.server.netty.Netty
import org.slf4j.LoggerFactory
import java.io.File

private val log = LoggerFactory.getLogger("Main")

data class WebConfig(
    val dataDir: File,
    val port: Int,
    /** Cookies nur über HTTPS senden (bei Zugriff über https:// einschalten). */
    val secureCookies: Boolean,
    /** Hinter einem Reverse-Proxy (Caddy, Tailscale Serve …) die echte Client-IP aus X-Forwarded-For nehmen. */
    val trustProxy: Boolean,
)

fun main() {
    val env = System.getenv()
    val config = WebConfig(
        dataDir = File(env["DATA_DIR"] ?: "data"),
        port = env["PORT"]?.toIntOrNull() ?: 8080,
        secureCookies = env["COOKIE_SECURE"].toBoolean(),
        trustProxy = env["TRUST_PROXY"].toBoolean(),
    )
    config.dataDir.mkdirs()
    val crypto = Crypto.load(config.dataDir)
    val service = AppService(config.dataDir, crypto)
    createInitialAdmin(service, env["ADMIN_USER"], env["ADMIN_PASSWORD"])
    service.startScheduler()
    embeddedServer(Netty, port = config.port, host = "0.0.0.0") {
        module(service, crypto, config)
    }.start(wait = true)
}

/** Beim allerersten Start einen Administrator anlegen. */
fun createInitialAdmin(service: AppService, username: String?, password: String?) {
    if (service.users.all().isNotEmpty()) return
    val name = username?.takeIf { it.isNotBlank() } ?: "admin"
    val generated = password.isNullOrBlank()
    val pw = if (generated) Passwords.random(16) else password!!
    service.users.create(name, "Administrator", Role.ADMIN, pw, mustChange = true)
    service.audit.log("System", "Erster Administrator angelegt", name)
    val line = "=".repeat(70)
    log.warn(
        "\n$line\n  Erster Start: Administrator angelegt\n  Benutzername: $name\n" +
            (if (generated) "  Passwort:     $pw\n" else "  Passwort:     (aus ADMIN_PASSWORD)\n") +
            "  Bitte nach der ersten Anmeldung ändern.\n$line",
    )
}

fun Application.module(service: AppService, crypto: Crypto, config: WebConfig) {
    installPlugins(crypto, config)
    routes(service, config)
}
