package com.sellerorders.web

import kotlinx.html.*

fun FORM.csrf(ctx: Ctx) = hiddenInput(name = "_csrf") { value = ctx.csrf }

/** Formular mit CSRF-Token und optionaler Sicherheitsabfrage. */
fun FlowContent.postForm(ctx: Ctx, action: String, confirm: String? = null, classes: String? = null, block: FORM.() -> Unit) =
    form(action = action, method = FormMethod.post, classes = classes) {
        if (confirm != null) attributes["data-confirm"] = confirm
        csrf(ctx)
        block()
    }

fun FlowContent.badge(text: String, kind: String) = span("badge $kind") { +text }

fun FlowContent.banner(text: String, kind: String = "info") = div("banner $kind") { +text }

fun FlowContent.field(label: String, value: String?) = div("field") {
    span("label") { +label }
    span("value") { +(value?.takeIf { it.isNotBlank() } ?: "–") }
}

fun HTML.page(ctx: Ctx?, title: String, active: String = "", v: View? = null, content: FlowContent.() -> Unit) {
    lang = "de"
    head {
        meta(charset = "utf-8")
        meta(name = "viewport", content = "width=device-width, initial-scale=1")
        meta(name = "robots", content = "noindex, nofollow")
        title("$title · Offene Bestellungen")
        link(rel = "stylesheet", href = "/static/app.css")
        link(rel = "icon", href = "/static/icon.svg", type = "image/svg+xml")
        script(src = "/static/app.js") { defer = true }
    }
    body {
        if (v?.refreshing == true) attributes["data-refreshing"] = "1"
        if (ctx != null) {
            header {
                a(href = "/", classes = "brand") { +"📦 Offene Bestellungen" }
                nav {
                    fun item(href: String, key: String, label: String) =
                        a(href = href, classes = if (active == key) "active" else null) { +label }
                    item("/", "orders", "Bestellungen")
                    item("/nachrichten", "messages", "Nachrichten" + (v?.unansweredCount?.takeIf { it > 0 }?.let { " ($it)" } ?: ""))
                    item("/artikel", "articles", "Artikel")
                    if (ctx.user.isAdmin) {
                        item("/einstellungen", "settings", "Einstellungen")
                        item("/benutzer", "users", "Benutzer")
                        item("/protokoll", "audit", "Protokoll")
                    }
                }
                div("me") {
                    a(href = "/konto", classes = if (active == "account") "active" else null) { +ctx.user.name }
                    postForm(ctx, "/abmelden", classes = "inline") { button(classes = "link") { +"Abmelden" } }
                }
            }
        }
        main {
            ctx?.flash?.let { banner(it, if (ctx.flashError) "error" else "ok") }
            content()
        }
    }
}

fun HTML.loginPage(error: String?) = page(null, "Anmelden") {
    div("login") {
        h1 { +"📦 Offene Bestellungen" }
        error?.let { banner(it, "error") }
        form(action = "/anmelden", method = FormMethod.post) {
            label { +"Benutzername"; textInput(name = "username") { required = true; autoFocus = true; attributes["autocomplete"] = "username" } }
            label { +"Passwort"; passwordInput(name = "password") { required = true; attributes["autocomplete"] = "current-password" } }
            button(type = ButtonType.submit, classes = "primary") { +"Anmelden" }
        }
    }
}
