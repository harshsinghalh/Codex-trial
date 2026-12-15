# Single APK runtime UI style - experimental integration

Target: official SHA256-pinned Bare Browser 2.0.10 ARM64, preserving the Chromium engine and existing browser actions. A real native preference is inserted into Settings > Appearance > UI style. Choices: Original Sakuga and Liquid Glass Sakuga. The existing Bare light/dark/system setting is independent. Choice persists in an app-private SharedPreferences file and invalidates live native toolbar views. This is one package, not two variants.

The native segmented selector follows the pinned Sakuga segmented source's launch/72ms dash/172ms brake/375ms lock choreography. The existing native bottom toolbar and menu receive the same bounded press/release effects in both styles. No new permissions, network endpoint, WebView, or replacement browser.

Source reference: https://github.com/finktheartist/sakuga-vfx/tree/7528b254aad27dbb60273ad37961457139da6680 (MIT, Justin Finkelman). Native translation is not the complete original JS rendering. No claim of full 30-component coverage, true sampled refraction, complete ground-up browser chrome, or device-verified frame times. The full Chromium source-build route remains separate.

Both runtime modes use the official browser package ID org.barebrowser and an independent development certificate. This experimental build cannot update official Bare or previous separately signed test APKs. Do not uninstall official Bare without backing up data. Use a separate test device. ColorOS 13 startup/browsing must still be physically tested.
