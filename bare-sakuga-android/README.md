# Bare Browser x Sakuga (Android) - experimental native build

This folder contains a **native Chromium Android source-overlay bundle**, not an APK. The source overlays target [BareBrowser/bare-browser](https://github.com/BareBrowser/bare-browser) **v2.0.10**, Chromium commit `52bdd21723d5db0c9ab11716d38feac74828cf84`.

## Two intended editions

- **Liquid Glass + Sakuga**: Android package `io.github.harshsinghalh.bareglass`.
- **Original Sakuga**: Android package `io.github.harshsinghalh.baresakuga`.

The bundle preserves Bare's Chromium engine, uBlock extension and browser features. It adds native toolbar press reactions, limited drag reordering of existing preview slots, two material treatments and accepted-pull refresh effects. **Full 30-component native Sakuga integration and genuine sampled backdrop refraction are not finished.** Original web Sakuga components remain an optional extension elsewhere in the full v0.5 source ZIP.

## Build status - NOT COMPILED

The archive `native-build-source.tar.gz` is a pinned **source-only** build handoff, SHA-256:
`9380e78ff5f84ab842ac90d2dbbcd1aa1deb14939478557a4a0b6e37af44f4c4`.

The workflow's `source-checks` job runs on an ordinary GitHub runner. The **real APK build** requires a trusted self-hosted Linux x64 runner labeled `bare-chromium-builder`, with **at least 32 GiB RAM, 100 GiB disk free**, Chromium prerequisites, and access to upstream sources. Unless such a runner is attached, the `apk-build` job will remain queued; **no APK is produced**. The workflow never fabricates APKs.

Build-script outputs, only after both actual builds pass:

- `Bare-Glass-Sakuga-arm64-v8a-development.apk`
- `Bare-Original-Sakuga-arm64-v8a-development.apk`

Both additionally require physical Android 13/ColorOS 13 startup and browsing tests before release. Do not install these as updates to official Bare: each edition has its own package ID and signing identity.

The branch is isolated from `main` in the existing `harshsinghalh/Codex-trial` repository; it is an experimental handoff, **not** a replacement for that unrelated repository's project. See the archive README and `scripts/build-two-apks.sh` for full instructions.
