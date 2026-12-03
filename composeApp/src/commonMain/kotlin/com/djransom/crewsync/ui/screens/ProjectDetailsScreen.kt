package com.djransom.crewsync.ui.screens

import com.djransom.crewsync.i18n.t
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.zIndex
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.djransom.crewsync.data.model.*
import com.djransom.crewsync.ui.components.ChatTab
import com.djransom.crewsync.util.rememberFilePickerLauncher
import com.djransom.crewsync.util.uploadFile
import com.djransom.crewsync.util.openUrl
import com.djransom.crewsync.util.shareFile
import com.djransom.crewsync.util.shareFileCopy
import com.djransom.crewsync.util.shareFileCopies
import com.djransom.crewsync.util.attachmentFileName
import com.djransom.crewsync.util.downloadFile
import dev.gitlive.firebase.Firebase
import dev.gitlive.firebase.auth.auth
import dev.gitlive.firebase.firestore.firestore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlin.time.Clock
import com.djransom.crewsync.util.toProjectSafe
import com.djransom.crewsync.util.toTaskSafe
import com.djransom.crewsync.util.toDailyLogSafe
import com.djransom.crewsync.util.toSchedulePhaseSafe
import com.djransom.crewsync.util.workCalendar
import com.djransom.crewsync.util.toFirestoreMap
import com.djransom.crewsync.util.isPhotoFile
import com.djransom.crewsync.util.photoFolderId
import com.djransom.crewsync.util.scheduleToday
import com.djransom.crewsync.util.parseColor
import coil3.compose.AsyncImage

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ProjectDetailsScreen(
    projectId: String, 
    onBack: () -> Unit, 
    onMemberClick: (String) -> Unit,
    onMarkupClick: (String, String, String) -> Unit
) {
    val firestore = Firebase.firestore
    val auth = Firebase.auth
    val scope = rememberCoroutineScope()
    val drawerState = rememberDrawerState(initialValue = DrawerValue.Closed)
    
    var userProfile by remember { mutableStateOf<User?>(null) }
    var project by remember { mutableStateOf<Project?>(null) }
    val environmentId = project?.environmentId ?: ""
    var showAddMemberDialog by remember { mutableStateOf(false) }
    var showProjectAlertDialog by remember { mutableStateOf(false) }
    var showEditProjectDialog by remember { mutableStateOf(false) }
    var showDeleteProjectDialog by remember { mutableStateOf(false) }
    var isUploading by remember { mutableStateOf(false) }
    var currentFolderId by remember { mutableStateOf<String?>(null) }
    var showAddFolderDialog by remember { mutableStateOf(false) }
    var showAddLinkDialog by remember { mutableStateOf(false) }

    val foldersFlow = remember(projectId) {
        firestore.collection("projects").document(projectId).collection("folders").snapshots.map { snap ->
            snap.documents.mapNotNull { try { it.data<ProjectFolder>().copy(id = it.id) } catch (e: Exception) { null } }
        }
    }
    val folders by foldersFlow.collectAsState(initial = emptyList())

    LaunchedEffect(auth.currentUser?.uid) {
        auth.currentUser?.uid?.let { uid ->
            firestore.collection("users").document(uid).snapshots.collect { snap ->
                if (snap.exists) {
                    try {
                        userProfile = snap.data<User>()
                    } catch (e: Exception) {}
                }
            }
        }
    }
    
    val allUsersFlow = remember(environmentId) {
        if (environmentId.isEmpty()) return@remember kotlinx.coroutines.flow.flowOf(emptyList())
        firestore.collection("users")
            .where { "environmentIds" contains environmentId }
            .snapshots
            .map { snapshot ->
                snapshot.documents.mapNotNull { doc ->
                    try {
                        doc.data<User>().let { if (it.email.isEmpty()) it.copy(email = doc.id) else it }
                    } catch (e: Exception) { null }
                }
            }
            .catch { emit(emptyList()) }
    }
    val allUsers by allUsersFlow.collectAsState(initial = emptyList())

    val userMap = remember(allUsers) { allUsers.associate { it.email to (it.name.ifEmpty { it.email }) } }
    val userPicMap = remember(allUsers) { allUsers.associate { it.email to it.profilePictureUrl } }

    // Unified Data Fetching
    val tasksFlow = remember(projectId, environmentId) {
        if (environmentId.isEmpty()) return@remember kotlinx.coroutines.flow.flowOf(emptyList())
        firestore.collection("tasks").where { "environmentId" equalTo environmentId }.snapshots.map { snap ->
            snap.documents.mapNotNull { try { it.toTaskSafe() } catch (e: Exception) { null } }
                .filter { it.projectId == projectId }
        }.catch { emit(emptyList()) }
    }
    val tasks by tasksFlow.collectAsState(initial = emptyList())

    val appointmentsFlow = remember(projectId) {
        firestore.collection("projects").document(projectId).collection("appointments").snapshots.map { snap ->
            snap.documents.mapNotNull { try { it.data<Appointment>().copy(id = it.id) } catch (e: Exception) { null } }
        }
    }
    val appointments by appointmentsFlow.collectAsState(initial = emptyList())

    val filesFlow = remember(projectId) {
        firestore.collection("projects").document(projectId).collection("files").snapshots.map { snap ->
            snap.documents.mapNotNull { try { it.data<ProjectFile>().copy(id = it.id) } catch (e: Exception) { null } }
        }
    }
    val files by filesFlow.collectAsState(initial = emptyList())

    val notesFlow = remember(projectId) {
        firestore.collection("projects").document(projectId).collection("notes").snapshots.map { snap ->
            snap.documents.mapNotNull { try { it.data<Note>().copy(id = it.id) } catch (e: Exception) { null } }
        }
    }
    val notes by notesFlow.collectAsState(initial = emptyList())

    val messagesFlow = remember(projectId) {
        firestore.collection("projects").document(projectId).collection("messages").snapshots.map { snap ->
            val list = snap.documents.mapNotNull { try { it.data<ChatMessage>().copy(id = it.id) } catch (e: Exception) { null } }.sortedBy { it.timestamp }
            if (list.isNotEmpty()) {
                val last = list.last()
                if (last.senderEmail != auth.currentUser?.email && last.timestamp > Clock.System.now().toEpochMilliseconds() - 5000) {
                    com.djransom.crewsync.util.notifyChatMessage(projectId, last.senderEmail, last.text)
                }
            }
            list
        }
    }
    val messages by messagesFlow.collectAsState(initial = emptyList())

    val dailyLogsFlow = remember(projectId) {
        firestore.collection("projects").document(projectId).collection("dailyLogs").snapshots
            .map { snap -> snap.documents.map { it.toDailyLogSafe() }.sortedByDescending { it.date } }
    }
    val dailyLogs by dailyLogsFlow.collectAsState(initial = emptyList())

    // The schedule's phases. Listened to here rather than inside the Schedule tab because the
    // Planner and Calendar tabs need them too, for the Phase chip on a task or an appointment.
    var scheduleLoadError by remember(projectId) { mutableStateOf<String?>(null) }
    val schedulePhasesFlow: Flow<List<SchedulePhase>?> = remember(projectId) {
        firestore.collection("projects").document(projectId).collection("schedulePhases").snapshots
            .map { snap -> snap.documents.map { it.toSchedulePhaseSafe() } }
            .catch { e -> scheduleLoadError = e.message ?: ""; emit(emptyList()) }
    }
    // null until the first answer arrives, so "loading" and "no schedule yet" don't look the same.
    val schedulePhases by schedulePhasesFlow.collectAsState(initial = null)
    val scheduleActions = rememberScheduleActions(projectId, environmentId, schedulePhases.orEmpty(), project?.buckets.orEmpty())

    // rememberSaveable, not remember - the Activity gets torn down and recreated on rotation
    // (no configChanges override in the manifest), and a plain remember would silently reset
    // this back to tab 0 (Dashboard), kicking users off whatever tab - Calendar, Files, etc. -
    // they were actually on.
    var selectedTab by rememberSaveable { mutableStateOf(0) }
    // The schedule's presentation mode (the meeting-room view). Saveable for the same reason as
    // the tab: turning a phone to landscape rebuilds the Activity.
    var presentingSchedule by rememberSaveable { mutableStateOf(false) }
    val tabs = listOf(
        "Home" to Icons.Default.Home,
        "Team" to Icons.Default.Person,
        "Files" to Icons.Default.Build,
        "Chat" to Icons.Default.Email,
        "Planner" to Icons.AutoMirrored.Filled.List,
        "Calendar" to Icons.Default.DateRange,
        "Notes" to Icons.Default.Edit,
        "Daily Log" to Icons.Default.Assignment,
        // New tabs go on the END of this list: the Home screen's cards jump to tabs by their
        // position here (see ProjectHomeScreen), so inserting one in the middle would send
        // every card after it to the wrong tab.
        "Schedule" to Icons.Default.Timeline
    )

    val isSuperAdmin = userProfile?.role == "SuperAdmin" || userProfile?.role == "Admin"
    val isAdmin = isSuperAdmin // Project specific admin or global admin
    val isLeader = project?.teamLeaderId == auth.currentUser?.uid || isAdmin

    val filePickerLauncher = rememberFilePickerLauncher { pickedFile ->
        scope.launch {
            isUploading = true
            try {
                val path = "projects/$projectId/${pickedFile.name}"
                val downloadUrl = uploadFile(path, pickedFile.platformFile)
                // A picture added at the top level goes into Photos > today rather than sitting loose.
                val folderForIt = currentFolderId ?: if (isPhotoFile(pickedFile.name)) {
                    try { photoFolderId(firestore, projectId, scheduleToday().toString()) } catch (_: Exception) { null }
                } else null
                val projectFile = ProjectFile(
                    name = pickedFile.name,
                    url = downloadUrl,
                    folderId = folderForIt,
                    uploadedBy = auth.currentUser?.email ?: "Unknown",
                    uploadedAt = Clock.System.now().toEpochMilliseconds()
                )
                firestore.collection("projects").document(projectId).collection("files").add(projectFile.toFirestoreMap())
            } catch (e: Exception) {
            } finally {
                isUploading = false
            }
        }
    }

    val cameraLauncher = com.djransom.crewsync.util.rememberCameraLauncher { pickedFile ->
        scope.launch {
            isUploading = true
            try {
                val path = "projects/$projectId/${pickedFile.name}"
                val downloadUrl = uploadFile(path, pickedFile.platformFile)
                // A picture added at the top level goes into Photos > today rather than sitting loose.
                val folderForIt = currentFolderId ?: if (isPhotoFile(pickedFile.name)) {
                    try { photoFolderId(firestore, projectId, scheduleToday().toString()) } catch (_: Exception) { null }
                } else null
                val projectFile = ProjectFile(
                    name = pickedFile.name,
                    url = downloadUrl,
                    folderId = folderForIt,
                    uploadedBy = auth.currentUser?.email ?: "Unknown",
                    uploadedAt = Clock.System.now().toEpochMilliseconds()
                )
                firestore.collection("projects").document(projectId).collection("files").add(projectFile.toFirestoreMap())
            } catch (e: Exception) {
            } finally {
                isUploading = false
            }
        }
    }

    LaunchedEffect(projectId) {
        firestore.collection("projects").document(projectId).snapshots.collect { snapshot ->
            if (snapshot.exists) {
                try {
                    project = snapshot.toProjectSafe()
                } catch (_: Exception) {}
            }
        }
    }

    if (presentingSchedule && project != null) {
        // Takes over the whole window: no drawer, no top bar, nothing to tap by mistake.
        ScheduleTab(
            projectId = projectId, project = project!!, tasks = tasks, appointments = appointments,
            phases = schedulePhases, loadError = scheduleLoadError, actions = null,
            presenting = true, onPresentingChange = { presentingSchedule = it }, logs = dailyLogs
        )
    } else ModalNavigationDrawer(
        drawerState = drawerState,
        drawerContent = {
            ModalDrawerSheet {
                Spacer(Modifier.height(12.dp))
                Text(
                    text = project?.name ?: t("Project Menu"),
                    modifier = Modifier.padding(16.dp),
                    style = MaterialTheme.typography.titleLarge
                )
                HorizontalDivider()
                tabs.forEachIndexed { index, (label, icon) ->
                    NavigationDrawerItem(
                        icon = { Icon(icon, contentDescription = null) },
                        label = { Text(t(label)) },
                        selected = selectedTab == index,
                        onClick = {
                            selectedTab = index
                            scope.launch { drawerState.close() }
                        },
                        modifier = Modifier.padding(NavigationDrawerItemDefaults.ItemPadding)
                    )
                }
            }
        }
    ) {
        Scaffold(
            topBar = {
                TopAppBar(
                    title = { 
                        Text(
                            text = t(tabs[selectedTab].first),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        ) 
                    },
                    navigationIcon = {
                        IconButton(onClick = { scope.launch { drawerState.open() } }) {
                            Icon(Icons.Default.Menu, contentDescription = t("Menu"))
                        }
                    },
                    actions = {
                        // The project's creator (team leader) can edit, archive and delete it, not just admins
                        if (isLeader && selectedTab == 0) {
                            IconButton(onClick = { showEditProjectDialog = true }) {
                                Icon(Icons.Default.Edit, contentDescription = t("Edit Project"))
                            }
                        }
                        if (isAdmin && selectedTab == 0) {
                            IconButton(onClick = { showProjectAlertDialog = true }) {
                                Icon(Icons.Default.Warning, contentDescription = t("Send Alert"), tint = MaterialTheme.colorScheme.error)
                            }
                        }
                        IconButton(onClick = {
                            if (selectedTab != 0) selectedTab = 0
                            else onBack()
                        }) {
                            Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = t("Back"))
                        }
                    },
                    colors = TopAppBarDefaults.topAppBarColors(
                        containerColor = MaterialTheme.colorScheme.primary,
                        titleContentColor = MaterialTheme.colorScheme.onPrimary,
                        navigationIconContentColor = MaterialTheme.colorScheme.onPrimary,
                        actionIconContentColor = MaterialTheme.colorScheme.onPrimary
                    ),
                    windowInsets = WindowInsets.statusBars
                )
            }
        ) { padding ->
            if (project == null) {
                Box(modifier = Modifier.fillMaxSize().padding(padding), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator()
                }
            } else {
                Column(modifier = Modifier.fillMaxSize().padding(padding)) {
                    when (selectedTab) {
                        0 -> ProjectHomeScreen(
                            project = project!!,
                            tasks = tasks,
                            appointments = appointments,
                            messages = messages,
                            files = files,
                            notes = notes,
                            dailyLogs = dailyLogs,
                            phases = schedulePhases.orEmpty(),
                            userMap = userMap,
                            userPicMap = userPicMap,
                            onMoveCard = { cardId, direction ->
                                // homeCardOrder so a card not yet in the saved order (Radar, Notes on old projects) can still move
                                val currentOrder = homeCardOrder(project!!).toMutableList()
                                val currentIndex = currentOrder.indexOf(cardId)
                                val newIndex = currentIndex + direction
                                if (newIndex in currentOrder.indices) {
                                    currentOrder.removeAt(currentIndex)
                                    currentOrder.add(newIndex, cardId)
                                    scope.launch {
                                        firestore.collection("projects").document(projectId).update("cardOrder" to currentOrder)
                                    }
                                }
                            },
                            onResizeCard = { cardId, newSize ->
                                val currentSizes = project!!.cardSizes.toMutableMap()
                                currentSizes[cardId] = newSize
                                scope.launch {
                                    firestore.collection("projects").document(projectId).update("cardSizes" to currentSizes)
                                }
                            },
                            onNavigateToTab = { selectedTab = it }
                        )
                        1 -> TeamTab(projectId, project!!.members, userMap, isLeader, onAddMember = { showAddMemberDialog = true }, onMemberClick = onMemberClick)
                        2 -> FilesTab(
                            files = files, 
                            folders = folders,
                            currentFolderId = currentFolderId,
                            isUploading = isUploading, 
                            isLeader = isLeader, 
                            onUpload = { filePickerLauncher() }, 
                            onTakeCamera = { cameraLauncher() },
                            onAddFolder = { showAddFolderDialog = true },
                            onAddLink = { showAddLinkDialog = true },
                            onFolderClick = { currentFolderId = it },
                            onRecolorFolder = { folder, hex ->
                                scope.launch {
                                    firestore.collection("projects").document(projectId).collection("folders").document(folder.id).update("color" to hex)
                                }
                            },
                            onMarkupClick = onMarkupClick,
                            onDeleteClick = { file ->
                                scope.launch {
                                    firestore.collection("projects").document(projectId).collection("files").document(file.id).delete()
                                }
                            }
                        )
                        3 -> ChatTab(
                            messages = messages,
                            currentUserEmail = auth.currentUser?.email ?: "",
                            userMap = userMap,
                            userPicMap = userPicMap,
                            onSendMessage = { text, url, name ->
                                scope.launch {
                                    val msg = ChatMessage(
                                        senderId = auth.currentUser?.uid ?: "",
                                        senderEmail = auth.currentUser?.email ?: "Anonymous",
                                        text = text,
                                        attachmentUrl = url,
                                        attachmentName = name,
                                        timestamp = Clock.System.now().toEpochMilliseconds()
                                    )
                                    firestore.collection("projects").document(projectId).collection("messages").add(msg.toFirestoreMap())
                                }
                            },
                            onUploadAttachment = { pickedFile, onUrlReady ->
                                scope.launch {
                                    try {
                                        val path = "chat_attachments/$projectId/${pickedFile.name}"
                                        val url = uploadFile(path, pickedFile.platformFile)
                                        onUrlReady(url)
                                    } catch (e: Exception) {}
                                }
                            }
                        )
                        4 -> PlannerScreen(
                            projectId = projectId, environmentId = environmentId, projectName = project!!.name,
                            projectBuckets = project!!.buckets, projectMembers = project!!.members,
                            phases = schedulePhases.orEmpty(), onSetTaskPhase = scheduleActions::setTaskPhase
                        )
                        5 -> CalendarScreen(
                            projectId = projectId,
                            tasks = tasks,
                            appointments = appointments,
                            canEdit = isLeader,
                            calendarShareEnabled = project!!.calendarShareEnabled,
                            calendarShareToken = project!!.calendarShareToken,
                            firstDayOfWeek = userProfile?.firstDayOfWeek ?: "Sunday",
                            phases = schedulePhases.orEmpty(), onSetAppointmentPhase = scheduleActions::setAppointmentPhase,
                            scheduleActions = if (isLeader) scheduleActions else null, workCalendar = project!!.workCalendar()
                        )
                        6 -> NotesTab(projectId = projectId, notes = notes, currentUserEmail = auth.currentUser?.email ?: "")
                        7 -> DailyLogTab(
                            projectId = projectId, project = project!!, userMap = userMap, currentUserEmail = auth.currentUser?.email ?: "",
                            phases = schedulePhases.orEmpty(), tasks = tasks, appointments = appointments, logs = dailyLogs
                        )
                        8 -> ScheduleTab(
                            projectId = projectId, project = project!!, tasks = tasks, appointments = appointments,
                            phases = schedulePhases, loadError = scheduleLoadError,
                            // Same rule as the site calendar: the project's leader (or an admin) edits the schedule.
                            actions = if (isLeader) scheduleActions else null,
                            presenting = false, onPresentingChange = { presentingSchedule = it }, logs = dailyLogs
                        )
                    }
                }
            }

            if (showAddMemberDialog) {
                AddMemberDialog(
                    environmentId = environmentId,
                    onDismiss = { showAddMemberDialog = false },
                    onConfirm = { email ->
                        scope.launch {
                            val updatedMembers = project!!.members.toMutableList().apply { add(email) }
                            firestore.collection("projects").document(projectId).update("members" to updatedMembers)
                            showAddMemberDialog = false
                        }
                    }
                )
            }

            if (showAddFolderDialog) {
                AddFolderDialog(
                    onDismiss = { showAddFolderDialog = false },
                    onConfirm = { name ->
                        scope.launch {
                            val newFolder = ProjectFolder(
                                projectId = projectId,
                                name = name,
                                parentFolderId = currentFolderId,
                                createdAt = Clock.System.now().toEpochMilliseconds()
                            )
                            firestore.collection("projects").document(projectId).collection("folders").add(newFolder)
                            showAddFolderDialog = false
                        }
                    }
                )
            }

            if (showAddLinkDialog) {
                AddLinkFileDialog(
                    onDismiss = { showAddLinkDialog = false },
                    onConfirm = { name, url ->
                        scope.launch {
                            val normalizedUrl = if (url.contains("://")) url else "https://$url"
                            val linkFile = ProjectFile(
                                name = name.ifBlank { normalizedUrl },
                                url = normalizedUrl,
                                folderId = currentFolderId,
                                uploadedBy = auth.currentUser?.email ?: "Unknown",
                                uploadedAt = Clock.System.now().toEpochMilliseconds()
                            )
                            firestore.collection("projects").document(projectId).collection("files").add(linkFile.toFirestoreMap())
                            showAddLinkDialog = false
                        }
                    }
                )
            }

            if (showProjectAlertDialog) {
                SendProjectAlertDialog(
                    onDismiss = { showProjectAlertDialog = false },
                    onConfirm = { title, message ->
                        scope.launch {
                            val alert = Broadcast(
                                environmentId = environmentId,
                                projectId = projectId,
                                senderName = userProfile?.name?.ifEmpty { auth.currentUser?.email } ?: "Admin",
                                title = title,
                                message = message,
                                timestamp = Clock.System.now().toEpochMilliseconds()
                            )
                            firestore.collection("broadcasts").add(alert.toFirestoreMap())
                            showProjectAlertDialog = false
                        }
                    }
                )
            }

            if (showEditProjectDialog && project != null) {
                EditProjectDialog(
                    project = project!!,
                    onDismiss = { showEditProjectDialog = false },
                    onConfirm = { edits ->
                        scope.launch {
                            val doc = firestore.collection("projects").document(projectId)
                            doc.update("name" to edits.name)
                            doc.update("description" to edits.description)
                            doc.update("location" to edits.location)
                            doc.update("ownerName" to edits.ownerName)
                            doc.update("ownerPhone" to edits.ownerPhone)
                            doc.update("ownerEmail" to edits.ownerEmail)
                            showEditProjectDialog = false
                        }
                    },
                    onArchiveToggle = {
                        val archive = !(project?.archived ?: false)
                        scope.launch {
                            firestore.collection("projects").document(projectId).update("archived" to archive)
                            showEditProjectDialog = false
                            if (archive) onBack()
                        }
                    },
                    onDeleteRequest = {
                        showEditProjectDialog = false
                        showDeleteProjectDialog = true
                    }
                )
            }

            if (showDeleteProjectDialog && project != null) {
                DeleteProjectDialog(
                    project = project!!,
                    onDismiss = { showDeleteProjectDialog = false },
                    onDeleted = {
                        showDeleteProjectDialog = false
                        onBack()
                    }
                )
            }
        }
    }
}

