# Windows on a Quest: one window, one panel

What the port decides about Linux windows, OWL apps and panels on Horizon OS, and what was measured.

## Measured on Quest 3S (Horizon OS, Android 14)

- Several tasks of the same app stay visible at once. Observed together: `MainActivity`, `SettingsActivity`
  and two `TerminalWindow`s (four tasks), all `visible=true visibleRequested=true mode=multi-window`.
- Each activity opens in its own task (`documentLaunchMode=always`, per-activity `taskAffinity`), and
  Horizon OS shows each task as its own panel.
- A panel is not the documented 1024x640 dp: the launcher's opened at **500x800 dp, 200 dpi, portrait**.
- Keys only reach the app once its panel has focus; `mCurrentFocus=null` drops them.

## Decision

Keep "one window = one Android task = one panel". There is no window stack inside a single panel in v1.

Why: the platform already gives multi-window, each window keeps its own input and lifecycle, and Recents and Back
behave like any Android app. A stack would duplicate what Horizon OS does and would have to re-implement focus,
Back and lifecycle.

## Consequences

- Nothing in the window management changes for the port; `LinuxWindowActivity` stays one task per window.
- The limits are the platform's: the number of panels a user keeps open and how Horizon OS hides the extra
  ones. Exceeding the limit was not tested; if a window cannot be shown, the app should still keep it in Recents.
- #22 and #23 stay about verifying behaviour (resize, focus, Back) rather than about a new window model.

## Open questions

- The real limit of simultaneous panels of one app, and what Horizon OS does past it.
- Whether a panel that lost focus keeps rendering under load (checked only at idle; see #10).