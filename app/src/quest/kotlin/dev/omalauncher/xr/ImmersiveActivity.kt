package dev.omalauncher.xr

import android.annotation.SuppressLint
import android.graphics.Bitmap
import android.content.Intent
import android.os.Bundle
import android.util.Log
import android.view.KeyEvent
import android.widget.FrameLayout
import androidx.activity.OnBackPressedDispatcher
import androidx.activity.OnBackPressedDispatcherOwner
import androidx.activity.compose.LocalActivityResultRegistryOwner
import androidx.activity.compose.LocalOnBackPressedDispatcherOwner
import androidx.activity.result.ActivityResultRegistry
import androidx.activity.result.ActivityResultRegistryOwner
import androidx.activity.result.contract.ActivityResultContract
import androidx.compose.runtime.CompositionLocalProvider
import androidx.core.app.ActivityOptionsCompat
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import com.meta.spatial.compose.ComposeFeature
import com.meta.spatial.compose.composePanel
import com.meta.spatial.core.Entity
import com.meta.spatial.core.Pose
import com.meta.spatial.core.SpatialFeature
import com.meta.spatial.core.Vector3
import com.meta.spatial.runtime.AlphaMode
import com.meta.spatial.runtime.ReferenceSpace
import com.meta.spatial.runtime.SamplerConfig
import com.meta.spatial.runtime.SceneMaterial
import com.meta.spatial.runtime.SceneMesh
import com.meta.spatial.runtime.SceneObject
import com.meta.spatial.runtime.SceneTexture
import com.meta.spatial.toolkit.AppSystemActivity
import com.meta.spatial.toolkit.CylinderShapeOptions
import com.meta.spatial.toolkit.DpDisplayOptions
import com.meta.spatial.toolkit.Material
import com.meta.spatial.toolkit.Mesh
import com.meta.spatial.toolkit.MeshCollision
import com.meta.spatial.toolkit.Panel
import com.meta.spatial.toolkit.PanelRegistration
import com.meta.spatial.toolkit.QuadShapeOptions
import com.meta.spatial.toolkit.PanelRenderMode
import com.meta.spatial.toolkit.Transform
import com.meta.spatial.toolkit.UIPanelRenderOptions
import com.meta.spatial.toolkit.UIPanelSettings
import com.meta.spatial.toolkit.ViewPanelRegistration
import com.meta.spatial.vr.VRFeature
import dev.omalauncher.App
import dev.omalauncher.MainActivity
import dev.omalauncher.R
import dev.omalauncher.ui.terminal.TerminalColors
import dev.omalauncher.ui.KeyboardSink
import dev.omalauncher.ui.home.LauncherRoot
import dev.omalauncher.ui.home.LauncherState
import dev.omalauncher.ui.terminal.NativeTerminalView
import dev.omalauncher.ui.terminal.TerminalWindows
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/**
 * The launcher inside its own space instead of a bare Horizon panel: the launcher UI is drawn into a panel in the
 * scene, with the wallpaper hanging behind it the way the Home environment does.
 *
 * The panel is a Compose panel, not an activity panel: Horizon OS refuses to start an activity on the virtual display
 * the SDK creates ("Permission Denial ... launchDisplayId"), so [LauncherRoot] is hosted directly, on its own
 * [LauncherState] and the process-wide runtime.
 */
class ImmersiveActivity : AppSystemActivity() {
    private val runtime get() = (application as App).runtime
    private val state = LauncherState()

    /**
     * A Compose panel has a lifecycle owner but no back dispatcher, and the launcher's screens call BackHandler.
     * Our own registry backs the callbacks; Back pressed on the controller still leaves the scene.
     */    private val backLifecycle =
        object : LifecycleOwner {
            val registry = LifecycleRegistry(this)
            override val lifecycle: Lifecycle get() = registry
        }
    private val backOwner =
        object : OnBackPressedDispatcherOwner, ActivityResultRegistryOwner {
            override val onBackPressedDispatcher = OnBackPressedDispatcher()
            override val lifecycle: Lifecycle get() = backLifecycle.lifecycle

