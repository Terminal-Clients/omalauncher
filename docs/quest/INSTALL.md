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
./gradlew :app:assembleQuestDebug
# app/build/outputs/apk/quest/debug/app-quest-debug.apk
```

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

The first launch opens the home screen in a panel. Tap the panel once before sending keys: until the panel has
focus, `adb shell input keyevent` is dropped (`mCurrentFocus=null`).

## Installing Linux inside it

The launcher's own install (settings > linux, or the terminal tile's "install") downloads about 1 GB and needs
about 3 GB of free space on the headset. It runs in the background; the terminal, the agent and `pacman` work
once it finishes.

## Known limits of the debug build

- Signed with the debug key; a release build needs `keystore.properties` (see `docs/RELEASING.md` upstream).
- `libghostty-vt` is only present when `scripts/fetch-ghostty-vt.sh` (or an equivalent build) was run; without it
  there is no built-in terminal.