# Android architecture

## Personal space

The app reads a project file through the Android document picker. PersonalModel holds the current page and any unsaved edit. PersonalApi sends credentials only to the chosen project, never follows redirects and uses bounded responses. It requests up to 41 rows to show 40 items and decide whether a next page exists. A save or delete includes the last revision the user saw. If another device changed the row, the editor stays open so the user can keep a copy.

Auth manages the identity. PostgreSQL holds notes and tasks. Storage holds private files. The mobile client uses authenticated requests for file downloads. It stores no service key and needs no server maintained by the phone owner. See [the project setup](PERSONAL.md) and [database checks](../supabase/tests/configuration.sql).

## Team workspace

An Android application module contains package-level boundaries. MainActivity handles the launcher, OAuth, optional verified document links and notification inbox hints. It clears incoming intent data. File links require an authenticated server lookup. Push payload URLs are never opened. The model keeps navigation, the current list, a draft and the active file in memory. A phone uses bottom navigation. The layout switches to a rail at 700 dp. Connectivity is required for server state.

* **auth** owns immutable origins, PKCE, callback checks, token expiry, refresh and removal. Vault writes AES-GCM records to atomic files under noBackupFilesDir with a nonexportable Android Keystore key. Slot names are authenticated. The grant record contains a refresh token. The access token stays in process memory. Optional local chat drafts are scoped to the active grant, room and thread. A new sign-in cannot reopen them.
* **data** wraps OkHttp and parses bounded JSON responses. Op pins version and required keys. Workspace adapts server objects into pages and translates supported mutations into the exact request bodies. Mutations carry a client nonce. Retrying an unchanged confirmation preserves that nonce.
* **live** runs while the activity is visible. It checks the negotiated WebSocket protocol, bounds pending frames and deduplicates up to 512 event IDs. Incoming events trigger a fresh authorized query after a short delay. Resume state belongs to the session. Reconnect uses jittered backoff. Push registration is opt-in. Firebase token refresh schedules a network-constrained job. The worker reads the current encrypted registration and reacquires the token.
* **transfer** grants read access only to a user-selected file. WorkManager receives an opaque run ID. Encrypted metadata holds the URI, checksum, upload ID, folder and owning session. A resumed transfer rehashes the source, checks the remote length and seeks to the server offset. Download uses a system-created destination. The provider controls removal of partial files.
* **editor** is the only WebView boundary. A grant is requested after selection. The native model owns the document identity. WebView handles the trusted Office page and reports save, close or error messages. Renewal requires a fresh grant matching access and audience, with later expiry, before the old grant expires. The normal shell never navigates inside a browser view.
* **ui** provides Compose panels, theme choices, single-screen navigation, forms and details. The browser owns credentials. Screens display generic error descriptions, never raw server responses.

The Gradle catalog pins Kotlin, Android plugins and direct dependencies. The Android test APK runs an Instrumentation entry point with Android's accessibility APIs. The JVM suite uses JUnit and a JVM JSON implementation. A separate test-only Node fixture calls the actual upstream server helpers to create two synthetic users, seed data, complete consent and approve a policy-gated message. It is excluded from application packages.

## Recovery and forms

The activity renders the active editor, task form, item details or account confirmation inside the native window. For a form, the model owns the entered fields and freezes one mutation including its idempotency key during submission. An approved retry reuses the same key. In-progress form contents survive rotation while the Android view model survives. Process death is a different case. Only an explicitly saved chat draft has local recovery. The task browser keeps the task list ID and selected server filter in its page state.
