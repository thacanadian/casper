package com.casper.ai.tools

import android.content.Context
import com.casper.ai.permissions.ActionRisk

class ToolRegistry(private val router: ToolRouter, context: Context) {
    private val clock = ClockToolExecutor(context.applicationContext)

    private val risks = mapOf(
        "android.open_app" to ActionRisk.LOW,
        "android.open_url" to ActionRisk.LOW,
        "android.home" to ActionRisk.LOW,
        "android.back" to ActionRisk.LOW,
        "android.recents" to ActionRisk.LOW,
        "android.read_screen" to ActionRisk.READ_ONLY,
        "android.screen_map" to ActionRisk.READ_ONLY,
        "android.tap" to ActionRisk.SENSITIVE,
        "android.tap_coordinates" to ActionRisk.SENSITIVE,
        "android.swipe" to ActionRisk.WRITE,
        "android.scroll" to ActionRisk.LOW,
        "android.type_text" to ActionRisk.SENSITIVE,
        "android.navigate" to ActionRisk.LOW,
        "android.set_alarm" to ActionRisk.WRITE,
        "android.set_timer" to ActionRisk.LOW,
        "android.show_timers" to ActionRisk.READ_ONLY,
        "android.open_clock" to ActionRisk.LOW,
        "android.stopwatch.prepare" to ActionRisk.LOW,
        "android.stopwatch.start" to ActionRisk.LOW,
        "android.stopwatch.stop" to ActionRisk.LOW,
        "android.stopwatch.status" to ActionRisk.READ_ONLY,
        "android.stopwatch.reset" to ActionRisk.LOW,
        "android.share_text" to ActionRisk.SENSITIVE,
        "android.dial" to ActionRisk.LOW,
        "android.compose_sms" to ActionRisk.SENSITIVE,
        "notifications.recent" to ActionRisk.READ_ONLY,
        "notifications.digest" to ActionRisk.READ_ONLY,
        "notifications.search" to ActionRisk.READ_ONLY,
        "notifications.actions" to ActionRisk.READ_ONLY,
        "notifications.reply" to ActionRisk.SENSITIVE,
        "notifications.dismiss" to ActionRisk.WRITE,
        "voicemail.status" to ActionRisk.READ_ONLY,
        "voicemail.review" to ActionRisk.READ_ONLY,
        "voicemail.transcribe" to ActionRisk.READ_ONLY,
        "voicemail.open_inbox" to ActionRisk.LOW,
        "voicemail.screen_context" to ActionRisk.READ_ONLY,
        "voicemail.trash_batch" to ActionRisk.DESTRUCTIVE,
        "voicemail.trash_visible" to ActionRisk.DESTRUCTIVE,
        "voicemail.restore" to ActionRisk.WRITE,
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
        "monday.status" to ActionRisk.READ_ONLY,
        "monday.boards" to ActionRisk.READ_ONLY,
        "monday.board_info" to ActionRisk.READ_ONLY,
        "monday.items" to ActionRisk.READ_ONLY,
        "monday.create_item" to ActionRisk.WRITE,
        "monday.update_item" to ActionRisk.WRITE,
        "github.status" to ActionRisk.READ_ONLY,
        "github.repos" to ActionRisk.READ_ONLY,
        "github.issues" to ActionRisk.READ_ONLY,
        "github.file" to ActionRisk.READ_ONLY,
        "github.workflows" to ActionRisk.READ_ONLY,
        "github.create_issue" to ActionRisk.WRITE,
        "github.comment" to ActionRisk.WRITE,
        "assistant.briefing" to ActionRisk.READ_ONLY,
        "assistant.insights" to ActionRisk.READ_ONLY
    )

    fun normalize(call: ToolCall): ToolCall? {
        var risk = risks[call.name] ?: return null
        if (call.name == "android.tap") {
            val target = call.arguments["target"].orEmpty().lowercase()
            if (listOf("delete", "trash", "erase", "remove permanently").any(target::contains)) {
                risk = ActionRisk.DESTRUCTIVE
            }
        }
        return call.copy(risk = risk)
    }