/**
 * Permanently deletes a project and everything in it (tasks, calendar, files, photos, notes, chat) through the
 * deleteProject Cloud Function, which checks the caller made the project or is an admin. He has to type the
 * project's name first so a real job can't go by accident.
 */
@Composable
fun DeleteProjectDialog(project: Project, onDismiss: () -> Unit, onDeleted: () -> Unit) {
    val scope = rememberCoroutineScope()
    var typed by remember(project.id) { mutableStateOf("") }
    var working by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    // Compare letters and digits only, so punctuation, extra spaces, smart quotes or keyboard autocorrect
    // of things like "(duplicate, ok to remove)" can't keep the button disabled
    fun normalize(s: String) = s.filter { it.isLetterOrDigit() }.lowercase()
    val matches = normalize(project.name).let { it.isNotEmpty() && normalize(typed) == it }

    AlertDialog(
        onDismissRequest = { if (!working) onDismiss() },
        title = { Text(t("Delete Project Permanently")) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(t("This deletes {0} and everything in it: tasks, calendar, files and photos, notes and chat. It can't be undone.", project.name))
                Text(
                    t("If you might need it again, archive it instead."),
                    style = MaterialTheme.typography.labelSmall,
                    color = Color.Gray
                )
                TextField(
                    value = typed,
                    onValueChange = { typed = it; error = null },
                    label = { Text(t("Type the project name to confirm")) },
                    placeholder = { Text(project.name) },
                    singleLine = true,
                    enabled = !working,
                    keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(autoCorrectEnabled = false),
                    supportingText = {
                        if (typed.isNotBlank() && !matches) Text(t("Doesn't match \"{0}\" yet", project.name))
                    },
                    modifier = Modifier.fillMaxWidth()
                )
                if (working) LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                error?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    working = true; error = null
                    scope.launch {
                        val problem = com.djransom.crewsync.util.deleteProjectForever(project.id)
                        working = false
                        if (problem == null) onDeleted() else error = problem
                    }
                },
                enabled = matches && !working,
                colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error)
            ) {
                Text(t("Delete Forever"))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss, enabled = !working) { Text(t("Cancel")) }
        }
    )
}

