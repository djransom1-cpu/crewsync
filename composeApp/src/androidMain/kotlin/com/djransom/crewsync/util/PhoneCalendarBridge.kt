package com.djransom.crewsync.util

import android.Manifest
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.djransom.crewsync.i18n.t
import com.djransom.crewsync.phonecalendar.PhoneCalendar
import dev.gitlive.firebase.Firebase
import dev.gitlive.firebase.auth.auth
import dev.gitlive.firebase.firestore.firestore
import kotlinx.coroutines.launch

@Composable
actual fun PhoneCalendarSettingCard(onChanged: (Boolean) -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var enabled by remember { mutableStateOf(PhoneCalendar.isEnabled(context) && PhoneCalendar.hasPermission(context)) }
    var working by remember { mutableStateOf(false) }
    var status by remember { mutableStateOf<String?>(null) }

    // The server only sends "calendar changed" pushes to people who turned this on (users/{uid}.phoneCalendarSync).
    suspend fun saveFlag(on: Boolean) {
        val uid = Firebase.auth.currentUser?.uid ?: return
        try { Firebase.firestore.collection("users").document(uid).update("phoneCalendarSync" to on) } catch (_: Exception) {}
        onChanged(on)
    }

    fun turnOn() {
        working = true
        scope.launch {
            val result = try { PhoneCalendar.enable(context, Firebase.auth.currentUser?.email ?: "") } catch (e: Exception) { null }
            enabled = true
            saveFlag(true)
            status = if (result != null) t("On your phone: {0} calendars, {1} appointments.", result.calendars.toString(), result.appointments.toString())
                     else t("Turned on - the first sync will finish in the background.")
            working = false
        }
    }

    val permissionLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { results ->
        if (results.values.all { it }) turnOn()
        else status = t("Crewsync needs the Calendar permission to put appointments on your phone's calendar.")
    }

    Card(modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(t("Show on my phone's calendar"), style = MaterialTheme.typography.titleSmall)
                    Text(
                        t("Each project with appointments shows up as its own calendar (\"Crewsync – project\") in Samsung Calendar, Google Calendar and other calendar apps. Change appointments in Crewsync; the phone follows."),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                if (working) CircularProgressIndicator(modifier = Modifier.size(22.dp), strokeWidth = 2.dp)
                else Switch(
                    checked = enabled,
                    onCheckedChange = { on ->
                        status = null
                        if (on) {
                            if (PhoneCalendar.hasPermission(context)) turnOn()
                            else permissionLauncher.launch(arrayOf(Manifest.permission.READ_CALENDAR, Manifest.permission.WRITE_CALENDAR))
                        } else {
                            PhoneCalendar.disable(context)
                            enabled = false
                            scope.launch { saveFlag(false) }
                        }
                    }
                )
            }
            if (enabled && !working) {
                TextButton(onClick = {
                    working = true
                    scope.launch {
                        val result = try { PhoneCalendar.performSync(context) } catch (_: Exception) { null }
                        status = if (result != null) t("On your phone: {0} calendars, {1} appointments.", result.calendars.toString(), result.appointments.toString())
                                 else t("Couldn't sync just now - check the connection and try again.")
                        working = false
                    }
                }) { Text(t("Sync now")) }
            }
            status?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary) }
        }
    }
}

actual fun syncPhoneCalendarSoon() {
    val context = ContextHolder.context ?: return
    PhoneCalendar.syncSoon(context)
}
