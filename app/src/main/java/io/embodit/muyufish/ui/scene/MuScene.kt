package io.embodit.muyufish.ui.scene

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.ui.graphics.Color
import com.pico.spatial.core.container.SpatialViewContent
import com.pico.spatial.core.ecs.CollisionComponent
import com.pico.spatial.core.ecs.DirectionalLightComponent
import com.pico.spatial.core.ecs.Entity
import com.pico.spatial.core.ecs.HoverEffectComponent
import com.pico.spatial.core.ecs.InteractableComponent
import com.pico.spatial.core.ecs.ModelEntity
import com.pico.spatial.core.ecs.SceneUpdateContext
import com.pico.spatial.core.ecs.System
import com.pico.spatial.core.ecs.TransformComponent
import com.pico.spatial.core.ecs.resource.Material
import com.pico.spatial.core.ecs.resource.MeshResource
import com.pico.spatial.core.ecs.resource.PhysicsMaterialResource
import com.pico.spatial.core.ecs.resource.ShapeResource
import com.pico.spatial.core.ecs.resource.TextureResource
import com.pico.spatial.core.ecs.resource.UnlitMaterial
import com.pico.spatial.core.math.Color4
import com.pico.spatial.core.math.Quat
import com.pico.spatial.core.math.Vector3
import io.embodit.muyufish.R
import io.embodit.muyufish.data.AnchorOutcome
import io.embodit.muyufish.domain.Bounce
import io.embodit.muyufish.domain.Contact
import io.embodit.muyufish.domain.FishGeo
import io.embodit.muyufish.domain.FishPose
import io.embodit.muyufish.domain.GrabBy
import io.embodit.muyufish.domain.GrabDrag
import io.embodit.muyufish.domain.GrabZone
import io.embodit.muyufish.domain.HeadPose
import io.embodit.muyufish.domain.HeldMallet
import io.embodit.muyufish.domain.MalletAt
import io.embodit.muyufish.domain.MalletPose
import io.embodit.muyufish.domain.MalletRig
import io.embodit.muyufish.domain.MoveGate
import io.embodit.muyufish.domain.P2
import io.embodit.muyufish.domain.Placing
import io.embodit.muyufish.domain.Quat4
import io.embodit.muyufish.domain.Strike
import io.embodit.muyufish.domain.StrikeDetector
import io.embodit.muyufish.domain.Target
import io.embodit.muyufish.domain.Timbre
import io.embodit.muyufish.domain.Vec3
import io.embodit.muyufish.domain.FloatPool
import io.embodit.muyufish.domain.Milestones
import io.embodit.muyufish.domain.Zone
import io.embodit.muyufish.domain.easeOut
import io.embodit.muyufish.domain.zoneTarget
import io.embodit.muyufish.platform.MuLog
import io.embodit.muyufish.platform.SavedPlacement
import io.embodit.muyufish.platform.Store
import io.embodit.muyufish.platform.anchor.WorldAnchorGateway
import io.embodit.muyufish.platform.input.Controllers
import io.embodit.muyufish.platform.input.HandInput
import io.embodit.muyufish.platform.input.HandSample
import io.embodit.muyufish.platform.input.InputSource
import io.embodit.muyufish.platform.tracking.HeadTracker
import io.embodit.muyufish.ui.FloatReq
import io.embodit.muyufish.ui.Follow
import io.embodit.muyufish.ui.MuController
import io.embodit.muyufish.ui.PlaceMode
import io.embodit.muyufish.ui.Tab
import io.embodit.muyufish.ui.UiState
import io.embodit.muyufish.ui.components.localizedResources
import io.embodit.muyufish.ui.theme.MuColors
import io.embodit.muyufish.ui.window.WindowCtl
import kotlin.math.abs
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** The open scene (debug hooks and the frame system talk to it). Main thread only. */
internal object ActiveScene {
    var current: MuScene? = null
}

/** The one per-frame ECS system (`registerSystem` in MuScreen). */
class MuFrameSystem : System() {
    override fun update(context: SceneUpdateContext) {
        ActiveScene.current?.onFrame()
    }
}

/**
 * The Stage (Full Space, Mixed): the tray with the cushion, the wooden fish (Tripo GLB, candidate A), the mallet and its
 * little pillow, the paper lamp, the 面板 tag; the hand model, the controllers' mallets, contact glow, floating text.
 * Per frame ([onFrame]): head → startup / placing / moving; striking tips (controller mallets, the hand-held mallet,
 * bare fingertips) → [StrikeDetector] → [MuController.onStrike]; taps (BoardInput) → [tap]; the beat clock; visuals.
 * Main thread only.
 */
class MuScene {
    private val main = Handler(Looper.getMainLooper())
    private var scope: CoroutineScope? = null
    private var buildJob: Job? = null
    private var context: Context? = null
    private var store: Store? = null
    val head = HeadTracker()
    val controllers = Controllers()
    val hands = HandInput()
    val anchors = WorldAnchorGateway()

    private var stageRoot: Entity? = null
    private var trayRoot: Entity? = null
    private var fishGroup: Entity? = null
    private var fishBody: Entity? = null
    private var shared: SharedResources? = null
    private var mats: MuMaterials? = null
    private var meshes: MuMeshes? = null
    private var built = false
    private var attached = false

    var timbre: Timbre = Timbre.MID
        private set
    private val detector = StrikeDetector(timbre)
    val mallet = HeldMallet()

    /** The placed (or being placed) pose; null before the first decision. */
    var pose: FishPose? = null
        private set
    private var savedPose: FishPose? = null
    private var placeTurnDeg = 0f

    // parts
    private var restMallet: Entity? = null
    private var restMalletHolder: Entity? = null
    private var liveMallet: Entity? = null
    private val padMallets = HashMap<Boolean, Entity>()
    private var lampHolder: Entity? = null
    private var lampShade: Part? = null
    private var tagHolder: Entity? = null
    private var tagFace: Part? = null
    private var trayHolder: Entity? = null
    private var cushion: Entity? = null
    private var strikeSpot: Part? = null
    private val zoneHolders = HashMap<Zone, Entity>()
    private val glowSpots = ArrayList<Part>()
    private var handModel: HandModel? = null
    private var trayOutline: LinePool? = null
    private var placeOutline: LinePool? = null
    private val lampMats = ArrayList<Material>()
    private val spotMats = ArrayList<Material>()
    private var tagMats: Pair<UnlitMaterial, UnlitMaterial>? = null
    private var tagLang = ""

    // floating text
    private class Floater(val part: Part, val mat: UnlitMaterial) {
        var req: FloatReq? = null
        var key = ""
        var startMs = 0L
        var xOff = 0f
        var slot = 0
        var scale = 1f
        var driftX = 0f
        var driftZ = 0f
        var lift = 0f
        var life = 900L
    }
    private val floaters = ArrayList<Floater>()

    /**
     * Text textures (D59, v0.1.1 crash: "setBaseColorTexture with a closed TextureResource"): made global on the main
     * thread right after creation, cached by text, and only closed when the scene goes away, never while a material
     * may still show them.
     */
    private val textTex = HashMap<String, TextureResource>()
    private val texPending = HashSet<String>()
    private var nextFloater = 0
    private var milestoneRing: Part? = null

    // live state
    private val grab = GrabDrag()
    private val moveGate = MoveGate()
    @Volatile private var systemHeld = false
    private var lastFrameMs = 0L
    private var startMs = 0L
    private var firstHeadMs = 0L
    private var diagDone = 0
    private var startupDone = false
    private val lastTip = HashMap<String, Vec3>()
    private var strikeAtMs = 0L
    private var strikeVel = 0.8f
    private var flickAtMs = 0L
    private var touchingNow = false
    private val contactPoints = ArrayList<Vec3>()
    private val touchingIds = HashSet<String>()
    private var lastPhysicalMs = 0L
    private val handSeenMs = LongArray(2)
    private val lastHandStrikeMs = LongArray(2)
    private val padWasTrig = HashMap<Boolean, Boolean>()
    private val handWasPinch = HashMap<Boolean, Boolean>()
    private var hoverTray = false

    /** The floating mallet's animation: from where, to where, when (tap strikes, design T1 / T3 / T5). */
    private var malletAnim: Triple<MalletPose, Long, Zone?>? = null
    private var malletFrom: MalletPose? = null
    private var switchAtMs = 0L
    private var switchFrom: Timbre? = null

    /** Debug `freeze`: keeps a short-lived thing on screen ("float", "strike", "touch"). */
    var frozen: String? = null

    /** Set by MuScreen from LocalHandControllerHaptic. */
    var haptic: com.pico.spatial.ui.platform.SpatialHandControllerHaptic? = null

    // =========================================================================================== lifecycle

