package com.djransom.crewsync.util

import com.djransom.crewsync.i18n.t
import androidx.compose.runtime.*
import kotlinx.browser.window

import com.djransom.crewsync.data.model.Appointment

actual fun openUrl(url: String) {
    window.open(url, "_blank")
}

actual fun makePhoneCall(phoneNumber: String) {
    window.location.href = "tel:$phoneNumber"
}

actual fun sendEmail(address: String, subject: String, body: String) {
    val mailto = "mailto:$address?subject=${subject.replace(" ", "%20")}&body=${body.replace(" ", "%20")}"
    window.location.href = mailto
}

actual fun shareFile(url: String, name: String) {
    val mailto = "mailto:?subject=${name.replace(" ", "%20")}&body=${"Here's the file: $url".replace(" ", "%20")}"
    window.location.href = mailto
}

actual fun downloadFile(url: String, suggestedName: String) {
    window.open(url, "_blank")
}

@Composable
actual fun rememberConnectivityState(): State<Boolean> {
    return remember { mutableStateOf(true) }
}

actual fun getAppVersion(): String = "1.4-Web"

actual fun notifyTaskUpdate(title: String, message: String) {
    try {
        js("""
            if ('Notification' in window) {
                if (Notification.permission === 'granted') {
                    new Notification(title, { body: message });
                } else if (Notification.permission !== 'denied') {
                    Notification.requestPermission().then(function (permission) {
                        if (permission === 'granted') {
                            new Notification(title, { body: message });
                        }
                    });
                }
            }
        """)
    } catch (_: Throwable) {}
}

actual fun notifyChatMessage(projectId: String, senderName: String, message: String) {
    try {
        val notifTitle = t("Crew Chat - ") + senderName
        val notifBody = message
        js("""
            if ('Notification' in window) {
                if (Notification.permission === 'granted') {
                    new Notification(notifTitle, { body: notifBody });
                } else if (Notification.permission !== 'denied') {
                    Notification.requestPermission().then(function (permission) {
                        if (permission === 'granted') {
                            new Notification(notifTitle, { body: notifBody });
                        }
                    });
                }
            }
        """)
    } catch (_: Throwable) {}
}

actual fun addToExternalCalendar(appointment: Appointment) {
    val url = "https://www.google.com/calendar/render?action=TEMPLATE&text=${appointment.title}&details=${appointment.description}&location=${appointment.location}"
    window.open(url, "_blank")
}

actual val isTouchPlatform: Boolean = false


// Web: a browser page can't hand an attachment to the mail program, so this opens the file in a
// new tab, where it can be saved and attached. (TODO: navigator.share with files on phones.)
actual suspend fun shareFileCopy(url: String, fileName: String, subject: String, body: String): Boolean {
    window.open(url, "_blank")
    return true
}

// A browser can't attach files to an email, so it opens one listing a link to each file.
actual suspend fun shareFileCopies(files: List<Pair<String, String>>, subject: String, body: String): Boolean {
    if (files.isEmpty()) return false
    window.location.href = mailtoWithLinks(files, subject, body)
    return true
}
