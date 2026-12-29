# Protocol and model coverage

The development reference is hcengineering/platform v0.7.426 (ccefccd8d0361d3c8612d508071b777aa833826d). The deployment comparison is hcengineering/huly-selfhost ca3808a57c83518b971343df7d073753f38796ed. The release tag and the deployment compose file can expose different services.

## Source index

The machine-readable index in [contracts.json](protocol-fixtures/golden/contracts.json) is part of this matrix. Each model records the source path, line, decorator arguments, inheritance, declared fields, type expressions and optionality. The ids list indexes statically declared class and mixin references. Dynamic registrations require the tenant model. Each entry in accounts is a statically named RPC method. The transport list covers connection request literals. Front lists the base discovery keys before extraConfig. The development and selfHost lists record the actual services in the two compose files. The sources map records SHA-256 of the relevant source files.

| Plugin | Decorated types | Audited contract | Source verification |
|---|---:|---|---|
| tracker | 14 | Projects, issues, states, priorities, milestones, reports | models/tracker, transactions.json |
| chunter | 7 | Spaces, channels, direct messages, threads | models/chunter, transactions.json |
| document | 3 | Document, snapshot, teamspace, MarkupBlobRef | models/document, crdt |
| drive | 6 | Drive, folder, file, version | models/drive |
| calendar | 7 | Calendars and events | models/calendar |
| time | 5 | Slots, days and tasks | models/time |
| contact | 15 | People, employee, organization, channel | models/contact |
| recruit | 5 | Vacancies, applicants, candidates | models/recruit |
| hr | 5 | Departments and requests | models/hr |
| love | 7 | Rooms, floors, participants | models/love |
| notification | 16 | Contexts, inbox notifications, subscriptions | models/notification |
| inbox | 0 | Workbench app registration using notification data | models/inbox/src/index.ts |
| card | 11 | Cards, tags and communication metadata | models/card, http.json |
| view | 10 | Filters, preferences, presentation configuration | models/view |

## Reference paths

| Contract | Upstream code | Wire and verification |
|---|---|---|
| Front | server/front/src/index.ts | GET /config.json, extract front keys in generator/contracts.mjs |
| Account | foundations/core/packages/account-client/src/client.ts | POST to advertised URL, method and named params, Bearer when authenticated. 13 loopback calls in http.json |
| Transactor | client-resources/src/connection.ts and rpc/src/rpc.ts in foundations/core/packages | hello id -1 in text, negotiated msgpackr records and bundled strings. Server can compress subsequent responses using raw Snappy. Requests stay uncompressed. Plain ping. 12 binary frames including errors and repeated records |
| Client shorthand | foundations/core/packages/client-resources | findAll has class, query, options. findOne is resolved with a limited query. loadModel has timestamp and hash |
| TxCreateDoc, TxUpdateDoc, TxRemoveDoc, TxMixin | foundations/core/packages/core/src/tx.ts | TxFactory and TxProcessor, 500 transactions and 150 final documents |
| TxApplyIf | same | 50 conditional envelopes with independently computed outcomes |
| Collection CUD | same | Factory adds collection, attachedTo and attachedToClass directly to CUD. See attachment and attached |
| TxDomainEvent | foundations/communication/packages/rest-client/src/rest.ts | HTTP POST /api/v1/tx/{workspace}. Four GET requests and one event in http.json |
| TxWorkspaceEvent and TxModelUpgrade | core/src/tx.ts, client-resources | Control plane types, require invalidation and model reload policy |
| Query | core/src/query.ts, operator.ts, hierarchy.ts | 100 matchQuery cases, 44 MemDb queries, 8 projection examples and one compact lookup page. See the December 28 entry for limits |
| Collaboration | foundations/core/packages/collaborator-client and core/src/collaboration.ts | POST /rpc/{encodedName}. Workspace, class, id and attribute separated by pipes. Y document key uses id%field. getContent, createContent, updateContent captured. No appendContent RPC in this client |
| Editor | foundations/core/packages/text-ydoc, plugins/text-editor-resources/src/provider, server/collaborator | Hocuspocus 2.15.2 name-prefixed frames. Five provider packets, two concurrent deltas and merged AST in crdt |
| Hulylake | foundations/hulylake/server/src/main.rs | HEAD, GET, PUT, PATCH, DELETE under /api/{workspace}/{key}. Verify each transfer capability separately |
| Theme | packages/theme/styles | CSS variable definitions preserved as ordered pairs under theme |
| Deployment | dev/docker-compose.yaml, huly-selfhost/compose.yml | Version-specific service lists. Pulse, media, Love, notification and optional origins require deployment discovery |

Reference tests run in protocol-fixtures/generator. Requests use test-only values and a local loopback server. This coverage does not establish live deployment or Android feature parity. Entries without a client and runtime test below remain open.

## Native implementation

All paths in this table start in core-rust/crates. Test coverage is scoped to the named checks. The reference-only parts of the service index remain open.

| Service or object | Implementation | Checks and boundaries |
|---|---|---|
| Front, account and selectWorkspace | huly-account/src/lib.rs | named_parameters and reverse_proxy. Explicit allowlist of 13 operations. Account tokens and workspace tokens are separate |
| TLS, SPKI, imported roots, redaction | huly-rpc/src/transport.rs | boundaries. Runtime Android verification also requires AndroidTrust.initialize |
| Connection, ping, reconnect, RPC chunks | huly-rpc/src/session.rs and lib.rs | replay_and_backoff_limits, sorted_chunks. Socket actor serializes calls, delegates workspace refresh and does not replay mutations |
| RPCHandler JSON, Packr and raw Snappy | huly-rpc/src/pack.rs and lib.rs | tests/wire_parity.rs, examples/reencode.rs and Node verifier. Does not implement arbitrary structured clone graphs |
| TxCreateDoc, TxUpdateDoc, TxRemoveDoc, TxMixin, TxApplyIf, collection metadata | huly-core/src/lib.rs | tests/query_and_tx_parity.rs and huly-storage/tests/proptest.rs. TxDomainEvent and TxWorkspaceEvent enter the ledger without changing projected documents |
| Hierarchy, query, rank, lookup | huly-core/src/query.rs and rank.rs | Selectors, array and reverse references, nested forward references and 10,000 ranked sequences. Server-specific collation and further join combinations still need coverage |
| SQLCipher WAL, FTS5, pending edits, query deltas | huly-storage/src/lib.rs, schema.sql and subscriptions.rs | tests/query_and_tx_parity.rs, including reopen, rejection and rebase. Single connection per handle |
| CRDT persistence and v1 edits | huly-storage/src/journal.rs and huly-crdt/src/lib.rs | crdt_guard_and_compaction and tests/yjs_parity.rs. Durable watermark must be supplied independently of transient sync status |
| Hocuspocus, awareness and markup HTTP | huly-crdt/src/wire.rs, awareness.rs and client.rs | tests/yjs_parity.rs and captured HTTP parameters. Live workspace pending |
| Hulypulse | huly-pulse/src/lib.rs | serialized_payload. Authenticated WS, correlation, bounded events, subscriptions and TTL. No deployment test |
| Datalake and Hulylake | huly-blob/src/lib.rs | ordered_parts and bounded_and_pinned. Multipart uses Datalake upload routes and a zero-length initiation request. Hulylake PATCH applies JSON patches. Server compatibility pending |
| Workspace key and mobile envelope | huly-crypto/src/lib.rs | envelope_binding and isolated_storage. Companion integration pending |
| Kotlin/JNA bridge | huly-uniffi/src/lib.rs, session.rs and editor.rs | tests/bridge.rs and scripts/verify-kotlin.sh. Push registration and decryption covered by scripts/check-gateway.py and core/work. Live Android transport verification remains open |

### Binary capture conformance

core-rust/crates/huly-rpc/src/pack.rs preserves ordered object keys, record reuse, JS numeric widths, and UTF-16 string bundle lengths for the locked corpus. The normal raw Snappy encoder and decoder use snap. For reference generation, src/snappy_js.rs also matches the JavaScript encoder's selection of literal runs and backreferences. The latter is adapted under the MIT terms in THIRD_PARTY/snappyjs-LICENSE. Normal client requests remain uncompressed. The corpus comprises 12 Packr and 12 Snappy files. tests/wire_parity.rs requires identical bytes for the reference serializer, identical decoded data for both compressors and an error for every truncated corpus prefix. This does not cover arbitrary Packr extensions, cycles, or incoming messages with multiple string bundles.

## Android bindings

Paths are relative to android. Kotlin package directories follow module names under io.huly.android, with hyphens removed.

