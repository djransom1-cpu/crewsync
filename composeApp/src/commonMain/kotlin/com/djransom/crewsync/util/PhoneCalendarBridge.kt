package com.djransom.crewsync.util

import androidx.compose.runtime.Composable

/**
 * "Show on my phone's calendar" - Android only: Crewsync becomes a calendar account on the phone,
 * with one calendar per project, in Samsung Calendar, Google Calendar, etc. (see
 * androidMain phonecalendar/PhoneCalendar.kt). Other platforms show nothing.
 * onChanged reports the new on/off so the Profile screen keeps its copy of the user in step.
 */
@Composable
expect fun PhoneCalendarSettingCard(onChanged: (Boolean) -> Unit)

/** Refresh the phone's Crewsync calendars after an appointment changes. Does nothing if it's off. */
expect fun syncPhoneCalendarSoon()
