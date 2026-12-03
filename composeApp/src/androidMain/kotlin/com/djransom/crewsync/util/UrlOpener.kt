package com.djransom.crewsync.util

import com.djransom.crewsync.i18n.t
import android.app.DownloadManager
import android.content.ClipData
import android.content.Intent
import android.net.Uri
import android.os.Environment
import androidx.browser.customtabs.CustomTabsIntent
import androidx.core.content.FileProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File

actual fun openUrl(url: String) {
    val context = ContextHolder.context ?: return
    try {
        val lowerUrl = url.lowercase()
        // If it's a known native file type, try to trigger a more specific intent
        if (lowerUrl.contains(".pdf") || lowerUrl.contains(".jpg") || lowerUrl.contains(".png")) {
            val intent = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(Uri.parse(url), if (lowerUrl.contains(".pdf")) "application/pdf" else "image/*")
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(Intent.createChooser(intent, t("Open File With")).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            })
            return
        }

        // Use Android Custom Tabs for everything else
        val builder = CustomTabsIntent.Builder()
        builder.setShowTitle(true)
        builder.setInstantAppsEnabled(true)
        
        val customTabsIntent = builder.build()
        customTabsIntent.intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        customTabsIntent.launchUrl(context, Uri.parse(url))
        
    } catch (e: Exception) {
        // Fallback to regular Browser if Custom Tabs fails
        try {
            val intent = Intent(Intent.ACTION_VIEW, Uri.parse(url)).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
        } catch (e2: Exception) {}
    }
}

actual fun shareFile(url: String, name: String) {
    val context = ContextHolder.context ?: return
    try {
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_SUBJECT, name)
            putExtra(Intent.EXTRA_TEXT, url)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(Intent.createChooser(intent, t("Share {0}", name)).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        })
    } catch (_: Exception) {}
}

actual fun downloadFile(url: String, suggestedName: String) {
    val context = ContextHolder.context ?: return
    try {
        val downloadManager = context.getSystemService(android.content.Context.DOWNLOAD_SERVICE) as DownloadManager
        val request = DownloadManager.Request(Uri.parse(url))
            .setTitle(suggestedName)
            .setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED)
            .setDestinationInExternalPublicDir(Environment.DIRECTORY_DOWNLOADS, suggestedName)
            .setAllowedOverMetered(true)
            .setAllowedOverRoaming(true)
        downloadManager.enqueue(request)
    } catch (_: Exception) {}
}

private fun mimeTypeFor(fileName: String): String = when (fileName.substringAfterLast('.', "").lowercase()) {
    "pdf" -> "application/pdf"
    "jpg", "jpeg" -> "image/jpeg"
    "png" -> "image/png"
    "heic" -> "image/heic"
    "csv" -> "text/csv"
    "txt" -> "text/plain"
    "doc" -> "application/msword"
    "docx" -> "application/vnd.openxmlformats-officedocument.wordprocessingml.document"
    "xls" -> "application/vnd.ms-excel"
    "xlsx" -> "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"
    else -> "application/octet-stream"
}

// Downloads into cache/shared (covered by file_paths.xml's cache-path) under the file's real name,
// so the attachment shows up in the email as "Daily Report - Martin - ....pdf", then shares it
// through the FileProvider with read permission granted to whichever app the user picks.
actual suspend fun shareFileCopy(url: String, fileName: String, subject: String, body: String): Boolean {
    val context = ContextHolder.context ?: return false
    val file = withContext(Dispatchers.IO) {
        try {
            val dir = File(context.cacheDir, "shared").apply { mkdirs() }
            // Copies from earlier shares are only needed while the email app reads them - clear out old ones.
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
            e.printStackTrace()
            null
        }
    } ?: return false

    return withContext(Dispatchers.Main) {
        try {
            val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
            val send = Intent(Intent.ACTION_SEND).apply {
                type = mimeTypeFor(file.name)
                putExtra(Intent.EXTRA_STREAM, uri)
                if (subject.isNotEmpty()) putExtra(Intent.EXTRA_SUBJECT, subject)
                if (body.isNotEmpty()) putExtra(Intent.EXTRA_TEXT, body)
                // ClipData carries the read grant through the chooser to the app that's picked.
                clipData = ClipData.newRawUri(file.name, uri)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            context.startActivity(Intent.createChooser(send, t("Share {0}", file.name)).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_GRANT_READ_URI_PERMISSION)
            })
            true
        } catch (e: Exception) {
            e.printStackTrace()
            false
        }
    }
}

actual suspend fun shareFileCopies(files: List<Pair<String, String>>, subject: String, body: String): Boolean {
    if (files.isEmpty()) return false
    if (files.size == 1) return shareFileCopy(files[0].first, files[0].second, subject, body)
    val context = ContextHolder.context ?: return false
    val names = uniqueFileNames(files.map { it.second })
    val local = withContext(Dispatchers.IO) {
        try {
            val dir = File(context.cacheDir, "shared").apply { mkdirs() }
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
            e.printStackTrace()
            null
        }
    } ?: return false

    return withContext(Dispatchers.Main) {
        try {
            val uris = ArrayList(local.map { FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", it) })
            val types = local.map { mimeTypeFor(it.name) }.distinct()
            val send = Intent(Intent.ACTION_SEND_MULTIPLE).apply {
                type = types.singleOrNull() ?: "*/*"
                putParcelableArrayListExtra(Intent.EXTRA_STREAM, uris)
                if (subject.isNotEmpty()) putExtra(Intent.EXTRA_SUBJECT, subject)
                if (body.isNotEmpty()) putExtra(Intent.EXTRA_TEXT, body)
                // ClipData carries the read grant for every file through the chooser.
                clipData = ClipData.newRawUri(local[0].name, uris[0]).apply { uris.drop(1).forEach { addItem(ClipData.Item(it)) } }
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            context.startActivity(Intent.createChooser(send, t("Share {0} files", local.size)).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_GRANT_READ_URI_PERMISSION)
            })
            true
        } catch (e: Exception) {
            e.printStackTrace()
            false
        }
    }
}