| Surface | Client implementation | Verification and boundary |
|---|---|---|
| Front discovery, service overrides, accounts_url and verified leaf certificate | core/engine-bridge Accounts.kt, Models.kt, AndroidTrust.kt and native huly-account, huly-rpc transport.rs, huly-uniffi session.rs | ModelsTest, native transport boundaries. Live certificate chain and Android trust-store validation pending |
| HTTPS address and QR input | core/media Pairing.kt and feature/auth ServerForm.kt | PairingTest includes an encoded QR raster and rejected credential-bearing URLs |
| login, signUp, loginOtp, validateOtp, requestPasswordReset | feature/auth Access.kt, SignIn.kt and app AccountModel.kt | AccessTest and captured http.json. Live email delivery pending |
| Authorization-code exchange, getLoginInfoByToken | feature/auth OAuth.kt, core/engine-bridge Accounts.kt | AccessTest checks issuer origin. Requires an independently provisioned PKCE issuer returning Huly account tokens |
| getUserWorkspaces, createWorkspace, selectWorkspace, sendInvite | core/engine-bridge Accounts.kt, app Workspace.kt, huly-uniffi session.rs | ModelsTest and http.json. sendInvite uses the selected workspace credential |
| findAll, loadModel, broadcasts, outbox transaction drain | app Domain.kt, Workspace.kt, core/engine-bridge LiveQuery.kt and Lifecycle.kt, core/work OutboxWorker.kt | LiveQueryTest, scripts/android-report.py, host observer checks. Fifteen list destinations have reference class IDs. Domain-specific write surfaces require later gates |
| Local encrypted credentials and workspace seeds | core/security Vault.kt, Envelope.kt, Privacy.kt | EnvelopeTest, native host database checks. Hardware-backed storage and locking require device testing |

## Documents and collaborative editing

| Reference behavior | Implementation | Checks |
|---|---|---|
| ProseMirror XML, UTF-16 and typed extensions | huly-crdt lib.rs and structure.rs, core/engine-bridge Markup.kt, core/editor Blocks.kt | yjs_parity, sibling_edits_preserve_typed_unknown_nodes, MarkupTest, TypingTest |
| Hocuspocus 2.15 SyncStatus for SyncStep2 and Update | huly-crdt client.rs, huly-uniffi editor.rs and LiveEditor.kt | Inspected @hocuspocus/server 2.15.2 MessageReceiver.ts and provider MessageReceiver.ts. FIFO receipt test rejects regressing and unexpected replies. An application acknowledgement is distinct from evidence of a durable server backup |
| Offline update replay, formatting and native structure commands | huly-storage journal.rs, huly-uniffi editor.rs, core/engine-bridge EditorAction.kt, core/editor RichLine.kt and Toolbar.kt | HostCheck.kt closes and reopens a SQLCipher partition with Unicode, bold text and checked task, verifies head 4 and confirmed 0. CommandsTest and EditorUiTest exercise toolbar and insert operations |
| Multiparty data parity | protocol-fixtures/generator/convergence.mjs, huly-crdt/examples/editor_peer.rs | Twenty in-process JS Y.Doc instances and one separate Rust process, local binary v1 deltas and state vectors on a shared reference document. Five simulated network partitions. Live WebSocket and long-session cursor behavior remain unverified |
| Document parent and rank, Teamspace, snapshots by attachedTo | plugins/document-resources/src/utils.ts, components/sidebar/History.svelte in reference. feature/documents Library.kt, Tree.kt, DocumentScreen.kt and core/engine-bridge WorkspaceData.kt in client | TreeTest, TransactionTest and IDs in contracts.json. Snapshot content is read separately and cannot overwrite an active CRDT journal |
| Front FILES_URL template and image fetches | huly-uniffi media.rs, feature/documents DocumentImage.kt | front_file_template verifies tenant interpolation and rejects path and origin changes. Stock server file service check pending |
| Markdown and paged PDF | feature/documents Export.kt and PagedPdf.kt | ExportTest, PdfTest and PlatformPdfTest. PDF output uses Android text layout, lossless rendered pages and a Unicode ActualText layer. Complex layout fidelity, extraction and assistive technology behavior require further device testing |

### Collaboration transport and storage

| Upstream contract | Implementation | Evidence and remaining checks |
| --- | --- | --- |
| core client connection searchFulltext, SearchResult.docs[].doc | engine-bridge/Collaboration.kt and feature/command | CollaborationTest and PaletteTest. Live ranking and local latency pending |
| core TxFactory.createTxCollectionCUD, createTxApplyIf | engine-bridge/WorkspaceData.kt and Collaboration.kt, huly-storage/src/lib.rs, huly-uniffi/src/session.rs | CollaborationTest and group_commit.rs. Optimistic groups with empty predicates and distinct objects only. Server replay pending |
| Tracker project sequence, Issue.description | huly-uniffi/src/session.rs issue_number, engine-bridge/LiveEditor.kt | sequence_tests and DeviceEngineTest. No sequence is guessed offline |
| Storage client Datalake, Hulylake, Front | huly-uniffi/src/media.rs | storage_client_routes and front_file_template. Voice upload restricted to MP4 up to 10 MiB. Server upload pending |
| InboxNotification user, isViewed, archived, objectClass, objectId | feature/inbox | InboxTest. Snooze is held locally in encrypted drafts |

| Communication contract | Implementation | Verification |
| --- | --- | --- |
| chunter ChatMessage, ThreadMessage and activity reactions | feature/chunter/Messages.kt, Conversation.kt | MessageTest covers collections, object identity and reaction creator |
| Markup paragraph, marks, person and channel references | feature/chunter/MessageText.kt, Composer.kt | MessageTest and multilingual Compose input |
| Channel and DirectMessage members | feature/chunter/Rooms.kt | Direct-message privacy test. Live membership checks pending |
| Attachment file, type, size and lastModified | feature/chunter/VoiceCapture.kt, AudioBytes.kt and huly-uniffi media | Range and transaction tests. Device audio and tenant test pending |

| Tracker and route contract | Implementation | Tests and limits |
| --- | --- | --- |
| Project, TaskType.statuses, IssueStatus and Issue rank | feature/tracker/BoardModel.kt, Kanban.kt, BoardDrag.kt | TrackerTest, huly-core/tests/proptest.rs. Hardware frame times pending |
| CreateIssue sequence and hierarchy, TimeSpendReport | feature/tracker/IssueChanges.kt, IssuePane.kt, CreateIssue.kt | TrackerTest, huly-uniffi sequence tests. Tenant writes pending |
| workbench tracker shortlink, document slug, chunter message | feature/inbox/WorkspaceLink.kt, app/IncomingLinks.kt | WorkspaceLinkTest. Matching host and workspace required. Digital Asset Links verification requires the host operator |

| Live activity contract | Implementation | Verification |
| --- | --- | --- |
| Hulypulse sub, list, put, delete, heartbeat and lease expiry for presence and typing | huly-pulse/src/room.rs, huly-pulse/src/lib.rs, huly-uniffi/src/signals.rs, core/engine-bridge/LiveSignals.kt, feature/chunter/Presence.kt | Rust lease tests and MessageTest. Cross-account tests against a live workspace pending |

| Storage and model operations | Implementation | Verification |
| --- | --- | --- |
| Class inheritance, reparenting, custom mixins and cached loadModel replay | huly-core/src/query.rs, huly-uniffi/src/lib.rs, huly-storage/src/subscriptions.rs | windows.rs, bridge.rs model_replay_updates_existing_subscriptions_and_survives_offline_reopen |
| SQLCipher schema 2, ranked space/status issues, attachedTo messages, account inbox, FTS5 | huly-storage/src/migration.rs, schema.sql, windows.rs and Store::search | migration unit tests, tests/windows.rs and examples/collaboration_scale.rs |

| Collaboration contract | Implementation | Verification |
| --- | --- | --- |
| Project-scoped Issue findAll with rank sorting and increasing page size | feature/tracker/IssueWindow.kt, Tracker.kt and app/Routes.kt | TrackerTest.issuesAreScopedBeforeLimitingAndCanLoadMore |
| getAccount UUID, role, primarySocialId and socialIds, refresh after Active state | core/engine-bridge/Membership.kt and app/Workspace.kt | CollaborationTest.identifiesAccountAliasesAndRejectsCrossAccountData |
| DocNotifyContext lastViewedTimestamp and matching isViewed updates | feature/chunter/ReadCursor.kt and UnreadBar.kt | ReadCursorTest, audited against notification-resources/inboxNotificationsClient.ts and chunter-resources/channelDataProvider.ts. Explicit read action, tenant test pending |
| Opt-in host-specific HTTPS filters and default huly URI | app/src/verifiedLinks/AndroidManifest.xml and app/build.gradle | scripts/verify-links.py verifies merged manifests. Association on a deployed host still pending |

| Inspector contract | Implementation | Verification |
| --- | --- | --- |
| Class, Mixin and Attribute definitions, shadowing, update and removal | huly-core/src/schema.rs, huly-uniffi Engine.describe, engine-bridge/Schema.kt | huly-core/tests/schema.rs, InspectorTest |
| Writable scalar fields, constraints and TxMixin attributes vs TxUpdateDoc operations | feature/crm-hr/Attribute.kt, Inspector.kt, core/engine-bridge/WorkspaceData.kt | InspectorTest, upstream foundations/core/packages/core/src/classes.ts and tx.ts. Complex types remain read-only |