    fun execute(call: ToolCall): ToolResult = clock.execute(call) ?: router.execute(call)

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
android.set_alarm(time) - Open Android alarm creation for a requested clock time. Requires confirmation.
android.set_timer(seconds,label) - Start a countdown through Android's real Clock/AlarmClock timer contract. Use seconds as an integer. No confirmation needed.
android.show_timers() - Open the Android Clock timer screen.
android.open_clock() - Open the installed Clock app when available.
android.stopwatch.prepare(label) - Prepare CASPER's persistent stopwatch but do not start it. Use when the user says things like “time me” and clearly expects a follow-up start command.
android.stopwatch.start() - Start/resume CASPER's stopwatch. If the user previously said “time me” and now says “start/go”, use this.
android.stopwatch.stop() - Stop CASPER's running stopwatch and return the elapsed time.
android.stopwatch.status() - Report current/last stopwatch elapsed time.
android.stopwatch.reset() - Clear the CASPER stopwatch.
android.share_text(text,subject) - Open Android's share sheet with requested text. Requires confirmation.
android.dial(number) - Open the dialer with a number prefilled; does not place the call automatically.
android.compose_sms(number,body) - Open the SMS composer with a recipient/body; does not send automatically. Requires confirmation.
notifications.recent(limit) - Read recently captured Android notifications with CASPER priority metadata.
notifications.digest(hours,limit) - Summarize important notifications from a recent time window.
notifications.search(query,limit) - Search captured notifications by app/title/body.
notifications.actions(id) - Show only direct-reply actions exposed by a live notification's Android RemoteInput contract.
notifications.reply(id,text,action) - Send text through a live notification's real direct-reply action. Never fires unrelated notification buttons. Requires explicit confirmation.
notifications.dismiss(id) - Dismiss one live Android notification by CASPER notification ID. Requires confirmation.
voicemail.status() - Report whether Android grants direct voicemail provider access, whether Phone-screen fallback is available, and whether cloud transcription is opted in.
voicemail.review(limit,transcribe_missing) - Review current voicemails. Uses Android's provider when role access exists; otherwise uses voicemail notifications and visible Phone-app transcript context. Missing provider transcripts may be cloud-transcribed only when the user enabled that setting.
voicemail.transcribe(id) - Transcribe one voicemail's audio through OpenAI gpt-transcribe only when Android exposes the audio and the user enabled cloud voicemail transcription.
voicemail.open_inbox() - Open the installed Samsung/Google/system Phone app so CASPER can inspect visual voicemail through Accessibility.
voicemail.screen_context() - Read the current Phone/voicemail UI plus recent voicemail notification signals.
voicemail.trash_batch(ids) - Move only high-confidence junk voicemail IDs toward deletion in Android's voicemail provider. Known contacts, missing transcripts, and ambiguous messages are protected. Destructive; requires confirmation.
voicemail.trash_visible() - On a single visible Phone-app voicemail detail screen, activate one unambiguous Delete/Trash control only if CASPER's hard junk gate also approves it. Destructive; requires confirmation.
voicemail.restore(id) - Try to restore a locally marked-deleted voicemail before carrier/source sync removes it. Requires confirmation.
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
monday.status() - Verify the locally configured Monday token and account.
monday.boards(limit) - List accessible Monday boards and IDs.
monday.board_info(board_id,item_limit) - Read board groups, real column IDs/types, and an item sample. Always use before unfamiliar Monday writes.
monday.items(board_id,limit) - Read Monday items with IDs, groups, and visible column values.
monday.create_item(board_id,name,group_id,column_values_json) - Create an item. column_values_json must use IDs from monday.board_info. Requires confirmation.
monday.update_item(board_id,item_id,column_values_json) - Update real Monday column IDs after inspecting board_info. Requires confirmation.
github.status() - Verify the locally configured GitHub fine-grained token.
github.repos(limit) - List repositories visible to the configured token.
github.issues(repository,state,limit) - Read issues for owner/name.
github.file(repository,path,ref) - Read a repository text file by path/ref.
github.workflows(repository,limit) - Read recent GitHub Actions runs for owner/name.
github.create_issue(repository,title,body) - Create an issue in owner/name. Requires confirmation.
github.comment(repository,number,body) - Comment on an issue or pull request number. Requires confirmation.
assistant.briefing() - Build an on-demand CASPER briefing from upcoming calendar, unread Gmail, notification priority, missions, and saved insights.
assistant.insights(limit) - Read CASPER's latest proactive assistant insights.
""".trim()
}