@Composable
fun SendProjectAlertDialog(onDismiss: () -> Unit, onConfirm: (String, String) -> Unit) {
    var title by remember { mutableStateOf("") }
    var message by remember { mutableStateOf("") }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(t("Project Alert")) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                TextField(value = title, onValueChange = { title = it }, label = { Text(t("Title")) }, modifier = Modifier.fillMaxWidth())
                TextField(value = message, onValueChange = { message = it }, label = { Text(t("Message")) }, modifier = Modifier.fillMaxWidth(), minLines = 3)
            }
        },
        confirmButton = {
            Button(onClick = { onConfirm(title, message) }, enabled = title.isNotBlank() && message.isNotBlank()) {
                Text(t("Send Alert"))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(t("Cancel")) }
        }
    )
}

data class ProjectEdits(
    val name: String,
    val description: String,
    val location: String,
    val ownerName: String,
    val ownerPhone: String,
    val ownerEmail: String
)

@Composable
fun EditProjectDialog(
    project: Project,
    onDismiss: () -> Unit,
    onConfirm: (ProjectEdits) -> Unit,
    onArchiveToggle: () -> Unit = {},
    onDeleteRequest: () -> Unit = {}
) {
    var name by remember(project.id) { mutableStateOf(project.name) }
    var description by remember(project.id) { mutableStateOf(project.description) }
    var location by remember(project.id) { mutableStateOf(project.location) }
    var ownerName by remember(project.id) { mutableStateOf(project.ownerName) }
    var ownerPhone by remember(project.id) { mutableStateOf(project.ownerPhone) }
    var ownerEmail by remember(project.id) { mutableStateOf(project.ownerEmail) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(t("Edit Project")) },
        text = {
            Column(
                verticalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.verticalScroll(rememberScrollState())
            ) {
                TextField(value = name, onValueChange = { name = it }, label = { Text(t("Project Name")) }, modifier = Modifier.fillMaxWidth())
                TextField(value = description, onValueChange = { description = it }, label = { Text(t("Description")) }, modifier = Modifier.fillMaxWidth())
                TextField(
                    value = location,
                    onValueChange = { location = it },
                    label = { Text(t("Job Site Address")) },
                    placeholder = { Text(t("e.g. 123 Main St, Nashville, TN 37201")) },
                    modifier = Modifier.fillMaxWidth()
                )
                Text(
                    t("A full street address gets the most accurate local weather on the dashboard."),
                    style = MaterialTheme.typography.labelSmall,
                    color = Color.Gray
                )

                HorizontalDivider(modifier = Modifier.padding(vertical = 4.dp))
                Text(t("Property Owner"), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                TextField(value = ownerName, onValueChange = { ownerName = it }, label = { Text(t("Owner Name")) }, modifier = Modifier.fillMaxWidth())
                TextField(value = ownerPhone, onValueChange = { ownerPhone = it }, label = { Text(t("Owner Phone")) }, modifier = Modifier.fillMaxWidth())
                TextField(value = ownerEmail, onValueChange = { ownerEmail = it }, label = { Text(t("Owner Email")) }, modifier = Modifier.fillMaxWidth())

                HorizontalDivider(modifier = Modifier.padding(vertical = 4.dp))
                Text(t("Manage Project"), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                Text(
                    if (project.archived) t("This project is archived. Restore it to put it back on the dashboard.")
                    else t("Archiving hides the project from the dashboard but keeps everything in it. You can restore it any time."),
                    style = MaterialTheme.typography.labelSmall,
                    color = Color.Gray
                )
                OutlinedButton(onClick = onArchiveToggle, modifier = Modifier.fillMaxWidth()) {
                    Text(if (project.archived) t("Restore Project") else t("Archive Project"))
                }
                TextButton(
                    onClick = onDeleteRequest,
                    modifier = Modifier.fillMaxWidth(),
                    colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error)
                ) {
                    Text(t("Delete Project Permanently…"))
                }
            }
        },
        confirmButton = {
            Button(
                onClick = { onConfirm(ProjectEdits(name, description, location, ownerName, ownerPhone, ownerEmail)) },
                enabled = name.isNotBlank()
            ) {
                Text(t("Save"))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(t("Cancel")) }
        }
    )
}