| Transfer operation | Implementation | Reference and current boundary |
| --- | --- | --- |
| Workspace-scoped PUT, form-data and Datalake multipart | huly-uniffi/transfer.rs, huly-blob, feature/drive/Stage.kt and core/work/UploadWorker.kt | foundations/core/packages/storage-client/src/client. Datalake saves each completed part in SQLCipher. Other endpoints restart the streamed request with the same UUID |
| Drive folder path, File and FileVersion pair, message attachments | feature/drive/DriveFiles.kt and feature/chunter/Messages.kt | plugins/drive/src/utils.ts and types.ts. Live server writes pending |
| Drive folder browse, SAF, Android single and multiple SEND | feature/drive/DriveBrowser.kt, ShareRequest.kt, ShareSheet.kt and Stage.kt | ShareRequestTest, OfflineFilesTest and merged filters in scripts/verify-links.py |
| Drive FileVersion file, type, size and lastModified, HTTP 206 and 200 responses | huly-uniffi/src/downloads.rs, core/work/PinWorker.kt, feature/drive/OfflineFiles.kt and Viewer.kt | plugins/drive/src/types.ts, downloads::tests and OfflineFilesTest. Live retries and playback pending |
| SHA-256 cache, pinned data and per-workspace disk limit | huly-blob/src/lib.rs and huly-uniffi/src/downloads.rs | bounded_and_pinned, identical_pins_share_content_and_unpin_allows_eviction, changing_quota_keeps_pins_and_reclaims_cached_files |

| Android integration | Implementation and contract | Verification |
| --- | --- | --- |
| Widget workspace and visibility | feature/drive/WidgetWorkspace.kt, WidgetSetting.kt and Widgets.kt. The appearance preference holds the selected scope digest. A lock disables content. | HomeIntegrationTest and merged receiver checks |
| Assigned issues and unread inbox | HomeData.kt joins contact Person.personUuid to tracker Issue.assignee. InboxNotification.user is the account UUID. Viewed and archived events are excluded. | plugins/contact, tracker and notification source, HomeIntegrationTest |
| Today's events | HomeSchedule.kt uses CalendarWorkspace.cachedAgenda and calendar membership. Cancelled rows are omitted. Free/busy rows have no record target or private title. The fallback uses overlapping date and dueDate ranges. | plugins/calendar/src/index.ts, local date and restricted title cases in HomeIntegrationTest |
| Quick Capture | core/work/CaptureTile.kt and app/IncomingLinks.kt launch the normal create-issue screen after workspace selection. No automatic transaction. | scripts/verify-links.py and HomeIntegrationTest |

| Imported contract | Code | Evidence |
| --- | --- | --- |
| Calendar, ExternalCalendar, Event, ReccuringEvent, ReccuringInstance and originalStartTime | feature/calendar-time/Calendar.kt, Recurrence.kt, CalendarWorkspace.kt | plugins/calendar/src/index.ts and utils.ts, CalendarTest, scripts/verify-imports.sh |
| Private calendar event creation, attached exceptions, reminders, edit and cancel | feature/calendar-time/Write.kt, CalendarScreen.kt, core/engine-bridge/WorkspaceData.kt | plugins/calendar-resources/src/components/CreateEvent.svelte, utils.ts, CalendarScreenTest |
| Rank behavior and compressed JSON input | huly-core/src/rank.rs, huly-rpc/src/lib.rs | examples/check_ranks.rs, verify-ranks.cjs, huly-rpc/tests/compressed_json.rs |
| Workflow validation before number allocation | feature/tracker/IssueChanges.kt and CreateIssue.kt | TrackerTest.invalidStatusAndWrongProjectCannotConsumeIssueNumbers |
| Per-workspace calendar identity, social aliases and write envelopes | feature/calendar-time/CalendarWorkspace.kt and Write.kt, core/engine-bridge/WorkspaceData.kt | CalendarIntegrationTest covers strict paging, identity isolation, the collection link, guest serialization, snapshot integrity, sub-hourly boundaries and navigation |
| HTTPS origin review, screenshot protection, account isolation | core/media/Pairing.kt, feature/auth/ServerForm.kt, HulyRoot.kt and core/security/Vault.kt | PairingTest, ServerFormTest, FirstLaunchTest and DeviceEngineTest. See BUILD_VERIFICATION_LOG.md for run status |
| time:class:ToDo and ProjectToDo assignments, tracker:class:Issue.assignee and time:class:WorkSlot | feature/calendar-time/Planner.kt, PlannerGrid.kt, PlannerScreen.kt, CalendarWorkspace.kt and Calendar.kt. Personal work blocks are attached through workslots. A new issue-linked ToDo and block share one TxApplyIf group. | models/time/src/index.ts, plugins/time/src/index.ts and time-resources/components/PlanView.svelte and CreateToDoPopup.svelte. PlannerTest and PlannerScreenTest. Live server and hardware interaction checks remain open. |

| Packaging boundary | Implementation | Verification |
| --- | --- | --- |
| AndroidTrust, engine bindings and JNI dispatch after shrinking | android/app/rules.pro and core/engine-bridge | scripts/release-check.sh and scripts/verify-release-payload.py verify R8 names, desktop adapter removal, all three Rust payloads and native segment alignment. DeviceEngineTest ran on the debug build. Signed release runtime checks remain open. |
| Android packages and bundles | android/app/build.gradle | Both distributions passed APK archive and alignment checks and Bundletool validation. DEX, profile files and shared libraries were compared byte for byte across each APK and AAB pair. See BUILD_VERIFICATION_LOG.md. |

### Time reporting and contacts · 21 December 2026

| Server behavior | Implementation and verification |
|---|---|
| Tracker TimeSpendReport with decimal man hours, employee, date and description. Issue reports collection in plugins/tracker-resources/src/components/issues/timereport/TimeSpendReportPopup.svelte | core/engine-bridge/TimeReport.kt and WorkspaceData.kt, core/work/FocusBook.kt and FocusService.kt, feature/calendar-time/WorkspaceTimer.kt and TimerPanel.kt. FocusBookTest, FocusServiceTest, TimerPanelTest and huly-storage/tests/group_commit.rs |
| Person, Employee mixin, Channel and Organization Member from plugins/contact/src/index.ts and models/contact/src/index.ts | feature/crm-hr/Contacts.kt, ContactDetails.kt and ContactsTest. Android dialer and email intents require a user selection. |
| DirectMessage members as account UUID sets per plugins/chunter-resources/src/utils.ts | feature/chunter/Direct.kt and DirectTest. Scans ordered pages before creating a private room. |

### Applicant tracking, HR and office presence · 21 December 2026

| Server behavior and pinned source | Android implementation | Verification and outstanding checks |
| --- | --- | --- |
| recruit:class:Vacancy and Applicant. task:class:TaskType selects ordered core:class:Status values. models/recruit/src/spaceType.ts and plugins/task-resources/src/components/StatusSelector.svelte | feature/crm-hr/Applicants.kt, Recruitment.kt and DropTargets.kt check vacancy, type, current stage, archived state and writable account. | RecruitmentTest covers valid transitions, invalid moves and the accessible action. Live server permissions remain open. |
| Candidate attachments, Review.application and Opinion.attachedTo in plugins/recruit/src/types.ts and plugins/recruit-resources/src/components/review | feature/crm-hr/RecruitingDetails.kt, core/engine-bridge/PdfAttachment.kt and feature/drive/AttachmentPdf.kt. Verdict updates reread the review. PDF access checks candidate ownership, collection, MIME type, size and file signature. | RecruitmentTest and PdfAttachmentTest. Verify real resume delivery and concurrent reviewer updates on a tenant. |
| hr:mixin:Staff, hr:class:RequestType, Request and Department from plugins/hr/src/index.ts and plugins/hr-resources/src/components/CreateRequest.svelte | feature/crm-hr/PeopleOperations.kt, DepartmentNode.kt and TimeOff.kt. A request belongs to the employee's requests collection in core:space:Workspace. Dates use zero-based months and local offsets. | TimeOffTest and protocol-fixtures/generator/hr-reference.mjs compare plugins/hr/src/utils.ts across five zones. |
| ScheduleView.svelte and schedule/MonthView.svelte traverse hr:ids:Head for lead and manager rights. AccountRole in foundations/core/packages/core/src/classes.ts | feature/crm-hr/LeaveDelegation.kt checks ancestors before a delegated write. core/engine-bridge/MemberSession.kt reads getAccount and findAll against the same active session. | DelegationTest, MemberSessionTest and TimeOffTest. Server-side revocation between check and replay and concurrent submissions need live tests. |
| love:class:Room, Office, Floor and transient ParticipantInfo from plugins/love/src/types.ts, models/love/src/index.ts and plugins/love-resources/src/stores.ts | core/engine-bridge/OfficePresence.kt queries paged findAll results without merging the roster into the document store. feature/love/Office.kt and VirtualOffice.kt render rooms and deduplicate occupants except the shared bot. | OfficePresenceTest and OfficeTest. For call implementation and the limits of local verification, see the media table below. |

### Runtime and package coverage · 21 December 2026

