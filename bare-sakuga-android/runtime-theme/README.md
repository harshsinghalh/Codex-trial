# Single-APK runtime style + native motion (experimental)

One independently signed ARM64 Bare Browser 2.0.10 binary retrofit. The browser engine, manifest and all non-DEX/non-signature entries remain identical to the SHA-256-pinned official release.

- Settings > Appearance > UI style selects Original Sakuga or Liquid Glass Sakuga, independently of light/dark appearance.
- Both share native toolbar anticipation, squash and rebound plus the animated segmented choice.
- The real SwipeRefreshLayout receives a single-contour narrowing waist during a physical pull, plus tapered liquid jets and droplets only after Bare's accepted refresh transition. Original reload and page movement remain authoritative.
- Long-press configurable buttons in Settings > Appearance > Address bar & toolbar preview, then drag onto another configurable button. Full layout slots 0, 1 and 3; minimal layout slots 0 and 3. Original tap-to-assign remains available. Target brackets, lifted drag shadow, and short mecha-lock landing. Uses the exact validated Bare action/key/write APIs and invalidates Bare's layout cache. Fixed menu, new-tab, address shortcut and hidden/unavailable views are excluded.
- Bounded effects, cached paths and paints, no idle animation requests, reduced-motion support.

The source is a focused native retrofit, **not** a full ground-up Chromium build or original 30-component Sakuga port. Glass is a translucent optical material, not true backdrop refraction. Only applicable implemented controls animate; tab management, all settings components, and full motion coverage remain unfinished. No claim of device-proven performance. Physical ColorOS 13 testing is still outstanding. The API 33 emulator lacked ARM translation; the API 35 translated emulator failed to launch even official Bare, so neither established a full browser runtime verdict.

Official package ID is preserved, with an independent ephemeral development certificate. Cannot update official Bare or earlier independently signed builds. Do not uninstall official Bare without backing up browser data. Use an isolated test device/profile.

Original Sakuga MIT source: https://github.com/finktheartist/sakuga-vfx/tree/7528b254aad27dbb60273ad37961457139da6680 . License in SAKUGA-LICENSE.txt. Bare source: https://github.com/BareBrowser/bare-browser/tree/v2.0.10 .
