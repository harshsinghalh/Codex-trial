# Build verification log

## 2026-12-19 · Reconstructed checkout

The earlier temporary workspace was absent on restart. Its local commits, test runs and packages cannot establish a result for this checkout. Only checks actually run here count. No remote or production signing material is used.

### Phase 0

Ran the following from the repository root with Node 24.24.0, npm 11.21.3, curl, tar and sha256sum.

```sh
scripts/reference.sh
(cd protocol-fixtures/generator && npm ci --ignore-scripts --no-fund --no-audit && node generate.mjs --write)
scripts/verify-phase0.sh
```

The first generation wrote the goldens and reported an absent matrix. Added the matrix and removed HTTP verbs from the account RPC enumeration. The generator and both subsequent byte comparisons passed on all 41 files. The index covers 14 requested domains, 198 decorated types including core, activity and task, 104 account method literals and 14 connection call names. It includes 89 source hashes. The loopback server received 21 reference HTTP requests. The transaction reference has 500 mutations, 100 queries and 50 conditional envelopes. All 12 reference Packr frames round-tripped in Node. These are offline checks. Live self-hosted interoperability and release gates remain open.

### Reference corrections during native parity testing

A manual AST review showed that Yjs 13.6.27 XmlElement.clone copies only string attributes. Replaced it with a typed copy operation and added equality checks against the unmodified reference AST plus explicit checks for a Boolean checkbox and a nested extension object. The 41 files again passed both deterministic runs. The HTTP capture normalizes the randomly generated communication transaction ID. The inbox is a workbench registration with no standalone decorated model.

The first JavaScript reverse-direction assertion received a Map and BigInt. Replaced ordinary MessagePack maps with msgpackr records and encoded large, exactly representable integral values as JS numbers. Huly's unmodified RPCHandler then read all 12 messages back with deep equality. Truncation at byte 47 initially left a provider auth type with no payload. The decoder now validates the auth subtype and length before dispatch. The previously failing assertion passed. Android dependency compilation initially failed due to incorrect cargo-ndk platform and package syntax. The native script uses -P 26, a workspace package and the packaged NDK LLVM tools. Replaced deprecated Rust TLS provider construction with the explicit AWS-LC provider. The account code passed all three release cross-compiles with no remaining warning.

### Native host

The reconstructed native workspace contains nine crates. Used Rust 1.91.1. All 26 tests passed, no errors or ignored tests. Key checks include the two directions of wire interoperability, ordered queries, CRUD and mixin reducers, conditional transactions, UTF-16 offsets and relative cursors, Hocuspocus framing, rejection of an invalid database key, FTS5, callback delivery, journal compaction, and domain separation of envelope and database keys. The SQLCipher invalid-key test intentionally produces authentication diagnostics. The randomized suites each execute 10,000 cases. The storage suite compared scalar, list and optional field results with an independent reducer and both stores. Native host timing does not establish Android P95, P99, TTID or frame latency. The checks on this entry ran with a separate Cargo target directory for host builds.

```sh
cargo fmt --all
cargo clippy --workspace --all-targets --locked -- -D warnings
scripts/generate.sh
cargo test --workspace --locked
```

### Binary conformance and NDK

Added a byte-level comparison after the semantic round trip. The initial raw Snappy encoder differed from snappyjs at frame 3 because the two encoders selected different literal runs. Added the deterministic snappyjs reference encoder and retained the standard raw codec test. All 12 Packr and 12 compressed frames then matched exactly. The three wire tests passed without weakening any assertion. Rebuilt all Android libraries after updating the serializer. Each exported the UniFFI engine constructor and Android platform verifier initializer. ARM64 and x86-64 LOAD segments are aligned to 16 KiB. ARMv7 LOAD alignment is 4 KiB.

```text
8ec680ed839e7d46af7efc0c73cc25d4d4e6849e0fa729e21b5ea0b5e93deaec  jniLibs/arm64-v8a/libhuly_uniffi.so
402468f22e01e906dc3b50967a9f874136471e7fe20d09aad191dd2ef67de9f3  jniLibs/armeabi-v7a/libhuly_uniffi.so
1bb2be04e16241b2ebf320d2b7abd130a6dab8526777dbb5d72ce4ad0930cb19  jniLibs/x86_64/libhuly_uniffi.so
9ed5bb0dd08fed3ec0d219da59bc87a4bca8374bb4cdcde0a56221d40b6e0b5d  kotlin/io/huly/android/nativebridge/huly_uniffi.kt
```

### Phase 1 rerun · 2026-12-19

The final host sequence exited 0. Each named integration binary passed 3/3 and both full configurations passed 26/26, including the repeated checks. The JavaScript peer accepted all 12 return frames. The generated Kotlin host used the actual native engine for database encryption, observer delivery, replay, outbox, rich text, search and LexoRank. The final Android checksums passed 4/4 after regeneration.

```sh
scripts/verify-phase0.sh
cargo fmt --all --check
cargo clippy --workspace --all-targets -- -D warnings
cargo test -p huly-rpc --test wire_parity
cargo test -p huly-core --test query_and_tx_parity
cargo test -p huly-crdt --test yjs_parity
cargo test --workspace
cargo test --workspace --all-features
cargo run --locked -p huly-rpc --example reencode |node protocol-fixtures/generator/verify-wire.mjs
scripts/generate.sh
scripts/verify-kotlin.sh
REGENERATE_BINDINGS=0 scripts/build-native.sh
(cd target/android && sha256sum -c SHA256SUMS)
```

### Android foundation and bridge · 2026-12-19

Extended the native bridge to return the verified Front leaf certificate from the same discovery response. Exposed the resolved Account endpoint and added a workspace-scoped invite. Repeated the Phase 1 host sequence above, Kotlin host check and three Android builds. Each exited 0. The resulting inputs for Android were as follows.

```text
c4d93d89b4a073d0f40523cb787a827b747e03542a45d214e95e19cf5367f52c  jniLibs/arm64-v8a/libhuly_uniffi.so
b6f9fa5d60b3c2acd8347eb97fab45d7bd64862a219233df33d1eb52b6f2289f  jniLibs/armeabi-v7a/libhuly_uniffi.so
5a222ea8c793ef7624c4205f116c377642b450202ba65b88a0d23ef96a7ba346  jniLibs/x86_64/libhuly_uniffi.so
860618024c96a86556cf6ffaeea4565b3cde6bc581bc4235f0a592f529d91f5e  kotlin/io/huly/android/nativebridge/huly_uniffi.kt
```

Initial Kotlin formatting and Detekt runs found constant naming, unnecessary nesting, filename and method length issues. Extracted helpers and fixed naming. The first aggregate build produced both debug APKs but the analysis process used a filename captured before the Domain.kt rename. A prior packaging check also identified the stale library from the pre-certificate build. Rechecked the current native bytes and configured the NDK version so AGP can process the AndroidX native dependency. The local adb device list was empty. Debug package checks establish build integrity only and cannot replace physical-device verification.

### Phase 2 gate · 2026-12-19

The first full Gradle rerun passed but the additional APK report classified the framework FragmentActivity as unstable. Separated the Java lifecycle entry point from Compose state and reran the complete sequence. The core and feature reports showed zero unstable classes or parameters. The application reports had zero unstable classes or composable parameters. Both APK signatures, alignment at 16 KiB, launcher, target SDK, CRCs, native contents and font resources passed. There were no skipped tests, errors or failures. The counts are for the debug gate and do not establish service compatibility, device performance, release signing, notification delivery or end-to-end feature completion.

```sh
scripts/verify-android.sh
# The script runs the following commands in android
./gradlew :app:assembleFossDebug :app:assemblePlayDebug :core:testDebugUnitTest detekt ktlintCheck
python3 ../scripts/android-report.py
```

```text
BUILD SUCCESSFUL in 40s
241 actionable tasks: 17 executed, 224 up-to-date
Unit tests 20, stable classes 6, composables 14, unstable entries 0
All 15 browser destinations use indexed types
app-foss-debug.apk 65796265 5f7f0a6a12cc8dfc64d7d2983a5d9507217d806ef35d2d2ebc804f6b18f13da6
app-play-debug.apk 65796258 651a683931bde2174ab157280bfe1c2a0ac266f1f1e9e8f83d5007f8281ba9c0
```

### Phase 3 · Host checks, document export and editor

Added typing, selection, formatting, slash command, Unicode range, tree, transaction and export tests. The first export compilation encountered a changing source set and later Android PdfDocument did not implement Kotlin's expected Closeable receiver. The runtime test then found that Robolectric 4.15.1 returned a closed native writer before the first page. Replaced the writer with a streaming PDF implementation using Android Canvas and StaticLayout. Kept the Android PdfRenderer test in the instrumentation suite and checked a real 240-line multilingual file with a separate PDFBox parser and renderer on the host. AWT is available to the test JVM but absent from the Android compiler class path, so the host renderer inspects pixels through reflection. The host check requires at least three pages, a nonzero last page height and visible last-page pixels. This is additional coverage independent of the on-device reader.

The Android instrumentation APK compiled. No physical device was attached for this gate. Robolectric ran at API 35. All 30 native tests passed, including 3 wire, 3 query/transaction and 3 Yjs parity tests. Clippy with warnings denied, host bindings, SQLCipher editor reopen, and NDK rebuild for the updated bindings passed. No skipped host tests. Commands were run from the repository root, except where specified.

```sh
scripts/generate.sh
REGENERATE_BINDINGS=0 scripts/build-native.sh
(cd android && ./gradlew --no-daemon :feature:documents:testDebugUnitTest :feature:documents:assembleDebugAndroidTest :app:compileFossDebugKotlin --continue)
scripts/verify-editor.sh
```

The stress harness applies 100 ticks at 100 ms spacing. Each JavaScript editor and the Rust client inserts a distinct marker at the same position each tick. It duplicates some packets and withholds both directions of data from Rust over five intervals while offline edits continue. It checks every unique marker, all final trees and all four unmodified sibling subtrees. This test uses in-process transport plus subprocess IPC. It does not exercise a remote Huly deployment.

```text
{"peers":21,"cadenceMs":100,"elapsedMs":10000,"edits":2100,"drops":5,"recoveries":5,"identicalTrees":21,"untouchedSubtrees":4}
BUILD SUCCESSFUL in 49s
307 actionable tasks: 31 executed, 276 up-to-date
Unit tests 35, stable classes 8, composables 41, unstable entries 0
All 15 browser destinations use indexed types
app-foss-debug.apk 104193171 8b780fc9017f82ec3f2d4df2a8cad4e7f07b03aacc6903db465951c1e1de19af
app-play-debug.apk 104193171 4c1e17f76ea2b77bb4a4555aa2f210e2806401fa280bcbfc196c1f3c1e5c8a10
All required editor suites present and passing
```

### Android emulator follow-up and Phase 4 storage checks

The AOSP x86_64 API 28 emulator ran with software CPU emulation and SwiftShader. PDF rendering passed 1/1 in 10.742 s. The FOSS debug APK from e53685b installed. The first launch timed out at the adb client after 12.615 s. ActivityManager logged the first display after 26.149 s. A system UI responsiveness dialog left from boot was dismissed with Wait. Reopening returned OK and UI Automator showed the Huly server address form. Tapping the certificate settings control exposed the pin, CA and service overrides. The app crash buffer was empty. These are smoke checks only. This emulator cannot provide hardware performance or accessibility certification.

The updated native bridge instrumentation passed 1/1 in 5.167 s before the grouped queue change. It initialized platform TLS verification and the JNI/JNA library, compared LexoRanks, persisted Unicode content in an issue description and reopened SQLCipher with a pending change and a matching prefix search. The group commit tests below cover all-or-nothing enqueue, retry across reopen, rejection, duplicate delivery and confirmation.

```sh
adb install -t -r -g --no-streaming android/feature/documents/build/outputs/apk/androidTest/debug/documents-debug-androidTest.apk
adb shell am instrument -w -r io.huly.android.feature.documents.test/androidx.test.runner.AndroidJUnitRunner
adb install -t -r --no-streaming android/app/build/outputs/apk/foss/debug/app-foss-debug.apk
adb shell am start -W -n io.huly.android.debug/io.huly.android.MainActivity
adb shell uiautomator dump --compressed /sdcard/check.xml
(cd android && ./gradlew --no-daemon :core:engine-bridge:assembleDebugAndroidTest :feature:command:compileDebugKotlin --continue)
adb install -r -t --no-streaming android/core/engine-bridge/build/outputs/apk/androidTest/debug/engine-bridge-debug-androidTest.apk
adb shell am instrument -w -r -e class io.huly.android.core.enginebridge.DeviceEngineTest io.huly.android.core.enginebridge.test/androidx.test.runner.AndroidJUnitRunner
cargo clippy --workspace --all-targets -- -D warnings
cargo test -p huly-storage --test group_commit
cargo test -p huly-uniffi
scripts/generate.sh && scripts/verify-kotlin.sh
REGENERATE_BINDINGS=0 scripts/build-native.sh
(cd android && ./gradlew --no-daemon :feature:command:testDebugUnitTest :feature:inbox:testDebugUnitTest --continue)
```

The two group tests and four initial search and inbox JVM tests passed. Phase 4 is in progress. No release or remote repository change.

### Native recheck on 20 December 2026

Rebuilt the local checkout from the Git bundle. Both fixture generations produced 41 goldens covering 14 domains. Rebuilt host bindings with scripts/generate.sh, then ran scripts/verify-kotlin.sh, cargo fmt --all --check, cargo clippy --workspace --all-targets -- -D warnings, cargo test --locked --workspace and scripts/verify-convergence.sh. All 34 Rust tests passed with zero skips, including the two storage group cases. Kotlin host integration passed. The 21 peers converged after 2,100 edits with five disconnects and five recoveries in 10,049 ms. Four sibling subtrees were unchanged. Audio capture and server delivery still require Android hardware and an authorized tenant.

### Tracker, Chunter and routing integration on 20 December 2026

```sh
cd android
./gradlew --no-daemon :feature:chunter:testDebugUnitTest :feature:command:testDebugUnitTest :feature:inbox:testDebugUnitTest :core:engine-bridge:testDebugUnitTest --continue
./gradlew --no-daemon :feature:chunter:testDebugUnitTest :feature:tracker:testDebugUnitTest :feature:documents:compileDebugKotlin --continue
./gradlew --no-daemon :feature:tracker:testDebugUnitTest :feature:chunter:testDebugUnitTest :app:compileFossDebugKotlin --continue
./gradlew --no-daemon :feature:tracker:testDebugUnitTest :feature:inbox:testDebugUnitTest --continue
./gradlew --no-daemon :feature:tracker:testDebugUnitTest :app:compileFossDebugKotlin --continue
```

A return split from its expression in Rooms failed the first compile. Joining it fixed compilation. The first drag injection did not wait for the long press. Advancing the test clock independently exposed continuous frame requests while stationary. Guarding frame requests with real scroll availability resolved that timeout. The next run found duplicate accessible text in the floating drag preview. Removed the preview semantics while preserving the interactive source. The last run passed in 52 seconds. Results across the reruns include 6 tracker, 5 chat, 2 command and 5 inbox tests with zero remaining failures. These runs do not establish refresh rate, live server compatibility or performance on physical devices.

### Collaboration verification and live room activity — 20 December 2026

```bash
cargo fmt --all && cargo clippy --workspace --all-targets -- -D warnings && cargo test --workspace --locked
scripts/generate.sh && scripts/verify-kotlin.sh
REGENERATE_BINDINGS=0 scripts/build-native.sh
scripts/verify-collaboration.sh
```

All 35 Rust tests passed. Generated the Kotlin bindings and rebuilt arm64-v8a, armeabi-v7a and x86_64 libraries. The first Android run failed formatting. The next Gradle run passed but the Compose report found an unstable CoroutineScope in shared operation state. Passing a launch callback fixed the report without disabling the check. The final run passed rank and grouped transaction tests, both debug builds, detekt, ktlint and all 57 Android unit and host UI tests. Compose reports showed 16 stable classes, 79 composables and zero unstable entries. Both debug APKs were 105,531,372 bytes. No production signing or physical device measurements were performed. Signal tests cover filtering, expiry and input activity. Live interoperability still requires two users in the same upstream workspace.

### Encrypted query windows and 100,000 mixed records — 20 December 2026

```bash
cargo run --locked --release -p huly-storage --example collaboration_scale
cargo fmt --all --check
cargo clippy --workspace --all-targets -- -D warnings
cargo test --locked -p huly-storage
cargo test --locked -p huly-uniffi --test bridge
cargo test --workspace --locked
scripts/generate.sh && scripts/verify-kotlin.sh
REGENERATE_BINDINGS=0 scripts/build-native.sh
```

The release-mode host harness creates 40,000 issues, 40,000 messages, 10,000 documents, 5,000 people and 5,000 files. It measures 100 samples per operation, each on a newly opened SQLCipher connection. It validates the returned rows and sort order. Timings exclude the open and key setup, use the host OS cache, and include local query execution plus JSON decoding. Each p99 is the 99th value of the sorted 100 sample times. The original 15 ms board and chat targets and 25 ms FTS5 target remain strict. These numbers cannot establish physical device startup, workspace switch time or frame pacing.

| Iteration | Board P95 / P99 ms | Chat P95 / P99 ms | FTS5 P95 / P99 ms | Outcome |
| --- | ---: | ---: | ---: | --- |
| Initial full class scans | 1599.096 / 1944.867 | 829.728 / 1224.909 | 18.025 / 82.480 | All three missed |
| Indexed windows | 5.492 / 9.284 | 5.560 / 15.017 | 30.941 / 46.889 | Chat and search missed |
| Rank before document reads | 7.372 / 13.324 | 10.372 / 14.671 | 32.996 / 43.126 | Search missed |
| Bounded local BM25 scoring | 13.930 / 19.654 | 6.299 / 13.540 | 14.011 / 18.563 | Board missed |
| Partial covering indexes | 3.536 / 20.996 | 2.230 / 4.220 | 6.631 / 13.865 | Board missed |

Migrating schema 1 to 2 assigns stable row identifiers and relinks text by document ID in one transaction. An upgrade from a cache with mismatched FTS row IDs passed checks for both text results, a pending edit and a draft after compaction. Unknown newer schemas are rejected. Tests also compare indexed windows with the reference evaluator, replay model changes into active subscriptions, exercise offline class and mixin queries after reopen and check broad and narrow prefix searches. All 41 workspace Rust tests passed.

### Tracker paging, read positions and App Links — 20 December 2026

```bash
cd android
./gradlew --no-daemon :app:processFossDebugMainManifest :app:processPlayDebugMainManifest -PhulyAppLinkHost=links.invalid
./gradlew --no-daemon :feature:tracker:testDebugUnitTest :app:compileFossDebugKotlin --continue
./gradlew --no-daemon :feature:chunter:testDebugUnitTest :feature:tracker:testDebugUnitTest :core:engine-bridge:testDebugUnitTest :app:compileFossDebugKotlin --continue
```

Extracted project and ticket selection to pass detekt complexity checks. The targeted builds passed with 7 tracker, 6 chat, 3 read cursor and 4 collaboration bridge tests. The read tests exercise the identities on an account, timestamps, read-only guests, foreign notifications, and a batch crossing the native transaction limit. The first Compose report identified an externally compiled account value as unstable. Its entire state consists of immutable values and a persistent set. Added the immutable contract and scheduled the full build and report. An initial manual check of opt-in manifests ran after a default compile had overwritten the FOSS manifest and failed. The gate now regenerates and checks both opt-in manifests before checking both default builds.

### Collaboration build and verification — 20 December 2026

Ran `scripts/verify-collaboration.sh` after the three updated NDK libraries passed export, alignment and checksum checks. The opt-in manifest build passed in 26 seconds. Both merged manifests had the expected verified host. The default build passed in 2m 47s, including detekt, ktlint and both debug flavors. Both default manifests contained only the custom URI filter for VIEW. The Android report counted 62 passing tests, 18 stable classes, 80 composables and zero unstable entries. The verifier also checked rank properties, grouped commits, storage windows, offline replay, all seven named collaboration suites, APK signatures, zip alignment, packaged fonts and equality of every embedded native library. The Android Debug certificate is distinct from production signing.

| Debug build | Bytes | SHA-256 |
| --- | ---: | --- |
| foss | 105652396 | fce56da6f8888a5ca16e10b8f24d7f9b63f1001f9cafc56148440247130cc96a |
| play | 105652396 | 3b13668700db266ec1e04af2dd8a30acc714e030de9fa2da064371eae505f9af |

ADB listed no devices. Frame times, physical performance and deployed domain association remain unverified.

### Host storage gate after indexing — 20 December 2026

Ran `cargo run --locked --release -p huly-storage --example collaboration_scale` after the Android build completed, with the query page allocation bounded and pre-sized. Populating 100,000 documents took 22,050 ms. All three storage assertions passed together on this run. Earlier runs above show significant host timing variation. The search result passes the 25 ms storage P99 threshold. It does not establish the separate command palette interaction goal of less than 20 ms.

| 100 samples per operation | P50 ms | P95 ms | P99 ms | Maximum ms |
| --- | ---: | ---: | ---: | ---: |
| Board | 1.054 | 3.463 | 5.601 | 6.703 |
| Conversation | 1.105 | 5.695 | 10.003 | 10.296 |
| FTS5 | 1.897 | 21.324 | 23.493 | 29.929 |

### Phase 5 · Schema inspector

Ran `cargo fmt --all`, `cargo clippy --workspace --all-targets -- -D warnings`, `cargo test --workspace --locked`, `scripts/generate.sh`, `scripts/verify-kotlin.sh` and `REGENERATE_BINDINGS=0 scripts/build-native.sh`. All 43 Rust tests passed. The new tests check class inheritance, installed mixins, updates, removal and cycles. Rebuilt and validated all three Android ABIs.

Ran `./gradlew --no-daemon :feature:crm-hr:testDebugUnitTest :app:compileFossDebugKotlin --continue` in android after simplifying a descriptor predicate flagged by detekt. All 5 inspector tests passed, including Compose dialog validation and a read-only display. The compiler report had zero unstable entries for this module. Tests use synthetic schema values, not live workspace records. Phase 5 is in progress.

### Drive transfer recovery — 20 December 2026

Restored the complete source bundle at 43cc613 to a fresh execution host, then reconstructed the changes made after that checkpoint. `scripts/verify-phase0.sh` matched the pinned reference twice. The restored native upload adapter passed `cargo check -p huly-uniffi --offline` and `cargo build -p huly-uniffi --features cli --locked`. Fixed the fresh local Gradle proxy trust store and regenerated dependency metadata after restoring the drive module. The new module's debug unit test dependency tree resolved. Standalone detekt initially reported complexity in intent parsing and file staging. Extracting stream parsing and bounded copying resolved those findings. This checkpoint contains background transfer infrastructure. The UI and end-to-end checks are still in progress.

### Drive upload host verification after recovery

Ran `scripts/generate.sh`, `scripts/verify-kotlin.sh`, `cargo fmt --all --check`, `cargo clippy --workspace --all-targets --locked -- -D warnings`, `cargo test --workspace --locked` and `scripts/verify-convergence.sh` against the recovered transfer adapter. All 44 Rust tests passed. The host binding and database checks passed. The convergence run took 10,003 ms with a 100 ms cadence, 2,100 edits, five drops, five recoveries, 21 identical document trees and four untouched subtrees.

