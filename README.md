![Convbased App for Android. Voice controls and model picker with sample data.](.github/microphone.webp)

**Convbased App** is a virtual mic for Android. Choose a voice, then record a voice note or join a game chat in your usual app.

The app streams microphone audio to [Convbased](https://weights.chat/) over WebRTC for conversion. **All apps using a supported recording source receive the converted audio.** Cellular calls and Bluetooth microphones are unsupported.

**[Download the APK](https://github.com/Convbased/convbased-app/releases/latest/download/Convbased-Microphone-arm64.apk)** for Android 10 or later (arm64).

## Try a voice

1. Start [Shizuku](https://shizuku.rikka.app/download/) and authorize Convbased App, or grant the app root access.
2. Create an [API key](https://weights.chat/app/open-center) with the `realtime` scope. Paste it into the app and tap **选择** to pick a voice.
3. Tap **开始变声** (Start). The service notification can appear while the app is still connecting. Wait for **变声中** in the app before recording a voice note.
4. Tap **停止** (Stop) in the app or notification to restore the normal microphone.

Pitch, formant and auto-tune changes apply live. Switching voices reconnects the stream. During conversion, the app checks the [web console](https://weights.chat/app/open-center) every 20 seconds for changes to the same key. If streaming is disabled, turn on **实时服务** in the console.

Turn on **降噪** (Noise suppression) to reduce background noise. RNNoise processes your mic audio before the app streams it. This adds 20 ms of latency.

Turn on **监听** (Monitor) to hear the same converted voice other apps receive. Your phone plays it at media volume. Wear headphones so the mic doesn't pick up the voice from the speaker.

<details>
<summary>Start the virtual microphone with adb</summary>

Without Shizuku or root, open the app and run this command on a connected computer. Repeat it after the app process exits.

```sh
adb shell 'pkg=chat.weights.mic
apk=$(pm path "$pkg" | cut -d: -f2)
CLASSPATH="$apk" setsid nohup app_process -Djava.class.path="$apk" /system/bin \
  --nice-name="$pkg:vmic" "$pkg.shell.ShellMain" "$pkg" \
  >"/data/local/tmp/$pkg.log" 2>&1 </dev/null &'
```

</details>

## Build from source

Use JDK 21, Android SDK Platform 37.2 and Build Tools 36.0.0. Gradle installs the NDK and CMake to build RNNoise. Connect a phone with USB debugging enabled.

```sh
./gradlew installDebug
```

On Windows, run `.\gradlew.bat installDebug`. Use `assembleDebug` to build the APK without installing it.

Publishing a GitHub release with a tag such as `v0.1.0` runs the [Android workflow](.github/workflows/android.yml) and attaches a signed APK.

## Audio routing

[VirtualMic](app/src/main/kotlin/chat/weights/mic/shell/VirtualMic.kt) runs as Android’s shell user. It feeds the converted audio into an `AudioPolicy` mix. During gaps, the mix plays near-silent dither to keep recorders open. Raw microphone audio stays out of the mix.

[CloudSession](app/src/main/kotlin/chat/weights/mic/cloud/CloudSession.kt) keeps streaming in the background, even when no other app is recording. The app stores the key in private preferences and requests a battery optimization exemption.

## License

[GPL-3.0](LICENSE). The virtual microphone is adapted from [MicMask](https://github.com/Taocrypt/MicMask). See [third-party notices](NOTICE.md).