    fun attach(content: SpatialViewContent, ctx: Context) {
        if (attached) detach()
        context = ctx.applicationContext
        store = Store(ctx)
        startMs = SystemClock.elapsedRealtime()
        scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
        val root = Entity()
        runCatching { root.setName("stageRoot") }
        content.addEntity(root)
        // an entity added to the SpatialView is not at the Stage origin (Spatial Ruler): move the root once
        val offset = root.convertPositionFrom(Vector3(0f, 0f, 0f), null)
        val rotation = root.convertRotationFrom(Quat.identity(), null)
        root.components[TransformComponent::class.java]?.apply {
            setPosition(offset)
            setQuaternion(rotation)
        }
        stageRoot = root
        head.start()
        controllers.start()
        hands.start()
        anchors.start()
        timbre = MuController.state.value.prefs.timbre
        detector.timbre = timbre
        mallet.reset()
        ActiveScene.current = this
        attached = true
        MuController.sceneHooks = hooks
        buildJob = scope?.launch { build(root) }
        WindowCtl.openWindow("start")
        MuLog.i("FRAME scene attached root offset=${MuLog.pos(Vec3(offset.x, offset.y, offset.z))}")
    }

    fun pause() {
        hands.stop()
        controllers.stop()
        grab.cancel()?.let { setPose(it) }
        if (MuController.state.value.place == PlaceMode.MOVING) MuController.set("pause") { it.copy(place = PlaceMode.NONE) }
    }

    fun resume() {
        if (!attached) return
        controllers.start()
        hands.start()
        // design: the mallet is back on its pillow after every return from the background
        mallet.reset()
        detector.reset()
    }

    fun detach() {
        if (!attached) return
        attached = false
        if (ActiveScene.current === this) ActiveScene.current = null
        if (MuController.sceneHooks === hooks) MuController.sceneHooks = null
        main.removeCallbacksAndMessages(null)
        buildJob?.cancel()
        scope?.cancel()
        scope = null
        releaseTrackers()
        handModel = null
        glowSpots.clear()
        floaters.clear()
        runCatching { stageRoot?.destroy(true) }
        stageRoot = null
        trayRoot = null
        fishGroup = null
        textTex.values.forEach { runCatching { it.close() } }
        textTex.clear()
        shared?.close()
        shared = null
        built = false
        MuController.set("detach") { it.copy(built = false) }
        MuLog.i("FRAME scene detached")
    }

    private fun releaseTrackers() {
        head.stop()
        controllers.stop()
        hands.stop()
        anchors.stop()
    }

    // =========================================================================================== build

    private suspend fun build(root: Entity) {
        delay(80)
        val sh = SharedResources()
        shared = sh
        val m = MuMaterials(sh)
        mats = m
        val ms = MuMeshes(sh)
        meshes = ms
        for (step in ms.steps) {
            step()
            delay(8)
        }
        // light (B24): one warm key light; the fish GLB and the wood parts are PBR
        val light = Entity()
        runCatching { light.setName("keyLight") }
        light.components.set(DirectionalLightComponent(Color4(1f, 0.96f, 0.9f, 1f), LIGHT_LUX, true))
        root.addChild(light)
        light.setLocal(rotation = Quat4.fromTo(Vec3(0f, 0f, -1f), Vec3(0.3f, -1f, -0.5f).normalized()))

        val tray = Entity()
        runCatching { tray.setName("trayRoot") }
        root.addChild(tray)
        tray.enabled = false
        trayRoot = tray
        val physics = sh.keep(PhysicsMaterialResource()) // sh.keep() = toGlobal() (D59), closed with the scene

        // the tray: its holder carries the collider (system drag start for eye-hand / hand ray) and the hover highlight
        val th = Entity()
        runCatching { th.setName(Target.TRAY.id) }
        tray.addChild(th)
        th.setLocal(position = Vec3(0f, -FishGeo.TRAY_T / 2, 0f))
        // gate:allow geometry invisible tray collider (the tray mesh below is its visible child)
        th.components.set(CollisionComponent(collisionShape = listOf(sh.keep(ShapeResource.createBox(Vector3(FishGeo.TRAY_W, FishGeo.TRAY_T + 0.01f, FishGeo.TRAY_D)))), physicsMaterial = physics)) // sh.keep() = toGlobal() (D59)
        th.components.set(InteractableComponent())
        th.components.set(HoverEffectComponent())
        // gate:allow geometry tray: design assets[1] procedural light-wood tray 0.40 × 0.016 × 0.28 with 6 mm rounded corners (gate B)
        val trayMesh = sh.keep(MeshResource.createBox(Vector3(FishGeo.TRAY_W, FishGeo.TRAY_T, FishGeo.TRAY_D), cornerRadius = 0.006f))
        th.addChild(ModelEntity(trayMesh, m.pbr(MuColors.TrayWood, 0.62f)).also { runCatching { it.setName("trayMesh") } })
        trayHolder = th

        // the fish group (scaled per timbre): cushion, fish, strike zones
        val g = Entity()
        runCatching { g.setName("fishGroup") }
        tray.addChild(g)
        fishGroup = g
        val cu = Entity()
        g.addChild(cu)
        cushion = cu
        // gate:allow geometry cushion: design assets[1] procedural indigo cushion Ø 0.2025 × 0.03 (gate B)
        val cushionMesh = sh.keep(MeshResource.createCylinder(radius = FishGeo.CUSHION_R, height = FishGeo.CUSHION_H))
        cu.addChild(ModelEntity(cushionMesh, m.pbr(MuColors.Cushion, 0.85f)).also { it.setLocal(position = Vec3(0f, FishGeo.CUSHION_H / 2, 0f)) })
        // gate:allow geometry cushion gold edge: a 4 mm gold thread band round the cushion's top (design "金线边")
        val rimMesh = sh.keep(MeshResource.createCylinder(radius = FishGeo.CUSHION_R + 0.0015f, height = 0.004f))
        cu.addChild(ModelEntity(rimMesh, m.pbr(MuColors.Gold, 0.4f, 0.6f)).also { it.setLocal(position = Vec3(0f, FishGeo.CUSHION_H - 0.004f, 0f)) })
        val body = Entity()
        runCatching { body.setName("fishBody") }
        g.addChild(body)
        body.setLocal(position = Vec3(0f, FishGeo.CUSHION_H, 0f))
        fishBody = body
        // contact shadow on the cushion under the fish
        Part(body, ms.disc, m.sheer(MuColors.Shadow, 0.3f), "fishShadow").placeFacing(Vec3(0f, 0.0015f, 0f), Vec3(FishGeo.FISH_W * 1.05f, 1f, FishGeo.FISH_W * 1.05f), Vec3.UP)

        // strike zones (s = 1 inside the group): collider + Interactable + system HoverEffect, a visible mark as child
        for (z in Zone.entries) {
            val (c, size) = FishGeo.zoneBox(Timbre.MID, z)
            val h = Entity()
            runCatching { h.setName(zoneTarget(z).id) }
            g.addChild(h)
            h.setLocal(position = c)
            // gate:allow geometry invisible strike-zone collider (design input.targets: three boxes side by side)
            h.components.set(CollisionComponent(collisionShape = listOf(sh.keep(ShapeResource.createBox(Vector3(size.x, size.y, size.z)))), physicsMaterial = physics)) // sh.keep() = toGlobal() (D59)
            h.components.set(InteractableComponent())
            h.components.set(HoverEffectComponent())
            zoneHolders[z] = h
        }
        for (k in 0..8) {
            val a = k / 8f
            lampMats += m.unlit(lerp(lerp(MuColors.LampBase, MuColors.LampPaper, 0.7f), Color.White, a))
            spotMats += m.unlit(lerp(MuColors.FishStandIn, MuColors.StrikeSpot, 0.12f + 0.88f * a))
        }
        // the polished strike spot (centre) and the two wear marks: children of their zones (the hover lights them)
        for (z in Zone.entries) {
            val p = FishGeo.strikePoint(Timbre.MID, z)
            val n = FishGeo.surfacePoint(Timbre.MID, p + Vec3(0f, 0.01f, 0f)).second
            val holder = zoneHolders[z] ?: continue
            val d = if (z == Zone.CENTER) 0.022f else 0.012f
            val part = Part(holder, ms.disc, if (z == Zone.CENTER) spotMats[0] else m.sheer(MuColors.StrikeSpot, 0.35f), "mark:${z.id}")
            part.placeFacing(p + n * 0.0015f - FishGeo.zoneBox(Timbre.MID, z).first, Vec3(d, 1f, d), n)
            if (z == Zone.CENTER) strikeSpot = part
        }

        // the resting mallet (with its collider) and its pillow
        val mh = Entity()
        runCatching { mh.setName(Target.MALLET.id) }
        tray.addChild(mh)
        val rh = FishGeo.restHead()
        val mid = rh - FishGeo.REST_DIR * (FishGeo.MALLET_LEN / 2 - FishGeo.HEAD_LEN / 2)
        mh.setLocal(position = mid)
        // gate:allow geometry invisible mallet collider (design: capsule r 0.02, here a 4 × 4 × 24 cm box)
        mh.components.set(CollisionComponent(collisionShape = listOf(sh.keep(ShapeResource.createBox(Vector3(0.04f, 0.04f, FishGeo.MALLET_LEN)))), physicsMaterial = physics)) // sh.keep() = toGlobal() (D59)
        mh.components.set(InteractableComponent())
        mh.components.set(HoverEffectComponent())
        restMalletHolder = mh
        val headMesh = sh.keep(MeshResource.createCylinder(radius = FishGeo.HEAD_R, height = FishGeo.HEAD_LEN)) // gate:allow geometry mallet head: design assets[1] procedural rubber head Ø 0.032 × 0.05 (gate B)
        val handleMesh = sh.keep(MeshResource.createCylinder(radius = FishGeo.HANDLE_R, height = FishGeo.MALLET_LEN - FishGeo.HEAD_LEN)) // gate:allow geometry mallet handle: design assets[1] procedural light-wood handle Ø 0.012 × 0.19 (gate B)
        val headMat = m.pbr(MuColors.MalletHead, 0.8f)
        val woodMat = m.pbr(MuColors.MalletWood, 0.55f)
        fun malletModel(parent: Entity, name: String): Entity {
            val e = Entity()
            runCatching { e.setName(name) }
            parent.addChild(e)
            e.addChild(ModelEntity(headMesh, headMat))
            e.addChild(ModelEntity(handleMesh, woodMat).also { it.setLocal(position = Vec3(0f, -(FishGeo.HEAD_LEN / 2 + (FishGeo.MALLET_LEN - FishGeo.HEAD_LEN) / 2), 0f)) })
            return e
        }
        restMallet = malletModel(mh, "malletRest").also { it.setLocal(position = rh - mid, rotation = Quat4.fromTo(Vec3.UP, FishGeo.REST_DIR)) }
        liveMallet = malletModel(tray, "malletLive").also { it.enabled = false }
        padMallets[true] = malletModel(root, "malletPadR").also { it.enabled = false }
        padMallets[false] = malletModel(root, "malletPadL").also { it.enabled = false }
        // gate:allow geometry mallet pillow: design assets[1] procedural 0.03 × 0.012 × 0.02 wood rest (decoration, no collider)
        val pillowMesh = sh.keep(MeshResource.createBox(Vector3(0.03f, 0.012f, 0.02f), cornerRadius = 0.003f))
        tray.addChild(ModelEntity(pillowMesh, woodMat).also { it.setLocal(position = Vec3(FishGeo.MALLET_REST_X, 0.006f, -0.085f)) })
        Part(tray, ms.disc, m.sheer(MuColors.Shadow, 0.25f), "malletShadow").placeFacing(Vec3(FishGeo.MALLET_REST_X, 0.0008f, 0f), Vec3(0.045f, 1f, 0.25f), Vec3.UP)

        // the paper lamp (collider only while a beat run is going)
        val lh = Entity()
        runCatching { lh.setName(Target.LAMP.id) }
        tray.addChild(lh)
        lh.setLocal(position = FishGeo.LAMP + Vec3(0f, FishGeo.LAMP_H / 2, 0f))
        lampHolder = lh
        // gate:allow geometry lamp base: design assets[1] procedural dark-wood lamp base (gate B)
        val baseMesh = sh.keep(MeshResource.createCylinder(radius = FishGeo.LAMP_R + 0.002f, height = 0.012f))
        lh.addChild(ModelEntity(baseMesh, m.pbr(MuColors.LampBase, 0.6f)).also { it.setLocal(position = Vec3(0f, -FishGeo.LAMP_H / 2 + 0.006f, 0f)) })
        // gate:allow geometry lamp shade: design assets[1] procedural warm-white paper shade, self-lit (gate B)
        val shadeMesh = sh.keep(MeshResource.createCylinder(radius = FishGeo.LAMP_R, height = FishGeo.LAMP_H - 0.014f))
        lampShade = Part(lh, shadeMesh, lampMats[0], "lampShade").also { it.place(Vec3(0f, 0.007f, 0f), Vec3(1f, 1f, 1f)) }

        // the 面板 tag (collider only while the window is closed)
        val tg = Entity()
        runCatching { tg.setName(Target.TAG.id) }
        tray.addChild(tg)
        tg.setLocal(position = FishGeo.TAG + Vec3(0f, 0.016f, 0f), rotation = Quat4.axisAngle(Vec3.RIGHT, Math.toRadians(-20.0).toFloat()))
        tagHolder = tg
        // gate:allow geometry tag: design assets[1] procedural 0.06 × 0.028 × 0.008 wooden tag (gate B)
        val tagMesh = sh.keep(MeshResource.createBox(Vector3(FishGeo.TAG_W, FishGeo.TAG_H, 0.008f), cornerRadius = 0.002f))
        tg.addChild(ModelEntity(tagMesh, m.pbr(MuColors.LampBase, 0.6f)))
        val tm = m.textured()
        val tmLit = m.textured()
        tagMats = tm to tmLit
        tagFace = Part(tg, ms.quad, tm, "tagFace").also { it.place(Vec3(0f, 0f, 0.0042f), Vec3(FishGeo.TAG_W * 0.95f, FishGeo.TAG_H * 0.95f, 1f)) }

        // contact glow, hand model, outlines, floating text
        val glow = m.sheer(MuColors.Touch, 0.8f)
        for (i in 0 until GLOW_SPOTS) glowSpots += Part(tray, ms.disc, glow, "contactGlow:$i").also { it.show(false) }
        handModel = HandModel(root, ms.band, ms.disc, m.sheer(MuColors.HandShell, 0.8f), m.sheer(MuColors.HandShell, 0.95f), m.unlit(MuColors.Touch))
        trayOutline = LinePool(tray, ms.band, m.sheer(MuColors.HoverRim, 0.8f), "trayOutline")
        placeOutline = LinePool(root, ms.dashes, m.sheer(MuColors.HoverRim, 0.85f), "placeOutline")
        milestoneRing = Part(tray, ms.ring, m.sheer(MuColors.Gold, 0.7f), "milestoneRing").also { it.show(false) }
        for (i in 0 until FLOATERS) {
            val mat = m.textured()
            floaters += Floater(Part(tray, ms.quad, mat, "float:$i").also { it.show(false) }, mat)
        }
        applyTimbre(timbre, animate = false)
        built = true
        MuController.set("built") { it.copy(built = true) }
        MuLog.i("FRAME scene built")
        loadModel(body)
        refreshTag()
    }

