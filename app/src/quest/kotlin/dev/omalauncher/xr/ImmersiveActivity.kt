package dev.omalauncher.xr

import android.graphics.Bitmap
import android.net.Uri
import android.os.Bundle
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
import com.meta.spatial.core.Color4
import com.meta.spatial.core.Entity
import com.meta.spatial.core.Pose
import com.meta.spatial.core.Query
import com.meta.spatial.core.Quaternion
import com.meta.spatial.core.SpatialFeature
import com.meta.spatial.core.Vector3
import com.meta.spatial.runtime.ReferenceSpace
import com.meta.spatial.toolkit.AppSystemActivity
import com.meta.spatial.toolkit.AvatarBody
import com.meta.spatial.toolkit.CylinderShapeOptions
import com.meta.spatial.toolkit.DpDisplayOptions
import com.meta.spatial.toolkit.Material
import com.meta.spatial.toolkit.Mesh
import com.meta.spatial.toolkit.MeshCollision
import com.meta.spatial.toolkit.Panel
import com.meta.spatial.toolkit.PanelRegistration
import com.meta.spatial.toolkit.Transform
import com.meta.spatial.toolkit.UIPanelSettings
import com.meta.spatial.toolkit.ViewPanelRegistration
import com.meta.spatial.toolkit.fromSphere
import com.meta.spatial.vr.VRFeature
import dev.omalauncher.App
import dev.omalauncher.R
import dev.omalauncher.ui.home.LauncherRoot
import dev.omalauncher.ui.home.LauncherState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.atan2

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

    private var launcherPanel: Entity? = null
    private var backdropPanel: Entity? = null

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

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

        // Behind everything, so a scene without a wallpaper is not a black void: the runtime's skybox mesh, unlit
        // and tinted to the launcher's dark backdrop.
        Entity.create(
            listOf(
                Mesh(Uri.parse("mesh://skybox")),
                Material().apply {
                    unlit = true
                    baseColor = Color4(0.07f, 0.07f, 0.09f, 1.0f)
                },
                Transform(Pose(Vector3(0f, 0f, 0f))),
            ),
        )

        // The wallpaper, wrapping the user: a cylinder around the panel rather than a flat screen behind it. It
        // follows the head as well, or a user standing outside its radius would see the launcher behind its wall.
        backdropPanel =
            Entity.create(
                listOf(
                    Panel(R.id.xr_backdrop, MeshCollision.NoCollision),
                    Transform(Pose(Vector3(0f, 1.7f, 0f))),
                ),
            )

        // Two copies of the launcher, to tell which way a panel faces: the right one as-is, the left one turned round.
        // TEMP until the pointer works; then only one stays.
        launcherPanel =
            Entity.create(
                listOf(
                    Panel(R.id.xr_launcher_panel, MeshCollision.LineTest),
                    Transform(Pose(Vector3(0f, 1.5f, -2f), Quaternion(0f, 180f, 0f))),
                ),
            )
        // The scene's own axes are not the user's: put the launcher where the head is and a step in front of it, so
        // the window is in view whatever way the SDK calls forward.
        scope.launch {
            repeat(HEAD_TRIES) {
                val head = headPose()
                if (head != null) {
                    placeInFrontOf(head)
                    return@launch
                }
                delay(HEAD_RETRY_MS)
            }
        }
    }

    private fun headPose(): Pose? =
        Query.where { has(AvatarBody.id) }
            .eval()
            .firstOrNull { it.isLocal() }
            ?.getComponent<AvatarBody>()
            ?.head
            ?.getComponent<Transform>()
            ?.transform

    private fun placeInFrontOf(head: Pose) {
        val forward = head.forward()
        val at = head.t.add(forward.times(DISTANCE))
        val toHead = head.t.sub(at)
        val yaw = Math.toDegrees(atan2(-toHead.x.toDouble(), -toHead.z.toDouble())).toFloat()
        launcherPanel?.setComponent(Transform(Pose(at, Quaternion(0f, yaw, 0f))))
        // The cylinder is centred on the user, so the launcher is always inside it, and turned the same way as the
        // launcher, so the mural stays where it was before the user moved.
        backdropPanel?.setComponent(Transform(Pose(head.t, Quaternion(0f, yaw, 0f))))
    }

    override fun registerPanels(): List<PanelRegistration> =
        listOf(
            ViewPanelRegistration(
                R.id.xr_backdrop,
                dynamicViewCreator = { _, context: android.content.Context -> BackdropView(context, ::wallpaperNow, SCRIM) },
                settingsCreator = {
                    UIPanelSettings(
                        shape = CylinderShapeOptions(radius = RADIUS, width = 2f * Math.PI.toFloat() * RADIUS, height = 8f),
                        display = DpDisplayOptions(width = 2048f, height = 1024f),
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

    private companion object {
        /** The launcher's own dark backdrop, so the wallpaper reads as a background and not as content. */
        const val SCRIM = 0xFF101116.toInt()

        /** Far enough that the launcher panel reads as a window, close enough to fill the view. */
        const val RADIUS = 4f

        /** Where the launcher hangs from the head, and how long to wait for the head to be tracked. */
        const val DISTANCE = 2f
        const val HEAD_TRIES = 40
        const val HEAD_RETRY_MS = 150L
    }
}