| Boundary | Evidence |
| --- | --- |
| Kotlin TimeSpendReport through UniFFI to SQLCipher | DeviceWorkflowTest.retryTimeReportAcrossNativeReopenAndAcknowledgement on Android API 28 x86_64. Live server acknowledgements still need deployment testing. |
| Candidate attachment staging through Android PdfRenderer | DeviceWorkflowTest.nativePdfOpensAndTemporaryFileIsRemoved on Android API 28 x86_64. The test uses a locally generated PDF. |
| Unsigned bundle and APK agreement | scripts/verify-bundles.sh, scripts/validate-bundles.gradle, scripts/verify-release-payload.py and scripts/test-release-payload.py. The comparison checks all DEX, native libraries and packaged ART profile files. See BUILD_VERIFICATION_LOG.md for observed outcomes. |
| Office room types, access states and participant selection | protocol-fixtures/generator/love-reference.mjs evaluates plugins/love/src/types.ts and plugins/love-resources/src/stores.ts. OfficeReferenceTest covers all nine mode and access combinations and the ordered participant fixture. Upstream retains the last entry per person. The Android directory prefers the most recently modified entry when pages arrive out of time order. |
| LOVE_ENDPOINT and POST /getToken | plugins/love-resources/src/loveClient.ts, foundations/core/packages/core/src/utils.ts and services/love/src/main.ts. The fixture verifies a path prefix, a Unicode room name with an underscore, a workspace UUID, a person ID, a display name and a text response. Five cases check hasWorkspaceAccess on synthetic decoded claims. The fixture covers the upstream shape. The runtime integration and verification scope follow below. |

### Phase 5 · Love calls and device media

| Contract and upstream source | Implementation | Verification and remaining evidence |
|---|---|---|
| Front `LOVE_ENDPOINT` and `LIVEKIT_WS` in `dev/prod/src/platform.ts`, `pods/front/src/__start.ts` and `plugins/love-resources/src/liveKitClient.ts` | `huly-account/src/lib.rs` resolves the profile. `huly-uniffi/src/love.rs` requires secure origins and preserves path prefixes. `feature/love/Signaling.kt` limits the SDK's HTTP and WebSocket requests to the selected origin, carries over optional private trust anchors and checks the leaf key pin after normal verification. | Rust URL and wire fixture tests and Android `CallPolicyTest`. Check a deployed private CA and rotating certificates on each supported Android version. |
| `plugins/love-resources/src/loveClient.ts` and `services/love/src/main.ts` issue a text grant from `POST /getToken` | Rust `Session.office_call` checks the account role, employee, room and current presence. It sends a workspace bearer token to Love with the audited person ID, name and composite room name. `OfficeCall.take_token` hands the grant to the SDK once. `OfficeCallScope.kt` checks the workspace and drops the grant handle on cancellation. | `love::tests` checks the generated fixture, invalid grants, wrong roles, employee revocation and protected rooms. A two-user tenant test remains open. |
| `plugins/love-resources/src/meetings.ts`, `plugins/love/src/utils.ts`, `server-plugins/love-resources/src/index.ts` and `foundations/server/packages/middleware/src/applyTx.ts` | `huly-rpc/src/session.rs` reuses the connection session ID. `Entry.arrive` and `Entry.depart` use transient, conditional transactions. The nested write depends on current room state, a free seat and matching presence. The leave operation targets this account, person, room and session. `session::apply_outcome` accepts a single result or the leading outcome in a list. | Rust placement, conditional result and stale departure tests. Need concurrent room entry, disconnect during commit and server cleanup checks against a running deployment. |
| `plugins/love-resources/src/liveKitClient.ts` and LiveKit Android SDK 2.32.0 | `Meeting.kt`, `MediaControls.kt`, `DeviceControls.kt` and `CallOverlay.kt` implement explicit media subscriptions, adaptive video, simulcast, app and system mute, camera switching, MediaProjection, floating video and PiP. `CallService.java` and `CallRuntime.kt` scope the foreground service to one in-memory call. `CallAudio.kt` connects Telecom to selectable endpoints and uses AudioSwitch on devices without Telecom. | `CallPolicyTest`, `AudioRouteTest`, `MediaRuntimeTest`, `scripts/verify-links.py`, `scripts/android-report.py` and `scripts/verify-release-payload.py`. Real publication, reception, interruption, handoff and projection require a live room and devices. |

### Phase 5 · Meeting requests and invitations

| Upstream contract | Android implementation | Verification and limits |
|---|---|---|
| `plugins/love-resources/src/joinRequests.ts`, `invites.ts` and `components/meeting/invites` | `love/exchange.rs` and `love/door.rs` implement the workspace-scoped request and reply paths. Requests live for five seconds and refresh every three seconds. Replies live for two seconds. The Android sender stops after one minute or cancellation. | `love-reference.mjs` runs both upstream modules with recording clients. Rust compares both put payloads, lifetimes, keys and deletion against the fixture. The app supports a single outgoing request and up to 32 incoming requests per lobby. |
| `packages/presentation/src/pulse.ts` and `packages/hulypulse-client/src/client.ts` | The foreground lobby opens the selected workspace's Pulse connection. It subscribes before listing requests, ignores old replies, checks the current record before responding and drops the connection on scope exit. Refreshes keep the same prompt ID until deletion or expiry. | The loopback test exercises two native sessions over TLS with controlled transaction and Pulse responses. Verify delivery, revocation, simultaneous responders and reconnects with real web and Android clients. |
| `plugins/love-resources/src/meetings.ts` and `plugins/love/src/types.ts` | Direct entry requires Open. Shared Knock rooms require an admission. The single-use handle is tied to the current person, session, account, workspace and room for 15 seconds. Entry checks the unchanged room and a current participant row in the conditional transaction. | Unit tests cover stale IDs, expiry, access changes, mismatched identity, replay and transaction conditions. Upstream knock replies carry no responder ID or request nonce. Participant continuity cannot prove who sent a reply. Personal offices, reception, DND and guest flows remain excluded. |
| `components/WorkbenchExtension.svelte` subscribes at workspace scope | `OfficeLobbyScope.kt`, `OfficeDesk.kt` and `Requests.kt` support foreground invitations while outside a meeting and knocks while connected to one. The user must explicitly join before media setup. | `OfficeRequestTest` checks eligibility, availability, response changes and cancellation. Background ringing, simultaneous device behavior and live media permissions still require verification. |

### Phase 5 · Offline delivery and conflicting refreshes

| Contract and pinned source | Implementation | Verification and boundary |
|---|---|---|
| `plugins/client-resources/src/connection.ts` checks `core.class.Tx` by ID before retrying. For `TxApplyIf` it uses the first child. | `huly-uniffi/src/delivery.rs` and `session.rs` verify the active account, serialize competing senders per canonical database path in one process and inspect the receipt even for a blocked head. | `huly-uniffi/examples/offline_replay.rs` and `stress-tests/offline_peer.py` exercise concurrent sessions, the two forms of findAll response and interrupted replies. Verify transaction visibility and retention on the target tenant. |
| `foundations/server/packages/middleware/src/applyTx.ts` runs the child transactions and reports the leading conditional outcome. | `huly-storage/src/lib.rs` keeps conflicts across repeated pages, rejects older bases and installs confirmed documents as an atomic group. Following edits are rebased. | `huly-storage/tests/group_commit.rs` covers stale and mismatched rows, rollback and later edits. A missing document for an acknowledged creation or update requires resync. |
| `foundations/core/packages/storage-client/src/client/hulylake.ts` uses bearer-authenticated PUT with the workspace and stable file key. | `huly-uniffi/src/transfer.rs`, Android `UploadWorker.kt` and `DriveFiles.kt` stage bytes before the file and version transaction. | The Linux workload uses the native transport, SQLCipher checkpoints and grouped Drive writes. It checks the file bytes before and after a lost response. Device WorkManager scheduling and live object store semantics remain separate. |
| Client-side conflict decisions use the existing `getAccount` and `findAll` methods. | `SyncConflict.kt`, `ConflictReview.kt`, `Workspace.kt` and `Session.discard_conflict` bind the decision to the currently blocked transaction. No remote delete or forced update is issued. | `SyncConflictTest` and `ConflictReviewTest` exercise the review model, cancellation, disconnection and a replaced group. The native workload also checks account mismatch and receipt precedence. |

## Tracker views and updates · 26 December 2026

