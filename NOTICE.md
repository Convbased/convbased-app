# Third-party notices

Convbased App is licensed under the [GNU General Public License v3.0](LICENSE).

## MicMask

The [virtual microphone](app/src/main/kotlin/chat/weights/mic/shell/) adapts the shell process, Binder handoff,
AudioPolicy injection and microphone capture from [Taocrypt/MicMask at 532fc47](https://github.com/Taocrypt/MicMask/commit/532fc47)
(GPL-3.0). Convbased uses automatic routing and runs voice conversion in the cloud.

MicMask includes code from atri-vc.

> atri-vc — https://github.com/spider996/atri-vc
> MIT License, Copyright (c) 2026 不太高性能萝卜籽
>
> Permission is hereby granted, free of charge, to any person obtaining a copy of this software and associated documentation files (the "Software"), to deal in the Software without restriction, including without limitation the rights to use, copy, modify, merge, publish, distribute, sublicense, and/or sell copies of the Software, and to permit persons to whom the Software is furnished to do so, subject to the following conditions:
>
> The above copyright notice and this permission notice shall be included in all copies or substantial portions of the Software.
>
> THE SOFTWARE IS PROVIDED "AS IS", WITHOUT WARRANTY OF ANY KIND, EXPRESS OR IMPLIED, INCLUDING BUT NOT LIMITED TO THE WARRANTIES OF MERCHANTABILITY, FITNESS FOR A PARTICULAR PURPOSE AND NONINFRINGEMENT. IN NO EVENT SHALL THE AUTHORS OR COPYRIGHT HOLDERS BE LIABLE FOR ANY CLAIM, DAMAGES OR OTHER LIABILITY, WHETHER IN AN ACTION OF CONTRACT, TORT OR OTHERWISE, ARISING FROM, OUT OF OR IN CONNECTION WITH THE SOFTWARE OR THE USE OR OTHER DEALINGS IN THE SOFTWARE.

`ShellAudioRecord` follows the approach of scrcpy (`Workarounds.createAudioRecord`) and ShizuCallRecorder
(`ShellWorkarounds`), as MicMask notes.

## Components

| Component | License |
|---|---|
| WebRTC for Android `io.github.webrtc-sdk:android` (libwebrtc) | [BSD-3-Clause](notices/WebRTC-BSD-3.txt) and [WebRTC patent grant](notices/WebRTC-PATENTS.txt) |
| [`app/src/main/cpp/rnnoise`](app/src/main/cpp/rnnoise/) contains RNNoise 0.2 and its built-in model. We copied `src/` (except the two tool programs), `include/`, `COPYING`, `AUTHORS` and `README` from `rnnoise-0.2.tar.gz`. The release's ARM code includes `os_support.h`, which the tarball lacks, so we use `src/vec_neon.h` from upstream commit 372f7b4. All other files are unchanged. | [BSD-3-Clause](app/src/main/cpp/rnnoise/COPYING) |
| Shizuku API and Provider `dev.rikka.shizuku` | [Apache-2.0](notices/Apache-2.0.txt) |
| OkHttp `com.squareup.okhttp3:okhttp` | Apache-2.0 |
| Backdrop and Shapes `io.github.kyant0:backdrop`, `io.github.kyant0:shapes` (Kyant0/AndroidLiquidGlass) | Apache-2.0 |
| AndroidX, Jetpack Compose | Apache-2.0 |
| Nunito Sans (`@fontsource-variable/nunito-sans`, converted to TTF) | [SIL OFL 1.1](notices/NunitoSans-OFL.txt) |
| Chakra Petch (`@fontsource/chakra-petch`, converted to TTF) | [SIL OFL 1.1](notices/ChakraPetch-OFL.txt) |
| Shizuku launcher icon (RikkaApps/Shizuku `manager/src/main/res/mipmap-xxxhdpi/ic_launcher.png` at aa5b8d5) | [Apache-2.0](notices/Apache-2.0.txt). Used only to identify Shizuku. |

## Convbased brand assets

The Convbased name, logo, launcher icon and background painting are Convbased brand assets.
