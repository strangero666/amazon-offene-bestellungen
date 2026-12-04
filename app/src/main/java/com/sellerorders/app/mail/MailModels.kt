package com.sellerorders.app.mail

import kotlinx.serialization.Serializable

/** Vorlagen für gängige Mail-Anbieter. */
enum class MailProvider(
    val label: String,
    val imapHost: String,
    val smtpHost: String,
    val smtpPort: Int,
    val hint: String,
) {
    GMAIL("Gmail / Googlemail", "imap.gmail.com", "smtp.gmail.com", 465,
        "Gmail braucht ein App-Passwort: myaccount.google.com → Sicherheit → Bestätigung in zwei Schritten → App-Passwörter."),
    GMX("GMX", "imap.gmx.net", "mail.gmx.net", 465,
        "Bei GMX im Web-Postfach unter Einstellungen → POP3/IMAP Abruf den IMAP-Zugriff erlauben."),
    WEBDE("WEB.DE", "imap.web.de", "smtp.web.de", 465,
        "Bei WEB.DE im Web-Postfach unter Einstellungen → POP3/IMAP Abruf den IMAP-Zugriff erlauben."),
    TONLINE("T-Online", "secureimap.t-online.de", "securesmtp.t-online.de", 465,
        "T-Online braucht ein eigenes E-Mail-Passwort (im Kundencenter unter E-Mail-Einstellungen)."),
    IONOS("IONOS (1&1)", "imap.ionos.de", "smtp.ionos.de", 465, ""),
    STRATO("STRATO", "imap.strato.de", "smtp.strato.de", 465, ""),
    OTHER("Anderer Anbieter", "", "", 465, "IMAP- und SMTP-Server stehen in der Hilfe deines Anbieters.");
}

data class MailConfig(
    val enabled: Boolean = false,
    val imapHost: String = "",
    val imapPort: Int = 993,
    val smtpHost: String = "",
    /** 465 = SSL, 587 = STARTTLS. */
    val smtpPort: Int = 465,
    val username: String = "",
    val password: String = "",
    /** Absenderadresse; muss im Seller Central als genehmigter Absender eingetragen sein. */
    val fromAddress: String = "",
    val folder: String = "INBOX",
    val daysBack: Int = 30,
) {
    val isComplete: Boolean
        get() = enabled && imapHost.isNotBlank() && smtpHost.isNotBlank() &&
            username.isNotBlank() && password.isNotBlank()

    val effectiveFrom: String get() = fromAddress.ifBlank { username }
}

@Serializable
data class BuyerMessage(
    /** RFC-822 Message-ID der eingegangenen E-Mail. */
    val messageId: String,
    /** Anonymisierte Amazon-Adresse des Käufers (…@marketplace.amazon.de). */
    val replyTo: String,
    val buyerName: String? = null,
    val subject: String,
    val receivedEpochMs: Long,
    /** Aus der E-Mail herausgelöster Nachrichtentext des Käufers. */
    val text: String,
    /** Vollständiger Text der E-Mail. */
    val fullText: String,
    val orderId: String? = null,
)

@Serializable
data class SentReply(
    val inReplyTo: String,
    val text: String,
    val sentEpochMs: Long,
)

class MailException(message: String, cause: Throwable? = null) : Exception(message, cause)
