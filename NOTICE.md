# Third-party notices

This project uses [Vosk](https://github.com/alphacep/vosk-api) by Alpha Cephei. Vosk Java 0.3.45, Vosk Android 0.3.47 and the [small US English model 0.15](https://alphacephei.com/vosk/models) are distributed under [Apache 2.0](https://www.apache.org/licenses/LICENSE-2.0). The build packages the unmodified acoustic model and limits desktop native library resources to Windows. The model is downloaded from https://alphacephei.com/vosk/models/vosk-model-small-en-us-0.15.zip.

[JNA 5.13.0](https://github.com/java-native-access/jna/tree/5.13.0) is used under Apache 2.0. Windows uses [JSON-java 20240303](https://github.com/stleary/JSON-java/tree/20240303) under its public domain dedication. A Java 17 runtime from [Eclipse Temurin](https://adoptium.net/temurin/releases/?version=17) is included in the Windows installer with its own license files under runtime/legal. OpenJDK is licensed under GPLv2 with the Classpath Exception. The installer uses [Inno Setup](https://jrsoftware.org/isinfo.php).

The test suite uses Alpha Cephei's English test recording from the Vosk repository. The recording is used only during builds.


## Speech regression tests

The test runner uses [Piper](https://github.com/OHF-Voice/piper1-gpl) with the [en_US-lessac-medium voice](https://huggingface.co/rhasspy/piper-voices/tree/main/en/en_US/lessac/medium) to synthesize short sentences locally. The ten human pronunciations are from Wikimedia Commons. Each linked file page lists the recording's contributors and license.

- [En-us-fuck.ogg](https://commons.wikimedia.org/wiki/File:En-us-fuck.ogg)
- [En-us-shit.ogg](https://commons.wikimedia.org/wiki/File:En-us-shit.ogg)
- [En-us-damn.ogg](https://commons.wikimedia.org/wiki/File:En-us-damn.ogg)
- [En-us-hell.ogg](https://commons.wikimedia.org/wiki/File:En-us-hell.ogg)
- [En-us-bitch.ogg](https://commons.wikimedia.org/wiki/File:En-us-bitch.ogg)
- [En-uk-bastard.ogg](https://commons.wikimedia.org/wiki/File:En-uk-bastard.ogg)
- [En-us-asshole.ogg](https://commons.wikimedia.org/wiki/File:En-us-asshole.ogg)
- [En-us-bullshit.ogg](https://commons.wikimedia.org/wiki/File:En-us-bullshit.ogg)
- [En-us-crap.ogg](https://commons.wikimedia.org/wiki/File:En-us-crap.ogg)
- [En-us-fucking.ogg](https://commons.wikimedia.org/wiki/File:En-us-fucking.ogg)

The test audio, speech synthesis model and virtual audio drivers are excluded from both distributed packages.
