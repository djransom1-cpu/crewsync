package com.djransom.crewsync.util

import com.djransom.crewsync.i18n.t
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.awt.Desktop
import java.awt.FileDialog
import java.awt.Frame
import java.awt.Toolkit
import java.awt.datatransfer.DataFlavor
import java.awt.datatransfer.Transferable
import java.awt.datatransfer.UnsupportedFlavorException
import java.io.File
import java.net.URI
import java.net.URLEncoder

actual fun openUrl(url: String) {
    // Firebase Storage download URLs for known file types get handed to the OS's own default
    // app for that type (PDF viewer, image viewer, etc.) instead of the browser - Desktop.browse
    // on a raw storage URL just hands off to the system browser, and browsers generally save
    // Firebase Storage's octet-stream response as a download rather than displaying it inline,
    // so "Open" was silently behaving like "Download". Mirrors how the Android actual already
    // special-cases these extensions via an explicit ACTION_VIEW mime type instead of a browser.
    val lowerUrl = url.lowercase()
    val ext = when {
        lowerUrl.contains(".pdf") -> "pdf"
        lowerUrl.contains(".png") -> "png"
        lowerUrl.contains(".jpeg") -> "jpeg"
        lowerUrl.contains(".jpg") -> "jpg"
        else -> null
    }
    if (ext != null) {
        CoroutineScope(Dispatchers.IO).launch {
            try {
                val client = OkHttpClient()
                val request = Request.Builder().url(url).build()
                val response = client.newCall(request).execute()
                if (response.isSuccessful) {
                    val tempFile = File.createTempFile("crewsync_open_", ".$ext")
                    tempFile.deleteOnExit()
                    response.body?.byteStream()?.use { input ->
                        tempFile.outputStream().use { output -> input.copyTo(output) }
                    }
                    if (Desktop.isDesktopSupported() && Desktop.getDesktop().isSupported(Desktop.Action.OPEN)) {
                        Desktop.getDesktop().open(tempFile)
                    }
                }
            } catch (_: Exception) {}
        }
        return
    }

    if (Desktop.isDesktopSupported() && Desktop.getDesktop().isSupported(Desktop.Action.BROWSE)) {
        Desktop.getDesktop().browse(URI(url))
    }
}

actual fun shareFile(url: String, name: String) {
    val desktop = if (Desktop.isDesktopSupported()) Desktop.getDesktop() else return
    try {
        if (desktop.isSupported(Desktop.Action.MAIL)) {
            val subject = URLEncoder.encode(name, "UTF-8").replace("+", "%20")
            val body = URLEncoder.encode("Here's the file: $url", "UTF-8").replace("+", "%20")
            desktop.mail(URI("mailto:?subject=$subject&body=$body"))
        } else if (desktop.isSupported(Desktop.Action.BROWSE)) {
            desktop.browse(URI(url))
        }
    } catch (_: Exception) {}
}

actual fun downloadFile(url: String, suggestedName: String) {
    val fileDialog = FileDialog(null as Frame?, t("Save File"), FileDialog.SAVE)
    fileDialog.file = suggestedName
    fileDialog.isVisible = true
    val dir = fileDialog.directory ?: return
    val name = fileDialog.file ?: return
    val destFile = File(dir, name)

    CoroutineScope(Dispatchers.IO).launch {
        try {
            val client = OkHttpClient()
            val request = Request.Builder().url(url).build()
            val response = client.newCall(request).execute()
            if (response.isSuccessful) {
                destFile.outputStream().use { output ->
                    response.body?.byteStream()?.use { input -> input.copyTo(output) }
                }
                // Reveal the saved file so there's a visible confirmation it worked.
                if (Desktop.isDesktopSupported() && Desktop.getDesktop().isSupported(Desktop.Action.BROWSE_FILE_DIR)) {
                    Desktop.getDesktop().browseFileDirectory(destFile)
                } else if (Desktop.isDesktopSupported() && Desktop.getDesktop().isSupported(Desktop.Action.OPEN)) {
                    Desktop.getDesktop().open(destFile.parentFile)
                }
            }
        } catch (_: Exception) {}
    }
}

/** Puts the file on the clipboard the same way Explorer's Copy does, so Ctrl+V in an email attaches it. */
private class FileListTransferable(private val files: List<File>) : Transferable {
    override fun getTransferDataFlavors(): Array<DataFlavor> = arrayOf(DataFlavor.javaFileListFlavor)
    override fun isDataFlavorSupported(flavor: DataFlavor): Boolean = flavor == DataFlavor.javaFileListFlavor
    override fun getTransferData(flavor: DataFlavor): Any {
        if (!isDataFlavorSupported(flavor)) throw UnsupportedFlavorException(flavor)
        return files
    }
}

/** Classic Outlook (Microsoft 365 / Office 2016+), if it's installed in one of the usual places. */
private fun findClassicOutlook(): File? {
    val roots = listOfNotNull(System.getenv("ProgramFiles"), System.getenv("ProgramFiles(x86)"))
    return roots.flatMap { root ->
        listOf("Microsoft Office\\root\\Office16\\OUTLOOK.EXE", "Microsoft Office\\Office16\\OUTLOOK.EXE").map { File(root, it) }
    }.firstOrNull { it.isFile }
}

/**
 * True when Outlook's "New Outlook" switch is on. OUTLOOK.EXE is still installed then, but it hands
 * everything to New Outlook, which answers "/a" (attach a file) with "This action isn't supported
 * yet" (bug Dec 1, 2026: the Send PDF button showed that error). Read from the same registry value
 * the switch writes; if it can't be read, assume classic Outlook as before.
 */