@Composable
fun TeamTab(projectId: String, members: List<String>, userMap: Map<String, String>, isLeader: Boolean, onAddMember: () -> Unit, onMemberClick: (String) -> Unit) {
    val firestore = Firebase.firestore
    val scope = rememberCoroutineScope()

    Column(modifier = Modifier.fillMaxSize()) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(16.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(t("Team Members"), style = MaterialTheme.typography.titleMedium)
            if (isLeader) {
                IconButton(onClick = onAddMember) {
                    Icon(Icons.Default.Add, contentDescription = t("Add Member"))
                }
            }
        }
        LazyColumn {
            items(members) { memberEmail ->
                val displayName = userMap[memberEmail] ?: memberEmail
                ListItem(
                    headlineContent = { Text(displayName) },
                    leadingContent = { Icon(Icons.Default.Person, contentDescription = null) },
                    modifier = Modifier.clickable { onMemberClick(memberEmail) },
                    supportingContent = { 
                        if (displayName != memberEmail) Text(memberEmail)
                        else Text(t("Tap to chat"))
                    },
                    trailingContent = {
                        if (isLeader) {
                            IconButton(onClick = {
                                scope.launch {
                                    val newList = members.filter { it != memberEmail }
                                    firestore.collection("projects").document(projectId).update("members" to newList)
                                }
                            }) {
                                Icon(Icons.Default.Delete, contentDescription = t("Remove"), tint = MaterialTheme.colorScheme.error)
                            }
                        }
                    }
                )
            }
        }
    }
}

