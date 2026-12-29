# Optional Huly mobile gateway

The Android app discovers the gateway only when the operator adds `MOBILE_GATEWAY_URL` to the front server's `/config.json`. It must be an HTTPS URL on the same origin as the selected front. Without it, users can enable battery-aware periodic checks. Foreground synchronization and direct file access remain independent.

```mermaid
flowchart TD
    A[Huly transaction topic] --> B[Gateway consumer]
    B --> C[Encrypted delivery queue]
    C --> D[FCM or UnifiedPush]
    D --> E[Android device key]
    E --> F[Live inbox check]
    F --> G[Private notification]
    G --> H[Authenticated reply]
    H --> I[Transactor]
```

The gateway sees transaction contents. Each device receives a separate X25519 and AES-256-GCM envelope. Relays can observe routing information, sizes and timing. They receive only a version, device digest and ciphertext as application data. The app rechecks the owner and unread state from the selected workspace before displaying content. Enabling app lock hides message text and removes the reply action. A reply is sent once with the user's selected workspace token. If delivery is uncertain, check the conversation before resending.

## Run the checks

On Linux install Rust 1.91.1, CMake, C and C++ build tools, pkg-config, OpenSSL headers and CLI, Perl, zlib headers, Python 3, Docker Engine with Compose, and the host Kotlin and JNA prerequisites in the repository README. Put the Redpanda 24.3.6 rpk executable on PATH. From the repository root, point `GATEWAY_TEST_BROKER` at a **disposable** broker on the host. The script creates and deletes isolated topics. Use a host with port 8877 free.

```sh
export GATEWAY_TEST_BROKER=127.0.0.1:19092
export JNA_JAR=/opt/jna-5.17.0.jar
scripts/verify-gateway.sh
```

For the smaller suite, run `cargo test --locked --manifest-path backend-mobile-gateway/Cargo.toml`. It uses an in-process Kafka test cluster, local HTTP and TLS WebSocket servers, and generated credentials. An intentional wrong-key test produces SQLCipher diagnostics. The full check exercises a real broker, both relay formats, the optimized gateway with the Kotlin host bridge, and a Docker build and startup probe. No command publishes an image or app.

### Redpanda to Android

The Android workflow runs a second integration test after the four on-device suites. For the same test with a disposable local Redpanda container, first build the native libraries, both debug apps and their test packages as described in the root README. Run from the repository root with KVM, the Android 35 default x86_64 image and port 19092 available.

```sh
export CARGO_TARGET_DIR="$PWD/target"
cargo build --locked --release --manifest-path backend-mobile-gateway/Cargo.toml
scripts/with-redpanda.sh scripts/verify-emulator.sh --gateway
```

With a separate disposable broker, set `GATEWAY_TEST_BROKER` and put the matching `rpk` on PATH. On an already booted clean AVD the integration alone is `python3 scripts/check-gateway.py --serial emulator-5554`. Supply the actual AVD serial. The harness installs and removes the bridge test package. The host JVM path remains available without the serial.

The first Android process returns its public registration to the host driver. The driver registers that device with the optimized gateway and produces a synthetic mention. A loopback UnifiedPush relay captures the delivered envelope. The driver checks for unintended plaintext and passes the encrypted frame to a new Android process through ADB. The test uses Keystore to reopen its SQLCipher store, invokes the packaged native engine, rotates its registration and requires rejection of the previous frame. The driver verifies the decrypted test fields and inbox link, then revokes the registration and deletes the test topic. The relay and ADB leg do not exercise Android background dispatch or an external push distributor.

## Self-host configuration

The overlay is designed to merge with the Compose project from the pinned huly-selfhost checkout. Its example configuration is for a different platform release. Use an existing, tested v0.7.426 deployment and its actual environment. The companion requires access to the service's JWT signing secret and transaction stream. Treat it as part of that trusted server.

1. Create a dedicated secret directory outside the checkout. Grant read access only to the operator and container UID 10001. Put the exact Huly server SECRET in `huly-secret` (at least 32 bytes). Generate `registry.key` once with `openssl rand 32 > registry.key` under a restrictive umask. Preserve the binary key separately from backups of the SQLCipher registry. Losing it requires device registration again.
2. Set `MOBILE_SOURCE` to the absolute source root and `MOBILE_SECRETS` to the absolute secret directory. Set `HULY_FRONT_URL` to the public HTTPS front and `HULY_TRANSACTOR_URL` to the corresponding WSS endpoint including its path. For a private Transactor CA use `HULY_CA_FILE` with a path inside the container's /run/huly-mobile directory.
3. Choose at least one delivery option below. Keep bearer credentials out of Compose environment variables and source control.
4. Verify the broker, topic and consumer group. The defaults are `redpanda:9092`, `tx` and `huly-mobile-gateway`. Override with `KAFKA_BROKERS`, `KAFKA_TOPIC` and `KAFKA_GROUP`. Set `KAFKA_CA_FILE` for a TLS listener. The client supports plaintext on the private network or TLS, without SASL. Use one gateway instance per registry. The gateway commits offsets only after local delivery persistence and rejects malformed records. The topic must carry committed transaction JSON with a workspace UUID header or key.
5. Set HULY_COMPOSE and HULY_ENV to the absolute paths of your self-host Compose file and its environment file. Use the existing Compose project name. Validate before deploying.

