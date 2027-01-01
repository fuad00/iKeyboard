# On-device speech recognition

## Runtime and files

The only local ASR model is [alesha-pro/TinyASR-RU-IT v2](https://huggingface.co/alesha-pro/TinyASR-RU-IT/tree/f485418f3326d2b9c07fa233f4f529b9678b3b40). The APK contains the complete model. The app has no Internet permission. An external voice keyboard remains an explicit user choice.

| Artifact | Bytes | SHA-256 |
| --- | ---: | --- |
| en-ru-uk.tzf.gz | 33390946 | 958637b6342deec87e18c991a19368440772367447c94f438f2d05c27f0515cf |
| assets/speech/tinyasr-ru-it.tzf | 38257705 | 4edfacbfdcdc84450510b517172ef2244b6e1562eb85afbcb9e7c2ba3f05c8a8 |

The Gradle task `prepareSpeechAssets` runs [scripts/tinyasr.py](../scripts/tinyasr.py) on the build machine. It checks the downloaded archive before decompression, verifies the unpacked weights and places them in the generated assets directory. Both .tzf and .onnx are stored uncompressed. The JNI loader uses Android AssetManager and the TinyASR memory API directly. No model is downloaded, extracted or imported on the phone. Removing obsolete private files from earlier versions requires confirmation.

The APK contains the [TinyASR runtime](https://github.com/dkaraush/tinyasr/tree/82df8aaa266baacd80f54f80459028dd24e55b31) and its Silero voice activity detector. The vendored Cargo manifest, LICENSE, src/ and include/tinyasr.h are unchanged. Cargo.lock was generated offline. The VAD asset is the decompressed models/silero_vad.onnx.gz from that same revision. No additional recognition or language detection model is loaded.

## Streaming

The keyboard snapshots the language and vocabulary settings at the start. Russian with English terms uses the ru code. The Kotlin engine mutex protects the native model for the recording. Each native session receives fresh 16 kHz mono float PCM in blocks of up to 160 ms. VAD and end-of-turn decisions run inside TinyASR. Its full-context passes use beam width 4. With vocabulary help enabled, preferred terms are passed as local context. Exact spelling and alias corrections run separately.

[TinyEvents.kt](../app/src/main/kotlin/net/matasar/keyboard/ime/TinyEvents.kt) treats open and tail as a single replaceable preview. Committed words accumulate. A forced stop discards provisional words and removes a trailing ellipsis for an unfinished turn. Finish runs even on an exact block boundary. Native session history is bounded at 60 seconds, with earlier cuts on quiet gaps after 12 seconds or on a manual edit. Recording continues after a cut. The Russian ending check keeps about three seconds of audio to distinguish a spoken period from automatic punctuation.

The IME retains editor identity checks, password and no-microphone restrictions, and the live draft preference. Pending audio is discarded on cancellation. Active native calls can take time to return.

## Reproduction

Use Python 3.9 or newer, curl and a recent stable Rust toolchain with Cargo on PATH and both Android standard library targets. Tested with Rust 1.95.0, NDK 28.2.13676358 and CMake 3.31.6. The build compiles the vendored Rust code as a static library with the c-api feature and links it into libhcvoice.so for each ABI.

```sh
rustup target add aarch64-linux-android x86_64-linux-android
./gradlew :app:testDebugUnitTest :app:checkDependencyLicences :app:lintDebug :app:assembleDebug
```

To build without downloading the model, set `TINYASR_RU_IT_ARCHIVE` to the absolute path of the pinned .tzf.gz. Both CI workflows check the actual model and VAD hashes inside the APK, their storage method and both native ABIs. You can run the same verification locally.

```sh
python3 scripts/tinyasr.py --check-apk app/build/outputs/apk/debug/app-debug.apk
```

The release workflow builds an unsigned APK on pushes to `ikeyboard`. Sign the verified artifact locally with the existing iKeyboard key, compare its certificate with the previous release, then publish the signed APK and checksum under the corresponding `ikeyboard-X.Y.Z` tag.

An ARM64 Android emulator smoke check used the debug APK's Kotlin classes, native library and detector with the pinned model. Two passes over synthesized Russian with Android Studio and Kotlin, English, Ukrainian and silence verified previews, final text, empty silence and session reset. This was a headless decoder test. It did not exercise a physical microphone, the permission prompt, editor UI, thermal behavior or x86-64 inference.
