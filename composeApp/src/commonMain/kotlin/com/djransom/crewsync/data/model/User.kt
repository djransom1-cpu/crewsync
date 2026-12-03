package com.djransom.crewsync.data.model

import kotlinx.serialization.Serializable

@Serializable
data class User(
    val uid: String = "",
    val email: String = "",
    val name: String = "",
    val phone: String = "",
    val trade: String = "", // e.g., Carpenter, Electrician, Plumber
    val role: String = "Member", // SuperAdmin, Admin, or Member
    val profilePictureUrl: String? = null,
    val fcmToken: String? = null,
    val projectOrder: List<String> = emptyList(),
    val dashboardViewMode: String = "Cards", // "Cards" or "List"
    val firstDayOfWeek: String = "Sunday", // "Sunday", "Monday", or "Saturday"
    val environmentIds: List<String> = emptyList(), // every Environment (workspace) this user belongs to
    val activeEnvironmentId: String = "", // which one is currently selected - scopes projects/tasks/contacts
    // Turned on "Show on my phone's calendar" (Android): the server sends this user's phone a quiet
    // push when an appointment changes so the phone calendar refreshes. See phonecalendar/.
    val phoneCalendarSync: Boolean = false
)
