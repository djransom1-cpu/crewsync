package com.djransom.crewsync.util

/**
 * Percent-encodes text for a mailto: link (UTF-8, spaces as %20, and & ? # = and line breaks all
 * encoded), so a body holding Firebase links - which contain "&token=" - stays in one piece.
 */
internal fun percentEncodeForMailto(text: String): String {
    val hex = "0123456789ABCDEF"
    return buildString {
        for (b in text.encodeToByteArray()) {
            val c = b.toInt() and 0xFF
            val plain = c in 'A'.code..'Z'.code || c in 'a'.code..'z'.code || c in '0'.code..'9'.code ||
                c == '-'.code || c == '_'.code || c == '.'.code || c == '~'.code
            if (plain) append(c.toChar()) else { append('%'); append(hex[c shr 4]); append(hex[c and 15]) }
        }
    }
}

/** A new-email link listing each file's name and link - for platforms that can't attach files. */
internal fun mailtoWithLinks(files: List<Pair<String, String>>, subject: String, body: String): String {
    val list = files.joinToString("\n\n") { (url, name) -> "$name\n$url" }
    val text = if (body.isNotEmpty()) body + "\n\n" + list else list
    return "mailto:?subject=" + percentEncodeForMailto(subject) + "&body=" + percentEncodeForMailto(text)
}

/** "Report.pdf", "Report (2).pdf"... so two picked files with the same name don't overwrite each other. */
internal fun uniqueFileNames(names: List<String>): List<String> {
    val used = mutableSetOf<String>()
    return names.map { name ->
        var candidate = name
        var n = 2
        while (!used.add(candidate.lowercase())) {
            val dot = name.lastIndexOf('.')
            candidate = if (dot > 0) "${name.substring(0, dot)} ($n)${name.substring(dot)}" else "$name ($n)"
            n++
        }
        candidate
    }
}