    private fun lerp(a: Color, b: Color, t: Float): Color = Color(a.red + (b.red - a.red) * t, a.green + (b.green - a.green) * t, a.blue + (b.blue - a.blue) * t, 1f)

    private suspend fun loadModel(body: Entity) {
        val c = context ?: return
        if (runCatching { c.assets.open(FISH_ASSET).close() }.isFailure) {
            MuLog.w("MODEL $FISH_ASSET missing")
            return
        }
        val e = runCatching { Entity.loadSuspend("asset://$FISH_ASSET") }.onFailure { MuLog.e("MODEL load failed: $it") }.getOrNull() ?: return
        if (!attached) return
        val holder = Entity()
        runCatching { holder.setName("fishModel") }
        body.addChild(holder)
        holder.addChild(e)
        // D25: bounding box → base centre at the origin, FISH_W wide (s = 1), slot (+Z in the GLB) toward the user
        val b = runCatching { e.getVisualBounds(holder) }.getOrNull()
        if (b != null) {
            val k = FishGeo.FISH_W / (b.halfExtent.x * 2)
            val base = Vec3(b.center.x, b.center.y - b.halfExtent.y, b.center.z)
            e.setLocal(position = base * -k, scale = Vec3(k, k, k))
            MuLog.i(MuLog.f("MODEL fish calibrated k=%.4f extent=(%.3f, %.3f, %.3f) height=%.3f m", k, b.halfExtent.x * 2, b.halfExtent.y * 2, b.halfExtent.z * 2, b.halfExtent.y * 2 * k))
        }
    }

    /** Re-draws the tag carving for the language and the window state (lit = the window is closed). */
    private fun refreshTag() {
        val c = context ?: return
        val (tm, tmLit) = tagMats ?: return
        val lang = MuController.state.value.prefs.lang
        if (tagLang == lang.name) return
        tagLang = lang.name
        val label = localizedResources(c, lang).getString(R.string.tag)
        withTexture("tag:$lang:0", { FloatArt.tag(label, false) }) { tm.setBaseColorTexture(it) }
        withTexture("tag:$lang:1", { FloatArt.tag(label, true) }) { tmLit.setBaseColorTexture(it) }
    }

    /** A global texture from a bitmap (D59: toGlobal right away, kept until the scene closes). Main thread. */
    private fun globalTexture(bmp: android.graphics.Bitmap): TextureResource = TextureResource.create(bmp).also { it.toGlobal() }

    /**
     * The cached texture for [key], or makes it (bitmap on a background thread, texture on the main thread) and then
     * calls [use]. Cached textures are never replaced or closed while attached.
     */
    private fun withTexture(key: String, draw: () -> android.graphics.Bitmap, use: (TextureResource) -> Unit) {
        textTex[key]?.let { return use(it) }
        if (!texPending.add(key)) return
        scope?.launch {
            val bmp = withContext(Dispatchers.IO) { runCatching { draw() }.getOrNull() }
            texPending.remove(key)
            if (bmp == null || !attached) return@launch
            val t = textTex[key] ?: runCatching { globalTexture(bmp) }.onFailure { MuLog.w("TEXTURE $key failed: $it") }.getOrNull()?.also { textTex[key] = it } ?: return@launch
            use(t)
        }
    }

