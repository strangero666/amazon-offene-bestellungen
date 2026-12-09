package com.sellerorders.app.mail

import org.junit.Assert.*
import org.junit.Test
import java.util.Date
import java.util.Properties
import javax.mail.Session
import javax.mail.internet.InternetAddress
import javax.mail.internet.MimeBodyPart
import javax.mail.internet.MimeMessage
import javax.mail.internet.MimeMultipart

class MailParserTest {
    private val session = Session.getInstance(Properties())

    private fun amazonMail(body: String, subject: String = "Anfrage zu Bestellung 302-1234567-7654321"): MimeMessage =
        MimeMessage(session).apply {
            setFrom(InternetAddress("abc123xyz@marketplace.amazon.de", "Erika - Amazon Marketplace"))
            setRecipient(javax.mail.Message.RecipientType.TO, InternetAddress("shop@example.de"))
            setSubject(subject, "UTF-8")
            setText(body, "UTF-8")
            sentDate = Date(1_765_000_000_000)
            saveChanges()
        }

    @Test
    fun parsesBuyerMessageWithFrame() {
        val body = """
            Sie haben eine Nachricht erhalten.

            Bestellnummer: 302-1234567-7654321

            ------------- Nachricht: -------------

            Hallo, kann ich die Lieferadresse noch ändern?

            ------------- Ende der Nachricht -------------

            Antworten Sie auf diese E-Mail, um zu antworten.
        """.trimIndent()
        val m = MailParser.parse(amazonMail(body))!!
        assertEquals("abc123xyz@marketplace.amazon.de", m.replyTo)
        assertEquals("Erika", m.buyerName)
        assertEquals("302-1234567-7654321", m.orderId)
        assertEquals("Hallo, kann ich die Lieferadresse noch ändern?", m.text)
        assertTrue(m.fullText.contains("Antworten Sie"))
        assertTrue(m.messageId.startsWith("<"))
    }

    @Test
    fun orderIdFromBodyWhenNotInSubject() {
        val m = MailParser.parse(amazonMail("Frage zu 028-7777777-1111111 bitte", subject = "Frage"))!!
        assertEquals("028-7777777-1111111", m.orderId)
        assertEquals("Frage zu 028-7777777-1111111 bitte", m.text)
    }

    @Test
    fun ignoresNonAmazonMail() {
        val msg = MimeMessage(session).apply {
            setFrom(InternetAddress("newsletter@example.com"))
            setSubject("Werbung")
            setText("Hallo")
            saveChanges()
        }
        assertNull(MailParser.parse(msg))
    }

    @Test
    fun prefersPlainTextInAlternative() {
        val alt = MimeMultipart("alternative").apply {
            addBodyPart(MimeBodyPart().apply { setText("Nur Text 302-1234567-7654321", "UTF-8") })
            addBodyPart(MimeBodyPart().apply { setContent("<p>HTML</p>", "text/html; charset=UTF-8") })
        }
        val msg = MimeMessage(session).apply {
            setFrom(InternetAddress("x@marketplace.amazon.de"))
            setSubject("Hallo")
            setContent(alt)
            saveChanges()
        }
        assertEquals("Nur Text 302-1234567-7654321", MailParser.parse(msg)!!.text)
    }

    @Test
    fun htmlToTextStripsTags() {
        assertEquals("Hallo\n\nWelt & mehr", MailParser.htmlToText("<div>Hallo</div><br>Welt &amp; mehr"))
    }
}
