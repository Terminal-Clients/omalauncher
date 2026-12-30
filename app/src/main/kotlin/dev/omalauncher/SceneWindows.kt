package dev.omalauncher

import dev.omalauncher.ui.terminal.TerminalWindows

/**
 * The launcher's own space, when it is open: windows it takes are shown inside the scene instead of opening as Horizon
 * panels of their own.
 *
 * The immersive activity registers itself while it runs; every other mode leaves [Runtime.sceneWindows] null and gets
 * the usual window activities.
 */
interface SceneWindows {
    /** Shows [window] in the scene and returns true, or returns false to let it open as a panel. */
    fun roomTerminal(window: TerminalWindows.Window): Boolean

    fun roomShowCard(text: String): Boolean = false

    fun roomFocusPanel(name: String): Boolean = false
}