| Surface | Implemented contract | Evidence and boundary |
|---|---|---|
| Project windows | The project, status, ordinal priority, assignee, component and milestone are bound before sorting and limiting. An absent predicate means any. JSON null matches missing and cleared references. Stable ties use the document ID. | Storage compares the supported windows with ModelDb on 1,200 issues. Complex predicates keep the general evaluator. The rank window stays independent of filtered lists. |
| Issue layout | Status, assignee, priority, component, milestone and no grouping. Rank, ordinal priority, descending modifiedOn and ascending dueDate. | The generator reads the pinned Tracker enums. Status ordering and web custom-view synchronization remain open. Title search is local to loaded matches. |
| Assignee references | Resolve project member account UUIDs through personUuid. Resolve loaded and selected assignees by Person document ID. An empty filter value selects issues without an assignee. | Read-only filtering and grouping. The web editor consults tenant rules through getDocRules before editing. Assignee writes and its special categories remain open. |
| Issue hierarchy and dependencies | Direct parent, related and blockedBy issue links use bounded ID lists. Children sort by rank. The reverse Blocks query uses the exact blockedBy object from RelationEditorPart.svelte. | The storage comparison exercises 320 records in three projects with offsets, duplicate links, non-issue classes and malformed values. Non-issue references show the ID. Relation mutations and full activity history remain open. |
| Component and milestone | Read project-scoped references and milestone status. Support initial references during creation. Apply field-only TxUpdateDoc operations, with null for clearing. Multiple changed rows share a TxApplyIf. | The pinned ComponentEditor and MilestoneEditor handlers supply eight expected update sequences in the Tracker test resource. Android omits unchanged assignments. Web grouping, delivery and tenant authorization require separate validation. |
| Triage | Either horizontal swipe or the explicit button opens a review dialog. A confirmed edit writes only changed fields. Status options follow the issue's task type. | Saved filters are local drafts in SQLCipher, scoped by account and project. Selection compares full visible row snapshots. These checks do not establish server-side concurrency guarantees. |

The reference is v0.7.426. The generated cases cover field values and target IDs. No live workspace, cross-device view synchronization, templates, sprint management or hardware frame-time result is claimed by these checks.

## Optional companion · 27 December 2026

The gateway API and MOBILE_GATEWAY_URL are optional extensions to the pinned Huly protocol. The stock client retains direct discovery and foreground synchronization.

| Surface | Contract | Source |
| --- | --- | --- |
| Redpanda | Transaction JSON on the configured tx topic, workspace header with key fallback. Active top-level inbox create transactions only | foundations/server/packages/middleware/src/queue.ts and foundations/server/packages/kafka/src/index.ts |
| Authentication | HS256 workspace JWT, account and workspace UUIDs, optional time bounds. Delegated grants excluded | foundations/core/packages/token/src/token.ts |
| Device delivery | SQLCipher registry, per-device X25519 envelope, version, opaque recipient digest and ciphertext in FCM data or UnifiedPush binary POST | backend-mobile-gateway/src and core-rust/crates/huly-crypto/src/mobile.rs |
| Replies | Resolve getAccount, recipient and target through findAll before one Chunter create transaction under the selected JWT | backend-mobile-gateway/src/reply.rs |
| Thumbnails | Bearer-authorized /api/{workspace}/{blob} on the configured internal Hulylake origin. Redirects disabled | backend-mobile-gateway/src/media.rs |
| Android opt-in | FOSS UnifiedPush or Play FCM, no provider required for periodic unread checks. Register only on the selected HTTPS front | app/src/foss, app/src/play, Alerts.kt and core/work/InboxChecks.kt |
| Android display | Open the device envelope, re-read the live recipient record, restrict reply action and honor app lock | InboxWorker.kt, InboxAlert.kt and InboxDisplay.kt |
| Routing | Match configured front and workspace UUID, verify inbox owner, then resolve the target with the user's session | WorkspaceLink.kt, Notification.kt and Routes.kt |

The broker and Kotlin loopback checks use synthetic account and workspace UUIDs. Live distributor delivery, device scheduling, stock tenant behavior and image startup require separate verification.

### Delivery state and distribution checks

The inbox worker reads the existing workspace-local `user.inbox.snooze` draft and checks the item deadline before displaying it. Inline responses are held in the encrypted account vault under separate nonces, expire after an hour and are consumed before a send. WorkManager receives only the recipient digest, encrypted frame or one-time nonce. A new app lock clears existing inbox notifications. Registration loss or an uncertain write can still require the user to inspect the live conversation. The host receiver now verifies that an old frame cannot be reopened after revocation and key rotation.

The Gradle check covers each release and debug provider dependency graph. Package inspection reads actual DEX class definitions, so references to optional APIs cannot masquerade as included providers. See verification/components for the resolved external components.

### Provider lifecycle entry points

Android invokes the FOSS DistributorInbox or PlayInbox service declared by the corresponding flavor. The Java lifecycle callbacks hand endpoint changes to the Kotlin vault integration and data frames to InboxChecks. Neither background service supplies Compose screen state. The final package audit requires exactly the selected provider entry point and the private InboxReplyReceiver. Existing manifest checks continue to enforce the service and receiver export flags.

### Unsigned package parity

The FOSS and Play release APK definitions and dependency graphs passed the provider separation checks. Bundletool accepted both bundles. The native, DEX and ART payloads matched each flavor's corresponding APK. See the build log for the exact sizes and checksums. These checks establish packaging consistency. Live relay delivery, stock tenant compatibility and device behavior remain distinct acceptance tests.

### Native packaging evidence · 27 December 2026

| Packaged dependency | Android build evidence | Boundary |
| --- | --- | --- |
| UniFFI engine, JNA 5.19.1, LiveKit FFI 0.13.2, WebRTC 150.7871.10 and AndroidX Graphics Path 1.0.1 | scripts/native_provenance.py matches local engine output or verified AAR content on arm64-v8a, armeabi-v7a and x86_64. The three LiveKit FFI inputs per distribution require NDK symbol stripping. | Static provenance. Runtime audio, rendering and communication need separate tests. |
| DataStore 1.1.7 shared counter | Play packages one additional library per ABI. The FOSS inventory and binaries contain none of these entries. | Packaging only. This does not verify push delivery. |

### Android device verification · 27 December 2026

| Path | Implementation and verification | Limits |
| --- | --- | --- |
| Workspace cache and device notification keys | DeviceEngineTest and DeviceWorkflowTest use the packaged x86_64 engine, encrypted database reopen, Keystore, offline rank and report replay, Unicode document state, PDF rendering and key rotation. | Debug Android 9 emulator. Physical security hardware, other ABIs and release runtime are separate checks. |
| Android gateway probe | scripts/check-gateway.py with a selected emulator, DeviceEngineTest and test-only GatewayProbe.kt. A synthetic notification passes from a disposable broker through the release gateway and loopback relay. The test harness transports the resulting encrypted frame over ADB. | Register and receive both passed on Android 9. The reopened engine decrypted the expected fields and rejected the old frame after key rotation. Production distributors and background dispatch require live tests. |
| FOSS and Play onboarding, offline renderer | FirstLaunchTest and MediaRuntimeTest passed on each distribution. PlatformPdfTest also passed on the Android 9 emulator. | No real call, audio or video capture, live tenant, production signing or physical performance result. |

### Offline query behavior · 27 December 2026

| Contract | Implementation | Evidence and limit |
| --- | --- | --- |
| Local FTS5 ordering before remote merge | Schema 3 indexes short prefixes. For one quoted phrase, huly-storage/src/rank.rs uses match frequency and token count with the same BM25 length normalization. Multi-phrase searches retain SQLite BM25. | Ranking order matched SQLite for 55 test combinations. Existing candidate bound and document number tie break unchanged. Full server ranking remains independent. |
| Existing encrypted workspace | huly-storage/src/migration.rs upgrades schema 1 or 2 transactionally. Schema 2 streams prior FTS content in row order. | Tests verify sparse IDs, reindexing, queued changes, drafts, rollback and newer schema refusal. The previous engine and current engine passed a 100,000-record upgrade, downgrade rejection and reopen on Linux. Physical Android upgrade time and space use are unmeasured. |
| Pending local edits and document updates across storage upgrades | The new stress check compiles both storage revisions and uses the same encrypted file. It compares the queued transaction, draft, Yrs journal head, acknowledgement and decoded paragraph. | The downgrade was refused. After rejecting the edit, all 100,000 records and 40,000 indexed issues matched the original fixture. The separate fault driver replayed 2,500 operations without loss or duplication. No live tenant was used. |

### Command palette · 27 December 2026

| Contract | Implementation | Evidence and limit |
| --- | --- | --- |
| Local lookup and Transactor `searchFulltext` | Start the local lookup immediately. Issue a server read after 240 ms of stable input when online. Deduplicate by record ID with the local result first. Each query has independent local and server state. | Simulated out-of-order completions, an unavailable server and failure of both sources exercise the UI. The server request format is unchanged. Tenant search coverage and network latency remain open. |
| Account and workspace scope | Opening a different collaboration session replaces the palette state. Offline mode drops the server rows and cancels scheduled remote reads. | The offline transition and resumption are tested. An RPC already sent to the server can still finish. No cancellation of an already processed server request is assumed. |
| Android input | Search button, Ctrl/Cmd+K, upward swipe on phone tabs, arrow selection by record identity, Enter and Esc. Distinct keys for commands and records. | Compose tests include reordering, wraparound, tab scrolling, cancellation and keyboard selection at 200% font scale in RTL. Hardware, screen-reader and device latency gates remain open. |
| Command palette rendering | Material 3 adaptive hinge bounds and system insets constrain the panel. The larger side is preferred with reading direction breaking a vertical tie. Dark, OLED, light and 200% text use the design system. Arabic labels, search actions and common record types are local resources. | Six API 35 Roborazzi reference images exercise the panel with fixed offline hits. The fold case checks that the field ends before the simulated 16 dp hinge. Other surfaces, device posture changes, IME behavior and accessibility certification require additional checks. |
| Gateway instrumentation boundary | AndroidJUnitRunner targets the selected debug distribution or a self-contained library test APK. The gateway probe belongs only to the bridge instrumentation package. | The six debug archives passed signer, package, runner, expected DEX class and test-code separation checks. The release audit also checks original names in the R8 mapping. These checks do not exercise external push providers. |
| Android native search and recovery | The bridge opens an encrypted workspace with a new random key, renames a record optimistically, reopens it, rejects the mutation and reopens again. | API 28 x86_64 verified accent-insensitive and multi-term prefix hits, restoration and an empty queue. All 11 expected instrumentation cases passed across the four test packages. No ARM device, physical latency or live server conclusion. |
| Release-format native payloads | The FOSS and Play builds include all three updated Huly ABIs. The release audit checks R8 original names, DEX definitions and matching bundle entries. | 18 FOSS and 21 Play entries matched the corresponding APKs. Updated native evidence is under verification/native. Both variants remain unsigned. Package parity does not establish service interoperability or hardware performance. |

