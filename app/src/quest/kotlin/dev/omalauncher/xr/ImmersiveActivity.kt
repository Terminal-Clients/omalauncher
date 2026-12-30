package dev.omalauncher.xr

import android.annotation.SuppressLint
import android.content.Intent
import android.graphics.Bitmap
import android.os.Bundle
import android.util.Log
import android.view.KeyEvent
import android.widget.FrameLayout
import android.widget.TextView
import androidx.activity.OnBackPressedDispatcher
import androidx.activity.OnBackPressedDispatcherOwner
import androidx.activity.compose.LocalActivityResultRegistryOwner
import androidx.activity.compose.LocalOnBackPressedDispatcherOwner
import androidx.activity.result.ActivityResultRegistry
import androidx.activity.result.ActivityResultRegistryOwner
import androidx.activity.result.contract.ActivityResultContract
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.core.app.ActivityOptionsCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import com.meta.spatial.compose.ComposeFeature
import com.meta.spatial.compose.composePanel
import com.meta.spatial.core.Entity
import com.meta.spatial.core.Pose
import com.meta.spatial.core.SpatialFeature
import com.meta.spatial.core.Vector2
import com.meta.spatial.core.Vector3
import com.meta.spatial.isdk.IsdkGrabConstraints
import com.meta.spatial.isdk.IsdkGrabMovementType
import com.meta.spatial.isdk.IsdkGrabbable
import com.meta.spatial.runtime.AlphaMode
import com.meta.spatial.runtime.ReferenceSpace
import com.meta.spatial.runtime.SamplerConfig
import com.meta.spatial.runtime.SceneMaterial
import com.meta.spatial.runtime.SceneMesh
import com.meta.spatial.runtime.SceneObject
import com.meta.spatial.runtime.SceneTexture
import com.meta.spatial.toolkit.AppSystemActivity
import com.meta.spatial.toolkit.DpDisplayOptions
import com.meta.spatial.toolkit.Grabbable
import com.meta.spatial.toolkit.MeshCollision
import com.meta.spatial.toolkit.Panel
import com.meta.spatial.toolkit.PanelRegistration
import com.meta.spatial.toolkit.PanelRenderMode
import com.meta.spatial.toolkit.QuadShapeOptions
import com.meta.spatial.toolkit.Scale
import com.meta.spatial.toolkit.Transform
import com.meta.spatial.toolkit.UIPanelRenderOptions
import com.meta.spatial.toolkit.UIPanelSettings
import com.meta.spatial.toolkit.ViewPanelRegistration
import com.meta.spatial.vr.VRFeature
import dev.omalauncher.App
import dev.omalauncher.MainActivity
import dev.omalauncher.R
import dev.omalauncher.Runtime
import dev.omalauncher.SceneWindows
import dev.omalauncher.ui.terminal.TerminalColors
import dev.omalauncher.ui.KeyboardSink
import dev.omalauncher.ui.home.LauncherRoot
import dev.omalauncher.ui.home.LauncherState
import dev.omalauncher.ui.memory.MemoryPanel
import dev.omalauncher.ui.memory.PrecogPanel
import dev.omalauncher.ui.terminal.NativeTerminalView
import dev.omalauncher.ui.terminal.TerminalWindows
import dev.omalauncher.ui.voice.VoiceScreen
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/**
 * The launcher inside its own space instead of a bare Horizon panel: the launcher UI hangs in a room, the wallpaper is
 * a picture on the wall, and every terminal the launcher opens becomes a panel here instead of a window of its own.
 *
 * The launcher panel is a Compose panel, not an activity panel: Horizon OS refuses to start an activity on the virtual
 * display the SDK creates ("Permission Denial ... launchDisplayId"), so [LauncherRoot] is hosted directly, on its own
 * [LauncherState] and the process-wide runtime.
 */
