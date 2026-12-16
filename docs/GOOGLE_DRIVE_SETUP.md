# Google Drive setup (one time, ~10 minutes)

The app uploads only the photos you choose, into **Chemistry Photo Journal / &lt;Project&gt;** in your
own Google Drive. It asks for the narrow `drive.file` permission, so it can only see files and
folders it created itself.

No client ID or secret is put into the app. Google recognises an **Android OAuth client** by the
app's package name plus the SHA-1 of the key that signed the APK, so you only register those two
values once in Google Cloud.

| Value | Debug APK from CI / this repo |
|---|---|
| Package name | `com.shamle.chemphotojournal.debug` |
| SHA-1 certificate fingerprint | `7C:F4:93:65:30:5A:39:CB:B7:D2:6C:9D:9F:EB:DA:FB:36:49:A4:98` |

Every debug APK (local or GitHub Actions) is signed with the committed `app/debug.keystore`, so this
SHA-1 never changes. You can check it with
`keytool -list -v -keystore app/debug.keystore -storepass android -alias androiddebugkey`.

## Steps
1. **Create a project.** Open <https://console.cloud.google.com/>, sign in with the Gmail account you
   will upload to, then *Select a project → New project*, name it e.g. `Chem Photo Journal`, *Create*.
2. **Enable the Drive API.** *APIs & Services → Library*, search **Google Drive API**, *Enable*.
3. **Configure the OAuth consent screen** (*APIs & Services → OAuth consent screen*, called
   *Google Auth Platform → Branding / Audience* in the newer console):
   - App name `Chemistry Photo Journal`, user support email = your Gmail, developer contact = your Gmail.
   - Audience / User type: **External**. Publishing status: leave it in **Testing**.
   - *Test users → Add users*: add your own Gmail address. Only test users can connect while the
     app is in Testing.
   - Scopes (*Data access*): add `https://www.googleapis.com/auth/drive.file` (listed as
     "See, edit, create and delete only the specific Google Drive files you use with this app").
     Adding it here is optional for testing but makes the consent screen accurate.
4. **Create the Android OAuth client.** *APIs & Services → Credentials → Create credentials → OAuth
   client ID* (or *Google Auth Platform → Clients → Create client*):
   - Application type: **Android**
   - Package name: `com.shamle.chemphotojournal.debug`
   - SHA-1 certificate fingerprint: `7C:F4:93:65:30:5A:39:CB:B7:D2:6C:9D:9F:EB:DA:FB:36:49:A4:98`
   - *Create*. There is nothing to download and nothing to put into the app.
5. Wait a few minutes (new clients can take up to ~5 minutes to become active).
6. **Connect in the app.** *Settings → Google Drive → Connect*, pick your account and allow access.
   The screen then shows your email. The first upload creates the folder
   `Chemistry Photo Journal` and the project's sub-folder.

## Troubleshooting
| Message in the app | Meaning / fix |
|---|---|
| "OAuth client not configured — see docs/GOOGLE_DRIVE_SETUP.md" | Google returned `DEVELOPER_ERROR` (code 10): no Android OAuth client matches this package + SHA-1, or it is not active yet. Re-check step 4 (package ends in `.debug`) and wait a few minutes. |
| "Access blocked: … has not completed the Google verification process" (Google page) | Your account is not a test user. Add it in step 3. |
| "Reconnect Google Drive in Settings to continue uploading" | The grant was revoked or expired. Open Settings → Google Drive → Connect. |
| Uploads fail with 403 "Google Drive API has not been used in project …" | The Drive API is not enabled (step 2). |

A release build (different package/signing key) needs its own Android OAuth client with that
package name and the release key's SHA-1. In Testing mode Google may ask you to re-consent about
every 7 days; that is expected. Disconnect in the app revokes the grant; uploaded files stay in Drive.
