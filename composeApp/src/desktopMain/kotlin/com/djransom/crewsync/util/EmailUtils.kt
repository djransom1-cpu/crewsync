package com.djransom.crewsync.util

import com.djransom.crewsync.i18n.t
import java.awt.Desktop
import java.awt.Toolkit
import java.awt.datatransfer.StringSelection
import java.net.URI
import java.net.URLEncoder

// Windows hands a mailto: link to the mail program through a command line, and long ones get cut
// off or refused. Past this, the body goes on the clipboard and the email opens with a note to paste it.
private const val MAILTO_LIMIT = 1800

/** mailto: wants %20 for a space, not the + that form encoding uses. */
private fun mailtoEncode(text: String): String = URLEncoder.encode(text, Charsets.UTF_8).replace("+", "%20")

private fun mailto(address: String, subject: String, body: String): String {
    val fields = listOfNotNull(
        subject.takeIf { it.isNotEmpty() }?.let { "subject=" + mailtoEncode(it) },
        body.takeIf { it.isNotEmpty() }?.let { "body=" + mailtoEncode(it) }
    )
    return "mailto:" + mailtoEncode(address).replace("%40", "@") + (if (fields.isEmpty()) "" else "?" + fields.joinToString("&"))
}

/**
 * Opens a new email in the computer's mail program. Every character is encoded (a report's line
 * breaks, &, # and accents all used to make the link invalid and close the app), and nothing that
 * goes wrong here is allowed to close the app.
 */
actual fun sendEmail(address: String, subject: String, body: String) {
    try {
        if (!Desktop.isDesktopSupported() || !Desktop.getDesktop().isSupported(Desktop.Action.MAIL)) return
        var link = mailto(address, subject, body)
        if (link.length > MAILTO_LIMIT && body.isNotEmpty()) {
            Toolkit.getDefaultToolkit().systemClipboard.setContents(StringSelection(body), null)
            link = mailto(address, subject, t("The full report is on your clipboard - paste it here (Ctrl+V)."))
        }
        Desktop.getDesktop().mail(URI(link))
    } catch (e: Exception) {
        println("sendEmail failed: ${e.message}")
    }
}
