# Third-party software

Melo is distributed under GPL-3.0-or-later. See LICENSE for the full text. Keep this source project and its license with any redistribution; provide recipients the corresponding source and build instructions under the GPL.

| Component | License | Upstream |
| --- | --- | --- |
| NewPipeExtractor | GPL-3.0-or-later | https://github.com/TeamNewPipe/NewPipeExtractor |
| NewPipe nanojson fork | Apache-2.0 | https://github.com/TeamNewPipe/nanojson |
| AndroidX, Jetpack Compose, Media3 | Apache-2.0 | https://android.googlesource.com/platform/frameworks/support/ |
| Kotlin and kotlinx.coroutines | Apache-2.0 | https://github.com/JetBrains/kotlin |
| OkHttp, Okio | Apache-2.0 | https://github.com/square/okhttp |
| Coil | Apache-2.0 | https://github.com/coil-kt/coil |
| jsoup | MIT | https://jsoup.org/license |
| Rhino | MPL-2.0 | https://github.com/mozilla/rhino |
| Protocol Buffers | BSD-3-Clause | https://github.com/protocolbuffers/protobuf |
| Guava | Apache-2.0 | https://github.com/google/guava |
| Outfit font | OFL-1.1 | https://github.com/Outfitio/Outfit-Fonts |
| Instrument Serif font | OFL-1.1 | https://github.com/Instrument/instrument-serif |

Build and test tools retain their own upstream licenses. This project does not include or adapt Riff source code. Song names, artwork, recordings, and platform names belong to their respective owners. A source-code license does not grant rights to the media accessed through the app.

Optional lyric lookup uses the LRCLIB service (https://lrclib.net/docs). It is a remote content service, not bundled application code. The app attributes lyrics to LRCLIB, caches fetched results locally, and keeps imported lyric files on the device.
# Windows edition

The Windows edition also includes Electron (MIT), Chromium and its bundled third-party notices, Node.js (MIT and bundled notices), React/React DOM (MIT), Phosphor Icons (MIT), music-metadata and its production dependencies (their packaged licences), and Eclipse Temurin 21 (GPLv2 with the Classpath Exception and the runtime's bundled notices). The installer retains Electron's licence files, the Java runtime legal directory, dependency licence files, and application/font notices in resources/licenses. It uses the same GPL-compatible NewPipeExtractor integration as Android. Dependency versions are pinned in desktop/package-lock.json and desktop/resources/runtime-lock.json.