@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
fun FilesTab(
    files: List<ProjectFile>,
    folders: List<ProjectFolder>,
    currentFolderId: String?,
    isUploading: Boolean,
    isLeader: Boolean,
    onUpload: () -> Unit,
    onTakeCamera: () -> Unit,
    onAddFolder: () -> Unit,
    onAddLink: () -> Unit,
    onFolderClick: (String?) -> Unit,
    onRecolorFolder: (ProjectFolder, String) -> Unit,
    onMarkupClick: (String, String, String) -> Unit,
    onDeleteClick: (ProjectFile) -> Unit
) {
    val currentFolders = folders.filter { it.parentFolderId == currentFolderId }
    val currentFiles = files.filter { it.folderId == currentFolderId }
    var isGalleryView by remember { mutableStateOf(false) }
    var fullScreenImage by remember { mutableStateOf<ProjectFile?>(null) }
    var folderToRecolor by remember { mutableStateOf<ProjectFolder?>(null) }
    val filesScope = rememberCoroutineScope()
    var sharingFileId by remember { mutableStateOf<String?>(null) }
    var shareFailed by remember { mutableStateOf(false) }
    // Picking several files to send in one email. The picks stay while moving between folders,
    // so a report from Daily Reports and photos from Photos can go out together.
    var selecting by remember { mutableStateOf(false) }
    var selectedIds by remember { mutableStateOf(setOf<String>()) }
    var sendingBatch by remember { mutableStateOf(false) }
    val selectedFiles = files.filter { it.id in selectedIds }
    fun toggle(file: ProjectFile) {
        selectedIds = if (file.id in selectedIds) selectedIds - file.id else selectedIds + file.id
        if (selectedIds.isNotEmpty()) selecting = true
    }
    fun attachName(file: ProjectFile): String {
        val ext = file.name.substringAfterLast('.', "")
        return if (ext.isEmpty()) file.name else attachmentFileName(file.name, ext)
    }
    fun sendSelected() {
        val picked = selectedFiles
        if (picked.isEmpty()) return
        sendingBatch = true
        filesScope.launch {
            val subject = if (picked.size == 1) picked[0].name.substringBeforeLast('.') else t("{0} files", picked.size)
            val sent = shareFileCopies(picked.map { it.url to attachName(it) }, subject, "")
            sendingBatch = false
            if (sent) { selectedIds = emptySet(); selecting = false } else shareFailed = true
        }
    }

    folderToRecolor?.let { folder ->
        FolderColorPickerDialog(
            onDismiss = { folderToRecolor = null },
            onColorSelected = { hex ->
                onRecolorFolder(folder, hex)
                folderToRecolor = null
            }
        )
    }

    Column(modifier = Modifier.fillMaxSize()) {
        if (selecting) {
            Surface(color = MaterialTheme.colorScheme.secondaryContainer, modifier = Modifier.fillMaxWidth()) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    IconButton(onClick = { selecting = false; selectedIds = emptySet() }) {
                        Icon(Icons.Default.Close, contentDescription = t("Cancel"))
                    }
                    Text(
                        if (selectedIds.isEmpty()) t("Tap files to pick them") else t("{0} selected", selectedIds.size),
                        style = MaterialTheme.typography.titleSmall,
                        modifier = Modifier.weight(1f)
                    )
                    if (sendingBatch) CircularProgressIndicator(modifier = Modifier.size(22.dp), strokeWidth = 2.dp)
                    else Button(onClick = { sendSelected() }, enabled = selectedIds.isNotEmpty()) {
                        Icon(Icons.Default.Send, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(t("Send"))
                    }
                }
            }
        }
        Row(
            modifier = Modifier.fillMaxWidth().padding(16.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
                if (currentFolderId != null) {
                    IconButton(onClick = { 
                        val parent = folders.find { it.id == currentFolderId }?.parentFolderId
                        onFolderClick(parent)
                    }) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = t("Up"))
                    }
                }
                Text(
                    text = if (currentFolderId == null) t("Project Files") else folders.find { it.id == currentFolderId }?.name ?: t("Folder"),
                    style = MaterialTheme.typography.titleMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            
            Row(verticalAlignment = Alignment.CenterVertically) {
                // Pick several files to send in one email (long-press a file does the same).
                if (!selecting && currentFiles.isNotEmpty()) {
                    IconButton(onClick = { selecting = true }) {
                        Icon(Icons.Default.CheckCircle, contentDescription = t("Select files to send"))
                    }
                }
                IconButton(onClick = { isGalleryView = !isGalleryView }) {
                    Icon(
                        if (isGalleryView) Icons.AutoMirrored.Filled.List else Icons.Default.Menu, 
                        contentDescription = t("Toggle View")
                    )
                }
                if (isLeader) {
                    if (isUploading) {
                        CircularProgressIndicator(modifier = Modifier.size(24.dp))
                    } else {
                        IconButton(onClick = onAddFolder) {
                            Icon(Icons.Default.Add, contentDescription = t("New Folder"))
                        }
                        IconButton(onClick = onAddLink) {
                            Icon(Icons.Default.Star, contentDescription = t("Add Link"))
                        }
                        IconButton(onClick = onTakeCamera) {
                            Icon(Icons.Default.Info, contentDescription = t("Camera"))
                        }
                        IconButton(onClick = onUpload) {
                            Icon(Icons.Default.Add, contentDescription = t("Upload File"))
                        }
                    }
                }
            }
        }

        if (isGalleryView) {
            LazyVerticalGrid(
                columns = GridCells.Adaptive(minSize = 120.dp),
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(16.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                items(currentFolders, key = { it.id }) { folder ->
                    val folderColor = folder.color?.let { Color(parseColor(it)) } ?: MaterialTheme.colorScheme.primary
                    Card(
                        modifier = Modifier.aspectRatio(1f).combinedClickable(
                            onClick = { onFolderClick(folder.id) },
                            onLongClick = { folderToRecolor = folder }
                        )
                    ) {
                        Column(
                            modifier = Modifier.fillMaxSize(),
                            verticalArrangement = Arrangement.Center,
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            FolderIcon(tint = folderColor, modifier = Modifier.size(48.dp))
                            Text(folder.name, style = MaterialTheme.typography.labelMedium, textAlign = TextAlign.Center)
                        }
                    }
                }
                items(currentFiles, key = { it.id }) { file ->
                    val isImage = file.name.lowercase().let { it.endsWith(".jpg") || it.endsWith(".jpeg") || it.endsWith(".png") }
                    val picked = file.id in selectedIds
                    Card(
                        modifier = Modifier.aspectRatio(1f).combinedClickable(
                            onClick = {
                                if (selecting) toggle(file)
                                else if (isImage) fullScreenImage = file
                                else openUrl(file.url)
                            },
                            onLongClick = { toggle(file) }
                        ).then(if (picked) Modifier.border(3.dp, MaterialTheme.colorScheme.primary, RoundedCornerShape(12.dp)) else Modifier)
                    ) {
                        Box(modifier = Modifier.fillMaxSize()) {
                            if (selecting) {
                                Checkbox(
                                    checked = picked, onCheckedChange = { toggle(file) },
                                    modifier = Modifier.align(Alignment.TopStart).zIndex(1f).background(Color.White.copy(alpha = 0.8f), CircleShape)
                                )
                            }
                            if (isImage) {
                                AsyncImage(
                                    model = file.url,
                                    contentDescription = file.name,
                                    modifier = Modifier.fillMaxSize(),
                                    contentScale = ContentScale.Crop
                                )
                            } else {
                                Column(
                                    modifier = Modifier.fillMaxSize().padding(8.dp),
                                    verticalArrangement = Arrangement.Center,
                                    horizontalAlignment = Alignment.CenterHorizontally
                                ) {
                                    Icon(
                                        if (file.name.lowercase().endsWith(".pdf")) Icons.Default.Info else Icons.Default.DateRange,
                                        null,
                                        modifier = Modifier.size(32.dp)
                                    )
                                    Text(file.name, style = MaterialTheme.typography.labelSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                }
                            }
                            
                            IconButton(
                                onClick = { onMarkupClick(file.url, file.name, file.id) },
                                modifier = Modifier.align(Alignment.TopEnd).size(32.dp).background(Color.Black.copy(alpha = 0.5f), CircleShape).padding(4.dp)
                            ) {
                                Icon(Icons.Default.Edit, null, tint = Color.White, modifier = Modifier.size(16.dp))
                            }
                        }
                    }
                }
            }
        } else {
            LazyColumn {
                items(currentFolders, key = { it.id }) { folder ->
                    val folderColor = folder.color?.let { Color(parseColor(it)) } ?: MaterialTheme.colorScheme.primary
                    ListItem(
                        headlineContent = { Text(folder.name, fontWeight = FontWeight.Bold) },
                        leadingContent = { FolderIcon(tint = folderColor, modifier = Modifier.size(24.dp)) },
                        modifier = Modifier.combinedClickable(
                            onClick = { onFolderClick(folder.id) },
                            onLongClick = { folderToRecolor = folder }
                        )
                    )
                }
                
                if (currentFiles.isEmpty() && currentFolders.isEmpty()) {
                    item { Text(t("No items in this folder."), modifier = Modifier.padding(16.dp)) }
                } else {
                    items(currentFiles, key = { it.id }) { file ->
                        ListItem(
                            modifier = Modifier.combinedClickable(
                                onClick = { if (selecting) toggle(file) },
                                onLongClick = { toggle(file) }
                            ),
                            headlineContent = { Text(file.name) },
                            supportingContent = { Text(t("By {0}", file.uploadedBy)) },
                            leadingContent = { 
                                val isImage = file.name.lowercase().let { it.endsWith(".jpg") || it.endsWith(".jpeg") || it.endsWith(".png") }
                                if (selecting) {
                                    Checkbox(checked = file.id in selectedIds, onCheckedChange = { toggle(file) })
                                } else if (isImage) {
                                    AsyncImage(
                                        model = file.url,
                                        contentDescription = null,
                                        modifier = Modifier.size(40.dp).clip(RoundedCornerShape(4.dp)),
                                        contentScale = ContentScale.Crop
                                    )
                                } else {
                                    Icon(Icons.Default.Info, contentDescription = null)
                                }
                            },
                            trailingContent = {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    TextButton(onClick = { onMarkupClick(file.url, file.name, file.id) }) {
                                        Text(t("Markup"))
                                    }
                                    TextButton(onClick = {
                                        val isImage = file.name.lowercase().let { it.endsWith(".jpg") || it.endsWith(".jpeg") || it.endsWith(".png") }
                                        if (isImage) fullScreenImage = file
                                        else openUrl(file.url)
                                    }) {
                                        Text(t("Open"))
                                    }
                                    TextButton(onClick = { downloadFile(file.url, file.name) }) {
                                        Text(t("Download"))
                                    }
                                    // Sends a copy of the file itself (attachment), not a link to it.
                                    IconButton(
                                        onClick = {
                                            sharingFileId = file.id
                                            filesScope.launch {
                                                val ext = file.name.substringAfterLast('.', "")
                                                val name = if (ext.isEmpty()) file.name else attachmentFileName(file.name, ext)
                                                val sent = shareFileCopy(file.url, name, file.name.substringBeforeLast('.'), "")
                                                sharingFileId = null
                                                if (!sent) shareFailed = true
                                            }
                                        },
                                        enabled = sharingFileId == null
                                    ) {
                                        if (sharingFileId == file.id) CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                                        else Icon(Icons.Default.Send, contentDescription = t("Share \"{0}\"", file.name), modifier = Modifier.size(20.dp))
                                    }
                                    if (isLeader) {
                                        IconButton(onClick = { onDeleteClick(file) }) {
                                            Icon(
                                                Icons.Default.Delete, 
                                                contentDescription = t("Delete"), 
                                                tint = MaterialTheme.colorScheme.error,
                                                modifier = Modifier.size(20.dp)
                                            )
                                        }
                                    }
                                }
                            }
                        )
                    }
                }
            }
        }
    }

    if (shareFailed) {
        AlertDialog(
            onDismissRequest = { shareFailed = false },
            text = { Text(t("Couldn't get the file to send - check the connection and try again.")) },
            confirmButton = { TextButton(onClick = { shareFailed = false }) { Text(t("OK")) } }
        )
    }

    if (fullScreenImage != null) {
        FullScreenImageDialog(
            file = fullScreenImage!!,
            onDismiss = { fullScreenImage = null },
            onMarkup = { 
                onMarkupClick(fullScreenImage!!.url, fullScreenImage!!.name, fullScreenImage!!.id)
                fullScreenImage = null
            }
        )
    }
}

