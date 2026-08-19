package com.casper.ai.tools

import com.casper.ai.permissions.ActionRisk

class ToolRegistry(private val router: ToolRouter) {
    private val risks = mapOf(
        "android.open_app" to ActionRisk.LOW,
        "android.open_url" to ActionRisk.LOW,
        "android.home" to ActionRisk.LOW,
        "android.back" to ActionRisk.LOW,
        "android.recents" to ActionRisk.LOW,
        "android.read_screen" to ActionRisk.READ_ONLY,
        "android.screen_map" to ActionRisk.READ_ONLY,
        "android.tap" to ActionRisk.WRITE,
        "android.tap_coordinates" to ActionRisk.WRITE,
        "android.swipe" to ActionRisk.WRITE,
        "android.scroll" to ActionRisk.LOW,
        "android.type_text" to ActionRisk.SENSITIVE,
        "android.navigate" to ActionRisk.LOW,
        "android.set_alarm" to ActionRisk.WRITE,
        "android.share_text" to ActionRisk.SENSITIVE,
        "android.dial" to ActionRisk.LOW,
        "android.compose_sms" to ActionRisk.SENSITIVE,
        "notifications.recent" to ActionRisk.READ_ONLY,
        "notifications.digest" to ActionRisk.READ_ONLY,
        "notifications.search" to ActionRisk.READ_ONLY,
        "notifications.actions" to ActionRisk.READ_ONLY,
        "notifications.reply" to ActionRisk.SENSITIVE,
        "notifications.dismiss" to ActionRisk.WRITE,
        "memory.search" to ActionRisk.READ_ONLY,
        "memory.remember" to ActionRisk.WRITE,
        "missions.create" to ActionRisk.WRITE,
        "missions.list" to ActionRisk.READ_ONLY,
        "missions.update_status" to ActionRisk.WRITE,
        "web.search" to ActionRisk.READ_ONLY,
        "web.read" to ActionRisk.READ_ONLY,
        "google.status" to ActionRisk.READ_ONLY,
        "google.gmail.search" to ActionRisk.READ_ONLY,
        "google.gmail.draft" to ActionRisk.WRITE,
        "google.gmail.send" to ActionRisk.SENSITIVE,
        "google.gmail.reply" to ActionRisk.SENSITIVE,
        "google.calendar.upcoming" to ActionRisk.READ_ONLY,
        "google.calendar.create" to ActionRisk.WRITE,
        "google.calendar.update" to ActionRisk.WRITE,
        "google.calendar.delete" to ActionRisk.DESTRUCTIVE,
        "google.drive.search" to ActionRisk.READ_ONLY,
        "google.drive.read" to ActionRisk.READ_ONLY,
        "google.drive.create_text" to ActionRisk.WRITE,
        "google.contacts.search" to ActionRisk.READ_ONLY,
        "assistant.briefing" to ActionRisk.READ_ONLY,
        "assistant.insights" to ActionRisk.READ_ONLY
    )

    fun normalize(call: ToolCall): ToolCall? {
        val risk = risks[call.name] ?: return null
        return call.copy(risk = risk)
    }

    fun execute(call: ToolCall): ToolResult = router.execute(call)

    fun catalog(): String = """
android.open_app(name) - Open an installed Android app.
android.open_url(url) - Open an HTTP/HTTPS URL in the user's browser.
android.home() - Go to the Android home screen.
android.back() - Perform Android Back.
android.recents() - Open recent apps.
android.read_screen() - Read text/content descriptions exposed by the active screen.
android.screen_map() - Return a compact map of visible UI elements including labels and screen bounds for grounded device control.
android.tap(target) - Tap a visible UI element by text or content description. Requires confirmation.
android.tap_coordinates(x,y) - Tap exact screen coordinates after using android.screen_map. Requires confirmation.
android.swipe(start_x,start_y,end_x,end_y,duration_ms) - Perform an exact accessibility swipe. Requires confirmation.
android.scroll(direction) - Scroll the active screen; direction is up or down.
android.type_text(text) - Enter text into the focused/available editable field. Requires confirmation.
android.navigate(destination) - Open navigation to a destination.
android.set_alarm(time) - Open Android alarm creation for a requested time. Requires confirmation.
android.share_text(text,subject) - Open Android's share sheet with requested text. Requires confirmation.
android.dial(number) - Open the dialer with a number prefilled; does not place the call automatically.
android.compose_sms(number,body) - Open the SMS composer with a recipient/body; does not send automatically. Requires confirmation.
notifications.recent(limit) - Read recently captured Android notifications with CASPER priority metadata.
notifications.digest(hours,limit) - Summarize important notifications from a recent time window.
notifications.search(query,limit) - Search captured notifications by app/title/body.
notifications.actions(id) - Show only direct-reply actions exposed by a live notification's Android RemoteInput contract.
notifications.reply(id,text,action) - Send text through a live notification's real direct-reply action. Never fires unrelated notification buttons. Requires explicit confirmation.
notifications.dismiss(id) - Dismiss one live Android notification by CASPER notification ID. Requires confirmation.
memory.search(query) - Search CASPER memory text.
memory.remember(content) - Save a permanent CASPER memory. Requires confirmation.
missions.create(title,objective,priority) - Add a durable objective to CASPER Mission Control. Requires confirmation because it changes persistent state.
missions.list(status,limit) - List active/paused/completed/cancelled/all missions.
missions.update_status(id,status,last_result) - Mark a mission active, paused, completed, or cancelled, optionally recording the outcome. Requires confirmation.
web.search(query,count) - Search the live public web. Use this whenever current or external information could matter. Returns numbered sources with URLs and snippets.
web.read(url) - Read a public webpage or text-based PDF after redirect and private-network safety checks. PDF text extraction is available on Android 15/API 35+.
google.status() - Report whether CASPER currently has a usable Google connection.
google.gmail.search(query,limit) - Search Gmail and return message/thread IDs, sender, subject, date, and snippets. Read-only.
google.gmail.draft(to,subject,body,cc,bcc) - Create a reviewable Gmail draft. Requires confirmation.
google.gmail.send(to,subject,body,cc,bcc) - Send email through Gmail. Requires explicit confirmation.
google.gmail.reply(message_id,body) - Reply in the thread of a Gmail message returned by google.gmail.search. Requires explicit confirmation.
google.calendar.upcoming(hours,limit) - Read upcoming primary-calendar events and event IDs.
google.calendar.create(summary,start,end,location,description,attendees,time_zone,send_updates) - Create an event. Times should be RFC3339 or YYYY-MM-DD. Requires confirmation.
google.calendar.update(event_id,summary,start,end,location,description,time_zone,send_updates) - Patch an existing event by event ID. Requires confirmation.
google.calendar.delete(event_id,send_updates) - Delete an event. Destructive; requires confirmation.
google.drive.search(query,limit) - Search Drive and return file IDs/MIME types.
google.drive.read(file_id,mime_type) - Read Google Docs, Sheets, or text-like Drive files.
google.drive.create_text(name,content,mime_type,folder_id) - Create a CASPER-owned text/Markdown/JSON file in Drive using drive.file scope. Requires confirmation.
google.contacts.search(query,limit) - Search Google Contacts by name, email, phone, company, or title.
assistant.briefing() - Build an on-demand CASPER briefing from upcoming calendar, unread Gmail, notification priority, missions, and saved insights.
assistant.insights(limit) - Read CASPER's latest proactive assistant insights.
""".trim()
}