class ImmersiveActivity :
    AppSystemActivity(),
    SceneWindows {
    private val runtime get() = (application as App).runtime
    private val state = LauncherState()

    /**
     * A Compose panel has a lifecycle owner but no back dispatcher, and the launcher's screens call BackHandler.
     * Our own registry backs the callbacks; Back pressed on the controller still leaves the scene.
     */
    private val backLifecycle =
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

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    /** The sky, once the wallpaper is in it. */
    private var sky: SceneObject? = null

    /** How many terminal panels are open: each new one stands to the left of the last. */
    private var terminals = 0

    /** The windows waiting for their panel, in the order the panels are spawned. */
    private val pendingTerminals = ArrayDeque<TerminalWindows.Window>()

    private var roomCards by mutableStateOf<List<String>>(emptyList())

    private val roomPanels = LinkedHashMap<String, Entity>()
    private val roomDefaults = HashMap<String, Pose>()
    private val roomPrefs by lazy { getSharedPreferences("room", MODE_PRIVATE) }
    private val resetLayoutAction: () -> Unit = { resetLayout() }

    private fun wallpaperNow(): Bitmap? =
        SceneWallpaper.decode(runtime.themes.background) ?: runtime.themes.wallpaper?.asAndroidBitmap()

    override fun registerFeatures(): List<SpatialFeature> = listOf(VRFeature(this), ComposeFeature())

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        backLifecycle.registry.currentState = Lifecycle.State.RESUMED
        // The launcher loads the theme from its own composition; the scene may be the only thing running.
        scope.launch { runtime.themes.load() }
        // From now on the launcher's terminals come here instead of opening window activities.
        runtime.sceneWindows = this
        runtime.roomResetLayout = resetLayoutAction
    }

    override fun onPause() {
        saveLayout()
        super.onPause()
    }

    override fun onDestroy() {
        saveLayout()
        if (runtime.sceneWindows === this) runtime.sceneWindows = null
        if (runtime.roomResetLayout === resetLayoutAction) runtime.roomResetLayout = null
        super.onDestroy()
    }

    private fun arcPose(
        angleDeg: Float,
        y: Float,
        radius: Float = 2f,
    ): Pose {
        val rad = Math.toRadians(angleDeg.toDouble()).toFloat()
        return Pose(Vector3(kotlin.math.sin(rad) * radius, y, kotlin.math.cos(rad) * radius))
    }

    private fun panelEntity(
        name: String,
        pose: Pose,
        components: List<com.meta.spatial.core.ComponentBase>,
    ): Entity {
        val entity = Entity.create(components)
        roomPanels[name] = entity
        roomDefaults[name] = pose
        restoreLayout(name, entity, pose)
        return entity
    }

    private fun restoreLayout(
        name: String,
        entity: Entity,
        fallback: Pose,
    ) {
        val raw = roomPrefs.getString("arcpose2_$name", null) ?: return
        val parts = raw.split(',').mapNotNull { it.trim().toFloatOrNull() }
        if (parts.size < 7) return
        val pose =
            Pose(
                Vector3(parts[0], parts[1], parts[2]),
                com.meta.spatial.core.Quaternion(w = parts[6], x = parts[3], y = parts[4], z = parts[5]),
            )
        entity.setComponent(Transform(pose))
        if (parts.size >= 10 && entity.getComponent<Scale>() != null) {
            entity.setComponent(Scale(Vector3(parts[7], parts[8], parts[9])))
        }
    }

    private fun saveLayout() {
        val edit = roomPrefs.edit()
        for ((name, entity) in roomPanels) {
            val pose = entity.getComponent<Transform>()?.transform ?: continue
            val scale = entity.getComponent<Scale>()?.scale ?: Vector3(1f)
            val values =
                listOf(pose.t.x, pose.t.y, pose.t.z, pose.q.x, pose.q.y, pose.q.z, pose.q.w, scale.x, scale.y, scale.z)
            edit.putString("arcpose2_$name", values.joinToString(","))
        }
        edit.apply()
    }

    private fun resetLayout() {
        val edit = roomPrefs.edit()
        for ((name, entity) in roomPanels) {
            val pose = roomDefaults[name] ?: continue
            entity.setComponent(Transform(pose))
            if (entity.getComponent<Scale>() != null) entity.setComponent(Scale(Vector3(1f)))
            edit.remove("arcpose2_$name")
        }
        edit.apply()
    }

    override fun onSceneReady() {
        super.onSceneReady()
        scene.setReferenceSpace(ReferenceSpace.LOCAL_FLOOR)
        // Facing -z with the launcher at +z is what the SDK's own forward is; a recentering then puts the user back
        // at the launcher instead of turning the scene round.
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
        panelEntity(
            "launcher",
            Pose(Vector3(0f, 1.5f, 2f)),
            listOf(
                Panel(R.id.xr_launcher_panel, MeshCollision.LineTest),
                Transform(Pose(Vector3(0f, 1.5f, 2f))),
                Grabbable(),
            ),
        )
        panelEntity(
            "ai",
            arcPose(AI_ANGLE, AI_PANEL_Y),
            listOf(
                Panel(R.id.xr_ai_panel, MeshCollision.LineTest),
                Transform(arcPose(AI_ANGLE, AI_PANEL_Y)),
                Scale(Vector3(1f)),
                IsdkGrabbable(movementType = IsdkGrabMovementType.Direct),
                IsdkGrabConstraints(maxGrabbers = 2, scaleMinMax = Vector2(0.6f, 2f)),
            ),
        )
        panelEntity(
            "memory",
            arcPose(RIGHT_ARC_ANGLE, MEMORY_PANEL_Y),
            listOf(
                Panel(R.id.xr_memory_panel, MeshCollision.LineTest),
                Transform(arcPose(RIGHT_ARC_ANGLE, MEMORY_PANEL_Y)),
                Scale(Vector3(1f)),
                IsdkGrabbable(movementType = IsdkGrabMovementType.Direct),
                IsdkGrabConstraints(maxGrabbers = 2, scaleMinMax = Vector2(0.6f, 2f)),
            ),
        )
        panelEntity(
            "precog",
            arcPose(RIGHT_ARC_ANGLE, PRECOG_PANEL_Y),
            listOf(
                Panel(R.id.xr_precog_panel, MeshCollision.LineTest),
                Transform(arcPose(RIGHT_ARC_ANGLE, PRECOG_PANEL_Y)),
                Scale(Vector3(1f)),
                IsdkGrabbable(movementType = IsdkGrabMovementType.Direct),
                IsdkGrabConstraints(maxGrabbers = 2, scaleMinMax = Vector2(0.6f, 2f)),
            ),
        )
        // A headset cannot press Super+T, so the room opens with a terminal beside the launcher.
        openTerminal()
    }

    /**
     * A terminal the launcher asked for: registered and placed here rather than opened as a window activity. The
     * panels are registered one by one because each holds its own window's view.
     */
    override fun roomShowCard(text: String): Boolean {
        val card = text.trim()
        if (card.isEmpty()) return false
        roomCards = (listOf(card) + roomCards).distinct().take(5)
        return true
    }

    override fun roomFocusPanel(name: String): Boolean {
        val entity = roomPanels[name] ?: return false
        entity.setComponent(Transform(Pose(Vector3(0f, 1.45f, 1.7f))))
        return true
    }

    override fun roomTerminal(window: TerminalWindows.Window): Boolean {
        // One blueprint, several instances: the creator takes the next window waiting in the queue, in the order the
        // panels are spawned.
        pendingTerminals.addLast(window)
        val index = terminals++
        Entity.create(
            listOf(
                Panel(R.id.xr_terminal_panel, MeshCollision.LineTest),
                Transform(Pose(Vector3(TERMINAL_OFFSET - index * (TERMINAL_WIDTH + TERMINAL_GAP), 1.4f, 2f))),
                Grabbable(),
            ),
        )
        return true
    }

    /** Opens the room's own terminal: a window the scene shows, not one the launcher would open as a panel. */
    private fun openTerminal() {
        // A panel is bigger than a phone window: the font is scaled so the grid stays readable at arm's length.
        val window = runtime.terminalWindows.add(null, "Terminal", null, runtime.terminalFont.size * SCENE_FONT_SCALE)
        roomTerminal(window)
    }

    /** A terminal in the room: the view the separate window activity hosts, bound to [window]'s session. */
    private fun terminalView(
        context: android.content.Context,
        window: TerminalWindows.Window,
    ): android.view.View {
        val font = runtime.terminalFont
        val view = NativeTerminalView(context)
        val sink = KeyboardSink(context, runtime.keyboard)
        view.emPx = font.emPx(window.ownSize ?: font.size)
        view.padPx = font.padPx
        view.colors = TerminalColors.from(runtime.themes.current?.colors.orEmpty())
        view.onTap = {
            if (view.endedCode != null) {
                restartTerminal(view, window)
            } else if (!sink.showing) {
                sink.show()
            }
        }
        view.onGrid = { _, _, _, _ -> startTerminal(view, window) }
        window.session?.let { view.session = it }
        window.onEnd = { view.post { view.markEnded(window.session?.exitCode) } }
        // Faces are read off the guest's font, which takes a moment; the session starts once they are in.
        scope.launch {
            view.faces = runtime.terminalWindows.faces(font.family)
            startTerminal(view, window)
        }
        // The room's keyboard goes to the terminal, the way the window activity takes it on focus.
        runtime.keyboard.target = view
        view.keyboardFocus = true
        return FrameLayout(context).apply {
            addView(view, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT))
            addView(sink, FrameLayout.LayoutParams(1, 1))
        }
    }

    private fun startTerminal(
        view: NativeTerminalView,
        window: TerminalWindows.Window,
    ) {
        if (window.session != null || view.columns == 0) return
        view.session =
            runCatching { runtime.terminalWindows.start(window, view.columns, view.rows, view.cellWidth, view.cellHeight) }
                .getOrNull()
        if (view.session == null) {
            Log.w("xr", "can't start the terminal")
            runtime.terminalWindows.close(window)
        }
    }

    private fun restartTerminal(
        view: NativeTerminalView,
        window: TerminalWindows.Window,
    ) {
        val code = view.endedCode
        view.clearEnded()
        view.session = null
        val restarted =
            runCatching { runtime.terminalWindows.restart(window, view.columns, view.rows, view.cellWidth, view.cellHeight) }
                .getOrElse { error ->
                    Log.w("xr", "can't restart the terminal", error)
                    null
                }
        view.session = restarted
        if (restarted == null) view.markEnded(code)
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
                    val window = pendingTerminals.removeFirstOrNull()
                    if (window == null) {
                        TextView(context).apply { text = "TERMINAL"; setTextColor(0xFFFFFFFF.toInt()) }
                    } else {
                        // The panel must show something even if the terminal cannot start, so a failure is visible in
                        // the room instead of leaving a dark rectangle.
                        runCatching { terminalView(context, window) }.getOrElse { error ->
                            Log.e("xr", "terminal view failed", error)
                            TextView(context).apply {
                                text = "TERMINAL: ${error.message ?: error.javaClass.simpleName}"
                                setTextColor(0xFFFF8080.toInt())
                                textSize = 28f
                                setBackgroundColor(0xFF302020.toInt())
                            }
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
            PanelRegistration(R.id.xr_ai_panel) {
                config {
                    width = AI_PANEL_WIDTH
                    height = AI_PANEL_HEIGHT
                    layoutWidthInDp = 425f
                    layoutHeightInDp = 480f
                }
                composePanel {
                    setContent {
                        CompositionLocalProvider(
                            LocalOnBackPressedDispatcherOwner provides backOwner,
                            LocalActivityResultRegistryOwner provides backOwner,
                        ) {
                            RoomAiPanel(runtime)
                        }
                    }
                }
            },
            PanelRegistration(R.id.xr_memory_panel) {
                config {
                    width = MEMORY_PANEL_WIDTH
                    height = MEMORY_PANEL_HEIGHT
                    layoutWidthInDp = 425f
                    layoutHeightInDp = 480f
                }
                composePanel {
                    setContent {
                        CompositionLocalProvider(
                            LocalOnBackPressedDispatcherOwner provides backOwner,
                            LocalActivityResultRegistryOwner provides backOwner,
                        ) {
                            MemoryPanel()
                        }
                    }
                }
            },
            PanelRegistration(R.id.xr_precog_panel) {
                config {
                    width = PRECOG_PANEL_WIDTH
                    height = PRECOG_PANEL_HEIGHT
                    layoutWidthInDp = 425f
                    layoutHeightInDp = 480f
                }
                composePanel {
                    setContent {
                        PrecogPanel(runtime, roomCards)
                    }
                }
            },
        )

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        // The room's terminal gets the keys the launcher would have sent it.
        if (event.keyCode != KeyEvent.KEYCODE_BACK && runtime.keyboard.handle(event)) return true
        return super.dispatchKeyEvent(event)
    }

    // Back leaves the room for the plain panel, the way the user came in. Suppressed rather than routed through a
    // dispatcher: AppSystemActivity is a plain Activity, and Horizon sends the key to the app, not to a window.
    @SuppressLint("GestureBackNavigation")
    override fun onKeyUp(
        keyCode: Int,
        event: KeyEvent?,
    ): Boolean {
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

        /** The terminal's font in the room, three times the phone's: the panel holds many more columns. */
        const val SCENE_FONT_SCALE = 3.0

        /** Terminals stand in a row to the left of the launcher, a hand's width apart. */
        const val TERMINAL_WIDTH = 1.35f
        const val TERMINAL_HEIGHT = 0.96f
        const val TERMINAL_OFFSET = -1.45f
        const val TERMINAL_GAP = 0.15f

        const val AI_PANEL_WIDTH = 1.15f
        const val AI_PANEL_HEIGHT = 1.3f
        const val AI_PANEL_Y = 1.45f
        const val AI_ANGLE = 20f

        const val RIGHT_ARC_ANGLE = 38f

        const val MEMORY_PANEL_WIDTH = 1f
        const val MEMORY_PANEL_HEIGHT = 1.05f
        const val MEMORY_PANEL_Y = 0.95f

        const val PRECOG_PANEL_WIDTH = 1f
        const val PRECOG_PANEL_HEIGHT = 1.05f
        const val PRECOG_PANEL_Y = 2.05f
    }
}

@Composable
private fun RoomAiPanel(runtime: Runtime) {
    val session = runtime.voice
    DisposableEffect(session) {
        session.openedAnew(null)
        session.opened()
        onDispose { session.closed() }
    }
    VoiceScreen(runtime, opens = 0, shown = true, onExit = {}, autoListen = false)
}
