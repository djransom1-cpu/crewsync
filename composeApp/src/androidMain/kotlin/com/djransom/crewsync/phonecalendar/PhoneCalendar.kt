package com.djransom.crewsync.phonecalendar

import android.Manifest
import android.accounts.Account
import android.accounts.AccountManager
import android.content.ContentResolver
import android.content.ContentValues
import android.content.Context
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Bundle
import android.provider.CalendarContract
import android.provider.CalendarContract.Calendars
import android.provider.CalendarContract.Events
import androidx.core.content.ContextCompat
import com.djransom.crewsync.data.model.Appointment
import com.djransom.crewsync.data.model.Project
import com.djransom.crewsync.data.model.User
import com.djransom.crewsync.util.FirebaseBoot
import com.djransom.crewsync.util.toProjectSafe
import dev.gitlive.firebase.Firebase
import dev.gitlive.firebase.auth.auth
import dev.gitlive.firebase.firestore.firestore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.TimeZone
import kotlinx.datetime.atStartOfDayIn
import kotlinx.datetime.plus
import kotlinx.datetime.toLocalDateTime
import kotlinx.datetime.Instant

/**
 * Crewsync on the phone's own calendar: a "Crewsync" account with one calendar per project
 * ("Crewsync – Martin"), shown in Samsung Calendar, Google Calendar and any other calendar app.
 *
 * - Read-only on the phone: appointments are added and changed in Crewsync; the phone copy follows.
 * - Covers every project in every Crewsync environment you belong to that has at least one
 *   appointment and isn't archived. A project's calendar goes away when it's archived, deleted or
 *   its last appointment is.
 * - Refreshed when Crewsync opens, right after you add/edit/delete an appointment in the app,
 *   when the server says one changed (push from functions/index.js onAppointmentWritten), on
 *   pull-to-refresh in the calendar app, and every hour.
 */
object PhoneCalendar {
    const val ACCOUNT_TYPE = "com.djransom.crewsync.account"
    private const val PREFS = "crew_sync_prefs"
    private const val KEY_ENABLED = "phone_calendar_enabled"
    private const val HOUR_SECONDS = 60L * 60L
    private const val AUTHORITY = CalendarContract.AUTHORITY

    private val syncLock = Mutex()

    data class Result(val calendars: Int, val appointments: Int)

    // Same palette feel as the app's card colors; each project keeps its color between syncs.
    private val COLORS = intArrayOf(
        0xFF1E88E5.toInt(), 0xFF43A047.toInt(), 0xFFF4511E.toInt(), 0xFF8E24AA.toInt(),
        0xFF00897B.toInt(), 0xFFFDD835.toInt(), 0xFF6D4C41.toInt(), 0xFFD81B60.toInt()
    )

    private fun prefs(context: Context) = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun isEnabled(context: Context): Boolean = prefs(context).getBoolean(KEY_ENABLED, false)

