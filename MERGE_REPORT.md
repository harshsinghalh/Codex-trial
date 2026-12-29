# Huly Android integration

The first parent is the original Android project at `c914573`. The second is the independent reconstruction at `d6fbec0`. The Git histories had no common commit. The source tree from the second ZIP matched its Git bundle byte for byte. Each bundle passed Git verification. Both implementations targeted hcengineering/platform v0.7.426.

The working branch is `huly-android`. The two original heads are ancestors of the merge in the private bundle. The GitHub branch distributes the integrated source tree. The second branch's README, CONTINUITY.md and VERIFICATION.md describe the earlier standalone application. Their test totals, emulator runs and signing rehearsal apply only to that branch.

## Decisions by feature

| Feature | Original project | Independent reconstruction | Combined implementation |
| --- | --- | --- | --- |
| Packaging | io.huly.android, min API 26, SDK 36, NDK r29, FOSS and Play | dev.huly.mobile, different JNI names, older NDK | Retained the original package, app modules, Gradle wrapper and three ABI targets. Integrated adaptive launcher artwork and explicit data extraction exclusions. |
| Discovery and login | Multi-profile Rust discovery, credential vault, login and OAuth | Android REST discovery, password, email code, endpoint review | Kept the original authentication path and its per-workspace authorization. No second account store or transport. |
| Storage and reconnect | SQLCipher, atomic outbox, native sync, background drain | AES-GCM file cache, pending-message log and manual retry | Retained SQLCipher and Keystore, including durable transaction replay. The separate REST outbox cannot be replayed safely as a native transaction queue. No private data was present to migrate. |
| Calendar and recurrence | Generic event browser and cached widget | 15 model and two UI tests, 13 upstream examples, day/week, all-day events, reminders and exceptions | Ported both calendar modules and their tests into feature/calendar-time. The model uses Huly month indexing, separate override keys per calendar and original start, visibility checks and immutable occurrence snapshots. Added agenda, three-day, month, zoomable timeline, meeting links and guest editing. |
| Event changes | Shared transaction and collection link types | Direct calendar REST submission | Writes use the original Change, CollectionLink and WorkspaceData.write path. The bridge checks account, workspace and social identity. The calendar observes the original membership and document streams. |
| Tracker | Drag board, filters, issue details, sub-issues, server sequences | Create-time priority and validation before reserving a number | Added both to the original issue editor, with tests that invalid requests make no reservation. Kept the original drag and rank engine after exact differential testing. |
| RPC and rank | Rust transport, binary framing, Snappy, arbitrary-precision LexoRank | Dedicated Rust JNI for Snappy JSON and ranking | Ported malformed input, edge and repeated insertion tests, plus the 10,000-key JavaScript comparator. Retained a single native library. |
| Chat, inbox and search | Read cursors, voice, replies, presence, inbox actions and hybrid search | REST chat and comments, inbox read action, server search | Preserved the original implementations. Avoided dual delivery of the same change. |
| Documents and Drive | Native Yrs editor, file history, offline pins, SAF, sharing and media viewers | Text and version metadata | Preserved the richer original modules. |
| Contacts and plugins | People, recruit, HR and custom schema inspection | People list | Kept the original destinations and editable inspector. Advanced domain views remain open. |
| Widgets and quick capture | Opt-in widgets with workspace selection and tile | Calendar model with privacy and exception handling | Connected the schedule widget to the same recurrence and permission model. |
| Release checks | Native integrity, Compose reports, debug APK validation | Local unsigned release checks and opt-in certificate verification | Adapted scripts/release-check.sh to the original app ID, launcher and native payload. Verification does not publish anything. |

## What happened to the second project's tests

| Reconstructed suite | Verification in the combined project |
| --- | --- |
| Calendar core and UI | Ported all 15 model cases and the two Compose interactions. CalendarIntegrationTest exercises the original transaction envelope, identity boundary and paging. PlannerTest and PlannerScreenTest exercise work slots added since the merge. |
| ActivityTest and SignInScreenTest | FirstLaunchTest runs against the Android application. ServerFormTest exercises cleartext rejection and recovery before discovery. AccessTest and PairingTest cover the original credential methods and origins. The original login uses the server review and workspace chooser in SignIn.kt. |
| HulyTest | The original client uses huly-account named parameters and discovery. Accounts.connect compares the returned UUID to the selected space and Accounts.withServer checks the known service. The reconstruction's REST-only mock sessions cannot establish parity for the original WebSocket transport. Live tenant verification is still required. |
| TrackerTest | The combined suite tests server numbering, project filtering, priority, stage validation and ranking. A disallowed stage or project cannot consume a server sequence. |
| WorkspaceTest and OutboxTest | The original profile, chat, notification and SQLCipher code remains the runtime. ModelsTest, MessageTest, InboxTest, CollaborationTest, encrypted group rollback and bridge reopen tests cover relevant behaviors. A real failed send and reconnect across two tenants is still required. |
| NativeTest, Android instrumented storage and Rust tests | The original UniFFI bridge supplies ranks. DeviceEngineTest exercises reopening, an outstanding transaction, search, editor persistence, independent vault entries and their removal. The rank differential and malformed compressed input checks are independent of Android. |

The underlying tests differ wherever the transports and stores differ. Use BUILD_VERIFICATION_LOG.md for actual executions on this branch. Neither the old test totals nor the second project's temporary signing certificate count toward release.

## Restore and review

For normal development, use the [source checkout](README.md#get-the-source). The following recovery instructions apply only to maintainers with the original private archive. Extract it and clone its bundle to inspect the pre-integration histories.

```bash
git clone --branch huly-android source.bundle huly-work
cd huly-work
git remote remove origin
git fsck --full
git log --oneline --graph --all
```

Both parent commits remain reachable through the merge even after removing the bundle remote. To inspect the untouched versions after cloning use `git show c914573:README.md` and `git show d6fbec0:VERIFICATION.md`. Use the top-level README and BUILD_VERIFICATION_LOG.md on the combined branch for build instructions and current evidence.

## Release boundary

The `huly-android` branch distributes source, universal self-hosting templates and verification tools. The APK remains subject to the outstanding release checks. Keep deployment files, certificate pins, signing keys, recovery bundles and build artifacts outside the public repository.
