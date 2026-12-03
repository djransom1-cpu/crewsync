package com.djransom.crewsync.ui.screens

import com.djransom.crewsync.i18n.t
import com.djransom.crewsync.i18n.numericDate
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.unit.toSize
import androidx.compose.ui.zIndex
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import com.djransom.crewsync.data.model.*
import com.djransom.crewsync.util.*
import kotlinx.datetime.*
import kotlin.time.Clock

/** The home cards in the order the project saved them, with the cards added since that order was
 * stored tacked on (Notes, Daily Log, Schedule at the end; Radar at the front, where the big
 * screen wants it). The same list drives the layout and the move/drag handlers, so an index in
 * one is an index in the other. */
fun homeCardOrder(project: Project): List<String> {
    var order = project.cardOrder
    if ("Notes" !in order) order = order + "Notes"
    if ("Daily Log" !in order) order = order + "Daily Log"
    if ("Schedule" !in order) order = order + "Schedule"
    if ("Radar" !in order) order = listOf("Radar") + order
    return order
}

@Composable
fun ProjectHomeScreen(
    project: Project,
    tasks: List<Task>,
    appointments: List<Appointment>,
    messages: List<ChatMessage>,
    files: List<ProjectFile>,
    notes: List<Note>,
    dailyLogs: List<DailyLog> = emptyList(),
    phases: List<SchedulePhase> = emptyList(),
    userMap: Map<String, String>,
    userPicMap: Map<String, String?>,
    onMoveCard: (String, Int) -> Unit,
    onResizeCard: (String, String) -> Unit,
    onNavigateToTab: (Int) -> Unit
) {
    // Radar only lives on the desktop; everywhere else it drops out of the flow.
    val cardOrder = homeCardOrder(project).filter { it != "Radar" || hasRadarCard }
    // Half-width by default for the short cards (the Dec 2026 layout); a size the project has saved wins.
    val defaultSizes = mapOf("Tasks" to "Small", "Calendar" to "Small", "Team" to "Small", "Files" to "Small", "Notes" to "Small")
    val cardSizes = defaultSizes + project.cardSizes

    // Drag and drop: where each card sits on screen (window coordinates), which one is being
    // dragged, how far it has moved, and where the pointer is - the card under the pointer when
    // it's let go is where the dragged card lands.
    val cardBounds = remember { mutableStateMapOf<String, Rect>() }
    var dragging by remember { mutableStateOf<String?>(null) }
    var dragOffset by remember { mutableStateOf(Offset.Zero) }
    var pointer by remember { mutableStateOf(Offset.Zero) }
    // Where the grid sits in the window, so a dropped Radar card can tell the left half from the right.
    var gridBounds by remember { mutableStateOf(Rect.Zero) }
    val latestResize by rememberUpdatedState(onResizeCard)
    // For each card, the first card of the row it sits in on screen ("Radar" for the cards beside
    // the Radar card). Radar dropped on a card starts that card's row rather than slotting in after
    // the cards to its left, so dropping it on the top-right card puts it at the top.
    val rowStartOf = remember { mutableMapOf<String, String>() }
    fun targetUnder(d: String?) = d?.let { cardBounds.entries.firstOrNull { e -> e.key != it && e.value.contains(pointer) }?.key }
    val dropTarget = targetUnder(dragging)
    // Always the newest order and move handler, even when called from a drag that began on an
    // earlier screen state (gesture handlers outlive recompositions).
    val latestOrder by rememberUpdatedState(cardOrder)
    val latestMove by rememberUpdatedState(onMoveCard)
    fun endDrag() {
        val from = dragging
        val to = targetUnder(from)   // worked out at drop time, not from an old snapshot
        dragging = null; dragOffset = Offset.Zero
        // The Radar card on the wide layout sits to one side; dropping it in the left or right half picks the side.
        if (from == "Radar" && gridBounds != Rect.Zero) {
            val side = if (pointer.x > gridBounds.center.x) "Right" else "Left"
            latestResize("Radar", side)
        }
        if (from != null && to != null) {
            val landOn = if (from == "Radar") rowStartOf[to] ?: to else to
            var delta = latestOrder.indexOf(landOn) - latestOrder.indexOf(from)
            // Moving down, Radar goes just ahead of the row's first card so it starts that row.
            if (from == "Radar" && delta > 0) delta -= 1
            if (delta != 0) latestMove(from, delta)
        }
    }

    @Composable
    fun cardBody(cardId: String, modifier: Modifier = Modifier) {
        val isDragged = dragging == cardId
        Box(
            modifier = modifier
                .onGloballyPositioned { c -> cardBounds[cardId] = Rect(c.positionInWindow(), c.size.toSize()) }
                .zIndex(if (isDragged) 2f else 0f)
                .graphicsLayer {
                    if (isDragged) { translationX = dragOffset.x; translationY = dragOffset.y; alpha = 0.9f; shadowElevation = 24f }
                }
        ) {
            HomeCardWrapper(
                title = t(cardId),
                size = cardSizes[cardId] ?: "Large",
                onMoveUp = { onMoveCard(cardId, -1) },
                onMoveDown = { onMoveCard(cardId, 1) },
                onResize = { newSize -> onResizeCard(cardId, newSize) },
                isFirst = cardId == cardOrder.first(),
                isLast = cardId == cardOrder.last(),
                isDropTarget = dropTarget == cardId,
                onDragStart = { start -> dragging = cardId; dragOffset = Offset.Zero; pointer = start },
                onDrag = { by -> dragOffset += by; pointer += by },
                onDragEnd = { endDrag() },
                onHeaderClick = {
                    val index = when(cardId) {
                        "Calendar" -> 5
                        "Tasks" -> 4
                        "Chat" -> 3
                        "Team" -> 1
                        "Files" -> 2
                        "Notes" -> 6
                        "Daily Log" -> 7
                        "Schedule" -> 8
                        else -> 0
                    }
                    onNavigateToTab(index)
                }
            ) {
                when (cardId) {
                    "Weather" -> WeatherCard(project.location)
                    "Radar" -> RadarCard(project.location, dailyLogs)
                    "Calendar" -> CalendarSummaryCard(appointments, tasks)
                    "Tasks" -> TasksSummaryCard(tasks)
                    "Chat" -> ChatSummaryCard(messages, userMap, userPicMap)
                    "Team" -> TeamSummaryCard(project.members, userPicMap)
                    "Files" -> FilesSummaryCard(files)
                    "Notes" -> NotesSummaryCard(notes)
                    "Daily Log" -> DailyLogSummaryCard(dailyLogs, userMap)
                    "Schedule" -> ScheduleSummaryCard(project, phases, tasks, appointments)
                }
            }
        }
    }

    // The grid picks its column count from the width: 2 on a phone, 3 on a laptop, 4-5 on a big
    // monitor, so a 40" screen isn't two 900 px cards. "Large" cards span two columns, "Small" one.
    // Laid out as rows rather than a lazy grid so the cards in a row share a height.
    BoxWithConstraints(modifier = Modifier.fillMaxSize().onGloballyPositioned { gridBounds = Rect(it.positionInWindow(), it.size.toSize()) }) {
        val columns = (maxWidth / 360.dp).toInt().coerceIn(2, 5)
        val gap = 16.dp

        // On a wide screen the Radar card stands two columns wide and two rows tall, on the left or
        // the right (dropping it in that half picks the side; saved as its "size"), with the cards
        // that follow it in the order packed in two rows beside it. Cards ahead of it in the order
        // sit in full rows above. Narrower, it's an ordinary Large card in the flow.
        val radarAside = hasRadarCard && "Radar" in cardOrder && columns >= 4
        val radarRight = cardSizes["Radar"] == "Right"
        fun spanOf(id: String) = if (id == "Radar" || (cardSizes[id] ?: "Large") == "Large") minOf(2, columns) else 1
        // Pack cards into rows: a Large card takes 2 column units (never more than the row), Small takes 1.
        fun pack(ids: List<String>, width: Int, maxRows: Int = Int.MAX_VALUE): Pair<List<List<Pair<String, Int>>>, List<String>> {
            val rows = mutableListOf<MutableList<Pair<String, Int>>>()
            var used = 0
            var i = 0
            while (i < ids.size) {
                val id = ids[i]
                val span = minOf(spanOf(id), width)
                if (rows.isEmpty() || used + span > width) {
                    if (rows.size >= maxRows) break
                    rows += mutableListOf(id to span); used = span
                } else { rows.last() += id to span; used += span }
                i++
            }
            return rows to ids.drop(i)
        }
        val radarAt = cardOrder.indexOf("Radar")
        val above = if (radarAside) pack(cardOrder.take(radarAt), columns).first else emptyList()
        val (besideRadar, rest) = if (radarAside) pack(cardOrder.drop(radarAt + 1), columns - 2, maxRows = 2) else (emptyList<List<Pair<String, Int>>>() to cardOrder)
        val rows = pack(rest, columns).first
        rowStartOf.clear()
        (above + rows).forEach { row -> row.forEach { (id, _) -> rowStartOf[id] = row.first().first } }
        besideRadar.forEach { row -> row.forEach { (id, _) -> rowStartOf[id] = "Radar" } }

        @Composable
        fun packedRow(row: List<Pair<String, Int>>, width: Int) {
            Row(
                modifier = Modifier.fillMaxWidth().height(IntrinsicSize.Max),
                horizontalArrangement = Arrangement.spacedBy(gap)
            ) {
                row.forEach { (id, span) -> cardBody(id, Modifier.weight(span.toFloat()).fillMaxHeight()) }
                val filler = width - row.sumOf { it.second }
                if (filler > 0) Spacer(modifier = Modifier.weight(filler.toFloat()))
            }
        }

        Column(
            modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(gap)
        ) {
            Column {
                Text(
                    text = project.name,
                    style = MaterialTheme.typography.headlineMedium,
                    color = MaterialTheme.colorScheme.primary,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    text = if (project.location.isNotBlank()) t("Project Dashboard • {0}", project.location) else t("Project Dashboard"),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                val ownerLine = listOfNotNull(
                    project.ownerName.takeIf { it.isNotBlank() },
                    project.ownerPhone.takeIf { it.isNotBlank() },
                    project.ownerEmail.takeIf { it.isNotBlank() }
                ).joinToString(" • ")
                if (ownerLine.isNotBlank()) {
                    Text(
                        text = t("Owner: {0}", ownerLine),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            if (radarAside) {
                above.forEach { row -> packedRow(row, columns) }
                Row(
                    modifier = Modifier.fillMaxWidth().height(IntrinsicSize.Max),
                    horizontalArrangement = Arrangement.spacedBy(gap)
                ) {
                    if (!radarRight) cardBody("Radar", Modifier.weight(2f).fillMaxHeight())
                    Column(modifier = Modifier.weight((columns - 2).toFloat()), verticalArrangement = Arrangement.spacedBy(gap)) {
                        besideRadar.forEach { row -> packedRow(row, columns - 2) }
                    }
                    if (radarRight) cardBody("Radar", Modifier.weight(2f).fillMaxHeight())
                }
            }
            rows.forEach { row -> packedRow(row, columns) }
            Spacer(modifier = Modifier.height(32.dp))
        }
    }
}

@Composable
fun HomeCardWrapper(
    title: String,
    size: String,
    onMoveUp: () -> Unit,
    onMoveDown: () -> Unit,
    onResize: (String) -> Unit,
    isFirst: Boolean,
    isLast: Boolean,
    isDropTarget: Boolean = false,
    onDragStart: (Offset) -> Unit = {},
    onDrag: (Offset) -> Unit = {},
    onDragEnd: () -> Unit = {},
    onHeaderClick: () -> Unit,
    content: @Composable () -> Unit
) {
    // The pointer handlers below are set up once per card and live across recompositions, so they
    // call through these to reach the current callbacks instead of the ones from the first frame.
    val dragStart by rememberUpdatedState(onDragStart)
    val dragBy by rememberUpdatedState(onDrag)
    val dragEnd by rememberUpdatedState(onDragEnd)
    // White card on the tinted page, soft shadow, small-caps label as the header (the Dec 2026 slate look).
    // A navy outline marks the card a dragged one is about to land on.
    val outline = MaterialTheme.colorScheme.primary
    Card(
        modifier = Modifier.fillMaxWidth().fillMaxHeight()
            .then(if (isDropTarget) Modifier.border(2.dp, outline, CardDefaults.shape) else Modifier),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        elevation = CardDefaults.cardElevation(defaultElevation = 1.dp)
    ) {
        Column {
            // Window-relative position of the header, so drag positions can be reported in window coordinates.
            var headerOrigin by remember { mutableStateOf(Offset.Zero) }
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .onGloballyPositioned { headerOrigin = it.positionInWindow() }
                    .clickable { onHeaderClick() }
                    // Press and hold anywhere on the header to pick the card up (touch or mouse)...
                    .pointerInput(Unit) {
                        detectDragGesturesAfterLongPress(
                            onDragStart = { dragStart(headerOrigin + it) },
                            onDrag = { change, by -> change.consume(); dragBy(by) },
                            onDragEnd = { dragEnd() },
                            onDragCancel = { dragEnd() }
                        )
                    }
                    .padding(start = 4.dp, end = 8.dp, top = 10.dp, bottom = 0.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                val quiet = MaterialTheme.colorScheme.outline
                Row(verticalAlignment = Alignment.CenterVertically) {
                    // ...or grab the handle and drag straight away.
                    Icon(
                        Icons.Default.DragIndicator,
                        contentDescription = t("Drag to move"),
                        modifier = Modifier.size(18.dp)
                            .pointerInput(Unit) {
                                detectDragGestures(
                                    onDragStart = { dragStart(headerOrigin + it) },
                                    onDrag = { change, by -> change.consume(); dragBy(by) },
                                    onDragEnd = { dragEnd() },
                                    onDragCancel = { dragEnd() }
                                )
                            },
                        tint = quiet
                    )
                    Spacer(Modifier.width(4.dp))
                    Text(
                        text = title.uppercase(),
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        letterSpacing = androidx.compose.ui.unit.TextUnit(0.6f, androidx.compose.ui.unit.TextUnitType.Sp)
                    )
                }
                // Resize / move controls stay quiet (outline grey) so the label reads clean
                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = { onResize(if (size == "Large") "Small" else "Large") }, modifier = Modifier.size(28.dp)) {
                        Icon(
                            Icons.Default.Build, 
                            contentDescription = t("Resize"), 
                            modifier = Modifier.size(14.dp),
                            tint = quiet
                        )
                    }
                    if (!isFirst) {
                        IconButton(onClick = onMoveUp, modifier = Modifier.size(28.dp)) {
                            Icon(Icons.Default.KeyboardArrowUp, contentDescription = t("Move up"), modifier = Modifier.size(16.dp), tint = quiet)
                        }
                    }
                    if (!isLast) {
                        IconButton(onClick = onMoveDown, modifier = Modifier.size(28.dp)) {
                            Icon(Icons.Default.KeyboardArrowDown, contentDescription = t("Move down"), modifier = Modifier.size(16.dp), tint = quiet)
                        }
                    }
                }
            }
            Box(modifier = Modifier.padding(12.dp)) {
                content()
            }
        }
    }
}

/** The NWS radar loop for the station that covers the job site, with the day's logged readings under it. */
@Composable
fun RadarCard(location: String, dailyLogs: List<DailyLog>) {
    var station by remember(location) { mutableStateOf<String?>(null) }
    var looked by remember(location) { mutableStateOf(false) }
    LaunchedEffect(location) {
        station = fetchRadarStation(location)
        looked = true
    }
    Column(modifier = Modifier.fillMaxHeight(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Box(
            modifier = Modifier.fillMaxWidth().weight(1f, fill = true).heightIn(min = 300.dp)
                .clip(MaterialTheme.shapes.medium)
        ) {
            when {
                location.isBlank() -> Text(t("No project address set."), style = MaterialTheme.typography.bodyMedium, color = Color.Gray)
                station != null -> RadarLoop(radarLoopUrl(station!!), Modifier.fillMaxSize())
                looked -> Text(t("Weather unavailable for this address."), style = MaterialTheme.typography.bodyMedium, color = Color.Gray)
                else -> Row(verticalAlignment = Alignment.CenterVertically) {
                    CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.dp)
                    Spacer(Modifier.width(12.dp))
                    Text(t("Loading weather…"), style = MaterialTheme.typography.bodyMedium, color = Color.Gray)
                }
            }
        }
        // Live reading from the nearest station, refreshed every 15 minutes, then the day's logged readings.
        var now by remember(location) { mutableStateOf<CurrentConditions?>(null) }
        LaunchedEffect(location) {
            while (true) {
                fetchCurrentConditions(location)?.let { now = it }
                kotlinx.coroutines.delay(15 * 60 * 1000L)
            }
        }
        val todays = dailyLogs.firstOrNull { it.date == todayLogDate() }
        val line = todays?.weatherLine().orEmpty()
        Row(verticalAlignment = Alignment.CenterVertically) {
            now?.let { c ->
                Text(
                    t("Now") + " ${c.tempF}°" + (if (c.conditions.isNotBlank()) " ${c.conditions.lowercase()}" else "") + (c.windMph?.let { ", $it mph" } ?: ""),
                    style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold, maxLines = 1
                )
                Text("  ·  ", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            if (line.isNotBlank()) Text(line, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
            Spacer(Modifier.weight(1f))
            if (station != null) Text("NWS $station", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
fun WeatherCard(location: String) {
    var weather by remember(location) { mutableStateOf<LocalWeather?>(null) }
    var isLoading by remember(location) { mutableStateOf(true) }
    var failed by remember(location) { mutableStateOf(false) }

    // Loads when the project opens, then refreshes every 15 minutes so a screen left up all day stays current.
    LaunchedEffect(location) {
        isLoading = true
        failed = false
        while (true) {
            val fresh = fetchLocalWeather(location)
            if (fresh != null) { weather = fresh; failed = false } else if (weather == null) failed = true
            isLoading = false
            kotlinx.coroutines.delay(15 * 60 * 1000L)
        }
    }

    when {
        location.isBlank() -> {
            Text(t("No project address set."), style = MaterialTheme.typography.bodyMedium, color = Color.Gray)
        }
        isLoading -> {
            Row(verticalAlignment = Alignment.CenterVertically) {
                CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.dp)
                Spacer(Modifier.width(12.dp))
                Text(t("Loading weather…"), style = MaterialTheme.typography.bodyMedium, color = Color.Gray)
            }
        }
        failed || weather == null -> {
            Text(t("Weather unavailable for this address."), style = MaterialTheme.typography.bodyMedium, color = Color.Gray)
        }
        else -> {
            val w = weather!!
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    Icons.Default.WbSunny,
                    contentDescription = null,
                    modifier = Modifier.size(40.dp),
                    tint = MaterialTheme.colorScheme.primary
                )
                Spacer(Modifier.width(14.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text("${w.currentTempF}° · ${w.shortForecast}", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    if (w.highF != null && w.lowF != null) {
                        Text(t("H {0}° / L {1}°", w.highF, w.lowF), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
        }
    }
}

@Composable
fun CalendarSummaryCard(appointments: List<Appointment>, tasks: List<Task>) {
    val now = Clock.System.now().toEpochMilliseconds()
    val upcomingAppts = appointments.filter { it.startDate >= now }.sortedBy { it.startDate }.take(2)
    val upcomingTasks = tasks.filter { it.dueDate != null && it.dueDate!! >= now }.sortedBy { it.dueDate }.take(2)

    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        if (upcomingAppts.isEmpty() && upcomingTasks.isEmpty()) {
            Text(t("No upcoming events."), style = MaterialTheme.typography.bodyMedium, color = Color.Gray)
        } else {
            upcomingAppts.forEach { appt ->
                Row(verticalAlignment = Alignment.Top) {
                    Text(formatShortWhen(appt.startDate, appt.isAllDay), style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.primary, modifier = Modifier.width(64.dp))
                    Text(appt.title, style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
            upcomingTasks.forEach { task ->
                Row(verticalAlignment = Alignment.Top) {
                    Text(formatShortWhen(task.dueDate!!, true), style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.secondary, modifier = Modifier.width(64.dp))
                    Text(task.title, style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }
    }
}

@Composable
fun TasksSummaryCard(tasks: List<Task>) {
    val total = tasks.size
    val done = tasks.count { it.status.trim().lowercase() in setOf("done", "completed", "complete", "finished", "closed") }
    val open = total - done
    val top = tasks.count { it.status.trim().lowercase() == "top priority" && it.status.trim().lowercase() !in setOf("done", "completed") }

    Column {
        Row(verticalAlignment = Alignment.Bottom) {
            Text("$open", style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold)
            Spacer(Modifier.width(8.dp))
            Text(
                if (top > 0) t("open · {0} top priority", top) else t("open"),
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(bottom = 4.dp)
            )
        }
        Spacer(Modifier.height(6.dp))
        val progress = if (total > 0) done.toFloat() / total.toFloat() else 0f
        LinearProgressIndicator(
            progress = { progress },
            modifier = Modifier.fillMaxWidth().height(6.dp).clip(CircleShape),
            trackColor = MaterialTheme.colorScheme.surfaceVariant
        )
        Spacer(Modifier.height(6.dp))
        Text(t("{0} / {1} Tasks Done", done, total), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)

        Spacer(Modifier.height(8.dp))
        tasks.filter { it.status != "Done" }.take(2).forEach { task ->
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(vertical = 2.dp)) {
                Box(modifier = Modifier.size(8.dp).clip(CircleShape).background(Color(parseColor(task.color))))
                Spacer(Modifier.width(8.dp))
                Text(task.title, style = MaterialTheme.typography.labelSmall, maxLines = 1)
            }
        }
    }
}

@Composable
fun ChatSummaryCard(messages: List<ChatMessage>, userMap: Map<String, String>, userPicMap: Map<String, String?>) {
    val lastMsg = messages.lastOrNull()
    if (lastMsg == null) {
        Text(t("No messages yet."), style = MaterialTheme.typography.bodyMedium, color = Color.Gray)
    } else {
        Row(verticalAlignment = Alignment.CenterVertically) {
            val profilePic = userPicMap[lastMsg.senderEmail]
            if (profilePic != null) {
                AsyncImage(
                    model = profilePic,
                    contentDescription = null,
                    modifier = Modifier.size(24.dp).clip(CircleShape),
                    contentScale = ContentScale.Crop
                )
            } else {
                Box(modifier = Modifier.size(24.dp).clip(CircleShape).background(MaterialTheme.colorScheme.surfaceVariant), contentAlignment = Alignment.Center) {
                    Icon(Icons.Default.Person, contentDescription = null, modifier = Modifier.size(14.dp))
                }
            }
            Spacer(Modifier.width(8.dp))
            Text(lastMsg.text, style = MaterialTheme.typography.bodySmall, maxLines = 1)
        }
    }
}

@Composable
fun TeamSummaryCard(members: List<String>, userPicMap: Map<String, String?>) {
    Row(horizontalArrangement = Arrangement.spacedBy((-12).dp)) {
        members.take(5).forEach { email ->
            val pic = userPicMap[email]
            if (pic != null) {
                AsyncImage(
                    model = pic,
                    contentDescription = null,
                    modifier = Modifier.size(32.dp).clip(CircleShape).border(1.dp, Color.White, CircleShape),
                    contentScale = ContentScale.Crop
                )
            } else {
                Box(modifier = Modifier.size(32.dp).clip(CircleShape).background(MaterialTheme.colorScheme.primaryContainer).border(1.dp, Color.White, CircleShape), contentAlignment = Alignment.Center) {
                    Text(email.take(1).uppercase(), style = MaterialTheme.typography.labelMedium)
                }
            }
        }
    }
}

@Composable
fun FilesSummaryCard(files: List<ProjectFile>) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        if (files.isEmpty()) {
            Text(t("No files."), style = MaterialTheme.typography.bodyMedium, color = Color.Gray)
        } else {
            files.take(2).forEach { file ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Default.Info, contentDescription = null, modifier = Modifier.size(12.dp), tint = Color.Gray)
                    Spacer(Modifier.width(4.dp))
                    Text(file.name, style = MaterialTheme.typography.labelSmall, maxLines = 1)
                }
            }
        }
    }
}

@Composable
fun NotesSummaryCard(notes: List<Note>) {
    if (notes.isEmpty()) {
        Text(t("No notes yet."), style = MaterialTheme.typography.bodyMedium, color = Color.Gray)
    } else {
        val latest = notes.maxByOrNull { it.updatedAt }
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(if (notes.size == 1) t("1 note") else t("{0} notes", notes.size), style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.Bold)
            if (latest != null) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Default.Edit, contentDescription = null, modifier = Modifier.size(12.dp), tint = Color.Gray)
                    Spacer(Modifier.width(4.dp))
                    Text(latest.title.ifBlank { t("Untitled Note") }, style = MaterialTheme.typography.labelSmall, maxLines = 1)
                }
            }
        }
    }
}

/** Today's log at a glance: weather so far, how much is written, who's written it; or the last day that has one. */
@Composable
fun DailyLogSummaryCard(logs: List<DailyLog>, userMap: Map<String, String>) {
    val today = todayLogDate()
    val todays = logs.firstOrNull { it.date == today }
    val latest = logs.filter { !it.isEmpty() }.maxByOrNull { it.date }
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        if (todays != null) {
            val w = todays.weatherLine()
            if (w.isNotBlank()) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Default.WbSunny, contentDescription = null, modifier = Modifier.size(14.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                    Spacer(Modifier.width(6.dp))
                    Text(w, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2, overflow = TextOverflow.Ellipsis)
                }
            }
            if (todays.isEmpty()) {
                Text(t("Nothing logged for today yet."), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            } else {
                val items = todays.crewOnSite.size + todays.workCompleted.size + todays.deliveriesInspections.size + todays.issuesDelays.size + todays.tomorrowPlan.size
                Text(t("Today: {0} item(s)", items) + (if (todays.photos.isNotEmpty()) " · " + t("{0} photo(s) attached", todays.photos.size) else ""), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                todays.workCompleted.firstOrNull()?.let { Text("• $it", style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis) }
                if (todays.contributors.isNotEmpty()) Text(t("By {0}", todays.contributors.joinToString(", ") { userMap[it] ?: it }), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
            }
        } else {
            Text(t("Nothing logged for today yet."), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        if (latest != null && latest.date != today) {
            Text(t("Last report: {0}", formatLogDate(latest.date)), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

/** The Schedule card: phases in progress with their percent, how many are behind, and the finish. */
@Composable
fun ScheduleSummaryCard(project: Project, phases: List<SchedulePhase>, tasks: List<Task>, appointments: List<Appointment>) {
    val zone = TimeZone.currentSystemDefault()
    val calendar = remember(project.workWeek, project.scheduleHolidays) { project.workCalendar() }
    val s = remember(phases, tasks, appointments, calendar) {
        buildTodaySnapshot(phases, tasks, appointments, emptyList(), calendar, scheduleToday(zone), Clock.System.now().toEpochMilliseconds(), zone)
    }
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        if (!s.hasSchedule) {
            Text(t("No schedule yet."), style = MaterialTheme.typography.bodyMedium, color = Color.Gray)
            return@Column
        }
        if (s.inProgress.isEmpty()) Text(t("No phases in progress."), style = MaterialTheme.typography.bodySmall, color = Color.Gray)
        s.inProgress.take(3).forEach { p ->
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(p.phase.name, style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.Medium, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text("${p.percent}%", style = MaterialTheme.typography.labelSmall)
            }
            LinearProgressIndicator(
                progress = { p.percent / 100f }, modifier = Modifier.fillMaxWidth().height(4.dp).clip(CircleShape),
                color = phaseStatusColor(p.phase.status), trackColor = MaterialTheme.colorScheme.surfaceVariant, gapSize = 0.dp, drawStopIndicator = {}
            )
        }
        if (s.inProgress.size > 3) Text(t("+{0} more", s.inProgress.size - 3), style = MaterialTheme.typography.labelSmall, color = Color.Gray)
        if (s.behindPhases.isNotEmpty()) {
            Text(t("{0} phase(s) behind", s.behindPhases.size), style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.error)
        }
        s.currentFinish?.let { finish ->
            val slip = s.finishSlipDays
            val slipText = when {
                slip == null || slip == 0 -> t("On plan")
                slip > 0 -> t("{0} working day(s) behind plan", slip)
                else -> t("{0} working day(s) ahead of plan", -slip)
            }
            Text(t("Finish") + ": " + formatScheduleDay(finish) + " · " + slipText, style = MaterialTheme.typography.labelSmall,
                color = if ((slip ?: 0) > 0) MaterialTheme.colorScheme.error else Color.Gray, maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
    }
}

/** "Tue 9:00" for a timed appointment, "Mon 12/30" for an all-day one or a task due date. */
private fun formatShortWhen(timestamp: Long, allDay: Boolean): String {
    val dt = Instant.fromEpochMilliseconds(timestamp).toLocalDateTime(TimeZone.currentSystemDefault())
    val wd = when (dt.dayOfWeek) {
        kotlinx.datetime.DayOfWeek.MONDAY -> t("Mon"); kotlinx.datetime.DayOfWeek.TUESDAY -> t("Tue"); kotlinx.datetime.DayOfWeek.WEDNESDAY -> t("Wed")
        kotlinx.datetime.DayOfWeek.THURSDAY -> t("Thu"); kotlinx.datetime.DayOfWeek.FRIDAY -> t("Fri"); kotlinx.datetime.DayOfWeek.SATURDAY -> t("Sat"); else -> t("Sun")
    }
    if (allDay) return "$wd ${numericDate(dt.monthNumber, dt.dayOfMonth)}"
    val h12 = if (dt.hour % 12 == 0) 12 else dt.hour % 12
    return "$wd $h12:${dt.minute.toString().padStart(2, '0')}"
}

private fun formatShortDate(timestamp: Long): String {
    val instant = Instant.fromEpochMilliseconds(timestamp)
    val date = instant.toLocalDateTime(TimeZone.currentSystemDefault())
    return numericDate(date.monthNumber, date.dayOfMonth)
}