// Custom-drawn instead of Icons.Default.Folder: pulling in material-icons-extended
// (needed for a "Folder" icon - it isn't in the core set) crashes the Kotlin/JS
// compiler backend (JsIntrinsics.getInternalFunction: "List has more than one
// element"), breaking the web build. A couple of drawRoundRect calls avoids the
// dependency entirely and works identically on every target.
@Composable
fun FolderIcon(tint: Color, modifier: Modifier = Modifier) {
    Canvas(modifier = modifier) {
        val w = size.width
        val h = size.height
        val tabHeight = h * 0.22f
        val corner = w * 0.08f
        drawRoundRect(
            color = tint,
            topLeft = Offset(0f, 0f),
            size = Size(w * 0.45f, tabHeight * 1.8f),
            cornerRadius = CornerRadius(corner, corner)
        )
        drawRoundRect(
            color = tint,
            topLeft = Offset(0f, tabHeight),
            size = Size(w, h - tabHeight),
            cornerRadius = CornerRadius(corner, corner)
        )
    }
}

@Composable
fun FolderColorPickerDialog(onDismiss: () -> Unit, onColorSelected: (String) -> Unit) {
    val colors = listOf("#FFFFFF", "#FFCDD2", "#C8E6C9", "#BBDEFB", "#FFF9C4", "#E1BEE7", "#F5F5F5", "#212121", "#38BDF8", "#EF4444", "#F59E0B", "#10B981")

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(t("Folder Color")) },
        text = {
            Row(
                modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                colors.forEach { hex ->
                    Box(
                        modifier = Modifier
                            .size(32.dp)
                            .clip(CircleShape)
                            .background(Color(parseColor(hex)))
                            .border(width = 1.dp, color = Color.LightGray, shape = CircleShape)
                            .clickable { onColorSelected(hex) }
                    )
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text(t("Cancel")) }
        }
    )
}

