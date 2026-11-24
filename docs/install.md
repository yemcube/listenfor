# Install Listen For on your Android phone

Use the debug APK at [app/build/outputs/apk/debug/app-debug.apk](../app/build/outputs/apk/debug/app-debug.apk). Version 0.5.0 (build 6) includes Room check, Hearing check and missed-sound review. The built-in sounds use the v2 graph and taught sounds use the v4 matcher. It runs on Android 8.0 or newer and opens Field test under Settings. It uses the standard Android debug signing key and the package name `com.littyl.listenfor`. Installing it over an earlier build signed by the same key keeps your settings and saved audio.

## Copy the APK to the phone

1. Connect the phone to the PC with a USB data cable. Unlock it and choose **File transfer** in the USB notification.
2. In Windows File Explorer, copy `app-debug.apk` to **Internal storage → Download** on the phone.
3. Open Files on the phone, find the APK in Downloads and tap it. If Android asks, allow this file manager to **Install unknown apps** and return to the installer. Tap **Install** or **Update**, then **Open**. You can turn that file manager’s install permission off afterward.
4. Allow microphone and notification access. Tap **Start listening**, then open **Settings → Field test**. The ongoing notification lets you stop the microphone at any time.

## Install from PowerShell with ADB

Enable Developer options on the phone by tapping **Build number** seven times in About phone. Open Developer options and enable **USB debugging**. Connect and unlock the phone, then accept the debugging prompt for your PC. In PowerShell at the project root, run the following with Android SDK Platform-Tools on your PATH.

```powershell
adb devices -l
adb -d install -r .\app\build\outputs\apk\debug\app-debug.apk
```

Look for your phone to say `device`, then for the install to say `Success`. The `-d` option selects the USB phone when an emulator is also running. Open Listen For from the app drawer.

To rebuild the APK on the configured development PC, run `.\gradlew.bat :app:assembleDebug` from the project root. If Android reports a signing-key conflict, use the APK built with the key from your earlier installation. Uninstalling the earlier app erases its private clips and settings.
