# Bare Sakuga dual-style native retrofit: optics and component library

One independently signed, ARM64 Bare 2.0.10 experimental retrofit. It is not an official Bare release or a complete ground-up Chromium rebuild.

- Both persistent UI styles, independent light/dark appearance, real native toolbar and menu buttons, liquid refresh, local toolbar drag/reorder.
- Component-specific native feedback hooks for the actual preference holder, toggle/checkbox/radio/seekbar/input state changes, native tab card press/selection, address field focus, swipe slider and progress bar.
- Actual sampled rounded-lens optics, AGSL on supported Android 13+ hardware, bounded 96x64 CPU pixel-warp fallback. Refraction on the actual selector rail; live browser sample only during a physical press where the control overlaps its own visible non-secure Chromium compositor SurfaceView. Elsewhere a matte optical fallback, not invented refraction. No new permissions, persistent webpage imagery, or network.
- Settings > Appearance > Sakuga motion library: all 30 original scripts copied verbatim from the pinned Sakuga MIT source and all 30 interactive example pages with material/night token overrides. One offline example active at a time. No native JS command bridge. This is a reference library, not a claim that all original web widgets have become native browser controls.
- Build gates include source pin, original component registry and exact hashes, four-mode desktop interaction stress, DEX/API inventory, APK signing and unchanged upstream engine/manifest/non-DEX entries except explicit new assets. Android 13 helper tests use a disposable test APK with synthetic content, not the full ARM browser.

The native motion hooks are adaptations, not a pixel-identical port of the entire original Sakuga library. Full browser runtime on ColorOS 13, device frame timing and complete UI-wide refraction remain unverified. Controls with no eligible safe backdrop must not capture unrelated content. Browser package ID is preserved; independent ephemeral test certificate prevents updating official Bare or earlier independently signed builds.

Bare license: BARE-LICENSE.txt. Sakuga MIT license: SAKUGA-LICENSE.txt and original LICENSE in packaged assets. Original repo pin 7528b254aad27dbb60273ad37961457139da6680.