@Composable
fun FullScreenImageDialog(file: ProjectFile, onDismiss: () -> Unit, onMarkup: () -> Unit) {
    androidx.compose.ui.window.Dialog(
        onDismissRequest = onDismiss,
        properties = androidx.compose.ui.window.DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Box(modifier = Modifier.fillMaxSize().background(Color.Black)) {
            AsyncImage(
                model = file.url,
                contentDescription = file.name,
                modifier = Modifier.fillMaxSize(),
                contentScale = ContentScale.Fit
            )
            
            Row(
                modifier = Modifier.fillMaxWidth().padding(16.dp).align(Alignment.TopStart),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(onClick = onDismiss, modifier = Modifier.background(Color.Black.copy(alpha = 0.5f), CircleShape)) {
                    Icon(Icons.Default.Close, null, tint = Color.White)
                }
                Button(onClick = onMarkup) {
                    Icon(Icons.Default.Edit, null)
                    Spacer(Modifier.width(8.dp))
                    Text(t("Markup"))
                }
            }
            
            Text(
                text = file.name,
                color = Color.White,
                modifier = Modifier.align(Alignment.BottomCenter).padding(24.dp),
                style = MaterialTheme.typography.bodyMedium
            )
        }
    }
}

@Composable
fun AddFolderDialog(onDismiss: () -> Unit, onConfirm: (String) -> Unit) {
    var name by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(t("New Folder")) },
        text = {
            TextField(value = name, onValueChange = { name = it }, label = { Text(t("Folder Name")) }, modifier = Modifier.fillMaxWidth())
        },
        confirmButton = {
            Button(onClick = { onConfirm(name) }, enabled = name.isNotBlank()) { Text(t("Create")) }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(t("Cancel")) }
        }
    )
}

