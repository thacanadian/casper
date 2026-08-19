package com.casper.ai.google

import com.google.android.gms.common.api.Scope

object GoogleScopes {
    const val GMAIL_READONLY = "https://www.googleapis.com/auth/gmail.readonly"
    const val CALENDAR_READONLY = "https://www.googleapis.com/auth/calendar.readonly"
    const val DRIVE_READONLY = "https://www.googleapis.com/auth/drive.readonly"
    const val CONTACTS_READONLY = "https://www.googleapis.com/auth/contacts.readonly"
    const val USERINFO_EMAIL = "https://www.googleapis.com/auth/userinfo.email"

    val readOnlyStrings = listOf(
        GMAIL_READONLY,
        CALENDAR_READONLY,
        DRIVE_READONLY,
        CONTACTS_READONLY,
        USERINFO_EMAIL,
    )

    val readOnly: List<Scope> = readOnlyStrings.map(::Scope)
}
