# Release dependency inventories

Each CycloneDX 1.6 file is a flat component inventory for one build target. The Android inventories combine the normal Cargo dependency trees for the three supported architectures with external artifacts resolved on each release runtime classpath and the two packaged font files. The gateway inventory uses the normal Cargo tree for Linux x86_64. The application is identified separately in metadata.

| Inventory | Local Rust packages | Registry crates | Maven artifacts | Fonts | Total components |
| --- | ---: | ---: | ---: | ---: | ---: |
| huly-foss.cdx.json | 9 | 221 | 144 | 2 | 376 |
| huly-play.cdx.json | 9 | 221 | 171 | 2 | 403 |
| huly-mobile-gateway.cdx.json | 2 | 256 | 0 | 0 | 258 |

Run `scripts/verify-inventory.sh` from the root after the native build. Use Python 3.11 or later with jsonschema 4.22 or later and referencing installed. The validator fetches three checksum-pinned schemas into target/inventory/schemas on first use. A missing declaration, ambiguous package identity, checksum failure, unexpected FOSS provider, schema error or difference from the reviewed files fails verification.

To review a dependency change, run the following before updating the tracked files.

```sh
(cd android && ./gradlew --console=plain -I ../scripts/inventory.gradle :app:releaseInventory)
python3 scripts/build-inventory.py --require-declarations
python3 scripts/validate-inventory.py target/inventory/*.cdx.json
for file in target/inventory/*.cdx.json; do
    diff -u "verification/components/${file##*/}" "$file"
done
```

## Evidence and boundaries

- Registry crate hashes come from the locked package archives. License names preserve Cargo metadata. Local crates must declare EPL-2.0. The script checks the repository license heading and font notices.
- Maven hashes cover the actual resolved bytes. Each entry records its artifact filename and the source of its license declaration. Six components inherit their parent POM licenses. For the Rust platform verifier, the AAR digest must match the file in the locked Android support crate. Identical records reached through multiple dependency paths collapse to one entry. Conflicting records fail.
- The inventories describe build inputs. They may include code removed by R8 or conditional compilation. They do not enumerate the operating system, container base image, full build toolchain, transitive code vendored inside third-party binaries or every generated file. The product version is the Android default configuration or gateway package version.
- A declaration documents what a dependency reports. Compatibility review, third-party distribution obligations and final binary provenance remain release gates. Inspect bundled codecs, native libraries, platform-specific provider terms and the image separately before distribution.

## Native binaries in release packages

Run `python3 scripts/verify-release-payload.py --bundles` after building the APKs and bundles, in the same environment that resolved Gradle dependencies. Use Python 3.11 or newer and point ANDROID_NDK_HOME to r29. This reads the tracked CycloneDX files, locates each AAR in the Gradle cache or the local Rust verifier repository and checks its SHA-256 digest before opening it. It compares the three selected ABIs with the locally built JNI outputs and all corresponding AAR libraries. The only allowed change to a third-party input is the exact result of the NDK's `llvm-strip --strip-unneeded`. The local engine must match the NDK build output byte for byte.

Reports under target/native-provenance record the source, operation and before/after hashes for every packaged shared library. The [FOSS](../native/foss.json) and [Play](../native/play.json) reports in source control describe the unsigned builds from 27 December 2026. These are historical evidence. A subsequent local compilation may have a different engine hash. Review new results against the current build inputs. This check does not inspect the source code or licensing of libraries statically linked into a third-party binary.