    fun hasPermission(context: Context): Boolean =
        ContextCompat.checkSelfPermission(context, Manifest.permission.READ_CALENDAR) == PackageManager.PERMISSION_GRANTED &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.WRITE_CALENDAR) == PackageManager.PERMISSION_GRANTED

    fun account(context: Context): Account? =
        AccountManager.get(context).getAccountsByType(ACCOUNT_TYPE).firstOrNull()

    /** Turns it on (calendar permission must already be granted) and runs the first sync. */
    suspend fun enable(context: Context, email: String): Result? {
        prefs(context).edit().putBoolean(KEY_ENABLED, true).apply()
        val accountManager = AccountManager.get(context)
        val acct = account(context) ?: Account(email.ifBlank { "Crewsync" }, ACCOUNT_TYPE).also {
            accountManager.addAccountExplicitly(it, null, null)
        }
        ContentResolver.setIsSyncable(acct, AUTHORITY, 1)
        ContentResolver.setSyncAutomatically(acct, AUTHORITY, true)
        ContentResolver.addPeriodicSync(acct, AUTHORITY, Bundle.EMPTY, HOUR_SECONDS)
        return performSync(context)
    }

    /** Turns it off: removes the Crewsync calendars from the phone and the account with them. */
    fun disable(context: Context) {
        prefs(context).edit().putBoolean(KEY_ENABLED, false).apply()
        val acct = account(context) ?: return
        if (hasPermission(context)) {
            try {
                context.contentResolver.delete(syncUri(Calendars.CONTENT_URI, acct), "${Calendars.ACCOUNT_NAME}=? AND ${Calendars.ACCOUNT_TYPE}=?", arrayOf(acct.name, acct.type))
            } catch (_: Exception) {}
        }
        AccountManager.get(context).removeAccountExplicitly(acct)
    }

    /** Sync now in the background, from the app (after an edit, or when it opens). */
    fun syncSoon(context: Context) {
        if (!isEnabled(context) || !hasPermission(context)) return
        val appContext = context.applicationContext
        CoroutineScope(Dispatchers.IO).launch {
            try { performSync(appContext) } catch (e: Exception) { android.util.Log.e("Crewsync", "Phone calendar sync failed: ${e.message}") }
        }
    }

    /** Ask Android to run the sync (used from a push message, when the app may not be open). */
    fun requestSync(context: Context) {
        if (!isEnabled(context)) return
        val acct = account(context) ?: return
        ContentResolver.requestSync(acct, AUTHORITY, Bundle().apply {
            putBoolean(ContentResolver.SYNC_EXTRAS_MANUAL, true)
            putBoolean(ContentResolver.SYNC_EXTRAS_EXPEDITED, true)
        })
    }

    private fun syncUri(uri: Uri, acct: Account): Uri = uri.buildUpon()
        .appendQueryParameter(CalendarContract.CALLER_IS_SYNCADAPTER, "true")
        .appendQueryParameter(Calendars.ACCOUNT_NAME, acct.name)
        .appendQueryParameter(Calendars.ACCOUNT_TYPE, acct.type)
        .build()

    /** Brings the phone's Crewsync calendars in line with Crewsync. Null if it couldn't run. */
    suspend fun performSync(context: Context): Result? = syncLock.withLock {
        if (!isEnabled(context) || !hasPermission(context)) return null
        FirebaseBoot.ensure(context)
        val acct = account(context) ?: return null
        val uid = Firebase.auth.currentUser?.uid ?: return null
        val firestore = Firebase.firestore

        // ---- what Crewsync has -------------------------------------------------------------------
        val user = firestore.collection("users").document(uid).get().data<User>()
        val projects = mutableListOf<Project>()
        for (envId in user.environmentIds.distinct()) {
            // Rules only allow project reads filtered by an environment you belong to.
            val snap = firestore.collection("projects").where { "environmentId" equalTo envId }.get()
            projects += snap.documents.map { it.toProjectSafe() }.filter { it.id.isNotEmpty() && !it.archived }
        }
        val wanted = mutableMapOf<Project, List<Appointment>>()
        for (project in projects) {
            val appts = firestore.collection("projects").document(project.id).collection("appointments").get()
                .documents.mapNotNull { doc -> try { doc.data<Appointment>().copy(id = doc.id) } catch (_: Exception) { null } }
                .filter { it.startDate > 0L }
            if (appts.isNotEmpty()) wanted[project] = appts
        }

        // ---- what the phone has ------------------------------------------------------------------
        val resolver = context.contentResolver
        val calendarsUri = syncUri(Calendars.CONTENT_URI, acct)
        val existingCalendars = mutableMapOf<String, Long>() // project id -> calendar row id
        resolver.query(
            calendarsUri, arrayOf(Calendars._ID, Calendars._SYNC_ID),
            "${Calendars.ACCOUNT_NAME}=? AND ${Calendars.ACCOUNT_TYPE}=?", arrayOf(acct.name, acct.type), null
        )?.use { c -> while (c.moveToNext()) existingCalendars[c.getString(1) ?: ""] = c.getLong(0) }

        // Calendars for projects that no longer qualify go, with their events.
        existingCalendars.filterKeys { key -> wanted.keys.none { it.id == key } }.values.forEach { calId ->
            resolver.delete(android.content.ContentUris.withAppendedId(calendarsUri, calId), null, null)
        }

        var eventCount = 0
        val eventsUri = syncUri(Events.CONTENT_URI, acct)
        for ((project, appts) in wanted) {
            val calValues = ContentValues().apply {
                put(Calendars.CALENDAR_DISPLAY_NAME, "Crewsync – ${project.name.ifBlank { "Project" }}")
                put(Calendars.CALENDAR_COLOR, COLORS[(project.id.hashCode() and 0x7fffffff) % COLORS.size])
                put(Calendars.VISIBLE, 1)
                put(Calendars.SYNC_EVENTS, 1)
            }
            val calId = existingCalendars[project.id]?.also { id ->
                resolver.update(android.content.ContentUris.withAppendedId(calendarsUri, id), calValues, null, null)
            } ?: run {
                calValues.apply {
                    put(Calendars.ACCOUNT_NAME, acct.name)
                    put(Calendars.ACCOUNT_TYPE, acct.type)
                    put(Calendars.NAME, "crewsync_${project.id}")
                    put(Calendars._SYNC_ID, project.id)
                    put(Calendars.OWNER_ACCOUNT, acct.name)
                    put(Calendars.CALENDAR_ACCESS_LEVEL, Calendars.CAL_ACCESS_READ)
                    put(Calendars.CALENDAR_TIME_ZONE, java.util.TimeZone.getDefault().id)
                }
                resolver.insert(calendarsUri, calValues)?.lastPathSegment?.toLongOrNull()
            } ?: continue

            // Existing events in this calendar: appointment id -> (row id, fingerprint)
            val existingEvents = mutableMapOf<String, Pair<Long, String?>>()
            resolver.query(
                eventsUri, arrayOf(Events._ID, Events._SYNC_ID, Events.SYNC_DATA1),
                "${Events.CALENDAR_ID}=?", arrayOf(calId.toString()), null
            )?.use { c -> while (c.moveToNext()) existingEvents[c.getString(1) ?: ""] = c.getLong(0) to c.getString(2) }

            existingEvents.filterKeys { key -> appts.none { it.id == key } }.values.forEach { (rowId, _) ->
                resolver.delete(android.content.ContentUris.withAppendedId(eventsUri, rowId), null, null)
            }
            for (appt in appts) {
                val values = eventValues(calId, appt)
                val fingerprint = values.getAsString(Events.SYNC_DATA1)
                val existing = existingEvents[appt.id]
                when {
                    existing == null -> resolver.insert(eventsUri, values)
                    existing.second != fingerprint -> resolver.update(android.content.ContentUris.withAppendedId(eventsUri, existing.first), values, null, null)
                }
                eventCount++
            }
        }
        Result(wanted.size, eventCount)
    }

    private fun rrule(recurrence: String): String? = when (recurrence) {
        "Daily" -> "FREQ=DAILY"
        "Weekly" -> "FREQ=WEEKLY"
        "Monthly" -> "FREQ=MONTHLY"
        else -> null
    }

    private fun eventValues(calId: Long, appt: Appointment): ContentValues {
        val rule = rrule(appt.recurrence)
        val zone = TimeZone.currentSystemDefault()
        val description = listOf(appt.description.trim(), appt.notes.trim().takeIf { it.isNotEmpty() }?.let { "Notes: $it" } ?: "")
            .filter { it.isNotEmpty() }.joinToString("\n\n")
        return ContentValues().apply {
            put(Events.CALENDAR_ID, calId)
            put(Events._SYNC_ID, appt.id)
            put(Events.TITLE, appt.title)
            put(Events.DESCRIPTION, description)
            put(Events.EVENT_LOCATION, appt.location)
            if (appt.isAllDay) {
                // Android wants all-day events at UTC midnight, in UTC, with an exclusive end day.
                val startDay = Instant.fromEpochMilliseconds(appt.startDate).toLocalDateTime(zone).date
                val lastDay = Instant.fromEpochMilliseconds(maxOf(appt.endDate, appt.startDate)).toLocalDateTime(zone).date
                val start = startDay.atStartOfDayIn(TimeZone.UTC).toEpochMilliseconds()
                val end = lastDay.plus(1, DateTimeUnit.DAY).atStartOfDayIn(TimeZone.UTC).toEpochMilliseconds()
                put(Events.ALL_DAY, 1)
                put(Events.EVENT_TIMEZONE, "UTC")
                put(Events.DTSTART, start)
                if (rule != null) {
                    put(Events.RRULE, rule)
                    put(Events.DURATION, "P${(end - start) / 86_400_000L}D")
                    putNull(Events.DTEND)
                } else {
                    put(Events.DTEND, end)
                }
            } else {
                val end = maxOf(appt.endDate, appt.startDate)
                put(Events.ALL_DAY, 0)
                put(Events.EVENT_TIMEZONE, java.util.TimeZone.getDefault().id)
                put(Events.DTSTART, appt.startDate)
                if (rule != null) {
                    put(Events.RRULE, rule)
                    put(Events.DURATION, "P${(end - appt.startDate) / 1000L}S")
                    putNull(Events.DTEND)
                } else {
                    put(Events.DTEND, end)
                }
            }
            if (rule == null) putNull(Events.RRULE)
            // Lets a sync skip events that haven't changed (and catches a time zone change).
            put(Events.SYNC_DATA1, listOf(appt.title, description, appt.location, appt.isAllDay, appt.startDate, appt.endDate, appt.recurrence, java.util.TimeZone.getDefault().id).joinToString("|").hashCode().toString())
        }
    }
}
