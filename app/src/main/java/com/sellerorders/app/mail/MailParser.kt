package com.sellerorders.app.mail

import javax.mail.Address
import javax.mail.Message
import javax.mail.Multipart
import javax.mail.Part
import javax.mail.internet.InternetAddress
import javax.mail.internet.MimeMessage

/** Wandelt Amazon-Käufermails in [BuyerMessage] um. */
object MailParser {
    private val ORDER_ID = Regex("""\b\d{3}-\d{7}-\d{7}\b""")
    private val AMAZON_RELAY = Regex("""@marketplace\.amazon\.[a-z.]+$""", RegexOption.IGNORE_CASE)

    fun isAmazonBuyerMail(from: Array<Address>?, replyTo: Array<Address>?): Boolean =
        relayAddress(from, replyTo) != null

    fun relayAddress(from: Array<Address>?, replyTo: Array<Address>?): InternetAddress? =
        (replyTo.orEmpty().toList() + from.orEmpty().toList())
            .filterIsInstance<InternetAddress>()
            .firstOrNull { AMAZON_RELAY.containsMatchIn(it.address ?: "") }

    fun findOrderId(vararg texts: String?): String? =
        texts.firstNotNullOfOrNull { t -> t?.let { ORDER_ID.find(it)?.value } }

    fun parse(message: Message): BuyerMessage? {
        val relay = relayAddress(message.from, message.replyTo) ?: return null
        val subject = message.subject ?: ""
        val full = textOf(message).trim()
        val messageId = (message as? MimeMessage)?.messageID
            ?: "${relay.address}-${message.sentDate?.time ?: message.receivedDate?.time ?: 0}"
        val name = relay.personal?.let { cleanName(it) }
        return BuyerMessage(
            messageId = messageId,
            replyTo = relay.address,
            buyerName = name,
            subject = subject,
            receivedEpochMs = (message.receivedDate ?: message.sentDate)?.time ?: 0L,
            text = extractBuyerText(full),
            fullText = full,
            orderId = findOrderId(subject, full),
        )
    }

    /** "Erika - Amazon Marketplace" -> "Erika" */
    private fun cleanName(personal: String): String =
        personal.replace(Regex("""\s*[-–]\s*Amazon.*$""", RegexOption.IGNORE_CASE), "").trim()

    /**
     * Amazon rahmt den Käufertext ein, z. B.
     * "------------- Nachricht: -------------" ... "------------- Ende der Nachricht -------------".
     * Ohne erkennbaren Rahmen wird die ganze Mail genommen.
     */
    fun extractBuyerText(full: String): String {
        val start = Regex("""-{3,}\s*(Nachricht|Message|Mensaje|Messaggio)\s*:?\s*-{3,}""", RegexOption.IGNORE_CASE)
            .find(full)
        val end = Regex("""-{3,}\s*(Ende der Nachricht|End message|End of message|Fin del mensaje|Fine del messaggio)\s*-{3,}""",
            RegexOption.IGNORE_CASE)
        if (start != null) {
            val rest = full.substring(start.range.last + 1)
            val stop = end.find(rest)?.range?.first ?: rest.length
            return rest.substring(0, stop).trim().ifBlank { full }
        }
        return full
    }

    fun textOf(part: Part): String {
        return when {
            part.isMimeType("text/plain") -> part.content?.toString() ?: ""
            part.isMimeType("text/html") -> htmlToText(part.content?.toString() ?: "")
            part.isMimeType("multipart/alternative") -> {
                val mp = part.content as Multipart
                val parts = (0 until mp.count).map { mp.getBodyPart(it) }
                val plain = parts.firstOrNull { it.isMimeType("text/plain") }
                if (plain != null) textOf(plain) else parts.firstOrNull()?.let { textOf(it) } ?: ""
            }
            part.isMimeType("multipart/*") -> {
                val mp = part.content as Multipart
                (0 until mp.count).map { mp.getBodyPart(it) }
                    .filter { Part.ATTACHMENT != it.disposition }
                    .joinToString("\n") { textOf(it) }
            }
            part.isMimeType("message/rfc822") -> textOf(part.content as Part)
            else -> ""
        }
    }

    fun htmlToText(html: String): String = html
        .replace(Regex("""(?is)<(script|style)[^>]*>.*?</\1>"""), "")
        .replace(Regex("""(?i)<br\s*/?>"""), "\n")
        .replace(Regex("""(?i)</(p|div|tr|h\d|li)>"""), "\n")
        .replace(Regex("""<[^>]+>"""), "")
        .replace("&nbsp;", " ").replace("&amp;", "&").replace("&lt;", "<").replace("&gt;", ">")
        .replace("&quot;", "\"").replace("&#39;", "'")
        .lines().joinToString("\n") { it.trim() }
        .replace(Regex("""\n{3,}"""), "\n\n")
        .trim()
}
