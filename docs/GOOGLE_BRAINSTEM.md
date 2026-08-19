# CASPER Google Brainstem

CASPER v0.4 adds a native Google Identity Services authorization connection and read-only Workspace tools.

## v0.4 scope

CASPER requests the minimum first-pass scopes needed to understand the user's Workspace without mutating it:

- Gmail read-only
- Google Calendar read-only
- Google Drive read-only (also lets CASPER find/export Google Docs and Sheets)
- Google Contacts read-only
- Google account email for connection labeling

Write/send/edit scopes are intentionally deferred. They will be requested incrementally only when CASPER gains the corresponding action tools and permission/confirmation policies.

## Current tools

- `google.status()`
- `google.gmail.search(query,limit)`
- `google.calendar.upcoming(hours,limit)`
- `google.drive.search(query,limit)`
- `google.drive.read(file_id,mime_type)`
- `google.contacts.search(query,limit)`

The Drive reader currently supports Google Docs, Google Sheets, and text-like Drive files. PDF/binary Drive parsing remains a separate reader path.

## Google Cloud setup

CASPER's ChatGPT/Google connection does not transfer credentials into the APK. The Android app needs its own OAuth client.

1. Create/select a Google Cloud project for CASPER.
2. Configure the Google Auth Platform consent screen.
3. Keep the app in Testing while CASPER is private and add the owner's Google account as a test user when required.
4. Enable:
   - Gmail API
   - Google Calendar API
   - Google Drive API
   - People API
5. Create an **Android OAuth 2.0 client**.
6. Package name: `com.casper.ai`
7. Use the SHA-1 from the exact CASPER signing certificate.

CASPER's GitHub Actions workflow now keeps a stable development debug signing key in the repository's Actions cache and includes `signing-report.txt` next to every debug APK artifact. Use the SHA-1 printed in that file when creating the Android OAuth client.

If CASPER later moves to Play App Signing or a permanent release signing key, create/update the Android OAuth client for that signing certificate as well.

## Token behavior

Google Identity Services returns a user access token to the Android app after authorization. CASPER stores the token encrypted with Android Keystore.

If Google returns HTTP 401, CASPER deletes the stale local token and asks the user to open Settings → Google Brainstem → Connect / Refresh. Previously granted scopes usually allow Google Identity Services to return a fresh token without asking for consent again, though Android may surface account/consent UI when necessary.

This v0.4 client-side connection is intended for interactive and wake-session access. Truly unattended, long-running proactive Google access will later use CASPER's secure backend/offline-authorization path so refresh tokens do not live in the Android app.

## Security boundary

- OAuth access token: Android Keystore-backed secret vault.
- No Google refresh token is stored in the Android APK in v0.4.
- All Google tools in v0.4 are classified `READ_ONLY`.
- Disconnect invokes Google Identity Services revocation and only clears the local connection after revocation succeeds.
- A 403 response points the user toward missing API enablement or scope/project configuration rather than silently falling back to UI scraping.

## Test checklist

After the Google Cloud Android OAuth client is configured:

1. Install the matching CASPER APK.
2. Open Settings → Google Brainstem.
3. Tap **Connect Google**.
4. Authorize the requested read scopes.
5. Test:
   - “Search Gmail for interview”
   - “What's on my calendar?”
   - “Search Drive for resume”
   - “Read that Drive file” after CASPER returns its file ID/MIME type
   - “Find contact Dad”
6. Verify every operation appears in CASPER's activity/audit flow as normal agent/tool work.
7. Tap **Disconnect** and confirm future Google tool requests report that Google is disconnected.
