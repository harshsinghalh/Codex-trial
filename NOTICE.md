# Third-party notices

This project uses [Vosk](https://github.com/alphacep/vosk-api) by Alpha Cephei. Vosk Java 0.3.45, Vosk Android 0.3.47 and the [small US English model 0.15](https://alphacephei.com/vosk/models) are distributed under [Apache 2.0](https://www.apache.org/licenses/LICENSE-2.0). The build packages the unmodified acoustic model and limits desktop native library resources to Windows. The model is downloaded from https://alphacephei.com/vosk/models/vosk-model-small-en-us-0.15.zip.

[JNA 5.13.0](https://github.com/java-native-access/jna/tree/5.13.0) is used under Apache 2.0. Windows uses [JSON-java 20240303](https://github.com/stleary/JSON-java/tree/20240303) under its public domain dedication. A Java 17 runtime from [Eclipse Temurin](https://adoptium.net/temurin/releases/?version=17) is included in the Windows installer with its own license files under runtime/legal. OpenJDK is licensed under GPLv2 with the Classpath Exception. The installer uses [Inno Setup](https://jrsoftware.org/isinfo.php).

The test suite uses Alpha Cephei's English test recording from the Vosk repository. The recording is used only during builds.
