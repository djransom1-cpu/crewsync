package com.djransom.crewsync.util

/** A name Windows/Android will accept for an attached file: no \\ / : * ? " < > | characters. */
fun attachmentFileName(title: String, extension: String): String {
    val clean = title.replace(Regex("[\\\\/:*?\"<>|]+"), "-").replace(Regex("\\s+"), " ").trim().trim('.', '-').ifEmpty { "Crewsync" }
    val ext = extension.trimStart('.')
    return if (clean.lowercase().endsWith(".${ext.lowercase()}")) clean else "$clean.$ext"
}
