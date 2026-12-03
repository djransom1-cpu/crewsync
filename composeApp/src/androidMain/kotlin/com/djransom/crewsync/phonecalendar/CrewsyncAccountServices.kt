package com.djransom.crewsync.phonecalendar

import android.accounts.AbstractAccountAuthenticator
import android.accounts.Account
import android.accounts.AccountAuthenticatorResponse
import android.accounts.AccountManager
import android.app.Service
import android.content.AbstractThreadedSyncAdapter
import android.content.ContentProviderClient
import android.content.Context
import android.content.Intent
import android.content.SyncResult
import android.os.Bundle
import android.os.IBinder
import com.djransom.crewsync.MainActivity
import com.djransom.crewsync.util.FirebaseBoot
import kotlinx.coroutines.runBlocking

/*
 * The two Android services that make "Crewsync" a calendar account on the phone, the way Google,
 * Samsung and Outlook are:
 *  - the authenticator lets the app keep a "Crewsync" account in Settings > Accounts (Android
 *    deletes a calendar whose account doesn't exist, so the account is what keeps the calendars);
 *  - the sync adapter is what the phone calls to refresh those calendars - every hour, on pull-to-
 *    refresh in Samsung/Google Calendar, and when Crewsync asks (an appointment changed).
 * There's no password: the account just stands for whoever is signed in to Crewsync.
 */

class CrewsyncAuthenticator(private val context: Context) : AbstractAccountAuthenticator(context) {
    // "Add account > Crewsync" from phone Settings just opens the app, where it's turned on.
    override fun addAccount(response: AccountAuthenticatorResponse?, accountType: String?, authTokenType: String?, requiredFeatures: Array<out String>?, options: Bundle?): Bundle =
        Bundle().apply { putParcelable(AccountManager.KEY_INTENT, Intent(context, MainActivity::class.java)) }

    override fun editProperties(response: AccountAuthenticatorResponse?, accountType: String?): Bundle? = null
    override fun confirmCredentials(response: AccountAuthenticatorResponse?, account: Account?, options: Bundle?): Bundle? = null
    override fun getAuthToken(response: AccountAuthenticatorResponse?, account: Account?, authTokenType: String?, options: Bundle?): Bundle? = null
    override fun getAuthTokenLabel(authTokenType: String?): String? = null
    override fun updateCredentials(response: AccountAuthenticatorResponse?, account: Account?, authTokenType: String?, options: Bundle?): Bundle? = null
    override fun hasFeatures(response: AccountAuthenticatorResponse?, account: Account?, features: Array<out String>?): Bundle =
        Bundle().apply { putBoolean(AccountManager.KEY_BOOLEAN_RESULT, false) }
}

class CrewsyncAuthenticatorService : Service() {
    private val authenticator by lazy { CrewsyncAuthenticator(this) }
    override fun onBind(intent: Intent?): IBinder? = authenticator.iBinder
}

class CrewsyncCalendarSyncAdapter(context: Context) : AbstractThreadedSyncAdapter(context, true) {
    override fun onPerformSync(account: Account?, extras: Bundle?, authority: String?, provider: ContentProviderClient?, syncResult: SyncResult) {
        FirebaseBoot.ensure(context)
        try {
            runBlocking { PhoneCalendar.performSync(context) }
        } catch (e: Exception) {
            android.util.Log.e("Crewsync", "Phone calendar sync failed: ${e.message}")
            syncResult.stats.numIoExceptions++
        }
    }
}

class CrewsyncCalendarSyncService : Service() {
    private val adapter by lazy { CrewsyncCalendarSyncAdapter(applicationContext) }
    override fun onBind(intent: Intent?): IBinder? = adapter.syncAdapterBinder
}
