# Testing the launcher on a Quest

A manual pass for a build on a Horizon OS headset. It checks what unit tests cannot: the panel, the
controller and hand input, and the Linux side. Steps marked **(auto)** can be driven over adb, the rest
needs the headset.

Device: Quest 3S, Android 14 (API 34), HorizonOS, arm64-v8a. Package of the quest flavor:
`dev.omalauncher.quest` (`applicationIdSuffix`), installed next to the upstream app.

## Setup

1. Developer mode on; `adb connect <headset ip>:5555` (or USB, allow the debugging prompt).
2. `./gradlew :app:assembleQuestDebug && adb install -r app/build/outputs/apk/quest/debug/app-quest-debug.apk`.
3. Wake the headset (`adb shell input keyevent 224`) and unlock it: the lock screen
   (`com.oculus.os.vrlockscreen`) takes all input until then.

## Launch and home

1. **(auto)** `adb shell am start -n dev.omalauncher.quest/dev.omalauncher.MainActivity` - the home screen
   opens in a panel; clock, system widget and tiles are drawn, no crash in logcat.
2. **(auto)** `adb shell dumpsys window windows | grep -A25 omalauncher.quest` - the window has a surface
   (`mHasSurface=true`) and has drawn (`mDrawState=HAS_DRAWN`).
3. Tap the panel once: the panel takes focus (keys are dropped while `mCurrentFocus=null`).
4. Point at a tile with the controller ray, then with the trackpad: the tile shows a hover state.
5. Press A/the trigger on a tile: it opens.

## Keys and D-pad

6. D-pad down from a tile: focus moves to the prompt bar (uiautomator shows the focused bounds moving).
7. D-pad right/left in the bar: focus moves between the field and its buttons.
8. Enter on a tile: opens it; Enter in the bar with text: sends the prompt.
9. Tab walks the same order as the D-pad.

## Drawer

10. Open the drawer (Super+D or the widget's action): apps are listed.
11. D-pad down from the search field: the focus ring enters the list (fixed by `52f3eb2`; before it the
    field kept focus because Compose stays in `InputMode.Touch` on a pointer-driven headset).
12. Type in the search field: the list narrows.
13. Enter on an app: it opens; Back returns to the drawer.

## Prompt bar and keyboard

14. Focus the bar, type with the virtual keyboard: the text appears; Enter sends.
15. With a Bluetooth keyboard: typing, arrows and Tab work in the field.
16. The system keyboard does not cover the field.

## Linux and terminal

17. Settings > linux shows the installed system (`files/arch`, about 1.8 GB).
18. **(auto)** `adb shell am start -n dev.omalauncher.quest/dev.omalauncher.MainActivity --es exec 'uname -a'`
    - logcat shows the guest's answer (`I runtime`).
19. Super+T opens a terminal window: `foot` and `bash` run under proot.
20. **(auto)** type a command in the terminal and check the result from the host:
    `input text 'echo ok > /root/t.txt'`, `input keyevent 66`, then
    `run-as dev.omalauncher.quest cat files/arch/root/t.txt` shows `ok`.
21. Scroll the terminal with the stick; right click with Grip (or the trackpad): both work.
22. `btop` from the terminal draws and updates.
23. `/dev/kgsl-3d0` is readable in the guest, and `gpu_model` names the Adreno (740 on the 3S).
24. Settings > linux > gpu ends with `Vulkan: the Adreno driver did not load: GPUMEM_ALLOC_ID failed
    (Permission denied)`: Horizon OS's KGSL refuses GPU memory allocation to apps, so Turnip creates an
    instance but no device. Software rendering stays on and nothing else breaks. A build that gets past
    this line is a Horizon OS change and worth a new run.

## Panels and windows

25. Open two Linux windows at once (two terminals): both panels stay visible, each keeps its own input.
26. Switch focus between them with the controller: the unfocused panel keeps drawing (it stays visible).
27. Resize a panel by its corner: the layout adapts (compact to expanded), nothing is clipped.
28. Back from each screen returns where it came from; nothing is lost.

## Long run

29. Leave a terminal with `btop` running for 30 minutes: no ANR or crash, memory does not grow
    monotonically, the headset stays warm but usable.

## What to record

For each failed step: the number, what was on screen, and `adb logcat -d` lines of the app
(`--pid=$(pidof dev.omalauncher.quest)`), plus a screenshot (`adb exec-out screencap -p > shot.png`) when
the headset is awake.