            /** The launcher's pickers need a registry; there is no host activity inside the scene, so they no-op. */
            override val activityResultRegistry =
                object : ActivityResultRegistry() {
                    override fun <I, O> onLaunch(
                        requestCode: Int,
                        contract: ActivityResultContract<I, O>,
                        input: I,
                        options: ActivityOptionsCompat?,
                    ) = Unit
                }
        }

    /** The scene is up before the theme has loaded, so the backdrop asks again until there is a bitmap. */
    private fun wallpaperNow(): Bitmap? =
        SceneWallpaper.decode(runtime.themes.background) ?: runtime.themes.wallpaper?.asAndroidBitmap()


    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    /** The terminal the room opened, and the view showing it. */
    private var terminalWindow: TerminalWindows.Window? = null
    private var terminalView: NativeTerminalView? = null

    override fun registerFeatures(): List<SpatialFeature> = listOf(VRFeature(this), ComposeFeature())

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        backLifecycle.registry.currentState = Lifecycle.State.RESUMED
        // The launcher loads the theme from its own composition; the scene may be the only thing running.
        scope.launch { runtime.themes.load() }
    }

    override fun onSceneReady() {
        super.onSceneReady()
        scene.setReferenceSpace(ReferenceSpace.LOCAL_FLOOR)
        // Facing -z, where the panel and the mural are: no yaw, so a recentering puts the user back at the launcher
        // instead of turning the scene round.
        scene.setViewOrigin(0.0f, 0.0f, 0.4f)
        scene.enableHolePunching(false)
        // The launcher's own light, so nothing in the scene depends on the IBL the environment would provide.
        scene.setLightingEnvironment(
            ambientColor = Vector3(1.2f),
            sunColor = Vector3(7.0f, 7.0f, 7.0f),
            sunDirection = -Vector3(1.0f, 3.0f, -2.0f),
            environmentIntensity = 0.3f,
        )

        // The room: four walls, a floor and a ceiling, so the launcher hangs in a place instead of in the void. The
        // slabs are meshes, not panels: a panel composites as a layer and would hide what is behind it.
        addPlane(Vector3(-5f, -0.06f, -5f), Vector3(5f, 0f, 5f), FLOOR, "floor")
        addPlane(Vector3(-5f, ROOM_HEIGHT, -5f), Vector3(5f, ROOM_HEIGHT + 0.06f, 5f), CEILING, "ceiling")
        addPlane(Vector3(-5.2f, 0f, -5f), Vector3(-5f, ROOM_HEIGHT, 5f), WALL, "wall-left")
        addPlane(Vector3(5f, 0f, -5f), Vector3(5.2f, ROOM_HEIGHT, 5f), WALL, "wall-right")
        addPlane(Vector3(-5f, 0f, -5.2f), Vector3(5f, ROOM_HEIGHT, -5f), WALL, "wall-back")
        addPlane(Vector3(-5f, 0f, 5f), Vector3(5f, ROOM_HEIGHT, 5.2f), WALL, "wall-front")

        // The wallpaper as a picture on the front wall, behind the launcher: the room's own light on a dark wall.
        Entity.create(
            listOf(
                Panel(R.id.xr_backdrop, MeshCollision.NoCollision),
                Transform(Pose(Vector3(0f, 1.8f, 4.98f))),
            ),
        )

        // The launcher floats in front of the picture, the way the SDK's forward points: no turn needed on +z.
        Entity.create(
            listOf(
                Panel(R.id.xr_launcher_panel, MeshCollision.LineTest),
                Transform(Pose(Vector3(0f, 1.5f, 2f))),
            ),
        )
        // The room opens with a terminal beside the launcher: on a headset there is no keyboard to press Super+T on.
        openTerminal()
    }

    /**
     * A flat, unlit slab between two corners: the room's walls, floor and ceiling. A mesh rather than a panel, so it
     * takes part in depth and cannot composite over the launcher.
     */
    private fun addPlane(
        min: Vector3,
        max: Vector3,
        color: Int,
        name: String,
    ) {
        val pixel = Bitmap.createBitmap(1, 1, Bitmap.Config.ARGB_8888).apply { eraseColor(color) }
        val material = SceneMaterial(SceneTexture(pixel, SamplerConfig()), AlphaMode.OPAQUE, SceneMaterial.UNLIT_SHADER)
        val plane = SceneObject(scene, SceneMesh.box(min, max, material), name, Entity.create())
        scene.addObject(plane)
    }

    override fun registerPanels(): List<PanelRegistration> =
        listOf(
            ViewPanelRegistration(
                R.id.xr_backdrop,
                dynamicViewCreator = { _, context: android.content.Context -> BackdropView(context, ::wallpaperNow) },
                settingsCreator = {
                    UIPanelSettings(
                        shape = QuadShapeOptions(width = PICTURE_WIDTH, height = PICTURE_HEIGHT),
                        display = DpDisplayOptions(width = 1600f, height = 900f),
                        // A layer composites over the scene and hid the launcher; as a mesh the picture takes part in
                        // depth like the walls.
                        rendering = UIPanelRenderOptions(PanelRenderMode.Mesh()),
                    )
                },
            ),
            ViewPanelRegistration(
                R.id.xr_terminal_panel,
                dynamicViewCreator = { _, context: android.content.Context ->
                    // The panel must show something even if the terminal cannot start, so a failure is visible in the
                    // room instead of leaving a dark rectangle.
                    runCatching { terminalView(context) }.getOrElse { error ->
                        Log.e("xr", "terminal view failed", error)
                        android.widget.TextView(context).apply {
                            text = "TERMINAL: ${error.message ?: error.javaClass.simpleName}"
                            setTextColor(0xFFFF8080.toInt())
                            textSize = 28f
                            setBackgroundColor(0xFF302020.toInt())
                        }
                    }
                },
                settingsCreator = {
                    UIPanelSettings(
                        shape = QuadShapeOptions(width = TERMINAL_WIDTH, height = TERMINAL_HEIGHT),
                        display = DpDisplayOptions(width = 900f, height = 640f),
                        rendering = UIPanelRenderOptions(PanelRenderMode.Mesh()),
                    )
                },
            ),
            PanelRegistration(R.id.xr_launcher_panel) {
                config {
                    width = 1.15f
                    height = 1.84f
                    layoutWidthInDp = 500f
                    layoutHeightInDp = 800f
                }
                composePanel {
                    setContent {
                        CompositionLocalProvider(
                            LocalOnBackPressedDispatcherOwner provides backOwner,
                            LocalActivityResultRegistryOwner provides backOwner,
                        ) {
                            LauncherRoot(runtime, state)
                        }
                    }
                }
            },
        )

    /**
     * A terminal in the room: the same [NativeTerminalView] the separate window activity hosts, bound to the session
     * of the window [openTerminal] made, inside a frame with the sink that opens the system keyboard on a tap Р В Р’В Р вЂ™Р’В Р В РІР‚в„ўР вЂ™Р’В Р В Р’В Р Р†Р вЂљРІвЂћСћР В РІР‚в„ўР вЂ™Р’В Р В Р’В Р вЂ™Р’В Р В РІР‚в„ўР вЂ™Р’В Р В Р’В Р В РІР‚В Р В Р’В Р Р†Р вЂљРЎв„ўР В РІР‚в„ўР вЂ™Р’В Р В Р’В Р вЂ™Р’В Р В РІР‚в„ўР вЂ™Р’В Р В Р’В Р Р†Р вЂљРІвЂћСћР В РІР‚в„ўР вЂ™Р’В Р В Р’В Р вЂ™Р’В Р В Р’В Р Р†Р вЂљР’В Р В Р’В Р вЂ™Р’В Р В Р вЂ Р В РІР‚С™Р РЋРІвЂћСћР В Р’В Р В Р вЂ№Р В Р вЂ Р Р†Р вЂљРЎвЂєР РЋРЎвЂєР В Р’В Р вЂ™Р’В Р В РІР‚в„ўР вЂ™Р’В Р В Р’В Р вЂ™Р’В Р В Р вЂ Р В РІР‚С™Р вЂ™Р’В Р В Р’В Р вЂ™Р’В Р В РІР‚в„ўР вЂ™Р’В Р В Р’В Р В РІР‚В Р В Р’В Р Р†Р вЂљРЎв„ўР В Р Р‹Р Р†РІР‚С›РЎС›Р В Р’В Р вЂ™Р’В Р В Р’В Р В РІР‚в„–Р В Р’В Р В Р вЂ№Р В Р Р‹Р Р†РІР‚С›РЎС› a
     * headset has no Meta key to send shortcuts from, so a terminal is typed on the keyboard the system shows.
     */
    private fun terminalView(context: android.content.Context): android.view.View {
        val window = terminalWindow
        val font = runtime.terminalFont
        val view = NativeTerminalView(context)
        val sink = KeyboardSink(context, runtime.keyboard)
        view.emPx = font.emPx(window?.ownSize ?: font.size)
        view.padPx = font.padPx
        view.colors = TerminalColors.from(runtime.themes.current?.colors.orEmpty())
        view.onTap = { if (!sink.showing) sink.show() }
        view.onGrid = { _, _, _, _ -> startTerminal(view) }
        window?.session?.let { view.session = it }
        terminalView = view
        // Faces are read off the guest's font, which takes a moment; the session starts once they are in.
        scope.launch {
            view.faces = runtime.terminalWindows.faces(font.family)
            startTerminal(view)
        }
        // The room's keyboard goes to the terminal, the way the window activity takes it on focus.
        runtime.keyboard.target = view
        view.keyboardFocus = true
        return FrameLayout(context).apply {
            addView(view, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT))
            addView(sink, FrameLayout.LayoutParams(1, 1))
        }
    }

    private fun startTerminal(view: NativeTerminalView) {
        val window = terminalWindow ?: return
        if (window.session != null || view.columns == 0) return
        view.session =
            runCatching { runtime.terminalWindows.start(window, view.columns, view.rows, view.cellWidth, view.cellHeight) }
                .getOrNull()
        if (view.session == null) {
            Log.w("xr", "can't start the terminal")
            runtime.terminalWindows.close(window)
        }
    }

    /** Super+T in the room opens a terminal beside the launcher, in the scene rather than as a Horizon panel. */
    private fun openTerminal() {
        if (terminalWindow != null) return
        // A panel is bigger than a phone window: the font is scaled so the grid stays readable at arm's length.
        val window = runtime.terminalWindows.add(null, "Terminal", null, runtime.terminalFont.size * SCENE_FONT_SCALE)
        terminalWindow = window
        Entity.create(
            listOf(
                Panel(R.id.xr_terminal_panel, MeshCollision.LineTest),
                Transform(Pose(Vector3(TERMINAL_OFFSET, 1.4f, 2f))),
            ),
        )
    }

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        if (event.action == KeyEvent.ACTION_DOWN && event.isMetaPressed && event.keyCode == KeyEvent.KEYCODE_T) {
            openTerminal()
            return true
        }
        // The room's terminal gets the keys the launcher would have sent it.
        val terminal = terminalView
        if (terminal != null && event.keyCode != KeyEvent.KEYCODE_BACK && runtime.keyboard.handle(event)) return true
        return super.dispatchKeyEvent(event)
    }

    // Back leaves the room for the plain panel, the way the user came in. Suppressed rather than routed through a
    // dispatcher: AppSystemActivity is a plain Activity, and Horizon sends the key to the app, not to a window.
    @SuppressLint("GestureBackNavigation")
    override fun onKeyUp(
        keyCode: Int,
        event: KeyEvent?,
    ): Boolean {
        // Back leaves the room for the plain panel, the way the user came in.
        if (keyCode == KeyEvent.KEYCODE_BACK) {
            startActivity(
                Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            )
            finish()
            return true
        }
        return super.onKeyUp(keyCode, event)
    }

    private companion object {
        /** The room: 10 m square, 3 m tall, its walls, floor and ceiling in neutrals darker than any wallpaper. */
        const val ROOM_HEIGHT = 3f
        const val FLOOR = 0xFF1E2128.toInt()
        const val CEILING = 0xFF14161B.toInt()
        const val WALL = 0xFF262A32.toInt()

        /** The picture on the front wall, 16:9, from a knee to above the head. */
        const val PICTURE_WIDTH = 3.6f
        const val PICTURE_HEIGHT = 2.025f

        /** The terminal's font in the room, three times the phone's: 267 columns at arm's length are unreadable. */
        const val SCENE_FONT_SCALE = 3.0

        /** The terminal beside the launcher: 16:10, a step to its left. */
        const val TERMINAL_WIDTH = 1.35f
        const val TERMINAL_HEIGHT = 0.96f
        const val TERMINAL_OFFSET = -1.75f
    }
}
