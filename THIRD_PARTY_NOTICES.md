# Third-party components

The Windows executable embeds these files from Google's Android SDK platform-tools 37.0.1:

- `adb.exe`
- `AdbWinApi.dll`
- `AdbWinUsbApi.dll`
- `NOTICE.txt`
- `source.properties`

The original, complete notices are included in `desktop/assets/NOTICE.txt` and extracted alongside these files when the desktop application runs. Original version metadata is included in `desktop/assets/source.properties`.

The project uses Windows Presentation Foundation and the .NET Framework 4.8 installed with Windows. Those Microsoft runtime files are not redistributed by this repository or executable.

## Android wireless debugging (1.1.0)

The APK includes libadb-android 3.1.1 (Apache-2.0 option plus retained BSD/MIT notices), SPAKE2 Android 2.2.1 (LGPL-3.0), Conscrypt Android 2.5.3 (Apache-2.0 plus native notices), Bouncy Castle 1.81 (MIT-style licence), and AndroidX annotation 1.3.0 (Apache-2.0). Full provenance, hashes, licence texts, local patches, and matching SPAKE2 Java/JNI/C source/relinking instructions are in [android/vendor](android/vendor/README.md). Licence texts are also bundled in APK assets and visible from its main screen.
