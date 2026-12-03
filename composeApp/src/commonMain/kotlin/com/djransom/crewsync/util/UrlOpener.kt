package com.djransom.crewsync.util

expect fun openUrl(url: String)

// Shares a file by its download link (not by downloading and re-attaching bytes) - both
// platforms below hand the URL to a native share/mail surface, and the recipient's own
// email client or share target handles fetching it from there.
expect fun shareFile(url: String, name: String)

// Actually pulls the file's bytes onto local storage (a real "Save As"/download), unlike
// openUrl (streams it into an in-app or external viewer) or shareFile (hands off a link) -
// this is the one that gets a file the user can attach, move, or open outside the app entirely.
expect fun downloadFile(url: String, suggestedName: String)

// Sends a COPY of the file itself - the PDF/photo as an attachment - rather than a link to it.
// Downloads the bytes first, then hands the real file to the phone's share sheet (Gmail, Outlook,
// Messages...) or, on the PC, to Outlook as an attachment. Returns false if the file couldn't be
// fetched or handed off, so the screen can say so. shareFile (above) still sends a link - used
// where a link is the point, like the calendar feed.
expect suspend fun shareFileCopy(url: String, fileName: String, subject: String = "", body: String = ""): Boolean

// attachmentFileName lives in AttachmentFileName.kt: a plain (non-expect) function here would
// clash with the platform UrlOpener.kt files on the JVM (both compile to UrlOpenerKt).

// Sends SEVERAL files in ONE email (Files tab: select files, then Send). Each pair is
// (download url, file name to attach it as). Phone: one share sheet with every file attached.
// PC: every file is copied at once, so a single Ctrl+V in the new email attaches them all
// (classic Outlook's "/a" only takes one file). Web and iPhone can't attach, so they open an
// email listing a link to each file. One file goes through shareFileCopy as before.
// Returns false if a file couldn't be fetched or handed off.
expect suspend fun shareFileCopies(files: List<Pair<String, String>>, subject: String = "", body: String = ""): Boolean
