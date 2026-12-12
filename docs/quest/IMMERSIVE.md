# The room around the launcher (Quest)

The launcher can run inside its own space instead of a bare Horizon panel: the launcher UI sits in the middle and the
current wallpaper wraps the user on a cylinder behind it. This is `dev.omalauncher.xr.ImmersiveActivity`; the plain 2D
panel stays the default way to open the app.

## Entering and leaving

- Settings → **immersive** (the row appears only in the Quest build, because the activity is looked up by name).
- `Super+M` with a keyboard, the key equivalent of that row.
- **Back** in the scene returns to the plain panel; the scene never drops the user into Home.

The app is a hybrid: the same APK is still a panel app, and the immersive activity is only reached on purpose.

## What the scene is made of

- A **Compose panel** with the launcher, 2 metres along +z, 500×800 dp, the same layout the plain panel gets.
  A scene panel has no back dispatcher and no activity-result registry, so the activity supplies both; launches from
  the launcher's pickers do nothing in the scene.
- A **cylinder panel** four metres in radius and eight metres tall with the wallpaper, rendered as a **mesh** rather
  than a layer: a layer composites over the whole scene and hid the launcher.
- The runtime's skybox mesh, unlit and dark, so a scene without a wallpaper is not a black void.

## The wallpaper

`BackdropView` reads the theme's background file at up to 4096 px (the window's own copy is a HARDWARE bitmap and
too small for a texture 25 m around) and draws it two ways:

- a 2:1 or wider image is treated as a panorama and stretched round the whole cylinder;
- an ordinary photo hangs as one picture in the front half and dissolves at both sides into the average colour of the
  image itself, so nothing repeats or stretches visibly.

The theme loads after the scene is up, so the view asks for the bitmap again every 300 ms until it arrives.

## Limits found on Quest 3S (Horizon OS, Android 14)

- **Activity panels do not work.** The SDK creates an untrusted virtual display and Android refuses to start an
  activity on it (`SecurityException: Permission Denial … launchDisplayId`). Meta's own hybrid sample uses a Compose
  panel for that reason.
- **Looking for the launcher by head pose does not work.** `AvatarBody.head` reports the app's own view origin, not
  the tracked head, so the scene is laid out along +z instead.
- The pointer works once the activity is focus-aware (`com.oculus.vr.focusaware`) and the system keyboard appears only
  when `VIRTUAL_KEYBOARD` and `overlay_keyboard` are declared.

## Not done yet

- Windows opened from the scene (`TerminalWindow`, apps) still become Horizon panels next to the scene rather than
  objects inside it.
- The mural is fixed to the scene origin: walking far from it would leave the cylinder behind.