    private fun applyTimbre(t: Timbre, animate: Boolean) {
        val prev = timbre
        timbre = t
        detector.timbre = t
        if (animate && !MuController.state.value.prefs.reducedMotion && prev != t) {
            switchFrom = prev
            switchAtMs = SystemClock.elapsedRealtime()
        } else {
            switchFrom = null
            fishGroup?.setLocal(scale = Vec3(t.scale, t.scale, t.scale))
        }
        MuLog.i("MU/TIMBRE ${t.id} scale=${t.scale}")
    }

    // =========================================================================================== per frame

    fun onFrame() {
        if (!attached) return
        val now = SystemClock.elapsedRealtime()
        lastFrameMs = now
        val hp = head.pose()?.takeIf { validHead(it) }
        if (hp != null && firstHeadMs == 0L) {
            firstHeadMs = now
            MuLog.i("MU/PLACE head ready after ${now - startMs} ms at ${MuLog.pos(hp.position)}")
        }
        if (hp != null && !startupDone && now - firstHeadMs >= 300) startup(hp)
        if (!built) {
            diagnostics(now, hp)
            return
        }
        val s = MuController.state.value
        when (s.place) {
            PlaceMode.PLACING -> placingFrame(s, hp, now)
            PlaceMode.MOVING -> movingFrame(now)
            PlaceMode.NONE -> Unit
        }
        val p = pose
        MuController.stepBeat(SystemClock.elapsedRealtimeNanos())
        if (p != null && s.place == PlaceMode.NONE) playFrame(s, p, hp, now)
        else drawHands(hands.sampleAll(), emptyMap())
        drawFrame(MuController.state.value, hp, now)
        diagnostics(now, hp)
    }

    private fun validHead(h: HeadPose): Boolean {
        val q = h.rotation
        val identity = abs(q.x) < 1e-5f && abs(q.y) < 1e-5f && abs(q.z) < 1e-5f
        return !(h.position.length < 1e-4f && identity)
    }

    /** S00: restore a saved placement that is near and in front, else place again (one press). */
    private fun startup(hp: HeadPose) {
        startupDone = true
        val saved = store?.placement()
        if (saved == null) {
            beginPlacing(hp, fromSettings = false, e3 = false)
            return
        }
        savedPose = saved.pose
        scope?.launch {
            var restored = saved.pose
            if (saved.anchorId != null && saved.anchorPos != null) {
                var r = anchors.loadAll()
                var tries = 1
                while (r is AnchorOutcome.Failed && (r.code == -6 || r.code == -5) && tries < 4) {
                    delay(700)
                    r = anchors.loadAll()
                    tries++
                }
                val rec = (r as? AnchorOutcome.Ok)?.value?.firstOrNull { it.id == saved.anchorId }
                if (rec != null) restored = saved.pose.moved(rec.pose.position - saved.anchorPos)
                MuLog.i("ANCHOR restore found=${rec != null} tries=$tries")
            }
            savedPose = restored
            val h = head.pose() ?: hp
            if (Placing.restorable(h, restored)) {
                setPose(restored)
                MuController.set("restore") { it.copy(place = PlaceMode.NONE, placedOnce = true) }
                MuLog.i("MU/PLACE restored ${MuLog.pos(restored.origin)} yaw=${"%.1f".format(Math.toDegrees(restored.yaw.toDouble()))}")
            } else {
                MuLog.i("MU/PLACE saved tray far / behind -> place again")
                beginPlacing(h, fromSettings = false, e3 = true)
            }
        }
    }

    private fun beginPlacing(hp: HeadPose, fromSettings: Boolean, e3: Boolean) {
        val prev = pose
        placeTurnDeg = 0f
        pose = Placing.onePress(hp, null)
        trayRoot?.on(false)
        if (MuController.state.value.beatRunning) MuController.cancelBeat("placing")
        MuController.set("placing") { it.copy(place = PlaceMode.PLACING, e3 = e3, canPutBack = (fromSettings && prev != null) || (e3 && savedPose != null)) }
        if (fromSettings && prev != null) savedPose = prev
        WindowCtl.openWindow("placing")
        MuLog.i("MU/PLACE placing (one press places) at=${MuLog.pos(pose?.origin)} e3=$e3")
    }

    /**
     * Placing (gate table-wait: nothing waits): the dashed frame follows the pointing ray (controller, else the hand's
     * aim ray) on the default-height plane; one trigger pull / pinch places right there; [放这儿] places where the frame
     * is (straight ahead when nothing points). The stick turns it (D: 摇杆左右转动).
     */
    private fun placingFrame(s: UiState, hp: HeadPose?, now: Long) {
        hp ?: return
        var aimed: Vec3? = null
        var fire = false
        for (pad in controllers.pads()) {
            val ray = pad.ray ?: continue
            val down = pad.trigger > 0.5f
            val was = padWasTrig[pad.right] ?: false
            padWasTrig[pad.right] = down
            val hit = Placing.hit(ray.origin, ray.dir, hp.position.y) ?: continue
            aimed = hit
            if (down && !was) fire = true
        }
        if (aimed == null) {
            for (h in hands.sampleAll()) {
                val ray = h.aim ?: continue
                val pinch = h.pinch > 0.8f
                val was = handWasPinch[h.right] ?: false
                handWasPinch[h.right] = pinch
                val hit = Placing.hit(ray.origin, ray.dir, hp.position.y) ?: continue
                aimed = hit
                if (pinch && !was) fire = true
            }
        }
        if (aimed != null) {
            var p = Placing.onePress(hp, aimed)
            if (placeTurnDeg != 0f) p = Placing.turn(p, placeTurnDeg)
            pose = p
        }
        val stick = controllers.stick()
        if (abs(stick) > 0.3f) {
            val dt = (now - lastStickMs).coerceIn(0L, 100L)
            val d = -stick * 90f * dt / 1000f
            placeTurnDeg += d
            pose = pose?.let { Placing.turn(it, d) }
        }
        lastStickMs = now
        if (fire) pose?.let { lock(it, "trigger") }
        @Suppress("UNUSED_VARIABLE") val unused = s
    }

    private var lastStickMs = 0L

    private val hooks =
        object : MuController.SceneHooks {
            override fun startPlacing(fromSettings: Boolean) {
                val hp = head.pose()?.takeIf { validHead(it) } ?: return
                beginPlacing(hp, fromSettings = fromSettings, e3 = false)
            }

            override fun putBack(): Boolean {
                val sp = savedPose ?: return false
                lock(sp, "putBack")
                return true
            }

            override fun turn(deg: Float) {
                val p = pose ?: return
                placeTurnDeg += deg
                pose = Placing.turn(p, deg)
            }

            override fun placeHere() {
                val p = pose ?: head.pose()?.takeIf { validHead(it) }?.let { Placing.onePress(it, null) } ?: return
                lock(p, "placeHere")
            }

            override fun timbreChanged() {
                applyTimbre(MuController.state.value.prefs.timbre, animate = true)
            }

            override fun beatStarted() {
                // T14: [开始] lifts a resting mallet
                mallet.lift()
            }

            override fun releaseAll() {
                releaseTrackers()
            }
        }

    private fun setPose(p: FishPose) {
        pose = p
        trayRoot?.setLocal(position = p.origin, rotation = p.rotation)
        trayRoot?.on(true)
    }

    /** Placed: save, anchor, back to the page the user came from. */
    private fun lock(p: FishPose, why: String) {
        setPose(p)
        detector.reset()
        MuController.set("locked") { it.copy(place = PlaceMode.NONE, e3 = false, canPutBack = false, placedOnce = true) }
        save(p)
        MuLog.i("MU/PLACE locked $why origin=${MuLog.pos(p.origin)} yaw=${"%.1f".format(Math.toDegrees(p.yaw.toDouble()))}")
    }

    private fun save(p: FishPose) {
        val st = store ?: return
        st.savePlacement(SavedPlacement(p, null, null))
        scope?.launch {
            val old = st.placement()?.anchorId
            val r = anchors.create(p.origin, "muyu")
            if (r is AnchorOutcome.Ok) {
                st.savePlacement(SavedPlacement(p, r.value.id, r.value.pose.position))
                if (old != null && old != r.value.id) anchors.remove(old)
                MuLog.i("ANCHOR saved ${r.value.id}")
            } else MuLog.w("ANCHOR create failed: $r")
        }
    }

    // ------------------------------------------------------------------------------------------- playing

    /** One striking tip this frame: detector id, debounce group, Stage position, sphere radius, source. */
    private class Tip(val id: String, val group: String, val world: Vec3, val r: Float, val source: String, val right: Boolean, val pad: Boolean)

