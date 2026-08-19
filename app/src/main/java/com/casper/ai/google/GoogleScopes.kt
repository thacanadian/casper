package com.casper.ai.google

import com.google.android.gms.common.api.Scope

/**
 * CASPER requests read scopes plus a deliberately small set of write scopes.
 *
 * The permission engine still confirmation-gates every mutating tool. OAuth grants
 * only make the capability possible; they never make an action automatic.
 */
object GoogleScopes {
    const val GMAIL_READONLY = "https://www.googleapis.com/auth/gmail.readonly"
    const val GMAIL_COMPOSE = "https://www.googleapis.com/auth/gmail.compose"
    const val CALENDAR_READONLY = "https://www.googleapis.com/auth/calendar.readonly"
    const val CALENDAR_EVENTS = "https://www.googleapis.com/auth/calendar.events"
    const val DRIVE_READONLY = "https://www.googleapis.com/auth/drive.readonly"
    const val DRIVE_FILE = "https://www.googleapis.com/auth/drive.file"
    const val CONTACTS_READONLY = "https://www.googleapis.com/auth/contacts.readonly"
    const val USERINFO_EMAIL = "https://www.googleapis.com/auth/userinfo.email"

    val readOnlyStrings = listOf(
        GMAIL_READONLY,
        CALENDAR_READONLY,
        DRIVE_READONLY,
        CONTACTS_READONLY,
        USERINFO_EMAIL,
    )

    val writeStrings = listOf(
        GMAIL_COMPOSE,
        CALENDAR_EVENTS,
        DRIVE_FILE,
    )

    val allStrings: List<String> = (readOnlyStrings + writeStrings).distinct()
    val readOnly: List<Scope> = readOnlyStrings.map(::Scope)
    val all: List<Scope> = allStrings.map(::Scope)
}