```sh
docker compose --env-file "$HULY_ENV" -f "$HULY_COMPOSE" \
  -f "$MOBILE_SOURCE/docker-compose.mobile-overlay.yml" config --quiet
docker compose --env-file "$HULY_ENV" -f "$HULY_COMPOSE" \
  -f "$MOBILE_SOURCE/docker-compose.mobile-overlay.yml" up -d --build mobile-gateway
curl -fsS "http://127.0.0.1:${MOBILE_PORT:-8877}/healthz"
```

The health route checks process liveness. Monitor Kafka consumer lag, disk usage and delivery separately. Proxy the mobile URL prefix to this loopback listener or to mobile-gateway port 8877 on huly_net. Strip the prefix, preserve Authorization, use TLS, apply rate limits and disable logging of tokens and request bodies. Add the resulting public URL to the front configuration. Leave the gateway setting absent until the live integration checks pass.

### Delivery options

- For UnifiedPush set `UNIFIEDPUSH_PREFIX` to an exact HTTPS distributor prefix ending in a slash. Endpoints must match its origin and path, without queries, redirects or credentials. The FOSS app requires a default distributor.
- For FCM set `FCM_SEND_URL` to the project's HTTPS HTTP v1 messages endpoint. Supply an externally refreshed OAuth access token in `fcm-token`. Replace it atomically before expiry. The gateway reads it per send. Build the Play flavor with the matching client identifiers as Gradle properties `google_app_id`, `gcm_defaultSenderId`, `google_api_key` and `project_id`. All four must be supplied together. Firebase Messaging auto-initialization is disabled. No service-account file belongs in the app.
- In Android, open the workspace sidebar, enable inbox checks, grant notification permission and choose **Set up encrypted push**. Enabling checks alone does not register a relay. WorkManager timing depends on system scheduling. The poll requests the newest unread item and keeps a bounded history of digests. Use the Inbox for the complete list.
- Registration leases last at most seven days and never outlive a supplied JWT expiration. The device renews when less than a day remains. Turning alerts off while online attempts immediate revocation. Local key removal also works offline, with any remaining server lease expiring later.
- A notification has a one-day delivery window starting at the earlier of the broker timestamp and gateway receipt. If the timestamp is missing, the window starts at receipt. Keep the broker and gateway clocks synchronized. An expired record produces no new delivery.
- Every send requests only the whole seconds left in that window or in the current device lease, whichever is shorter. This applies to FCM `android.ttl` and the UnifiedPush `TTL` header. A retry or restart preserves the original deadline. A timed-out notice leaves the registration available for later messages. A provider that already accepted a message controls its eventual delivery.

### HTTP surface

All v1 routes require a signed Huly workspace bearer token. The account and workspace are derived from the credential. Delegated grants are excluded.

| Method and path | Input | Result |
| --- | --- | --- |
| POST /v1/devices/register | JSON fields provider, endpoint and publicKey | Device id and expiresAt in Unix seconds |
| DELETE /v1/devices/{id} | Device identifier | 204 for a revoked registration |
| POST /v1/reply | JSON fields notificationId and text | Created record id after an acknowledged write |
| GET /v1/thumbnail | Query fields origin, blob, size and format | WebP or AVIF image with X-BlurHash |

For optional thumbnails, set both `HULYLAKE_ORIGIN` and `HULYLAKE_IP` to a dedicated internal service origin and its fixed private address. Use TLS on untrusted networks. Only the exact configured origin is accepted. The handler constructs the path under /api with the authenticated workspace and one validated blob id. It follows no redirects. Output size is 16 to 512 pixels. Leave both settings absent to disable the route. The Android app still uses direct media access.

## Remaining acceptance work

See the root build log before any deployment. Loopback tests cannot establish compatibility with a live tenant, production push providers, real Android background limits or device performance. Test opt-in, rotation, lock-screen privacy, replies, revocation and standalone operation on each distribution before release.
