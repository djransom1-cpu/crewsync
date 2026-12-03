package com.djransom.crewsync.util

import platform.Foundation.NSURL
import platform.UIKit.UIApplication

actual fun openUrl(url: String) {
    val nsUrl = NSURL.URLWithString(url)
    if (nsUrl != null) {
        UIApplication.sharedApplication.openURL(nsUrl)
    }
}

// TODO: wire up UIActivityViewController for a native share sheet - falls back to opening the
// link for now.
actual fun shareFile(url: String, name: String) {
    openUrl(url)
}

actual fun downloadFile(url: String, suggestedName: String) {
    openUrl(url)
}


// TODO: download into the app's temp folder and hand the file to UIActivityViewController so it
// attaches like it does on Android. Until then this opens the file, where iOS's own Share button
// can send it.
actual suspend fun shareFileCopy(url: String, fileName: String, subject: String, body: String): Boolean {
    openUrl(url)
    return true
}

// TODO: UIActivityViewController with the files themselves - for now an email listing the links.
actual suspend fun shareFileCopies(files: List<Pair<String, String>>, subject: String, body: String): Boolean {
    if (files.isEmpty()) return false
    openUrl(mailtoWithLinks(files, subject, body))
    return true
}