Added the Android SEND and SEND_MULTIPLE routes, explicit destination review, Drive folder browsing, grid and list layouts, folder creation, version history, Android file picker and transfer status. Fixed a return count and a line-length finding before the first app build. The share intent and Compose tests have been added and are pending execution at this checkpoint.

### Drive offline files and system shares · 20 December 2026

Ran `cargo fmt --all`, `cargo clippy --workspace --all-targets --locked -- -D warnings`, `cargo test --workspace --locked`, `scripts/generate.sh`, `scripts/verify-kotlin.sh` and `REGENERATE_BINDINGS=0 scripts/build-native.sh`. The workspace passed 47 Rust tests. The bindings passed the JVM smoke test and the arm64-v8a, armeabi-v7a and x86_64 checks passed. Tests cover response ranges, duplicate content, idempotent release and quota eviction.

In android ran `./gradlew --no-daemon :feature:drive:testDebugUnitTest :feature:crm-hr:testDebugUnitTest :app:compileFossDebugKotlin --continue`. The simulator granted the default URI check in the first permission case. The corrected test supplies an explicit denial, and a separate grant test compares the copied bytes. Fixed the file export launcher signature and coroutine context receiver caught by the compiler. Rerun passed 8 share, 7 offline and 5 inspector tests without skips. Removed the stored NotificationManager and File references flagged by the stability report. Full debug gate to follow. These tests do not exercise an authenticated live storage endpoint, Android process death or hardware codecs.

### Android system integration

Ran `cargo fmt --all --check`, `cargo test --workspace --all-features --locked` and `cargo run --locked -p huly-rpc --example reencode | node protocol-fixtures/generator/verify-wire.mjs`. Passed 47 tests and 12 Node decodes. After the first Compose report flagged platform base classes, moved the download and upload workers and Android Quick Settings service to core/work. Explicit widget provider broadcasts replace a refresh worker. The viewer receives the immutable title, type and path. The report gate is unchanged.

Ran `scripts/verify-collaboration.sh`. The opt-in merged manifests passed and both debug APKs assembled. The Gradle daemon stopped during test compilation. Retried using one worker and a 1950 MiB Gradle heap on the build host. Final test and artifact checks are recorded separately.

### Original checkpoint and recovery · 20 December 2026

At c914573, before workspace maintenance, the single-worker rerun of `scripts/verify-collaboration.sh` passed 88 Android tests across 26 suites with no skips, failures or errors. Detekt, ktlint and the report checks passed with 24 stable classes and 105 composables. The original APKs were each 74,446,687 bytes. FOSS SHA-256 was 0fa58f1713453f0dcf92818db227e8b7841d913ed82efcd1b148b12907de1876 and Play SHA-256 was dfcbb97678cb4d43e8bb11950a767607e5de66698ad08e546f290ac00ec19ba5. These were local debug outputs. Neither APK was published. The source and history were recovered from the private version 14 checkpoint after the old scratch directory was removed. Later uncommitted calendar work was reconstructed during the integration.

### Integration of d6fbec0

Verified both Git bundles with `git fsck --full` on their clones and compared the second checkout to its ZIP export with `diff -qr --exclude=.git`. No differences. `scripts/verify-phase0.sh` matched all 41 goldens twice, including 500 transactions, 100 queries and 12 wire frames. Ran `scripts/generate.sh`, `scripts/verify-kotlin.sh`, `REGENERATE_BINDINGS=0 scripts/build-native.sh`, `cargo clippy --workspace --all-targets --locked -- -D warnings` and `cargo test --workspace --all-features --locked`. All 47 pre-import tests passed. The Node verifier decoded 12 samples. The new `scripts/verify-imports.sh` compared the upstream TypeScript calendar fixtures byte for byte and matched 10,000 JavaScript rank keys. The first calendar compilation identified an Int/Long mask mismatch in event ID encoding. Corrected it before the rerun.

### Combined source after merge 1fe9d5f · 20 December 2026

Ran `cargo fmt --all`, `cargo clippy --workspace --all-targets --locked -- -D warnings`, `cargo test --workspace --all-features --locked`, `scripts/verify-imports.sh` and `scripts/verify-convergence.sh`. All 51 Rust tests passed with no failures or ignored cases. The rank comparison matched all 10,000 insertions and the 13 recurrence reference cases matched the generated fixture. The editor run finished 2,100 operations at a 100 ms cadence over ten seconds. Five dropped clients recovered. All 21 trees agreed and four untouched subtrees survived.

In `android`, ran `./gradlew :feature:calendar-time:testDebugUnitTest :feature:drive:testDebugUnitTest :app:compileFossDebugKotlin :feature:tracker:testDebugUnitTest --continue`. The first successful run passed 15 calendar model and two Compose tests. The Compose report identified unstable inputs. Copied the nested JSON tree at the calendar boundary, made revision identity explicit and represented immutable transaction types in the compiler's model. The rerun also passed the seven CalendarIntegrationTest cases and had zero unstable entries in the calendar production reports. Rebuilt all three native libraries with `REGENERATE_BINDINGS=0 scripts/build-native.sh`. The 64-bit ELF LOAD alignments were 16,384 bytes and the ARMv7 alignments were 4,096 bytes.

### Android integration and Planner · 20 December 2026

Ran `scripts/verify-collaboration.sh` at a0002d3. Both opt-in merged manifest checks passed. FOSS and Play debug APKs assembled. The new ServerFormTest passed on simulated API 34. The Gradle daemon terminated during the remaining host tests while a software emulator and static checks were running. This invocation did not complete the gate. The separate `./gradlew :core:engine-bridge:assembleDebugAndroidTest :app:assembleFossDebugAndroidTest :app:assemblePlayDebugAndroidTest --continue` built all three instrumented test packages. Gradle reported multiple Kotlin daemon sessions following the interruption.

Audited time/src/index.ts, models/time/src/index.ts, PlanView.svelte, TodoWorkslots.svelte and CreateToDoPopup.svelte before adding scheduling. At 1962369 ran `./gradlew :feature:calendar-time:testDebugUnitTest :feature:drive:compileDebugKotlin :app:compileFossDebugKotlin --continue` with one worker and a 1,280 MiB heap. All 31 calendar and planning tests passed across five suites. The seven new cases include an assignment conversion with one transaction group, foreign account and workspace rejection, de-duplication, slot rescheduling, repeated and missing hours, drag target selection and explicit tap confirmation. No unstable entries in the production calendar reports. `cargo fmt --all --check` passed.

### Combined debug verification · 20 December 2026

Reran `scripts/verify-collaboration.sh` from the combined project with the temporary Gradle home configured for one worker and a 1,320 MiB heap on this host. The command passed. Both opt-in and default manifest checks passed, along with the native bridge, rank, query-window and grouped mutation checks. The Android gate ran `./gradlew :app:assembleFossDebug :app:assemblePlayDebug :core:testDebugUnitTest detekt ktlintCheck`. All 121 tests across 32 suites passed with zero skips, failures or errors. Detekt and ktlint passed. The Compose report counted 41 stable classes, 126 composables and zero unstable entries. Both debug APKs passed ZIP integrity, 16 KiB alignment, launcher, font, SDK, three native library comparisons and signature checks. Verified v2 signatures separately with `apksigner verify --verbose`.

| Debug variant | Bytes | SHA-256 |
| --- | ---: | --- |
| FOSS | 75,062,253 | 1a5a33e4a971ac2a565c3de604abdaf7dca7c78122d2757d57a7d34519a02af5 |
| Play | 75,062,253 | 48d65f3bb392b2175a25832ad9db8a1f09521524f4f542c64a122a0b8bb40660 |

The local Android 9 API 28 x86_64 AOSP emulator used software CPU emulation. Initial attempts exceeded the available storage with the default userdata partition. A sparse 1,536 MiB partition worked. The system image had recurring radio service crashes. The engine test APK installed successfully and `adb shell am instrument -w io.huly.android.core.enginebridge.test/androidx.test.runner.AndroidJUnitRunner` passed both DeviceEngineTest methods. They used the Android x86_64 native library, SQLCipher, the edit journal and Android Keystore. ARM was verified at build and package level only. The first streaming install of the FOSS app timed out. Retried with the verified post-Planner APK using `adb push`, `adb shell pm install -r -t` and a separate test APK installation.

The exact FOSS debug artifact identified above installed on API 28 after the direct copy. Ran `adb shell am instrument -w io.huly.android.debug.test/androidx.test.runner.AndroidJUnitRunner`. FirstLaunchTest passed. It checked the default secure window flag, rejected an HTTP front URL and recovered after the input was cleared. This run covers the launch interaction the independent branch's older UI automation could not confirm. No live sign-in was performed.

### R8 and package verification · 20 December 2026

Ran `HULY_GRADLE_WORKERS=1 scripts/release-check.sh check` locally. The first FOSS R8 pass failed on the four desktop java.awt classes referenced by the optional JNA window adapter. The original keep rule retained the entire desktop API. Examined the JNA 5.17.0 AAR, JVM signatures, native dispatch symbols and R8 output. Narrowed the rule for com.sun.jna.Native, retained the names used by JNI and the conversion callbacks, and added a discard assertion for Native$AWT. No missing-class warnings were suppressed. The retry used a 3,240 MiB Gradle heap. FOSS release lint and assembly passed. The usage report shows the desktop adapter and window methods removed. The mapping preserved com.sun.jna.Native, the engine and AndroidTrust class names. The Play emulator went offline during the first R8 attempt after installing the app. Its launch test still needed a separate run.

The second `HULY_GRADLE_WORKERS=1 scripts/release-check.sh check` passed in 9 min 41 s using Gradle 8.14.3. R8 full mode, resource shrinking, release lint and assembly completed for FOSS and Play. Both APKs passed ZIP integrity, application ID, launcher, SDK 26/36, release flags, 16 KiB ZIP alignment, nonempty mapping and byte-level comparison of the three Rust libraries. The Gradle problems report lists three deprecated null attribute lookups in Android release lint model generation for designsystem and engine-bridge. Review those tasks before adopting Gradle 9.

| Unsigned release | Bytes | SHA-256 |
| --- | ---: | --- |
| FOSS | 59,242,204 | 462240f6e7e8280bc4bd0633234eb64a6a1b94915c231994eb74f97b13da7fee |
| Play | 59,242,204 | 771534a2f5e80f59b7f0bd1f085201303e0435d443e84f6e2aa279646934600b |

Ran `python3 scripts/verify-release-payload.py`. Both variants passed R8 name and discard checks and native ELF segment alignment for all nine packaged libraries. Each contained one DEX file. The packaged ART profile and metadata were 7,427 and 921 bytes for FOSS, and 7,428 and 921 bytes for Play. Application-specific profile collection, signed release runtime verification and physical-device measurements remain open. These are local, unsigned artifacts. No production signing key was supplied, no APK was included in the private handoff and no GitHub write was made.

### Play launch retry · 20 December 2026

Restarted the API 28 software emulator after the release build exited. The installed Play APK matched the debug SHA-256 above. Cleared only the test app's data on this disposable image, installed its matching instrumented test APK and ran `adb shell am instrument -w io.huly.android.debug.test/androidx.test.runner.AndroidJUnitRunner`. The secure launch and HTTP input recovery test passed on Play. This completes four successful Android test executions, comprising two engine tests and the same launch test once per distribution. The emulator is unsuitable for release frame-time measurements. No production Huly service was accessed.

### Unsigned App Bundles · 20 December 2026

Ran `./gradlew --no-daemon :app:bundleFossRelease :app:bundlePlayRelease` in android, with a temporary Gradle init task to locate the Android plugin's Bundletool runtime. The two R8 tasks reused the verified minified code. The build passed in 49 s. For each bundle, `bundletool validate --bundle=<path>` using Bundletool 1.18.1 and `unzip -tq` passed. Compared each embedded Rust library to the generated library using `cmp`. In each distribution all 12 corresponding files in the APK and AAB matched exactly, covering one DEX, two ART profile files and nine native libraries.

| Unsigned bundle | Bytes | SHA-256 |
| --- | ---: | --- |
| FOSS | 30,088,423 | b29409111c42dd21f78453287cc37672b629b60b0e405c3a026ef8d5567e9f1d |
| Play | 30,088,419 | 313e7245e6dd6813b1aec46640515be7b8fd6c2a834d0b35c85a001c9ab1434b |

### Handoff status

The histories and local build are combined. This checkpoint remains in feature development. The local builds and tests above do not close the remaining specification. In particular, live tenant authorization and replay, full feature coverage including the focus timer, enterprise workflows and LiveKit, the companion gateway, complete resilience and accessibility runs, device-specific profiling, release signing and licensing checks still require evidence. Keep GitHub and release distribution on hold.

### Recovery and time reporting · 21 December 2026

After temporary storage was cleared, restored the combined bundle at 1d1254a. Reconstructed the issue stopwatch, direct messages, person and organization links and their tests from the working session. Earlier local commit IDs after 1d1254a were lost. The restored branch retains both merged histories.

Ran the two-pass generator in `scripts/verify-phase0.sh`, matching 41 golden files. Ran `cargo fmt --all --check`, `cargo clippy --workspace --all-targets --locked -- -D warnings` and `cargo test --workspace --all-features --locked` with Rust 1.91.1. All 52 tests passed with zero ignored. The new group_commit test checks a timed report across encrypted database reopen, retry and acknowledgement. The first Android dependency setup encountered a missing sandbox CA and an incomplete native payload. Configured the workspace trust store and initiated the three NDK builds. Android verification is pending at this checkpoint.

### Phase 5 feature verification · 21 December 2026

Restored the pinned sources for recruiting, HR and Love before implementing the applicant board, candidate PDF viewer, interview review editor, leave requests, department tree and virtual office roster. The merged source at 1d1254a remains an ancestor. The original working session's transient edits to recruiting and HR were reconstructed after storage was reset.

- Ran `scripts/generate.sh` and `REGENERATE_BINDINGS=0 scripts/build-native.sh`. All three libraries and the Kotlin bindings passed SHA-256 validation. Minimum ELF LOAD alignment was 16,384 bytes on arm64-v8a and x86_64 and 4,096 bytes on armeabi-v7a.
- Ran `scripts/verify-imports.sh`. The pinned upstream helpers reproduced 13 recurrence examples, ten HR dates across five zones and 10,000 rank keys. Ran `cargo run --locked -p huly-rpc --example reencode | node protocol-fixtures/generator/verify-wire.mjs`. Node accepted 12 Rust requests and responses.
- Ran `scripts/verify-convergence.sh`. All 21 clients converged after 2,100 edits in 10,000 ms at a 100 ms cadence. Five connections dropped and all five recovered. Four untouched subtrees were preserved.
- A foreground-service shutdown test exposed a race between awaiting timer state and writing a checkpoint. The service now observes pause immediately and does checkpoint I/O separately. The test pumps the main looper until the service has left the foreground and stopped, with a bounded timeout. Ran `./gradlew :core:work:testDebugUnitTest :feature:calendar-time:testDebugUnitTest :feature:command:testDebugUnitTest :feature:chunter:testDebugUnitTest :feature:tracker:testDebugUnitTest --continue`. The test run passed in 6 min 41 s.
- The first full `scripts/verify-collaboration.sh` invocation assembled both debug APKs. Its engine test compile then failed because MemberSessionTest arrived after the engine source set had compiled. Reran with the access checks and tests together. Formatting and static analysis were run without excluding any new source.
- The first targeted rerun found overlapping controls when RoomDirectory was mounted outside its parent. Added a column to contain the search field, floor filters and room list. Kept the filtering assertions and added explicit selected-state assertions. Ran `./gradlew --offline :core:engine-bridge:testDebugUnitTest :feature:crm-hr:testDebugUnitTest :feature:love:testDebugUnitTest :core:work:testDebugUnitTest --rerun --continue`. All four modules passed in 71 s, including the forced timer service rerun. Verification of the full debug, instrumentation and unsigned release packages is pending at this checkpoint. No publication is authorized.

### Combined regression run · 21 December 2026

The application and library sources at 6d463ea passed `scripts/verify-collaboration.sh`. The two Android manifest variants passed with and without an opt-in link host. The script checked the private timer service, Quick Capture, three widget providers and single and multiple share targets. Ten selected Rust tests passed. Gradle ran the Android build, host tests, detekt and ktlint in 4 min 54 s. The XML reports recorded **175 passing tests across 44 suites**, with zero errors, failures or skips. The Compose reports covered 53 stable classes and 159 composables, with zero unstable entries in the checked reports. All 17 browser destinations matched the model index.

| Debug APK | Bytes | SHA-256 |
| --- | ---: | --- |
| FOSS | 75,186,863 | 395705d3743cbe7040a3d790234d3ee28f93cec276b45255b748b647686d8d90 |
| Play | 75,186,863 | dbc9ea3d38f1066ee581e3eea5f94201d43a927069746df0485f3bb4ca3394f2 |

The host Kotlin compiler initially could not resolve its standard library from a symlinked install. Installed the same Kotlin 2.2.21 compiler and libraries into a single local directory. With JNA 5.17.0 and JDK 21, `scripts/verify-kotlin.sh` passed JNI/JNA dispatch, SQLCipher persistence, observer, duplicate suppression, outbox, editor, search and rank checks.

Ran `python3 scripts/test-release-payload.py`. All five comparison tests passed. The test fixtures cover matching bytes with different compression, a modified library, a missing ART profile, an extra DEX and duplicate APK entries.

### Android runtime verification · 21 December 2026

Ran `./gradlew --no-daemon :core:engine-bridge:assembleDebugAndroidTest :app:assembleFossDebugAndroidTest :app:assemblePlayDebugAndroidTest --continue`. The new Android test tried to use Kotlin's AutoCloseable extension with PdfDocument. Replaced it with a try/finally and explicit close. Repeating the three tasks with `--offline` built all three test APKs in 38 s. Repeated ktlint 1.7.1 and detekt 1.23.8 on every Kotlin source after the fix. Both passed.

No physical device or hardware acceleration was available. The default emulator partition exceeded free space. Used a sparse 1,536 MiB ext4 userdata image, enabled TCG explicitly and launched AOSP API 28 x86_64 with SwiftShader. The emulator reported a 188,272 ms system boot. That is emulator startup time, separate from all app performance targets.

Ran `adb install -r -t --no-streaming` on the engine test package and `adb shell am instrument -w io.huly.android.core.enginebridge.test/androidx.test.runner.AndroidJUnitRunner`. All four tests passed in 31.895 s of instrumentation time. DeviceEngineTest exercised Android Keystore, encrypted storage, text search, ranks and the editor. DeviceWorkflowTest reopened SQLCipher twice, retried a frozen report before and after acknowledgement, and observed one stored report and an empty outbox. The PDF test opened a local one-page document with Android PdfRenderer, verified the page width and verified deletion on close. It did not exercise a real applicant or server download.

Using the matching debug APK hashes above, installed each app and its test APK using `adb install -r -t --no-streaming`. Cleared only io.huly.android.debug on the disposable emulator between runs. Ran `adb shell am instrument -w io.huly.android.debug.test/androidx.test.runner.AndroidJUnitRunner`. FirstLaunchTest passed once on FOSS in 53.912 s and once on Play in 65.276 s. Both checked the secure window flag, rejection of an HTTP server address and recovery after clearing the field. Six instrumentation tests passed in total. The times are full test durations on software emulation. No production server, hardware performance or ARM runtime result is implied.

Ran `scripts/verify-imports.sh` again with the new Love fixture. It matched the HR, recurrence, virtual office and ranking references. The Love generator uses the pinned TypeScript, with an in-memory transport and synthetic decoded claims. No server request or real token is in the fixture. Added OfficeReferenceTest for the nine room-mode and access combinations, and for the ordinary and bot identity case. Reran `./gradlew --offline --no-daemon :app:assembleFossDebug :app:assemblePlayDebug :core:testDebugUnitTest detekt ktlintCheck` followed by `python3 scripts/android-report.py`, `python3 scripts/verify-links.py` and the updated suite checks from `scripts/verify-collaboration.sh`. All passed in the final local run, with **177 passing tests across 45 suites** and zero errors, failures, skipped cases or unstable Compose entries. Both debug APK hashes were unchanged. The Gradle task took 2 min 42 s.

### SQLCipher regression · 21 December 2026

Ran `cargo build --locked --release -p huly-storage --example collaboration_scale`, then `stress-tests/verify-storage.sh` with Android tests and builds stopped. Inserting 100,000 documents took 23,250 ms. The existing time limits and row assertions were unchanged. Each timed query used a newly opened connection. Measurements cover query execution and result decoding, exclude connection setup and key derivation, and include the effects of the host page cache.

| Host operation, 100 samples each | P50 ms | P95 ms | P99 ms | Maximum ms | P99 limit ms |
| --- | ---: | ---: | ---: | ---: | ---: |
| Issue board | 0.678 | 0.982 | 1.654 | 3.346 | < 15 |
| Conversation | 0.705 | 1.102 | 1.592 | 2.764 | < 15 |
| FTS5 prefix | 1.738 | 2.920 | 6.795 | 8.541 | < 25 |

The three host assertions passed together. Android cold start, frame rendering and memory budgets remain unmeasured on the required hardware.

Ran `./gradlew --no-daemon :app:compileFossReleaseKotlin :app:compilePlayReleaseKotlin`. Both release compilations passed in 4 min 1 s. R8 packaging and bundle validation for this source are pending at this checkpoint.

### Unsigned release packaging · 21 December 2026

Built the app from beb29d3 with JDK 21, Gradle 8.14.3 and one Gradle worker. Ran `HULY_GRADLE_WORKERS=1 scripts/release-check.sh check` and `python3 scripts/verify-release-payload.py`. The R8 builds completed in 9 min 8 s. Gradle reported a null-key attribute lookup deprecation during the Android plugin's generateReleaseLintModel task. The diagnostic remains open for a toolchain update. No warning flags or tests were disabled.

Both builds passed archive integrity, alignment, manifest, runtime name, desktop adapter removal and native payload checks. Each contained nine shared libraries across arm64-v8a, armeabi-v7a and x86_64. The packaged Rust binaries were byte-identical to the generated libraries. The minimum ELF segment alignment was 16,384 bytes on both 64-bit targets and 4,096 bytes on armeabi-v7a. The FOSS ART profile and metadata measured 7,423 and 946 bytes. Play measured 7,424 and 946 bytes. These checks do not establish application-specific profile coverage.

Ran `HULY_GRADLE_WORKERS=1 scripts/verify-bundles.sh`. Bundletool 1.18.1 validated both distributions. The Gradle portion completed in 46 s. Repeated `python3 scripts/test-release-payload.py -v` after separating successful fixture output from real hashes, then reran `python3 scripts/verify-release-payload.py --bundles`. All five regression tests passed and all 12 payloads matched byte for byte in each APK and AAB pair. Each pair contained one DEX, nine shared libraries and two ART profile files.