## Account discovery and cached workspace selection · 27 December 2026

| Contract | Client behavior | Verification boundary |
| --- | --- | --- |
| Front discovery and Account origin | The server, service URL, version and certificate are available before authentication. Incompatible versions hide sign-in controls. A browser result must belong to the active discovery session. | Existing URL and OAuth origin tests plus new server-switch, credential clearing and certificate UI checks. Provisioned PKCE and live trust-chain tests remain open. |
| `loginOtp` and `validateOtp` | A fresh code request starts a new input session, even for the same address. Code entry is masked. No password or code is kept in the account model. | The repeat-request UI test checks empty code input and the account action. It does not send email. |
| `getUserWorkspaces` and `createWorkspace` | Load the encrypted list first. Filter locally by name or slug. A create operation runs once and remains exclusive until the following list request completes. The latest request for each Front and account controls cache writes. | Tests delay and reorder replies, switch servers, repeat requests, fail a refresh, and sign out during a blocked fetch. Invalidation cannot undo a request already received by the server. |
| `selectWorkspace` and local storage | A row must match the current profile, workspace UUID and URL slug. The native connection checks the selected UUID. Sign-out invalidates pending writes and removes the profile, server, account token and list. Existing encrypted databases and their seeds remain for local recovery. | The Android test uses equal account and workspace IDs across two Front origins. The physical cached-switch latency target and server migration need independent measurements. |

### HTTPS account requests from the native bridge

`core-rust/crates/huly-uniffi/tests/account_wire.rs` uses the same synchronous `Server::discover` and `Server::call` entry points as Android. Its test peers bind only to loopback and use separate, temporary certificate authorities. The account client sends the requests over TLS.

| Reference | Evidence | Remaining work |
| --- | --- | --- |
| `protocol-fixtures/golden/http.json` account frames | All 13 method bodies matched on receipt, including the external workspace selector defaults. None of the five public methods sent an authorization header when a synthetic token was supplied. Each of the eight protected methods sent its own bearer exactly once. | The peer returns controlled JSON. Verify login, email, invites, redirects and workspace creation on a configured Huly instance. |
| `foundations/core/packages/account-client/src/client.ts` workspace status and discovery | Discovery retained a nested reverse-proxy path and resolved the relative account route. Nested status overrode the old mode. An already flat record was preserved. Interleaved calls to two HTTPS origins with equal workspace identifiers returned distinct lists and credentials. | Real providers, reverse proxies and migration traffic still require deployment testing. |
| Account and transport errors | Missing credentials were rejected before a request. HTTP 401 and the account unauthorized status mapped to credential errors. HTTP 503, a rejected RPC and a malformed list mapped to network, rejection and protocol errors respectively. | No sustained fault-rate or physical network claim. |

### Credential lifetime during discovery · 27 December 2026

| Operation | Android behavior and regression check | Boundary |
|---|---|---|
| Account discovery before workspace creation, listing or selection | Sign-out and reauthentication invalidate access for that Front and account under the same lock as the profile update. After discovery the caller must still own its request before it can read a bearer. The endpoint equality checks remain in force. The replacement-token regression recorded zero stale credential reads. | This is a client guarantee. A request already transmitted can still complete at the server. |
| Concurrent selection and refresh | A newer list supersedes the old list and prevents its subsequent fetch after creation. An independent selection can survive a normal refresh. A session returned after sign-out is closed before handoff. The eight ordering tests include a failure during discovery and a blocked fetch across sign-out. | Local tests exercise the ordering and lifetime rules. Server revocation and cross-device account changes require a live deployment. |

The 27 December offline replay exercised selection, mutation retries and file recovery against local fault-injecting peers. The log records all 2,500 accepted operations and the transport faults. Live transactor and storage service verification is still required.

### Distribution and gateway verification · 27 December 2026

| Boundary | Verified behavior | Outstanding |
|---|---|---|
| Debug application and instrumentation packaging | Six packages passed signature, identity and DEX checks. UI tests require the Espresso and Compose accessibility integration classes. Registered test classes and nested types are rejected outside their suites. | The presence of a validator does not certify accessibility. |
| Broker to relay | Redpanda 24.3.6 with the gateway feature suite verified both local relay contracts and native decryption. A second run passed through the optimized gateway, local UnifiedPush relay, reopened Kotlin/SQLCipher engine and revocation. | Real FCM and distributor traffic, deployment with Docker and live tenant interoperability remain open. |

### Startup collection boundary · 27 December 2026

The profile collection target has a dedicated application ID and OAuth redirect. It launches the real server chooser and opens the local advanced settings. It performs no account RPC, so this performance journey does not expand the server parity claim. The four runner APKs and merged target manifests passed host checks. Real training and latency measurement require a physical device.

### Device isolation and storage regression · 27 December 2026

AOSP API 34 passed all seven bridge cases, including the two-server local workspace scenario. The 8e84647 encrypted cache upgrade and downgrade refusal passed on the host. All eight host storage and search latency checks passed at 100,000 records. These checks do not exercise production tokens or real-time workspace membership changes on a live tenant.

The full Android host run verified 284 tests, 36 screenshot references and the Compose stability reports. The separate API 34 PDF instrumentation case exported a multilingual document and reopened the last page in Android's PDF renderer. Rendering and host test results do not imply server or physical performance parity.

The FOSS build passed the Android 14 first-launch test with Espresso and Compose accessibility checks enabled. This case exercises local HTTPS rejection and recovery only. Its independent LiveKit test initialized and released the native renderer without implicit capture. Live media negotiation and network quality remain unmeasured.

All 12 Android 14 device executions passed. The Play build matched FOSS on the protected first-launch path, local HTTP rejection and recovery, and local media renderer lifecycle. Neither flavor contacted a Huly tenant or joined a live room in these cases. Emulator Bluetooth service timeouts leave physical route handling open.

### Final packaging boundary · 27 December 2026

| Scope | Current evidence | Still required |
|---|---|---|
| Distribution identity and app links | Both opt-in HTTPS link manifests and default custom-scheme-only manifests passed. Verified notification provider separation in all build variants and the R8 outputs. | Live domain association, provider identity and delivery. |
| Unsigned FOSS and Play | APKs and AABs passed structural checks. All 18 FOSS and 21 Play shared entries matched, including every JNI library and the ART profile pair. Both native reports regenerated identically after local engine hashes were reviewed. | Physical profile training, performance and endurance, licensing, production signatures and the remaining release requirements. |

### Offline document queries and compact pages · 28 December 2026

The reference remains platform v0.7.426. The generator exercises the tagged Hierarchy, TxFactory and MemDb and runs the tagged PostgreSQL projection function and lookup middleware methods against controlled inputs. The fixture records the SHA-256 hashes of the two server source files. Both Rust query suites read the same expected data from `protocol-fixtures/golden/document-queries.json`.

| Contract | Local implementation and evidence | Remaining boundary |
|---|---|---|
| `foundations/core/packages/core/src/{objvalue,predicate,memdb}.ts` | `huly-core/src/query/` validates all branches before evaluating rows. Array paths, indexed paths, absence, null, size, comparisons, inclusion, whole-value inequality and nested regular expressions have upstream examples. The flat regular expression form with sibling options also works. | Rust regex syntax applies. Stateful JavaScript flags, lookaround, backreferences and complete JS coercion are outside this coverage. |
| Forward and reverse lookup | Nested owner to team joins and reverse references via attachedTo and custom array links use a shared class set and a reverse index per distinct edge. The 44 MemDb cases compare result IDs in order and complete joined values where applicable. Additional local tests cover ordered forward ID lists, missing and wrong-class targets, duplicate edges and nested array projection. | Forward lists are a mobile extension tested separately. Query nesting is limited to 32 levels, lookup nesting to 16 and expanded documents per root to 65,536 including the root. A limit violation returns an input error. |
| PostgreSQL `filterProjection` in `foundations/server/packages/postgres/src/utils.ts` | Eight reference examples cover nested inclusion, exclusion, mixed and absent fields. Projection runs after filtering, sorting and pagination on indexed and fallback paths. The local root keeps _id, _class, space and modifiedOn when present. An inclusion projection must name the desired lookup fields. | The eight oracle cases concern document data. Metadata retention and projection across array elements are local rules. Locale-sensitive ordering and arbitrary PostgreSQL operators remain unverified. |
| `foundations/server/packages/middleware/src/lookup.ts` and `client-resources/src/connection.ts` | The RPC client restores omitted top-level scalar equalities and the class after chunk assembly. `Session.refreshCache` requests full rows without the local projection. It follows only reachable dictionary references, flattens inline children, removes computed lookup fields and merges validated rows in one SQLCipher transaction. The replay peer sends the dictionary only in the final chunk. | Direct RPC reads preserve the compact dictionary. The cache does not synthesize literal fields for dotted paths or operators. A live tenant with production permissions and middleware is still needed. |
| LiveQuery and isolation | `LiveQuery.kt` uses the generated method for cache refresh. A session checks server, workspace and account before merging. A subscription follows classes from all join levels, including subclasses. Tests cover Added, Updated, Removed, hidden linked changes and rejection of a second account. | A mixin can require inspecting every class. The benchmark for indexed pages does not establish the same latency for arbitrary joined queries. |