private fun newOutlookIsOn(): Boolean = try {
    val p = ProcessBuilder("reg", "query", "HKCU\\Software\\Microsoft\\Office\\16.0\\Outlook\\Preferences", "/v", "UseNewOutlook")
        .redirectErrorStream(true).start()
    val out = p.inputStream.bufferedReader().readText()
    p.waitFor()
    Regex("UseNewOutlook\\s+REG_DWORD\\s+0x0*1\\b", RegexOption.IGNORE_CASE).containsMatchIn(out)
} catch (_: Exception) { false }

/**
 * Windows has no standard way to hand a mail program an attachment (mailto: links can't carry one),
 * so: download the file under its real name, then
 *  1. if classic Outlook is installed and in use (not switched to New Outlook), open a new Outlook email with the file already attached
 *     (outlook.exe /a - Outlook uses the file name as the subject); otherwise
 *  2. copy the file to the clipboard, show it in File Explorer, and open a new email in the default
 *     mail program with a note to paste (Ctrl+V) or drag it in.
 */
actual suspend fun shareFileCopy(url: String, fileName: String, subject: String, body: String): Boolean {
    val file = withContext(Dispatchers.IO) {
        try {
            val dir = File(System.getProperty("java.io.tmpdir"), "Crewsync share").apply { mkdirs() }
            val dayAgo = System.currentTimeMillis() - 24L * 60 * 60 * 1000
            dir.listFiles()?.forEach { if (it.lastModified() < dayAgo) it.delete() }
            val out = File(dir, fileName)
            OkHttpClient().newCall(Request.Builder().url(url).build()).execute().use { response ->
                val bytes = response.body?.byteStream()
                if (!response.isSuccessful || bytes == null) return@withContext null
                bytes.use { input -> out.outputStream().use { output -> input.copyTo(output) } }
            }
            out.takeIf { it.length() > 0 }
        } catch (e: Exception) {
            println("shareFileCopy download failed: ${e.message}")
            null
        }
    } ?: return false

    return withContext(Dispatchers.IO) {
        try {
            // New Outlook can't take an attachment this way, so it gets the paste route below.
            val outlook = findClassicOutlook()?.takeUnless { newOutlookIsOn() }
            if (outlook != null) {
                ProcessBuilder(outlook.absolutePath, "/a", file.absolutePath).start()
                return@withContext true
            }
            Toolkit.getDefaultToolkit().systemClipboard.setContents(FileListTransferable(listOf(file)), null)
            val desktop = if (Desktop.isDesktopSupported()) Desktop.getDesktop() else null
            if (desktop?.isSupported(Desktop.Action.BROWSE_FILE_DIR) == true) desktop.browseFileDirectory(file)
            else if (Desktop.isDesktopSupported()) ProcessBuilder("explorer.exe", "/select,${file.absolutePath}").start()
            val note = t("The file \"{0}\" is copied - paste it here (Ctrl+V) or drag it in from the folder that just opened.", file.name)
            val mailBody = if (body.isNotEmpty()) body + "\n\n" + note else note
            sendEmail("", subject.ifEmpty { file.nameWithoutExtension }, mailBody)
            true
        } catch (e: Exception) {
            println("shareFileCopy hand-off failed: ${e.message}")
            false
        }
    }
}

/**
 * Several files in one email. Classic Outlook's "/a" only attaches one file, so on the PC every
 * file is put on the clipboard together (as Explorer's Copy does), the folder is shown, and a new
 * email opens in the mail program with a note to paste (Ctrl+V) - which attaches them all, in
 * classic and New Outlook alike.
 */
actual suspend fun shareFileCopies(files: List<Pair<String, String>>, subject: String, body: String): Boolean {
    if (files.isEmpty()) return false
    if (files.size == 1) return shareFileCopy(files[0].first, files[0].second, subject, body)
    val names = uniqueFileNames(files.map { it.second })
    val local = withContext(Dispatchers.IO) {
        try {
            val dir = File(System.getProperty("java.io.tmpdir"), "Crewsync share").apply { mkdirs() }
            val dayAgo = System.currentTimeMillis() - 24L * 60 * 60 * 1000
            dir.listFiles()?.forEach { if (it.lastModified() < dayAgo) it.delete() }
            val client = OkHttpClient()
            files.mapIndexed { i, (url, _) ->
                val out = File(dir, names[i])
                client.newCall(Request.Builder().url(url).build()).execute().use { response ->
                    val bytes = response.body?.byteStream()
                    if (!response.isSuccessful || bytes == null) return@withContext null
                    bytes.use { input -> out.outputStream().use { output -> input.copyTo(output) } }
                }
                if (out.length() == 0L) return@withContext null
                out
            }
        } catch (e: Exception) {
            println("shareFileCopies download failed: ${e.message}")
            null
        }
    } ?: return false

    return withContext(Dispatchers.IO) {
        try {
            Toolkit.getDefaultToolkit().systemClipboard.setContents(FileListTransferable(local), null)
            val desktop = if (Desktop.isDesktopSupported()) Desktop.getDesktop() else null
            if (desktop?.isSupported(Desktop.Action.BROWSE_FILE_DIR) == true) desktop.browseFileDirectory(local[0])
            else if (Desktop.isDesktopSupported()) ProcessBuilder("explorer.exe", "/select,${local[0].absolutePath}").start()
            val note = t("{0} files are copied - paste them here (Ctrl+V) to attach them all, or drag them in from the folder that just opened.", local.size)
            val mailBody = if (body.isNotEmpty()) body + "\n\n" + note else note
            sendEmail("", subject.ifEmpty { t("{0} files", local.size) }, mailBody)
            true
        } catch (e: Exception) {
            println("shareFileCopies hand-off failed: ${e.message}")
            false
        }
    }
}