| Local unsigned artifact | Bytes | SHA-256 |
| --- | ---: | --- |
| FOSS APK | 59,324,952 | 46f40e831e9a938046b5fa75db12be4b6c1090df87c914be1e58fc979320dfca |
| Play APK | 59,324,952 | 65219c6af9dbc443af53f061f8bde60ea3b3a5412f8caa1fe60232fd6747488c |
| FOSS AAB | 30,288,723 | 480f431763c2c887a4ad138f5c85a8f98a2f36c369d44fae2fa5a51260bb2f24 |
| Play AAB | 30,288,724 | c2c2187c8c9d43f330dadc8b7a4687bf256f210b6af9229f0853b1c3e0d3baec |

The release files have no production signature. As expected, `apksigner verify` rejected each unsigned APK and the bundles contained no signer metadata. No release signing key was provided. No APK, AAB or key is in the private ZIP.

### Phase 5 · Love room access and native calling · 21 December 2026

Continued from combined commit `fd9ba5de6a40`. Rechecked the pinned Huly v0.7.426 Front, Love service, LiveKit client, room model, employee identities, presence triggers, conditional middleware and session ID handling. The parity matrix maps those source files to this change. No tenant credentials or production keys were used.

- `scripts/verify-phase0.sh` generated matching passes with 41 goldens, 14 domains, 198 classes, 104 account methods and 14 transactor methods. `scripts/verify-imports.sh` passed the upstream examples, including 10 timezone cases, the Love request fixture, five access decisions and 10,000 rank keys.
- The first compile caught an unresolved transactor session accessor. Exposed the ID already used in the transactor handshake. The first complete Rust suite passed 60 tests. After checking ApplyTxMiddleware, added single and list-shaped acknowledgment coverage, active employee revalidation and a condition on the destination seat. Re-ran `cargo fmt --all --check`, `cargo clippy --workspace --all-targets --locked -- -D warnings` and `cargo test --workspace --all-features --locked`. All 62 tests passed, zero failed and zero ignored.
- Ran `scripts/generate.sh`, `scripts/verify-kotlin.sh` and `REGENERATE_BINDINGS=0 scripts/build-native.sh`. The host JNI/JNA and SQLCipher checks passed. One early Gradle invocation encountered a binding checksum mismatch while the replacement native libraries were compiling. Regenerating all artifacts together restored the checksum gate. Verified the updated libraries and Kotlin bindings again with `sha256sum -c SHA256SUMS` in target/android.
- Android integration caught a nullable renderer target, six detekt findings and a release optimization block initially placed outside the release build type. Corrected these and serialized Gradle runs after a cache lock timeout. `./gradlew --no-daemon :feature:love:testDebugUnitTest :app:compileFossDebugKotlin :app:processPlayDebugMainManifest --continue` passed the initial 14 virtual-office tests. Added three Telecom routing cases and a separate Android runtime test after this run.
- The Compose report identified private mutable SDK handles in the media controller and the service. Moved media mutations behind a serialized call-scoped dispatcher, bound work to the service lifecycle and kept observable presentation state separate. The next run passed 188 tests, detekt and ktlint but the Compose gate still rejected the service superclass. A state delegate alone left the Android lifecycle type in the report. Separated the platform callbacks in `CallService.java` from `CallRuntime.kt` following the existing activity boundary. The stability check still reads every entry in the original reports.
- The LiveKit 2.32.0 AAR includes a broad JNA keep rule which conflicts with the project's desktop AWT removal requirement. Scoped the Android-specific replacement to this dependency in the release variant. Preserved serialization, callback, protobuf, SDP and JNI retention. Extended the payload gates to require the OfficeCall and WebRTC factory names plus the two media libraries for every supported ABI.

### Call integration reruns · 21 December 2026

- `cargo test --workspace --locked` passed the same 62 tests under the default features. `cargo run --locked -p huly-rpc --example reencode | node protocol-fixtures/generator/verify-wire.mjs` decoded all 12 frames. The two Rust feature configurations cover overlapping tests and are counted separately.
- Built the engine and both app test packages with `./gradlew --no-daemon :core:engine-bridge:assembleDebugAndroidTest :app:assembleFossDebug :app:assemblePlayDebug :app:assembleFossDebugAndroidTest :app:assemblePlayDebugAndroidTest :feature:love:testDebugUnitTest --continue` after the service split. All 17 Love tests passed, including three Telecom route and rejection cases and eight call policy tests.
- `python3 scripts/android-report.py` reported 188 tests with zero skips, errors or failures, 58 stable classes, 171 composables, zero unstable entries, and 17 indexed destinations. Both debug APKs passed signature checks and alignment. All 15 shared libraries cover the three target ABIs. A separate ELF scan found minimum 16,384-byte LOAD alignment on the two 64-bit targets. `python3 scripts/test-release-payload.py` passed all five package comparison tests.

| Debug APK | Bytes | SHA-256 |
|---|---:|---|
| FOSS | 118934874 | `652a5c8541dd8c6037bbf8f27cdcd8b3d0e1b2ec974e7395c914c5faa2c74483` |
| Play | 118934874 | `e34597a71154b138fa2b3825efa9a17cd0b10ea06167221b477bb368a10facee` |

### Full regression and Android media runtime · 21 December 2026

`scripts/verify-collaboration.sh` passed after the platform boundary change. It exercised rank properties, group commits, paged storage windows, the Rust bridge and all Android module suites. Both link configurations passed on FOSS and Play, including the call and projection service declarations, Telecom permission, PiP, widgets, share filters, timer and quick settings. The 188 Android tests, detekt, ktlint and Compose report passed with unchanged thresholds. Both APK hashes matched the table above.

Installed the engine and both application variants with their corresponding test packages on a fresh AOSP Android 9 API 28 x86_64 emulator. Used software CPU emulation and SwiftShader. The image took 211,297 ms to boot. This is emulator boot time. No app launch or frame latency measurements were taken. Used `adb install -r -t --no-streaming` and reset the app's data only on this disposable emulator between app tests.

| Instrumentation | Command | Outcome | Suite duration |
|---|---|---|---:|
| Engine | `adb shell am instrument -w io.huly.android.core.enginebridge.test/androidx.test.runner.AndroidJUnitRunner` | 4/4 | 39.597 s |
| FOSS | `adb shell am instrument -w io.huly.android.debug.test/androidx.test.runner.AndroidJUnitRunner` | 2/2 | 110.188 s |
| Play | `adb shell am instrument -w io.huly.android.debug.test/androidx.test.runner.AndroidJUnitRunner` | 2/2 | 90.320 s |

The engine ran native storage, search, rank, key isolation, time report retry and PDF cleanup workflows. Each app exercised protected launch, cleartext rejection and recovery plus `MediaRuntimeTest.initializeRenderAndReleaseWithNoImplicitCapture`. This loaded the WebRTC runtime, created a disconnected room, verified no published tracks, initialized and released a video renderer and released the room. The emulator had no camera or audio input. These runs provide no evidence of two-party streaming, hardware audio focus, Bluetooth or projection quality.

### Media packaging · 21 December 2026

Ran `HULY_GRADLE_WORKERS=1 scripts/release-check.sh check` locally with a 3,900 MiB Gradle heap. R8 initially rejected four desktop AWT references. Inspection of JNA 5.17.0 with `javap` showed that Native implements com.sun.jna.Version. The inherited wildcard on JNA subclasses also matched that interface. Scoped retention to the actual LiveKit UniFFI packages and JNA callback implementations. Added a runtime name check for the LiveKit Rust call status binding. No missing-class warnings were suppressed and the discard assertion stayed enabled.

The rerun of `HULY_GRADLE_WORKERS=1 scripts/release-check.sh check` passed both release variants, including R8 and release lint. `python3 scripts/verify-release-payload.py` also passed. Together these checks confirmed the runtime names, the removed desktop adapter, all three Huly binary comparisons, three ABIs and 15 native libraries per APK. Both 64-bit ABIs had at least 16,384-byte ELF LOAD alignment. The 32-bit minimum was 4,096 bytes. ART profiles and metadata measured 7,619 and 1,001 bytes respectively. These packaging checks do not establish app-specific profile coverage or frame times.

`HULY_GRADLE_WORKERS=1 scripts/verify-bundles.sh` passed five payload comparison tests, built and validated both AABs with Bundletool, and compared every DEX file, native library and ART profile against the corresponding APK. Reran `apksigner verify --print-certs` on the local unsigned APKs and confirmed the expected signature rejection. Neither AAB had a signing entry. No production key was used.

| Unsigned local artifact | Bytes | SHA-256 |
|---|---:|---|
| app-foss-release-unsigned.apk | 100844258 | `3bde5eb9fa746fd8e72a987308c7a8dc56d7027c7502ba0a50bb8450cab3bd7a` |
| app-foss-release.aab | 53719273 | `4aaf007a81a73e344aa6ef258a7090f4d3a7e1c278f0e337c1bf8db2d5b39e85` |
| app-play-release-unsigned.apk | 100844258 | `a7071ba0fe733d2f316bdf1ac1ad6ccea7021f829fc7482d85273292b5238655` |
| app-play-release.aab | 53719268 | `8849c0f048ed6a677f30cc884fab1a8d0b19cacc78d865cf8d83287b7985d85f` |

All four files remain outside the source archive. No remote branch or pull request was created. The source and packages remain unpublished.

### Phase 5 · Shared meeting requests · 22 December 2026

Restored the combined archive at `f6696b386553`. The bundled Git history passed `git fsck --full` and the export matched the restored branch. The original two development branches remain ancestors. The reconstructed toolchain used Rust 1.91.1, Android NDK r29, JDK 21, Gradle 8.14.3 and SDK 36.

- Ran `scripts/verify-phase0.sh` against the pinned sources. Both passes produced 41 goldens for 14 domains, 198 classes, 104 account methods and 14 transactor methods. Extended the reference generator with the web client's actual knock and invitation operations. It records the caller and recipient messages, lifetimes and request deletion without connecting to a tenant. An initial import run reached the rank pipe before Cargo was installed. The rerun matched 10,000 keys.
- The first incremental cross-build encountered an ambiguous decoder and a previously compiled Pulse library during edits. Renamed the decoder, regenerated bindings with `scripts/generate.sh` and rebuilt using `REGENERATE_BINDINGS=0 scripts/build-native.sh`. All three shared objects and the generated Kotlin file passed the checksum check. Both 64-bit variants have 16 KiB load alignment. The 32-bit ARM variant has 4 KiB alignment.
- `cargo fmt --all --check`, `cargo clippy --workspace --all-targets --all-features --locked -- -D warnings`, `cargo test --workspace --locked` and `cargo test --workspace --all-features --locked` passed. Each test configuration passed 69 tests with zero ignored. The two configurations overlap.
- `session::office_tests::two_clients_knock_cancel_invite_and_revoke_over_tls` also passed 20 consecutive focused runs. Two native clients made real TLS WebSocket connections to local test peers with simulated Huly rows and Pulse operations. Covered request cancellation, re-knocking, stale prompt rejection, approval with an unconsumed admission, invitation acceptance, revocation before acceptance and cleanup. The server never issues a media grant. Separate tests cover one-use admission, stale sessions and participant conditions on the entry transaction. The upstream join response has neither a nonce nor the identity of the approver. The client cannot independently authenticate that individual.
- Initial dependency preparation lacked the local Rust platform verifier artifact until the native build installed it. The first focused detekt run flagged the workspace function length. Extracted the keyboard shortcut and reran detekt and ktlint successfully.
- `scripts/verify-kotlin.sh` passed the JNI/JNA, SQLCipher, observer, duplicate, outbox, editor, search and rank checks. `scripts/verify-imports.sh` matched the extended reference. `cargo run --locked -p huly-rpc --example reencode | node protocol-fixtures/generator/verify-wire.mjs` decoded all 12 Rust frames.
- `:feature:love:testDebugUnitTest` passed all 22 tests. The five new Android tests cover employee filtering, room access, offline knock visibility, prompt changes and cancellation.
- Ran the FOSS Kotlin application compile followed by the engine test APK, both debug APKs and both application test APKs. Rechecked each debug package with `apksigner verify`, `zipalign -c -P 16 4` and byte comparison against each Rust library. Each contained 15 shared objects across three ABIs.
- Added CSV checks to `scripts/android-report.py` so a restartable composable that is no longer skippable fails verification. The metric count must also match the compiler's text report. The core and feature reports contain 164 skippable restartable functions and 12 non-restartable value-returning helpers. The app check separately inspects class and parameter stability. Internal state fields of app owners such as AccountModel still appear as unstable fields.

| Debug package | Bytes | SHA-256 |
|---|---:|---|
| FOSS | 119573850 | `d4157040917c44d762b24324e57389855843e6a4bbbe09275909b2fcf9f271e0` |
| Play | 119573850 | `703a35eb54465863a95a2891e4cfb55609e52d126625e28396e54759d4d8e8e8` |

The first emulator launches encountered insufficient space for the default user data allocation and a missing hardware accelerator. Created a sparse user data image and ran the AOSP API 28 x86_64 system with software CPU and SwiftShader graphics. The emulator booted in 218,972 ms. No launch or frame-time measurement is inferred from this number.

Ran `scripts/verify-collaboration.sh` with both debug variants. The link, service, share intent, timer and widget manifest checks passed with and without the test link host. The 48 Android host suites passed 193 tests with no skips, failures or errors. The report found 61 stable classes, 176 composables and zero unstable entries in the checked core and feature modules. Detekt, ktlint, signature checks and package checks passed.

| API 28 instrumentation | Passed | Suite time |
|---|---:|---:|
| Engine | 4 of 4 | 39.242 s |
| FOSS debug | 2 of 2 | 123.158 s |
| Play debug | 2 of 2 | 85.196 s |

Built the packages with `:core:engine-bridge:assembleDebugAndroidTest`, `:app:assembleFossDebug`, `:app:assemblePlayDebug`, `:app:assembleFossDebugAndroidTest` and `:app:assemblePlayDebugAndroidTest`. The engine test APK installed and passed. The first streaming install of the FOSS app stalled. Stopped the stalled session, restarted the emulator and used `adb push -Z` to copy each app and its matching test payload to `/data/local/tmp`. Checked each on-device SHA-256 against the local file, ran `adb shell pm install -r -t` and cleared only the disposable test app's state between variants. Invoked the AndroidX runner with `adb shell am instrument -w` on `io.huly.android.core.enginebridge.test` and `io.huly.android.debug.test`. Both variants passed FirstLaunchTest and MediaRuntimeTest. These tests exercised protected startup, cleartext rejection, WebRTC initialization, video rendering setup and cleanup without publishing a track. The new admission UI tests ran in Robolectric. The real-device and live-room requirements remain open.

### Unsigned package checks · 22 December 2026

Extended the R8 mapping check to require OfficeLobby and OfficeAdmission alongside OfficeCall. The first single-worker release attempt assembled FOSS. The daemon exited during Play optimization while the emulator was running. Retried `HULY_GRADLE_WORKERS=1 scripts/release-check.sh check` with a 3,900 MiB heap, two active processors and serial garbage collection.

The retry passed for FOSS and Play. Ran `python3 scripts/verify-release-payload.py` and `scripts/verify-bundles.sh`. All five verifier tests passed. The release APK checks covered the R8 mapping, 15 libraries, ELF load segments and packaged ART profiles. Each bundle matched all 18 checked APK payloads. These packages are unsigned and excluded from the private source archive.

| Local file | Bytes | SHA-256 |
|---|---:|---|
| app-foss-release-unsigned.apk | 101450514 | `56eae3a544753125331d3cdd7bdf49e4ec03a4cdcab89417ac954d1d53b1aab6` |
| app-foss-release.aab | 53967950 | `fdc128e94f794fd75a3b4f155228b3d2a215913d3f48f03b2876f3c43b7ec75c` |
| app-play-release-unsigned.apk | 101450514 | `52ff73fcb9d5d3dd71dab1033c54dbb9faf687e0b1805c14dd2943fda532b1bb` |
| app-play-release.aab | 53967952 | `01bf9ba04240826bc8cd795f0ead47156050d3de890f0323dcacd41df1aa087b` |

### Release hold on 22 December 2026

This checkout remains in Phase 5. The following requirements still lack evidence or implementation.

- Verify deployed self-hosted authentication, multiple workspaces, live access revocation, replay and conflicting changes. Complete remaining communication, content, enterprise and Android integration requirements against ORIGINAL-SPECIFICATION.md.
- Exercise the new LiveKit integration on an authorized tenant with two devices. Verify real sound, camera flips, Bluetooth, competing calls, foreground restrictions, projection, PiP, subscription changes, reconnection and revocation. Verify shared-room knocks, invitations, simultaneous responses and expiry with actual clients. Complete the remaining protected-room cases. Offline SDK checks cannot establish live media behavior.
- Complete the companion gateway and verify its encryption, origin allowlist, Docker image and self-host overlay.
- Run the 2,500-operation network-fault workload, device stress, six-configuration visual checks, accessibility and leak checks. Collect app-specific profiles and measure launch and frame times on the required hardware. The 100,000-document host and 21-client editor runs are separate measurements.
- Finish CI, SBOM and license checks, sign with an authorized production key, verify the certificate and run signed builds on devices. Until every original gate passes, keep all code and APK publication on hold. The local branch has no configured GitHub remote.

### Phase 5 · Offline delivery and conflict review · 26 December 2026

Restored `1025c9c80914` from the private combined archive. Ran `git fsck --full`, confirmed ancestry for `c914573` and `d6fbec0`, compared the exported tree to the Git checkout, and compared the original specification to the separately saved prompt. Both specification copies have SHA-256 `4dec86213ad9be6a8382eeed1ceed2c9c821226b7c6df277acab02232bb00b0c`.

The clean workspace had no Rust toolchain, Android SDK, NDK or Gradle cache. The first native command stopped at missing Cargo, and Gradle's initial network connection failed. Restored Rust 1.91.1, cargo-ndk 4.1.2, NDK r29, SDK 36, JDK 21, Kotlin 2.2.21, JNA 5.17.0 and the checksum-pinned Gradle 8.14.3 distribution. Used session-local proxy and trust settings. No machine paths or credentials are part of the app.

- `scripts/verify-phase0.sh` verified the two pinned sources. Both fixture passes matched 41 goldens, 14 domains, 198 classes, 104 account methods, 14 transactor methods, 500 transactions, 100 queries, 50 conditions, 12 frames and 21 HTTP samples. Reviewed the pinned client's retry check, the conditional middleware and the Hulylake upload code before changing the delivery path.
- `scripts/generate.sh` and `scripts/verify-kotlin.sh` passed the JNI/JNA check, including SQLCipher reopen, duplicate detection, observer, queue state, editor, search and rank. The five `group_commit` tests passed. The new cases cover a repeated conflicting page, stale snapshots, a group with one bad replacement and a later edit on the same object.
- A stale Gradle proxy port and a concurrent cache lock interrupted the initial dependency setup. Reconfigured for the active session and fetched the debug and host test artifacts sequentially. Detekt first reported a class with too many functions, then a 61-line workspace composable. Moved the decision action to Collaboration and reused the same client in the workspace. Fixed the Kotlin call-chain formatting reported by ktlint. The standalone Detekt run over the Android sources and targeted ktlint check passed without configuration changes.

#### 2,500-operation network fault run

Ran `stress-tests/verify-offline.sh` on Linux with Python 3.12.16, websockets 16.0 and a temporary loopback CA. The test uses public native Engine, Server and Session calls. It terminates the staging process and opens the same SQLCipher file in the replay process. The server is an independent test peer implementing the exercised subset of the pinned contract.

| Measurement | Observed |
|---|---|
| Offline phase with discovery disabled | 30.121 s |
| Staged workload | 500 issue creates, 500 increments, 500 board moves, 500 comments and 500 file plans |
| Loss on the ordered UDP relay | 5,196 discarded datagrams in 17,319 attempts, approximately 30.00% |
| Other injected faults | Two 2,000 ms stalls, four partial WebSocket replies after commit and two interrupted PUTs |
| Replay including uploads, additional checks and final snapshot | 155.263 s |
| Delivery | 2,500 distinct top-level transactions, 3,000 child or standalone transaction IDs, zero duplicate transaction submissions, zero lost operations |
| Final comparison | All 2,000 document bodies matched and all 500 file keys had the expected bytes. Two PUT retries used the same keys. |
| Peak native driver RSS | 30,172 KiB, below the 220 MiB host guard |

The first lost reply followed a non-idempotent increment. The client then merged a server page, reopened the database and recovered without a second increment. Two sessions drained the same file concurrently. Additional checks denied a mismatched account and stale discard request, preserved an unconfirmed conflict and reconciled a confirmed edit during review. The counters cover loopback transport and host SQLCipher only. Actual WorkManager execution, radio handoff, live transaction permissions, multiple devices, mobile PSS and frame latency need separate measurements.

#### Native and protocol verification

- `cargo fmt --all --check` and `cargo clippy --workspace --locked --all-targets -- -D warnings` passed. Both `cargo test --workspace --locked` and `cargo test --workspace --all-features --locked` passed 71 tests each with zero failed, ignored or filtered tests. This includes the 10,000-case storage reducer test.
- `cargo run --locked -p huly-rpc --example reencode | node protocol-fixtures/generator/verify-wire.mjs` decoded all 12 Rust frames. `scripts/verify-imports.sh` matched calendar, HR and Love fixtures plus 10,000 ranks. `scripts/verify-convergence.sh` produced 21 identical trees after 2,100 edits at 100 ms cadence in 10,000 ms. All five disconnects recovered and four untouched subtrees were preserved.
- `REGENERATE_BINDINGS=0 scripts/build-native.sh` used a separate Cargo target directory for the cross-build and the bindings produced by `scripts/generate.sh`. The JNI and UniFFI symbol checks, ELF alignment and SHA-256 comparisons passed. Each architecture was compiled in release mode for API 26.
- `./gradlew --no-daemon --max-workers=2 :core:designsystem:compileDebugKotlin :core:security:compileDebugKotlin :core:navigation:compileDebugKotlin :core:media:compileDebugKotlin detekt ktlintCheck --continue` passed all 28 tasks after the lint fixes.

| Native payload | Minimum ELF LOAD alignment | SHA-256 |
|---|---:|---|
| arm64-v8a | 16,384 | `fc6fab4b1d639508d136464c7886afd833621c3382bdb9ffe95a17f4787c8e23` |
| armeabi-v7a | 4,096 | `7ab11a5a0636e72a5ab5d111ad5b98f3ec7e12b5047d3e381444e014908ab8a8` |
| x86_64 | 16,384 | `b4827b726b8d703a63677b809751146acc4a26340ede92718d7bcd7104b0e13d` |
| Kotlin binding | n/a | `1e32f6517f41830f0738c71ba2739edc63fc5bef321b7cf283ca49abd585f2a1` |

#### Android verification and release hold

The first `scripts/verify-collaboration.sh` run assembled FOSS and Play and passed all 198 Android host tests, but the subsequent Compose audit rejected an unstable suspend callback in ConflictReview. Moved the asynchronous action to the workspace and passed an ordinary event callback and a busy flag to the screen. The Compose checks and limits are unchanged.

