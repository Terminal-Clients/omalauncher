# Installing the quest build

How to put the fork's build on a Meta Quest headset. The flavor is `quest`; the package is
`dev.omalauncher.quest`, so it installs next to the upstream `dev.omalauncher` app (their signing keys differ, and an
uninstall would take the user's Linux install and widgets with it).

## What you need

- A Quest headset on Horizon OS (tested on Quest 3S, Android 14 / API 34) with developer mode enabled.
- Android SDK platform-tools (`adb`), JDK 25 and JDK 17 (the `owl` module's toolchain), and the NDK the project pins.
- The headset and the PC on the same network, or a USB cable.

## Build

```sh
./gradlew :app:assembleQuestDebug     # app/build/outputs/apk/quest/debug/app-quest-debug.apk
./gradlew :app:assembleQuestRelease   # app/build/outputs/apk/quest/release/app-quest-release.apk
```

The release build is minified and signed with the key from `keystore.properties` (root of the repository,
gitignored); without that file Gradle signs it with the debug key:

```properties
storeFile=C:/Users/<you>/keys/omalauncher-quest.jks
storePassword=<secret>
keyAlias=quest
keyPassword=<secret>
```

Keep the keystore and its password safe: losing them means the app can never be updated on a device.

The proot libraries are gitignored (`app/src/main/jniLibs/arm64-v8a`); the build stops without them. Take them from
an upstream release APK, or build them with `scripts/fetch-proot.sh` in a POSIX environment. `libghostty-vt` is
optional: without it the app builds without the built-in terminal.

## Connect

```sh
adb connect <headset-ip>:5555      # or: adb devices over USB
adb devices -l                    # product:panther model:Quest_3S
```

Wake and unlock the headset: the lock screen (`com.oculus.os.vrlockscreen`) swallows every input until it is
dismissed, and `wm dismiss-keyguard` does not dismiss it.

## Install

```sh
adb install -r app/build/outputs/apk/quest/debug/app-quest-debug.apk
adb shell am start -n dev.omalauncher.quest/dev.omalauncher.MainActivity
```

The first launch opens the home screen in a panel. Keys reach the app once its panel has focus; the pointer is the
controller ray or the trackpad. `input tap` from adb targets the headset display, not the panel window, so use key
events for scripted checks.

## Switching between the debug and the release build

They are signed with different keys, so one does not install over the other: `adb uninstall dev.omalauncher.quest`
first, which deletes the app's data - including the Linux install and widgets. Install the release build on a fresh
headset, or accept the data loss once.

## Installing Linux inside it

The launcher's own install (settings > linux, or the terminal tile's "install") downloads about 1 GB and needs about
3 GB of free space on the headset. It runs in the background; the terminal, the agent and `pacman` work once it
finishes.