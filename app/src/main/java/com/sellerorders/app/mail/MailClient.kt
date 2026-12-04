package com.sellerorders.app.mail

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.Date
import java.util.Properties
import javax.mail.AuthenticationFailedException
import javax.mail.FetchProfile
import javax.mail.Folder
import javax.mail.Message
import javax.mail.MessagingException
import javax.mail.Session
import javax.mail.Transport
import javax.mail.internet.InternetAddress
import javax.mail.internet.MimeMessage
import javax.mail.search.ComparisonTerm
import javax.mail.search.ReceivedDateTerm

/**
 * Liest Amazon-Käufernachrichten per IMAP und beantwortet sie per SMTP.
 * Amazon leitet Käufernachrichten als E-Mail von einer anonymen Adresse
 * (…@marketplace.amazon.de) weiter. Antworten an diese Adresse landen beim Käufer,
 * wenn sie von einer im Seller Central genehmigten Absenderadresse kommen.
 */
class MailClient(
    private val config: MailConfig,
    /** Nur für Tests: unverschlüsselte Verbindungen erlauben. */
    private val useSsl: Boolean = true,
    private val now: () -> Long = { System.currentTimeMillis() },
) {
    suspend fun fetchBuyerMessages(): List<BuyerMessage> = withContext(Dispatchers.IO) {
        val props = Properties().apply {
            val proto = if (useSsl) "imaps" else "imap"
            put("mail.store.protocol", proto)
            put("mail.$proto.host", config.imapHost.trim())
            put("mail.$proto.port", config.imapPort.toString())
            put("mail.$proto.connectiontimeout", "20000")
            put("mail.$proto.timeout", "60000")
            if (useSsl) put("mail.imaps.ssl.checkserveridentity", "true")
        }
        val session = Session.getInstance(props)
        val store = session.getStore(if (useSsl) "imaps" else "imap")
        try {
            store.connect(config.imapHost.trim(), config.imapPort, config.username.trim(), config.password)
            val folder = store.getFolder(config.folder.ifBlank { "INBOX" })
            folder.open(Folder.READ_ONLY)
            try {
                val since = Date(now() - config.daysBack.coerceIn(1, 365) * 24L * 3600 * 1000)
                // Serverseitig nur nach Datum suchen, Absender dann lokal anhand der Kopfzeilen prüfen.
                // (Nicht alle Server unterstützen die Teilwortsuche im Absender zuverlässig.)
                val recent: Array<Message> = folder.search(ReceivedDateTerm(ComparisonTerm.GE, since))
                folder.fetch(recent, FetchProfile().apply { add(FetchProfile.Item.ENVELOPE) })
                recent.filter { MailParser.isAmazonBuyerMail(it.from, it.replyTo) }
                    .mapNotNull { msg -> runCatching { MailParser.parse(msg) }.getOrNull() }
                    .distinctBy { it.messageId }
                    .sortedByDescending { it.receivedEpochMs }
            } finally {
                folder.close(false)
            }
        } catch (e: AuthenticationFailedException) {
            throw MailException(
                "Anmeldung am Postfach fehlgeschlagen. Benutzername und Passwort prüfen " +
                    "(bei Gmail ein App-Passwort verwenden).", e,
            )
        } catch (e: MessagingException) {
            throw MailException("Postfach nicht erreichbar: ${e.message}", e)
        } finally {
            runCatching { store.close() }
        }
    }

    /** Sendet eine Antwort an die anonyme Amazon-Adresse des Käufers. */
    suspend fun sendReply(original: BuyerMessage, text: String): SentReply = withContext(Dispatchers.IO) {
        val ssl = useSsl && config.smtpPort == 465
        val starttls = useSsl && config.smtpPort != 465
        val props = Properties().apply {
            val proto = if (ssl) "smtps" else "smtp"
            put("mail.transport.protocol", proto)
            put("mail.$proto.host", config.smtpHost.trim())
            put("mail.$proto.port", config.smtpPort.toString())
            put("mail.$proto.auth", "true")
            put("mail.$proto.connectiontimeout", "20000")
            put("mail.$proto.timeout", "60000")
            if (starttls) {
                put("mail.smtp.starttls.enable", "true")
                put("mail.smtp.starttls.required", "true")
            }
            if (ssl) put("mail.smtps.ssl.checkserveridentity", "true")
        }
        val session = Session.getInstance(props)
        val message = MimeMessage(session).apply {
            setFrom(InternetAddress(config.effectiveFrom.trim()))
            setRecipient(Message.RecipientType.TO, InternetAddress(original.replyTo))
            val subj = original.subject.ifBlank { "Ihre Nachricht" + (original.orderId?.let { " zu Bestellung $it" } ?: "") }
            setSubject(if (subj.startsWith("Re:", ignoreCase = true) || subj.startsWith("AW:", ignoreCase = true)) subj else "Re: $subj", "UTF-8")
            if (original.messageId.startsWith("<")) {
                setHeader("In-Reply-To", original.messageId)
                setHeader("References", original.messageId)
            }
            setText(text, "UTF-8")
            sentDate = Date(now())
        }
        try {
            val transport = session.getTransport(if (ssl) "smtps" else "smtp")
            transport.connect(config.smtpHost.trim(), config.smtpPort, config.username.trim(), config.password)
            try {
                transport.sendMessage(message, message.allRecipients)
            } finally {
                transport.close()
            }
        } catch (e: AuthenticationFailedException) {
            throw MailException("Senden fehlgeschlagen: Anmeldung am Mailserver abgelehnt.", e)
        } catch (e: MessagingException) {
            throw MailException("Senden fehlgeschlagen: ${e.message}", e)
        }
        SentReply(original.messageId, text, now())
    }
}