Reran `scripts/verify-collaboration.sh` from the repository root. The opt-in App Links build and the default-scheme checks passed for both variants. The Gradle debug build, Detekt and ktlint passed. The report checked all 198 tests across 50 suites with no failures, errors or skips. This includes three SyncConflictTest cases and two ConflictReviewTest cases. The stability report counted 61 stable classes, 177 composables, 165 skippable restartable functions and zero unstable entries in the checked reports. All 17 browser destinations matched indexed types.

Both debug APKs passed debug signature verification, 16 KiB ZIP alignment, launch activity, SDK, font, archive integrity and native payload checks. The packaged Rust libraries matched the three cross-built copies.

| Local debug file | Bytes | SHA-256 |
|---|---:|---|
| app-foss-debug.apk | 119,818,750 | `c04fcf67ba09fe75b3424e1e9cf7ef48031256e2da8a505dbe5f428e0a86c8b6` |
| app-play-debug.apk | 119,818,744 | `3ae82debfacdeb8b589bf4563d5c550da2de9e36566e0c96513836de22f21b67` |

`python3 -B scripts/test-release-payload.py` passed five comparison tests. The release APK and AAB results from 22 December apply only to that earlier revision. This checkpoint verifies debug builds. It does not contain or publish packages. `adb devices -l` listed no connected devices.

**Release remains on hold in Phase 5.** The local 2,500-operation test now has evidence. Verify the same flows with a live tenant, WorkManager, physical devices and two independent app processes. Complete the remaining communication, document, enterprise and media requirements, gateway integration, device and accessibility testing, hardware performance, release packaging, CI, license review and authorized signing. Keep the branch and binaries private until all original gates pass.

## 2026-12-26 · Tracker recovery and verification

The temporary checkout disappeared before the earlier Tracker edits could be archived. Restored the private combined ZIP at revision 12 (SHA-256 `222cb1ed97b85410e1a149555f7771a816d823210bb7f54fd8e73d63324e0f36`). The local bundle cloned at `77e82f531ce2` and passed Git integrity checks. Reconstructed the changes on that branch. The earlier working tree is unavailable for byte comparison.

Rebuilt the pinned toolchains. The two Phase 0 comparisons matched all 41 files across 14 domains, 198 decorated classes, 104 account methods and 14 transactor methods. Generated eight cases from the pinned web Tracker editors. Added 17 Android tests, a storage parity case, a Kotlin/UniFFI observer and reopen scenario, and a fourth storage stress workload.

Earlier, before cleanup, the first 100,000-row run missed the filtered P99 target at 33.026 ms. Using the existing covering index for rank plus status reduced that result to 8.383 ms on the next run, where conversation P99 missed at 17.709 ms. A repeat produced board 4.481, filtered 10.719, conversation 6.212 and prefix search 16.730 ms. Those are historical observations. Performance must be checked again on this checkout. The existing 15/15/15/25 ms host limits and the separate device requirements remain in force.

This recovery commit precedes completion of the fresh Rust, bridge, native and Android runs. Keep all release gates open pending evidence. No release artifacts, signing material or publication are included.

### 26 December 2026 · Assignees and issue relationships

Extended the earlier recovery commit with assignee filtering and grouping, initial component and milestone fields during creation, and separate windows for parents, related and blocking issues, children and reverse dependencies. Assignee choices distinguish account UUIDs from Person IDs. The pure Android model tests now include assignment, creation, assignee scope and legacy view decoding. The Compose tests cover direct navigation and choosing and clearing initial references. The collaboration script now requires all 26 additional Tracker cases.

A standalone Kotlin compile caught a missing swipe callback and an unqualified enum reference. The standalone classpath also needed Android's own JSON definitions instead of the test JVM artifact. The pinned fixture exposed one real behavioral mismatch. The web editor ignores a single unchanged reference even when it is absent from the latest options. The client now validates membership and row scope, filters unchanged rows, and requires a known target for every remaining nonempty assignment. A mixed selection with an unknown target is still rejected. Extracted the creation form checks and simplified relation parsing to meet the existing static limits. The direct compiler and both changed-source style checks passed on the corrected sources. The independent JUnit run passed all 12 TrackerViewTest and IssueReferenceTest cases.

The first workspace runs passed 72 Rust tests per configuration, including the 1,200-issue comparison and 10,000 storage mutation sequences. After the relationship changes all five storage window integration tests passed, including the 320-issue cross-project comparison. Added a separate check for the ID-list query plan. The rebuilt host bridge passed scripts/verify-kotlin.sh, including the encrypted preset, observer, group rollback and group acceptance checks. scripts/verify-imports.sh matched the pinned output and 10,000 rank keys. Node decoded all 12 re-encoded frames. scripts/verify-convergence.sh produced 21 identical trees after 2,100 edits and five recoveries. Five release-payload checker tests passed. adb listed no attached devices.

The final Rust reruns, offline replay, storage timing, multi-ABI build and full Android checks are tracked separately. No public action or production signing has been performed.

### 26 December 2026 · Final local checks for the Tracker update

From the combined branch at `afa755d87a38` with the relationship query plan included, ran the following checks. The host compiler used Rust 1.91.1 and the pinned Cargo lockfile. The Kotlin bridge used JDK 21 and Kotlin 2.2.21.

| Check | Observed outcome |
|---|---|
| cargo fmt --all --check and cargo clippy --workspace --locked --all-targets -- -D warnings | Passed |
| cargo test --workspace --locked | 74 passed, 0 failed, 0 ignored |
| cargo test --workspace --locked --all-features | 74 passed, 0 failed, 0 ignored |
| scripts/generate.sh and scripts/verify-kotlin.sh | Rebuilt both bindings and passed the native host checks |
| stress-tests/verify-offline.sh | 2,500 operations, 2,000 documents and 500 files with no duplicates or lost changes |

The local replay staged edits in 30.101 seconds and replayed in 100.665 seconds. The lossy relay dropped 5,199 of 17,330 packets, introduced two 2-second spikes and broke four replies. The run included two upload retries. Peak driver memory was 30,480 KiB. The local TLS peer and Rust driver do not measure Android WorkManager scheduling, Android memory use, or live Huly tenant behavior.

Ran scripts/build-native.sh with the pinned r29 NDK, then repeated it against the final source after the ARM builds had started on earlier storage code. Both 64-bit targets reported 16,384-byte LOAD alignment and armeabi-v7a reported 4,096. All three libraries exported the required JNI and UniFFI entry points. The second run verified these inputs to Android packaging.

| Native input | SHA-256 |
|---|---|
| arm64-v8a | `e86bd75813b13a632779ae1679f2dc31018a36bace9677991d10663a8966d738` |
| armeabi-v7a | `3c875909c670c191f365d4e558512feaf93ef564e9a312924202a598d7cda70c` |
| x86_64 | `c8367632282bc97edf2f6bd75d0c164dce8ed80409c3478d7e2f27f22f61c0f2` |
| Android Kotlin bindings | `1e32f6517f41830f0738c71ba2739edc63fc5bef321b7cf283ca49abd585f2a1` |

Ran scripts/verify-collaboration.sh. Both variants passed the opt-in App Links manifest checks and the default custom scheme checks. The full Gradle debug run completed in 22 minutes 40 seconds with Detekt and ktlint enabled. The XML reports showed 224 tests across 55 suites with zero skipped, failed or errored. Tracker accounted for 34 tests, including 26 new cases.

| Tracker suite | Passed |
|---|---:|
| TrackerTest | 8 |
| TrackerViewTest | 8 |
| TrackerViewScreenTest | 7 |
| TriageTest | 4 |
| IssueReferenceTest | 4 |
| IssueLinksTest | 3 |

The core and feature Compose reports counted 71 stable classes and 197 functions, including 180 skippable restartable functions and 17 non-restartable helpers. No unstable entries were reported in the checked modules. Tracker had 16 stable classes and 33 skippable restartable functions. Both app variants passed the class and composable checks. All 17 browser destinations matched the reference index.

Both local debug APKs passed archive integrity, debug signature verification, 16 KiB ZIP alignment, launch activity, SDK, font and payload checks. Compared all six packaged Rust libraries with the rebuilt binaries. The hashes identify this run only.

| Local debug file | Bytes | SHA-256 |
|---|---:|---|
| app-foss-debug.apk | 119,819,610 | `b44284d53d8da979997afe3085179fdb42e8dbc43ad779b809aa2706797045cb` |
| app-play-debug.apk | 119,819,610 | `eee7f25a67020916722d370ad27a743409b3c9c67b56cfcce1e7a4554f269335` |

#### Storage timing and release hold

Ran stress-tests/verify-storage.sh after the compile and test jobs had finished. Seeding 100,000 mixed documents took 50.940 seconds. Each workload opened a fresh SQLCipher connection before timing each of 100 queries. Connection setup and seeding are outside the measured query times. The filtered workload compared every returned ID with the expected sequence. All four host P99 checks passed at their existing limits.

| Workload | P50 ms | P95 ms | P99 ms | Maximum ms | Host P99 limit ms |
|---|---:|---:|---:|---:|---:|
| Issue board | 1.043 | 2.546 | 3.931 | 5.558 | < 15 |
| Filtered issues | 1.920 | 4.793 | 7.091 | 26.523 | < 15 |
| Conversation | 0.892 | 2.525 | 7.658 | 7.973 | < 15 |
| FTS5 prefix | 2.133 | 5.686 | 17.968 | 26.304 | < 25 |

The original sub-5 ms full-text search objective remains open. The median met it on this host, but P95 and P99 did not. The earlier timing misses and the maximum latencies above warrant repeated controlled profiling. These timings cannot establish rendering, startup or storage performance on Android hardware.

**Release remains on hold.** Work on Phase 4 Tracker coverage continued during Phase 5. No phase is declared complete by this update. Test the new views against a live self-hosted tenant, including project access changes, large directories, stale references, offline group rejection and cross-project links. Tenant-aware assignee writes, custom view synchronization, template and sprint workflows, full relation editing and activity history remain open. Complete the remaining domain, gateway, device, accessibility, performance, CI, license and signing requirements in the original specification. This version has debug build evidence only. The previous unsigned release builds belong to earlier code. No GitHub publication, production signature, public APK or store upload occurred.

## 27 December 2026 · Private recovery of the mobile gateway

A workspace reset removed two unpublished local commits before the previous build completed. Verified the restored revision 15 archive against SHA-256 dea7bd86b8cfc3ccad97490f307e1326bd27d0f1fe8971d93ea4556b45a17d6c and recovered the branch at d4a196a. Reconstructed the gateway, native key lifecycle and session bridge from the working record. Prior test results for the lost commits do not certify the restored source. Reverification and Android integration are in progress. No release is authorized.

## 27 December 2026 · Restored gateway and Android integration

Rebuilt from the private revision 15 base with native and gateway source preserved in 010d3ee. The Android code adds opt-in checks, per-distribution delivery, lock-aware display, owner-checked links and inline replies. No gateway is assumed for ordinary workspace access.

| Verification | Result in this checkout |
| --- | --- |
| scripts/verify-phase0.sh | Two identical runs with 41 goldens, 14 domains, 198 classes, 104 account methods, 14 Transactor methods, 89 sources, 500 transactions, 100 queries, 50 conditionals, 12 frames and 21 HTTP cases |
| Core Rust 1.91.1 | Formatting, all-target Clippy with warnings denied, 77 default and 77 all-feature tests passed with zero ignored. Node decoded 12 Rust requests and responses |
| Native bridge | Host Kotlin/JNA and SQLCipher integration passed. NDK r29 generated arm64-v8a, armeabi-v7a and x86_64. Native symbols and all four checksums passed. ELF LOAD alignments were 16384, 4096 and 16384 bytes respectively |
| Editor convergence | 21 peers, 2100 edits over 10 seconds, five drops and five recoveries. All 21 trees identical, four untouched subtrees preserved |
| Gateway | Formatting and all-feature, all-target Clippy passed with warnings denied. Eight default tests passed. With redpanda-test enabled, nine passed and zero were ignored. The wrong-key SQLCipher test intentionally logged a decryption failure |
| Local endpoints | Real Redpanda 24.3.6 and mock Kafka each exercised both HTTP relay contracts with local receivers. TLS WebSocket reply tests verified destination, author, refusal of read-only and foreign records and failed acknowledgements. Origin checks rejected external and alternate internal hosts with 403, never followed a redirect and returned WebP, AVIF and BlurHash for the pinned origin |
| scripts/check-gateway.py | Real broker, optimized gateway executable, local UnifiedPush receiver, generated Kotlin host bindings and reopened SQLCipher database passed. Decryption recovered the expected title, body, id and front-relative link. DELETE succeeded |
| Deployment | Docker Compose 5.8.1 merged the overlay with the pinned self-host reference and passed scripts/check-overlay.sh. A locked release build also passed from only the Rust inputs selected by the Dockerfile on this host. Docker build stopped at permission denied on /var/run/docker.sock. Image build and startup remain unverified |
| Android preliminary | Both notification dependency isolation checks and both debug duplicate-class checks passed. A first manifest run started before SHA256SUMS existed. After native completion, verified-link manifests and private notification components passed for both flavors. Full builds and tests were still running at this checkpoint |

The CI workflow is local source and has not run on GitHub. Live tenant access, real provider delivery, device UI and performance, accessibility, remaining feature parity, production signing and full release verification are outstanding. No publication occurred.

## 27 December 2026 · Delivery state, fault recovery and component evidence

- The real-broker and Kotlin integration passed again after adding assertions for persisted identity, key rotation and rejection of an old encrypted frame. The new host notification tests passed with zero skips. InboxAlertTest ran four cases, InboxDisplayTest three and InboxRepliesTest three. The latter checks separate queued replies, nonce consumption, expiry, revocation, disabled delivery and snooze boundaries.
- The offline fault driver replayed 2,500 operations including 2,000 document operations and 500 files. It recorded 17,432 packet attempts, 5,230 drops, two 2,000 ms spikes, four broken replies, two upload retries, eight workspace selections, zero losses and zero duplicates. Staging took 30.014 seconds and replay 26.774 seconds. Driver peak memory was 30,608 KiB.
- Both debug APKs assembled. The actual DEX definition check passed for 36,012 FOSS classes and 34,960 Play classes. Eight package audit regression tests passed, including cross-flavor, missing-service and malformed-table failures. All four debug and release runtime dependency graphs passed provider isolation in the inventory run.
- Generated and independently regenerated CycloneDX 1.6 inventories with 376 FOSS, 403 Play and 258 gateway components. All three matched byte for byte and passed schema validation. The first implementation found duplicate paths to identical Maven artifacts. Exact duplicate records now collapse, with conflicting records rejected. Six missing direct license declarations were located in parent POMs. The remaining Rust verifier AAR matched the locked crate's copy by SHA-256. All three inventories now have declarations for every component. These checks do not establish license compatibility or final image provenance.

### Storage stress under concurrent load

The 100,000-row run started while the Android build and a software-emulated Android device were active. Seeding took 32,529 ms. Each series has 100 samples with a fresh SQLCipher connection per sample. Connection setup is outside timed reads. No thresholds changed.

| Operation | P50 ms | P95 ms | P99 ms | Max ms | Required P99 ms |
| --- | ---: | ---: | ---: | ---: | ---: |
| Issue board | 0.812 | 4.490 | 18.172 | 21.124 | < 15 |
| Filtered issues | 1.545 | 5.605 | 22.044 | 24.144 | < 15 |
| Conversation | 0.658 | 3.186 | 18.837 | 28.266 | < 15 |
| FTS5 prefix | 2.303 | 7.313 | 14.158 | 33.531 | < 25 |

**Failed.** All three cold document query P99 values exceeded their limit. A controlled repeat is required. The stricter sub-5 ms search goal is also open. Retain this failure alongside subsequent measurements. Android release verification, physical-device results, Docker image startup, live interoperability, outstanding application scope and final release review remain open.

## 27 December 2026 · Android stability and distribution verification

The first complete debug build and 236 JVM tests passed, then the application stability report failed on DistributorInbox and PlayInbox. Both classes inherited Android service state. The project already separates activity and call lifecycle entry points from Compose. Moved the provider callbacks into Java platform services with the same names, retained Kotlin inbox logic and reran the original checks. No stability annotations, report exclusions, disabled tests or relaxed thresholds were added.

- `scripts/verify-collaboration.sh` passed. All 236 tests in 58 suites completed with zero skipped, failed or errored. This includes ten new core notification tests, the inbox owner and workspace-link cases, earlier editor and Tracker tests, and the existing Android feature tests. Detekt and ktlint passed. All 17 browser destinations were recognized.
- Compose reports for the UI libraries contained 71 stable classes, 197 composable functions including 180 skippable restartable functions, 17 non-restartable helpers and zero unstable entries. Both application reports passed their additional stability checks.
- Both debug APKs passed signature verification, 16 KiB zip alignment checks, package metadata checks, embedded font checks and byte comparison of all three native libraries. Both verified-link and default custom-scheme manifest checks passed. The provider dependency graph check covered all four variants.
- The imported calendar, HR, office and Tracker references matched the pinned sources. The JavaScript to Rust rank comparison matched 10,000 keys.
- The Android and gateway workflows passed actionlint 1.7.7 locally. The shared action and both workflow files passed YAML parsing and the embedded shell blocks passed bash syntax checks. Neither workflow has been executed on GitHub. They do not sign releases or publish.

| Debug APK | Bytes | DEX definitions | SHA-256 |
| --- | ---: | ---: | --- |
| FOSS | 121638792 | 36012 | 06e6e855e0a18c9d03d55f863263e785f80a85ed629c638233dd0bfdd3324b0c |
| Play | 121180689 | 34960 | 891ebde2e39ff60965ca0118abad8714baa35a0e58a0ea37c97b0a2a8f13dfbb |

Debug products are excluded from the source backup. Android instrumentation execution, hardware benchmarks, the complete visual and accessibility matrix, image startup, live interoperability and the remaining original release requirements are separate gates.

## 27 December 2026 · Release-format package verification

Verified the source at 1b51e74 on Linux with JDK 21, Android SDK 36, Build Tools 35.0.0, NDK r29, Kotlin 2.2.21 and Gradle 8.14.3. No production keys, signing steps or upload commands were used.

- `scripts/verify-inventory.sh` reproduced the three tracked CycloneDX files from the release dependency graphs and Cargo locks with zero declaration gaps. Their local schema validations and binary comparisons passed.
- The debug instrumentation APKs for FOSS, Play, core engine-bridge and feature documents compiled successfully in 1m 11s. Compilation alone gives no device test result.
- `HULY_GRADLE_WORKERS=1 scripts/release-check.sh check` completed 676 Gradle tasks in 18m 9s. Both unsigned R8 full-mode APKs passed ZIP integrity, package identity, launch activity, SDK 26 minimum, target 36, non-debuggable flags, 16 KiB ZIP alignment and native bridge identity checks for three ABIs. Gradle reported packaging libhuly_uniffi.so without further stripping. The packaged bytes match the native build.
- `HULY_GRADLE_WORKERS=1 scripts/verify-bundles.sh` ran eight audit regressions, assembled both bundles and used the Android plugin's Bundletool validator. Its Gradle run took 1m 19s. All 18 FOSS and 21 Play DEX, native and profile payloads matched their APKs byte for byte. Both release mappings retained required runtime names and removed the JNA desktop adapter. All packaged ELF LOAD alignment checks passed.

| Unsigned artifact | Bytes | SHA-256 |
| --- | ---: | --- |
| app-foss-release-unsigned.apk | 102097656 | a9e398a4feb23f1e7272cbfd4bdcdef598b2603c7c45bd249d5031be399a71cf |
| app-play-release-unsigned.apk | 102466657 | 8d19bd94d3bc7eacef43fc89c85a2d405ce202c28b864f5d64d83277f02b6777 |
| app-foss-release.aab | 54445113 | 6bf445bf3be1a89a3e5ff1eb822d9e78a4c9843fa16f214d6172c7edf3e66899 |
| app-play-release.aab | 54879100 | 3db3e6f649cd0d612080f8a1b46327ba5eb1dbbdc994cb2d513df99df1ad7786 |

The release DEX auditor checked 9,414 FOSS class definitions and 9,788 Play class definitions. ART profile and metadata sizes were 7,649 and 994 bytes for FOSS, 7,792 and 1,020 bytes for Play. Profile presence and matching payloads do not prove app-specific training, startup time, jank or memory performance. The packages remain local and are excluded from the source archive. The publication hold remains in effect.

### Controlled storage repeat

After the release checks finished and the emulator had exited, reran `stress-tests/verify-storage.sh` on the same source with the same workload, assertions and thresholds. It seeded 100,000 rows in 28,280 ms and recorded 100 samples per operation. Every workload passed the stress harness.

| Operation | P50 ms | P95 ms | P99 ms | Max ms | Required P99 ms |
| --- | ---: | ---: | ---: | ---: | ---: |
| Issue board | 0.848 | 1.240 | 2.069 | 6.644 | < 15 |
| Filtered issues | 1.526 | 3.372 | 6.048 | 6.145 | < 15 |
| Conversation | 0.746 | 1.524 | 1.995 | 3.037 | < 15 |
| FTS5 prefix | 2.082 | 3.520 | 6.530 | 16.779 | < 25 |

The 5 ms search objective was met at P95 and missed at P99. This isolated run does not resolve the higher latencies seen under concurrent load. The earlier failures are retained above. No device performance conclusions can be drawn from these host measurements.

### Device execution status

ADB found no attached physical device. KVM was unavailable. An Android 15 x86_64 emulator using software CPU emulation hung in the QEMU main loop and crashed before it reported a completed boot. The device test suite did not run on that image.

### Native release inputs, 27 December 2026

Ran `python3 scripts/verify-release-payload.py --bundles` against the unsigned packages recorded above. All 15 FOSS and 18 Play shared libraries were attributed to their inputs. The six LiveKit FFI binaries across both distributions reproduced exactly after applying NDK r29 symbol stripping. The other 27 files were unchanged. The bundle comparison passed again. See the archived reports in verification/native for individual digests.

The release audit suite now passes 12 tests. The four added regressions cover native input digests, stripping, modified or missing binaries, duplicate sources and ZIP entries, and a mismatched dependency cache. Third-party source, codec and license review remain open.

## 27 December 2026 · Android instrumentation and gateway driver

The Android 15 hardware acceleration preflight returned 3. This host has no available KVM device. A separate Android 9 AOSP x86_64 emulator completed a software-only boot in 170,934 ms with two virtual CPUs, 1,536 MiB RAM, SwiftShader and a 360 by 800 display at 160 dpi. The tests used signed debug packages on an empty disposable AVD with system animations disabled. No test used a production account, device, signing key or provider.

- The first probe build attempted module-local lint tasks. This project defines the tasks at the Android root. Inspecting the resulting test APK also showed that the build tools selected only the configured AndroidJUnitRunner. The gateway probe now uses the existing device key test through explicit instrumentation arguments. The original assertions run on each invocation. The test-only class is absent from the app sources.
- Kotlin lint rejected three formatting issues in the new test helper's parameter list. Fixed the signature and ran `./gradlew :core:engine-bridge:assembleDebugAndroidTest ktlintCheck detekt --offline --console=plain --max-workers=1` from android. All 70 tasks succeeded in 47 seconds. No lint settings or limits changed.
- The strict instrumentation result reader passed seven regression tests. A case must start and finish successfully exactly once. Wrong identities or counts, skips, failures, truncation, crashes and invalid gateway events fail verification.
- Shell syntax checks and actionlint 1.7.7 passed locally. The workflows have not run on GitHub. The attempted container broker startup again returned permission denied at /var/run/docker.sock. The standalone local Redpanda 24.3.6 service and release gateway passed the refactored JVM integration test. The container and accelerated CI paths still need execution on a suitable host.