    /**
     * Input → strikes (user 2026-11-22「手柄和双手都能完整玩」): every striking tip goes through the same detector
     * (through the surface, per-hand debounce, speed → strength).
     *  - controllers: a mallet hung on the front end; swing it down through the fish to knock (the trigger is free:
     *    pointing + trigger on the fish is a tap, on the tray it drags);
     *  - hands: a hand that has picked up the tray mallet (pinch on it) knocks with its head; a free hand knocks with
     *    its fingertips (index, middle, ring; one group per hand, so a slap sounds once).
     */
    private fun playFrame(s: UiState, p: FishPose, hp: HeadPose?, now: Long) {
        val frameNs = java.lang.System.nanoTime()
        val tips = ArrayList<Tip>()
        val handMallets = HashMap<Boolean, MalletPose>()
        val samples = hands.sampleAll()
        for (h in samples) {
            val hi = if (h.right) 0 else 1
            handSeenMs[hi] = now
            val side = if (h.right) "R" else "L"
            val j: (Int) -> Vec3? = { h.joint(it) }
            val pinch = if (MalletRig.pinching(j) || h.pinch > 0.85f) MalletRig.pinchPoint(j)?.let { p.toLocal(it) } else null
            mallet.step(h.right, pinch, timbre)?.let { MuLog.i("MU/MALLET $it") }
            val held = if (mallet.inHand(h.right)) MalletRig.held(j) else null
            if (held != null) {
                handMallets[h.right] = held
                tips += Tip("mallet$side", side, held.head, FishGeo.HEAD_R, "mallet", h.right, false)
                for (k in 1..3) detector.drop("$side$k")
            } else {
                detector.drop("mallet$side")
                for (k in 1..3) {
                    val w = h.tips.getOrNull(k)
                    if (w == null) detector.drop("$side$k") else tips += Tip("$side$k", side, w, StrikeDetector.FINGER_R, "hand", h.right, false)
                }
            }
        }
        for (side in listOf(true, false)) {
            if (samples.any { it.right == side }) continue
            val c = if (side) "R" else "L"
            detector.drop("mallet$c")
            (1..3).forEach { detector.drop("$c$it") }
        }
        val padPoses = HashMap<Boolean, MalletPose>()
        var trayRayHeld: Pair<Boolean, Vec3>? = null
        var trayRayHover = false
        for (pad in controllers.pads()) {
            val ray = pad.ray
            val side = if (pad.right) "padR" else "padL"
            if (ray == null) {
                detector.drop(side)
                continue
            }
            val mp = MalletRig.pad(ray.origin, ray.dir)
            padPoses[pad.right] = mp
            tips += Tip(side, side, mp.head, FishGeo.HEAD_R, "pad", pad.right, true)
            // the ray on the tray (not on the fish) with the trigger held starts a drag
            val lo = p.toLocal(ray.origin)
            val ld = p.dirToLocal(ray.dir)
            if (ld.y < -1e-3f) {
                val t = -lo.y / ld.y
                val at = lo + ld * t
                if (t in 0f..3f && GrabZone.startsDrag(timbre, Vec3(at.x, 0f, at.z), mallet.at == MalletAt.REST)) {
                    trayRayHover = true
                    if (pad.trigger > 0.5f) trayRayHeld = pad.right to p.toWorld(Vec3(at.x, 0f, at.z))
                }
            }
        }
        // detector, contact
        contactPoints.clear()
        touchingIds.clear()
        var touching = false
        for (t in tips) {
            val l = p.toLocal(t.world)
            Contact.touching(timbre, l, t.r)?.let { at ->
                touching = true
                touchingIds += t.id
                if (contactPoints.size < GLOW_SPOTS) contactPoints += at
            }
            if (lastTip[t.id] == t.world) continue // the same tracking sample read again
            lastTip[t.id] = t.world
            val st = detector.step(t.id, t.group, l, t.r, now, t.source) ?: continue
            lastPhysicalMs = now
            if (!t.pad) lastHandStrikeMs[if (t.right) 0 else 1] = now
            strike(st, frameNs, padRight = if (t.pad) t.right else null)
        }
        if (touching && !touchingNow) {
            flickAtMs = now
            MuLog.i("MU/TOUCH start points=${contactPoints.size}")
        }
        touchingNow = touching
        drawHands(samples, handMallets)
        drawPadMallets(padPoses)
        // drag: controller ray + trigger on the tray, or a direct pinch on the tray, held 0.3 s
        var pinchOnTray: Pair<Boolean, Vec3>? = null
        for (h in samples) {
            if (mallet.inHand(h.right)) continue
            val j: (Int) -> Vec3? = { h.joint(it) }
            if (!MalletRig.pinching(j)) continue
            val pp = MalletRig.pinchPoint(j) ?: continue
            if (GrabZone.startsDrag(timbre, p.toLocal(pp), mallet.at == MalletAt.REST)) pinchOnTray = h.right to pp
        }
        hoverTray = trayRayHover || pinchOnTray != null
        val allow = !s.beatRunning
        val go = moveGate.step(hoverTray, trayRayHeld != null || pinchOnTray != null, allow, now)
        if (go && !grab.active) {
            val eyeY = hp?.position?.y ?: (p.origin.y + Placing.BELOW_EYE)
            val (right, start, by) = if (pinchOnTray != null) Triple(pinchOnTray.first, pinchOnTray.second, GrabBy.HAND) else Triple(trayRayHeld!!.first, trayRayHeld.second, GrabBy.PAD)
            if (grab.begin(p, start, by, right, eyeY)) beginMoving()
        }
        handsLostCheck(s, now)
    }

    /** A detected or tapped strike: the controller does sound / count / judge; the scene animates. */
    private fun strike(st: Strike, sampleNs: Long, padRight: Boolean? = null) {
        val out = MuController.onStrike(timbre, st.zone, st.velocity, st.source, sampleNanoTime = sampleNs)
        if (!out.counted) return
        strikeAtMs = SystemClock.elapsedRealtime()
        strikeVel = st.velocity
        lastStrikePoint = st.point
        if (padRight != null) buzz(padRight)
    }

    private var lastStrikePoint: Vec3? = null

    /**
     * A 3D tap (BoardInput: eye-hand, hand ray, controller ray + trigger) or a debug `strike`: same entry. A tap on a
     * zone / the lamp knocks there with the floating mallet (it comes up from the pillow first: design T5); a tap on
     * the resting mallet lifts it (T3); the tag reopens the window (T24). Direct pokes are left to the physical path.
     */
    fun tap(target: Target?, source: InputSource) {
        val s = MuController.state.value
        MuLog.i("MU/TAP target=$target src=${source.label} state=${s.stateId}")
        if (target == null || !built || pose == null) return
        when (target) {
            Target.TAG -> if (!WindowCtl.open) MuController.onEvent(io.embodit.muyufish.ui.Ev.TagTap)
            Target.MALLET -> if (mallet.at == MalletAt.REST) {
                mallet.lift()
                animateMallet(null)
            }
            Target.TRAY -> Unit
            Target.LAMP -> if (s.beatRunning) tapStrike(Zone.CENTER, "lamp")
            else -> {
                if (s.place != PlaceMode.NONE) return
                if (source == InputSource.DIRECT || source == InputSource.POKE) return
                if (SystemClock.elapsedRealtime() - lastPhysicalMs < 150) return
                target.zone?.let { tapStrike(it, source.label) }
            }
        }
    }

    private fun tapStrike(zone: Zone, source: String) {
        val handHeld = mallet.at == MalletAt.RIGHT || mallet.at == MalletAt.LEFT
        if (!handHeld) {
            mallet.tapped()
            animateMallet(zone)
        }
        val p = FishGeo.strikePoint(timbre, zone)
        strike(Strike(zone, TAP_VELOCITY, source, p), java.lang.System.nanoTime())
    }

    /** The floating mallet goes to [zone]'s strike pose and back (or just up to float when [zone] is null). */
    private fun animateMallet(zone: Zone?) {
        malletFrom = currentLiveMallet()
        malletAnim = Triple(FishGeo.floatPoseOf(timbre), SystemClock.elapsedRealtime(), zone)
    }

    private fun currentLiveMallet(): MalletPose {
        val e = liveMallet
        val last = lastLiveMallet
        return if (e != null && e.enabled && last != null) last else MalletPose(FishGeo.restHead(), FishGeo.REST_DIR)
    }

    private var lastLiveMallet: MalletPose? = null

    private fun beginMoving() {
        val s = grab.session ?: return
        MuController.set("move") { it.copy(place = PlaceMode.MOVING) }
        MuLog.i(MuLog.f("MU/PLACE drag start by=%s right=%s gain=%.2f", s.by.id, s.right, s.gain))
    }

    private fun pinchOf(right: Boolean): Vec3? {
        val h = hands.sampleAll().firstOrNull { it.right == right } ?: return null
        val t = h.tips.getOrNull(0) ?: return null
        val i = h.tips.getOrNull(1) ?: return null
        return if (t.distanceTo(i) < 0.03f || h.pinch > 0.7f) (t + i) * 0.5f else null
    }

