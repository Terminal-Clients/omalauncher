package dev.omalauncher.xr

import android.net.Uri
import android.os.Bundle
import com.meta.spatial.core.Color4
import com.meta.spatial.core.Entity
import com.meta.spatial.core.Pose
import com.meta.spatial.core.SpatialFeature
import com.meta.spatial.core.Vector3
import com.meta.spatial.runtime.ReferenceSpace
import com.meta.spatial.toolkit.ActivityPanelRegistration
import com.meta.spatial.toolkit.AppSystemActivity
import com.meta.spatial.toolkit.DpDisplayOptions
import com.meta.spatial.toolkit.Material
import com.meta.spatial.toolkit.Mesh
import com.meta.spatial.toolkit.Panel
import com.meta.spatial.toolkit.PanelRegistration
import com.meta.spatial.toolkit.QuadShapeOptions
import com.meta.spatial.toolkit.Transform
import com.meta.spatial.toolkit.UIPanelSettings
import com.meta.spatial.vr.VRFeature
import dev.omalauncher.MainActivity
import dev.omalauncher.R

/**
 * The launcher inside its own space instead of a bare Horizon panel: the launcher activity is embedded as a panel
 * with a backdrop behind it, so the wallpaper can surround the window the way the Home environment does.
 *
 * Hybrid app: the same APK still opens [MainActivity] as an ordinary 2D panel; this activity is launched from the
 * launcher itself and handed back with Back.
 */
class ImmersiveActivity : AppSystemActivity() {
    override fun registerFeatures(): List<SpatialFeature> = listOf(VRFeature(this))

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
    }

    override fun onSceneReady() {
        super.onSceneReady()
        scene.setReferenceSpace(ReferenceSpace.LOCAL_FLOOR)
        // Looking at the panel from where the user stands: the origin sits a step back, facing -z.
        scene.setViewOrigin(0.0f, 0.0f, 0.4f, 180.0f)
        scene.enableHolePunching(false)

        // A placeholder backdrop until the wallpaper texture is wired: the runtime's skybox mesh, unlit and tinted,
        // so the scene is not a black void while the panel is laid out.
        Entity.create(
            listOf(
                Mesh(Uri.parse("mesh://skybox")),
                Material().apply {
                    unlit = true
                    baseColor = Color4(0.11f, 0.12f, 0.16f, 1.0f)
                },
                Transform(Pose(Vector3(0f, 0f, 0f))),
            ),
        )

        // The launcher panel: the same 500x800 dp the plain 2D panel gets, so its layout does not change.
        Entity.create(
            listOf(
                Panel(R.id.xr_launcher_panel),
                Transform(Pose(Vector3(0f, 1.35f, -1.9f))),
            ),
        )
    }

    override fun registerPanels(): List<PanelRegistration> =
        listOf(
            ActivityPanelRegistration(
                R.id.xr_launcher_panel,
                classIdCreator = { MainActivity::class.java },
                settingsCreator = {
                    UIPanelSettings(
                        shape = QuadShapeOptions(width = 1.15f, height = 1.84f),
                        display = DpDisplayOptions(width = 500f, height = 800f),
                    )
                },
            ),
        )
}