### Android 9 results

All 10 expected AndroidJUnitRunner test executions completed with matching case names, successful results, no skips and an empty captured crash buffer. Test durations below are from the software emulator. They exclude installation and do not establish hardware performance.

| Debug instrumentation suite | Passed | Runner time in seconds | Evidence |
| --- | ---: | ---: | --- |
| Engine bridge | 5 | 20.328 | Offline rank, search, Unicode edit, database reopen, notification keys, Keystore isolation, retry of a time report, PDF attachment and cleanup |
| Documents | 1 | 6.846 | Multi-page PDF generation and platform opening of the last page |
| FOSS app | 2 | 50.879 | Secure launch flag, rejection of an HTTP server address, error recovery and local LiveKit renderer without capture |
| Play app | 2 | 39.713 | Same assertions following uninstall of the FOSS app and test package |

The initial run used the existing five bridge tests. The additional gateway probe was built separately while the other suites ran. Build Tools 35.0.0 apksigner verified both debug apps and the four test packages, including the rebuilt bridge suite. DEX class inspection of those six APKs and the two unsigned release APKs found GatewayProbe definitions only in the bridge test package.

### Redpanda to the Android engine

On the same Android 9 AVD, ran `python3 scripts/check-gateway.py --serial emulator-5554` with Redpanda 24.3.6 bound to loopback, the optimized Linux gateway and the updated Android test APK. All five bridge cases passed again in 16.396 seconds. Two additional invocations of the device key case passed the register and receive stages, each in a separate instrumentation process.

1. Android created the registration inside its encrypted workspace. The host registered the public key with the gateway and verified the returned device ID.
2. The driver produced a synthetic MentionInboxNotification transaction to partition 0 of a fresh topic. The gateway delivered the envelope to the loopback UnifiedPush relay, which returned HTTP 201. The driver verified the size limit, exact outer field set and absence of the account, workspace, Front URL, title and message in plaintext.
3. The driver passed the encrypted frame via ADB. The new Android process used its Keystore-backed vault to reopen SQLCipher and decrypted the frame with the packaged Rust library. The object ID, title, body and workspace inbox link matched. After rotation, the same ciphertext returned the expected credential error.
4. Device revocation succeeded. The driver removed the test package, deleted the topic and stopped the local broker and gateway. The AVD exited cleanly.

| Tested binary | SHA-256 |
| --- | --- |
| engine-bridge-debug-androidTest.apk | 696486c95a9b7f980bccdfede082bce13e38c03ed13a5fe40580f9dee5e6ea13 |
| huly-mobile-gateway | 09357ee50e1db724d296b9ebf55e2c87daae815da811a5e5aad34865ad68cc0c |

The test used a local relay and ADB to supply the encrypted frame. External UnifiedPush and FCM provider delivery, real notification permissions, lock-screen behavior, background scheduling and live tenant interoperability remain open. The Android 9 run provides functional evidence only. API 35, physical devices, accessibility, visual regression, endurance, app-specific profiles, performance, full feature parity, licensing and production signing still require verification. No code or binaries were published.

## 27 December 2026 · Prefix search and encrypted cache upgrade

Restored the private source archive at 8e84647 and verified its SHA-256 digest, Git history and exported tree. On this new Linux x86_64 host, the original generator passed twice with 41 golden fixtures, 14 domains, 500 transactions, 100 queries and 12 wire frames. Tested with Rust 1.91.1, the locked SQLCipher build and identical optimized compiler settings before and after the change.

The original cold test and the additional open-connection test share the same 100,000 records. Each row below summarizes 100 timed calls. Cold samples start after opening each new connection and exclude key setup. The additional test alternates short alphabetic, numeric and specific searches on one open connection and checks distinct IDs and matching tokens. The original storage engine failed the new workspace prefix assertion at 29.220 ms. The initial result is retained here.

| Operation | Previous P99 ms | New P50 ms | New P95 ms | New P99 ms | New max ms | Required P99 ms |
| --- | ---: | ---: | ---: | ---: | ---: | ---: |
| Cold issue board | 1.786 | 0.647 | 0.977 | 1.134 | 1.466 | < 15 |
| Cold filtered issues | 3.812 | 1.154 | 1.620 | 2.383 | 3.332 | < 15 |
| Cold conversation | 1.746 | 0.546 | 0.906 | 1.425 | 3.023 | < 15 |
| Cold FTS5 | 5.807 | 1.589 | 3.470 | 4.594 | 6.592 | < 25 |
| Workspace prefix | 29.220 | 0.245 | 0.326 | 0.401 | 0.844 | < 25 |
| Issue prefix | 6.674 | 0.276 | 0.314 | 0.429 | 0.441 | < 25 |
| Numeric prefix | 6.805 | 0.297 | 0.419 | 0.483 | 0.525 | < 25 |
| Specific prefix | 0.993 | 0.323 | 0.354 | 0.601 | 1.100 | < 25 |

The table records the complete run of `stress-tests/verify-storage.sh`. The first standalone repeat of the new prefix test measured P99 values of 0.360, 0.429, 0.517 and 0.447 ms respectively. The encrypted file grew from 147,529,728 to 155,512,832 bytes. Seeding the open-connection fixture took 20,125 ms before and 20,551 ms after. Full-text P99 was under 5 ms in this host run. The cold maximum exceeded 5 ms. This run does not establish worst-case latency, physical device results or behavior under load.

All 21 optimized storage tests passed with zero ignored. Checks include 10,000 generated reductions, reference BM25 order across 55 term and limit combinations, old schema upgrades, rollback on a failed migration, sparse row IDs, pending mutations, drafts, reopening and reindexing after edits. No existing limits were relaxed. The 100,000-row benchmark uses new databases. Upgrade time on large pre-existing Android workspaces remains to be measured.

### 27 December 2026 · Upgrade from an existing encrypted workspace

Ran `CARGO_BUILD_JOBS=2 stress-tests/verify-upgrade.sh` on Linux with Rust 1.91.1 and a full history. Both programs use a disposable database. The script builds the previous storage code directly from commit `8e846477e1051f8d4c5291dc705e3119697ab212` and the current code from the working tree. The first run took 928 ms to open and migrate. After adding assertions on the decoded collaborative document, the repeat took 982 ms. These are single observations during cross-compilation.

All four steps passed in both runs. The schema 2 engine seeded 100,000 documents, an optimistic title change, a multilingual draft and an unacknowledged Yrs update. Schema 3 retained the edit, the draft, the journal counters and the text. The older engine refused the upgraded file. Reopening with the new engine and rejecting the change restored the original title. The final check compared all 100,000 records and checked 100 disjoint full-text queries covering all 40,000 issues.

The main file grew from 147,529,728 to 166,604,800 bytes after migration, 19,075,072 bytes more. This size excludes temporary WAL space and exceeds a fresh schema 3 file. No physical phone was measured. The stress workflow now checks out full history and runs this upgrade after the existing latency gate. Hosted CI has not run.

### 27 December 2026 · Native, offline and editor regression checks

Rebuilt from the combined history on Linux. Rust and Cargo 1.91.1, Android NDK 29.0.14206865, JVM 21, Kotlin 2.2.21 and JNA 5.17.0. The following checks passed.

```sh
scripts/verify-phase0.sh
cargo fmt --all --check
cargo clippy --locked --workspace --all-targets -- -D warnings
cargo test --locked --workspace
cargo test --locked --workspace --all-features
cargo run --locked -p huly-rpc --example reencode | node protocol-fixtures/generator/verify-wire.mjs
scripts/verify-imports.sh
scripts/generate.sh
REGENERATE_BINDINGS=0 scripts/build-native.sh
scripts/verify-kotlin.sh
CARGO_BUILD_JOBS=2 scripts/verify-convergence.sh
CARGO_BUILD_JOBS=2 stress-tests/verify-offline.sh
scripts/verify-inventory.sh
actionlint .github/workflows/*.yml
```

The reference generator reproduced 41 goldens across 14 domains twice. Both Rust configurations passed 81 tests each, zero failed or ignored. Calendar, HR, Love and Tracker imports matched the reference, as did 10,000 rank keys. Both workflows passed actionlint 1.7.7 locally. The three inventory files matched byte for byte and passed CycloneDX 1.6 validation. The FOSS, Play and gateway graphs contain 376, 403 and 258 components respectively. License declarations were present for each component. The compatibility review remains separate.

The three NDK libraries passed the required JNI symbol, ELF alignment and checksum checks. LOAD alignment was 16 KiB on arm64-v8a and x86_64, 4 KiB on armeabi-v7a. The generated JVM binding passed Kotlin compilation with warnings as errors, SQLCipher, search, transaction, filtered observer, editor, replay and rank checks.

Under the local network fault driver, 2,500 logical operations restored 2,000 documents and 500 files. Zero duplicates and zero losses. The driver dropped 5,178 of 17,260 packet attempts, inserted two 2 s delays, broke four replies and observed two upload retries. Staging took 30.012 s, replay 25.144 s. Peak driver RSS was 30,820 KiB. Separately, all 21 editor peers reached identical trees after 2,100 edits in 10,002 ms. All five disconnections recovered and all four unaffected subtrees survived. These are controlled tests without a live tenant.

### 27 December 2026 · Command palette and phone controls

The system JVM initially lacked a full Java compiler. Switched to a checksum-verified Temurin 21.0.8 JDK. A standalone Kotlin compilation exposed the need to opt in to the experimental keyboard test API. The opt-in is scoped to the test class. The first Android resource build also hit an expired local dependency proxy. After refreshing the build environment the following task group passed in 2m 4s.

```sh
(cd android && ./gradlew :feature:command:testDebugUnitTest :core:engine-bridge:assembleDebugAndroidTest ktlintCheck detekt --console=plain --max-workers=2)
python3 scripts/test-device-checks.py
```

The focused Android run passed 14 tests with zero errors, failures or skips on Robolectric API 35. The device result reader passed seven Python tests. The bridge test package includes a new native test for Unicode prefixes, optimistic edits, rejection and reopening. Building that package alone does not demonstrate device execution.

The first Compose report showed unstable suspend function parameters in two search functions. Switched to an operation interface and remembered both operations for the current collaboration session. The recompiled command report has zero unstable entries. Full application checks are recorded separately.

### 27 December 2026 · Adaptive palette and visual regression

The first full run stopped at `EditorUiTest.selectionAppliesBoldToOnlySelectedUtf16Range`. Espresso reported one idle attempt in 60 s during simultaneous software emulation, a second Gradle build and APK packaging. Stopped the idle emulator and serialized host tests. No test code, timeout, heap setting in the project or test threshold was changed to handle this failure. The pre-layout run of `(cd android && ./gradlew :core:editor:testDebugUnitTest :core:testDebugUnitTest --console=plain --max-workers=1)` passed 248 cases in 60 suites in 4m 46s. The editor test also passed on the subsequent integrated run.

The initial screenshot review showed an unnecessarily tall surface for short lists and English controls in Arabic. Revised the layout, translated the command strings, added localized action matching and captured the new references in an isolated checkout. Resolved a line-length finding and a complexity finding by formatting the match condition and extracting hinge handling. Reviewed all six final images. The separate checkout passed all 21 command cases when generating the references. The committed test always uses Roborazzi verification.

```sh
(cd android && ./gradlew :core:editor:testDebugUnitTest :feature:command:testDebugUnitTest :core:engine-bridge:assembleDebugAndroidTest ktlintCheck detekt --console=plain --max-workers=1)
```

The integrated run completed in 1m 35s. All 21 command cases passed with zero skips or errors, including ten search cases, three gestures, two original palette tests and six image comparisons. The compiler reported no unstable entries for the command module. For a negative control only, a second checkout substituted the light-theme image for the OLED reference and ran `:feature:command:testDebugUnitTest --tests '*.PaletteVisualTest.oledPhone'`. Roborazzi rejected the incorrect image with one assertion failure. The original image was restored and compared byte for byte.

| Configuration | Size in pixels at mdpi | Verified content |
| --- | --- | --- |
| OLED phone | 360 × 800 | Offline search, results and dismiss control |
| Light phone | 360 × 800 | Same query and interactions in the light palette |
| Dark unfolded window | 840 × 840 | Search field on the reading side of the simulated vertical hinge |
| Dark expanded window | 1280 × 800 | Width-limited, centered panel |
| Light Arabic phone | 360 × 800 | RTL controls, status, query and result labels |
| OLED large type | 360 × 800 | Font scale 2.0 with wrapped text |

The screenshots use Robolectric 4.15.1, Android API 35 native graphics and Roborazzi 1.47.0. They cover the palette against a solid canvas with a controlled data set. They do not measure other screens, the operating system keyboard, production device frame times or the complete accessibility matrix.

### Integrated Android host verification · 27 December 2026

Ran `scripts/verify-collaboration.sh` with `GRADLE_OPTS="-Dorg.gradle.daemon=true -Dorg.gradle.workers.max=1"`. Both debug builds and the host checks passed. The final test XML contains 255 tests in 61 suites with zero skips, errors or failures. All 182 restartable Compose functions were skippable. The report found 20 non-restartable helpers, 75 stable classes, 202 composables in total and zero unstable entries. Both application variants passed their separate stability checks. All 17 browser destinations matched indexed classes. Both the configured HTTPS host and the default app link manifests passed validation.

The two debug APKs passed signature, 16 KiB ZIP alignment, native library, font and notification provider checks. Their hashes identify local debug builds and carry no production signing authority.

| Debug app | Bytes | SHA-256 |
| --- | ---: | --- |
| FOSS | 122,969,166 | `3d322f16bc52c6949de06de90d654165dd58ec6a97ff8b888ab92b234f80ce97` |
| Play | 122,647,605 | `c82c079b418fca20d536a89c1f318cdb09b0bd7895aac3b740fedd544c99f96e` |

### 27 December 2026 · Debug instrumentation package checks

```sh
(cd android && ./gradlew :app:assembleFossDebugAndroidTest :app:assemblePlayDebugAndroidTest :core:engine-bridge:assembleDebugAndroidTest :feature:documents:assembleDebugAndroidTest --console=plain --max-workers=1)
scripts/verify-inventory.sh
python3 scripts/android-report.py
python3 scripts/test-release-payload.py
python3 scripts/test-device-checks.py
python3 scripts/verify_device_packages.py
actionlint .github/workflows/*.yml
```

The instrumentation build completed in 47 seconds. The component inventories still match after adding the adaptive library and the test-only renderer to the command module. The debug audit examined 36,035 FOSS and 34,983 Play DEX class definitions. Both app hashes matched the integrated host run. The package and release checks passed 17 regression tests and the device result reader passed seven. Both workflows passed local actionlint. Hosted CI remains unexecuted.

All six debug packages passed CRC, signature and application ID checks using Android Build Tools 35.0.0. The paired application and test signers matched. Each instrumentation manifest targeted the expected package through AndroidJUnitRunner. All required test classes were present. Only the bridge test APK defined GatewayProbe. No package contained the host screenshot library. These are build and package checks. Device results are reported separately.

### 27 December 2026 · Instrumentation on the combined Android branch

Ran `python3 -u scripts/device_checks.py --serial emulator-5554` with a fresh AOSP Android 9 API 28 x86_64 emulator. The test environment used a 360 × 800 mdpi display, two virtual CPUs, 1,536 MiB RAM, software emulation without KVM, SwiftShader, no snapshots and disabled system animations. Android fingerprint `Android/sdk_phone_x86_64/generic_x86_64:9/PSR1.180720.012/4923214:userdebug/test-keys`. No production account or signing credentials were used.

All 11 expected cases passed. There were 11 start events, 11 successes and four successful runner terminations. The final crash buffer captured with `adb logcat -b crash -d -t 100` was empty. During the Play installation the emulator logged a delayed QEMU main loop under host memory pressure. The simultaneous unsigned release build was stopped to free memory. The emulator recovered and finished the entire suite in the same run. No timeouts or assertions were modified.

| Suite | Cases passed | JUnit time, s | Coverage |
| --- | ---: | ---: | --- |
| Native bridge | 6 | 27.709 | SQLCipher search, ordering, Unicode prefix reindexing, Keystore, workspace key revocation, report retry, PDF cleanup |
| Documents | 1 | 7.195 | Multi-page PDF opens |
| FOSS app | 2 | 33.700 | Launch, insecure address recovery and media initialization without implicit capture |
| Play app | 2 | 26.963 | Same two application checks |

The new device case opens the same encrypted file three times. It finds an accented title by prefix, applies an optimistic rename, finds the new title after reopening using both single- and multi-term searches, rejects the transaction and confirms restoration of the original index with no pending edit.

Times are AndroidJUnitRunner durations under software emulation. They exclude installation and do not measure launch, frame or physical device performance. API 35 device instrumentation, a live gateway and tenant, physical ARM devices, a hardware-backed release key and sustained media calls were outside this run.

### 27 December 2026 · Unsigned packages for the updated engine and palette

The first run with two Gradle workers was interrupted deliberately when the software emulator stalled under concurrent load. After shutting down the emulator, ran the following with the existing Gradle outputs. No build checks were disabled.

```sh
HULY_GRADLE_WORKERS=1 scripts/release-check.sh check
HULY_GRADLE_WORKERS=1 scripts/verify-bundles.sh
```

The incremental APK build finished in 2m 30s, with 11 tasks executed and 665 up to date. Both R8 mappings were present. The APK checks verified package and activity IDs, SDK 26 minimum, target 36, non-debuggable and non-test flags, ZIP integrity, 16 KiB zip alignment and exact JNI library bytes. The bundle run passed 17 audit tests and both Android Bundletool validations. Its Gradle step finished in 45s, with 19 tasks executed and 673 up to date.

| Output | Bytes | SHA-256 |
| --- | ---: | --- |
| FOSS APK | 102,127,780 | `6fb5ded206df97237065e95fb62e568436ca0ecf98ef46e398cc53c300ac97b3` |
| FOSS AAB | 54,470,377 | `38ffd54183b2f9df606cd57a73ece5737ff7ed97ef67c7255fede041cf8e2ea8` |
| Play APK | 102,496,781 | `781a397b598bee8365ea381465217bca81cb1aaba83da72b28b8bed68490f737` |
| Play AAB | 54,904,698 | `b92779b78b6e090f845609a8372272bdbca62f24e2d369d176d4014018c558a9` |

The FOSS APK has 9,428 DEX class definitions, a 7,655-byte ART profile and 991 bytes of metadata. Play has 9,801 definitions, a 7,821-byte profile and 1,020 bytes of metadata. All 18 FOSS and 21 Play DEX, native and profile entries matched their respective bundles. The native audit traced 15 FOSS and 18 Play libraries. Only the three Huly library hashes per variant changed from the earlier reports. Refreshed both files in `verification/native/` after independently comparing the three JNI hashes to the NDK outputs. The updated DEX and R8 checks found no gateway test probe or Roborazzi code.

A separate signature check confirmed all four artifacts are unsigned. `jarsigner -verify` reported unsigned bundles and `apksigner verify --print-certs` reported no signature manifest for the unsigned APKs, as expected. A production signature gate is still outstanding. No packages, credentials or signing keys are included in the source backup. Nothing has been published.

**Outstanding release work** includes full feature and wire coverage with real self-hosted deployments, live calls and provider delivery, the Docker image gate, broader screen and accessibility checks, physical hardware startup and 120 Hz frame measurements, trained profiles, sustained load and leak checks, license compatibility review and production signing. The emulator and host observations cannot certify those requirements.

## 27 December 2026 · Self-hosted sign-in and cached workspace selection

Restored the combined branch at `4e2fbd097661` after the temporary workspace reset. Confirmed the source archive SHA-256, Git object integrity and equality of the clone and file export. Reconstructed the account and UI changes and repeated checks in the fresh environment.

* `scripts/verify-phase0.sh` matched the 41 pinned reference files twice. The index covers 14 domains, 198 classes, 104 account methods and 14 Transactor methods. The account wire methods remain unchanged.
* `python3 scripts/test-device-checks.py` passed 7 tests. `python3 scripts/test-release-payload.py` passed 17 tests. These check the harnesses. They do not prove a device or an APK passed.
* The first Android preparation run stopped at the missing native checksum manifest while cross-compilation was still in progress. The native gate stays enabled. A separate Kotlin host build used generated UniFFI bindings and the same Android module sources. All 29 bridge tests passed, including four new request-order and cache-isolation tests. The sign-in module compiled. The production Android build requires all three ABIs.
* Inspection of the initial Arabic render showed a displaced trailing slash. Address text now resolves direction independently of the screen. The initial bounds tests measured 40 dp for some buttons. The minimum width and height are now 48 dp. Code entry tests select the editable code field by label because the email field is read-only during verification.

### Native engine and account regression checks

Ran `scripts/generate.sh` then `REGENERATE_BINDINGS=0 scripts/build-native.sh` with Rust 1.91.1, cargo-ndk 4.1.2 and NDK r29. The native build checked the Android trust and UniFFI constructor symbols. All three libraries and the generated Kotlin file passed SHA-256 verification. The ARM64 and x86_64 ELF load segments use 16,384-byte alignment. The 32-bit ARM segments use 4,096 bytes. The locked workspace test run passed 81 tests with zero failures or ignored tests. Rust formatting and actionlint 1.7.7 passed. The changed Kotlin files passed ktlint 1.7.1 and detekt 1.23.8.

The second focused host run passed 53 tests across the bridge and sign-in modules with no skipped or failing cases. These include a 1,000-workspace search, stale selection, sign-out confirmation, repeat code requests and server-switch credential clearing. The 30 screen references were rendered with Robolectric API 35 native graphics. Review caught an English email label in Arabic and poor readability of the locked email. Corrected both, added an Arabic assertion and reviewed the new renders. Every measured clickable element passed the 48 dp minimum in both dimensions. The checked-in tests use verification mode. The full build, image comparison and device results are tracked separately below when completed.

Release remains blocked. This checkpoint contains private source and test evidence only. No signing credentials or compiled packages are included.

### Native HTTPS and full Rust verification

Added `core-rust/crates/huly-uniffi/tests/account_wire.rs` and shared the virtual-office test certificate setup with the new HTTPS peers. The local test CA and server keys are generated in a temporary directory. Only test code uses the shared helper. No runtime endpoint or trust setting changed.

* `cargo test --locked -p huly-uniffi --test account_wire` passed all three cases, including the 13 captured requests, interleaved origins and five network or account failure responses. A separate call with no required bearer failed locally. This suite verifies outbound requests at the receiver. It does not test a deployed Huly account service.
* `cargo fmt --all --check` and `cargo clippy --workspace --all-targets --locked -- -D warnings` passed. The locked workspace suite passed 84 tests under default features and 84 with `--all-features`. These are two runs of the same suite. Both reported zero failures and zero ignored tests.
* `scripts/verify-imports.sh`, `scripts/verify-convergence.sh` and `scripts/verify-kotlin.sh` passed. All 21 peers had identical document trees after 2,100 edits, five drops and five recoveries. The Kotlin host exercised generated bindings, SQLCipher, the outbox, observer callbacks, rollback, editor, search and rank operations.