    /**
     * Moving: the input's point → [GrabDrag.move] (start + displacement × gain); released → stays there and is
     * re-anchored. Eye-hand / hand-ray read the tracked pinch only: hand lost = frozen, never the head (D1 反思).
     */
    private fun movingFrame(now: Long) {
        val s = grab.session ?: run {
            MuController.set("move end") { it.copy(place = PlaceMode.NONE) }
            return
        }
        var point: Vec3? = null
        var held = false
        when (s.by) {
            GrabBy.HAND -> pinchOf(s.right)?.let { point = it; held = true }
            GrabBy.PAD -> {
                val pad = controllers.pads().firstOrNull { it.right == s.right && it.ray != null }
                if (pad != null && pad.trigger > 0.3f) {
                    held = true
                    val r = pad.ray!!
                    if (abs(r.dir.y) > 1e-3f) {
                        val t = (s.startPose.origin.y - r.origin.y) / r.dir.y
                        if (t > 0f && t < 5f) point = r.origin + r.dir * t
                    }
                }
            }
            GrabBy.EYE_HAND, GrabBy.HAND_RAY -> {
                held = systemHeld
                point = pinchOf(s.right)
                if (held && point == null && !s.lost) MuLog.i("MU/PLACE drag hand lost: frozen")
                if (held && point != null && s.lost) MuLog.i("MU/PLACE drag hand back: resume from the pinch")
                if (held) grab.move(point, now)?.let { setPose(it) }
            }
        }
        if (held && point != null && (s.by == GrabBy.HAND || s.by == GrabBy.PAD)) grab.move(point, now)?.let { setPose(it) }
        if (!held) endMoving("release")
    }

    private fun endMoving(why: String) {
        val final = grab.end { p ->
            setPose(p)
            save(p)
        } ?: return
        moveGate.reset()
        systemHeld = false
        detector.reset()
        MuController.set("move end") { it.copy(place = PlaceMode.NONE) }
        MuLog.i("MU/PLACE drag end $why origin=${MuLog.pos(final.origin)} -> anchor save")
    }

    /** The tray was picked by the system (BoardInput drag on "tray"): eye-hand or hand ray; follows the tracked pinch × gain. */
    fun systemGrabStart(source: InputSource): Boolean {
        val p = pose ?: return false
        if (MuController.state.value.place != PlaceMode.NONE || MuController.state.value.beatRunning) return false
        if (source != InputSource.EYE_HAND && source != InputSource.HAND_RAY) return false
        val eye = head.pose()?.position ?: return false
        val by = if (source == InputSource.EYE_HAND) GrabBy.EYE_HAND else GrabBy.HAND_RAY
        val right = pinchOf(true) != null || pinchOf(false) == null
        val hand = pinchOf(right)
        val center = p.toWorld(GrabZone.CENTER)
        val gain = if (hand != null) GrabDrag.eyeHandGain(eye, center, hand) else 1f
        systemHeld = true
        if (grab.begin(p, hand ?: center, by, right, eye.y, gain)) {
            beginMoving()
            return true
        }
        systemHeld = false
        return false
    }

    fun systemGrabEnd() {
        systemHeld = false
    }

    private fun handsLostCheck(s: UiState, now: Long) {
        if (!hands.available || controllers.activeWithin(5000)) {
            if (s.handsLost) MuController.set("hands back") { it.copy(handsLost = false) }
            return
        }
        val used = (0..1).filter { now - lastHandStrikeMs[it] < 5000 }
        val lost = used.isNotEmpty() && used.all { now - handSeenMs[it] > 1500 }
        if (lost != s.handsLost) MuController.set("hands lost") { it.copy(handsLost = lost) }
    }

    private fun buzz(right: Boolean) {
        val h = haptic ?: return
        runCatching { h.feedback(com.pico.spatial.ui.platform.HandControllerHapticType.Press, if (right) com.pico.spatial.ui.platform.HandController.Right else com.pico.spatial.ui.platform.HandController.Left) }
    }

    // ------------------------------------------------------------------------------------------- debug (same paths)

    private var debugRun: Runnable? = null

    /** Debug `place x z yaw`: tray centre at (x, z) Stage metres at the default height, yaw degrees; locks like [放这儿]. */
    fun debugPlace(x: Float, z: Float, yawDeg: Float?) {
        val hp = head.pose() ?: return
        val at = Vec3(x, hp.position.y - Placing.BELOW_EYE, z)
        val p = Placing.poseAt(at, hp.position, yawDeg?.let { Math.toRadians(it.toDouble()).toFloat() })
        lock(p, "debug")
    }

    /** Debug `move dx dz`: the same drag path as a pinch on the tray (begin, 0.5 s of motion, release). */
    fun debugMove(dx: Float, dz: Float) {
        val p = pose ?: return
        val start = p.toWorld(Vec3(-0.17f, 0f, -0.08f))
        val eyeY = head.pose()?.position?.y ?: (p.origin.y + Placing.BELOW_EYE)
        if (!grab.begin(p, start, GrabBy.HAND, true, eyeY)) return
        beginMoving()
        val t0 = SystemClock.elapsedRealtime()
        val r =
            object : Runnable {
                override fun run() {
                    val now = SystemClock.elapsedRealtime()
                    val k = ((now - t0) / 500f).coerceAtMost(1f)
                    grab.move(start + Vec3(dx, 0f, dz) * k, now)?.let { setPose(it) }
                    if (now - t0 < 900) main.postDelayed(this, 16) else endMoving("debug dx=$dx dz=$dz")
                }
            }
        main.post(r)
    }

    /**
     * Debug `swing <zone> [pad|hand]`: a stand-in controller (Controllers.debugAim) or hand (HandInput.debugHand)
     * swings its mallet / fingertip down through the zone's strike point over 150 ms — the real detector path.
     */
    fun debugSwing(zone: Zone, byPad: Boolean) {
        val p = pose ?: return
        debugRun?.let { main.removeCallbacks(it) }
        val target = FishGeo.strikePoint(timbre, zone)
        val t0 = SystemClock.elapsedRealtime()
        val r =
            object : Runnable {
                override fun run() {
                    val now = SystemClock.elapsedRealtime()
                    val k = ((now - t0 - 200) / 150f).coerceIn(0f, 1f)
                    val up = 0.07f - 0.085f * k // from 7 cm above to 1.5 cm into the surface
                    val tipLocal = target + Vec3(0f, up + (if (byPad) FishGeo.HEAD_R else StrikeDetector.FINGER_R), 0f)
                    val tip = p.toWorld(tipLocal)
                    if (byPad) {
                        val dir = p.dirToWorld(Vec3(-0.2f, -0.55f, -1f).normalized())
                        controllers.debugAim(tip - dir * MalletRig.PAD_REACH, dir, 0f, 400)
                    } else {
                        val fwd = p.dirToWorld(Vec3(0f, -0.4f, -1f).normalized())
                        val joints = io.embodit.muyufish.domain.StandInHand.joints(tip, fwd, true)
                        hands.debugHand(HandSample(true, listOf(5, 10, 15, 20, 25).map { joints[it] }, 0f, joints, null), 400)
                    }
                    if (now - t0 < 700) main.postDelayed(this, 16) else if (!byPad) hands.debugHand(null, 0)
                }
            }
        debugRun = r
        main.post(r)
        MuLog.i("MU/DEBUG swing ${zone.id} by=${if (byPad) "pad" else "hand"}")
    }

    /** Debug `hold <zone> [ms]`: a stand-in fingertip resting on the surface with ±2 mm jitter (must stay silent). */
    fun debugRest(zone: Zone, ms: Long) {
        val p = pose ?: return
        debugRun?.let { main.removeCallbacks(it) }
        val target = FishGeo.strikePoint(timbre, zone)
        val t0 = SystemClock.elapsedRealtime()
        val rnd = java.util.Random(3)
        val r =
            object : Runnable {
                override fun run() {
                    val now = SystemClock.elapsedRealtime()
                    val j = (rnd.nextFloat() - 0.5f) * 0.004f
                    val tip = p.toWorld(target + Vec3(0f, StrikeDetector.FINGER_R + j, 0f))
                    val joints = io.embodit.muyufish.domain.StandInHand.joints(tip, p.dirToWorld(Vec3(0f, -0.4f, -1f).normalized()), true)
                    hands.debugHand(HandSample(true, listOf(5, 10, 15, 20, 25).map { joints[it] }, 0f, joints, null), 300)
                    if (now - t0 < ms) main.postDelayed(this, 16) else hands.debugHand(null, 0)
                }
            }
        debugRun = r
        main.post(r)
    }

    // ------------------------------------------------------------------------------------------- visuals

    private fun drawHands(samples: List<HandSample>, handMallets: Map<Boolean, MalletPose>) {
        val eye = head.pose()?.position
        handModel?.draw(samples, eye, touchingIds.map { id -> if (id.startsWith("mallet")) "pick${id.last()}" else id }.toSet())
        // the tray mallet in a hand
        val live = liveMallet ?: return
        val p = pose ?: return
        val inHand = handMallets[true] ?: handMallets[false]
        if (inHand != null) {
            lastLiveMallet = MalletPose(p.toLocal(inHand.head), p.dirToLocal(inHand.dir))
        }
    }

