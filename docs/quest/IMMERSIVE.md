# The room around the launcher (Quest)

The launcher can run inside its own space instead of a bare Horizon panel: the launcher UI hangs in a small room, and
the current wallpaper is a picture on the wall behind it. This is `dev.omalauncher.xr.ImmersiveActivity`; the plain 2D
panel stays the default way to open the app.

## Entering and leaving

- Settings → **immersive**. This is the only way on a headset: **there is no Super/Meta key on Quest**, neither on the
  controllers nor on Horizon's keyboard, which offers Shift and the usual modifiers but no Meta. Every `Super+key`
  shortcut the launcher has (`Super+T` for a terminal, `Super+D` for the drawer, `Super+M` for this room) therefore
  works only from a physical keyboard that sends Meta, and anything reachable that way needs a touch path too.
- **Back** in the scene returns to the plain panel; the scene never drops the user into Home.

The app is a hybrid: the same APK is still a panel app, and the immersive activity is only reached on purpose.

## What the scene is made of

- A **Compose panel** with the launcher, 2 metres along +z, 500×800 dp, the same layout the plain panel gets.
  A scene panel has no back dispatcher and no activity-result registry, so the activity supplies both; launches from
  the launcher's pickers do nothing in the scene.
- A **room**: a floor, a ceiling and four walls, 10 m square and 3 m tall, as unlit `SceneMesh.box` slabs between two
  corners. They are meshes, not panels: a panel composites as a layer over the whole scene and hid the launcher when
  the backdrop was one.
- The **wallpaper as a picture** on the front wall, 3.6 × 2.025 m, slightly in front of the wall, rendered as a mesh
  for the same reason.
- A **terminal** beside the launcher, 1.35 × 0.96 m: the same `NativeTerminalView` the separate window activity hosts,
  bound to a window the room makes itself. It opens with the room, because a headset cannot press `Super+T`; tapping
  it raises the system keyboard through a `KeyboardSink`, and the room's keys are forwarded to it.
- No skybox: the room closes the view, so the runtime's environment never shows through.

## The wallpaper

`BackdropView` reads the theme's background file at up to 4096 px (the window's own copy is a HARDWARE bitmap and too
small for a frame 3.6 m wide) and draws it cropped to the frame, edge to edge. The theme loads after the scene is up,
so the view asks for the bitmap again every 300 ms until it arrives.

## Limits found on Quest 3S (Horizon OS, Android 14)

- **Activity panels do not work.** The SDK creates an untrusted virtual display and Android refuses to start an
  activity on it (`SecurityException: Permission Denial … launchDisplayId`). Meta's own hybrid sample uses a Compose
  panel for that reason.
- **Looking for the launcher by head pose does not work.** `AvatarBody.head` reports the app's own view origin, not
  the tracked head, so the scene is laid out along +z instead.
- **A layer panel hides everything behind it.** The wallpaper had to become a mesh before the launcher could be seen.
- The pointer works once the activity is focus-aware (`com.oculus.vr.focusaware`) and the system keyboard appears only
  when `VIRTUAL_KEYBOARD` and `overlay_keyboard` are declared.
- A spherical wallpaper was tried and dropped: `SceneMesh.skybox`/`dome` map an equirectangular image with its own
  vertical zero at the horizon, so an ordinary photo lands at a pole rather than in front, and the result looked no
  better than the cylinder it replaced.

## Not done yet

- Windows opened from the scene (`TerminalWindow`, apps) still become Horizon panels next to the scene rather than
  objects inside it.
- The room is fixed to the scene origin: walking far from it would leave the walls behind.