### Android refresh and delivery checks · 28 December 2026

| Boundary | Verification | Outstanding |
|---|---|---|
| Local selections and joined data | The scale driver includes an issue window with offset 25 and limit 50. It compares all projected rows against a slice of the unprojected ranked view on every iteration. The checked fields are _id, _class, space, modifiedOn, title and identifier. The existing 15 ms P99 document threshold applies. | This measures indexed selections. Complex joins, collation, live authorization changes and physical-device latency still require validation. |
| Gateway delivery | Default and Redpanda-enabled gateway tests passed. The optimized gateway and a loopback relay exercised native decryption, encrypted reopen and revocation. Compose merged the mobile overlay with the pinned reference. | Docker daemon access, container deployment and production FCM and UnifiedPush providers remain open. |
| Native integrity | The Android build checks the generated refresh symbol for each supported ABI. The local engine hashes match the APKs and bundles for both variants. No packaged third-party native dependency changed. | These are unsigned local packages. Distribution signing, legal review and release remain pending. |
| Device and performance checks | Static inspection passed for the app and instrumentation packages and all four profile and benchmark runners. | This checkout has no fresh device results. The prior Android 14 run predates these changes. Physical cold launch, 120 Hz frame measurements, accessibility coverage and endurance testing remain open. |

## Editor commands and workspace references · 28 December 2026

The wire reference remains hcengineering/platform v0.7.426. The local command fields `target`, `clear` and `consume` belong to the UI, bridge and Rust editor respectively. They are never Huly RPC parameters. The shared document receives a Yjs v1 update.

| Reference or behavior | Implementation and checks | Coverage boundary |
|---|---|---|
| Huly XML to markup in `foundations/core/packages/text-ydoc/src/ydoc.ts` | Rust now keeps an empty content array when the XML element has an empty text child. `protocol-fixtures/generator/editor-commands.mjs` compares the Rust result to the actual tagged converter for a heading, image and issue link. Each case replays the same update twice and keeps a concurrent insertion. | A separate Yjs peer applies the bytes locally. No live Hocuspocus deployment participated. |
| Yrs editor commands and SQLCipher journal | The bridge resolves the latest path from the original block ID. Rust validates the full text, UTF-16 span and insertion position before changing either side of a slash operation. `EditorCommandTest` covers moved and stale targets. `HostCheck.kt` checks rejection, a single new journal entry and reopen. | Insertion follows the containing top-level block. It does not split an arbitrary inline selection. |
| Reference extension in `plugins/text-editor-resources/src/components/extension/reference.ts` | Person, issue and document links use `id`, `objectclass` and `label`. Composed references share workspace subscriptions by class, with at most 100 IDs per batch. Issue status follows its own query. `ReferenceUiTest` covers updated and missing rows, duplicate links, unsupported classes, navigation and unsubscribe. | The fallback is the stored label. The mobile inspector allows only known classes. Status colors use the standard task categories and custom categories fall back to the neutral color. |
| Drive FileVersion, Attachment and `imageExt.ts` | The picker filters image MIME types, reads a version title or attachment name and writes the blob in `file-id` and the label in `alt`. `ResourceTest` covers the blob field, typed IDs, query parameters and repeated versions. | Uses existing records in the selected workspace. Direct upload from the editor, custom media extensions and live server permission behavior remain open. |
| Native input, presentation and highlighting | `CommandInputTest` checks focus through the first XML child, keyboard selection, acknowledgement, cancellation, loss of write access and Arabic/English filtering. `HighlightCacheTest` checks matching text, marks, theme, code mode and remote changes with unchanged journal head. Six Compose references exercise typography, tasks, quotes and the toolbar. | Host renderings include a simulated hinge and 200% font scale. They do not establish physical frame latency or full screen-reader coverage. |

### Clean package and device checks · 28 December 2026

| Contract | Evidence | Remaining boundary |
|---|---|---|
| Structured editing after process-local close and reopen | The document instrumentation APK now contains a complete Compose-to-Rust heading and selected-range formatting case. It requires exactly five local journal entries including the initial empty line. The bridge APK also contains the stale Arabic image command case. The result parser requires both by name and rejects the earlier case lists. | Compiling the tests and inspecting DEX do not establish a device pass. Software boot failed on API 35 and API 34 before either test could execute. |
| APK and AAB payloads | Both variants pass the current ABI, import, native alignment, R8 and provider checks. The three local libraries in each release APK and bundle match the debug libraries. All third-party native inputs retain their earlier hashes. | Unsigned inspection only. Neither store delivery nor signing has been attempted. |
| Offline replay and delivery | The host replay delivered all 2,500 operations once. The real local broker, optimized gateway and test relay passed Kotlin decryption after reopen and device revocation. | Live tenant, deployed gateway, external provider delivery and real network variability still require separate evidence. |

### Android 9 execution · 28 December 2026

| Contract | Verified on the software AOSP x86_64 emulator | Open checks |
|---|---|---|
| Typed command, receipt and journal | All eight bridge and both document tests passed. An Arabic image command and a heading with a partial bold mark survived encrypted reopen. The latter passed through the Compose test input, LiveEditor, JNI and Yrs. | Vendor keyboards, physical IME transitions, TalkBack, API 34+ Compose accessibility and live remote edits on the device need separate evidence. |
| FOSS and Play first launch and media | The same two app cases passed on each distribution. The runner validated all 14 required executions after switching to a separate ADB transfer and install, with the existing limits. | This is a disposable emulator. Physical latency, endurance, live room behavior and provider delivery remain unverified. |
| Mobile gateway to Android | The local Redpanda broker and release gateway delivered encrypted data through a loopback relay. Separate Android registration and receipt invocations verified Keystore access, database reopen, native decryption and revocation. | Requires live deployment, Docker, FCM and external UnifiedPush checks before release. |

### Expiration and verification boundaries · 28 December 2026

| Contract | Implementation and checks | Remaining boundary |
|---|---|---|
| Notification lifetime through broker lag and SQLCipher retry | `backend-mobile-gateway/src/broker.rs` supplies an optional broker time in seconds. `registry.rs` stores the earlier of broker and receipt time plus one day. Tests cover missing and future times, delayed delivery, expiration, deduplication, retry and database reopen. | Missing broker timestamps use gateway receipt time. Existing entries retain the persisted deadline. |
| Relay lifetime at dispatch | `backend-mobile-gateway/src/relay.rs` uses the lesser of message and registration time remaining for the FCM duration and UnifiedPush header. `tests/gateway.rs` verifies both through local HTTP servers and Redpanda. `scripts/check-gateway.py` checks the optimized gateway against a short registration. | The gateway requests a retention interval. It cannot recall a provider-accepted message. Live provider timing still requires verification. |
| Instrumentation result and interruption | `scripts/device_checks.py` and `scripts/test-device-checks.py` require ordered final output, reject ambiguous summaries and keep timeouts as failures even with a complete transcript. | A diagnostic start or finish event alone does not count as a suite pass. |

### Android test discovery · 28 December 2026

| Boundary | Evidence | What this establishes |
|---|---|---|
| SDK 34 runner startup | The second AOSP image booted, but on-device enumeration and execution exceeded 600 seconds in both the bridge and Documents suites. | No API 34 result from this attempt. Device startup logs and partial test events cannot establish accessibility coverage. |
| Host enumeration of compiled instrumentation | `scripts/device_checks.py` compares JUnit method annotations in the four APKs to the 14 required executions. `scripts/test-device-checks.py` checks mismatch handling and whole-class arguments. | Host inspection only. Android must execute all four suites and produce matching final results. |

### Android runtime confirmation · 28 December 2026

| Boundary | Evidence | Outstanding |
|---|---|---|
| Android 9 host discovery | All 14 required Android test executions passed a second time, including the same editor commands and both distributions. The additional gateway invocation passed all eight bridge tests with default discovery. | Android 9 cannot run the API 34+ Compose accessibility extension. |
| Redpanda to Android after deadline fix | The optimized gateway requested 120 seconds on the local relay. Separate register and receive processes used the Keystore-backed test identity. Encrypted reopen, decryption and revocation passed. | No live external service, production key or provider was involved. |