    private fun drawPadMallets(poses: Map<Boolean, MalletPose>) {
        for ((right, e) in padMallets) {
            val mp = poses[right]
            if (mp == null) {
                e.on(false)
                continue
            }
            e.on(true)
            e.setLocal(position = mp.head, rotation = Quat4.fromTo(Vec3.UP, mp.dir))
        }
    }

    private fun drawFrame(s: UiState, hp: HeadPose?, now: Long) {
        val p = pose ?: return
        val placing = s.place == PlaceMode.PLACING
        // placing: a dashed outline of the tray where it would go; the set itself hidden until placed
        placeOutline?.let { pool ->
            pool.begin()
            if (placing) {
                val hw = FishGeo.TRAY_W / 2
                val hd = FishGeo.TRAY_D / 2
                val c = listOf(Vec3(-hw, 0f, -hd), Vec3(hw, 0f, -hd), Vec3(hw, 0f, hd), Vec3(-hw, 0f, hd)).map { p.toWorld(it) }
                for (i in 0..3) pool.draw(c[i], c[(i + 1) % 4], 0.004f, Vec3.UP)
                // the slot side (toward the user) a little longer mark
                pool.draw(p.toWorld(Vec3(-0.05f, 0f, hd + 0.02f)), p.toWorld(Vec3(0.05f, 0f, hd + 0.02f)), 0.004f, Vec3.UP)
            }
            pool.end()
        }
        if (placing) {
            trayRoot?.on(false)
            return
        }
        trayRoot?.on(true)
        trayRoot?.setLocal(position = p.origin, rotation = p.rotation)
        val rm = s.prefs.reducedMotion
        // timbre switch (design: old one 100 ms to 0.9, new one 100 ms from 0.9 to 1)
        val sw = switchFrom
        if (sw != null) {
            val k = (now - switchAtMs) / 200f
            val sc = if (k < 0.5f) sw.scale * (1f - 0.1f * k * 2) else timbre.scale * (0.9f + 0.1f * (k - 0.5f) * 2)
            fishGroup?.setLocal(scale = Vec3(sc, sc, sc))
            if (k >= 1f) {
                switchFrom = null
                fishGroup?.setLocal(scale = Vec3(timbre.scale, timbre.scale, timbre.scale))
            }
        }
        // the fish answers: strike squash (or a brightness flash with reduced motion), touch flick, cushion sinks 2 mm
        val sinceStrike = now - strikeAtMs
        var sy = if (frozen == "strike") 0.96f else Bounce.strike(sinceStrike, strikeVel)
        if (sy == 1f) sy = Bounce.flick(now - flickAtMs)
        if (rm) sy = 1f
        val sxz = 1f + (1f - sy) * 0.5f
        fishBody?.setLocal(position = Vec3(0f, FishGeo.CUSHION_H - (1f - sy) / 0.04f * 0.002f, 0f), scale = Vec3(sxz, sy, sxz))
        // contact glow spots (fish frame → tray frame are the same)
        val spots = if (frozen == "touch" && contactPoints.isEmpty()) listOf(FishGeo.strikePoint(timbre, Zone.CENTER)) else contactPoints
        for (k in glowSpots.indices) {
            val c = spots.getOrNull(k)
            if (c == null) {
                glowSpots[k].show(false)
                continue
            }
            val n = FishGeo.surfacePoint(timbre, c + Vec3(0f, 0.001f, 0f)).second
            glowSpots[k].placeFacing(c + n * 0.002f, Vec3(0.018f, 1f, 0.018f), n)
        }
        // lamp + strike spot share one brightness (design beatMode.lamp); S01 makes the spot breathe for 2 s
        val (lamp, pulse) = MuController.lamp(SystemClock.elapsedRealtimeNanos())
        val li = (lamp * 8).toInt().coerceIn(0, 8)
        lampShade?.material(lampMats[li])
        lampHolder?.setLocal(position = FishGeo.LAMP + Vec3(0f, FishGeo.LAMP_H / 2, 0f), scale = Vec3(pulse, pulse, pulse))
        var spot = if (s.beatRunning) lamp else if (sinceStrike < 180) 1f - sinceStrike / 180f else 0f
        // milestone (10, 33, 108 ...): the strike spot and the lamp glow for 1 s
        val sinceMilestone = now - MuController.milestoneAtMs
        if (MuController.milestoneAtMs > 0 && sinceMilestone < 1000) {
            spot = 1f
            lampShade?.material(lampMats[8])
        }
        if (s.welcome && s.tab == Tab.TAP) spot = maxOf(spot, 0.5f + 0.5f * kotlin.math.sin(now / 1000.0 * Math.PI).toFloat())
        strikeSpot?.material(spotMats[(spot * 8).toInt().coerceIn(0, 8)])
        // colliders by state: lamp only while a beat runs (S04 / S05), tag only while the window is closed (W0), mallet only resting
        setCollider(lampHolder, s.beatRunning, "lamp")
        val w0 = !WindowCtl.open && s.placedOnce
        setCollider(tagHolder, w0, "tag")
        tagFace?.material(if (w0) tagMats?.second ?: return else tagMats?.first ?: return)
        setCollider(restMalletHolder, mallet.at == MalletAt.REST, "mallet")
        refreshTag()
        // the tray mallet: on its pillow, floating, striking, or in a hand
        drawMallet(now, rm)
        // tray outline while moving
        trayOutline?.let { pool ->
            pool.begin()
            if (s.place == PlaceMode.MOVING || hoverTray) {
                val hw = FishGeo.TRAY_W / 2 + 0.004f
                val hd = FishGeo.TRAY_D / 2 + 0.004f
                val y = 0.002f
                val c = listOf(Vec3(-hw, y, -hd), Vec3(hw, y, -hd), Vec3(hw, y, hd), Vec3(-hw, y, hd))
                val wd = if (s.place == PlaceMode.MOVING) 0.004f else 0.002f
                for (i in 0..3) pool.draw(c[i], c[(i + 1) % 4], wd, Vec3.UP)
            }
            pool.end()
        }
        drawFloats(now, rm)
        @Suppress("UNUSED_VARIABLE") val unused = hp
    }

    private val colliderOn = HashMap<String, Boolean>()

    /** Turns an interactive holder on / off as a click target (its visible meshes stay). */
    private fun setCollider(e: Entity?, on: Boolean, key: String) {
        e ?: return
        if (colliderOn[key] == on) return
        colliderOn[key] = on
        runCatching {
            if (on) e.components.set(InteractableComponent()) else e.components.remove(InteractableComponent::class.java)
        }.onFailure { MuLog.w("COLLIDER $key on=$on failed: $it") }
        MuLog.i("MU/COLLIDER $key=${if (on) "on" else "off"}")
    }

    private fun drawMallet(now: Long, rm: Boolean) {
        val live = liveMallet ?: return
        val rest = restMallet ?: return
        val at = mallet.at
        rest.on(at == MalletAt.REST && malletAnim == null)
        if (at == MalletAt.RIGHT || at == MalletAt.LEFT) {
            val lp = lastLiveMallet
            if (lp == null) {
                live.on(false)
                return
            }
            live.on(true)
            live.setLocal(position = lp.head, rotation = Quat4.fromTo(Vec3.UP, lp.dir))
            malletAnim = null
            return
        }
        val float = FishGeo.floatPoseOf(timbre)
        var pose = if (at == MalletAt.FLOAT) float else MalletPose(FishGeo.restHead(), FishGeo.REST_DIR)
        val anim = malletAnim
        if (anim != null) {
            val (_, t0, zone) = anim
            val from = malletFrom ?: float
            val age = now - t0
            if (zone == null) {
                // T3: 220 ms ease-out from the pillow up to float
                val k = if (rm) 1f else easeOut(age / 220f)
                pose = blend(from, float, k)
                if (age >= 220) malletAnim = null
            } else {
                val strikeP = FishGeo.strikePoseOf(timbre, zone)
                val fromRest = from.head.distanceTo(FishGeo.restHead()) < 0.01f
                val down = if (fromRest) 120L else 32L
                pose =
                    when {
                        rm -> strikeP.takeIf { age < 120 } ?: float
                        age < down -> blend(from, strikeP, easeOut(age / down.toFloat()))
                        age < down + 160 -> blend(strikeP, float, easeOut((age - down) / 160f))
                        else -> float
                    }
                if (frozen == "strike") pose = strikeP
                if (age >= down + 160 && frozen != "strike") malletAnim = null
            }
        }
        lastLiveMallet = pose
        if (at == MalletAt.REST && malletAnim == null) {
            live.on(false)
            return
        }
        live.on(true)
        live.setLocal(position = pose.head, rotation = Quat4.fromTo(Vec3.UP, pose.dir))
    }

    private fun blend(a: MalletPose, b: MalletPose, k: Float): MalletPose {
        val t = k.coerceIn(0f, 1f)
        // an arc: the head lifts 3 cm at mid-flight (design: "槌照落", physics-like path)
        val lift = Vec3(0f, 0.03f * 4f * t * (1f - t), 0f)
        return MalletPose(a.head.lerp(b.head, t) + lift, a.dir.lerp(b.dir, t).normalized())
    }

