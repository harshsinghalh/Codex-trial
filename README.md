# Huly for Android

A native Kotlin and Rust client for self-hosted Huly, targeting platform v0.7.426. Each installation starts with an empty server address. Connect to your own HTTPS server or follow the [Linux Docker setup](self-host/README.md). Your server settings, connection file and signing key stay on your devices.

**Development source for Android 0.1.2, build 4.** Production signing, physical device checks and live server testing remain open. This branch contains no APK. See the [verification log](BUILD_VERIFICATION_LOG.md) and [protocol parity matrix](PROTOCOL_PARITY_MATRIX.md) for the tests and feature coverage.

## Get the source

```sh
git clone --single-branch --branch huly-android https://github.com/harshsinghalh/Codex-trial.git huly-android
cd huly-android
```

Follow the [reference setup](#reference-regeneration) and [native build instructions](#native-runtime) before running the Android build. Keep Android SDK paths, private configuration and signing material outside version control.

## Continuing from the two source trees

[Integration notes](MERGE_REPORT.md) compare the two projects by feature. The public checkout includes the combined implementation and its test fixtures. The platform branch keeps its application ID, account vault, SQLCipher database, UniFFI bridge and delivery queue. Build the current branch as one Android project. The older standalone application has a different ID and storage format.

## Reference regeneration

Use Linux with Node 22 or newer, npm, Bash, curl, sha256sum and tar. Run `scripts/verify-phase0.sh` from the project root. It downloads checksum-locked reference archives to the ignored ref directory, installs the generator lockfile when necessary and compares generated artifacts byte for byte twice. To regenerate intentionally after reviewing an upstream change, run `node protocol-fixtures/generator/generate.mjs --write`. Review protocol and model changes before accepting new goldens.

The Huly-derived contract fixtures are generated under the upstream Eclipse Public License 2.0. Test request values belong to the local loopback server. Keep deployment credentials and signing keys outside the checkout.

## Native runtime

```mermaid
flowchart TD
  A[Kotlin client] --> B[UniFFI and JNA]
  B --> C[Account and config discovery]
  C --> D[Workspace session]
  D --> E[WebSocket RPC]
  D --> F[Hocuspocus]
  B --> G[Encrypted workspace store]
  G --> H[Document query and transaction reducer]
  G --> I[CRDT journal]
  I --> F
```

Use Rust 1.91.1 with rustfmt and Clippy, cargo-ndk 4.1.2, Android NDK r29, a C compiler, make, Perl, Python 3, JDK 21, Kotlin 2.2.21, and JNA 5.17.0. Install the Rust Android targets for the three packaged ABIs. The reference generator also requires Node. The development environment uses Linux x86-64.

```sh
rustup target add aarch64-linux-android armv7-linux-androideabi x86_64-linux-android
cargo install --locked cargo-ndk --version 4.1.2
export ANDROID_NDK_HOME=/opt/android-ndk-r29
export JNA_JAR=/opt/jna-5.17.0.jar
scripts/verify-native.sh
```

The NDK script builds the library for API 26 and newer, extracts the Android verifier Maven repository from the locked Cargo dependency, generates UniFFI Kotlin bindings and verifies exports, ELF alignment and checksums. The host check uses a second binding generated from the same metadata with JVM cleaner selection. Generated outputs stay in target/android. The SQLite database key comes from a per-partition secret provided by the caller. Keep seed material and tokens out of files, logs and build variables.

## Self-hosted deployments

For a private Linux Docker installation, run `python3 self-host/host.py up` from the source root. Follow the [private host and phone instructions](self-host/README.md) to verify the address and fingerprint. The connection file is generated locally and stays outside Git and the APK. Other installations start with an empty server address. The public build check rejects a configured manifest host.

If a JSON service or WebSocket handshake repeatedly returns a gateway error, the client pauses requests to that route. HTTP 429 and positive numeric Retry-After values start a pause immediately. The sign-in screens report the delay for the selected discovery or account service. The Android app sends no request to a fallback cloud or shared server.

Match the client contract to your server before enabling writes. Compare ref/huly-selfhost/compose.yml and the desired platform release, and follow the administration instructions in the pinned self-host repository. Use TLS and expose the Front config endpoint. Configure external workspace URLs reachable from the phone and allow WebSocket upgrades for Transactor, Collaborator and optional Pulse. Test the discovery JSON and the advertised Account endpoint from the same network as the phone. Keep the reverse proxy base path for relative services. Preserve origin-specific TLS configuration. Never reuse a tenant's credential on an unrelated origin.

## Optional mobile gateway

See the [self-host guide](backend-mobile-gateway/README.md) for the Redpanda delivery service, provider setup, Android opt-in, inline replies and optional media endpoint. The app can check the inbox without the gateway. Use the [verification log](BUILD_VERIFICATION_LOG.md) to distinguish local integration results from the remaining deployment and device gates. Publication remains on hold.

## Android client

Use JDK 21, the Android 36 SDK platform, Build Tools 35.0.0, platform tools, and the r29 NDK in the SDK ndk directory. Set ANDROID_HOME and ANDROID_NDK_HOME, install the Rust targets and complete the native steps above. Use a Linux host with sha256sum and Python 3. Run the checks from the repository root.

```sh
scripts/verify-android.sh
```

This builds two debug variants. The report verifies the packaged native binaries against the generated copies, checks the signing block and alignment, validates the launch activity and fonts, compares domain IDs with the TypeScript index and reads test XML and compiler stability reports. Generated binaries, signing materials and host-specific settings stay outside source control.

Start with the HTTPS base URL of a Front deployment. A QR image should contain that same URL without secrets, query strings or trust overrides. Use the advanced settings for an optional private root in PEM format or an SPKI pin. Endpoint overrides accept a JSON object of Front configuration keys and URLs. Review the Account service and Front certificate before entering credentials. A change to the Account URL on a saved profile blocks automatic reauthentication. Sign in again after verifying unexpected changes with the administrator.

Choose a saved account by checking both its label and server. The picker reads the encrypted workspace list before contacting the server. Type part of a name or URL slug to filter it. Open a saved row while the refresh is running, or use **Refresh** after reconnecting. **New workspace** requires a network connection. Use **Accounts and servers** to switch without signing out. To remove a profile, select **Sign out** and confirm the account and server.

Password, email codes, registration and recovery use the audited Account methods. Browser-based authorization requires an administrator-provisioned OAuth authorization-code client with S256 PKCE. It must use HTTPS authorization and token endpoints on the Account origin and issue an access token accepted by getLoginInfoByToken. The app displays its redirect URI. Stock v0.7.426 provider login redirects to web onboarding and has no native PKCE flow in the audited code. Do not supply a web provider's client secret. The app verifies the returned token with Account before persisting the profile.

The Android Keystore protects account credentials and independent 32-byte database seeds. The selected workspace bearer stays in the native session and is refreshed using selectWorkspace. The app can display cached workspace lists and records during reconnects. Signing out removes the account token and server profile. It preserves encrypted local databases and keys for pending offline edits on the same installation. Clearing the app's data destroys unsynced changes. The optional owner check locks the UI after backgrounding. The unattended outbox worker needs device-local key access and does not require interactive biometric approval on each send.

## Offline delivery and conflict review

The foreground app and WorkManager can open separate engines on the same encrypted file. In one Android process, only one sender per file may check a transaction, send it and settle the result at a time. Other workspaces can send independently. The session verifies the workspace account with `getAccount` before each batch. Reads and offline writes can continue while a sender waits for a reply.

On reconnect the client checks the transactor for the transaction ID, or the first child ID of a grouped write. If a refresh already includes a confirmed change, the client can replace the affected rows with current server documents and replay later local edits. A missing or malformed confirmation cannot authorize an overwrite. If the tenant restricts transaction history, verify retry behavior there before relying on this mechanism. A receipt lookup cannot guarantee exactly-once execution across devices or separate processes.

When another edit touches the same field, **Review** shows the queued operation and all its grouped edits. Select any text you need to keep before making a decision.

- **Keep queued** leaves the change in encrypted storage. Later mutations wait behind it.
- **Discard local edits** requires an active session. The client checks that the same group is still blocked and checks its receipt again. If the server already committed it, the client uses the server copy. Otherwise it removes that group's tentative changes locally, rebases later edits and schedules delivery. This action cannot undo a server write.

### Reproduce the offline workload

On Linux, use the native host prerequisites plus OpenSSL, Python 3.11 or newer and the Python package `websockets==16.0`. Run `stress-tests/verify-offline.sh` at the repository root. The script creates a temporary CA and a private encrypted store, binds only to loopback, and writes a successful measurement to `target/stress/offline-replay.jsonl`. It needs no tenant account.

A first process queues 500 issue creations, 500 increments, 500 board moves and 500 comments, and stages 500 file plans and their bytes while discovery is unavailable for at least 30 seconds. A second process reopens SQLCipher, uses the same native upload and outbox calls as the app, and checks each upload checkpoint. Two independent sessions then compete for the queue. An independent Python peer tracks the transaction history, reduces the edits and compares all 2,000 final documents and 500 files. The harness rejects duplicate mutation requests. It permits a repeated identical PUT to the same file key after a lost response.

The proxy carries TLS streams over local UDP sockets in both directions. It discards three of every ten datagrams and retransmits the discarded bytes in order. Two stalls last two seconds each. The peer closes four WebSocket replies mid-frame after committing their writes and interrupts two uploads. The driver checks account isolation, a stale discard decision, a competing edit and a lost receipt for a non-idempotent increment. The Linux peak RSS limit is 220 MiB for each driver process. This test measures the native host path. Android process scheduling, physical radio handoffs, live permissions and device memory still need separate checks.

## Documents and editor tests

The structured editor uses the native XML tree for storage. Unknown elements remain in Yrs. The Android view displays their data without rewriting them. The journal records each edit before the network layer sends a coalesced update. The server acknowledgement applies to the oldest corresponding sent watermark. The editor only reports a confirmed local journal head after the protocol confirmation. Local drafts and snapshots stay in the SQLCipher partition.

In a writable document or issue description, start a line with `/` or use **Add block**. Search accepts a command label or an abbreviation such as `/hd2`. The editor accepts English abbreviations with Arabic labels. Use the arrow keys to move, Enter or Tab to choose, and Escape to keep the input. Code blocks treat the slash as ordinary source text.

**Mention** and **Link issue** search the active workspace. The menu also links documents and inserts images from existing Drive versions and attachments. To insert a photo from the phone in a document or issue, choose **Drive image** or **Attached image**, then **From this device**. Review the preview, add a description and tap **Upload and insert** while connected. The editor uploads a resized copy under a random identifier without the original filename or EXIF tags. This foreground operation does not use the background Drive queue. A server may retain an uploaded object if insertion is interrupted. Type an issue title or identifier, or part of a name or filename. More results are available in pages of 30. Offline results depend on the records already cached for this workspace. Select a linked item to inspect it, then close the dialog to resume editing in place or use **Open item** to navigate.

A selection inserts a new block after the containing top-level block. For typed commands, the engine checks that the original text is unchanged and writes the insertion and text removal in a single Yjs update. Cancelling the picker makes no insertion. If a concurrent edit invalidates the selection, the editor reports the conflict. Check the updated line before retrying.

The six editor screenshot comparisons live under `android/core/editor/src/test/screenshots`. Run `./gradlew :core:editor:testDebugUnitTest` in `android` to verify the screenshots and input interactions. The fold test supplies a split viewport. Hardware posture, real IME behavior and accessibility still require device coverage.

Run scripts/verify-editor.sh after rebuilding the NDK libraries and host bindings. This includes the Gradle debug gate and scripts/verify-convergence.sh. Run both document instrumentation cases on a dedicated Android test device with `cd android && ./gradlew :feature:documents:connectedDebugAndroidTest` on an attached test device. Server interoperability, real device performance, live collaboration and release signing require additional verification.

The document tests exercise Android PDF rendering and a complete offline editing path. The latter sends Compose input through DocumentEditor and LiveEditor, selects Heading 2, formats part of the heading and verifies the saved blocks and mark range after reopening SQLCipher. The runner requires both cases by name. Compose test input does not reproduce a specific keyboard app, voice dictation or physical keyboard.

## Sign-in and workspace tests

From `android/`, run `./gradlew :feature:auth:testDebugUnitTest :core:engine-bridge:testDebugUnitTest`. The UI suite covers filtered selection during a slow refresh, confirmation before sign-out, credential clearing across servers, repeat code requests and folding features with system insets. The bridge tests check late responses, repeated requests and concurrent sign-out. If a user signs out or signs in again during discovery, the earlier request loses access to the saved bearer. A network operation already sent to the server cannot be withdrawn by this check.

The [sign-in image tests](android/feature/auth/src/test/screenshots) cover server entry, saved accounts, password, email code and the workspace picker. Each screen uses the six configurations listed below. Roborazzi verifies all 30 reference images. The tests also measure clickable controls. The synthetic accounts and addresses are local test fixtures. They require no real credentials.

## Command palette image tests

From `android/`, run `./gradlew :feature:command:testDebugUnitTest --tests '*PaletteVisualTest'`. The tests use the production panel and content with fixed offline search records, Robolectric API 35 native graphics and Roborazzi 1.47.0. The reviewed PNGs live in [the command module](android/feature/command/src/test/screenshots). The test task takes the images as inputs and always verifies them. To review a deliberate design change, inspect the generated comparisons under the module build directory and update only the affected references after checking their content. Rerun the tests in verification mode.

`scripts/verify-collaboration.sh` additionally checks all six named cases and their dimensions. Phone cases cover OLED, light, Arabic RTL and double text size at 360 × 800. The dark fold test injects a 16 dp separating hinge into an 840 × 840 window. The expanded dark case uses 1280 × 800. These tests exercise the palette surface. They exclude the underlying workspace, system keyboard, physical device posture changes and other screens.

## Collaboration

Open the command palette with **Search**, **Ctrl+K** or **Cmd+K**. On a phone, swipe up on the bottom tabs when they are visible. Use the up and down arrows to select an action or record, **Enter** to open it and **Esc** to close the palette. A selection follows its record if the results move.

The palette starts searching the encrypted cache as you type. After 240 ms without a query change, it also searches the connected workspace. Cached matches take precedence when a server hit has the same ID. The status line distinguishes a pending search, an unavailable source and an empty result. Switching to offline mode clears server matches. Returning online repeats the server query if the palette is still open.

The palette uses the larger available pane beside a separating hinge. On equally sized vertical panes it follows the reading direction. With the device language set to Arabic, search and action labels use Arabic. Search for an action in Arabic or by its English name. Actual record names come from the workspace.

The offline setting is scoped to a workspace on this device. It pauses new drain jobs and disconnects the live session. Switching back online resumes synchronization. A network request already in progress can still complete.

The tracker loads 500 issues at a time for the selected project. Use Load more issues to expand the list. Moving to the end requires the remaining ranks to load. Hold a card and slide it into the desired column or position. Long pressing an issue in list mode starts multiple selection. New issue identifiers require the server to increment its sequence. Issue descriptions share the native document editor. Opening a conversation loads the 200 most recent messages. Use Load earlier for more history. Jump to unread uses the account's read position and pending notifications, excluding messages sent by any of your account aliases. Mark read queues the matching notification updates and advances the cursor in the last batch. Voice notes require microphone permission and an active storage endpoint. Inbox snoozes last an hour and stay on this device.

Run `scripts/verify-collaboration.sh` after generating the native deliverables. The script verifies rank properties, encrypted storage groups, Kotlin tests, Compose stability reports and the packaged debug applications. The tests do not exercise a live production tenant.

### Self-hosted links

The app accepts a Huly URI with the same host, port and optional path prefix as the configured HTTPS front. Use the platform workbench paths for tracker identifiers, document slugs and message links. The active workspace slug must match, and multiple saved accounts on one host require account selection. For verified HTTPS links, pass `-PhulyAppLinkHost=your.domain` to the Android build and serve the Digital Asset Links document for the installed application ID and its signing certificate on that domain. Builds without the property claim no HTTPS host.

When the workspace exposes Hulypulse, an open conversation subscribes to its viewer and typing signals. The typing signal carries an identity and an object reference. Message text stays in the composer until sent. Expired signals disappear and missing service discovery leaves messaging available.

### Local query performance and cache upgrades

The `Query` options support local field projection and forward, nested and reverse lookups. A request such as `{"sort":{"rank":1},"offset":25,"limit":50,"projection":{"title":1,"identifier":1}}` orders issues by rank and exposes only the selected fields plus the identity, space and modification metadata. The rank stays available in storage. For a joined result, select the desired fields explicitly, for example `"$lookup.owner.name":1` with `"lookup":{"owner":"contact:class:Person"}`.

Workspace refresh fetches whole documents and resolves the server's lookup dictionary before committing a page. A local projection controls the visible result. The encrypted cache retains complete rows authorized by the server. Run `cargo test --locked -p huly-core -p huly-storage --test query_and_tx_parity` for the reference cases and `stress-tests/verify-offline.sh` for the split response and offline reopen.

Run `stress-tests/verify-storage.sh` on an idle host. It creates two disposable encrypted 100,000-document workspaces. The Cargo target directory receives `stress/collaboration-scale.jsonl` for board, filtered issue, projected issue, chat and full-text queries on fresh connections and `stress/search-scale.jsonl` for common, numeric and specific prefixes on a reused connection. Both runs check 100 samples per operation. See BUILD_VERIFICATION_LOG.md for the measurements and limitations.

Schema 3 adds one-, two- and three-character FTS5 prefix indexes. Opening an older cache upgrades it in one transaction. Allow temporary disk space for both indexes and the WAL. Older clients reject a newer cache schema. Back up the complete encrypted workspace and access keys before rolling a client back. Avoid clearing a workspace with unsent changes.

Run `stress-tests/verify-upgrade.sh` from the project root. It checks the SHA-256 of the [schema 2 Rust source fixture](stress-tests/fixtures/schema2-source.tar.gz) before extracting the previous engine. The fixture contains the original Cargo manifest, lockfile and Rust source from `8e846477e1051f8d4c5291dc705e3119697ab212` under this project's EPL-2.0 license. A source checkout is sufficient. It creates a disposable encrypted workspace with the schema 2 engine at `8e84647`, opens it with the current engine, attempts a downgrade and checks all 100,000 records after rejecting the pending edit. The test leaves the user's workspace untouched. A large migration can leave free pages in the database. The log gives the measured file sizes and time to open.

The palette ranks up to twice the requested number of recently indexed matches. Single-phrase search omits the common inverse document frequency factor from BM25 because it cannot change the relative order. Multiple phrases use the built-in BM25 function. A broad local prefix can omit older matches, so use more specific words when offline.

On 21 December 2026, the 100,000-document SQLCipher host run measured P99 of 1.654 ms for the issue board, 1.592 ms for conversations and 6.795 ms for prefix searches. Connection setup and key derivation were outside the timed section. Device frame times and launch latency still require separate measurements.

On first open, schema 1 is upgraded transactionally. The migration creates a replacement document table, rebuilds indexes and relinks the search entries by document ID. Allow working space for the previous and replacement tables. A newer unknown database version is rejected. The workspace model is restored from the same encrypted cache on subsequent offline opens.

### Inspecting workspace records

The generic detail view reads the installed model, including inherited properties and mixins present on a record. An edit is available for supported writable strings, numbers, booleans and date or timestamp values. Dates use ISO UTC. The inspector checks required values, numeric limits, precision and changes to the loaded record. Hidden fields are excluded. References and other complex types are read-only in this inspector. Server permissions still apply when queued changes synchronize.

### Calendar and schedule

Open Calendar after selecting a workspace. Day, three-day and week views can switch between a list and a timeline. Pinch to resize the timeline. Select a date in Month to open that day. Agenda covers the next 14 days. The widget uses the local schedule with the selected workspace's cached membership. Free/busy rows hide event details and have no event target.

Use **New** on a writable calendar to create a private event. Select the time zone through the device's time settings. The draft supports all-day dates, reminders, recurrence, guest email addresses and an HTTPS meeting location. For a recurring event, choose **This event** to create an exception or **Series** to change shared details. Existing exceptions keep their own details. The app records participant and reminder fields in Huly. Delivery of invitations and scheduled alerts still requires end-to-end verification.

Use **Plan** with a writable calendar and a resolved employee. Pick the calendar and day, then hold a task and drag it to a half-hour time or tap the task and time separately. Review the selection and confirm. The list includes open personal ToDos and assigned Tracker issues. An existing linked ToDo takes precedence over its issue. For a new issue assignment, the client queues a private ToDo and its free/busy slot together. Repeated local times include their UTC offset. Work slots can also be moved from the calendar event editor.

The event reader pages by document ID in groups of 400, up to 50,000 records per type. It resolves moved and cancelled exceptions by calendar, series ID and original start. The parser converts Huly's zero-based calendar months before expanding RFC 5545 rules in the event zone. An invalid event is counted separately in the view. The browser requires a matching membership before it offers changes.

Run `scripts/verify-imports.sh` to reproduce the recurrence, HR date and virtual office fixtures and the JavaScript rank comparison. Run `scripts/verify-collaboration.sh` for the Android host tests, debug builds and package checks. On a dedicated clean test device, use the following Android instrumentation tasks one at a time. Each variant has the same debug application ID.

```sh
cd android
./gradlew :core:engine-bridge:connectedDebugAndroidTest
./gradlew :app:connectedFossDebugAndroidTest
./gradlew :app:connectedPlayDebugAndroidTest
```

### Logging time on an issue

Use **Start timer** from an issue or the command palette. One foreground timer can run at a time. Android can show a notification with a pause action. The notification omits the issue title. Pause to review the elapsed time and description. **Resume** keeps the accumulated duration. **Log time** queues a Tracker report in decimal hours. The shortest report is 0.001 hour. A retry uses the same transaction and report IDs.

While the timer runs, the app saves progress in its encrypted vault every 15 seconds. After process loss it restores the last checkpoint paused. Time since the last checkpoint can be lost. Reports remain associated with the original server, account, workspace and issue.

### People, recruiting and time off

Open **People**, **Employees** or **Organizations** to follow membership links. Choose a phone or email entry to open the system dialer or mail app. For an active colleague, the chat action looks up the exact pair of workspace accounts before creating a private conversation.

In **Applicants**, choose a vacancy and drag a card to a valid stage or use its Move action. Applicant details link to the candidate, the vacancy and the associated interview reviews. Open a review to read opinions and update the verdict when permitted. A candidate PDF is downloaded to a temporary file in private app storage and removed on close or cancellation. The app also removes abandoned temporary previews when another preview starts. Preview bytes have no separate file encryption.

In **Time off & departments**, choose a request type, the first and last days of absence, and an optional description. Dates are inclusive. Overlap checks cover earlier pages and pending local requests. Under **Departments**, expand a team and select a staff profile. Leads and managers can request leave for active employees in their department tree. Delegated requests require a connection so the app can check account, department ancestry, dates and the current manager list. The server still decides whether to accept the write. Requests created concurrently on other devices can require reconciliation.

### Virtual office

Choose **Virtual office** to filter by floor or search by room or participant. Open a person or room for details. The office requests a transient roster when visible and every 15 seconds while connected. **Refresh** requests a new snapshot. The room directory distinguishes unavailable presence from an empty room.

#### Joining an open room

The selected server must advertise `LOVE_ENDPOINT` over HTTPS and `LIVEKIT_WS` over WSS or HTTPS through its Front configuration or the profile's service overrides. Preserve reverse proxy prefixes. LiveKit signaling must work on the configured origin without a redirect to another host. Use the profile's private CA and key pin settings where appropriate. The same optional pin applies to the media endpoint. A deployment with a different public key on that endpoint will fail the pin check.

Choose **Join video room** or **Join audio room** from an eligible room. The app requests microphone permission, plus Bluetooth and notification permissions on Android versions that support them. Calls start muted with the camera off. Direct entry requires an active employee and an open shared audio or video room. Personal offices, reception and Do not disturb rooms remain view-only.

When the selected server also provides `PULSE_URL`, tap **Knock** for an occupied shared room that requires approval. The person in the room can choose **Admit** or **Decline**. Choose **Invite** in a connected call to find an active colleague by name. The colleague can accept or decline from any section of the foreground workspace. Android handles one outgoing request at a time. **Cancel request** stops the request. Unanswered requests time out after one minute. After approval or invitation acceptance, tap **Join room** within 15 seconds. If permission takes longer, request entry again.

Requests stay online and expire when a sender stops refreshing them. The Rust client checks room and employee state again and requires a participant to remain in the meeting. The upstream knock response carries the meeting ID and decision only. It cannot identify the approver. A server that needs authenticated room-level admission must also enforce authorization when issuing media grants.

Use **Unmute** to speak and **Output** to choose an available earpiece, speaker, headset or Bluetooth device. On supported phones Android Telecom manages audio focus. A call that cannot obtain focus cannot start. **Camera on** requests camera permission. **Share screen** invokes Android's capture consent dialog each time. Android's protected windows remain protected, including Huly when screenshot protection is enabled. **Audio only** stops local video and projection, unsubscribes from remote video and keeps voice. **Receive video** resumes remote video without restarting local capture.

**Minimize** keeps a movable call tile over Tracker, Docs and other sections. Tap it to restore controls. **Picture-in-picture** opens the system video window when supported. Use **Leave** or the ongoing call notification to hang up. Changing workspace, selecting offline mode, ending the app task, sign-out or a failed access recheck also ends the call. A failed or interrupted join may need the server's normal presence cleanup. A hang-up never enters the offline outbox.

#### Media verification

Run `scripts/verify-imports.sh` for the audited wire examples, `scripts/verify-collaboration.sh` for host and packaging checks and the Android instrumentation commands above for the native room and video renderer check. The renderer test opens no network connection and does not publish media. Use a disposable self-hosted workspace with two distinct active employees for the remaining checks.

1. Join an open room on two devices. Confirm both rosters show the expected people, no duplicate seats, and initially silent local tracks. Verify voice, mute and camera in both directions.
2. Change audio output while a Bluetooth headset connects and disconnects. Trigger a competing call. Check system mute, denied routing, service notification controls and recovery after interruption.
3. Rotate, fold and unfold, navigate to Tracker and Docs, enter PiP, then return to the call. Test projection denial, stop from Android's capture UI, re-consent and both bandwidth modes.
4. Revoke membership, change room access, disconnect the network during entry and repeat with an expired grant. Confirm capture stops, credentials stay out of logs and a stale notification cannot end a later call.
5. Check the same steps on a second server profile, including a reverse proxy prefix and the deployed certificate policy. Record device models, SDK versions, server revision and redacted outcomes in the verification log.

6. In a shared room, change Open to Knock from the web client. Knock from Android, cancel, retry and decline. Repeat with approval. Verify a stale reply cannot enter a different room. Then invite an Android employee while they are in Tracker. Decline once, then accept and join. Repeat with access revoked, with the inviting client disconnected and with the room switched to DND. Verify an expired invitation never starts media.

The Rust workspace tests use the OpenSSL command line for a temporary loopback CA and server certificate. The test creates these in a temporary directory and removes them before the clients start. Run `cargo test --locked -p huly-uniffi --lib two_clients` for the two-session test alone.

### Drive and shared content

Choose a drive and folder to upload through the Android document picker, or share text, links and files from another app. Review the destination before sending. The receiver accepts up to 32 distinct content URIs and 64,000 text characters. Delivery requires access to the selected workspace and read permission for each URI. The upload worker runs when connected and respects the workspace offline switch.

Open a file’s version history and select **Keep offline**. Under **Drive → Offline**, open an image, PDF, audio, video or text file, export a copy to the system document picker, or remove a pin. Text display is limited to the first 128 KiB. The cache limit defaults to 256 MiB per workspace and is adjustable up to 4 GiB. Pinned bytes can exceed it. Removing a pin permits eviction, so set the limit to zero to discard unpinned cache content. SQLCipher stores the job details and file index. Staged and cached media bytes live in app-private no-backup storage and have no separate file-level encryption.

### Android widgets and Quick Capture

In the workspace drawer choose **Home screen widgets** and opt in to one workspace. Add My issues, Unread inbox or Today’s schedule from Android’s widget picker. Widgets display local cached data. The launcher may retain visible titles until it processes a refresh. Hide widget content before sharing the screen. Enabling app lock clears the selected widget workspace. The Quick capture tile can be added from Android’s Quick Settings editor. It opens the new-issue form. Choose the destination and review the issue before submitting.

### Local release package check

With the native payloads generated and Android Build Tools installed, run `scripts/release-check.sh check`. Use `HULY_GRADLE_WORKERS=1` on a memory-constrained host. The command builds both unsigned release variants with resource shrinking and R8 full mode. It checks for a mapping file, archive integrity, package name, SDK levels, launcher, release flags, alignment and the exact Rust library for each ABI. It has no remote publication step.

Keep production keys and passwords outside the checkout. The sign-foss and sign-play modes of release-check.sh require an externally provisioned keystore and a separately trusted certificate fingerprint. Production signing, application-specific Baseline Profiles, bundle verification, hardware results and the rest of the original release requirements are tracked separately. See BUILD_VERIFICATION_LOG.md for the checks that have actually run.

### First release signing on your own computer

Use the offline signing kit for the first direct-install FOSS release. It targets `io.huly.android`, version 0.1.2, code 4. The debug app uses `io.huly.android.debug` and has separate app data. Neither the signing tool nor its input requires a server account.

1. Build the signing kit from source using the instructions below, or extract your existing kit into a writable folder. Keep the production directory beside the signer. Use a full JDK 21 on your computer. The packaged signer needs no Android SDK, Gradle or online signing service.
2. Open a terminal in the folder containing `Sign-Huly.jar`. Run `java -jar Sign-Huly.jar`. If this installation already has an established release key, cancel the creation prompt and restore the original folder before continuing.
3. For the first release, type `CREATE` and enter the new password twice. Use a unique password with at least 12 printable ASCII characters. The terminal hides typing. The tool generates the identity with the local JDK keytool. It checks the APK signature and certificate before writing `Huly-Android.apk` beside the signer.
4. Back up the entire `Huly-Android-Keys` folder in your home directory to private, protected storage. Keep its password separately. The folder contains `Huly-release.p12` and `certificate.sha256`. The alias is `huly-release`. Keep both files and the password out of Git, chat and distribution packages.
5. Copy only the signed APK to a test phone. Open it there and enter your Huly server's HTTPS address. Use a test account until release validation finishes. The APK under `production/` is unsigned and is only an input.

For updates, increment versionCode, rebuild and use the same key folder. On another computer restore the folder under that user's home directory before running the signer. Compare its public certificate fingerprint with the independently saved first-release fingerprint. A missing file, a changed fingerprint or a pre-existing output stops signing. Preserve any older APK elsewhere before running again. If key generation succeeded but signing was interrupted, keep the key folder and rerun the same command.

The offline tool verifies its packaged APK and Android signing library against build-time hashes. The kit also contains the R8 map, available native symbols, component inventory, native file provenance and SHA-256 list. Keep those files for diagnosing this specific build. Signing alone grants no publication approval.

#### Rebuild and test the signing kit

After the native build, run these commands from the project root. Use an empty destination outside the repository. The packaging step uses the unmodified Android Open Source Project apksig 8.11.1 JAR resolved by Gradle and its included Apache 2.0 license. Only the new signing utility needs to be compiled. The test driver requires pexpect 4.9.0 on a POSIX host.

```sh
scripts/release-check.sh check
scripts/verify-bundles.sh
scripts/verify-inventory.sh
python3 scripts/signing/assemble.py ../huly-signing-kit
python3 scripts/signing/test_signer.py ../huly-signing-kit
```

The test creates its own temporary home, signs a copy twice and verifies it independently with the SDK. CI uses only disposable keys. The private signing workflow does not upload the app, register a Play app or configure Firebase. For the existing externally managed signing path, keep using `scripts/release-check.sh sign-foss` or `sign-play` with the trusted keystore, alias, passwords and fingerprint supplied outside the checkout.

To repeat the signed release smoke check, use a dedicated, unlocked English-language Android emulator with a tall portrait screen and a clean first installation. Install a disposable signed copy of the universal FOSS APK there and run the following against that same file. This stops and relaunches the app, verifies the installed file hash and protected window, checks for a blank server address and submits an invalid HTTP address. Run it only on an isolated emulator. No personal server is required.

```sh
python3 scripts/verify-release-launch.py "$SIGNED_APK" --serial "$ANDROID_SERIAL"
```

Use the physical device startup suite below to measure performance. The emulator smoke check does not measure the launch threshold.

#### Inspect unsigned packages

After both unsigned APKs are available, run `python3 scripts/verify-release-payload.py` with LLVM or GNU readelf on PATH, or with ANDROID_NDK_HOME configured. It checks that R8 removed JNA's desktop adapter, retained the native bridge names and packaged the required libraries for every supported ABI. It also checks every shared library's ELF alignment and the presence of nonempty ART profile files. Profile presence alone does not demonstrate application-specific training or frame timing.

Run `HULY_GRADLE_WORKERS=1 scripts/verify-bundles.sh` from the project root to build both unsigned App Bundles and their APKs. The script runs the Android plugin’s Bundletool validator, checks archive integrity, then compares all packaged DEX, native and ART profile files byte for byte across each pair.

## Tracker views and triage

In **Issues**, choose a project and open **Views**. Group by status, assignee, priority, component or milestone, or choose **None**. Sort by rank, priority, most recent change or due date. Filter by status and priority. For assignee, component and milestone, select **Any**, **Unassigned** or a specific entry. The assignee picker resolves project members and people on loaded issues. These filters run against cached issues before the result limit. **Find in loaded issues** narrows the visible page by title or identifier. **Load more matches** grows the filtered window by 500. The board keeps its own rank window so hiding issues in a list does not change the neighbors used for drag and drop.

**Apply** changes the current view. **Save and apply** stores a named view in the encrypted workspace database for this account and project on this device. Each project allows 64 names of up to 64 characters. Select a saved view to reuse, replace or delete it. Deletion asks for confirmation. The current view button shows a matching saved name or **Custom view**. Search text and selection are temporary.

Swipe an issue in either direction or tap **Triage**. Review the proposed status and priority before choosing **Save changes**. Long press a row to select multiple issues. Use the component, milestone and priority actions for the selection. A changed or missing row invalidates the selection. Clear it and review current values before trying again. The same component and milestone pickers are available in issue details and when creating an issue or sub-issue. **Unassigned** clears a reference. Use **Load more choices** to page through large project catalogs.

Issue details fetch parent, related and blocking links separately from the board. **Next links** pages through groups of 50. A target without a resolved issue stays visible by ID. Use **Load more sub-issues** to expand the ranked children and **Show issues this blocks** to inspect the reverse dependency. Opening a child loads its own links. Assignee grouping and filtering do not modify assignments.

## Build inventory and provider isolation

[Dependency inventories](verification/components/README.md) describe the gateway and both Android release runtime inputs. After the native build, run `scripts/verify-inventory.sh` with the documented Python dependencies. The script checks local license declarations, resolved file hashes, CycloneDX schemas and reproducibility. The Gradle provider check covers debug and release classpaths. Both the debug package report and the release payload audit inspect DEX class definitions for cross-distribution code and required Android components.

## Verification workflows

The Android workflow runs the native and Android host checks, verifies component declarations, checks unsigned APKs and App Bundles and runs all four device suites on an emulator. It runs storage and network stress serially in a separate job. The gateway workflow uses a disposable Redpanda broker, tests the host bridge and checks image startup. Both workflows have read-only repository permissions, with no publishing or production signing steps.

### Reproduce the emulator gate

After the native and debug builds, assemble the device suites and run the result-checker regressions from the repository root.

```sh
(cd android && ./gradlew :core:engine-bridge:assembleDebugAndroidTest :feature:documents:assembleDebugAndroidTest :app:assembleFossDebugAndroidTest :app:assemblePlayDebugAndroidTest)
python3 scripts/test-device-checks.py
python3 scripts/test-release-payload.py
python3 scripts/verify_device_packages.py
sdkmanager --install "platform-tools" "emulator" "system-images;android-35;default;x86_64"
scripts/verify-emulator.sh
```

CI also runs the [Redpanda to Android integration](backend-mobile-gateway/README.md#redpanda-to-android) with its own disposable broker. The workflow uses a fresh x86_64 Android 15 emulator on a KVM-enabled Linux runner. The launcher needs an unused emulator port 5580. It creates the AVD in a temporary directory and removes it on exit. For a different booted disposable AVD, unlock the screen, disable animations and pass its exact serial to `python3 scripts/device_checks.py --serial emulator-5554`. The runner refuses to overwrite existing test packages or debug app data. It uses a separate ADB transfer and install with a shared 300-second limit, then uninstalls each suite's packages before installing the next distribution.

Before installation, `scripts/verify_device_packages.py` checks the two debug applications and four test APKs. It reads their signatures, application IDs and DEX class definitions. It checks each test runner and target, requires matching signers for each app and its test package and confines the gateway probe to the bridge test APK. Both UI test packages must define the Espresso accessibility entry point, Compose test rule extension and the Accessibility Test Framework validator. The audits reject device test classes in the wrong suite. They also reject these test libraries, the registered device tests and their nested classes in application DEX files and R8 mappings. These packaging checks are separate from running the accessibility assertions on Android 14 or later.

The gate requires matching start and success events for every named test, followed by one successful JUnit summary in the final result and a successful runner exit. A suite timeout at 600 seconds always fails. On timeout the runner reports the last recognized test and status when available. Status 1 means started and 0 means completed. Neither a partial event stream nor an interrupted summary certifies a suite. The two app tests must pass in both FOSS and Play. If you add a device test, update the expected identities in `scripts/device_checks.py` as part of the same change.

On slow software emulators the Android runner can spend most of its time searching dependencies before the first test starts. To move discovery to the host, run `python3 scripts/device_checks.py --serial emulator-5554 --host-discovery` with Android SDK Build Tools 35.0.0 in `ANDROID_HOME`. The host reads the compiled JUnit 4 annotations in all four test APKs via `dexdump -a` and checks the complete set of methods before installing anything. It passes whole classes to AndroidJUnitRunner. Unexpected tests, missing tests, unsupported classes or malformed output fail the run. The same 14 start and completion pairs, four results and existing deadlines apply. The default CI path continues to run on-device discovery.

### Physical devices

On a dedicated clean Android test device, run the connected tests from the android directory. Use a fresh app data directory for the onboarding test. The two debug distributions share an application ID, so run them sequentially.

```sh
./gradlew :core:engine-bridge:connectedDebugAndroidTest
./gradlew :feature:documents:connectedDebugAndroidTest
./gradlew :app:connectedFossDebugAndroidTest
./gradlew :app:connectedPlayDebugAndroidTest
```

The bridge suite exercises Android Keystore, isolation across two servers with the same account and workspace IDs, native SQLCipher persistence, device-key rotation, offline mutations, document editing and rendering. DeviceEditorTest checks stale command rejection and reopens an Arabic image insertion through the native encrypted journal. The app suites exercise first launch and local LiveKit renderer initialization. First launch enables Espresso accessibility checks and passes its validator to Compose on API 34 and newer. Use that API range for Compose accessibility coverage. Use a real supported device for performance measurements. Keep real workspace, provider and signing credentials out of logs and the repository.

## Account transport regression

Run `cargo test --locked -p huly-uniffi --test account_wire` from the repository root with OpenSSL available. This exercises the production native account bridge over loopback HTTPS on dynamically assigned ports. The tests compare received requests to the pinned Huly account fixtures, check authorization header separation across two servers, and exercise nested workspace status and failure handling. They generate short-lived certificates in disposable directories. No external account or test credentials are needed.

## Startup profiles and cold launch

The `android/baselineprofile` module uses AndroidX Benchmark 1.4.1 and the matching Baseline Profile Gradle plugin. It trains a clean server-entry launch for both Startup and Baseline Profiles. A second Baseline Profile journey expands certificate and service settings. Neither journey connects to a server or needs an account. The separate `io.huly.android.benchmark` target and its sign-in redirect are isolated from the normal app. The runner is `io.huly.android.performance`. The benchmark target is minified, profileable and signed only for local testing.

To assemble and inspect the four test runners and the merged target manifests without a phone, generate the native Android bindings and run the following from the repository root.

```sh
python3 scripts/test-startup.py
python3 scripts/verify_startup.py --build-only
```

For real training and measurement, connect one dedicated, unlocked physical Android 14 or later device with ADB authorization. Use a clean test environment with the default font size, an English or Arabic locale and no existing performance runner or benchmark package. Disable battery saver. Never use a device holding production credentials. Pass the serial reported by `adb devices`.

```sh
python3 scripts/verify_startup.py --serial "$ANDROID_SERIAL"
```

The script runs profile generation and measurement separately for FOSS and Play. Review the generated `baseline-prof.txt` and `startup-prof.txt` in each flavor's `android/app/src/<flavor>Release/generated/baselineProfiles/` directory. The plugin reads those profiles during release builds. The gate requires both files to be refreshed and to contain the app entry point. Training requires stable profiles. The benchmark uses cold starts and required profile compilation. All ten individual time-to-initial-display samples per distribution must be below 450 ms. The script checks the device fingerprint, Android version and report freshness, then prints the median, maximum and report path. Archive the raw reports and traces privately. Never commit a device identifier or a test signing key.

Rebuild and recheck the unsigned APKs and bundles after training. A build-only run and library-contributed ART profiles cannot establish that application training or the performance budget passed. The clean first launch is separate from signed-in navigation, large-list jank, memory and endurance measurements.