### Final Android verification boundaries · 28 December 2026

| Check | Current evidence | Open requirement |
|---|---|---|
| Android 14 and accessibility | Host discovery inventoried all 14 cases. On the fresh software image the system process lost the network stack and Package Manager disconnected before bridge installation. On restart the window service was unavailable. | Repeat the entire default gate on a stable accelerated API 34+ AVD. The Android 9 passes cannot establish API 34 accessibility coverage. |
| FOSS and Play binaries | Both rebuilt debug APKs equal the copies used for Android 9 byte for byte. All six device packages passed inspection. The fresh host run passed 307 tests across 72 suites with 42 reference images. | Signed release runtime, external integration, adaptive device and manual accessibility checks still need evidence. |
| Profile and benchmark packaging | Both distributions built the isolated non-minified and benchmark runners. All four passed the checks in `scripts/verify_startup.py --build-only`. | Production profile generation, physical TTID and 120 Hz frame measurements remain open. |

### First-release packaging · 28 December 2026

| Boundary | Verified implementation | Still required |
|---|---|---|
| FOSS direct installation | Both release variants and bundles reproduced the prior SHA-256 values. The selected FOSS APK uses io.huly.android and includes the same JNI payloads as the reviewed builds. | The APK is separate from io.huly.android.debug. It needs its own server sign-in and a retained update key. |
| Desktop key creation and reuse | scripts/signing/assemble.py binds the APK and apksig hashes into Sign-Huly.jar. SignHuly.java creates the first PKCS12 identity outside the checkout, checks the local certificate fingerprint and verifies its own output. test_signer.py independently checks signature, payload preservation and key reuse. No Huly protocol changes. | Retain the real key folder and password privately. Tests use disposable credentials. The direct-install utility does not sign AABs or enroll an app in Play. |
| Minified first launch | A temporary signature allowed the FOSS release to install on AOSP Android 9 x86_64. The first screen check was obscured by a system alert. On retry UI Automator verified the server form and opened the certificate and service settings, including custom CA and JSON overrides. The activity window retained SECURE. | Local UI only. No server request, authentication, certificate exchange, API 34+ accessibility run or physical-device result is implied. The release key stays with the owner. |

### Universal 0.1.1 client and private server · 28 December 2026

| Boundary | Implemented and tested | Limits |
|---|---|---|
| Server choice and local trust | Separate first-run HTTPS address, QR onboarding and user-confirmed file import. The file carries one canonical URL, public CA and server SPKI pin. The parser rejects extra fields, oversized inputs, cleartext, embedded credentials, invalid pins and invalid CA data. Changing the address clears imported trust. The host and Kotlin/UniFFI test rejected a mismatched pin before HTTP. | The file is private operator information. It does not contain an account token. Compare the fingerprint out of band. No automatic installation in the Android trust store. |
| JSON RPC, discovery and WebSocket opening | The in-memory table uses hashed HTTP origin and path or WebSocket origin, up to 128 entries. HTTP 429 and positive integer Retry-After activate a pause immediately. Responses 502, 503, 504, 522 and 524 activate it after three consecutive errors no more than one minute apart. Default wait is 30 seconds. Numeric delay is capped at 300 seconds. Only one recovery request is admitted at a time. Sign-in reports the remaining delay. | Separate direct file transfer paths retain their own retry policies. A date-form Retry-After is not interpreted. Clients using the same WebSocket origin share handshake pressure. This does not guarantee service capacity. |
| Private server | Adapted the reference self-host stack at ca3808a57c83518b971343df7d073753f38796ed for the v0.7.426 service contract. The host checks config.json for VERSION, ACCOUNTS_URL and COLLABORATOR_URL after Compose startup. Local proxy tests verify routing of /_accounts, /_transactor and /_collaborator. | Single-node deployment on a trusted LAN. No public Cloudflare route, remote access, optional LiveKit or push provider provisioning. Real-host sign-in, workspaces, collaboration, backups and recovery remain unverified. |
| Universal distribution | Default build has no app-link host. The new source and APK checks reject operator-specific manifests, generated profiles, private key material and deployment filenames. The optional local private directory check also searches for operator-specific values. | Run against the actual private directory on a trusted local machine before any public distribution. Static checks complement review. |

The 0.1.1 distribution check uses a disposable private host with a random local network and fresh identities. Both APKs passed the scan, and the modified APK controls carrying an address, secret, SPKI digest and CA certificate failed as expected. This verifies detection of the tested encodings. The operator's private data is separate from the test setup.

The host readiness check follows `foundations/core/packages/account-client/src/client.ts` and `pods/authProviders/src/index.ts` for GET /providers. The private proxy removes /_accounts. An empty provider list is valid. Readiness does not send account credentials or call the advertised providers. An available provider endpoint alone cannot verify sign-in, workspace creation or data persistence.

Android regression evidence includes the 26 authentication module tests and 42 screen comparisons across authentication, the command palette and editor. Reference fixtures matched the pinned platform snapshot. The reference results do not establish live authentication, continuous collaboration or physical-device behavior.

All nine storage workloads passed the original p99 limits during an isolated 100,000-record run. A concurrent build run had missed two of the same limits. This host result covers the measured local queries and does not establish mobile frame times or production server capacity.

In the optimized FOSS APK on Android 9, selecting the disposable file in DocumentsUI and accepting its contents generated no requests at the TLS origin. Only Check server sent GET /config.json without Authorization. The displayed discovery version and account URL matched the fixture, and the certificate viewer showed the expected test subject. This confirms the tested path through Android, Kotlin and the native client. A real private host, session and workspace were outside this check. Two earlier launch timeouts and the later successful run are recorded in BUILD_VERIFICATION_LOG.md.

## 2026-12-29 · Device images and private installation

The native document and issue editors can request a content URI through the Android system picker. Preview and re-encoding happen locally. Only an explicit confirmation calls the workspace upload operation. The image insertion uses the existing file-id and text fields and carries the original document identifier locally to reject a stale result. Offline file selection is possible, but the direct upload needs a connection. The separate Drive queue is unchanged. Live interoperability and orphan cleanup after interruption remain open.

Linux setup verifies the running service list, health, sole private port binding, exact local certificate and rejection of an unrelated Host header before showing pairing details. Local TLS, proxy and Compose configuration were tested independently. This is not evidence that a deployment exists on the owner's PC.

## 2026-12-29 · Storage and editor interoperability evidence

The test in self-host/test_media.py drives the compiled workspace and editor code through CheckMedia.kt. It discovers each service via an anonymous HTTPS configuration request, selects the workspace and verifies bearer separation. The front receives multipart POST on the workspace path. Datalake receives multipart POST on upload/form-data/{workspace}. Hulylake receives PNG PUT on api/{workspace}/{file}. All three cases assert the authorized readback path, failure and retry counts and absence of a stale upload checkpoint. The local CRDT consumes the slash command and preserves the file ID and alt text across an encrypted reopen. The tests use generated host credentials and do not contact a live workspace. Multi-part Drive resumption and the remote garbage-collection policy are separate concerns.

## 2026-12-29 · Universal package boundaries

Both 0.1.2 release variants passed the source, manifest, packaged resource and generated private configuration exclusion checks. Negative controls injected a server address in UTF-16, a credential, a binary pin and a DER certificate into four temporary APK copies. All four were rejected. These results cover the tested artifacts and values. Recheck any locally modified release against its private directory before distribution. Neither the synthetic HTTPS integration nor a local Docker Compose render certifies a live server.

## 2026-12-29 · Build 4 client checks

The reviewed image and its encoded upload now use one immutable frame. A native graphics test changes and recycles the caller's bitmap before upload and verifies the original pixels survived. Fourteen editor photo tests pass. The application starts with an empty server field and the secure window flag on the tested API 28 emulator. The launch command timed out and post-input UI inspection failed. These results do not certify the physical-device startup target, live workspace authorization, or real deployment interoperability.

All nine 100,000-record workloads met their existing host p99 limits for this checkpoint. The full timing table is in BUILD_VERIFICATION_LOG.md. The offline fault driver recorded 2,500 completed operations with no losses or duplicates. Live service load, physical performance, long-lived collaboration and production authorization remain separate open checks.

## 2026-12-29 · Source checkout portability

| Area | Verified | Still open |
| --- | --- | --- |
| Encrypted cache migration | Both source versions compile from an export without private Git history. The schema 2 to 3 upgrade, downgrade refusal and 100,000-record verification passed. A corrupt historical source fixture failed before extraction. | Device storage and long-running upgrade coverage |
| Server independence | The universal source check and all 20 local host tests passed. Four test copies with injected deployment data were rejected. The app still starts with an empty server field. | A live installation and account on a separately managed Linux host |
| Android release | The installed test copy matched the expected APK digest. The repeat on software Android 9 timed out with a System UI dialog visible. | Successful automated launch, hardware measurements, release signing and other outstanding feature and system checks |

The source branch is for development. These checks leave the wire contract, app version, APK and production release criteria unchanged.