@Composable
fun AddLinkFileDialog(onDismiss: () -> Unit, onConfirm: (name: String, url: String) -> Unit) {
    var name by remember { mutableStateOf("") }
    var url by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(t("Add Link")) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                TextField(value = url, onValueChange = { url = it }, label = { Text(t("URL")) }, placeholder = { Text(t("e.g. airbnb.com/rooms/123")) }, modifier = Modifier.fillMaxWidth())
                TextField(value = name, onValueChange = { name = it }, label = { Text(t("Name (optional)")) }, placeholder = { Text(t("e.g. Beach house listing")) }, modifier = Modifier.fillMaxWidth())
            }
        },
        confirmButton = {
            Button(onClick = { onConfirm(name, url) }, enabled = url.isNotBlank()) { Text(t("Add Link")) }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(t("Cancel")) }
        }
    )
}

@Composable
fun AddMemberDialog(environmentId: String, onDismiss: () -> Unit, onConfirm: (String) -> Unit) {
    val firestore = Firebase.firestore
    var email by remember { mutableStateOf("") }

    val masterContacts by firestore.collection("contacts")
        .where { "environmentId" equalTo environmentId }
        .snapshots
        .map { snapshot -> 
            snapshot.documents.mapNotNull { 
                try {
                    it.data<Contact>() 
                } catch (e: Exception) { null }
            }
        }
        .catch { emit(emptyList()) }
        .collectAsState(initial = emptyList())

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(t("Add Team Member")) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                TextField(
                    value = email,
                    onValueChange = { email = it },
                    label = { Text(t("Email Address")) },
                    modifier = Modifier.fillMaxWidth()
                )
                
                if (masterContacts.isNotEmpty()) {
                    Text(t("Or pick from Master List:"), style = MaterialTheme.typography.labelSmall)
                    LazyColumn(modifier = Modifier.heightIn(max = 200.dp)) {
                        items(masterContacts) { contact ->
                            ListItem(
                                headlineContent = { Text(contact.name) },
                                supportingContent = { Text(contact.email) },
                                modifier = Modifier.clickable { email = contact.email }
                            )
                        }
                    }
                }
            }
        },
        confirmButton = {
            Button(onClick = { onConfirm(email) }, enabled = email.isNotBlank()) { Text(t("Add")) }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(t("Cancel")) }
        }
    )
}