### 27 December 2026 · Credentials across sign-in changes

A review found that the original refresh ticket prevented a late cache write but still allowed a read of the replacement token after slow discovery. The bridge now tracks access during discovery and workspace selection. Profile replacement invalidates all active operations for that key. The code checks the operation before reading credentials, fetching a list after creation or returning a session. New network operations never run under the profile lock. Access is released in a finally block.

The first full build produced both debug apps, then the Android 14 software emulator and host screenshot tests exhausted available memory together. Stopped that run and separated the workloads. A preliminary test package build was stopped before installation to incorporate the credential fix. The first detekt pass flagged an extra method on Accounts. Moved the server helper out of the class and retained the configured limit. Both ktlint and detekt passed the changed files. The integrated Gradle engine bridge module passed 33 tests in 10 suites with zero skips, failures or errors, including all eight WorkspaceUpdatesTest cases. The collaboration check now requires all eight. The incomplete full run is excluded from the results.

### Offline fault replay on the combined source

Ran `stress-tests/verify-offline.sh` against its disposable TLS peers. All 2,500 operations recovered 2,000 documents and 500 files with zero duplicates and zero losses. The relay dropped 5,247 of 17,488 packet attempts, injected two 2,000 ms stalls and broke four replies. The driver recorded two upload retries, eight workspace selections and peak RSS of 30,428 KiB. Staging took 30.014 s and replay took 21.629 s on this host. This is a synthetic network run with process restarts.

### Combined Android package and dependency checks · 27 December 2026

After the credential changes, Gradle assembled the FOSS and Play debug applications and four instrumentation APKs in a single invocation with the engine bridge unit tests. This build completed in 4 min 16 s. All six passed `python3 scripts/verify_device_packages.py` twice, including a repeat with the extended DEX checks for accessibility libraries, misplaced tests and benchmark code. Both UI test packages define the Compose accessibility rule extension, Espresso checks and the Accessibility Test Framework validator. This establishes packaging only. The seven instrumentation result tests and 19 payload tests passed.

`scripts/verify-inventory.sh` found 146 FOSS and 174 Play external artifacts. All three CycloneDX 1.6 documents validated and matched the checked-in inventories byte for byte. They describe 376 FOSS components, 403 Play components and 258 gateway components. No component lacked a declaration. This does not complete the licensing review.

### Disposable broker and optimized gateway · 27 December 2026

Ran the gateway's formatting check, `cargo test --locked` (8 passed) and `cargo clippy --locked --all-features --all-targets -- -D warnings`. An earlier compilation was interrupted to recover host memory during Android verification. The final runs completed without warnings or test failures. The broker-enabled run passed all nine tests with zero failures or ignored cases. It includes the eight default tests.

Docker was unavailable. Verified the amd64 image manifest and layer digests for Redpanda v24.3.6, extracted its packaged binaries and ran an isolated one-core broker bound to loopback. The amd64 manifest digest was `sha256:506a2ac8ac0dd2eaf3b15d25c22e1c792b3e1cf04c01a88186099870e0b76529`. The host lacked sysfs topology, so supplied the CPU count and reported memory to hwloc. The temporary filesystem was smaller than the broker's 5 GiB free-space threshold. Switched the disposable broker to workspace storage before the test. The broker warned about the development filesystem, 768 MiB memory and the system path for rpk. Used the bundled rpk from the isolated install. This run measures functional delivery only.

With the broker on 127.0.0.1:19092, `cargo test --locked --features redpanda-test` verified native decryption through both local relay contracts. Built the optimized gateway with `cargo build --locked --release` in the shared target directory. `python3 scripts/check-gateway.py` passed using Redpanda, the optimized gateway, a local UnifiedPush receiver and the Kotlin host bindings. It verified database reopen, receipt and revocation, and removed its topic. No Docker image build, live messaging service, actual mobile delivery or production keys were used in this run.

### Startup profile generation and measurement tools · 27 December 2026

Added the AndroidX Benchmark 1.4.1 generator and cold launch suite to `android/baselineprofile`. The Gradle task listing and dry run confirmed the per-distribution generation and connected benchmark task names. The first assembly produced all four test APKs but the profiling module had no matching NDK for its two native dependencies. Pinned it to the same NDK r29 as the app and rebuilt. `python3 scripts/verify_startup.py --build-only` then passed the build, signature, manifest and DEX checks for nonMinifiedRelease and benchmarkRelease in FOSS and Play. The four merged targets use the separate benchmark ID and redirect and are profileable by shell without being debuggable. The instrumentation points to the runner itself. No device was contacted by this build check.

All six host tests in `scripts/test-startup.py` passed. They reject missing, stale and contaminated profiles, incorrect manifests, mismatched devices, emulators, occupied installations, incomplete samples, nonfinite timings and the exact 450 ms boundary. The example values in those tests are synthetic. The Android workflow now checks the tooling and assembles the four runners. Local actionlint 1.7.7 passed. GitHub Actions have not been run.

No physical phone is attached. No application profile was trained and no startup latency, frame rate or peak PSS is claimed. A dedicated physical run is mandatory. Tracker and Chunter flings, signed-in profile coverage and endurance measurements remain outstanding.

### Encrypted upgrade, search and Android bridge · 27 December 2026

Ran `stress-tests/verify-upgrade.sh` from the full history with the pinned 8e84647 comparison. Seeding the earlier database took 20,701 ms. The new engine opened and upgraded it in 756 ms. The earlier engine rejected downgrade and current verification passed in 2,749 ms. The upgraded file was 166,604,800 bytes.

`stress-tests/verify-storage.sh` passed both 100,000-document workloads and all eight latency gates, with 100 measurements per row. The first four queries open fresh SQLCipher connections before timing. The last four reuse the connection. The measurements exclude key derivation and database open. This is the Linux host, with the software Android emulator also running.

| Operation | P95 ms | P99 ms | Required P99 below, ms |
|---|---:|---:|---:|
| Issue board | 0.898 | 1.294 | 15 |
| Filtered issues | 1.680 | 2.474 | 15 |
| Conversation | 0.856 | 1.190 | 15 |
| FTS5 prefix | 2.428 | 3.849 | 25 |
| Workspace prefix | 0.372 | 0.517 | 25 |
| Issue prefix | 0.438 | 0.691 | 25 |
| Numeric prefix | 0.507 | 0.578 | 25 |
| Specific prefix | 0.560 | 0.650 | 25 |

The clean AOSP Android 14 x86_64 emulator (UE1A.230829.036.A1, software CPU and graphics) passed all seven engine-bridge instrumentation cases. The suite used the debug packages assembled after ac8eaf1. It exercised two servers with identical user and workspace identifiers, Android Keystore, SQLCipher isolation, revocation, search and rollback, offline time reporting and native document rendering. Emulator timings do not qualify for the physical performance gates.

### Integrated Android tests · 27 December 2026

The entire `./gradlew :core:testDebugUnitTest` aggregation completed in 8 min 49 s. All 461 tasks executed. The 66 XML suites reported **284 tests passed, zero skipped, zero failures and zero errors**. The constrained Gradle daemon used one worker and 1,152 MiB of heap. No test heap, screenshot reference, threshold or test list was reduced. Both the command and authentication Roborazzi suites ran in verification mode. The six palette references and the five sign-in screens across six layouts passed. The editor result validator and all 51 required collaboration suite checks passed, including the image dimensions for all six configurations.

`python3 scripts/android-report.py` reported 76 stable classes, 222 composables, 201 of 201 restartable functions skippable, 21 non-restartable helpers and no unstable entries. All 17 browser destinations used indexed types. The checks passed for signatures, zip alignment, notification isolation, fonts and native libraries. The two local debug packages installed or staged for Android 14 came from the debug build preceding addition of the profile plugin.

| Debug app | Bytes | SHA-256 |
|---|---:|---|
| FOSS | 121847840 | 08dfdc7639b817274d82739ea4e79ed24a06453346b512f0f1bc44cbcc2c1fec |
| Play | 121389761 | 6afaba6db93fe5f54a58fd54472a7d2141789e81e7b4b305881a574c0f71e9d7 |

The Android 14 documents instrumentation suite also passed. It exported a 240-row multilingual document, checked for at least three pages and opened the last page with Android PdfRenderer. This brings the verified device count to eight before app-level results. The standalone Gradle detekt and ktlintCheck tasks passed across the source tree including the new performance module.

The profile-enabled build passed `./gradlew detekt ktlintCheck :app:compileFossReleaseKotlin :app:compilePlayReleaseKotlin` in 4 min 22 s. The API 34 FOSS application instrumentation also passed both tests, including the default secure window, accessibility validation during form actions, opening and closing advanced settings, rejecting an insecure address, clearing the alert and LiveKit rendering without implicit capture. These results bring the device total to ten before the Play app checks.

### Completed Android 14 instrumentation · 27 December 2026

The standalone runner `python3 scripts/device_checks.py --serial emulator-5554` completed on the disposable Android 14 x86_64 device. The program matched every expected test by fully qualified name, checked the individual completion reports and returned success for 12 executions. Each suite was uninstalled before the next one. It ran from 22:25:51 to 23:01:42 IST using software CPU and graphics acceleration. The times below are the AndroidJUnitRunner results. They exclude installation and setup.

| Suite | Passed | AndroidJUnitRunner seconds |
|---|---:|---:|
| Engine bridge | 7 | 160.551 |
| Documents | 1 | 92.021 |
| FOSS | 2 | 346.712 |
| Play | 2 | 365.215 |

Both distributions passed the first-launch privacy and insecure-address recovery path with Compose and Espresso accessibility validation enabled, plus local LiveKit renderer initialization and disposal. The captured emulator crash buffer showed Bluetooth system service aborts during startup and HCI timeouts. It contained no Huly package entry. The device run cannot certify Bluetooth routing, live calls, other screens' accessibility or physical performance.

Adding the profile plugin and rebuilding changed the debug APK container hashes. Compared the rebuilt files against saved copies of the two installed debug apps. The verified signing certificate was identical per distribution. Every uncompressed entry matched byte for byte across all 1,725 FOSS entries and 1,785 Play entries. A second overlapping host run was stopped at the editor test to avoid memory pressure during the final Play run. The complete 284-test run above was independent. The integrated recheck restarted once all 12 device results were verified.

### Final integrated verification and unsigned packages · 27 December 2026

Ran `scripts/verify-collaboration.sh` on the profile-enabled tree. The four Rust test groups passed 2, 5, 5 and 2 cases respectively. The opt-in and default manifest checks passed for both distributions. Notification provider isolation, the full Android test aggregation, the Compose report, 51 named collaboration checks, 36 image references, detekt and ktlint all passed. Final host totals remained 284 passed out of 284 with zero skips, 76 stable classes and 201 skippable restartable functions out of 201. The editor report checks passed separately. The six debug package checks and `scripts/verify-inventory.sh` passed again. All three CycloneDX documents remained byte-identical to their reviewed inventories.

The earlier APK copies served as the reference for a byte comparison of every uncompressed entry of both debug distributions. The rebuilt debug SHA-256 values were as follows.

* app-play-debug.apk had 121311453 bytes and SHA-256 `cd0be9a85ef500c8cca7a907a8de801723d14ecc7c353bc0b30eb6e978ebaf55`.
* app-foss-debug.apk had 121753148 bytes and SHA-256 `f84871b03e609b666295974161a1b33c7b74c4281922f37ec807e34327b6ea74`.

With JDK 21, Gradle 8.14.3, AGP 8.11.1, SDK 36, Build Tools 35.0.0, NDK r29 and one Gradle worker, ran `scripts/release-check.sh check` followed by `scripts/verify-bundles.sh`. Both R8 builds with release lint completed together in 8 min 59 s. The bundle build and validation took 46 s. These are local unsigned build outputs. The byte counts and hashes identify this run and do not promise reproducible containers on another toolchain.

| Package | Bytes | SHA-256 |
|---|---:|---|
| app-foss-release-unsigned.apk | 102179220 | `b271144afda54cb852d1ec092c4ddd12d171291530b4d3c47b4bbb4372e7b82e` |
| app-foss-release.aab | 54514778 | `94cdd3e5f6ed998e75670f6b444360af415ff28e925b9174e19068b414dd7237` |
| app-play-release-unsigned.apk | 102531869 | `29bc8c7d7f67fb12f650ef42971a86761618a43baf049fb62bdc41f59988880a` |
| app-play-release.aab | 54945943 | `edea685ecb8660ccd81cb487cb17b01ec56ba72a6f7443a6469ea55f4707cb2d` |

The APK checks verified the application ID, min SDK 26, target SDK 36, launcher, release flags, 16 KiB zip alignment, native library contents and ZIP integrity. The R8 mapping and DEX audits excluded the other distribution's notification stack and test code. The package comparison found the following.

| Distribution | DEX class definitions | ART profile bytes | Metadata bytes | Native libraries | Matched APK and AAB entries |
|---|---:|---:|---:|---:|---:|
| FOSS | 9,447 | 7,670 | 996 | 15 | 18 |
| Play | 9,820 | 7,844 | 1,014 | 18 | 21 |

Rechecked `target/android/SHA256SUMS` and repeated the locked cargo-ndk command into a separate output directory using the existing build cache. Each library matched the corresponding Android input, APK and AAB byte for byte. Only the input and packaged SHA-256 values of the three local libhuly_uniffi.so entries per distribution changed from the previous checkout. No external native dependency or transformation changed. Refreshed `verification/native/foss.json` and `verification/native/play.json` and ran `python3 scripts/verify-release-payload.py --bundles` again. Both new reports matched the regenerated provenance exactly. All 19 payload, seven device runner and six startup gate regression tests passed. Actionlint also passed.

Both APKs returned the expected missing signature result from apksigner. Jarsigner reported both bundles unsigned. No production signing was attempted. The ART profiles present in the archives include library contributions. Their presence cannot establish application-specific training or startup performance.

**Release remains on hold.** Outstanding requirements include live self-hosted protocol and provider checks, further feature and adaptive screen coverage, the Docker gateway build and deployment checks, physical profile generation and cold starts, sustained 120 Hz and large-list frame and memory measurements, physical media routes, endurance, LeakCanary and StrictMode verification, final license review and production signing. No GitHub branch, release or binary was published.

## 28 December 2026 · Document queries, joined subscriptions and cache refresh

Restored the combined private bundle at `b2718192b7eb`. A fresh clone passed Git integrity checks and matched the included export. Both original histories remain ancestors. The first added reference test reproduced an error before the fix. Searching for null at `parts.name` selected all four issues instead of zero. A preliminary Android dependency build also overlapped edits and picked up an old core with a new storage module. Rebuilt all three targets together on the integrated source.

| Check | Observed result |
|---|---|
| `scripts/verify-phase0.sh` | Two matching passes over 42 golden artifacts. Existing coverage includes 14 domains, 198 classes, 104 account methods, 14 Transactor methods, 500 transactions, 100 matchQuery examples, 50 conditional cases, 12 frames and 21 HTTP examples. Added 44 MemDb examples, eight server projection examples and a compact lookup page. |
| `cargo fmt --all --check` and `cargo clippy --locked --workspace --all-targets -- -D warnings` | Passed on Rust 1.91.1. |
| `cargo test --locked --workspace` and the same command with `--all-features` | 95 passed, zero failed and zero ignored in each configuration. The two runs overlap. Query and transaction suites passed seven core and six storage tests, including all 52 new reference examples on each path. The wrong-key test intentionally triggers SQLCipher diagnostic output. |
| Wire and imports | Node decoded all 12 re-encoded Rust requests and responses. The calendar, HR, office and tracker reference files matched. All 10,000 generated rank keys matched. |
| `scripts/build-native.sh` and `scripts/verify-kotlin.sh` | NDK r29, API 26, arm64-v8a, armeabi-v7a and x86_64. All three libraries exported the new session refresh method and matched their SHA-256 manifest. Both 64-bit targets had 16,384-byte LOAD alignment. Host Kotlin/JNA passed projected reverse and nested lookups after reopen, invalid query rejection, editor, observer, outbox, rank, search and encrypted view checks. |
| `scripts/verify-convergence.sh` | 21 identical editor trees after 2,100 edits at 100 ms cadence over 10 seconds. Five drops, five recoveries and four untouched subtrees. |
| `stress-tests/verify-offline.sh` | Passed on the local TLS peer. 2,500 operations, 2,000 documents, 500 attachments, zero losses and zero duplicates. Dropped 5,132 of 17,106 packet attempts, injected two 2,000 ms spikes, four broken replies and two upload retries. Staging took 30.014 s and replay 28.515 s. Peak driver RSS was 31,268 KiB. |
| Extended replay assertions | The peer stripped IDs on by-ID reads and emitted the tagged compact page in two chunks. The driver rejected a foreign account before and after the first successful refresh. One page fetch restored all 11 canonical documents. After encrypted reopen, the projected titles and the complete joined view matched their reference values. |
| `scripts/verify-inventory.sh` | All three CycloneDX 1.6 inventories were byte-identical and passed validation. FOSS 376, Play 403 and gateway 258 components, all with declarations. |

This is a private source checkpoint. The preceding device, package and provider evidence belongs to earlier revisions. No current hardware, production tenant, Docker or signing result is inferred from it. Publication remains on hold.

### Android packages and storage compatibility · 28 December 2026

The integrated application code is at `ec807a0`. Subsequent edits extend the standalone stress driver, verification data and documentation. Builds used JDK 21, Gradle 8.14.3, AGP 8.11.1, SDK 36, Build Tools 35.0.0 and NDK r29. The worker limit was one for the Gradle verification runs.

* `scripts/verify-collaboration.sh` passed. The combined Android verification task took 17 min 45 s. All 284 host tests across 17 modules passed with zero errors, skips or failures. Sign-in and command palette tests exercised 36 reference images across light, OLED, large text, Arabic, unfolded and expanded configurations. The reference images stayed unchanged.
* Detekt and ktlint passed. The compiler report counted 76 stable classes, 222 composables, all 201 restartable functions skippable, 21 non-restartable helpers and zero unstable entries. Both custom-scheme-only and opted-in HTTPS link checks passed. Notification dependencies were isolated across both flavors and build types.
* `scripts/release-check.sh check` completed in 14 min 22 s for the Gradle build. FOSS and Play passed R8, release lint, application ID, SDK 26 to 36, launch activity, release flags, archive integrity and 16 KiB ZIP alignment checks.
* `scripts/verify-bundles.sh` completed the Gradle step in 1 min 9 s. Rechecked the resulting APKs and bundles with `python3 scripts/verify-release-payload.py --bundles`. The DEX and mapping checks confirmed notification provider isolation. All 19 release verifier regression tests passed.
* Compared the native inventories with the preceding revision before recording new hashes. For each distribution only the two SHA-256 fields of the three local libhuly_uniffi.so entries changed. The three debug and release inputs matched the respective packaged libraries on arm64-v8a, armeabi-v7a and x86_64. Every native payload in the bundles matched its APK. Regenerating both reports reproduced the checked-in JSON byte for byte.

| Distribution | DEX definitions | ART profile bytes | Metadata bytes | Native payloads | APK to AAB matches |
|---|---:|---:|---:|---:|---:|
| FOSS | 9,447 | 7,666 | 996 | 15 | 18 |
| Play | 9,820 | 6,444 | 1,014 | 18 | 21 |

| Local build output | Bytes | SHA-256 |
|---|---:|---|
| app-foss-release-unsigned.apk | 102,539,668 | `aee038c99af44d6feabe782ad11d51d1c332736310bd2f709a5164391d3099ae` |
| app-foss-release.aab | 54,677,006 | `632ed6630f37a939981d1856aec1aa09a56faad6633ee8dfbaa67672122a5f54` |
| app-foss-debug.apk | 122,113,596 | `0572ec6bd6cdca693df557f40e64311dfeb08740e0c748baf1685e1a5354ec9f` |
| app-play-release-unsigned.apk | 102,892,317 | `3bf74ce7e0ef5c3ee500d3eac64d31c856574af01715eb2fe1a32a4d614077a1` |
| app-play-release.aab | 55,106,470 | `caaa4048d2fe1624848daa49fec4421e60c506c45a28baa1cc1fc44c4f5ffb9d` |
| app-play-debug.apk | 121,671,901 | `67511f59b0d9c7f1911b4ea7943156c413050604c9b51cd51b1281e2af72856f` |

Apksigner reported missing signatures for both release APKs. Jarsigner reported both bundles unsigned. The release archives remain private build products. No production signing key was used. The packaged ART profiles include library contributions and cannot establish device startup performance.

### Gateway, broker and self-host configuration · 28 December 2026

The gateway includes the updated RPC crate. Its formatting, strict all-target all-feature Clippy run and locked default tests passed. Eight default tests ran. With the Redpanda feature enabled all nine passed, including both relay contracts and native decryption. The locked optimized binary built in 7 min 7 s. `python3 scripts/check-gateway.py` verified the optimized process, local UnifiedPush relay, reopened Kotlin/SQLCipher client and revocation.

Verified the same Redpanda v24.3.6 amd64 manifest and all five layer digests as the previous run. Used its packaged binaries directly on loopback in a disposable workspace. The one-core, 768 MiB development broker warned about the memory recommendation, file system and system-wide rpk path. The test used the bundled rpk. This establishes local delivery behavior only.

`scripts/check-overlay.sh` passed with Docker Compose 5.8.1 against the pinned self-host configuration. Docker CLI 28.5.2 received permission denied from the local daemon socket. Container build and container runtime checks remain open.

### SQLCipher compatibility · 28 December 2026

`stress-tests/verify-upgrade.sh` passed the previous, current, previous, current sequence against 100,000 rows. Seed took 30,195 ms. First open with upgrade took 1,059 ms, the complete upgrade step 1,062 ms, downgrade 162 ms and final verification 3,387 ms. The database grew from 147,529,728 to 166,604,800 bytes. A pending edit, multilingual draft, CRDT journal and search results survived.

### Instrumentation and startup test packages · 28 December 2026

The four Android test assemblies completed in 2 min 15 s. `python3 scripts/verify_device_packages.py` verified six packages, covering engine bridge, documents and both app and test APK pairs. The device verifier's seven regression tests passed. The startup verifier's six tests passed. `python3 scripts/verify_startup.py --build-only` compiled the four FOSS and Play non-minified and benchmark runners in 2 min 13 s and checked their isolated profileable targets.

ADB listed no attached devices and this host lacked /dev/kvm. Instrumentation and cold launch measurements were not executed on this revision. Earlier results remain associated with their original builds.

### Indexed projection and search stress · 28 December 2026

The initial 100,000-row checks passed during concurrent compilation with a worst document P99 of 5.258 ms and worst FTS5 P99 of 16.059 ms. Added a dedicated projection measurement to the same issue dataset. Each iteration validates the complete result against positions 25 through 74 of the unprojected board, including metadata and excluding rank, status and other unrequested fields. The script independently requires the new sample set and applies the original document threshold. Existing checks remain in place.

