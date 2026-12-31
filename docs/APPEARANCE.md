# Appearance on Android

Open Settings and choose **Style studio**. You can use it before connecting to a workspace. Changes apply immediately, including to the sample bar. Reset asks for confirmation and affects display preferences only.

## What you can change

- **Style** offers eight preset accents and six-digit hex entry. The selected button and tab choose light or dark text from the color's relative luminance. Choose Light Sky, Midnight Aurora, Pitch Black or device theme switching. Adjust card corners from 8 to 32 dp and pick Frosted, Solid or Outlined. Android's system font, reduced transparency and higher contrast are available.
- **Bar** offers Liquid glass, Frosted and Solid. Try compact, regular and tall heights. Change the margins, labels, drag selection, haptics, blur, lens strength and edge glow. Home and Apps are fixed. Tap a middle slot and a destination to pin it. Choosing another pinned app swaps them. The signed-in bar filters unavailable areas and falls back to supported defaults. Viewing settings does not grant server permissions.
- **Effects** offers original hand-drawn Sakura petals and blossoms, snow and stars. Choose a count from 6 to 36 and a speed. Limit decorations to Home and sign-in, or switch them off. Calm freezes movement. Normal, Bouncy and Jelly affect press and selection motion. The Office editor stays clear.
- **Lite mode** disables moving effects, blur, lens and spring motion. Android Battery Saver also activates this behavior. Higher contrast turns off glass and seasonal effects. The saved style returns when the override ends.

## Rendering and privacy

The app composites a clipped portion of its own content with a blur and lens scale on Android 12 and newer. This is a local magnification effect with an animated selection pill. Older versions draw a tinted gradient with a rim and no backdrop blur. The renderer never requests a screen capture or stores screen contents. The wide layout uses a navigation rail. At large text sizes the compact bar keeps accessible names and uses icons. Tab positions account for RTL and the drag ends only on release.

The seasonal renderer draws in a separate graphics layer. It reuses the same seeds and path, reads time at draw time, and stops the frame loop outside the resumed lifecycle. Display preferences are local, separate from workspace credentials. Old theme, font, contrast, transparency and motion values are retained. Invalid preferences fall back individually.

## Design reference

I inspected the [MeeTube v3.9.5 release](https://github.com/yashoncode/meetube/releases/tag/v3.9.5), including the universal APK. The package reported io.yash.meetube, version code 30905 and version name 3.9.5 Epic. SHA-256 was a39e2c615e88396064128fb3e3c551f5a3e2fb168ca50196ae00272312a1c2ef, matching the release asset digest. The evidence includes a list of relevant resource identifiers. The navigation, animation and settings implementations are original Kotlin and Compose code. No MeeTube binaries, assets, source files or YouTube services are included.

Video playback, feed filters, player panels and account controls were excluded because they do not apply to this workspace client. The visual reference does not establish device performance. See TASK_STATE.md for observed test results.
