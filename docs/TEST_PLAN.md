# Reproduction and test plan

Use a new empty working directory for each test organization. Never point the synthetic fixture at a personal account. The API process binds only to loopback. Keep the temporary command directory private because it holds short-lived OAuth values while the test runs. Delete the temporary directory after the fixture exits.

## JVM and server

Use JDK 21 and Android SDK 36. Run the unit tests first to generate the test classpath. For server tests, use Node 24.24.0 and pnpm 12.29.0 in the pinned Open Workspace checkout. Set APP to the Android repository root and SERVER to the extracted server root.

```sh
set -eu
cd "$APP"
./gradlew :app:testDebugUnitTest :app:assembleDebug :app:assembleDebugAndroidTest :app:lintDebug
cd "$SERVER"
pnpm install --frozen-lockfile --ignore-scripts
node scripts/features.mjs --install
node scripts/modules.mjs --server
export WORKSPACE_LOCAL_RECORDER=off
export FIXTURE="$(mktemp -d)"
cd "$FIXTURE"
node --experimental-strip-types "$APP/tools/fixture.mjs" "$SERVER"
```

Wait for the disposable server to report ready. Run the next commands in a second shell with the same APP and FIXTURE paths.

```sh
cd "$APP"
java -cp "$(cat app/build/integration/classpath.txt)" io.openworkspace.android.Integration "$FIXTURE"
printf 'stop\n' > "$FIXTURE/fixture.in"
```

The fixture uses actual upstream authorization and consent routes with its synthetic owner. It seeds a viewer grant, a private document, a folder, a two-person room and additional module records. It confirms the second user cannot access the private editor. The JVM runner uses the app’s requests, session, live and transfer code. It checks server readback, delegated chat approval, synthetic notification registration and removal, a 5 MiB plus three-byte interrupted upload, a matching download and an independent session event. Browser UI, Android Keystore and Android content providers are outside the JVM runner.

## Upstream regression checks

Run from SERVER with an isolated PostgreSQL instance. WORKSPACE_TEST_DATABASE_URL must refer to a disposable service on which the test user can create and drop temporary databases. The embedded Linux PostgreSQL package normally needs its scripts/hydrate-symlinks.js postinstall step if package scripts were disabled. This run used PostgreSQL 18.7 listening on loopback with unix_socket_directories empty and io_method set to sync. No production database was contacted.

```sh
node --experimental-strip-types --test --test-concurrency=1 apps/api/src/drive-search.test.ts apps/api/src/embedding-app.test.ts apps/api/src/live.test.ts apps/api/src/notifications.test.ts apps/api/src/uploads.test.ts
cargo build --locked --manifest-path engines/Cargo.toml --example live_gateway
CHAT_LOAD_NATIVE="$PWD/engines/target/debug/examples/live_gateway" node --experimental-strip-types --test --test-concurrency=1 apps/api/src/live.test.ts
```

Use the evidence index for actual run outcomes. These commands are a reproduction plan, not a statement that every check passed.

## Device checks

Use a clean emulator with the debug build and the fixture running. Install the two APKs produced together. Do not run this runner against a signed-in account.

```sh
adb reverse tcp:4999 tcp:4999
adb install -r app/build/outputs/apk/debug/app-debug.apk
adb install -r app/build/outputs/apk/androidTest/debug/app-debug-androidTest.apk
adb shell am instrument -w io.openworkspace.android.debug.test/io.openworkspace.android.Journeys
```

The instrumentation runner checks the actual rendered connection screen, appearance and Back, rejection of insecure HTTP, and loopback discovery. Success requires an explicit PASS bundle. Separately check login through a real browser on HTTPS, cancel and replay, restoration after process death, account isolation, directory sharing, WorkManager restart, empty inputs, and all save and close paths with a deployed editor. Capture authorized footage of sign-in, document edit and recovery after connection loss with synthetic data. Verify TalkBack, 200% type, RTL, resizing, hardware keyboards, reduced effects and large-screen navigation. Measure start, scrolling, network use, memory and energy on supported physical devices. Do not infer performance from software emulation.

## Automated synthetic journeys

Use a second fresh disposable server for Android UI tests. Do not run the JVM suite against it at the same time. Export FIXTURE to point at that server’s working directory. From the Android project with both APKs installed on the selected emulator, run the commands in this order.

```sh
tools/android-test.sh start evidence
tools/android-test.sh signed evidence
tools/android-test.sh resume evidence
```

The signed test creates the PKCE attempt in the test process. The test host transfers a one-use request and callback through the debuggable sandbox using adb run-as. The loopback fixture consents as a synthetic owner through the actual upstream API. The main application receives the callback and performs the exchange. This approach does not exercise the browser or prove a deployed redirect. The runner then checks the authorized home, nested folder, task creation and draft recovery. The resume pass assumes the same disposable server and active grant. Remove the test package and account after testing. No fixture endpoint or synthetic user is present in production application code.

The server suite also checks viewer rejection with the file owner, approval of a calendar action, optimistic task conflicts, chat search, thread replies and reactions, empty Unicode-named uploads, cancellation and workspace-bound lookup. Decisions are exercised only by the isolated test fixture.

## Optimized build

Run `./gradlew :app:assembleRelease :app:lintRelease :app:testReleaseUnitTest` before the local verification in [TINYDROID.md](TINYDROID.md). Release unit tests exercise the release source set on a JVM. They do not drive R8-optimized Android screens.

## Additional regression jobs

The integration runner uses a new organization on each invocation. It checks pending task decisions, nested steps, task updates and filters, reusing a key on six sequential creates, the owner approval boundary on deletion, WebSocket cursor recovery and a separate reader pool. That pool uses a disposable task, 16 calls with one mutation key and 192 read operations with eight workers. Only a single committed task with the expected title is acceptable. An in-flight conflict remains a conflict. Timings include the local test server and concurrent test load.

Run the additional unmodified upstream tests on the dedicated database in a separate invocation. Keep the same pinned Node version. The Android workflow and limitations are in [TINYDROID.md](TINYDROID.md).

```sh
node --experimental-strip-types --test --test-concurrency=1 apps/api/src/embedding.test.ts apps/api/src/live-authority.test.ts apps/api/src/office-doc-drafts.test.ts apps/api/src/todos.test.ts
```

## Added checks in 0.4.0

The [device driver](../tools/deviceqa/README.md) runs outside the optimized app. The [device matrix](DEVICE_MATRIX.md) separates release and debug coverage. For the additional upstream cases, use the isolated database described earlier. Run the local stub provider only on an isolated machine. Use the live transport from the same pinned checkout. The native live checks are conditional in the upstream suite. Run the second command group even if the first exits successfully.

```sh
node --experimental-strip-types --test --test-concurrency=1 apps/api/src/{notification-worker,personal-notifications,live,identity-signin-oauth-audit}.test.ts
cargo build --locked --manifest-path engines/Cargo.toml --example live_gateway
CHAT_LOAD_NATIVE="$PWD/engines/target/debug/examples/live_gateway" node --experimental-strip-types --test --test-concurrency=1 apps/api/src/live.test.ts
```
