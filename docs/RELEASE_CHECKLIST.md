# Release gates

Use the handoff record for the current state. Each step needs retained evidence for the final checksum.

- [ ] Confirm the owner’s package, callback domain, supported server range, trademark and distribution policy.
- [ ] Configure verified App Links and confirm domain association with the release certificate. Check callback interception, consent denial and expiry.
- [ ] Complete an independent review of the final Kotlin changes. Check merged manifest, data handling, library notices, permissions and privacy declarations.
- [ ] Run the unit, server, upstream, instrumentation, accessibility, offline and load suites after every release change. Reject unexpected skips and flaky results.
- [ ] Complete sign-in and account removal, viewer and editor workflows, forced connection loss, resume and storage-provider cancellation on physical devices. Capture the requested three end-to-end recordings.
- [ ] Qualify FCM on the final application ID if offered. Confirm token rotation, delivery with the app closed, notification routing and unregister after revocation.
- [ ] Inspect R8 output, measure cold start, jank, memory and energy, and run install and upgrade tests over all supported OS and form-factor targets.
- [ ] Build with the production signing service. Never copy a private key into source or an evidence archive. Run apksigner verify --verbose --print-certs, zipalign -c and SHA-256 before and after installation.
- [ ] Confirm the final rollout and rollback plans with the owner before production distribution.

## Personal space

- [ ] Verify sign-in, refresh rotation, app restart, revocation and logout using a confirmed test account on a hosted project.
- [ ] Verify note conflicts across devices and byte-for-byte file upload, download, provider cancellation and deletion on Android.
- [ ] Confirm private profile import and account removal on a physical device.
- [ ] Review the exact export for embedded endpoints, credentials, deployment history and identifying screenshots.

## Prior 0.4.0 results

The following work is complete for the private test certificate and provisional application ID. Each item needs fresh evidence for the final distribution artifact.

- [x] Build the development APK, external test tools and R8-optimized APK. Archive the unsigned bytes, baseline profile information and mapping privately.
- [x] Verify the temporary signature, ZIP alignment, release manifest and network policy. Match the optimized APK digest on each installed guest.
- [x] Run both unit-test variants, both lint variants, isolated client checks, upstream SQLite and PostgreSQL tests, native Live tests and the local gateway tests. Retain lint warnings, original skips and reruns.
- [x] Exercise the signed-in debug client on Android 11. Record synthetic consent, the customized workspace and the appearance controls. Check incoming changes, task edits, file round trip, offline retry and sign-out.
- [x] Exercise the release login screen and studio on Android 9 and 12, including cleartext denial, rotation and text scaling. Keep the frame results, rejected actions and retries in the review.

The open items at the top of this document control public distribution. Neither a test-signed APK nor a successful retry authorizes publication. See [the build record](../TASK_STATE.md) for the scope and failures.