Ran the extended `stress-tests/verify-storage.sh` after stopping the builds. All nine operations passed with 100 samples each. Seeding took 30,860 ms and 24,106 ms respectively. The first five cases use fresh SQLCipher connections and measure query execution after opening. The final four reuse one connection. Host filesystem caches were not flushed.

| Operation | P50 ms | P95 ms | P99 ms | Maximum ms | P99 limit ms |
|---|---:|---:|---:|---:|---:|
| issue board | 1.224 | 2.180 | 9.284 | 16.519 | 15 |
| filtered issues | 2.354 | 4.190 | 14.552 | 74.874 | 15 |
| projected issues | 0.377 | 1.182 | 1.996 | 8.832 | 15 |
| conversation | 1.089 | 2.981 | 3.639 | 7.874 | 15 |
| fts5 prefix | 1.820 | 9.170 | 16.853 | 18.939 | 25 |
| workspace prefix | 0.265 | 0.399 | 0.545 | 1.077 | 25 |
| issue prefix | 0.311 | 0.463 | 0.513 | 0.558 | 25 |
| numeric prefix | 0.341 | 0.510 | 0.554 | 0.560 | 25 |
| specific prefix | 0.366 | 0.534 | 0.731 | 1.315 | 25 |

Filtered issues had 0.448 ms of P99 headroom and a 74.874 ms maximum. This warrants a repeat on target phones under load. The host figures do not establish Android frame time, arbitrary lookup performance or cold startup.

**Release remains on hold.** Outstanding work includes live multi-server and provider validation, full feature and adaptive UI coverage, device instrumentation on the revised build, physical profile generation, startup and 120 Hz benchmarks, accessibility and endurance gates, Docker image and deployment tests, license review and production signing. Nothing was pushed or published.

## 28 December 2026 · Editor transactions, workspace links and native input

Resumed the combined private branch at `5c8716bc3dc1`. The first failing tests demonstrated that insertion could leave the typed command intact. The tagged Huly converter also returned an empty content array where Rust omitted it. Fixed the transaction and conversion, then repeated the checks with the original fixtures.

### Native and protocol checks

Ran `scripts/verify-phase0.sh`, `scripts/verify-native.sh`, `scripts/verify-convergence.sh` and `scripts/verify-imports.sh`. The reference generator matched all 42 goldens in both passes, including 500 transactions, 100 queries, 44 MemDb cases, eight projections, 50 conditional operations and 12 wire frames. Rust formatting and Clippy with warnings denied passed. The default and all-feature workspace runs each passed 97 tests with zero failures or ignored cases. Node decoded all 12 Rust request and response frames. The calendar, HR, Love and tracker imports matched and all 10,000 rank keys matched.

Rebuilt arm64-v8a, armeabi-v7a and x86_64 JNI libraries and Kotlin bindings. All four generated hashes verified. The host Kotlin check compiled with warnings denied. It exercised SQLCipher, rejection of a stale slash operation without changing the journal, one new entry for the accepted operation, and a successful encrypted reopen. The other host checks for queries, observers, views, replay, outbox and ranking passed.

Twenty JS peers and one Rust peer made 2,100 edits over ten seconds at 100 ms intervals. The five simulated disconnects all recovered. The 21 final trees matched and four untouched subtrees survived. The additional single-operation test applied Rust heading, image and issue updates in Yjs, compared tagged Huly markup, replayed each delta and retained a parallel edit to the slash line.

### Editor checks

Ran `./gradlew :core:editor:testDebugUnitTest :core:engine-bridge:testDebugUnitTest` and `./gradlew :core:engine-bridge:assembleDebugAndroidTest :core:editor:testDebugUnitTest detekt ktlintCheck` from the Android project. The 25 editor tests and the bridge suite passed. The new native instrumentation case compiled. Seven host tests for the device runner passed with `python3 scripts/test-device-checks.py`.

The new highlighting test found that regular expressions were run on the builder description. After switching to the actual code string, `val a = 1` produced the two expected UTF-16 ranges [0,3) and [8,9). The bounded cache is scoped to the open document and validates marks and source at the same clock. The six new editor screenshots were inspected and run again in verification mode. Large text originally cut off part of the link action. The toolbar now wraps, and the test scrolls to the last link. The split viewport assertion targets the detail pane when the same title also appears in the document list. Existing image baselines and check limits are unchanged.

### Integrated editor verification and offline replay · 28 December 2026

Ran `scripts/verify-editor.sh` and `scripts/verify-collaboration.sh` on the product sources in `ac31b02` before the environment reset. Both passed. The Android build and host checks in the editor run took 9 min 28 s. The second collaboration build reused those outputs. The reports contained 307 Android tests across 72 suites, with no skips, errors or failures. This includes 42 image comparisons across the six profiles for the editor and command palette and five sign-in surfaces. The compiler reports contained 86 stable classes, 232 composables and zero unstable entries. All 207 restartable functions were skippable. The other 25 functions were non-restartable helpers. The report checked all 17 destinations, both manifest configurations, the foreground service and three widget providers. Detekt and ktlint passed.

`stress-tests/verify-offline.sh` staged 2,500 operations in 30.028 s and replayed them in 28.231 s. All 2,000 documents and 500 files arrived without loss or duplication. Of 17,188 packet attempts the test dropped 5,157. The run also injected two 2,000 ms delays and four interrupted replies, and retried two uploads. These are host measurements against the test peer.

The incremental debug APKs occupied 163,531,614 and 163,095,385 bytes. Inspecting the ZIP offsets identified large gaps between native entries. The old workspace disappeared during the Play release build. The private ZIP at revision 33 restored the complete branch at `ac31b02cbef5a5c45ddccf19847748e3527a9175`. Its SHA-256 was `edd485b55bc88926cb15f373a49d9460ddcc5b99e50997daf87b13239942f26c`. Git fsck and a recursive comparison with the source export passed. The interrupted release run provides no evidence of a completed package. The fresh APKs below were checked against the rebuilt libraries. The original incremental APKs were unavailable for direct byte comparison.

### Clean packages and instrumentation coverage · 28 December 2026

The restored checkout adds DeviceEditingTest in the document instrumentation APK. It sends the heading command and selected-range formatting through DocumentEditor, LiveEditor and the native journal, then checks the reopened tree. The required device list now covers eight bridge cases, two document cases and two app cases per flavor. The host parser tests reject results missing either new editor case.

Recreated the build environment with JDK 21.0.8, Gradle 8.14.3, Rust 1.91.1, cargo-ndk 4.1.2, Kotlin 2.2.21 and Android NDK 29.0.14206865. Ran the following checks in the clean checkout.

```sh
scripts/verify-phase0.sh
scripts/verify-imports.sh
scripts/generate.sh
REGENERATE_BINDINGS=0 scripts/build-native.sh
scripts/verify-kotlin.sh
scripts/verify-convergence.sh
(cd android && ./gradlew --max-workers=1 :app:verifyNotificationProviders :app:assembleFossDebug :app:assemblePlayDebug :core:engine-bridge:assembleDebugAndroidTest :feature:documents:assembleDebugAndroidTest :app:assembleFossDebugAndroidTest :app:assemblePlayDebugAndroidTest detekt ktlintCheck)
python3 scripts/test-device-checks.py
python3 scripts/verify_device_packages.py
python3 scripts/test-release-payload.py
python3 scripts/test-startup.py
scripts/verify-inventory.sh
HULY_GRADLE_WORKERS=1 scripts/release-check.sh check
HULY_GRADLE_WORKERS=1 scripts/verify-bundles.sh
python3 scripts/verify-release-payload.py --bundles
```

The fresh reference, import, native library and Kotlin checks passed. The 21 peers converged in 10,007 ms with all five disconnects recovered, 2,100 edits and four preserved subtrees. All three atomic command replays passed. The two 64-bit native libraries use 16 KiB ELF alignment and armeabi-v7a uses 4 KiB. The six debug and test packages built in 11 min 34 s and passed signature, target, runner, DEX and test-library isolation inspection. Detekt and ktlint passed again. Host checks passed for device result validation (8), release payloads (19) and startup validation (6).

The CycloneDX 1.6 inventories matched the committed files. All 376 FOSS, 403 Play and 258 gateway components had declarations. Both R8 builds passed in 19 min 33 s. The bundle run took 1 min 3 s. The release checks traced 15 FOSS and 18 Play native libraries and matched 18 and 21 packaged payloads respectively between APK and bundle. A second ZIP check validated the CRCs and compared each native entry. In both provenance files only the input and packaged hashes of the three local UniFFI libraries changed. All three matched the generated binaries byte for byte in both debug apps and both release formats. The fresh debug ZIP overhead, including headers, alignment and signing, was 417,112 bytes for FOSS and 452,289 for Play. The release APKs and bundles were confirmed unsigned.

| Local build | Bytes | SHA-256 |
|---|---:|---|
| app-foss-release-unsigned.apk | 102,585,956 | `64ddf6d4d4cee8e9461416946fe55a00f7be51b02694b775e25b197744381970` |
| app-foss-release.aab | 54,732,542 | `81ea31093d337ab5d8119e1b13443fa60051441d886bbd6eca201cedbc2ddab2` |
| app-foss-debug.apk | 122,209,040 | `b2354d1ed7009c73166915a31e8c2d858632d01b636e471861af612fa8c6e28a` |
| app-play-release-unsigned.apk | 102,938,605 | `d1683b135d9515d23053a61102fb7f66e8283ececa434da0862cb78d1024368a` |
| app-play-release.aab | 55,164,091 | `638ac568c3227a3564894f28c93316a28e187630a7023f9abd125ac1177991a2` |
| app-play-debug.apk | 121,750,957 | `fd41a89e2033baef9c35969a4ef7a7921b8f16976a6734463b7c4a2205e3e632` |

Built the optimized gateway with `cargo build --locked --release`. The default gateway suite passed 8 cases. The Redpanda-enabled suite passed 9 with a disposable v24.3.6 broker bound to loopback. The initial host relay run resolved the library from the separate gateway build directory and could not find the host JNI library. After linking that directory to the current host binary, `python3 scripts/check-gateway.py` passed delivery through the local UnifiedPush relay, decryption after encrypted reopen and revocation. No Docker daemon or production provider was involved.

A software-emulated API 35 AOSP x86_64 instance failed to complete boot in 20 minutes. On API 34 the Android system watchdog killed the system process repeatedly during first-boot permission setup. This instance was stopped under resource pressure. Neither emulator reached application instrumentation. Earlier Android 14 results predate these changes. No KVM or physical device was available.

**Release remains on hold.** Device results, the accessibility gate on Android 14 or newer, production server and provider checks, feature coverage, physical profile generation, startup and frame benchmarks, soak and leak checks, legal review and release signing must be tracked independently. No branch, APK or bundle was published.

### Verified Android 9 instrumentation and gateway delivery · 28 December 2026

The first streaming ADB install timed out after 300 seconds on a fresh software AVD. No test started on that attempt. The runner now uses `adb install --no-streaming -t` to transfer the APK before invoking Package Manager. It keeps the 300-second installation limit, 600-second suite limit and refusal to overwrite existing packages. The eight host runner tests passed, including checks on the install flags, time budget and named-test coverage.

Ran `python3 -u scripts/device_checks.py --serial emulator-5580` on the disposable AOSP x86_64 API 28 emulator, build PSR1.180720.012/4923214, using two virtual CPUs, 1,536 MiB RAM and a 360 by 800 mdpi display. The successful pass emitted 14 matching start events, 14 successful completions and four successful runner terminations. No test was skipped. Each set of test and app packages was removed after the run. The times exclude installation and measure software-emulated test execution only.

| Suite | Passed | AndroidJUnitRunner seconds |
|---|---:|---:|
| Engine bridge | 8 | 32.730 |
| Documents | 2 | 44.219 |
| FOSS | 2 | 38.529 |
| Play | 2 | 43.377 |

DeviceEditorTest proved stale-command rejection and a single Arabic image insertion after reopen. DeviceEditingTest sent `/hd2` through the actual Compose input and native editor, formatted just the first four UTF-16 units of `Plan 👋`, then verified the stored heading, marks and exactly five journal entries after closing and reopening. PlatformPdfTest rendered the last page of the exported PDF. Both distributions passed first launch, insecure address handling and local media initialization and cleanup.

The captured emulator logs included System UI and dialer ANRs and an android.process.acore crash before the successful app tests. The app results above are from AndroidJUnitRunner. No Huly crash was identified in the captured buffer. The API 34+ Compose accessibility branch was not executed on Android 9.

Ran `python3 -u scripts/check-gateway.py --serial emulator-5580` with the same temporary emulator and a fresh Redpanda v24.3.6 broker. All eight bridge cases passed again. Separate registration and receive instrumentation invocations passed. The optimized Rust gateway and local UnifiedPush relay delivered a message that the Android test decrypted through JNI after reopening SQLCipher with Android Keystore. Device revocation passed. No production push subscription was used.

### Notification deadlines and device result validation · 28 December 2026

Review of the delivery path found two ways to extend a notification's lifetime. The registry used receipt time even for delayed broker records and both providers received a fixed 86,400 seconds on every attempt. The gateway now persists the earlier broker or receipt deadline, skips records already a day old and limits each request to the time remaining on the message and current registration. An elapsed notification and an invalid provider endpoint have separate outcomes. The schema and encrypted payload format did not change.

Ran from the gateway directory with Rust 1.91.1, an isolated Cargo target directory and a temporary loopback Redpanda v24.3.6 broker for the broker suite.

```sh
cargo fmt --all --check
cargo clippy --locked --all-features --all-targets -- -D warnings
cargo test --locked
cargo test --locked --features redpanda-test
cargo build --locked --release
```

Formatting, Clippy and the optimized build passed. The default run passed 3 unit and 7 integration tests. The broker-enabled run passed 3 unit and 8 integration tests. No tests failed or were ignored. The negative wrong-key check produced the expected SQLCipher read error. A registration with two days of history accepted a record with 300 seconds left, retained its original deadline through retry and encrypted reopen, and accepted a subsequent notification after the first elapsed. The two loopback relay endpoints verified the transmitted FCM duration and UnifiedPush header against separate 300 and 600 second registration leases.

From the repository root, `python3 scripts/check-gateway.py` verified the rebuilt executable against another temporary Redpanda topic. The relay received a TTL of 117 seconds within a 120-second lease. Decryption through the Kotlin/JNI bridge after reopening SQLCipher and device revocation passed. The provider endpoints were local. The earlier Android 9 gateway result above predates this server change.

Ran `python3 scripts/test-device-checks.py` with 11 tests passing. The checker now requires one ordered runner result and one matching JUnit summary between the final test and the terminal code. It reports the last recognized case and status on timeout, without logging arbitrary partial output. A simulated 600-second timeout after complete stdout still failed, continued through the remaining suites and removed all six packages. Replayed the captured four Android 9 suite outputs and the additional gateway bridge suite through the revised parser. All five verified. This replay reused the original transcripts and counts as no additional device execution.

### Android 14 runner investigation · 28 December 2026

A second AOSP x86_64 API 34 attempt reached boot completion in 555 seconds using four software-emulated CPUs and 3,072 MiB of guest RAM on UE1A.230829.036.A1/11228894. The command was `python3 -u scripts/device_checks.py --serial emulator-5580`. The logs showed repeated Android phone, Bluetooth and cell broadcast service timeouts. The bridge package took about 377 seconds from instrument invocation to the first test event. The eighth test started, but the suite timed out at 600 seconds. For Documents, the first test only started about 539 seconds after invocation. This suite also timed out at 600 seconds. Stopped this failed attempt during package removal to restart all four suites with host-side discovery. Neither a test start nor an uninstall-triggered process stop establishes a test result. No distribution pass is claimed for this attempt.

Added an optional `--host-discovery` path to `scripts/device_checks.py`. SDK Build Tools 35.0.0 `dexdump -a` read the four compiled instrumentation APKs. The scan matched eight bridge methods in four classes, two Documents methods in two classes and two app methods in each distribution. AndroidJUnitRunner receives the complete class list after the four comparisons succeed. The required test identities, install and run limits, terminal result validation and default CI discovery path are unchanged.

The 15 cases in `python3 scripts/test-device-checks.py` passed. Additional cases exercise multi-class selection, rejecting missing or extra compiled tests, failing before installation on suite mismatch and retaining the four suites and their time limits. The 19 release payload and six startup validation tests also passed.

### Android 9 confirmation with host discovery and the updated gateway · 28 December 2026

The old disposable Android 9 emulator directory was locked. Created a separate clean AOSP API 28 x86_64 instance using build PSR1.180720.012/4923214. A separate attempt to boot a copy of the older API 34 data with two virtual CPUs encountered a loop of netd exits and zygote restarts. Stopped that copy before instrumentation and started a fresh API 34 instance.

Ran `python3 -u scripts/device_checks.py --host-discovery --serial emulator-5582` at 6980eb1. The four inventories matched the compiled APKs. All 14 Android 9 test executions passed with 28 ordered status events, four positive JUnit summaries and four successful terminal results. The software emulator reported 90.280 seconds for bridge, 65.256 seconds for Documents, 62.622 seconds for FOSS and 67.514 seconds for Play. These are test durations, not performance measurements. The system logs showed System UI and dialer timeouts during startup. No Huly crash or app ANR was found in the captured logs.

Ran `python3 -u scripts/check-gateway.py --serial emulator-5582` using the optimized gateway built with the lifetime fix and a separate Redpanda v24.3.6 topic. Default on-device discovery passed all eight bridge tests again in 43.595 seconds. The Android registration and receive probes passed in separate processes. The relay received exactly one TTL header of 120 seconds within the current registration lease. JNI decryption after Android Keystore and SQLCipher reopen, device revocation, test package removal and topic cleanup succeeded. The emulator shut down. Live providers, the deployment image and physical checks remain unverified.

### Android 14 host discovery attempt · 28 December 2026

A dedicated fresh API 34 x86_64 AVD on UE1A.230829.036.A1/11228894 reached the boot property after 856 seconds. Android had already restarted its system process during initialization. Ran `python3 -u scripts/device_checks.py --host-discovery --serial emulator-5586`. All four APK inventories matched. The bridge APK transferred, but Android reported a network stack failure in system_server and Package Manager disconnected with a broken pipe during installation. No Huly test ran on this attempt.

Retried the initialized disposable image with two virtual CPUs and a separate settling interval for Android's startup broadcast. Four system process failures reported a lost network stack. After the boot property was set, Window Manager was unavailable for the unlock command. The retry did not reach installation. Shut down the emulator. The Android 14+ Compose accessibility check remains open. Re-run the default device gate on a stable accelerated image. The unaccelerated test machine has no /dev/kvm or connected physical Android device. No release thresholds were changed.

### Final host, inventory and runner builds · 28 December 2026

After the emulators shut down, ran these checks on the source at f14e596.

```sh
scripts/verify-collaboration.sh
scripts/verify-inventory.sh
python3 scripts/verify_startup.py --build-only
python3 scripts/verify_device_packages.py
```

The four Rust test targets in the collaboration script passed all 14 cases. Opt-in HTTPS app links and the default custom schemes passed for both distributions. The Android build including detekt and ktlint took 6 min 47 s. Parsed the result XML independently and found 307 tests in 72 suites with zero failures, errors or skips. The screenshot suites covered the 42 committed images. Compose reported 86 stable classes, 232 composables, 207 of 207 restartable functions skippable, 25 non-restartable helpers and zero unstable entries.

Saved the two device-tested debug apps before the rebuild. Both rebuilt APKs matched the originals byte for byte using cmp. Their SHA-256 values match the earlier local build table. The two app and four instrumentation APKs passed package inspection again. After the gateway changes all three CycloneDX inventories matched their tracked counterparts, with declarations for each of the 376 FOSS, 403 Play and 258 gateway components.

The runner build finished in 2 min 23 s. FOSS and Play each passed both the nonMinifiedRelease profile collection and benchmarkRelease package checks, including isolated target identity, profileable manifest, APK signature and runner class checks. Build-only mode did not collect production profiles, measure startup or measure frame percentiles.

**Release remains blocked.** The API 34+ accessibility execution, live self-hosted and provider integration, feature and form-factor coverage, Docker deployment verification, physical profiles and latency checks, endurance and leak verification, licensing review and release signing remain outstanding. The backup contains source and local history only. No public branch, APK or bundle was published.

### Private first-release build and local key setup · 28 December 2026

Verified the working tree at cb8a9ad against every tracked file in the preceding combined archive before rebuilding. Used JDK 21, Gradle 8.14.3, Android Build Tools 35.0.0 and the existing NDK r29 JNI artifacts. Ran from the project root.

```sh
scripts/release-check.sh check
scripts/verify-bundles.sh
scripts/verify-inventory.sh
python3 scripts/signing/assemble.py ../prod38/local-kit
python3 scripts/signing/test_signer.py ../prod38/local-kit --smoke-copy ../prod38/validation-only.apk
```

Both R8 full-mode APK configurations passed the incremental build gate in 35 s. Both app bundle validations passed in 29 s, with 19 payload validator tests, 15 and 18 traced native libraries and 18 and 21 matching APK/bundle entries respectively. ZIP integrity, alignment, DEX isolation, launch activity, non-debuggable status and JNI comparisons passed. All 376 FOSS, 403 Play and 258 gateway components had declarations and the CycloneDX 1.6 inventories matched. Both APKs and bundles reproduced the stored SHA-256 values.

| Unsigned artifact | Bytes | SHA-256 |
|---|---:|---|
| FOSS release APK | 102,585,956 | `64ddf6d4d4cee8e9461416946fe55a00f7be51b02694b775e25b197744381970` |
| Play release APK | 102,938,605 | `d1683b135d9515d23053a61102fb7f66e8283ececa434da0862cb78d1024368a` |
| FOSS release AAB | 54,732,542 | `81ea31093d337ab5d8119e1b13443fa60051441d886bbd6eca201cedbc2ddab2` |
| Play release AAB | 55,164,091 | `638ac568c3227a3564894f28c93316a28e187630a7023f9abd125ac1177991a2` |

The direct-install signing kit uses the universal FOSS build, package io.huly.android, version 0.1.0 (code 1), minimum SDK 26 and target 36. It includes the unmodified Android apksig 8.11.1 library with its license, FOSS component inventory, R8 map and the available LiveKit native symbol archive. The compiled ART profile and metadata were present. The device-specific production profile generation step remains outstanding.

The first strict Java compile rejected a deprecated signer constructor. Switched to apksig KeyConfig.Jca and recompiled with `javac --release 17 -Xlint:all -Werror`. The terminal test ran in a temporary user home with a disposable identity. It rejected cancellation, mismatched passwords, modified input, an occupied output, wrong password, changed pin and an incomplete key directory. Two successful signings reused the same key. Independent Android SDK apksigner checks confirmed the expected sole certificate and v2 and v3 signatures. Zipalign passed with 16 KiB page alignment and 4-byte resource alignment. All 1,597 ZIP entries matched the unsigned APK byte for byte on both signings. The disposable home and its key were removed. The real production identity is created only on the owner's computer. The signer has not been exercised on Windows, macOS or via its graphical dialogs. The CI job was updated and its YAML parsed locally. No remote workflow was run.

