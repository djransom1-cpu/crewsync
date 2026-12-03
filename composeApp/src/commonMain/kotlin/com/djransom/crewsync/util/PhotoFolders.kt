package com.djransom.crewsync.util

import com.djransom.crewsync.data.model.ProjectFile
import com.djransom.crewsync.data.model.ProjectFolder
import dev.gitlive.firebase.firestore.FirebaseFirestore
import kotlin.time.Clock

/**
 * Every photo in a project also shows in its Files tab, under Photos > the day it belongs to
 * ("Photos > 2026-11-18"): Daily Log photos (by the log's date), task card photos, and photos
 * added at the top level of Files (by today). The folders are made the first time they're
 * needed. A Photos folder someone already made by hand is used rather than a second one, and
 * the ones made here have fixed ids, so two phones adding photos at once can't make two of them.
 */
const val PHOTOS_FOLDER_NAME = "Photos"
private const val PHOTOS_FOLDER_ID = "photos"

private val PHOTO_EXTENSIONS = setOf("jpg", "jpeg", "png", "heic", "heif", "webp", "gif", "bmp")

/** Whether a file, by its name, is a picture. */
fun isPhotoFile(name: String): Boolean = name.substringAfterLast('.', "").lowercase() in PHOTO_EXTENSIONS

/** The folder called [name] (case and spaces ignored) directly inside [parentId] (null: the top level). */
fun findFolder(folders: List<ProjectFolder>, name: String, parentId: String?): ProjectFolder? =
    folders.firstOrNull { it.parentFolderId == parentId && it.name.trim().equals(name.trim(), ignoreCase = true) }

/** The id of Photos > [date] in the project's Files, making either folder if it isn't there yet. */
suspend fun photoFolderId(firestore: FirebaseFirestore, projectId: String, date: String): String {
    val coll = firestore.collection("projects").document(projectId).collection("folders")
    val folders = coll.get().documents.mapNotNull { doc -> runCatching { doc.data<ProjectFolder>().copy(id = doc.id) }.getOrNull() }
    val now = Clock.System.now().toEpochMilliseconds()
    val photosId = findFolder(folders, PHOTOS_FOLDER_NAME, null)?.id
        ?: folders.firstOrNull { it.id == PHOTOS_FOLDER_ID }?.id // made here before, then renamed
        ?: PHOTOS_FOLDER_ID.also { coll.document(it).set(ProjectFolder(projectId = projectId, name = PHOTOS_FOLDER_NAME, createdAt = now)) }
    val dayId = "${PHOTOS_FOLDER_ID}_$date"
    return findFolder(folders, date, photosId)?.id
        ?: folders.firstOrNull { it.id == dayId }?.id
        ?: dayId.also { coll.document(it).set(ProjectFolder(projectId = projectId, name = date, parentFolderId = photosId, createdAt = now)) }
}

/** Lists [file] (already uploaded) in the project's Files under Photos > [date]. */
suspend fun addToPhotosFolder(firestore: FirebaseFirestore, projectId: String, date: String, file: ProjectFile) {
    val folderId = photoFolderId(firestore, projectId, date)
    firestore.collection("projects").document(projectId).collection("files")
        .add(file.copy(id = "", folderId = folderId).toFirestoreMap())
}