    private fun nextFloater(now: Long): Floater {
        val f = floaters[nextFloater % floaters.size]
        f.slot = nextFloater % floaters.size
        nextFloater++
        f.startMs = now
        f.xOff = X_OFFSETS[f.slot % X_OFFSETS.size]
        f.scale = 1f
        f.driftX = 0f
        f.driftZ = 0f
        f.lift = 0f
        f.life = FLOAT_MS
        return f
    }

    /** Shows [text] on floater [f] tinted [tint]: the texture is white text with a dark outline, the tint colours it. */
    private fun showText(f: Floater, key: String, text: String, tint: Color) {
        f.key = key
        f.mat.setBaseColor(tint.color4())
        f.part.show(false)
        withTexture(key, { FloatArt.text(text, false) }) { t ->
            if (f.key == key) f.mat.setBaseColorTexture(t)
            if (key.startsWith("m")) MuLog.i("MU/FLOAT texture $key ready slot=${f.slot} still=${f.key == key}")
        }
    }

    private fun drawFloats(now: Long, rm: Boolean) {
        val c = context ?: return
        val lang = MuController.state.value.prefs.lang
        val res = localizedResources(c, lang)
        while (MuController.floats.isNotEmpty()) {
            val req = MuController.floats.removeFirst()
            val f = nextFloater(now)
            f.req = req
            when (req) {
                is FloatReq.Text -> {
                    f.scale = req.look.scale * (if (req.big) BIG else 1f)
                    f.driftX = req.look.driftX
                    f.driftZ = req.look.driftZ
                    val line = req.line.coerceIn(0, FloatPool.SIZE - 1)
                    showText(f, "t$line:$lang", res.getString(FLOAT_LINES[line]), if (req.big) GOLD else TINTS[req.look.tint % TINTS.size])
                    val tag = req.comboTag
                    if (tag != null) {
                        val g = nextFloater(now)
                        g.req = FloatReq.Judge(0)
                        g.scale = 0.7f
                        g.lift = -0.035f
                        g.driftX = req.look.driftX
                        g.xOff = f.xOff + 0.02f
                        showText(g, "c$tag:$lang", res.getString(R.string.combo_fmt, tag), AMBER)
                    }
                }
                is FloatReq.Judge -> showText(f, "j${req.dir}:$lang", res.getString(if (req.dir == 0) R.string.judge_good else if (req.dir < 0) R.string.judge_early else R.string.judge_late), TINTS[0])
                is FloatReq.Score -> {
                    f.scale = 1.5f
                    f.life = SCORE_MS
                    showText(f, "s${req.score}:$lang", res.getString(R.string.result_in_world, req.score), GOLD)
                }
                is FloatReq.Milestone -> {
                    f.scale = if (Milestones.grand(req.count)) 1.5f else 1.35f
                    f.life = MILESTONE_MS
                    f.xOff = 0f
                    val text = if (req.count == 108) res.getString(R.string.milestone_108) else res.getString(R.string.milestone_fmt, req.count)
                    showText(f, "m${req.count}:$lang", text, GOLD)
                    MuLog.i("MU/FLOAT milestone ${req.count} slot=${f.slot} key=${f.key} cached=${textTex.containsKey(f.key)}")
                    buzz(true)
                    buzz(false)
                }
            }
        }
        // kept low: the system window is composited over Stage content and its lower edge is ~10° above the fish top
        // anchored above the dome and 4 cm behind the fish's centre: seen from the seat (~40° down) it reads above the fish
        // without covering the strike spot, and every float stays under the window's lower edge (D41; the system window
        // is composited over Stage content, so anything above that edge disappears), the large fish included
        val top = FishGeo.domeTop(timbre) + FLOAT_ABOVE_DOME
        val back = -0.04f
        val scoreUp = floaters.any { (it.req is FloatReq.Score || it.req is FloatReq.Milestone) && now - it.startMs < it.life }
        for (f in floaters) {
            val req = f.req ?: continue
            val life = f.life
            val age = if (frozen == "float") minOf(now - f.startMs, life * 3 / 10) else now - f.startMs
            if (age > life) {
                f.req = null
                f.key = ""
                f.part.show(false)
                continue
            }
            if (textTex[f.key] == null) continue // its texture is still being made
            val steady = req is FloatReq.Score || req is FloatReq.Milestone
            val k = age / life.toFloat()
            val rise = when {
                steady -> 0f
                rm -> 0f
                scoreUp -> 0.015f * k
                else -> FLOAT_RISE * k
            }
            val alpha = when {
                steady -> if (age > life - 300) (life - age) / 300f else 1f
                rm -> if (k < 0.2f) k / 0.2f else 1f - (k - 0.2f) / 0.8f
                scoreUp && k > 0.6f -> 0f
                else -> (1f - k).coerceIn(0f, 1f)
            }
            val drift = if (rm) 0f else k
            val w = FLOAT_W * f.scale
            val h = w / 3.2f
            f.mat.setOpacity(alpha.coerceIn(0f, 1f))
            f.part.place(Vec3(f.xOff + f.driftX * drift, top + h / 2 + rise + f.lift, back + f.slot * 0.0015f + f.driftZ * drift), Vec3(w, h, 1f))
        }
        // milestone: a gold ring grows round the cushion (0.8 s)
        val ma = now - MuController.milestoneAtMs
        val ring = milestoneRing
        if (ring != null) {
            if (MuController.milestoneAtMs > 0 && ma < 800 && !rm) {
                val d = (FishGeo.CUSHION_R * 2 * timbre.scale) * (1f + 1.4f * easeOut(ma / 800f))
                ring.placeFacing(Vec3(0f, FishGeo.cushionTop(timbre) + 0.002f, 0f), Vec3(d, 1f, d), Vec3.UP)
            } else ring.show(false)
        }
    }

    // ------------------------------------------------------------------------------------------- diagnostics

    private fun diagnostics(now: Long, hp: HeadPose?) {
        if (firstHeadMs == 0L || diagDone >= 3) return
        val at = longArrayOf(1000, 3000, 5000)[diagDone]
        if (now - firstHeadMs < at) return
        diagDone++
        val p = pose
        val c = p?.origin
        val h = hp?.position
        var dist = Float.NaN
        var ang = Float.NaN
        var below = Float.NaN
        if (c != null && h != null && hp != null) {
            dist = c.distanceTo(h)
            ang = Placing.offAxisDeg(hp, c)
            below = Math.toDegrees(kotlin.math.atan2((h.y - c.y).toDouble(), P2(c.x - h.x, c.z - h.z).length.toDouble())).toFloat()
        }
        val st = MuController.state.value
        MuLog.i(MuLog.f("MU/PLACE t=%ds state=%s head=%s tray=%s dist=%.2f ang=%.1f below=%.1f visible=%s window=%s", at / 1000, st.stateId, MuLog.pos(h), MuLog.pos(c), dist, ang, below, trayRoot?.enabled, WindowCtl.panelState))
    }

    fun filesDir(): java.io.File? = context?.filesDir

    fun dump(): String {
        val p = pose
        return "DUMP state=${MuController.state.value.stateId} pose=${p?.let { MuLog.pos(it.origin) }} yaw=${p?.yaw} timbre=${timbre.id} mallet=${mallet.at} pads=${controllers.status()} hands=${hands.available} handSamples=${hands.sampleAll().size} touching=$touchingIds window=${WindowCtl.panelState} built=$built audio=${MuController.audio?.status()} today=${MuController.state.value.today} total=${MuController.state.value.total}"
    }

    companion object {
        const val GLOW_SPOTS = 4
        const val FLOATERS = 8
        const val FLOAT_MS = 900L
        const val SCORE_MS = 2600L
        const val TAP_VELOCITY = 0.85f
        const val FISH_ASSET = "models/muyu_fish.glb"
        const val LIGHT_LUX = 3000f
        /** Per-slot sideways start (m): alternating left / right so a fast streak fans out instead of stacking. */
        val X_OFFSETS = floatArrayOf(0f, -0.06f, 0.06f, -0.03f, 0.035f, -0.055f, 0.02f, 0.05f)
        const val MILESTONE_MS = 1800L

        /** Float layout (GeometryTest.floatingWordsStayUnderTheWindowEdge uses the same numbers). */
        const val FLOAT_ABOVE_DOME = 0.02f
        const val FLOAT_RISE = 0.025f
        const val FLOAT_W = 0.10f
        const val BIG = 1.25f
        val FLOAT_LINES = intArrayOf(R.string.float_0, R.string.float_1, R.string.float_2, R.string.float_3, R.string.float_4, R.string.float_5, R.string.float_6, R.string.float_7, R.string.float_8, R.string.float_9, R.string.float_10, R.string.float_11)

        /** Warm floating-text tints (Looks.TINTS): warm white, pale gold, soft amber, light peach, pale jade. */
        val TINTS = listOf(Color(1f, 0.97f, 0.9f), Color(1f, 0.9f, 0.58f), Color(1f, 0.78f, 0.48f), Color(1f, 0.82f, 0.74f), Color(0.82f, 1f, 0.86f))
        val GOLD = Color(0.98f, 0.78f, 0.3f)
        val AMBER = Color(1f, 0.7f, 0.35f)
    }
}