Repeated the full offline signer suite after extracting the signing kit into a fresh directory and checking all eight hashes in production/SHA256SUMS.txt. The expanded suite also rejected a short password and a changed apksig library before generating any key. It verified that refusing an existing APK left every byte intact.

**Optimized FOSS launch on Android 9.** Installed the disposable-signed copy using `adb install --no-streaming` on a dedicated AOSP x86_64 API 28 emulator. On the first run `am start -W -n io.huly.android/.MainActivity` returned OK, but the screen assertion failed because an Android System UI alert covered Huly. The retry began with the package absent. Android logged System UI and dialer stalls during boot before the APK was installed. Selected Wait on the System UI dialog. UI Automator then found “Connect to your server”, “Huly server URL”, the QR actions and “Check server” under io.huly.android. Tapping “Certificate and service settings” exposed the custom CA certificate and JSON service overrides. The app window had the SECURE flag. The original process was alive after the interaction, with no Huly crash or ANR in the logs. Uninstalled the temporary copy and stopped the emulator.

This is a launch and interaction check on a software emulator. It did not connect to a live server, validate a physical device or qualify as a performance benchmark. The private combined archive includes only the unsigned universal FOSS APK, its offline signing kit and build evidence alongside the source and Git history. The owner's signature, remaining features, live integration, accessibility on API 34+, physical profiles and performance, endurance, leak checks and final reviews are still outstanding. Nothing was published.

### Private Docker deployment and universal client 0.1.1 · 28 December 2026

The starting checkout matched all tracked files from the preceding combined handoff at cfd51b7. Increased Android versionCode to 2 for updates under the existing signing key. The release inputs carry no operator server. The offline signer still runs on the owner's computer.

**Native code and transport**

- Ran `cargo fmt --all --check`, `cargo clippy --locked --workspace --all-targets -- -D warnings`, `cargo test --locked --workspace` and the locked workspace suite again with `--all-features`. Both configurations passed 101 tests with no ignored tests. Fixed a nested condition identified by Clippy, regenerated Kotlin bindings and rebuilt the three native targets. ELF alignment and JNI symbol and digest checks passed. The HTTP test exercised two separate account endpoints during 502, 503 and 522 responses. A 429 or positive numeric Retry-After starts a temporary pause. Tests cover cancellation of a probe, late concurrent replies, cooldown expiry and isolation across reverse proxy paths.
- The Node verifier decoded 12 native RPC frames. `scripts/verify-convergence.sh` observed identical trees for 21 peers after 2,100 edits, five drops and five recoveries. Three editor commands preserved concurrent text. `scripts/verify-kotlin.sh` passed against the rebuilt host library, including encrypted reopen, query observers and outbox replay.
- `stress-tests/verify-offline.sh` replayed 2,000 documents and 500 files. Of 17,228 packet attempts, 5,169 were dropped. Two 2-second spikes and four broken replies produced no lost or duplicate operations. Replay took 52.578 s on this host. `stress-tests/verify-upgrade.sh` migrated 100,000 records, retained pending work, rejected a downgrade and checked every restored document. Initial open with migration took 1,094 ms.
- `stress-tests/verify-storage.sh` did not meet every threshold while concurrent Rust and Android builds ran. The filtered issue p99 was 27.735 ms against 15 ms and FTS5 prefix p99 was 57.177 ms against 25 ms. No thresholds were changed.

**Private hosting and gateway**

- The new private Linux installer uses 14 container image references pinned by digest. It creates its TLS and storage secrets and connection profile under the operator's home directory. The mobile gateway remains optional. `scripts/check-overlay.sh` passed using Docker Compose 5.8.1. Seven tests in `self-host/test_host.py` verified the rendered model, one private listener, generated identities, renewal, phone replacement, address restrictions, permissions, tampering and protection of existing installations.
- `self-host/test_proxy.py` used nginx 1.26.3, loopback sockets, a temporary CA and a local HTTP upstream. It passed HTTPS, account rewriting, WebSocket header forwarding and denial of an unlisted client and an unexpected host. This did not test Docker network address translation. `self-host/test_pair.py` ran the generated profile through the compiled Kotlin parser and the native client. An initial harness run lacked the Android API classes. Added the Android 36 SDK JAR, then verified that an incorrect pin was rejected before HTTP and a correct one allowed exactly one anonymous config request and relative account discovery. The test uses a local protocol fixture.
- The gateway passed formatting, strict Clippy, 10 default tests, 11 Redpanda-enabled tests and a release build. An isolated Redpanda broker, optimized gateway and local UnifiedPush receiver exercised delivery, decryption after encrypted database reopen and revocation. Observed TTL was 117 seconds under a 120-second lease. This is local evidence only.
- No Linux host was connected for deployment. The build environment supplied no usable Docker daemon. The private stack, gateway Docker image, real phone pairing and live provider checks still require execution. No Cloudflare service, tunnel, hostname or billing change was made. No user deployment secret or release signing identity was provisioned here.

**Android 0.1.1 (code 2) and privacy checks**

- Ran the Phase 0 generator twice. Both runs matched 42 fixture files across 14 domains, 198 classes, 104 account methods, 14 transactor methods and 89 source references. Calendar, HR, office, tracker and 10,000 upstream rank comparisons passed.
- Fixed the three initial Detekt findings and reran the Kotlin checks. The private profile suite and FOSS debug Kotlin compilation passed. Both unsigned APKs built with R8 and release lint in 15 min 22 s on this build host. The release check verified the application ID, SDKs, entry activity, absence of debug and test flags, archive integrity, 16 KB alignment, R8 maps and all three locally built native libraries. The package ID remains io.huly.android.
- The universal distribution scan inspected the current sources, reachable Git objects and both builds. It checked 1,597 FOSS APK entries and 1,672 Play APK entries with values from a newly generated private installation. Four modified copies of the FOSS APK carrying the test address in UTF-16, the service secret, the raw public-key pin or the test CA certificate were each rejected. No real deployment values were available here. Run the exact-value scan locally on the computer hosting Huly before publishing.
- The release payload, device result, startup result and universal scanner test suites passed 19, 15, 6 and 3 cases respectively. The GitHub workflow was checked locally only. No external workflow or publication was triggered.
- Confirmed the anonymous GET /providers endpoint in pods/authProviders and the upstream account client. The installer now checks the private /_accounts/providers response after discovery and before reporting success. Three additional TLS loopback tests verified no credentials, an empty or populated list, rejection of foreign service origins and wrong versions, a 503, an unexpected redirect, malformed responses and the size limit. Repeated the seven host tests, the nginx routing test including /_accounts/providers, and the Kotlin plus Rust pairing test. All passed.
- The local signer completed first creation and a second signature with the same disposable identity. Android Build Tools independently validated both APK v2 and v3 signatures, the certificate fingerprint, alignment and every payload entry. Negative controls covered cancellation, password validation, signer dependency and APK tampering, changed identity, incomplete key state and output overwrite. The temporary signing key and test-signed build are excluded from delivery.
- Both app bundles passed their structured checks. The FOSS and Play releases contained 18 and 21 matching payloads respectively. The native input reports for 15 FOSS and 18 Play libraries matched the reviewed files byte for byte. Both Android inventories and the mobile gateway inventory matched their checked-in CycloneDX records and validated against schema 1.6.

| Local release output | Bytes | SHA-256 |
|---|---:|---|
| app-foss-release-unsigned.apk | 102,721,272 | `a55c2e1dac3fbbb95c7bee7e7cf817471148d46cf1138cd63dfb0cba3579322c` |
| app-play-release-unsigned.apk | 103,090,305 | `910203d48c428d842df7dd391c674c8c57c948356c71c066230f9738278dbf6b` |
| app-foss-release.aab | 54,780,929 | `bb0f831367e1224958895101f340f0d1ad77a64d596312923b070b4f33c4fb5c` |
| app-play-release.aab | 55,215,743 | `b30568ae22b67ec29e3c14cb08c8e31f2677397c90028d8c9ff96ec8e92e1121` |
| Sign-Huly.jar | 16,085 | `8eab27f63e4f6a6d7661034c3c81878666070c3e17bc37e4932bfb80ef63c78e` |

**Android regression and device checks**

- The collaboration script passed. The Android XML reports contain 73 suites and 309 tests with zero failures, errors or skips. The three visual suites matched 42 reference images across the six layout and language profiles. Static analysis and formatting passed. Compose reported 87 stable classes, 235 composables, 210 skippable restartable functions and zero unstable entries. Both flavors passed notification provider and widget checks. The optional test host and the default builds were checked separately. The default builds used only the custom scheme.
- Compiled and validated four baseline profile and benchmark runners and the isolated target manifests with `scripts/verify_startup.py --build-only`. This run neither recorded physical profiles nor measured cold launch on a physical device.
- Rebuilt the bridge, PDF and both app instrumentation packages. `scripts/verify_device_packages.py` verified all six application and test APKs. This validates the packaged tests. The full connected instrumentation suite for 0.1.1 still needs a run.
- The first emulator boot was stopped because of resource contention during R8. After the APK build, installed the disposable-signed 0.1.1 FOSS package on a dedicated AOSP x86_64 Android 9 software emulator. The first `am start -W` returned timeout. After an emulator restart, checked the installed package against the test-signed file by SHA-256. The second launch returned timeout as well. Android logged the first frame at 11.797 seconds. The system UI and dialer had reported stalls during boot before Huly launched. The Huly process displayed the secure server entry screen, certificate and service controls and the import action. The system file picker opened. UI Automator returned a null root while switching to Downloads. No Huly crash or ANR was logged. These timeouts remain recorded as failures.

**Isolated storage verification**

Repeated `stress-tests/verify-storage.sh` after stopping the emulator and finishing the builds. Both data sets had 100,000 rows. All nine checks passed with 100 observations each using the original limits. The first five operations used a fresh SQLCipher connection per sample. The other four reused the connection.

| Operation | p95 ms | p99 ms | Required p99 below ms |
|---|---:|---:|---:|
| issue board | 2.099 | 2.964 | 15 |
| filtered issues | 4.512 | 11.761 | 15 |
| projected issues | 1.129 | 4.953 | 15 |
| conversation | 3.801 | 9.197 | 15 |
| fts5 prefix | 16.464 | 20.881 | 25 |
| workspace prefix | 0.853 | 1.485 | 25 |
| issue prefix | 0.732 | 1.936 | 25 |
| numeric prefix | 0.676 | 1.063 | 25 |
| specific prefix | 0.886 | 1.597 | 25 |

**Final Android 9 pairing check**

After the storage run, restarted the dedicated emulator with the build processes stopped. Verified the installed APK against the SHA-256 of the temporary signed copy. The Android launch command returned OK and the system recorded 10.244 seconds to display. System UI had stalled before launch. The two earlier timeouts remain part of the record. No time limit was loosened. The UI harness now retries only unavailable accessibility trees during navigation, and recovered twice in the system picker.

UI Automator confirmed the secure window, server form and certificate controls. It selected the generated Huly-Connect.txt through Android DocumentsUI. The dialog showed the expected address and full pin. The local TLS test server saw no requests while reviewing the file or accepting it. Tapping Check server sent exactly one anonymous GET /config.json. The screen displayed the expected account address, version 0.7.426, sign-in form and the test certificate subject. The process ID stayed the same and both crash buffers were empty. No application ANR was recorded. Removed the temporary installation and stopped the emulator. The test used a loopback fixture over adb reverse, without any live credentials, Huly backend or personal server.

**Release remains on hold.** The ZIP includes the unsigned universal FOSS input, offline signer, verification files, merged source and Git history. Signing with the owner's identity, Linux deployment, live multi-server sign-in, workspace and provider integration, remaining feature parity including direct editor uploads and media, connected suites and accessibility on newer Android, physical startup and frame budgets, endurance and leak checks, and final reviews remain outstanding. No user deployment data, production identity, public repository change or Cloudflare route was created.

## 2026-12-29 · Editor images and host verification, source checkpoint

Based on commit 5ce250c. Regenerated the native bindings from locked sources with Rust 1.91.1. The three Android libhuly_uniffi.so files are byte-identical to both input and APK digests from the preceding native inventory. No Rust source changed. The host JNA/SQLCipher checks passed. All 20 private-host, live loopback TLS, runtime-policy and nginx tests passed using Docker Compose v5.8.1 for configuration rendering. Service listings in the tests were synthetic. There was no live deployment. The Android 0.1.2 build and tests were pending at this checkpoint. Keep publication on hold.

## 2026-12-29 · 0.1.2 FOSS release candidate, code 3

- Gradle 8.14.3 and JDK 21 built the optimized FOSS APK for Android 26 through target SDK 36. AAPT confirms version 0.1.2, code 3, package io.huly.android and the three target ABIs. The unsigned SHA-256 is 12267b68eb950f44f260d12c734470959015b662a7068a4366ec07b80f879f01. Platform tools were installed after the initial SDK warning.
- Rust 1.91.1 formatting and Clippy with warnings denied passed. Both locked workspace test configurations passed 101 tests each, with none ignored. The host native binding checks passed. Verified both pinned upstream archives, regenerated the fixture set twice without tracked changes and decoded 12 Rust messages in Node. Import checks matched calendar, HR, office, tracker and 10,000 rank keys.
- The 21-peer convergence run completed 2,100 edits, five disconnects and five recoveries in 10,003 ms. All 21 document trees matched. Yjs accepted all three atomic commands and preserved concurrent text. Offline replay staged 2,000 documents and 500 files with 5,169 dropped packet attempts out of 17,230, two latency spikes, four broken replies and two upload retries. No duplicates or lost operations.
- The new Android host integration ran against the compiled release bridge with real JNA, Rust TLS and SQLCipher. All three storage modes passed the negative scope check, HTTP failure and retry, download and readback, stale command rejection, file ID, description and encrypted reopen. The first test harness compilation used an incorrect property name. It was corrected to ConsumedCommand.input. The loopback servers are temporary fixtures. No live Huly deployment was used.
- Validation logic tests passed for universal distribution (3), startup (6), device packages (15) and release payloads (19). Added thirteen Android editor tests and required their full counts in verify-collaboration.sh. Android regression, emulator, Play build and full package verification were pending at this checkpoint. Physical performance and live host gates remain open.

The offline FOSS signing test passed in a disposable home. Independent Android tools validated v2/v3 signatures, certificate, 16 KiB alignment and every signed payload entry. Cancellation, password, key folder, altered APK, altered library, certificate mismatch and output collision checks passed. Reuse preserved the identity. No test signature or key is included in the distribution.

## 2026-12-29 · 0.1.2 distribution and device verification

Both optimized unsigned APKs passed scripts/release-check.sh check. Their launch activity, ABI inputs, version, manifest flags, alignment, signed-input isolation and payloads were checked. The FOSS APK was 102,725,456 bytes and the Play APK 103,094,485. The Play SHA-256 was 61c350e6066ea7bd08b57646ed880d79cff8114a4fe10c2cb9bee0c5f70c4056. The second signing run again passed the CLI and independent package checks. Only the universal unsigned FOSS input is shipped.

The payload audit checked 9,500 FOSS and 9,874 Play DEX definitions for notification provider isolation, the ART profiles and the origin of all 15 FOSS and 18 Play native files. Both app bundles passed Bundletool checks, with 18 FOSS and 21 Play payloads matched. The FOSS, Play and gateway inventories matched their tracked versions, passed CycloneDX 1.6 schema checks and contained 376, 403 and 258 components respectively with zero missing declarations. The universal scan checked 1,597 and 1,672 APK entries. Four modified copies containing a disposable server address, credential, public key pin or CA certificate were each rejected. A private instance was never included in the package or source.

The four instrumentation packages and their two debug targets passed package verification. All four baseline profile and benchmark runner variants compiled and passed the isolated target checks. This does not establish any performance result. Both host pairing and media checks also passed using the debug bridge. The 20 Linux configuration, nginx, readiness and service-policy tests passed again under Python discovery.

The first concurrent Android test run lost its Gradle daemon under resource pressure during software emulation. A test-signed copy installed on API 28 x86_64 and its on-device hash matched the signed copy. The first two activity launches failed the launch check. ActivityManager recorded display in 22.514 s and 17.108 s. System UI also stopped responding and the emulator reported a stalled CPU thread. Inspection found an empty server field, a disabled clickable connection button and the SECURE window flag. The initial post-submit UI query returned null or failed to reach idle. It did not verify rejection of the insecure test URL. The script now reads the clickable parent of the Compose label, retries missing UI trees, checks the actual input and records the activity status. A launch timeout still fails the test.

## 2026-12-29 · Corrected 0.1.2 build 4

The build 3 regression rerun completed 322 tests without failures or skips, but the separate Compose report rejected the bitmap member. The first repair hit a Kotlin code generation error in a composable initializer. The next compilation kept rendering inside the screen. The compiler then identified an unstable suspend callback. The final implementation freezes mutable input before preview and encoding and uses a stable single-method upload interface. A regression case recycles the caller's bitmap and checks the resulting upload. The version code increased to 4 to distinguish the rebuilt APK from build 3. The old checks are recorded above and their failures have not been reclassified.

On a rebooted software emulator the third build 3 launch timed out. ActivityManager recorded 11.421 seconds to display. The automated form check confirmed a blank address, a protected window, a disabled button before input, the full HTTP test URL and an enabled button after entry. UI Automator returned no usable tree after submit on the first attempts. A later UI tree contained the expected HTTPS validation message and the test URL, with no password prompt. This separate observation does not change the timed-out launch result.

The build 4 release tasks and offline signing tests passed. Both optimized APKs passed SDK checks for Android 26 minimum and target 36, application identity, launch activity and native file alignment. All three unchanged Rust libraries matched the previously reviewed bytes for their architectures. The signing tool verified the exact FOSS source APK, exercised key reuse and rejected modified inputs. Android tools independently verified v2 and v3 signatures and the signed payload. Release module Compose metrics contained zero unstable entries in 28 reports and all 212 restartable functions were skippable.

| Build 4 validation output | SHA-256 |
| --- | --- |
| FOSS APK, included unsigned | bc27f9bf6cf58f56669b911ae5da58e02febae719552f8008d635312028641a7 |
| Play APK, checked locally | 5dca63d18a98e4aa12bec8be80a8b4351c756417dfde4956e731551df8a8d46e |
| FOSS app bundle, checked locally | fdadbd7a275146edede271431a7ef170ea64df9a9dbbe03653a431f17f352579 |
| Play app bundle, checked locally | b13369e45ffb696d7e6c8524a8cc573908789e8d3183fa7ab3ddf3788580c986 |

Bundletool verified both releases with 18 and 21 matching payloads respectively. The native provenance, ART profile, R8 mapping and provider checks passed. All three CycloneDX files matched tracked inventories and passed schema checks. Distribution checks using generated private data passed on both APKs and rejected all four tampered controls. The disposable signed copy installed on API 28 and its installed SHA-256 matched the signed input. The launch command reported timeout after 12,328 ms. This is a failed smoke check on a software emulator and does not measure the required physical-device TTID.

ActivityManager recorded display of build 4 in 15.276 seconds. The installed hash matched the disposable signed copy and the script verified the secure window, blank server field and initially disabled button. The UI inspector then failed to return a tree after address entry. Cleartext rejection was observed separately on build 3 and is unverified on build 4. No emulator timing is a substitute for a physical test.

All 323 Android unit and UI tests in 76 suites passed, with zero skipped, failed or errored cases. This includes 8 image processing, 3 preview and 3 integrated picker tests. All 42 visual comparisons passed. The final scripts/verify-collaboration.sh completed successfully, including link checks, both debug APKs, ktlint, Detekt and the unmodified stability gate. It counted 89 stable classes, 238 composables and zero unstable entries. All 212 restartable functions were skippable. Both debug targets, four instrumentation APKs and four isolated profile and benchmark runners passed package checks. This build's instrumentation tests were not executed on a device.

After the emulator and builds exited, all nine storage benchmarks met the existing p99 limits. Each workload used 100 samples on a 100,000-record data set. The first five used fresh SQLCipher connections. These measurements describe the host environment.

| Operation | p95 ms | p99 ms | Strict p99 limit in ms |
| --- | ---: | ---: | ---: |
| issue board | 1.875 | 2.350 | 15 |
| filtered issues | 3.829 | 6.167 | 15 |
| projected issues | 0.870 | 1.274 | 15 |
| conversation | 2.803 | 4.766 | 15 |
| fts5 prefix | 4.460 | 10.272 | 25 |
| workspace prefix | 0.562 | 2.419 | 25 |
| issue prefix | 0.591 | 1.389 | 25 |
| numeric prefix | 0.549 | 1.377 | 25 |
| specific prefix | 0.610 | 0.857 | 25 |

A final pass reverified all six debug and instrumentation packages, the pairing parser against a local CA and pin, the compiled media bridge against each of the three storage routes and all 20 host tests. The Linux deployment, user-owned release key, real account and service integrations, physical accessibility and performance tests, complete production feature parity, long-running fault and leak tests and release review remain open. Hold publication. No remote repository, private server or Cloudflare resource was changed.

## 2026-12-29 · Universal source distribution

The development snapshot targets the huly-android branch. The production release remains on hold. This change updates the upgrade test and documentation only. App sources, dependency locks, the release APK and signing input are unchanged from build 4.

The storage migration test previously required an ancestor available in the recovery history. The source-only checkout now includes the Cargo manifest, lockfile and core-rust directory from 8e846477e1051f8d4c5291dc705e3119697ab212. All 71 regular files matched the original Git blobs. The check rejects a modified archive before extraction. The fixture has SHA-256 `883aceaa7c540fc25af9cc7041f5f5e61eb3040ac4e564dd92b423eb387ea4b2`. To reproduce it with access to the historical commit, run the following from a Linux clone with Git and GNU gzip.

```sh
git archive --format=tar 8e846477e1051f8d4c5291dc705e3119697ab212 Cargo.toml Cargo.lock core-rust | gzip -n -9 | cmp - stress-tests/fixtures/schema2-source.tar.gz
```

From a source export without Git history, `CARGO_NET_OFFLINE=true CARGO_BUILD_JOBS=2 stress-tests/verify-upgrade.sh` used a populated dependency cache and a shared build directory. The locked previous and current examples compiled. Seeding 100,000 records took 43,281 ms. Opening with the upgrade took 1,716 ms, the downgrade check took 208 ms and final verification took 4,558 ms. The downgrade was refused as required. A deliberately modified copy of the source fixture failed its integrity check.

The three universal source tests passed. The host, readiness, runtime and nginx proxy suites passed all 20 tests. A temporary installation supplied fresh deployment values for `self-host/test_distribution.py`. The source scan passed, as did the review of all 1,597 entries of the unchanged FOSS APK. Injecting the server address, deployment secret, certificate pin or CA into a separate APK copy caused rejection in all four cases. No live server, private connection file, keys or APK is part of this source distribution.

A repeat of `scripts/verify-release-launch.py` on a software Android 9 emulator confirmed the installed disposable test signature's APK hash. The launch command timed out with a wait of 15,322 ms. A System UI error dialog obscured the app during inspection. After dismissing the dialog, the empty server form appeared. The inspector again returned no hierarchy immediately after address input. The automated launch check failed. Physical performance, live deployment, production signing and the remaining build 4 gates are still open.
