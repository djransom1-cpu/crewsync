package com.djransom.crewsync.util

import androidx.compose.runtime.Composable

// The phone calendar is Android only - nothing to show or sync here.
@Composable
actual fun PhoneCalendarSettingCard(onChanged: (Boolean) -> Unit) {}

actual fun syncPhoneCalendarSoon() {}
