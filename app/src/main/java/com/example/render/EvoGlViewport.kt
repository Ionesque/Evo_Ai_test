package com.example.render

import android.content.Context
import android.graphics.Bitmap
import android.opengl.GLES20
import android.opengl.GLSurfaceView
import android.opengl.GLUtils
import android.opengl.Matrix
import android.os.Handler
import android.os.Looper
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.example.data.SkidMarkTracker
import com.example.data.TruckDrivePhysics
import com.example.data.TruckLightingState
import com.example.data.WeatherSpriteTextures
import com.example.model.DecodedTexture
import com.example.model.EvoBlendMode
import com.example.model.EvoModel3D
import com.example.model.EvoTrackData
import com.example.model.SkyboxProjection
import com.example.model.SuspensionType
import com.example.model.TerrainGraphicsSettings
import com.example.model.TerrainSubdivision
import com.example.model.TerrainSurfaceMode
import com.example.model.TimeOfDay
import com.example.model.TrackPropAssets
import com.example.model.WeatherType
import com.example.model.isAdditiveLightPartName
import com.example.model.isFogLightPartName
import com.example.model.isHeadlightPartName
import com.example.model.isRearBrakeLightPartName
import com.example.parser.UncompressedImageDecoder
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import javax.microedition.khronos.egl.EGL10
import javax.microedition.khronos.egl.EGLConfig
import javax.microedition.khronos.egl.EGLDisplay
import javax.microedition.khronos.opengles.GL10
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.sin
import kotlin.math.sqrt

internal enum class PlayerPartRole {
  BODY,
  WHEEL_FL,
  WHEEL_FR,
  WHEEL_RL,
  WHEEL_RR,
  AXLE_FRONT,
  AXLE_REAR,
  SUSP_ARM_FL,
  SUSP_ARM_FR,
  SUSP_ARM_RL,
  SUSP_ARM_RR,
  SUSP_SPRING_FL,
  SUSP_SPRING_FR,
  SUSP_SPRING_RL,
  SUSP_SPRING_RR,
  SUSP_LEAF_FL,
  SUSP_LEAF_FR,
  SUSP_LEAF_RL,
  SUSP_LEAF_RR,
  LIGHT_BL,
  LIGHT_BR,
  LIGHT_HL,
  LIGHT_HR,
  LIGHT_FOG_B,
  WHIP_ANTENNA,
  DRIVER_HEAD,
}

internal fun classifyTruckPartRole(name: String): PlayerPartRole {
  val lower = name.trim().lowercase()
  return when {
    lower == "whip_antenna_dynamic" || lower.contains("whip_antenna") -> PlayerPartRole.WHIP_ANTENNA
    lower.startsWith("driver_helmet") -> PlayerPartRole.DRIVER_HEAD
    isRearBrakeLightPartName(lower) -> {
      if (lower.endsWith("lightbr")) PlayerPartRole.LIGHT_BR else PlayerPartRole.LIGHT_BL
    }
    isHeadlightPartName(lower) -> {
      if (lower.endsWith("lighthr")) PlayerPartRole.LIGHT_HR else PlayerPartRole.LIGHT_HL
    }
    isFogLightPartName(lower) -> PlayerPartRole.LIGHT_FOG_B
    lower.endsWith("_front left") -> PlayerPartRole.WHEEL_FL
    lower.endsWith("_front right") -> PlayerPartRole.WHEEL_FR
    lower.endsWith("_rear left") -> PlayerPartRole.WHEEL_RL
    lower.endsWith("_rear right") -> PlayerPartRole.WHEEL_RR
    lower.startsWith("susp_axlef") || lower == "susp_front_live_axle" -> PlayerPartRole.AXLE_FRONT
    lower.startsWith("susp_axler") || lower == "susp_rear_live_axle" -> PlayerPartRole.AXLE_REAR
    else -> PlayerPartRole.BODY
  }
}

internal fun isAdditiveLightRole(role: PlayerPartRole): Boolean =
  role == PlayerPartRole.LIGHT_BL ||
    role == PlayerPartRole.LIGHT_BR ||
    role == PlayerPartRole.LIGHT_HL ||
    role == PlayerPartRole.LIGHT_HR ||
    role == PlayerPartRole.LIGHT_FOG_B

internal fun wheelSteerDegForRole(role: PlayerPartRole, frontSteerDeg: Float): Float =
  when (role) {
    PlayerPartRole.WHEEL_FL,
    PlayerPartRole.WHEEL_FR -> -frontSteerDeg
    else -> 0f
  }

data class TruckArticulationState(
  val wheelSteerDeg: Float = 0f,
  val wheelSpinDeg: Float = 0f,
  val wheelOffsetFlModel: Float = 0f,
  val wheelOffsetFrModel: Float = 0f,
  val wheelOffsetRlModel: Float = 0f,
  val wheelOffsetRrModel: Float = 0f,
  val frontAxleHeaveModel: Float = 0f,
  val frontAxleRollDeg: Float = 0f,
  val rearAxleHeaveModel: Float = 0f,
  val rearAxleRollDeg: Float = 0f,
  val frontSuspType: SuspensionType = SuspensionType.INDEPENDENT,
  val rearSuspType: SuspensionType = SuspensionType.LIVE_AXLE,
  val tailLightIntensity: Float = 0f,
  val headlightsEnabled: Boolean = false,
  val fogLightsInstalled: Boolean = false,
  val drivingLightsInstalled: Boolean = false,
  val antennaPitchDeg: Float = 0f,
  val antennaRollDeg: Float = 0f,
  val driverHeadPitchDeg: Float = 0f,
  val driverHeadYawDeg: Float = 0f,
  val driverHeadRollDeg: Float = 0f,
  val driverHeadOffsetYModel: Float = 0f,
)

@Composable
fun Evo3DViewport(
  model: EvoModel3D?,
  track: EvoTrackData?,
  texture: DecodedTexture?,
  terrainDetailTexture: DecodedTexture? = null,
  subMeshTextures: Map<String, DecodedTexture> = emptyMap(),
  hiddenPartIndices: Set<Int> = emptySet(),
  wireframe: Boolean,
  autoRotate: Boolean,
  showGrid: Boolean,
  terrainCenterX: Float = 0f,
  terrainCenterZ: Float = 0f,
  terrainRadius: Int = EndlessTerrainBuilder.DEFAULT_RENDER_RADIUS,
  terrainDistantRadius: Int = EndlessTerrainBuilder.DEFAULT_DISTANT_RADIUS,
  distantTerrainBitmap: Bitmap? = null,
  distantTerrainVersion: Long = 0L,
  cameraCullingEnabled: Boolean = false,
  onTerrainCullStats: ((TerrainCullStats) -> Unit)? = null,
  showTerrainShadows: Boolean = true,
  showTrackProps: Boolean = true,
  showTrackWaypoints: Boolean = true,
  showCollisionBoxes: Boolean = true,
  propAssets: TrackPropAssets = TrackPropAssets(),
  terrainSurfaceMode: TerrainSurfaceMode = TerrainSurfaceMode.AUTO,
  terrainSubdivision: TerrainSubdivision = TerrainSubdivision.FULL,
  freeCameraEnabled: Boolean = false,
  freeCameraYawDeg: Float = 0f,
  freeCameraPitchDeg: Float = -14f,
  freeCameraHeightOffset: Float = 1.6f,
  playerModel: EvoModel3D? = null,
  playerTexture: DecodedTexture? = null,
  playerSubMeshTextures: Map<String, DecodedTexture> = emptyMap(),
  playerYawDeg: Float = 0f,
  playerPitchDeg: Float = 0f,
  playerRollDeg: Float = 0f,
  playerYOffsetWorld: Float = 0f,
  playerArticulation: TruckArticulationState = TruckArticulationState(),
  chaseCameraEnabled: Boolean = false,
  previewWheelSteerDeg: Float = 0f,
  previewTailLightIntensity: Float = 0f,
  previewHeadlightsEnabled: Boolean = false,
  previewFogLightsInstalled: Boolean = false,
  previewDrivingLightsInstalled: Boolean = false,
  skyboxProjection: SkyboxProjection = SkyboxProjection.CYLINDER,
  skyboxTexture: DecodedTexture? = null,
  timeOfDay: TimeOfDay = TimeOfDay.DAY,
  weather: WeatherType = WeatherType.CLEAR,
  rainDropCount: Int = TerrainGraphicsSettings.DEFAULT_RAIN_COUNT,
  snowFlakeCount: Int = TerrainGraphicsSettings.DEFAULT_SNOW_COUNT,
  weatherTextures: WeatherSpriteTextures? = null,
  skidMarks: SkidMarkTracker? = null,
  skidMarksVersion: Long = 0L,
  modifier: Modifier = Modifier,
) {
  var yawDeg by remember(chaseCameraEnabled) { mutableFloatStateOf(if (chaseCameraEnabled) 0f else 35f) }
  var pitchDeg by remember(chaseCameraEnabled, track?.terrainData != null) {
    mutableFloatStateOf(
      when {
        chaseCameraEnabled -> 18f
        track?.terrainData != null -> 34f
        else -> 24f
      },
    )
  }
  var distance by remember(chaseCameraEnabled, track?.terrainData != null) {
    mutableFloatStateOf(
      when {
        chaseCameraEnabled -> 0.28f
        track?.terrainData != null -> 7.5f
        else -> 3.8f
      },
    )
  }

  val lifecycleOwner = LocalLifecycleOwner.current
  val renderer = remember { EvoGlRenderer() }
  val latestCullCallback by rememberUpdatedState(onTerrainCullStats)

  // Sync latest scene & options into the GL renderer
  renderer.updateScene(
    model = model,
    track = track,
    texture = texture,
    terrainDetailTexture = terrainDetailTexture,
    subMeshTextures = subMeshTextures,
    hiddenPartIndices = hiddenPartIndices,
    wireframe = wireframe,
    autoRotate = autoRotate,
    showGrid = showGrid,
    yawDeg = yawDeg,
    pitchDeg = pitchDeg,
    distance = distance,
    terrainCenterX = terrainCenterX,
    terrainCenterZ = terrainCenterZ,
    terrainRadius = terrainRadius,
    terrainDistantRadius = terrainDistantRadius,
    distantTerrainBitmap = distantTerrainBitmap,
    distantTerrainVersion = distantTerrainVersion,
    cameraCullingEnabled = cameraCullingEnabled,
    onTerrainCullStats = latestCullCallback,
    showTerrainShadows = showTerrainShadows,
    showTrackProps = showTrackProps,
    showTrackWaypoints = showTrackWaypoints,
    showCollisionBoxes = showCollisionBoxes,
    propAssets = propAssets,
    terrainSurfaceMode = terrainSurfaceMode,
    terrainSubdivision = terrainSubdivision,
    freeCameraEnabled = freeCameraEnabled,
    freeCameraYawDeg = freeCameraYawDeg,
    freeCameraPitchDeg = freeCameraPitchDeg,
    freeCameraHeightOffset = freeCameraHeightOffset,
    playerModel = playerModel,
    playerTexture = playerTexture,
    playerSubMeshTextures = playerSubMeshTextures,
    playerYawDeg = playerYawDeg,
    playerPitchDeg = playerPitchDeg,
    playerRollDeg = playerRollDeg,
    playerYOffsetWorld = playerYOffsetWorld,
    playerArticulation = playerArticulation,
    chaseCameraEnabled = chaseCameraEnabled,
    previewWheelSteerDeg = previewWheelSteerDeg,
    previewTailLightIntensity = previewTailLightIntensity,
    previewHeadlightsEnabled = previewHeadlightsEnabled,
    previewFogLightsInstalled = previewFogLightsInstalled,
    previewDrivingLightsInstalled = previewDrivingLightsInstalled,
    skyboxProjection = skyboxProjection,
    skyboxTexture = skyboxTexture,
    timeOfDay = timeOfDay,
    weather = weather,
    rainDropCount = rainDropCount,
    snowFlakeCount = snowFlakeCount,
    weatherTextures = weatherTextures,
    skidMarks = skidMarks,
    skidMarksVersion = skidMarksVersion,
  )

  var surfaceViewRef: GLSurfaceView? = remember { null }

  DisposableEffect(lifecycleOwner) {
    val observer = LifecycleEventObserver { _, event ->
      when (event) {
        Lifecycle.Event.ON_RESUME -> surfaceViewRef?.onResume()
        Lifecycle.Event.ON_PAUSE -> surfaceViewRef?.onPause()
        else -> Unit
      }
    }
    lifecycleOwner.lifecycle.addObserver(observer)
    onDispose {
      lifecycleOwner.lifecycle.removeObserver(observer)
      surfaceViewRef?.onPause()
      renderer.shutdown()
    }
  }

  AndroidView(
    factory = { ctx: Context ->
      GLSurfaceView(ctx).apply {
        setEGLContextClientVersion(2)
        setEGLConfigChooser(StencilPreferredEglConfigChooser())
        setRenderer(renderer)
        renderMode = GLSurfaceView.RENDERMODE_CONTINUOUSLY
        surfaceViewRef = this
      }
    },
    update = { view ->
      surfaceViewRef = view
    },
    modifier =
      modifier.fillMaxSize().then(
        if (freeCameraEnabled) {
          Modifier
        } else {
          Modifier.pointerInput(chaseCameraEnabled) {
            detectTransformGestures { _, pan, zoom, _ ->
              yawDeg = (yawDeg + pan.x * 0.45f) % 360f
              val minPitch = if (chaseCameraEnabled) 4f else -80f
              val maxPitch = if (chaseCameraEnabled) 75f else 85f
              pitchDeg = (pitchDeg + pan.y * 0.35f).coerceIn(minPitch, maxPitch)
              if (zoom != 1f) {
                val minD = if (chaseCameraEnabled) 0.14f else 1.2f
                val maxD = if (chaseCameraEnabled) 2.2f else 32f
                distance = (distance / zoom).coerceIn(minD, maxD)
              }
            }
          }
        },
      ),
  )
}

private class EvoGlRenderer : GLSurfaceView.Renderer {

  private val lock = Any()

  private var pendingModel: EvoModel3D? = null
  private var pendingTrack: EvoTrackData? = null
  private var pendingTexture: DecodedTexture? = null
  private var pendingTerrainDetailTexture: DecodedTexture? = null
  private var pendingSubMeshTextures: Map<String, DecodedTexture> = emptyMap()
  private var sceneDirty = false
  private var textureDirty = false
  private var terrainDetailTexDirty = false

  @Volatile private var wireframeEnabled = false
  @Volatile private var autoRotateEnabled = true
  @Volatile private var showGridEnabled = true
  @Volatile private var hiddenSubMeshIndices: Set<Int> = emptySet()
  @Volatile private var userYawDeg = 35f
  @Volatile private var userPitchDeg = 24f
  @Volatile private var userDistance = 3.8f

  private var pendingTerrainAnchorX = Int.MIN_VALUE
  private var pendingTerrainAnchorZ = Int.MIN_VALUE
  @Volatile private var liveTerrainCenterX = 0f
  @Volatile private var liveTerrainCenterZ = 0f
  private var builtAnchorTileX = 0
  private var builtAnchorTileZ = 0
  private var builtDetailUvOffsetX = 0f
  private var builtDetailUvOffsetZ = 0f
  @Volatile private var activeSkidMarks: SkidMarkTracker? = null
  @Volatile private var activeSkidMarksVersion: Long = 0L
  private var skidQuadData = FloatArray(0)
  private var skidQuadBuffer: FloatBuffer? = null
  private var skidQuadCapFloats = 0

  private var pendingTerrainRadius = EndlessTerrainBuilder.DEFAULT_RENDER_RADIUS
  private var pendingTerrainDistantRadius = EndlessTerrainBuilder.DEFAULT_DISTANT_RADIUS
  private var pendingDistantBitmap: Bitmap? = null
  private var pendingDistantVersion = 0L
  private var distantTexDirty = false
  private var pendingCameraCulling = false
  private var cullStatsCallback: ((TerrainCullStats) -> Unit)? = null
  private var lastReportedCullStats: TerrainCullStats? = null
  private val mainHandler = Handler(Looper.getMainLooper())
  private var lastBuildFwdX = 0f
  private var lastBuildFwdZ = -1f
  private var lastBuildHorizActive = false
  private var pendingShowShadows = true
  private var pendingShowProps = true
  private var pendingShowWaypoints = true
  private var pendingShowCollisionBoxes = true
  private var pendingPropAssets: TrackPropAssets = TrackPropAssets()
  private var propTexturesDirty = false
  private var pendingSurfaceMode = TerrainSurfaceMode.AUTO
  private var pendingSubdivision = TerrainSubdivision.FULL
  private var isEndlessTerrain = false
  private var distantMeshVertexBuffer: FloatBuffer? = null
  private var distantMeshVertexCount = 0
  private var distantWireVertexBuffer: FloatBuffer? = null
  private var distantWireVertexCount = 0
  private var propMarkerVertexBuffer: FloatBuffer? = null
  private var propMarkerVertexCount = 0
  private var propMeshVertexBuffer: FloatBuffer? = null
  private var propDrawBatches: List<PropDrawBatch> = emptyList()
  private var collisionBoxTriBuffer: FloatBuffer? = null
  private var collisionBoxTriVertexCount = 0
  private var collisionBoxWireBuffer: FloatBuffer? = null
  private var collisionBoxWireVertexCount = 0
  private var centerGroundWorldY = 0f

  @Volatile private var freeCamEnabled = false
  @Volatile private var freeCamYawDeg = 0f
  @Volatile private var freeCamPitchDeg = -14f
  @Volatile private var freeCamHeightOffset = 1.6f

  // Player vehicle overlay (Test Drive mode)
  private var pendingPlayerModel: EvoModel3D? = null
  private var pendingPlayerTexture: DecodedTexture? = null
  private var pendingPlayerSubMeshTextures: Map<String, DecodedTexture> = emptyMap()
  private var playerSceneDirty = false
  private var playerTextureDirty = false
  @Volatile private var playerWorldYawDeg = 0f
  @Volatile private var playerWorldPitchDeg = 0f
  @Volatile private var playerWorldRollDeg = 0f
  @Volatile private var playerWorldYOffset = 0f
  @Volatile private var playerArticulationState = TruckArticulationState()
  @Volatile private var chaseCamEnabled = false
  @Volatile private var previewSteerDeg = 0f
  @Volatile private var previewTailIntensity = 0f
  @Volatile private var previewHeadlightsOn = false
  @Volatile private var previewFogLightsOn = false
  @Volatile private var previewDrivingLightsOn = false

  private data class PlayerRigPivots(
    val flHub: Triple<Float, Float, Float> = Triple(-2.5f, 0f, 4.4f),
    val frHub: Triple<Float, Float, Float> = Triple(2.5f, 0f, 4.4f),
    val rlHub: Triple<Float, Float, Float> = Triple(-2.5f, 0f, -4.1f),
    val rrHub: Triple<Float, Float, Float> = Triple(2.5f, 0f, -4.1f),
    val frontAxleMid: Triple<Float, Float, Float> = Triple(0f, 0f, 4.4f),
    val rearAxleMid: Triple<Float, Float, Float> = Triple(0f, 0f, -4.1f),
    val rearLightPos: Triple<Float, Float, Float> = Triple(0f, 2.2f, -6.5f),
    val rearLightDir: Triple<Float, Float, Float> = Triple(0f, -0.22f, -1f),
    val frontLightPos: Triple<Float, Float, Float> = Triple(0f, 2.2f, 6.5f),
    val frontLightDir: Triple<Float, Float, Float> = Triple(0f, -0.16f, 1f),
    val antennaBase: Triple<Float, Float, Float>? = null,
    val driverHeadPivot: Triple<Float, Float, Float>? = null,
  )

  private data class PlayerDrawBatch(
    val role: PlayerPartRole,
    val blendMode: EvoBlendMode,
    val textureKey: String?,
    val startVertex: Int,
    val vertexCount: Int,
    val solidColorRgb: Triple<Float, Float, Float>? = null,
    val boundMinY: Float = 0f,
    val boundMaxY: Float = 1f,
  )

  private var playerMeshVertexBuffer: FloatBuffer? = null
  private var playerMeshVertexCount = 0
  private var playerDrawBatches: List<PlayerDrawBatch> = emptyList()
  private var playerRigPivots = PlayerRigPivots()
  private var previewRearLightPos = Triple(0f, 0f, -1.2f)
  private var previewRearLightDir = Triple(0f, -0.22f, -1f)
  private var previewFrontLightPos = Triple(0f, 0f, 1.2f)
  private var previewFrontLightDir = Triple(0f, -0.16f, 1f)
  private var playerGlTextureId = 0
  private var hasPlayerActiveTexture = false
  private val playerSubMeshGlTextures = LinkedHashMap<String, Int>()
  private val playerScratch25 = IntArray(25)
  private val partLocalMatrix = FloatArray(16)
  private val partWorldMatrix = FloatArray(16)
  private val playerShadowMatrix = FloatArray(16)
  private val playerShadowWorldMatrix = FloatArray(16)
  private val shadowQuadData = FloatArray(6 * FLOATS_PER_VERTEX)
  private var shadowQuadBuffer: FloatBuffer? = null
  private var hasStencilBuffer = false

  // Async terrain build worker so GL frames never stall when crossing tile boundaries
  private val bgBuildExecutor = java.util.concurrent.Executors.newSingleThreadExecutor()
  private val buildInFlight = java.util.concurrent.atomic.AtomicBoolean(false)
  private val latestRequestSeq = java.util.concurrent.atomic.AtomicLong(0L)
  @Volatile private var pendingAsyncBuildRequest: TerrainBuildRequest? = null
  @Volatile private var readyEndlessScene: BuiltEndlessScene? = null

  private data class TerrainBuildRequest(
    val seq: Long,
    val track: EvoTrackData,
    val propAssets: TrackPropAssets,
    val anchorTileX: Int,
    val anchorTileZ: Int,
    val radius: Int,
    val distantRadius: Int,
    val cameraCull: TerrainCameraCull,
    val applyShadows: Boolean,
    val showProps: Boolean,
    val showWaypoints: Boolean,
    val showCollisionBoxes: Boolean,
    val surfaceMode: TerrainSurfaceMode,
    val subdivision: TerrainSubdivision,
    val disableDistantMesh: Boolean,
  )

  private class BuiltEndlessScene(
    val seq: Long,
    val track: EvoTrackData,
    val terrainMesh: EndlessTerrainMesh,
    val propGeom: TrackPropGeometry?,
    val boxGeom: CollisionBoxGeometry?,
    val anchorTileX: Int,
    val anchorTileZ: Int,
  )

  private var autoSpinDeg = 0f

  private var programId = 0
  private var posHandle = 0
  private var normHandle = 0
  private var uvHandle = 0
  private var colorHandle = 0
  private var mvpHandle = 0
  private var modelMatrixHandle = 0
  private var useTextureHandle = 0
  private var useVertexColorHandle = 0
  private var isEmissiveHandle = 0
  private var flatColorHandle = 0
  private var colorTintHandle = 0
  private var lightDirHandle = 0
  private var ambientIntensityHandle = 0
  private var diffuseIntensityHandle = 0
  private var sunColorHandle = 0
  private var fogEnabledHandle = 0
  private var fogColorHandle = 0
  private var fogStartWorldHandle = 0
  private var fogEndWorldHandle = 0
  private var camPosHandle = 0
  private var skyboxFogMixHandle = 0
  private var texSamplerHandle = 0
  private var useDetailTextureHandle = 0
  private var detailTexSamplerHandle = 0
  private var detailTileSizeHandle = 0
  private var detailScaleHandle = 0
  private var detailUvOffsetHandle = 0
  private var detailFocusPosHandle = 0
  private var detailFadeStartHandle = 0
  private var detailFadeEndHandle = 0
  private var rearLightIntensityHandle = 0
  private var rearLightPosHandle = 0
  private var rearLightDirHandle = 0
  private var rearLightRangeHandle = 0
  private var headLightIntensityHandle = 0
  private var headLightPosHandle = 0
  private var headLightDirHandle = 0
  private var headLightRangeHandle = 0
  private var headLightColorHandle = 0

  private var glTextureId = 0
  private var terrainDetailGlTexId = 0
  private var hasTerrainDetailTexture = false
  private var terrainDetailModulateScale = 2.0f
  private var distantGlTextureId = 0
  private var rainbowGlTextureId = 0
  private var hasActiveTexture = false
  private var hasDistantTexture = false
  private val subMeshGlTextures = LinkedHashMap<String, Int>()
  private val propGlTextures = LinkedHashMap<String, Int>()

  private data class DrawBatch(
    val subMeshIndex: Int,
    val role: PlayerPartRole,
    val blendMode: EvoBlendMode,
    val textureKey: String?,
    val startVertex: Int,
    val vertexCount: Int,
    val wireStartVertex: Int,
    val wireVertexCount: Int,
    val solidColorRgb: Triple<Float, Float, Float>? = null,
    val pivotCenter: Triple<Float, Float, Float> = Triple(0f, 0f, 0f),
  )

  private var meshVertexBuffer: FloatBuffer? = null
  private var meshVertexCount = 0
  private var drawBatches: List<DrawBatch> = emptyList()
  private var wireVertexBuffer: FloatBuffer? = null
  private var wireVertexCount = 0
  private var gridVertexBuffer: FloatBuffer? = null
  private var gridVertexCount = 0
  private var markerVertexBuffer: FloatBuffer? = null
  private var markerVertexCount = 0

  private var skyVertexBuffer: FloatBuffer? = null
  private var skyVertexCount = 0
  private var skyGlTextureId = 0
  private var pendingSkyboxTexture: DecodedTexture? = null
  private var pendingSkyboxProjection: SkyboxProjection = SkyboxProjection.CYLINDER
  private var skyTexDirty = false
  private var skyGeomDirty = false
  private var currentSkyboxProjection: SkyboxProjection = SkyboxProjection.CYLINDER

  @Volatile private var activeTimeOfDay: TimeOfDay = TimeOfDay.DAY
  @Volatile private var activeWeather: WeatherType = WeatherType.CLEAR
  @Volatile private var activeRainDropCount: Int = TerrainGraphicsSettings.DEFAULT_RAIN_COUNT
  @Volatile private var activeSnowFlakeCount: Int = TerrainGraphicsSettings.DEFAULT_SNOW_COUNT
  private var pendingDisableDistantMesh = false
  private var pendingWeatherTextures: WeatherSpriteTextures? = null
  private var weatherTexturesDirty = false
  private var rainDropGlTexId = 0
  private var rainSplashGroundGlTexId = 0
  private var rainSplashWaterGlTexId = 0
  private var snowFlakeGlTexId = 0
  private var snowFlakeTexWidth = 128
  private var snowFlakeTexHeight = 128
  private val weatherParticles = WeatherParticleSystem()
  private var lastWeatherFrameNanos = 0L
  private val waterQuadData = FloatArray(6 * 11)
  private val waterQuadBuffer = allocateFloatBuffer(waterQuadData)
  private var weatherQuadBuffer: FloatBuffer? = null
  private var weatherQuadCapFloats = 0

  private var isTrackScene = false

  private val projMatrix = FloatArray(16)
  private val viewMatrix = FloatArray(16)
  private val modelMatrix = FloatArray(16)
  private val playerModelMatrix = FloatArray(16)
  private val mvpMatrix = FloatArray(16)
  private val tempMatrix = FloatArray(16)

  private fun buildSkyboxGeometry(projection: SkyboxProjection) {
    val verts = mutableListOf<Float>()
    val r = 60f
    val floatsPerVert = 11

    fun addVertex(x: Float, y: Float, z: Float, u: Float, v: Float) {
      verts += listOf(x, y, z, 0f, 1f, 0f, u.coerceIn(0f, 1f), v.coerceIn(0f, 1f), 1f, 1f, 1f)
    }

    fun overheadUv(dx: Float, dy: Float, dz: Float): Pair<Float, Float> {
      // Map directional vector to a seamless 256x256 overhead sky photo centered at (0.5, 0.5)
      val len = sqrt(dx * dx + dy * dy + dz * dz).coerceAtLeast(1e-4f)
      val ny = (dy / len).coerceIn(-1f, 1f)
      val horizLen = sqrt(dx * dx + dz * dz).coerceAtLeast(1e-4f)
      val hx = dx / horizLen
      val hz = dz / horizLen
      val radial =
        if (ny >= 0f) {
          (1f - ny) * 0.46f
        } else {
          0.46f + abs(ny) * 0.03f
        }
      return (0.5f + hx * radial) to (0.5f + hz * radial)
    }

    when (projection) {
      SkyboxProjection.CYLINDER -> {
        val slices = 32
        val stacks = 8
        val halfH = 38f
        // Side cylindrical wall wrapped around the horizon + overhead cap
        for (st in 0 until stacks) {
          val v0 = st.toFloat() / stacks
          val v1 = (st + 1).toFloat() / stacks
          val y0 = halfH * (1f - 2f * v0)
          val y1 = halfH * (1f - 2f * v1)
          for (sl in 0 until slices) {
            val u0 = sl.toFloat() / slices
            val u1 = (sl + 1).toFloat() / slices
            val a0 = u0 * 2f * Math.PI.toFloat()
            val a1 = u1 * 2f * Math.PI.toFloat()
            val x0 = r * sin(a0); val z0 = r * cos(a0)
            val x1 = r * sin(a1); val z1 = r * cos(a1)
            addVertex(x0, y0, z0, u0, v0)
            addVertex(x1, y0, z1, u1, v0)
            addVertex(x1, y1, z1, u1, v1)
            addVertex(x0, y0, z0, u0, v0)
            addVertex(x1, y1, z1, u1, v1)
            addVertex(x0, y1, z0, u0, v1)
          }
        }
        // Closed zenith & nadir caps so looking straight up never exposes a clear hole
        for (sl in 0 until slices) {
          val a0 = (sl.toFloat() / slices) * 2f * Math.PI.toFloat()
          val a1 = ((sl + 1).toFloat() / slices) * 2f * Math.PI.toFloat()
          val x0 = r * sin(a0); val z0 = r * cos(a0)
          val x1 = r * sin(a1); val z1 = r * cos(a1)
          val uv0 = overheadUv(x0, halfH, z0)
          val uv1 = overheadUv(x1, halfH, z1)
          addVertex(0f, halfH, 0f, 0.5f, 0.5f)
          addVertex(x0, halfH, z0, uv0.first, uv0.second)
          addVertex(x1, halfH, z1, uv1.first, uv1.second)

          val buv0 = overheadUv(x0, -halfH, z0)
          val buv1 = overheadUv(x1, -halfH, z1)
          addVertex(0f, -halfH, 0f, 0.5f, 0.98f)
          addVertex(x1, -halfH, z1, buv1.first, buv1.second)
          addVertex(x0, -halfH, z0, buv0.first, buv0.second)
        }
      }
      SkyboxProjection.SPHERE -> {
        val sectors = 32
        val stacks = 16
        for (i in 0 until stacks) {
          val lat0 = Math.PI.toFloat() * (-0.5f + i.toFloat() / stacks)
          val lat1 = Math.PI.toFloat() * (-0.5f + (i + 1).toFloat() / stacks)
          for (j in 0 until sectors) {
            val lon0 = 2f * Math.PI.toFloat() * (j.toFloat() / sectors)
            val lon1 = 2f * Math.PI.toFloat() * ((j + 1).toFloat() / sectors)

            val x00 = r * cos(lat0) * sin(lon0); val y00 = r * sin(lat0); val z00 = r * cos(lat0) * cos(lon0)
            val x10 = r * cos(lat0) * sin(lon1); val y10 = r * sin(lat0); val z10 = r * cos(lat0) * cos(lon1)
            val x01 = r * cos(lat1) * sin(lon0); val y01 = r * sin(lat1); val z01 = r * cos(lat1) * cos(lon0)
            val x11 = r * cos(lat1) * sin(lon1); val y11 = r * sin(lat1); val z11 = r * cos(lat1) * cos(lon1)

            val uv00 = overheadUv(x00, y00, z00)
            val uv10 = overheadUv(x10, y10, z10)
            val uv01 = overheadUv(x01, y01, z01)
            val uv11 = overheadUv(x11, y11, z11)

            addVertex(x00, y00, z00, uv00.first, uv00.second)
            addVertex(x10, y10, z10, uv10.first, uv10.second)
            addVertex(x11, y11, z11, uv11.first, uv11.second)

            addVertex(x00, y00, z00, uv00.first, uv00.second)
            addVertex(x11, y11, z11, uv11.first, uv11.second)
            addVertex(x01, y01, z01, uv01.first, uv01.second)
          }
        }
      }
      SkyboxProjection.CUBE -> {
        val hs = 58f
        val faces = listOf(
          listOf(-hs, -hs, hs, 0f, 1f, hs, -hs, hs, 1f, 1f, hs, hs, hs, 1f, 0f, -hs, -hs, hs, 0f, 1f, hs, hs, hs, 1f, 0f, -hs, hs, hs, 0f, 0f),
          listOf(hs, -hs, -hs, 0f, 1f, -hs, -hs, -hs, 1f, 1f, -hs, hs, -hs, 1f, 0f, hs, -hs, -hs, 0f, 1f, -hs, hs, -hs, 1f, 0f, hs, hs, -hs, 0f, 0f),
          listOf(-hs, -hs, -hs, 0f, 1f, -hs, -hs, hs, 1f, 1f, -hs, hs, hs, 1f, 0f, -hs, -hs, -hs, 0f, 1f, -hs, hs, hs, 1f, 0f, -hs, hs, -hs, 0f, 0f),
          listOf(hs, -hs, hs, 0f, 1f, hs, -hs, -hs, 1f, 1f, hs, hs, -hs, 1f, 0f, hs, -hs, hs, 0f, 1f, hs, hs, -hs, 1f, 0f, hs, hs, hs, 0f, 0f),
          listOf(-hs, hs, hs, 0f, 1f, hs, hs, hs, 1f, 1f, hs, hs, -hs, 1f, 0f, -hs, hs, hs, 0f, 1f, hs, hs, -hs, 1f, 0f, -hs, hs, -hs, 0f, 0f),
          listOf(-hs, -hs, -hs, 0f, 1f, hs, -hs, -hs, 1f, 1f, hs, -hs, hs, 1f, 0f, -hs, -hs, -hs, 0f, 1f, hs, -hs, hs, 1f, 0f, -hs, -hs, hs, 0f, 0f)
        )
        for (f in faces) {
          for (i in 0 until 6) {
            val base = i * 5
            addVertex(f[base + 0], f[base + 1], f[base + 2], f[base + 3], f[base + 4])
          }
        }
      }
    }
    skyVertexBuffer = allocateFloatBuffer(verts.toFloatArray())
    skyVertexCount = verts.size / floatsPerVert
  }

  private fun uploadSkyboxTexture(texture: DecodedTexture?) {
    if (skyGlTextureId != 0) {
      GLES20.glDeleteTextures(1, intArrayOf(skyGlTextureId), 0)
      skyGlTextureId = 0
    }
    if (texture == null) return
    skyGlTextureId = uploadSingleBitmapTexture(texture, clampToEdge = true, forceOpaque = true)
  }

  fun shutdown() {
    bgBuildExecutor.shutdownNow()
  }

  fun updateScene(
    model: EvoModel3D?,
    track: EvoTrackData?,
    texture: DecodedTexture?,
    terrainDetailTexture: DecodedTexture? = null,
    subMeshTextures: Map<String, DecodedTexture>,
    hiddenPartIndices: Set<Int>,
    wireframe: Boolean,
    autoRotate: Boolean,
    showGrid: Boolean,
    yawDeg: Float,
    pitchDeg: Float,
    distance: Float,
    terrainCenterX: Float,
    terrainCenterZ: Float,
    terrainRadius: Int,
    terrainDistantRadius: Int,
    distantTerrainBitmap: Bitmap?,
    distantTerrainVersion: Long,
    cameraCullingEnabled: Boolean,
    onTerrainCullStats: ((TerrainCullStats) -> Unit)?,
    showTerrainShadows: Boolean,
    showTrackProps: Boolean,
    showTrackWaypoints: Boolean,
    showCollisionBoxes: Boolean,
    propAssets: TrackPropAssets,
    terrainSurfaceMode: TerrainSurfaceMode,
    terrainSubdivision: TerrainSubdivision,
    freeCameraEnabled: Boolean,
    freeCameraYawDeg: Float,
    freeCameraPitchDeg: Float,
    freeCameraHeightOffset: Float,
    playerModel: EvoModel3D? = null,
    playerTexture: DecodedTexture? = null,
    playerSubMeshTextures: Map<String, DecodedTexture> = emptyMap(),
    playerYawDeg: Float = 0f,
    playerPitchDeg: Float = 0f,
    playerRollDeg: Float = 0f,
    playerYOffsetWorld: Float = 0f,
    playerArticulation: TruckArticulationState = TruckArticulationState(),
    chaseCameraEnabled: Boolean = false,
    previewWheelSteerDeg: Float = 0f,
    previewTailLightIntensity: Float = 0f,
    previewHeadlightsEnabled: Boolean = false,
    previewFogLightsInstalled: Boolean = false,
    previewDrivingLightsInstalled: Boolean = false,
    skyboxProjection: SkyboxProjection = SkyboxProjection.CYLINDER,
    skyboxTexture: DecodedTexture? = null,
    timeOfDay: TimeOfDay = TimeOfDay.DAY,
    weather: WeatherType = WeatherType.CLEAR,
    rainDropCount: Int = TerrainGraphicsSettings.DEFAULT_RAIN_COUNT,
    snowFlakeCount: Int = TerrainGraphicsSettings.DEFAULT_SNOW_COUNT,
    weatherTextures: WeatherSpriteTextures? = null,
    skidMarks: SkidMarkTracker? = null,
    skidMarksVersion: Long = 0L,
  ) {
    wireframeEnabled = wireframe
    autoRotateEnabled = autoRotate
    showGridEnabled = showGrid
    hiddenSubMeshIndices = hiddenPartIndices
    userYawDeg = yawDeg
    userPitchDeg = pitchDeg
    userDistance = distance
    freeCamEnabled = freeCameraEnabled
    freeCamYawDeg = freeCameraYawDeg
    freeCamPitchDeg = freeCameraPitchDeg
    freeCamHeightOffset = freeCameraHeightOffset
    cullStatsCallback = onTerrainCullStats
    liveTerrainCenterX = terrainCenterX
    liveTerrainCenterZ = terrainCenterZ
    playerWorldYawDeg = playerYawDeg
    playerWorldPitchDeg = playerPitchDeg
    playerWorldRollDeg = playerRollDeg
    playerWorldYOffset = playerYOffsetWorld
    playerArticulationState = playerArticulation
    chaseCamEnabled = chaseCameraEnabled
    previewSteerDeg = previewWheelSteerDeg
    previewTailIntensity = previewTailLightIntensity
    previewHeadlightsOn = previewHeadlightsEnabled
    previewFogLightsOn = previewFogLightsInstalled
    previewDrivingLightsOn = previewDrivingLightsInstalled
    activeTimeOfDay = timeOfDay
    activeWeather = weather
    activeRainDropCount = rainDropCount
    activeSnowFlakeCount = snowFlakeCount
    activeSkidMarks = skidMarks
    activeSkidMarksVersion = skidMarksVersion

    val newAnchorX = kotlin.math.floor(terrainCenterX.toDouble()).toInt()
    val newAnchorZ = kotlin.math.floor(terrainCenterZ.toDouble()).toInt()
    val wantDisableDistant = weather.disablesDistantMesh

    synchronized(lock) {
      if (skyboxTexture !== pendingSkyboxTexture) {
        pendingSkyboxTexture = skyboxTexture
        skyTexDirty = true
      }
      if (skyboxProjection != pendingSkyboxProjection) {
        pendingSkyboxProjection = skyboxProjection
        skyGeomDirty = true
      }
      if (weatherTextures !== pendingWeatherTextures) {
        pendingWeatherTextures = weatherTextures
        weatherTexturesDirty = true
      }
      if (model !== pendingModel || track !== pendingTrack) {
        pendingModel = model
        pendingTrack = track
        sceneDirty = true
        readyEndlessScene = null
      }
      if (propAssets !== pendingPropAssets) {
        pendingPropAssets = propAssets
        sceneDirty = true
        propTexturesDirty = true
      }
      if (distantTerrainVersion != pendingDistantVersion || distantTerrainBitmap !== pendingDistantBitmap) {
        pendingDistantBitmap = distantTerrainBitmap
        pendingDistantVersion = distantTerrainVersion
        distantTexDirty = true
      }
      if (track?.terrainData != null && (
          newAnchorX != pendingTerrainAnchorX ||
            newAnchorZ != pendingTerrainAnchorZ ||
            terrainRadius != pendingTerrainRadius ||
            terrainDistantRadius != pendingTerrainDistantRadius ||
            wantDisableDistant != pendingDisableDistantMesh ||
            cameraCullingEnabled != pendingCameraCulling ||
            showTerrainShadows != pendingShowShadows ||
            showTrackProps != pendingShowProps ||
            showTrackWaypoints != pendingShowWaypoints ||
            showCollisionBoxes != pendingShowCollisionBoxes ||
            terrainSurfaceMode != pendingSurfaceMode ||
            terrainSubdivision != pendingSubdivision
          )
      ) {
        pendingTerrainAnchorX = newAnchorX
        pendingTerrainAnchorZ = newAnchorZ
        pendingTerrainRadius = terrainRadius
        pendingTerrainDistantRadius = terrainDistantRadius
        pendingDisableDistantMesh = wantDisableDistant
        pendingCameraCulling = cameraCullingEnabled
        pendingShowShadows = showTerrainShadows
        pendingShowProps = showTrackProps
        pendingShowWaypoints = showTrackWaypoints
        pendingShowCollisionBoxes = showCollisionBoxes
        pendingSurfaceMode = terrainSurfaceMode
        pendingSubdivision = terrainSubdivision
        sceneDirty = true
      } else {
        pendingTerrainAnchorX = newAnchorX
        pendingTerrainAnchorZ = newAnchorZ
        pendingTerrainRadius = terrainRadius
        pendingTerrainDistantRadius = terrainDistantRadius
        pendingDisableDistantMesh = wantDisableDistant
        pendingCameraCulling = cameraCullingEnabled
        pendingShowShadows = showTerrainShadows
        pendingShowProps = showTrackProps
        pendingShowWaypoints = showTrackWaypoints
        pendingShowCollisionBoxes = showCollisionBoxes
        pendingSurfaceMode = terrainSurfaceMode
        pendingSubdivision = terrainSubdivision
      }
      if (texture !== pendingTexture || subMeshTextures !== pendingSubMeshTextures) {
        pendingTexture = texture
        pendingSubMeshTextures = subMeshTextures
        textureDirty = true
      }
      if (terrainDetailTexture !== pendingTerrainDetailTexture) {
        pendingTerrainDetailTexture = terrainDetailTexture
        terrainDetailTexDirty = true
      }
      if (playerModel !== pendingPlayerModel) {
        pendingPlayerModel = playerModel
        playerSceneDirty = true
      }
      if (playerTexture !== pendingPlayerTexture || playerSubMeshTextures !== pendingPlayerSubMeshTextures) {
        pendingPlayerTexture = playerTexture
        pendingPlayerSubMeshTextures = playerSubMeshTextures
        playerTextureDirty = true
      }
    }
  }

  override fun onSurfaceCreated(gl: GL10?, config: EGLConfig?) {
    GLES20.glClearColor(0.055f, 0.063f, 0.075f, 1.0f)
    GLES20.glEnable(GLES20.GL_DEPTH_TEST)
    GLES20.glDisable(GLES20.GL_CULL_FACE)
    GLES20.glEnable(GLES20.GL_BLEND)
    GLES20.glBlendFunc(GLES20.GL_SRC_ALPHA, GLES20.GL_ONE_MINUS_SRC_ALPHA)

    val stencilBits = IntArray(1)
    GLES20.glGetIntegerv(GLES20.GL_STENCIL_BITS, stencilBits, 0)
    hasStencilBuffer = stencilBits[0] > 0
    shadowQuadBuffer = allocateFloatBuffer(shadowQuadData)

    programId = buildShaderProgram()
    posHandle = GLES20.glGetAttribLocation(programId, "aPosition")
    normHandle = GLES20.glGetAttribLocation(programId, "aNormal")
    uvHandle = GLES20.glGetAttribLocation(programId, "aTexCoord")
    colorHandle = GLES20.glGetAttribLocation(programId, "aColor")

    mvpHandle = GLES20.glGetUniformLocation(programId, "uMvpMatrix")
    modelMatrixHandle = GLES20.glGetUniformLocation(programId, "uModelMatrix")
    useTextureHandle = GLES20.glGetUniformLocation(programId, "uUseTexture")
    useVertexColorHandle = GLES20.glGetUniformLocation(programId, "uUseVertexColor")
    isEmissiveHandle = GLES20.glGetUniformLocation(programId, "uIsEmissive")
    flatColorHandle = GLES20.glGetUniformLocation(programId, "uFlatColor")
    colorTintHandle = GLES20.glGetUniformLocation(programId, "uColorTint")
    lightDirHandle = GLES20.glGetUniformLocation(programId, "uLightDir")
    ambientIntensityHandle = GLES20.glGetUniformLocation(programId, "uAmbientIntensity")
    diffuseIntensityHandle = GLES20.glGetUniformLocation(programId, "uDiffuseIntensity")
    sunColorHandle = GLES20.glGetUniformLocation(programId, "uSunColor")
    fogEnabledHandle = GLES20.glGetUniformLocation(programId, "uFogEnabled")
    fogColorHandle = GLES20.glGetUniformLocation(programId, "uFogColor")
    fogStartWorldHandle = GLES20.glGetUniformLocation(programId, "uFogStartWorld")
    fogEndWorldHandle = GLES20.glGetUniformLocation(programId, "uFogEndWorld")
    camPosHandle = GLES20.glGetUniformLocation(programId, "uCamPos")
    skyboxFogMixHandle = GLES20.glGetUniformLocation(programId, "uSkyboxFogMix")
    texSamplerHandle = GLES20.glGetUniformLocation(programId, "uTexture")
    useDetailTextureHandle = GLES20.glGetUniformLocation(programId, "uUseDetailTexture")
    detailTexSamplerHandle = GLES20.glGetUniformLocation(programId, "uDetailTexture")
    detailTileSizeHandle = GLES20.glGetUniformLocation(programId, "uDetailTileSize")
    detailScaleHandle = GLES20.glGetUniformLocation(programId, "uDetailScale")
    detailUvOffsetHandle = GLES20.glGetUniformLocation(programId, "uDetailUvOffset")
    detailFocusPosHandle = GLES20.glGetUniformLocation(programId, "uDetailFocusPos")
    detailFadeStartHandle = GLES20.glGetUniformLocation(programId, "uDetailFadeStart")
    detailFadeEndHandle = GLES20.glGetUniformLocation(programId, "uDetailFadeEnd")
    rearLightIntensityHandle = GLES20.glGetUniformLocation(programId, "uRearLightIntensity")
    rearLightPosHandle = GLES20.glGetUniformLocation(programId, "uRearLightPos")
    rearLightDirHandle = GLES20.glGetUniformLocation(programId, "uRearLightDir")
    rearLightRangeHandle = GLES20.glGetUniformLocation(programId, "uRearLightRange")
    headLightIntensityHandle = GLES20.glGetUniformLocation(programId, "uHeadLightIntensity")
    headLightPosHandle = GLES20.glGetUniformLocation(programId, "uHeadLightPos")
    headLightDirHandle = GLES20.glGetUniformLocation(programId, "uHeadLightDir")
    headLightRangeHandle = GLES20.glGetUniformLocation(programId, "uHeadLightRange")
    headLightColorHandle = GLES20.glGetUniformLocation(programId, "uHeadLightColor")

    buildGridGeometry()
    rainbowGlTextureId = uploadSingleBitmapTexture(TrackOverlayBuilders.createRainbowTexture())
    synchronized(lock) {
      sceneDirty = true
      textureDirty = true
      terrainDetailTexDirty = true
      distantTexDirty = true
      propTexturesDirty = true
      playerSceneDirty = true
      playerTextureDirty = true
      skyTexDirty = true
      skyGeomDirty = true
      weatherTexturesDirty = true
    }
  }

  override fun onSurfaceChanged(gl: GL10?, width: Int, height: Int) {
    GLES20.glViewport(0, 0, width, height)
    val aspect = width.toFloat() / max(1, height).toFloat()
    Matrix.perspectiveM(projMatrix, 0, 48f, aspect, 0.03f, 200f)
  }

  override fun onDrawFrame(gl: GL10?) {
    val modelToUpload: EvoModel3D?
    val trackToUpload: EvoTrackData?
    val texToUpload: DecodedTexture?
    val detailTexToUpload: DecodedTexture?
    val texMapToUpload: Map<String, DecodedTexture>
    val distantBmpToUpload: Bitmap?
    var rebuildScene: Boolean
    val rebuildTex: Boolean
    val rebuildDetailTex: Boolean
    val rebuildDistantTex: Boolean

    val anchorX: Int
    val anchorZ: Int
    val radius: Int
    val distantRadius: Int
    val useCulling: Boolean
    val useShadows: Boolean
    val showProps: Boolean
    val showWps: Boolean
    val showBoxes: Boolean
    val propAssetsToBuild: TrackPropAssets
    val rebuildPropTex: Boolean
    val surfaceMode: TerrainSurfaceMode
    val subdivision: TerrainSubdivision

    val pModelToUpload: EvoModel3D?
    val pTexToUpload: DecodedTexture?
    val pTexMapToUpload: Map<String, DecodedTexture>
    val rebuildPlayerScene: Boolean
    val rebuildPlayerTex: Boolean

    val skyTexToUpload: DecodedTexture?
    val skyProjToBuild: SkyboxProjection
    val rebuildSkyTex: Boolean
    val rebuildSkyGeom: Boolean
    val disableDistantMeshFlag: Boolean
    val weatherTexToUpload: WeatherSpriteTextures?
    val rebuildWeatherTex: Boolean

    synchronized(lock) {
      rebuildScene = sceneDirty
      rebuildTex = textureDirty
      rebuildDetailTex = terrainDetailTexDirty
      rebuildDistantTex = distantTexDirty
      rebuildPropTex = propTexturesDirty
      modelToUpload = pendingModel
      trackToUpload = pendingTrack
      texToUpload = pendingTexture
      detailTexToUpload = pendingTerrainDetailTexture
      texMapToUpload = pendingSubMeshTextures
      distantBmpToUpload = pendingDistantBitmap
      anchorX = pendingTerrainAnchorX
      anchorZ = pendingTerrainAnchorZ
      radius = pendingTerrainRadius
      distantRadius = pendingTerrainDistantRadius
      disableDistantMeshFlag = pendingDisableDistantMesh
      useCulling = pendingCameraCulling
      useShadows = pendingShowShadows
      showProps = pendingShowProps
      showWps = pendingShowWaypoints
      showBoxes = pendingShowCollisionBoxes
      propAssetsToBuild = pendingPropAssets
      surfaceMode = pendingSurfaceMode
      subdivision = pendingSubdivision
      pModelToUpload = pendingPlayerModel
      pTexToUpload = pendingPlayerTexture
      pTexMapToUpload = pendingPlayerSubMeshTextures
      rebuildPlayerScene = playerSceneDirty
      rebuildPlayerTex = playerTextureDirty
      skyTexToUpload = pendingSkyboxTexture
      skyProjToBuild = pendingSkyboxProjection
      rebuildSkyTex = skyTexDirty
      rebuildSkyGeom = skyGeomDirty
      weatherTexToUpload = pendingWeatherTextures
      rebuildWeatherTex = weatherTexturesDirty
      sceneDirty = false
      textureDirty = false
      terrainDetailTexDirty = false
      distantTexDirty = false
      propTexturesDirty = false
      playerSceneDirty = false
      playerTextureDirty = false
      skyTexDirty = false
      skyGeomDirty = false
      weatherTexturesDirty = false
    }

    if (autoRotateEnabled && !freeCamEnabled && !chaseCamEnabled) {
      autoSpinDeg = (autoSpinDeg + 0.35f) % 360f
    }

    val endlessActive = trackToUpload?.terrainData != null
    val curCenterX = liveTerrainCenterX
    val curCenterZ = liveTerrainCenterZ
    val terrainData = trackToUpload?.terrainData

    if (terrainData != null && trackToUpload != null) {
      val refHeightFt = (terrainData.minHeightFt + terrainData.maxHeightFt) * 0.5f
      val hInterp =
        TerrainSplineProcessor.sampleSubdividedHeightFt(
          terrain = terrainData,
          tileX = curCenterX,
          tileZ = curCenterZ,
          requestedMode = surfaceMode,
          sitVersion = trackToUpload.sitVersion,
          scratch25 = playerScratch25,
        )
      val effectiveHInterp =
        if (activeWeather == WeatherType.SNOW && trackToUpload.hasActiveWaterPlane && trackToUpload.waterHeightFt != null) {
          max(hInterp, trackToUpload.waterHeightFt)
        } else {
          hInterp
        }
      centerGroundWorldY = (effectiveHInterp - refHeightFt) * EndlessTerrainBuilder.HEIGHT_WORLD_SCALE
    }

    val camX: Float
    val camY: Float
    val camZ: Float
    val lookTargetX: Float
    val lookTargetY: Float
    val lookTargetZ: Float
    val lookDirX: Float
    val lookDirY: Float
    val lookDirZ: Float

    if (freeCamEnabled && endlessActive) {
      val yawRad = Math.toRadians(freeCamYawDeg.toDouble())
      val pitchRad = Math.toRadians(freeCamPitchDeg.toDouble())
      camX = 0f
      camY = centerGroundWorldY + freeCamHeightOffset
      camZ = 0f
      lookDirX = (cos(pitchRad) * sin(yawRad)).toFloat()
      lookDirY = sin(pitchRad).toFloat()
      lookDirZ = (-cos(pitchRad) * cos(yawRad)).toFloat()
      lookTargetX = lookDirX
      lookTargetY = camY + lookDirY
      lookTargetZ = lookDirZ
    } else if (chaseCamEnabled && endlessActive) {
      // Third-person chase camera trailing behind vehicle yaw + user orbit drag
      val chaseYawDeg = playerWorldYawDeg + userYawDeg
      val chaseYawRad = Math.toRadians(chaseYawDeg.toDouble())
      val pitchRad = Math.toRadians(userPitchDeg.toDouble())
      val horizDist = (userDistance * cos(pitchRad)).toFloat()
      val vertDist = (userDistance * sin(pitchRad)).toFloat()
      // Camera sits behind heading (heading 0 = -Z, so behind is +Z)
      camX = -horizDist * sin(chaseYawRad).toFloat()
      camZ = horizDist * cos(chaseYawRad).toFloat()
      val targetBaseY = centerGroundWorldY + playerWorldYOffset + 0.015f
      camY = targetBaseY + vertDist.coerceAtLeast(0.025f)
      lookTargetX = 0f
      lookTargetY = targetBaseY + 0.008f
      lookTargetZ = 0f
      lookDirX = lookTargetX - camX
      lookDirY = lookTargetY - camY
      lookDirZ = lookTargetZ - camZ
    } else {
      val yawRad = Math.toRadians((userYawDeg + autoSpinDeg).toDouble())
      val pitchRad = Math.toRadians(userPitchDeg.toDouble())
      camX = (userDistance * cos(pitchRad) * sin(yawRad)).toFloat()
      camY = (userDistance * sin(pitchRad)).toFloat()
      camZ = (userDistance * cos(pitchRad) * cos(yawRad)).toFloat()
      lookTargetX = 0f
      lookTargetY = 0f
      lookTargetZ = 0f
      lookDirX = -camX
      lookDirY = -camY
      lookDirZ = -camZ
    }

    val cameraCull =
      TerrainCameraCull(
        enabled = useCulling,
        camX = camX,
        camZ = camZ,
        fwdX = lookDirX,
        fwdY = lookDirY,
        fwdZ = lookDirZ,
      )

    // Detail culling only triggers an async rebuild on significant (>~28 deg) camera turns — never stalls GL!
    if (endlessActive && useCulling && !rebuildScene) {
      val hLen = kotlin.math.sqrt(lookDirX * lookDirX + lookDirZ * lookDirZ)
      val curActive = hLen >= 0.25f
      if (curActive != lastBuildHorizActive) {
        rebuildScene = true
      } else if (curActive) {
        val nfx = lookDirX / hLen
        val nfz = lookDirZ / hLen
        val dirDot = nfx * lastBuildFwdX + nfz * lastBuildFwdZ
        if (dirDot < 0.88f) {
          rebuildScene = true
        }
      }
    }

    if (rebuildScene) {
      if (trackToUpload != null) {
        isTrackScene = true
        if (trackToUpload.terrainData != null) {
          isEndlessTerrain = true
          val hLen = kotlin.math.sqrt(lookDirX * lookDirX + lookDirZ * lookDirZ)
          lastBuildHorizActive = hLen >= 0.25f
          if (lastBuildHorizActive) {
            lastBuildFwdX = lookDirX / hLen
            lastBuildFwdZ = lookDirZ / hLen
          }
          val safeAnchorX = if (anchorX == Int.MIN_VALUE) kotlin.math.floor(curCenterX.toDouble()).toInt() else anchorX
          val safeAnchorZ = if (anchorZ == Int.MIN_VALUE) kotlin.math.floor(curCenterZ.toDouble()).toInt() else anchorZ
          val seq = latestRequestSeq.incrementAndGet()
          val req =
            TerrainBuildRequest(
              seq = seq,
              track = trackToUpload,
              propAssets = propAssetsToBuild,
              anchorTileX = safeAnchorX,
              anchorTileZ = safeAnchorZ,
              radius = radius,
              distantRadius = distantRadius,
              cameraCull = cameraCull,
              applyShadows = useShadows,
              showProps = showProps,
              showWaypoints = showWps,
              showCollisionBoxes = showBoxes,
              surfaceMode = surfaceMode,
              subdivision = subdivision,
              disableDistantMesh = disableDistantMeshFlag,
            )
          if (meshVertexBuffer == null) {
            // Initial frame of a newly loaded track: build synchronously so scene appears immediately
            applyBuiltEndlessScene(executeTerrainBuild(req))
          } else {
            scheduleAsyncTerrainBuild(req)
          }
        } else {
          isEndlessTerrain = false
          clearTrackOverlayBuffers()
          buildTrackGeometry(trackToUpload)
        }
      } else if (modelToUpload != null) {
        isTrackScene = false
        isEndlessTerrain = false
        clearTrackOverlayBuffers()
        buildModelGeometry(modelToUpload)
      } else {
        isEndlessTerrain = false
        meshVertexBuffer = null
        meshVertexCount = 0
        drawBatches = emptyList()
        wireVertexBuffer = null
        wireVertexCount = 0
        markerVertexBuffer = null
        markerVertexCount = 0
        clearTrackOverlayBuffers()
      }
    }

    // Pick up any completed background terrain rebuild without blocking
    if (isTrackScene && isEndlessTerrain) {
      val ready = readyEndlessScene
      if (ready != null && ready.track === trackToUpload) {
        readyEndlessScene = null
        applyBuiltEndlessScene(ready)
      }
    }

    if (rebuildPlayerScene) {
      if (pModelToUpload != null) {
        buildPlayerVehicleGeometry(pModelToUpload)
      } else {
        playerMeshVertexBuffer = null
        playerMeshVertexCount = 0
        playerDrawBatches = emptyList()
      }
    }
    if (rebuildPlayerTex) {
      uploadPlayerTextures(pTexToUpload, pTexMapToUpload)
    }

    if (rebuildTex) {
      uploadTextures(texToUpload, texMapToUpload)
    }
    if (rebuildDetailTex) {
      uploadTerrainDetailTexture(detailTexToUpload)
    }
    if (rebuildDistantTex) {
      uploadDistantTexture(distantBmpToUpload)
    }
    if (rebuildPropTex) {
      uploadPropTextures(propAssetsToBuild.texturesByName)
    }
    if (rebuildSkyTex) {
      uploadSkyboxTexture(skyTexToUpload)
    }
    if (rebuildWeatherTex) {
      uploadWeatherTextures(weatherTexToUpload)
    }
    if (rebuildSkyGeom || skyVertexBuffer == null || currentSkyboxProjection != skyProjToBuild) {
      currentSkyboxProjection = skyProjToBuild
      buildSkyboxGeometry(skyProjToBuild)
    }

    val tod = activeTimeOfDay
    val weatherNow = activeWeather
    val fogColor = AtmosphereHelper.computeFogColor(tod, weatherNow)
    if (isTrackScene) {
      GLES20.glClearColor(fogColor.first, fogColor.second, fogColor.third, 1.0f)
    } else {
      GLES20.glClearColor(0.055f, 0.063f, 0.075f, 1.0f)
    }

    val clearMask =
      GLES20.GL_COLOR_BUFFER_BIT or
        GLES20.GL_DEPTH_BUFFER_BIT or
        if (hasStencilBuffer) GLES20.GL_STENCIL_BUFFER_BIT else 0
    GLES20.glClear(clearMask)
    if (programId == 0) return
    GLES20.glUseProgram(programId)
    GLES20.glUniform1i(texSamplerHandle, 0)
    GLES20.glUniform1i(detailTexSamplerHandle, 1)
    GLES20.glUniform1i(useDetailTextureHandle, 0)

    Matrix.setLookAtM(viewMatrix, 0, camX, camY, camZ, lookTargetX, lookTargetY, lookTargetZ, 0f, 1f, 0f)

    // Configure atmospheric TimeOfDay + Weather Fog uniforms
    if (isTrackScene) {
      val fogStartWorld = weatherNow.fogStartUnits * EndlessTerrainBuilder.TILE_WORLD_SIZE
      val fogEndWorld = weatherNow.fogEndUnits * EndlessTerrainBuilder.TILE_WORLD_SIZE
      GLES20.glUniform1f(ambientIntensityHandle, tod.ambientIntensity)
      GLES20.glUniform1f(diffuseIntensityHandle, tod.diffuseIntensity)
      GLES20.glUniform3f(sunColorHandle, tod.sunColorRgb.first, tod.sunColorRgb.second, tod.sunColorRgb.third)
      GLES20.glUniform1i(fogEnabledHandle, 1)
      GLES20.glUniform3f(fogColorHandle, fogColor.first, fogColor.second, fogColor.third)
      GLES20.glUniform1f(fogStartWorldHandle, fogStartWorld)
      GLES20.glUniform1f(fogEndWorldHandle, fogEndWorld)
      GLES20.glUniform3f(camPosHandle, camX, camY, camZ)
    } else {
      GLES20.glUniform1f(ambientIntensityHandle, 0.36f)
      GLES20.glUniform1f(diffuseIntensityHandle, 0.66f)
      GLES20.glUniform3f(sunColorHandle, 1f, 1f, 1f)
      GLES20.glUniform1i(fogEnabledHandle, 0)
      GLES20.glUniform3f(fogColorHandle, 0.055f, 0.063f, 0.075f)
      GLES20.glUniform1f(fogStartWorldHandle, 100f)
      GLES20.glUniform1f(fogEndWorldHandle, 200f)
      GLES20.glUniform3f(camPosHandle, camX, camY, camZ)
    }
    GLES20.glUniform1f(skyboxFogMixHandle, 0f)

    // Render Skybox centered on camera if track view
    val sBuf = skyVertexBuffer
    if (isTrackScene && sBuf != null && skyVertexCount > 0) {
      GLES20.glDepthMask(false)
      val skyModelMatrix = FloatArray(16)
      Matrix.setIdentityM(skyModelMatrix, 0)
      Matrix.translateM(skyModelMatrix, 0, camX, camY, camZ)
      Matrix.multiplyMM(tempMatrix, 0, viewMatrix, 0, skyModelMatrix, 0)
      val skyMvp = FloatArray(16)
      Matrix.multiplyMM(skyMvp, 0, projMatrix, 0, tempMatrix, 0)

      GLES20.glUniformMatrix4fv(mvpHandle, 1, false, skyMvp, 0)
      GLES20.glUniformMatrix4fv(modelMatrixHandle, 1, false, skyModelMatrix, 0)
      GLES20.glUniform1i(isEmissiveHandle, 1)
      GLES20.glUniform1i(useVertexColorHandle, 0)
      GLES20.glUniform4f(colorTintHandle, tod.skyTintRgb.first, tod.skyTintRgb.second, tod.skyTintRgb.third, 1f)

      val skyFogMix =
        when (weatherNow) {
          WeatherType.CLEAR -> 0f
          WeatherType.DENSE_FOG -> 1.0f
          WeatherType.FOG -> 0.88f
          WeatherType.RAIN,
          WeatherType.SNOW -> 0.84f
        }
      GLES20.glUniform1f(skyboxFogMixHandle, skyFogMix)

      if (skyGlTextureId == 0) {
        skyGlTextureId =
          uploadSingleBitmapTexture(
            com.example.data.WeatherAssetsHelper.createProceduralSkyTexture(
              timeOfDay = tod,
              weather = weatherNow,
              displayName = "fallback_sky",
            ),
            clampToEdge = true,
          )
      }

      if (skyGlTextureId != 0) {
        GLES20.glActiveTexture(GLES20.GL_TEXTURE0)
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, skyGlTextureId)
        GLES20.glUniform1i(texSamplerHandle, 0)
        GLES20.glUniform1i(useTextureHandle, 1)
      } else {
        GLES20.glUniform1i(useTextureHandle, 0)
        GLES20.glUniform4f(flatColorHandle, fogColor.first, fogColor.second, fogColor.third, 1.0f)
      }

      bindInterleavedBuffer(sBuf)
      GLES20.glDrawArrays(GLES20.GL_TRIANGLES, 0, skyVertexCount)
      GLES20.glDepthMask(true)
      GLES20.glUniform1i(isEmissiveHandle, 0)
      GLES20.glUniform1f(skyboxFogMixHandle, 0f)
      GLES20.glUniform4f(colorTintHandle, 1f, 1f, 1f, 1f)
    }

    // Apply smooth fractional sub-tile offset in modelMatrix so camera/vehicle motion between integer tiles has zero geometry rebuilds
    Matrix.setIdentityM(modelMatrix, 0)
    if (isTrackScene && isEndlessTerrain && terrainData != null) {
      val fracX = wrappedFracDelta(curCenterX, builtAnchorTileX.toFloat(), terrainData.gridSize)
      val fracZ = wrappedFracDelta(curCenterZ, builtAnchorTileZ.toFloat(), terrainData.gridSize)
      Matrix.translateM(
        modelMatrix,
        0,
        -fracX * EndlessTerrainBuilder.TILE_WORLD_SIZE,
        0f,
        -fracZ * EndlessTerrainBuilder.TILE_WORLD_SIZE,
      )
    }
    Matrix.multiplyMM(tempMatrix, 0, viewMatrix, 0, modelMatrix, 0)
    Matrix.multiplyMM(mvpMatrix, 0, projMatrix, 0, tempMatrix, 0)

    GLES20.glUniformMatrix4fv(mvpHandle, 1, false, mvpMatrix, 0)
    GLES20.glUniformMatrix4fv(modelMatrixHandle, 1, false, modelMatrix, 0)
    GLES20.glUniform3f(
      lightDirHandle,
      PlayerShadowMath.SUN_DIR_X,
      PlayerShadowMath.SUN_DIR_Y,
      PlayerShadowMath.SUN_DIR_Z,
    )
    GLES20.glUniform1i(isEmissiveHandle, 0)
    GLES20.glUniform4f(colorTintHandle, 1f, 1f, 1f, 1f)

    // Precompute player truck matrix and dynamic directional red rearward & tinted forward cone uniforms
    val pvBuf = playerMeshVertexBuffer
    val hasPlayerTruck = isTrackScene && isEndlessTerrain && terrainData != null && pvBuf != null && playerMeshVertexCount > 0
    val art = playerArticulationState
    val activeLighting =
      when {
        hasPlayerTruck ->
          TruckDrivePhysics.computeLightingState(
            isBraking = art.tailLightIntensity >= 0.75f,
            headlightsEnabled = art.headlightsEnabled,
            fogLightsInstalled = art.fogLightsInstalled,
            drivingLightsInstalled = art.drivingLightsInstalled,
          ).copy(tailLightIntensity = art.tailLightIntensity.coerceIn(0f, 1f))
        !isTrackScene && modelToUpload != null ->
          TruckDrivePhysics.computeLightingState(
            isBraking = previewTailIntensity >= 0.75f,
            headlightsEnabled = previewHeadlightsOn || previewTailIntensity in 0.1f..0.7f,
            fogLightsInstalled = previewFogLightsOn,
            drivingLightsInstalled = previewDrivingLightsOn,
          ).copy(tailLightIntensity = previewTailIntensity.coerceIn(0f, 1f))
        else -> TruckLightingState()
      }
    val activeTailIntensity = activeLighting.tailLightIntensity
    if (hasPlayerTruck && terrainData != null) {
      val footScale = EndlessTerrainBuilder.TILE_WORLD_SIZE / terrainData.tileSizeFt
      val avgWheelOffsetModel =
        0.25f * (art.wheelOffsetFlModel + art.wheelOffsetFrModel + art.wheelOffsetRlModel + art.wheelOffsetRrModel)
      Matrix.setIdentityM(playerModelMatrix, 0)
      Matrix.translateM(playerModelMatrix, 0, 0f, centerGroundWorldY + playerWorldYOffset, 0f)
      Matrix.rotateM(playerModelMatrix, 0, 180f - playerWorldYawDeg, 0f, 1f, 0f)
      Matrix.rotateM(playerModelMatrix, 0, -playerWorldPitchDeg, 1f, 0f, 0f)
      Matrix.rotateM(playerModelMatrix, 0, -playerWorldRollDeg, 0f, 0f, 1f)
      Matrix.scaleM(playerModelMatrix, 0, footScale, footScale, footScale)
      // Model Y=0 is the tire bottom at static_bpos (full extension, compression=0).
      // Shifting the chassis down by avgWheelOffsetModel keeps compressed tire bottoms flush on ground.
      Matrix.translateM(playerModelMatrix, 0, 0f, -avgWheelOffsetModel, 0f)
    }

    if (activeTailIntensity > 0.001f) {
      if (hasPlayerTruck) {
        val localPos = playerRigPivots.rearLightPos
        val localDir = playerRigPivots.rearLightDir
        val inPos = floatArrayOf(localPos.first, localPos.second, localPos.third, 1f)
        val inDir = floatArrayOf(localDir.first, localDir.second, localDir.third, 0f)
        val outPos = FloatArray(4)
        val outDir = FloatArray(4)
        Matrix.multiplyMV(outPos, 0, playerModelMatrix, 0, inPos, 0)
        Matrix.multiplyMV(outDir, 0, playerModelMatrix, 0, inDir, 0)
        val dirLen = sqrt(outDir[0] * outDir[0] + outDir[1] * outDir[1] + outDir[2] * outDir[2]).coerceAtLeast(1e-5f)
        GLES20.glUniform1f(rearLightIntensityHandle, activeTailIntensity)
        GLES20.glUniform3f(rearLightPosHandle, outPos[0], outPos[1], outPos[2])
        GLES20.glUniform3f(rearLightDirHandle, outDir[0] / dirLen, outDir[1] / dirLen, outDir[2] / dirLen)
        GLES20.glUniform1f(rearLightRangeHandle, 0.18f)
      } else {
        val pos = previewRearLightPos
        val dir = previewRearLightDir
        val dirLen = sqrt(dir.first * dir.first + dir.second * dir.second + dir.third * dir.third).coerceAtLeast(1e-5f)
        GLES20.glUniform1f(rearLightIntensityHandle, activeTailIntensity)
        GLES20.glUniform3f(rearLightPosHandle, pos.first, pos.second, pos.third)
        GLES20.glUniform3f(rearLightDirHandle, dir.first / dirLen, dir.second / dirLen, dir.third / dirLen)
        GLES20.glUniform1f(rearLightRangeHandle, 3.8f)
      }
    } else {
      GLES20.glUniform1f(rearLightIntensityHandle, 0f)
      GLES20.glUniform3f(rearLightPosHandle, 0f, 0f, 0f)
      GLES20.glUniform3f(rearLightDirHandle, 0f, 0f, 1f)
      GLES20.glUniform1f(rearLightRangeHandle, 1f)
    }

    val activeHeadIntensity = activeLighting.headlightIntensity
    val fogBoost = if (activeLighting.fogLightIntensity > 0.001f) 1.25f else 1.0f
    val headTint = activeLighting.headlightTintRgb
    if (activeHeadIntensity > 0.001f) {
      GLES20.glUniform3f(headLightColorHandle, headTint.first, headTint.second, headTint.third)
      if (hasPlayerTruck) {
        val localPos = playerRigPivots.frontLightPos
        val localDir = playerRigPivots.frontLightDir
        val inPos = floatArrayOf(localPos.first, localPos.second, localPos.third, 1f)
        val inDir = floatArrayOf(localDir.first, localDir.second, localDir.third, 0f)
        val outPos = FloatArray(4)
        val outDir = FloatArray(4)
        Matrix.multiplyMV(outPos, 0, playerModelMatrix, 0, inPos, 0)
        Matrix.multiplyMV(outDir, 0, playerModelMatrix, 0, inDir, 0)
        val dirLen = sqrt(outDir[0] * outDir[0] + outDir[1] * outDir[1] + outDir[2] * outDir[2]).coerceAtLeast(1e-5f)
        GLES20.glUniform1f(headLightIntensityHandle, activeHeadIntensity * fogBoost)
        GLES20.glUniform3f(headLightPosHandle, outPos[0], outPos[1], outPos[2])
        GLES20.glUniform3f(headLightDirHandle, outDir[0] / dirLen, outDir[1] / dirLen, outDir[2] / dirLen)
        GLES20.glUniform1f(headLightRangeHandle, 0.42f * fogBoost)
      } else {
        val pos = previewFrontLightPos
        val dir = previewFrontLightDir
        val dirLen = sqrt(dir.first * dir.first + dir.second * dir.second + dir.third * dir.third).coerceAtLeast(1e-5f)
        GLES20.glUniform1f(headLightIntensityHandle, activeHeadIntensity * fogBoost)
        GLES20.glUniform3f(headLightPosHandle, pos.first, pos.second, pos.third)
        GLES20.glUniform3f(headLightDirHandle, dir.first / dirLen, dir.second / dirLen, dir.third / dirLen)
        GLES20.glUniform1f(headLightRangeHandle, 5.2f * fogBoost)
      }
    } else {
      GLES20.glUniform1f(headLightIntensityHandle, 0f)
      GLES20.glUniform3f(headLightPosHandle, 0f, 0f, 0f)
      GLES20.glUniform3f(headLightDirHandle, 0f, 0f, -1f)
      GLES20.glUniform1f(headLightRangeHandle, 1f)
      GLES20.glUniform3f(headLightColorHandle, 1f, 0.88f, 0.42f)
    }

    // 1. Ground Reference Grid
    if (showGridEnabled && gridVertexBuffer != null && gridVertexCount > 0) {
      drawLineBuffer(gridVertexBuffer!!, gridVertexCount, 0.22f, 0.26f, 0.33f, 0.55f)
    }

    val hiddenParts = hiddenSubMeshIndices

    // 2. Main 3D Mesh or Detail Terrain Ring
    val vBuf = meshVertexBuffer
    if (vBuf != null && meshVertexCount > 0) {
      bindInterleavedBuffer(vBuf)
      GLES20.glUniform1i(useVertexColorHandle, if (isTrackScene && (!hasActiveTexture || isEndlessTerrain)) 1 else 0)
      GLES20.glUniform4f(flatColorHandle, 0.92f, 0.62f, 0.16f, 1.0f)

      if (!isTrackScene && drawBatches.isNotEmpty()) {
        val activeSteer = previewSteerDeg
        // Pass A: opaque & standard alpha submeshes
        for (batch in drawBatches) {
          if (batch.subMeshIndex in hiddenParts) continue
          if (batch.blendMode == EvoBlendMode.ADDITIVE || isAdditiveLightRole(batch.role)) {
            continue
          }
          val batchMat = computePreviewBatchMatrix(batch, activeSteer, modelMatrix)
          Matrix.multiplyMM(tempMatrix, 0, viewMatrix, 0, batchMat, 0)
          Matrix.multiplyMM(mvpMatrix, 0, projMatrix, 0, tempMatrix, 0)
          GLES20.glUniformMatrix4fv(mvpHandle, 1, false, mvpMatrix, 0)
          GLES20.glUniformMatrix4fv(modelMatrixHandle, 1, false, batchMat, 0)

          val texId =
            batch.textureKey?.let { subMeshGlTextures[it] }
              ?: if (batch.solidColorRgb == null && hasActiveTexture && glTextureId != 0) glTextureId else 0
          if (texId != 0) {
            GLES20.glActiveTexture(GLES20.GL_TEXTURE0)
            GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, texId)
            GLES20.glUniform1i(texSamplerHandle, 0)
            GLES20.glUniform1i(useTextureHandle, 1)
          } else {
            val rgb = batch.solidColorRgb
            if (rgb != null) {
              GLES20.glUniform4f(flatColorHandle, rgb.first, rgb.second, rgb.third, 1.0f)
            } else {
              GLES20.glUniform4f(flatColorHandle, 0.92f, 0.62f, 0.16f, 1.0f)
            }
            GLES20.glUniform1i(useTextureHandle, 0)
          }
          GLES20.glDrawArrays(GLES20.GL_TRIANGLES, batch.startVertex, batch.vertexCount)
        }

        // Pass B: positive alpha (additive) blending for LightBL/BR, LightHL/HR, LightB1..4, and ADDITIVE parts
        drawAdditiveBatches(
          batches = drawBatches,
          hiddenParts = hiddenParts,
          steerDeg = activeSteer,
          baseMatrix = modelMatrix,
          lighting = activeLighting,
          textureMap = subMeshGlTextures,
          fallbackTexId = if (hasActiveTexture) glTextureId else 0,
        )

        // Restore main modelMatrix for subsequent overlays
        Matrix.multiplyMM(tempMatrix, 0, viewMatrix, 0, modelMatrix, 0)
        Matrix.multiplyMM(mvpMatrix, 0, projMatrix, 0, tempMatrix, 0)
        GLES20.glUniformMatrix4fv(mvpHandle, 1, false, mvpMatrix, 0)
        GLES20.glUniformMatrix4fv(modelMatrixHandle, 1, false, modelMatrix, 0)
      } else {
        if (hasActiveTexture && glTextureId != 0) {
          GLES20.glActiveTexture(GLES20.GL_TEXTURE0)
          GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, glTextureId)
          GLES20.glUniform1i(texSamplerHandle, 0)
          GLES20.glUniform1i(useTextureHandle, 1)
        } else {
          GLES20.glUniform1i(useTextureHandle, 0)
        }
        val bindDetail = isTrackScene && isEndlessTerrain && hasTerrainDetailTexture && terrainDetailGlTexId != 0
        if (bindDetail) {
          GLES20.glActiveTexture(GLES20.GL_TEXTURE1)
          GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, terrainDetailGlTexId)
          GLES20.glUniform1i(detailTexSamplerHandle, 1)
          GLES20.glUniform1f(detailTileSizeHandle, EndlessTerrainBuilder.TILE_WORLD_SIZE)
          GLES20.glUniform1f(detailScaleHandle, terrainDetailModulateScale)
          GLES20.glUniform2f(detailUvOffsetHandle, builtDetailUvOffsetX, builtDetailUvOffsetZ)
          GLES20.glUniform3f(detailFocusPosHandle, lookTargetX, lookTargetY, lookTargetZ)
          // GROUND.CPP::addToDetailList distance fade (extended slightly for wide overview camera)
          val fadeScale = if (chaseCamEnabled || freeCamEnabled) 1.0f else 1.8f
          GLES20.glUniform1f(detailFadeStartHandle, 6.0f * EndlessTerrainBuilder.TILE_WORLD_SIZE * fadeScale)
          GLES20.glUniform1f(detailFadeEndHandle, 14.0f * EndlessTerrainBuilder.TILE_WORLD_SIZE * fadeScale)
          GLES20.glUniform1i(useDetailTextureHandle, 1)
        } else {
          GLES20.glUniform1i(useDetailTextureHandle, 0)
        }
        GLES20.glDrawArrays(GLES20.GL_TRIANGLES, 0, meshVertexCount)
        if (bindDetail) {
          GLES20.glUniform1i(useDetailTextureHandle, 0)
          GLES20.glActiveTexture(GLES20.GL_TEXTURE1)
          GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, 0)
          GLES20.glActiveTexture(GLES20.GL_TEXTURE0)
        }
      }
    }

    // 2b. Full Unculled Distant Mesh lowered vertically (single merged whole-terrain texture)
    val dBuf = distantMeshVertexBuffer
    if (isTrackScene && isEndlessTerrain && dBuf != null && distantMeshVertexCount > 0 && !weatherNow.disablesDistantMesh) {
      bindInterleavedBuffer(dBuf)
      if (hasDistantTexture && distantGlTextureId != 0) {
        GLES20.glActiveTexture(GLES20.GL_TEXTURE0)
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, distantGlTextureId)
        GLES20.glUniform1i(texSamplerHandle, 0)
        GLES20.glUniform1i(useTextureHandle, 1)
        GLES20.glUniform1i(useVertexColorHandle, 0)
      } else {
        GLES20.glUniform1i(useTextureHandle, 0)
        GLES20.glUniform1i(useVertexColorHandle, 0)
        GLES20.glUniform4f(flatColorHandle, 0.62f, 0.48f, 0.34f, 1.0f)
      }
      GLES20.glDrawArrays(GLES20.GL_TRIANGLES, 0, distantMeshVertexCount)
    }

    // 2c. Track Water Plane (or solid frozen ice surface when WeatherType.SNOW)
    if (isTrackScene && isEndlessTerrain && terrainData != null && trackToUpload != null &&
      trackToUpload.hasActiveWaterPlane && trackToUpload.waterHeightFt != null
    ) {
      val refHeightFt = (terrainData.minHeightFt + terrainData.maxHeightFt) * 0.5f
      val waterWorldY = (trackToUpload.waterHeightFt - refHeightFt) * EndlessTerrainBuilder.HEIGHT_WORLD_SCALE
      val span = if (weatherNow.disablesDistantMesh) 2.5f else 11.5f
      val isFrozenSnow = weatherNow == WeatherType.SNOW
      val waterCol = trackToUpload.waterColorRgb
      val wr = if (isFrozenSnow) 0.80f else ((waterCol?.first ?: 46) / 255f).coerceIn(0f, 1f)
      val wg = if (isFrozenSnow) 0.88f else ((waterCol?.second ?: 92) / 255f).coerceIn(0f, 1f)
      val wb = if (isFrozenSnow) 0.96f else ((waterCol?.third ?: 132) / 255f).coerceIn(0f, 1f)
      val rawOpacity =
        if (trackToUpload.waterOpacity > 0) {
          (trackToUpload.waterOpacity / 255f).coerceIn(0.35f, 0.92f)
        } else {
          0.62f
        }
      val wa = if (isFrozenSnow) 0.96f else rawOpacity

      val wx0 = camX - span
      val wx1 = camX + span
      val wz0 = camZ - span
      val wz1 = camZ + span
      val pts =
        floatArrayOf(
          wx0, waterWorldY, wz0,
          wx0, waterWorldY, wz1,
          wx1, waterWorldY, wz0,
          wx1, waterWorldY, wz0,
          wx0, waterWorldY, wz1,
          wx1, waterWorldY, wz1,
        )
      var idx = 0
      for (v in 0 until 6) {
        val px = pts[v * 3]
        val py = pts[v * 3 + 1]
        val pz = pts[v * 3 + 2]
        waterQuadData[idx++] = px
        waterQuadData[idx++] = py
        waterQuadData[idx++] = pz
        waterQuadData[idx++] = 0f
        waterQuadData[idx++] = 1f
        waterQuadData[idx++] = 0f
        waterQuadData[idx++] = 0f
        waterQuadData[idx++] = 0f
        waterQuadData[idx++] = wr
        waterQuadData[idx++] = wg
        waterQuadData[idx++] = wb
      }
      waterQuadBuffer.clear()
      waterQuadBuffer.put(waterQuadData)
      waterQuadBuffer.position(0)

      val idMat = FloatArray(16)
      Matrix.setIdentityM(idMat, 0)
      Matrix.multiplyMM(mvpMatrix, 0, projMatrix, 0, viewMatrix, 0)
      GLES20.glUniformMatrix4fv(mvpHandle, 1, false, mvpMatrix, 0)
      GLES20.glUniformMatrix4fv(modelMatrixHandle, 1, false, idMat, 0)
      GLES20.glUniform1i(useTextureHandle, 0)
      GLES20.glUniform1i(useVertexColorHandle, 0)
      GLES20.glUniform4f(flatColorHandle, wr, wg, wb, wa)
      if (!isFrozenSnow) {
        GLES20.glDepthMask(false)
      }
      bindInterleavedBuffer(waterQuadBuffer)
      GLES20.glDrawArrays(GLES20.GL_TRIANGLES, 0, 6)
      if (!isFrozenSnow) {
        GLES20.glDepthMask(true)
      }

      // Restore terrain modelMatrix for wireframes/props/waypoints
      Matrix.multiplyMM(tempMatrix, 0, viewMatrix, 0, modelMatrix, 0)
      Matrix.multiplyMM(mvpMatrix, 0, projMatrix, 0, tempMatrix, 0)
      GLES20.glUniformMatrix4fv(mvpHandle, 1, false, mvpMatrix, 0)
      GLES20.glUniformMatrix4fv(modelMatrixHandle, 1, false, modelMatrix, 0)
    }

    // 2d. Real-time Tire Tracks / Skid Marks (port of SKID.CPP ring-buffer ribbons)
    val skidTracker = activeSkidMarks
    if (isTrackScene && isEndlessTerrain && terrainData != null && skidTracker != null) {
      drawSkidMarks(skidTracker, terrainData, curCenterX, curCenterZ)
    }

    // 3. Optional Wireframe Overlay (detail + distant)
    if (wireframeEnabled && wireVertexBuffer != null && wireVertexCount > 0) {
      if (!isTrackScene && drawBatches.isNotEmpty()) {
        drawLineBufferBatches(wireVertexBuffer!!, drawBatches, hiddenParts, 0.98f, 0.72f, 0.18f, 0.85f)
      } else {
        drawLineBuffer(wireVertexBuffer!!, wireVertexCount, 0.98f, 0.72f, 0.18f, 0.85f)
      }
    }
    if (wireframeEnabled && isTrackScene && isEndlessTerrain && distantWireVertexBuffer != null && distantWireVertexCount > 0) {
      drawLineBuffer(distantWireVertexBuffer!!, distantWireVertexCount, 0.34f, 0.74f, 0.96f, 0.70f)
    }

    // 4. Mounted Track .SMF/.BIN Prop Models
    val pBuf = propMeshVertexBuffer
    if (isTrackScene && isEndlessTerrain && pBuf != null && propDrawBatches.isNotEmpty()) {
      bindInterleavedBuffer(pBuf)
      GLES20.glUniform1i(useVertexColorHandle, 0)
      for (batch in propDrawBatches) {
        val texId = batch.textureKey?.let { propGlTextures[it] } ?: 0
        if (texId != 0) {
          GLES20.glActiveTexture(GLES20.GL_TEXTURE0)
          GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, texId)
          GLES20.glUniform1i(texSamplerHandle, 0)
          GLES20.glUniform1i(useTextureHandle, 1)
        } else {
          val rgb = batch.solidColorRgb
          if (rgb != null) {
            GLES20.glUniform4f(flatColorHandle, rgb.first, rgb.second, rgb.third, 1.0f)
          } else {
            GLES20.glUniform4f(flatColorHandle, 0.78f, 0.68f, 0.56f, 1.0f)
          }
          GLES20.glUniform1i(useTextureHandle, 0)
        }
        GLES20.glDrawArrays(GLES20.GL_TRIANGLES, batch.startVertex, batch.vertexCount)
      }
    }

    // 5. Track Waypoints & Fallback Prop Markers (for unmounted models)
    if (isTrackScene && markerVertexBuffer != null && markerVertexCount > 0) {
      drawLineBuffer(markerVertexBuffer!!, markerVertexCount, 0.18f, 0.86f, 0.75f, 0.95f)
    }
    if (isTrackScene && propMarkerVertexBuffer != null && propMarkerVertexCount > 0) {
      drawLineBuffer(propMarkerVertexBuffer!!, propMarkerVertexCount, 0.96f, 0.48f, 0.22f, 0.92f)
    }

    // 6. Translucent Rainbow Collision Boxes + Crisp Wireframe Edges
    val cbBuf = collisionBoxTriBuffer
    if (isTrackScene && isEndlessTerrain && cbBuf != null && collisionBoxTriVertexCount > 0 && rainbowGlTextureId != 0) {
      GLES20.glEnable(GLES20.GL_BLEND)
      GLES20.glBlendFunc(GLES20.GL_SRC_ALPHA, GLES20.GL_ONE_MINUS_SRC_ALPHA)
      GLES20.glDepthMask(false)

      bindInterleavedBuffer(cbBuf)
      GLES20.glActiveTexture(GLES20.GL_TEXTURE0)
      GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, rainbowGlTextureId)
      GLES20.glUniform1i(texSamplerHandle, 0)
      GLES20.glUniform1i(useTextureHandle, 1)
      GLES20.glUniform1i(useVertexColorHandle, 0)
      GLES20.glDrawArrays(GLES20.GL_TRIANGLES, 0, collisionBoxTriVertexCount)

      GLES20.glDepthMask(true)
    }
    if (isTrackScene && isEndlessTerrain && collisionBoxWireBuffer != null && collisionBoxWireVertexCount > 0) {
      drawLineBuffer(collisionBoxWireBuffer!!, collisionBoxWireVertexCount, 1.0f, 1.0f, 1.0f, 0.72f)
    }

    // 6.5. Player Vehicle Cast Shadow (planar projected articulated mesh with stencil anti-overlap)
    if (hasPlayerTruck && pvBuf != null && playerDrawBatches.isNotEmpty() && terrainData != null && trackToUpload != null) {
      drawPlayerVehicleShadow(
        pvBuf = pvBuf,
        batches = playerDrawBatches,
        art = art,
        pivots = playerRigPivots,
        baseMatrix = playerModelMatrix,
        terrainData = terrainData,
        track = trackToUpload,
        curCenterX = curCenterX,
        curCenterZ = curCenterZ,
        surfaceMode = surfaceMode,
        tod = tod,
        weatherNow = weatherNow,
      )
    }

    // 7. Player Truck Vehicle Overlay (Test Drive mode on Endless Terrain with articulated wheels & suspension)
    if (hasPlayerTruck && pvBuf != null) {
      bindInterleavedBuffer(pvBuf)
      GLES20.glUniform1i(useVertexColorHandle, 0)

      val pivots = playerRigPivots

      if (playerDrawBatches.isNotEmpty()) {
        // Pass A: opaque & standard submeshes
        for (batch in playerDrawBatches) {
          if (batch.blendMode == EvoBlendMode.ADDITIVE || isAdditiveLightRole(batch.role)) {
            continue
          }
          val activeMatrix =
            computePlayerPartMatrix(
              batch = batch,
              art = art,
              pivots = pivots,
              baseMatrix = playerModelMatrix,
            )
          Matrix.multiplyMM(tempMatrix, 0, viewMatrix, 0, activeMatrix, 0)
          Matrix.multiplyMM(mvpMatrix, 0, projMatrix, 0, tempMatrix, 0)
          GLES20.glUniformMatrix4fv(mvpHandle, 1, false, mvpMatrix, 0)
          GLES20.glUniformMatrix4fv(modelMatrixHandle, 1, false, activeMatrix, 0)

          val texId =
            batch.textureKey?.let { playerSubMeshGlTextures[it] }
              ?: if (batch.solidColorRgb == null && hasPlayerActiveTexture && playerGlTextureId != 0) playerGlTextureId else 0
          if (texId != 0) {
            GLES20.glActiveTexture(GLES20.GL_TEXTURE0)
            GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, texId)
            GLES20.glUniform1i(texSamplerHandle, 0)
            GLES20.glUniform1i(useTextureHandle, 1)
          } else {
            val rgb = batch.solidColorRgb
            if (rgb != null) {
              GLES20.glUniform4f(flatColorHandle, rgb.first, rgb.second, rgb.third, 1.0f)
            } else {
              GLES20.glUniform4f(flatColorHandle, 0.92f, 0.62f, 0.16f, 1.0f)
            }
            GLES20.glUniform1i(useTextureHandle, 0)
          }
          GLES20.glDrawArrays(GLES20.GL_TRIANGLES, batch.startVertex, batch.vertexCount)
        }

        // Pass B: LightBL/BR, LightHL/HR, LightB1..4 & ADDITIVE parts with positive alpha blending (GL_SRC_ALPHA, GL_ONE)
        drawPlayerAdditiveBatches(
          batches = playerDrawBatches,
          art = art,
          pivots = pivots,
          baseMatrix = playerModelMatrix,
          lighting = activeLighting,
        )
      }
    }

    // 8. Weather Particle Pass (Rain drops + ground/water splashes + lazy drifting snow)
    if (isTrackScene && isEndlessTerrain && (weatherNow == WeatherType.RAIN || weatherNow == WeatherType.SNOW)) {
      val nowNanos = System.nanoTime()
      val dtSec =
        if (lastWeatherFrameNanos == 0L) {
          0.016f
        } else {
          ((nowNanos - lastWeatherFrameNanos).toDouble() / 1_000_000_000.0).toFloat().coerceIn(0.001f, 0.05f)
        }
      lastWeatherFrameNanos = nowNanos

      if (rainDropGlTexId == 0 || snowFlakeGlTexId == 0) {
        uploadWeatherTextures(weatherTexToUpload)
      }

      weatherParticles.stepAndBuild(
        weather = weatherNow,
        rainCount = activeRainDropCount,
        snowCount = activeSnowFlakeCount,
        snowTexWidth = snowFlakeTexWidth,
        snowTexHeight = snowFlakeTexHeight,
        dtSec = dtSec,
        camX = camX,
        camY = camY,
        camZ = camZ,
        lookDirX = lookDirX,
        lookDirY = lookDirY,
        lookDirZ = lookDirZ,
        centerGroundWorldY = centerGroundWorldY,
        isLowFollowCam = (chaseCamEnabled || freeCamEnabled),
        terrainCenterX = curCenterX,
        terrainCenterZ = curCenterZ,
        track = trackToUpload,
        surfaceMode = surfaceMode,
        anchorTileX = builtAnchorTileX,
        anchorTileZ = builtAnchorTileZ,
      )

      val particleLight = (0.35f + tod.ambientIntensity * 0.9f).coerceIn(0.28f, 1.0f)
      val idMat = FloatArray(16)
      Matrix.setIdentityM(idMat, 0)
      Matrix.multiplyMM(mvpMatrix, 0, projMatrix, 0, viewMatrix, 0)
      GLES20.glUniformMatrix4fv(mvpHandle, 1, false, mvpMatrix, 0)
      GLES20.glUniformMatrix4fv(modelMatrixHandle, 1, false, idMat, 0)
      GLES20.glEnable(GLES20.GL_BLEND)
      GLES20.glBlendFunc(GLES20.GL_SRC_ALPHA, GLES20.GL_ONE_MINUS_SRC_ALPHA)
      GLES20.glDepthMask(false)
      GLES20.glUniform1i(isEmissiveHandle, 1)
      GLES20.glUniform1i(useVertexColorHandle, 1)

      if (weatherNow == WeatherType.RAIN) {
        drawWeatherBuffer(
          floats = weatherParticles.rainFloats,
          vertexCount = weatherParticles.rainVertexCount,
          glTexId = rainDropGlTexId,
          tintR = 0.85f * particleLight,
          tintG = 0.92f * particleLight,
          tintB = 1.0f * particleLight,
        )
        drawWeatherBuffer(
          floats = weatherParticles.groundSplashFloats,
          vertexCount = weatherParticles.groundSplashVertexCount,
          glTexId = rainSplashGroundGlTexId,
          tintR = 0.88f * particleLight,
          tintG = 0.94f * particleLight,
          tintB = 1.0f * particleLight,
        )
        drawWeatherBuffer(
          floats = weatherParticles.waterSplashFloats,
          vertexCount = weatherParticles.waterSplashVertexCount,
          glTexId = rainSplashWaterGlTexId,
          tintR = 0.92f * particleLight,
          tintG = 0.97f * particleLight,
          tintB = 1.0f * particleLight,
        )
      } else if (weatherNow == WeatherType.SNOW) {
        drawWeatherBuffer(
          floats = weatherParticles.snowFloats,
          vertexCount = weatherParticles.snowVertexCount,
          glTexId = snowFlakeGlTexId,
          tintR = 0.95f * particleLight,
          tintG = 0.97f * particleLight,
          tintB = 1.0f * particleLight,
        )
      }

      GLES20.glDepthMask(true)
      GLES20.glUniform1i(isEmissiveHandle, 0)
      GLES20.glUniform1i(useVertexColorHandle, 0)
      GLES20.glUniform4f(colorTintHandle, 1f, 1f, 1f, 1f)
    } else {
      lastWeatherFrameNanos = 0L
      weatherParticles.clear()
    }
  }

  private fun computePreviewBatchMatrix(
    batch: DrawBatch,
    steerDeg: Float,
    baseMatrix: FloatArray,
  ): FloatArray {
    val wheelSteer = wheelSteerDegForRole(batch.role, steerDeg)
    if (abs(wheelSteer) <= 0.01f) return baseMatrix
    val (px, py, pz) = batch.pivotCenter
    Matrix.setIdentityM(partLocalMatrix, 0)
    Matrix.translateM(partLocalMatrix, 0, px, py, pz)
    Matrix.rotateM(partLocalMatrix, 0, wheelSteer, 0f, 1f, 0f)
    Matrix.translateM(partLocalMatrix, 0, -px, -py, -pz)
    Matrix.multiplyMM(partWorldMatrix, 0, baseMatrix, 0, partLocalMatrix, 0)
    return partWorldMatrix
  }

  private fun additiveParamsForBatch(
    role: PlayerPartRole,
    lighting: TruckLightingState,
  ): Pair<Float, Triple<Float, Float, Float>> =
    when (role) {
      PlayerPartRole.LIGHT_BL,
      PlayerPartRole.LIGHT_BR -> lighting.tailLightIntensity to Triple(1.0f, 0.35f, 0.25f)
      PlayerPartRole.LIGHT_HL,
      PlayerPartRole.LIGHT_HR -> lighting.headlightIntensity to lighting.headlightTintRgb
      PlayerPartRole.LIGHT_FOG_B -> lighting.fogLightIntensity to lighting.fogLightTintRgb
      else -> 1.0f to Triple(1.0f, 1.0f, 1.0f)
    }

  private fun drawAdditiveBatches(
    batches: List<DrawBatch>,
    hiddenParts: Set<Int>,
    steerDeg: Float,
    baseMatrix: FloatArray,
    lighting: TruckLightingState,
    textureMap: Map<String, Int>,
    fallbackTexId: Int,
  ) {
    var didConfigureBlend = false
    for (batch in batches) {
      if (batch.subMeshIndex in hiddenParts) continue
      val isLightRole = isAdditiveLightRole(batch.role)
      if (!isLightRole && batch.blendMode != EvoBlendMode.ADDITIVE) continue
      val (activeIntensity, tintRgb) = additiveParamsForBatch(batch.role, lighting)
      if (activeIntensity <= 0.001f) continue

      if (!didConfigureBlend) {
        GLES20.glEnable(GLES20.GL_BLEND)
        GLES20.glBlendFunc(GLES20.GL_SRC_ALPHA, GLES20.GL_ONE)
        GLES20.glDepthMask(false)
        GLES20.glUniform1i(isEmissiveHandle, 1)
        didConfigureBlend = true
      }

      val batchMat = computePreviewBatchMatrix(batch, steerDeg, baseMatrix)
      Matrix.multiplyMM(tempMatrix, 0, viewMatrix, 0, batchMat, 0)
      Matrix.multiplyMM(mvpMatrix, 0, projMatrix, 0, tempMatrix, 0)
      GLES20.glUniformMatrix4fv(mvpHandle, 1, false, mvpMatrix, 0)
      GLES20.glUniformMatrix4fv(modelMatrixHandle, 1, false, batchMat, 0)

      val texId =
        batch.textureKey?.let { textureMap[it] }
          ?: if (batch.solidColorRgb == null && fallbackTexId != 0) fallbackTexId else 0
      if (texId != 0) {
        GLES20.glActiveTexture(GLES20.GL_TEXTURE0)
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, texId)
        GLES20.glUniform1i(texSamplerHandle, 0)
        GLES20.glUniform1i(useTextureHandle, 1)
        GLES20.glUniform4f(colorTintHandle, tintRgb.first, tintRgb.second, tintRgb.third, activeIntensity)
      } else {
        GLES20.glUniform1i(useTextureHandle, 0)
        if (batch.role == PlayerPartRole.LIGHT_BL || batch.role == PlayerPartRole.LIGHT_BR) {
          GLES20.glUniform4f(flatColorHandle, 1.0f, 0.14f, 0.08f, 1.0f)
        } else if (isLightRole) {
          GLES20.glUniform4f(flatColorHandle, tintRgb.first, tintRgb.second, tintRgb.third, 1.0f)
        } else {
          val rgb = batch.solidColorRgb
          if (rgb != null) {
            GLES20.glUniform4f(flatColorHandle, rgb.first, rgb.second, rgb.third, 1.0f)
          } else {
            GLES20.glUniform4f(flatColorHandle, 1.0f, 0.25f, 0.15f, 1.0f)
          }
        }
        GLES20.glUniform4f(colorTintHandle, 1f, 1f, 1f, activeIntensity)
      }
      GLES20.glDrawArrays(GLES20.GL_TRIANGLES, batch.startVertex, batch.vertexCount)
    }

    if (didConfigureBlend) {
      GLES20.glDepthMask(true)
      GLES20.glBlendFunc(GLES20.GL_SRC_ALPHA, GLES20.GL_ONE_MINUS_SRC_ALPHA)
      GLES20.glUniform1i(isEmissiveHandle, 0)
      GLES20.glUniform4f(colorTintHandle, 1f, 1f, 1f, 1f)
    }
  }

  private fun drawPlayerAdditiveBatches(
    batches: List<PlayerDrawBatch>,
    art: TruckArticulationState,
    pivots: PlayerRigPivots,
    baseMatrix: FloatArray,
    lighting: TruckLightingState,
  ) {
    var didConfigureBlend = false
    for (batch in batches) {
      val isLightRole = isAdditiveLightRole(batch.role)
      if (!isLightRole && batch.blendMode != EvoBlendMode.ADDITIVE) continue
      val (activeIntensity, tintRgb) = additiveParamsForBatch(batch.role, lighting)
      if (activeIntensity <= 0.001f) continue

      if (!didConfigureBlend) {
        GLES20.glEnable(GLES20.GL_BLEND)
        GLES20.glBlendFunc(GLES20.GL_SRC_ALPHA, GLES20.GL_ONE)
        GLES20.glDepthMask(false)
        GLES20.glUniform1i(isEmissiveHandle, 1)
        didConfigureBlend = true
      }

      val activeMatrix = computePlayerPartMatrix(batch, art, pivots, baseMatrix)
      Matrix.multiplyMM(tempMatrix, 0, viewMatrix, 0, activeMatrix, 0)
      Matrix.multiplyMM(mvpMatrix, 0, projMatrix, 0, tempMatrix, 0)
      GLES20.glUniformMatrix4fv(mvpHandle, 1, false, mvpMatrix, 0)
      GLES20.glUniformMatrix4fv(modelMatrixHandle, 1, false, activeMatrix, 0)

      val texId =
        batch.textureKey?.let { playerSubMeshGlTextures[it] }
          ?: if (batch.solidColorRgb == null && hasPlayerActiveTexture && playerGlTextureId != 0) playerGlTextureId else 0
      if (texId != 0) {
        GLES20.glActiveTexture(GLES20.GL_TEXTURE0)
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, texId)
        GLES20.glUniform1i(texSamplerHandle, 0)
        GLES20.glUniform1i(useTextureHandle, 1)
        GLES20.glUniform4f(colorTintHandle, tintRgb.first, tintRgb.second, tintRgb.third, activeIntensity)
      } else {
        GLES20.glUniform1i(useTextureHandle, 0)
        if (batch.role == PlayerPartRole.LIGHT_BL || batch.role == PlayerPartRole.LIGHT_BR) {
          GLES20.glUniform4f(flatColorHandle, 1.0f, 0.14f, 0.08f, 1.0f)
        } else if (isLightRole) {
          GLES20.glUniform4f(flatColorHandle, tintRgb.first, tintRgb.second, tintRgb.third, 1.0f)
        } else {
          val rgb = batch.solidColorRgb
          if (rgb != null) {
            GLES20.glUniform4f(flatColorHandle, rgb.first, rgb.second, rgb.third, 1.0f)
          } else {
            GLES20.glUniform4f(flatColorHandle, 1.0f, 0.25f, 0.15f, 1.0f)
          }
        }
        GLES20.glUniform4f(colorTintHandle, 1f, 1f, 1f, activeIntensity)
      }
      GLES20.glDrawArrays(GLES20.GL_TRIANGLES, batch.startVertex, batch.vertexCount)
    }

    if (didConfigureBlend) {
      GLES20.glDepthMask(true)
      GLES20.glBlendFunc(GLES20.GL_SRC_ALPHA, GLES20.GL_ONE_MINUS_SRC_ALPHA)
      GLES20.glUniform1i(isEmissiveHandle, 0)
      GLES20.glUniform4f(colorTintHandle, 1f, 1f, 1f, 1f)
    }
  }

  private fun drawPlayerVehicleShadow(
    pvBuf: FloatBuffer,
    batches: List<PlayerDrawBatch>,
    art: TruckArticulationState,
    pivots: PlayerRigPivots,
    baseMatrix: FloatArray,
    terrainData: com.example.model.TrackTerrainData,
    track: EvoTrackData,
    curCenterX: Float,
    curCenterZ: Float,
    surfaceMode: TerrainSurfaceMode,
    tod: TimeOfDay,
    weatherNow: WeatherType,
  ) {
    val heightAboveFt = playerWorldYOffset / EndlessTerrainBuilder.HEIGHT_WORLD_SCALE
    val shadowAlpha = PlayerShadowMath.computeShadowAlpha(tod, weatherNow, heightAboveFt)
    if (shadowAlpha <= 0.01f) return

    val sitVer = track.sitVersion
    val dTile = 0.25f
    val hPx =
      TerrainSplineProcessor.sampleSubdividedHeightFt(
        terrain = terrainData,
        tileX = curCenterX + dTile,
        tileZ = curCenterZ,
        requestedMode = surfaceMode,
        sitVersion = sitVer,
        scratch25 = playerScratch25,
      )
    val hNx =
      TerrainSplineProcessor.sampleSubdividedHeightFt(
        terrain = terrainData,
        tileX = curCenterX - dTile,
        tileZ = curCenterZ,
        requestedMode = surfaceMode,
        sitVersion = sitVer,
        scratch25 = playerScratch25,
      )
    val hPz =
      TerrainSplineProcessor.sampleSubdividedHeightFt(
        terrain = terrainData,
        tileX = curCenterX,
        tileZ = curCenterZ + dTile,
        requestedMode = surfaceMode,
        sitVersion = sitVer,
        scratch25 = playerScratch25,
      )
    val hNz =
      TerrainSplineProcessor.sampleSubdividedHeightFt(
        terrain = terrainData,
        tileX = curCenterX,
        tileZ = curCenterZ - dTile,
        requestedMode = surfaceMode,
        sitVersion = sitVer,
        scratch25 = playerScratch25,
      )

    val refHeightFt = (terrainData.minHeightFt + terrainData.maxHeightFt) * 0.5f
    val isFrozenSnow =
      weatherNow == WeatherType.SNOW && track.hasActiveWaterPlane && track.waterHeightFt != null
    val waterWorldY =
      track.waterHeightFt?.let { (it - refHeightFt) * EndlessTerrainBuilder.HEIGHT_WORLD_SCALE }
    val onFrozenSheet = isFrozenSnow && waterWorldY != null && waterWorldY >= centerGroundWorldY

    val planeY: Float
    val nx: Float
    val ny: Float
    val nz: Float
    if (onFrozenSheet && waterWorldY != null) {
      planeY = waterWorldY + PlayerShadowMath.SHADOW_PLANE_BIAS_WORLD
      nx = 0f
      ny = 1f
      nz = 0f
    } else {
      val spanWorld = 2f * dTile * EndlessTerrainBuilder.TILE_WORLD_SIZE
      val dyDx = ((hPx - hNx) * EndlessTerrainBuilder.HEIGHT_WORLD_SCALE) / spanWorld
      val dyDz = ((hPz - hNz) * EndlessTerrainBuilder.HEIGHT_WORLD_SCALE) / spanWorld
      val n = PlayerShadowMath.computeTerrainNormal(dyDx, dyDz)
      planeY = centerGroundWorldY + PlayerShadowMath.SHADOW_PLANE_BIAS_WORLD
      nx = n.first
      ny = n.second
      nz = n.third
    }
    val planeD = -(ny * planeY)

    if (!PlayerShadowMath.buildPlanarShadowMatrix(playerShadowMatrix, nx, ny, nz, planeD)) {
      return
    }

    GLES20.glEnable(GLES20.GL_BLEND)
    GLES20.glBlendFunc(GLES20.GL_SRC_ALPHA, GLES20.GL_ONE_MINUS_SRC_ALPHA)
    GLES20.glDepthMask(false)
    GLES20.glEnable(GLES20.GL_POLYGON_OFFSET_FILL)
    GLES20.glPolygonOffset(-3.0f, -3.0f)

    GLES20.glUniform1i(useTextureHandle, 0)
    GLES20.glUniform1i(useVertexColorHandle, 0)
    GLES20.glUniform1i(useDetailTextureHandle, 0)
    GLES20.glUniform1f(skyboxFogMixHandle, 0f)
    GLES20.glUniform1i(isEmissiveHandle, 1)
    GLES20.glUniform4f(colorTintHandle, 1f, 1f, 1f, 1f)
    GLES20.glUniform4f(flatColorHandle, 0.01f, 0.02f, 0.05f, shadowAlpha)

    if (hasStencilBuffer) {
      GLES20.glEnable(GLES20.GL_STENCIL_TEST)
      GLES20.glStencilFunc(GLES20.GL_EQUAL, 0, 0xFF)
      GLES20.glStencilOp(GLES20.GL_KEEP, GLES20.GL_KEEP, GLES20.GL_INCR)

      bindInterleavedBuffer(pvBuf)
      for (batch in batches) {
        if (batch.blendMode == EvoBlendMode.ADDITIVE || isAdditiveLightRole(batch.role)) {
          continue
        }
        val activeMatrix = computePlayerPartMatrix(batch, art, pivots, baseMatrix)
        Matrix.multiplyMM(playerShadowWorldMatrix, 0, playerShadowMatrix, 0, activeMatrix, 0)
        Matrix.multiplyMM(tempMatrix, 0, viewMatrix, 0, playerShadowWorldMatrix, 0)
        Matrix.multiplyMM(mvpMatrix, 0, projMatrix, 0, tempMatrix, 0)
        GLES20.glUniformMatrix4fv(mvpHandle, 1, false, mvpMatrix, 0)
        GLES20.glUniformMatrix4fv(modelMatrixHandle, 1, false, playerShadowWorldMatrix, 0)
        GLES20.glDrawArrays(GLES20.GL_TRIANGLES, batch.startVertex, batch.vertexCount)
      }

      GLES20.glDisable(GLES20.GL_STENCIL_TEST)
    } else {
      // Single non-overlapping ground-contact shadow quad fallback for stencil-less GPUs
      val qBuf = shadowQuadBuffer
      if (qBuf != null) {
        val minX = minOf(pivots.flHub.first, pivots.rlHub.first) - 0.9f
        val maxX = maxOf(pivots.frHub.first, pivots.rrHub.first) + 0.9f
        val minZ = minOf(pivots.rlHub.third, pivots.rrHub.third) - 2.4f
        val maxZ = maxOf(pivots.flHub.third, pivots.frHub.third) + 2.4f
        val midY = maxOf(pivots.flHub.second, pivots.frHub.second, 0f) + 1.2f
        val localCorners =
          arrayOf(
            floatArrayOf(minX, midY, minZ, 1f),
            floatArrayOf(maxX, midY, minZ, 1f),
            floatArrayOf(maxX, midY, maxZ, 1f),
            floatArrayOf(minX, midY, maxZ, 1f),
          )
        val outWorld = FloatArray(4)
        val projected = Array(4) { i ->
          Matrix.multiplyMV(outWorld, 0, baseMatrix, 0, localCorners[i], 0)
          PlayerShadowMath.projectPointOntoPlane(
            px = outWorld[0],
            py = outWorld[1],
            pz = outWorld[2],
            nx = nx,
            ny = ny,
            nz = nz,
            planeD = planeD,
          )
        }
        if (projected.all { it != null }) {
          val p0 = projected[0]!!
          val p1 = projected[1]!!
          val p2 = projected[2]!!
          val p3 = projected[3]!!
          val tris = arrayOf(p0, p1, p2, p0, p2, p3)
          var idx = 0
          for (pt in tris) {
            shadowQuadData[idx++] = pt.first
            shadowQuadData[idx++] = pt.second
            shadowQuadData[idx++] = pt.third
            shadowQuadData[idx++] = nx
            shadowQuadData[idx++] = ny
            shadowQuadData[idx++] = nz
            shadowQuadData[idx++] = 0f
            shadowQuadData[idx++] = 0f
            shadowQuadData[idx++] = 1f
            shadowQuadData[idx++] = 1f
            shadowQuadData[idx++] = 1f
          }
          qBuf.clear()
          qBuf.put(shadowQuadData, 0, idx)
          qBuf.position(0)

          val idMat = FloatArray(16)
          Matrix.setIdentityM(idMat, 0)
          Matrix.multiplyMM(mvpMatrix, 0, projMatrix, 0, viewMatrix, 0)
          GLES20.glUniformMatrix4fv(mvpHandle, 1, false, mvpMatrix, 0)
          GLES20.glUniformMatrix4fv(modelMatrixHandle, 1, false, idMat, 0)
          bindInterleavedBuffer(qBuf)
          GLES20.glDrawArrays(GLES20.GL_TRIANGLES, 0, 6)
        }
      }
    }

    GLES20.glDisable(GLES20.GL_POLYGON_OFFSET_FILL)
    GLES20.glDepthMask(true)
    GLES20.glUniform1i(isEmissiveHandle, 0)
    GLES20.glUniform4f(colorTintHandle, 1f, 1f, 1f, 1f)
  }

  private fun computePlayerPartMatrix(
    batch: PlayerDrawBatch,
    art: TruckArticulationState,
    pivots: PlayerRigPivots,
    baseMatrix: FloatArray,
  ): FloatArray {
    if (batch.role == PlayerPartRole.BODY || isAdditiveLightRole(batch.role)) {
      return baseMatrix
    }

    Matrix.setIdentityM(partLocalMatrix, 0)
    when (batch.role) {
      PlayerPartRole.BODY,
      PlayerPartRole.LIGHT_BL,
      PlayerPartRole.LIGHT_BR,
      PlayerPartRole.LIGHT_HL,
      PlayerPartRole.LIGHT_HR,
      PlayerPartRole.LIGHT_FOG_B -> return baseMatrix
      PlayerPartRole.WHEEL_FL -> {
        val camber = if (art.frontSuspType == SuspensionType.INDEPENDENT) 0f else art.frontAxleRollDeg
        val steer = wheelSteerDegForRole(PlayerPartRole.WHEEL_FL, art.wheelSteerDeg)
        applyWheelTransform(pivots.flHub, art.wheelOffsetFlModel, steer, camber, art.wheelSpinDeg)
      }
      PlayerPartRole.WHEEL_FR -> {
        val camber = if (art.frontSuspType == SuspensionType.INDEPENDENT) 0f else art.frontAxleRollDeg
        val steer = wheelSteerDegForRole(PlayerPartRole.WHEEL_FR, art.wheelSteerDeg)
        applyWheelTransform(pivots.frHub, art.wheelOffsetFrModel, steer, camber, art.wheelSpinDeg)
      }
      PlayerPartRole.WHEEL_RL -> {
        val camber = if (art.rearSuspType == SuspensionType.INDEPENDENT) 0f else art.rearAxleRollDeg
        val steer = wheelSteerDegForRole(PlayerPartRole.WHEEL_RL, art.wheelSteerDeg)
        applyWheelTransform(pivots.rlHub, art.wheelOffsetRlModel, steer, camber, art.wheelSpinDeg)
      }
      PlayerPartRole.WHEEL_RR -> {
        val camber = if (art.rearSuspType == SuspensionType.INDEPENDENT) 0f else art.rearAxleRollDeg
        val steer = wheelSteerDegForRole(PlayerPartRole.WHEEL_RR, art.wheelSteerDeg)
        applyWheelTransform(pivots.rrHub, art.wheelOffsetRrModel, steer, camber, art.wheelSpinDeg)
      }
      PlayerPartRole.AXLE_FRONT -> {
        applyAxleTransform(pivots.frontAxleMid, art.frontAxleHeaveModel, art.frontAxleRollDeg)
      }
      PlayerPartRole.AXLE_REAR -> {
        applyAxleTransform(pivots.rearAxleMid, art.rearAxleHeaveModel, art.rearAxleRollDeg)
      }
      PlayerPartRole.SUSP_ARM_FL -> {
        applyArmTransform(pivots.flHub, pivots.frontAxleMid, sign = -1f, wheelOffset = art.wheelOffsetFlModel)
      }
      PlayerPartRole.SUSP_ARM_FR -> {
        applyArmTransform(pivots.frHub, pivots.frontAxleMid, sign = 1f, wheelOffset = art.wheelOffsetFrModel)
      }
      PlayerPartRole.SUSP_ARM_RL -> {
        applyArmTransform(pivots.rlHub, pivots.rearAxleMid, sign = -1f, wheelOffset = art.wheelOffsetRlModel)
      }
      PlayerPartRole.SUSP_ARM_RR -> {
        applyArmTransform(pivots.rrHub, pivots.rearAxleMid, sign = 1f, wheelOffset = art.wheelOffsetRrModel)
      }
      PlayerPartRole.SUSP_SPRING_FL -> applySpringScaleTransform(batch, art.wheelOffsetFlModel)
      PlayerPartRole.SUSP_SPRING_FR -> applySpringScaleTransform(batch, art.wheelOffsetFrModel)
      PlayerPartRole.SUSP_SPRING_RL -> applySpringScaleTransform(batch, art.wheelOffsetRlModel)
      PlayerPartRole.SUSP_SPRING_RR -> applySpringScaleTransform(batch, art.wheelOffsetRrModel)
      PlayerPartRole.SUSP_LEAF_FL -> Matrix.translateM(partLocalMatrix, 0, 0f, art.wheelOffsetFlModel * 0.72f, 0f)
      PlayerPartRole.SUSP_LEAF_FR -> Matrix.translateM(partLocalMatrix, 0, 0f, art.wheelOffsetFrModel * 0.72f, 0f)
      PlayerPartRole.SUSP_LEAF_RL -> Matrix.translateM(partLocalMatrix, 0, 0f, art.wheelOffsetRlModel * 0.72f, 0f)
      PlayerPartRole.SUSP_LEAF_RR -> Matrix.translateM(partLocalMatrix, 0, 0f, art.wheelOffsetRrModel * 0.72f, 0f)
      PlayerPartRole.WHIP_ANTENNA -> {
        val base = pivots.antennaBase
        if (base != null && (abs(art.antennaPitchDeg) > 0.05f || abs(art.antennaRollDeg) > 0.05f)) {
          val (bx, by, bz) = base
          Matrix.translateM(partLocalMatrix, 0, bx, by, bz)
          if (abs(art.antennaPitchDeg) > 0.05f) {
            Matrix.rotateM(partLocalMatrix, 0, art.antennaPitchDeg, 1f, 0f, 0f)
          }
          if (abs(art.antennaRollDeg) > 0.05f) {
            Matrix.rotateM(partLocalMatrix, 0, art.antennaRollDeg, 0f, 0f, 1f)
          }
          Matrix.translateM(partLocalMatrix, 0, -bx, -by, -bz)
        }
      }
      PlayerPartRole.DRIVER_HEAD -> {
        val piv = pivots.driverHeadPivot
        if (piv != null) {
          val (hx, hy, hz) = piv
          Matrix.translateM(partLocalMatrix, 0, hx, hy + art.driverHeadOffsetYModel, hz)
          if (abs(art.driverHeadYawDeg) > 0.05f) {
            Matrix.rotateM(partLocalMatrix, 0, art.driverHeadYawDeg, 0f, 1f, 0f)
          }
          if (abs(art.driverHeadPitchDeg) > 0.05f) {
            Matrix.rotateM(partLocalMatrix, 0, art.driverHeadPitchDeg, 1f, 0f, 0f)
          }
          if (abs(art.driverHeadRollDeg) > 0.05f) {
            Matrix.rotateM(partLocalMatrix, 0, art.driverHeadRollDeg, 0f, 0f, 1f)
          }
          Matrix.translateM(partLocalMatrix, 0, -hx, -hy, -hz)
        }
      }
    }

    Matrix.multiplyMM(partWorldMatrix, 0, baseMatrix, 0, partLocalMatrix, 0)
    return partWorldMatrix
  }

  private fun drawSkidMarks(
    tracker: SkidMarkTracker,
    terrainData: com.example.model.TrackTerrainData,
    curCenterX: Float,
    curCenterZ: Float,
  ) {
    val quads = tracker.snapshotQuads()
    if (quads.isEmpty()) return
    val vertCount = quads.size * 6
    val requiredFloats = vertCount * FLOATS_PER_VERTEX
    if (requiredFloats > skidQuadCapFloats) {
      skidQuadCapFloats = requiredFloats.coerceAtLeast(256 * 6 * FLOATS_PER_VERTEX)
      skidQuadData = FloatArray(skidQuadCapFloats)
      skidQuadBuffer = allocateFloatBuffer(skidQuadData)
    }
    val buf = skidQuadBuffer ?: return

    val refHeightFt = (terrainData.minHeightFt + terrainData.maxHeightFt) * 0.5f
    val tileSize = terrainData.tileSizeFt
    val grid = terrainData.gridSize
    val spanFt = grid * tileSize
    val halfSpanFt = spanFt * 0.5f
    val centerXFt = curCenterX * tileSize
    val centerZFt = curCenterZ * tileSize
    val xzScale = EndlessTerrainBuilder.TILE_WORLD_SIZE / tileSize
    val yScale = EndlessTerrainBuilder.HEIGHT_WORLD_SCALE

    fun toLocalX(xFt: Float): Float {
      var d = (xFt - centerXFt) % spanFt
      if (d > halfSpanFt) d -= spanFt
      if (d < -halfSpanFt) d += spanFt
      return d * xzScale
    }
    fun toLocalZ(zFt: Float): Float {
      var d = (zFt - centerZFt) % spanFt
      if (d > halfSpanFt) d -= spanFt
      if (d < -halfSpanFt) d += spanFt
      return d * xzScale
    }
    fun toLocalY(yFt: Float): Float = (yFt - refHeightFt) * yScale + 0.004f

    var idx = 0
    for ((q, alpha) in quads) {
      val shade = if (q.isDarkSkid) 0.08f else 0.24f
      val r = if (q.isDarkSkid) shade else 0.28f * alpha
      val g = if (q.isDarkSkid) shade else 0.22f * alpha
      val b = if (q.isDarkSkid) shade else 0.16f * alpha

      val x1 = toLocalX(q.p1x); val y1 = toLocalY(q.p1y); val z1 = toLocalZ(q.p1z)
      val x2 = toLocalX(q.p2x); val y2 = toLocalY(q.p2y); val z2 = toLocalZ(q.p2z)
      val x3 = toLocalX(q.p3x); val y3 = toLocalY(q.p3y); val z3 = toLocalZ(q.p3z)
      val x4 = toLocalX(q.p4x); val y4 = toLocalY(q.p4y); val z4 = toLocalZ(q.p4z)

      // Skip quads that wrapped far away from the camera window
      if (abs(x1) > 12f || abs(z1) > 12f) continue

      val pts =
        floatArrayOf(
          x1, y1, z1,
          x2, y2, z2,
          x4, y4, z4,
          x1, y1, z1,
          x4, y4, z4,
          x3, y3, z3,
        )
      for (v in 0 until 6) {
        skidQuadData[idx++] = pts[v * 3]
        skidQuadData[idx++] = pts[v * 3 + 1]
        skidQuadData[idx++] = pts[v * 3 + 2]
        skidQuadData[idx++] = 0f
        skidQuadData[idx++] = 1f
        skidQuadData[idx++] = 0f
        skidQuadData[idx++] = 0f
        skidQuadData[idx++] = 0f
        skidQuadData[idx++] = r
        skidQuadData[idx++] = g
        skidQuadData[idx++] = b
      }
    }

    val emittedVerts = idx / FLOATS_PER_VERTEX
    if (emittedVerts <= 0) return
    buf.clear()
    buf.put(skidQuadData, 0, idx)
    buf.position(0)

    val idMat = FloatArray(16)
    Matrix.setIdentityM(idMat, 0)
    Matrix.multiplyMM(mvpMatrix, 0, projMatrix, 0, viewMatrix, 0)
    GLES20.glUniformMatrix4fv(mvpHandle, 1, false, mvpMatrix, 0)
    GLES20.glUniformMatrix4fv(modelMatrixHandle, 1, false, idMat, 0)
    GLES20.glEnable(GLES20.GL_BLEND)
    GLES20.glBlendFunc(GLES20.GL_SRC_ALPHA, GLES20.GL_ONE_MINUS_SRC_ALPHA)
    GLES20.glDepthMask(false)
    GLES20.glUniform1i(useTextureHandle, 0)
    GLES20.glUniform1i(useVertexColorHandle, 1)
    GLES20.glUniform4f(flatColorHandle, 1.0f, 1.0f, 1.0f, 0.48f)
    bindInterleavedBuffer(buf)
    GLES20.glDrawArrays(GLES20.GL_TRIANGLES, 0, emittedVerts)
    GLES20.glDepthMask(true)

    Matrix.multiplyMM(tempMatrix, 0, viewMatrix, 0, modelMatrix, 0)
    Matrix.multiplyMM(mvpMatrix, 0, projMatrix, 0, tempMatrix, 0)
    GLES20.glUniformMatrix4fv(mvpHandle, 1, false, mvpMatrix, 0)
    GLES20.glUniformMatrix4fv(modelMatrixHandle, 1, false, modelMatrix, 0)
  }

  private fun applyWheelTransform(
    hub: Triple<Float, Float, Float>,
    yOffset: Float,
    steerDeg: Float,
    camberDeg: Float,
    spinDeg: Float,
  ) {
    val (px, py, pz) = hub
    Matrix.translateM(partLocalMatrix, 0, px, py + yOffset, pz)
    if (abs(camberDeg) > 0.01f) {
      Matrix.rotateM(partLocalMatrix, 0, camberDeg, 0f, 0f, 1f)
    }
    if (abs(steerDeg) > 0.01f) {
      Matrix.rotateM(partLocalMatrix, 0, steerDeg, 0f, 1f, 0f)
    }
    if (abs(spinDeg) > 0.01f) {
      Matrix.rotateM(partLocalMatrix, 0, spinDeg, 1f, 0f, 0f)
    }
    Matrix.translateM(partLocalMatrix, 0, -px, -py, -pz)
  }

  private fun applyAxleTransform(
    mid: Triple<Float, Float, Float>,
    heave: Float,
    rollDeg: Float,
  ) {
    val (ax, ay, az) = mid
    Matrix.translateM(partLocalMatrix, 0, ax, ay + heave, az)
    if (abs(rollDeg) > 0.01f) {
      Matrix.rotateM(partLocalMatrix, 0, rollDeg, 0f, 0f, 1f)
    }
    Matrix.translateM(partLocalMatrix, 0, -ax, -ay, -az)
  }

  private fun applyArmTransform(
    hub: Triple<Float, Float, Float>,
    axleMid: Triple<Float, Float, Float>,
    sign: Float,
    wheelOffset: Float,
  ) {
    val innerX = axleMid.first + sign * 0.55f
    val innerY = axleMid.second + 0.35f
    val innerZ = hub.third
    val armSpan = abs(hub.first - innerX).coerceAtLeast(0.8f)
    val pivotDeg = sign * Math.toDegrees(atan2(wheelOffset.toDouble(), armSpan.toDouble())).toFloat()
    Matrix.translateM(partLocalMatrix, 0, innerX, innerY, innerZ)
    if (abs(pivotDeg) > 0.01f) {
      Matrix.rotateM(partLocalMatrix, 0, pivotDeg, 0f, 0f, 1f)
    }
    Matrix.translateM(partLocalMatrix, 0, -innerX, -innerY, -innerZ)
  }

  private fun applySpringScaleTransform(
    batch: PlayerDrawBatch,
    wheelOffset: Float,
  ) {
    val topY = batch.boundMaxY
    val height = (batch.boundMaxY - batch.boundMinY).coerceAtLeast(0.45f)
    val scaleY = ((height - wheelOffset) / height).coerceIn(0.32f, 1.85f)
    Matrix.translateM(partLocalMatrix, 0, 0f, topY, 0f)
    Matrix.scaleM(partLocalMatrix, 0, 1f, scaleY, 1f)
    Matrix.translateM(partLocalMatrix, 0, 0f, -topY, 0f)
  }

  private fun bindInterleavedBuffer(buf: FloatBuffer) {
    val stride = FLOATS_PER_VERTEX * 4
    buf.position(0)
    GLES20.glEnableVertexAttribArray(posHandle)
    GLES20.glVertexAttribPointer(posHandle, 3, GLES20.GL_FLOAT, false, stride, buf)

    buf.position(3)
    GLES20.glEnableVertexAttribArray(normHandle)
    GLES20.glVertexAttribPointer(normHandle, 3, GLES20.GL_FLOAT, false, stride, buf)

    buf.position(6)
    GLES20.glEnableVertexAttribArray(uvHandle)
    GLES20.glVertexAttribPointer(uvHandle, 2, GLES20.GL_FLOAT, false, stride, buf)

    buf.position(8)
    GLES20.glEnableVertexAttribArray(colorHandle)
    GLES20.glVertexAttribPointer(colorHandle, 3, GLES20.GL_FLOAT, false, stride, buf)
  }

  private fun drawLineBuffer(buf: FloatBuffer, count: Int, r: Float, g: Float, b: Float, a: Float) {
    buf.position(0)
    GLES20.glEnableVertexAttribArray(posHandle)
    GLES20.glVertexAttribPointer(posHandle, 3, GLES20.GL_FLOAT, false, 3 * 4, buf)
    GLES20.glDisableVertexAttribArray(normHandle)
    GLES20.glDisableVertexAttribArray(uvHandle)
    GLES20.glDisableVertexAttribArray(colorHandle)
    GLES20.glVertexAttrib3f(normHandle, 0f, 1f, 0f)
    GLES20.glUniform1i(useTextureHandle, 0)
    GLES20.glUniform1i(useVertexColorHandle, 0)
    GLES20.glUniform1i(isEmissiveHandle, 1)
    GLES20.glUniform4f(colorTintHandle, 1f, 1f, 1f, 1f)
    GLES20.glUniform4f(flatColorHandle, r, g, b, a)
    GLES20.glDrawArrays(GLES20.GL_LINES, 0, count)
    GLES20.glUniform1i(isEmissiveHandle, 0)
  }

  private fun drawLineBufferBatches(
    buf: FloatBuffer,
    batches: List<DrawBatch>,
    hiddenParts: Set<Int>,
    r: Float,
    g: Float,
    b: Float,
    a: Float,
  ) {
    buf.position(0)
    GLES20.glEnableVertexAttribArray(posHandle)
    GLES20.glVertexAttribPointer(posHandle, 3, GLES20.GL_FLOAT, false, 3 * 4, buf)
    GLES20.glDisableVertexAttribArray(normHandle)
    GLES20.glDisableVertexAttribArray(uvHandle)
    GLES20.glDisableVertexAttribArray(colorHandle)
    GLES20.glVertexAttrib3f(normHandle, 0f, 1f, 0f)
    GLES20.glUniform1i(useTextureHandle, 0)
    GLES20.glUniform1i(useVertexColorHandle, 0)
    GLES20.glUniform1i(isEmissiveHandle, 1)
    GLES20.glUniform4f(colorTintHandle, 1f, 1f, 1f, 1f)
    GLES20.glUniform4f(flatColorHandle, r, g, b, a)
    for (batch in batches) {
      if (batch.subMeshIndex !in hiddenParts && batch.wireVertexCount > 0) {
        val batchMat = computePreviewBatchMatrix(batch, previewSteerDeg, modelMatrix)
        Matrix.multiplyMM(tempMatrix, 0, viewMatrix, 0, batchMat, 0)
        Matrix.multiplyMM(mvpMatrix, 0, projMatrix, 0, tempMatrix, 0)
        GLES20.glUniformMatrix4fv(mvpHandle, 1, false, mvpMatrix, 0)
        GLES20.glUniformMatrix4fv(modelMatrixHandle, 1, false, batchMat, 0)
        GLES20.glDrawArrays(GLES20.GL_LINES, batch.wireStartVertex, batch.wireVertexCount)
      }
    }
    Matrix.multiplyMM(tempMatrix, 0, viewMatrix, 0, modelMatrix, 0)
    Matrix.multiplyMM(mvpMatrix, 0, projMatrix, 0, tempMatrix, 0)
    GLES20.glUniformMatrix4fv(mvpHandle, 1, false, mvpMatrix, 0)
    GLES20.glUniformMatrix4fv(modelMatrixHandle, 1, false, modelMatrix, 0)
    GLES20.glUniform1i(isEmissiveHandle, 0)
  }

  private fun buildModelGeometry(model: EvoModel3D) {
    val totalFaces = model.totalFaces
    if (totalFaces <= 0) {
      meshVertexBuffer = null
      meshVertexCount = 0
      drawBatches = emptyList()
      wireVertexBuffer = null
      wireVertexCount = 0
      markerVertexBuffer = null
      markerVertexCount = 0
      return
    }

    val cx = (model.minBounds.x + model.maxBounds.x) * 0.5f
    val cy = (model.minBounds.y + model.maxBounds.y) * 0.5f
    val cz = (model.minBounds.z + model.maxBounds.z) * 0.5f
    val span =
      max(
        max(model.maxBounds.x - model.minBounds.x, model.maxBounds.y - model.minBounds.y),
        model.maxBounds.z - model.minBounds.z,
      ).coerceAtLeast(0.001f)
    val scale = 2.4f / span

    val triFloats = FloatArray(totalFaces * 3 * FLOATS_PER_VERTEX)
    val wireFloats = FloatArray(totalFaces * 6 * 3)
    val batches = mutableListOf<DrawBatch>()
    var tIdx = 0
    var wIdx = 0
    var vertCursor = 0
    var wireCursor = 0

    var frontMidZ = 1f
    var hasFrontMidZ = false
    var rearMidZ = -1f
    var hasRearMidZ = false
    var lightSumX = 0f
    var lightSumY = 0f
    var lightSumZ = 0f
    var lightCount = 0
    var headSumX = 0f
    var headSumY = 0f
    var headSumZ = 0f
    var headCount = 0

    model.subMeshes.forEachIndexed { meshIndex, mesh ->
      val role = classifyTruckPartRole(mesh.name)
      val effectiveBlend =
        if (isAdditiveLightPartName(mesh.name) || isAdditiveLightRole(role)) {
          EvoBlendMode.ADDITIVE
        } else {
          mesh.blendMode
        }
      val batchStart = vertCursor
      val wireStart = wireCursor
      var pMinX = Float.POSITIVE_INFINITY
      var pMinY = Float.POSITIVE_INFINITY
      var pMinZ = Float.POSITIVE_INFINITY
      var pMaxX = Float.NEGATIVE_INFINITY
      var pMaxY = Float.NEGATIVE_INFINITY
      var pMaxZ = Float.NEGATIVE_INFINITY

      for (face in mesh.faces) {
        val v0 = mesh.vertices[face.i0]
        val v1 = mesh.vertices[face.i1]
        val v2 = mesh.vertices[face.i2]
        val verts = arrayOf(v0, v1, v2)

        for (v in verts) {
          val sx = (v.x - cx) * scale
          val sy = (v.y - cy) * scale
          val sz = (v.z - cz) * scale
          if (sx < pMinX) pMinX = sx
          if (sy < pMinY) pMinY = sy
          if (sz < pMinZ) pMinZ = sz
          if (sx > pMaxX) pMaxX = sx
          if (sy > pMaxY) pMaxY = sy
          if (sz > pMaxZ) pMaxZ = sz
          triFloats[tIdx++] = sx
          triFloats[tIdx++] = sy
          triFloats[tIdx++] = sz
          triFloats[tIdx++] = v.nx
          triFloats[tIdx++] = v.ny
          triFloats[tIdx++] = v.nz
          triFloats[tIdx++] = v.u
          triFloats[tIdx++] = v.v
          triFloats[tIdx++] = 0.92f
          triFloats[tIdx++] = 0.62f
          triFloats[tIdx++] = 0.16f
          vertCursor++
        }

        // 3 edges for wireframe
        val edges = arrayOf(v0 to v1, v1 to v2, v2 to v0)
        for ((a, b) in edges) {
          wireFloats[wIdx++] = (a.x - cx) * scale
          wireFloats[wIdx++] = (a.y - cy) * scale
          wireFloats[wIdx++] = (a.z - cz) * scale
          wireFloats[wIdx++] = (b.x - cx) * scale
          wireFloats[wIdx++] = (b.y - cy) * scale
          wireFloats[wIdx++] = (b.z - cz) * scale
          wireCursor += 2
        }
      }
      val batchCount = vertCursor - batchStart
      val batchWireCount = wireCursor - wireStart
      if (batchCount > 0 && pMinX.isFinite()) {
        val pc = Triple((pMinX + pMaxX) * 0.5f, (pMinY + pMaxY) * 0.5f, (pMinZ + pMaxZ) * 0.5f)
        if (role == PlayerPartRole.WHEEL_FL || role == PlayerPartRole.WHEEL_FR || role == PlayerPartRole.AXLE_FRONT) {
          frontMidZ = if (hasFrontMidZ) (frontMidZ + pc.third) * 0.5f else pc.third
          hasFrontMidZ = true
        } else if (role == PlayerPartRole.WHEEL_RL || role == PlayerPartRole.WHEEL_RR || role == PlayerPartRole.AXLE_REAR) {
          rearMidZ = if (hasRearMidZ) (rearMidZ + pc.third) * 0.5f else pc.third
          hasRearMidZ = true
        } else if (role == PlayerPartRole.LIGHT_BL || role == PlayerPartRole.LIGHT_BR) {
          lightSumX += pc.first
          lightSumY += pc.second
          lightSumZ += pc.third
          lightCount++
        } else if (role == PlayerPartRole.LIGHT_HL || role == PlayerPartRole.LIGHT_HR) {
          headSumX += pc.first
          headSumY += pc.second
          headSumZ += pc.third
          headCount++
        }
        batches +=
          DrawBatch(
            subMeshIndex = meshIndex,
            role = role,
            blendMode = effectiveBlend,
            textureKey = mesh.textureName?.lowercase(),
            startVertex = batchStart,
            vertexCount = batchCount,
            wireStartVertex = wireStart,
            wireVertexCount = batchWireCount,
            solidColorRgb = mesh.solidColorRgb,
            pivotCenter = pc,
          )
      }
    }

    val rearSign = if (!hasFrontMidZ || !hasRearMidZ || rearMidZ <= frontMidZ) -1f else 1f
    val frontSign = -rearSign
    val rearZExtent = ((if (rearSign < 0f) model.minBounds.z else model.maxBounds.z) - cz) * scale
    val frontZExtent = ((if (frontSign > 0f) model.maxBounds.z else model.minBounds.z) - cz) * scale
    previewRearLightPos =
      if (lightCount > 0) {
        Triple(lightSumX / lightCount, lightSumY / lightCount, lightSumZ / lightCount + rearSign * 0.04f)
      } else {
        Triple(0f, 0f, rearZExtent + rearSign * 0.05f)
      }
    previewRearLightDir = Triple(0f, -0.22f, rearSign)
    previewFrontLightPos =
      if (headCount > 0) {
        Triple(headSumX / headCount, headSumY / headCount, headSumZ / headCount + frontSign * 0.04f)
      } else {
        Triple(0f, 0f, frontZExtent + frontSign * 0.05f)
      }
    previewFrontLightDir = Triple(0f, -0.16f, frontSign)

    meshVertexBuffer = allocateFloatBuffer(triFloats)
    meshVertexCount = totalFaces * 3
    drawBatches = batches
    wireVertexBuffer = allocateFloatBuffer(wireFloats)
    wireVertexCount = totalFaces * 6
    markerVertexBuffer = null
    markerVertexCount = 0
  }

  private fun clearTrackOverlayBuffers() {
    distantMeshVertexBuffer = null
    distantMeshVertexCount = 0
    distantWireVertexBuffer = null
    distantWireVertexCount = 0
    propMarkerVertexBuffer = null
    propMarkerVertexCount = 0
    propMeshVertexBuffer = null
    propDrawBatches = emptyList()
    collisionBoxTriBuffer = null
    collisionBoxTriVertexCount = 0
    collisionBoxWireBuffer = null
    collisionBoxWireVertexCount = 0
  }

  private fun wrappedFracDelta(center: Float, anchor: Float, gridSize: Int): Float {
    var d = center - anchor
    val half = gridSize * 0.5f
    while (d > half) d -= gridSize
    while (d < -half) d += gridSize
    return d
  }

  private fun scheduleAsyncTerrainBuild(req: TerrainBuildRequest) {
    pendingAsyncBuildRequest = req
    if (buildInFlight.compareAndSet(false, true)) {
      bgBuildExecutor.execute {
        try {
          while (true) {
            val nextReq = pendingAsyncBuildRequest ?: break
            pendingAsyncBuildRequest = null
            val result = executeTerrainBuild(nextReq)
            if (result != null && result.seq >= latestRequestSeq.get()) {
              readyEndlessScene = result
            } else if (result != null && pendingAsyncBuildRequest == null) {
              readyEndlessScene = result
            }
          }
        } finally {
          buildInFlight.set(false)
          val trailing = pendingAsyncBuildRequest
          if (trailing != null) {
            scheduleAsyncTerrainBuild(trailing)
          }
        }
      }
    }
  }

  private fun executeTerrainBuild(req: TerrainBuildRequest): BuiltEndlessScene? {
    val terrain = req.track.terrainData ?: return null
    val refHeightFt = (terrain.minHeightFt + terrain.maxHeightFt) * 0.5f
    val anchorXFloat = req.anchorTileX.toFloat()
    val anchorZFloat = req.anchorTileZ.toFloat()

    val built =
      EndlessTerrainBuilder.buildWindow(
        track = req.track,
        centerX = anchorXFloat,
        centerZ = anchorZFloat,
        renderRadius = req.radius,
        distantDistance = req.distantRadius,
        cameraCull = req.cameraCull,
        applyShadows = req.applyShadows,
        includeProps = false,
        includeWaypoints = req.showWaypoints,
        surfaceMode = req.surfaceMode,
        subdivision = req.subdivision,
        disableDistantMesh = req.disableDistantMesh,
      ) ?: return null

    val propGeom =
      if (req.showProps) {
        TrackOverlayBuilders.buildTrackPropBatches(
          track = req.track,
          propAssets = req.propAssets,
          centerX = anchorXFloat,
          centerZ = anchorZFloat,
          renderRadius = req.radius,
          refHeightFt = refHeightFt,
          includeMissingMarkers = true,
        )
      } else {
        null
      }

    val boxGeom =
      if (req.showCollisionBoxes) {
        TrackOverlayBuilders.buildCollisionBoxGeometry(
          track = req.track,
          centerX = anchorXFloat,
          centerZ = anchorZFloat,
          renderRadius = req.radius,
          refHeightFt = refHeightFt,
        )
      } else {
        null
      }

    return BuiltEndlessScene(
      seq = req.seq,
      track = req.track,
      terrainMesh = built,
      propGeom = propGeom,
      boxGeom = boxGeom,
      anchorTileX = req.anchorTileX,
      anchorTileZ = req.anchorTileZ,
    )
  }

  private fun applyBuiltEndlessScene(scene: BuiltEndlessScene?) {
    if (scene == null) return
    val built = scene.terrainMesh
    builtAnchorTileX = scene.anchorTileX
    builtAnchorTileZ = scene.anchorTileZ
    builtDetailUvOffsetX = built.detailUvOffsetX
    builtDetailUvOffsetZ = built.detailUvOffsetZ

    meshVertexBuffer = if (built.triVertexCount > 0) allocateFloatBuffer(built.triFloats) else null
    meshVertexCount = built.triVertexCount
    wireVertexBuffer = if (built.wireVertexCount > 0) allocateFloatBuffer(built.wireFloats) else null
    wireVertexCount = built.wireVertexCount
    distantMeshVertexBuffer =
      if (built.distantTriVertexCount > 0) allocateFloatBuffer(built.distantTriFloats) else null
    distantMeshVertexCount = built.distantTriVertexCount
    distantWireVertexBuffer =
      if (built.distantWireVertexCount > 0) allocateFloatBuffer(built.distantWireFloats) else null
    distantWireVertexCount = built.distantWireVertexCount
    markerVertexBuffer =
      if (built.markerVertexCount > 0) allocateFloatBuffer(built.markerFloats) else null
    markerVertexCount = built.markerVertexCount

    val stats = built.cullStats
    if (stats != lastReportedCullStats) {
      lastReportedCullStats = stats
      val cb = cullStatsCallback
      if (cb != null) {
        mainHandler.post { cb(stats) }
      }
    }

    val propGeom = scene.propGeom
    if (propGeom != null) {
      propMeshVertexBuffer =
        if (propGeom.triVertexCount > 0) allocateFloatBuffer(propGeom.triFloats) else null
      propDrawBatches = propGeom.batches
      propMarkerVertexBuffer =
        if (propGeom.missingMarkerVertexCount > 0) allocateFloatBuffer(propGeom.missingMarkerFloats) else null
      propMarkerVertexCount = propGeom.missingMarkerVertexCount
    } else {
      propMeshVertexBuffer = null
      propDrawBatches = emptyList()
      propMarkerVertexBuffer = null
      propMarkerVertexCount = 0
    }

    val boxGeom = scene.boxGeom
    if (boxGeom != null) {
      collisionBoxTriBuffer =
        if (boxGeom.triVertexCount > 0) allocateFloatBuffer(boxGeom.triFloats) else null
      collisionBoxTriVertexCount = boxGeom.triVertexCount
      collisionBoxWireBuffer =
        if (boxGeom.wireVertexCount > 0) allocateFloatBuffer(boxGeom.wireFloats) else null
      collisionBoxWireVertexCount = boxGeom.wireVertexCount
    } else {
      collisionBoxTriBuffer = null
      collisionBoxTriVertexCount = 0
      collisionBoxWireBuffer = null
      collisionBoxWireVertexCount = 0
    }
  }

  private fun buildPlayerVehicleGeometry(model: EvoModel3D) {
    val totalFaces = model.totalFaces
    if (totalFaces <= 0) {
      playerMeshVertexBuffer = null
      playerMeshVertexCount = 0
      playerDrawBatches = emptyList()
      playerRigPivots = PlayerRigPivots()
      return
    }
    val cx = (model.minBounds.x + model.maxBounds.x) * 0.5f
    val baseY = model.minBounds.y
    val cz = (model.minBounds.z + model.maxBounds.z) * 0.5f

    val triFloats = FloatArray(totalFaces * 3 * FLOATS_PER_VERTEX)
    val batches = mutableListOf<PlayerDrawBatch>()
    var tIdx = 0
    var vertCursor = 0

    class BoundsAccum {
      var minX = Float.POSITIVE_INFINITY
      var minY = Float.POSITIVE_INFINITY
      var minZ = Float.POSITIVE_INFINITY
      var maxX = Float.NEGATIVE_INFINITY
      var maxY = Float.NEGATIVE_INFINITY
      var maxZ = Float.NEGATIVE_INFINITY
      fun add(x: Float, y: Float, z: Float) {
        if (x < minX) minX = x
        if (y < minY) minY = y
        if (z < minZ) minZ = z
        if (x > maxX) maxX = x
        if (y > maxY) maxY = y
        if (z > maxZ) maxZ = z
      }
      fun centerOrNull(): Triple<Float, Float, Float>? =
        if (minX.isFinite()) Triple((minX + maxX) * 0.5f, (minY + maxY) * 0.5f, (minZ + maxZ) * 0.5f) else null
    }

    val roleBounds = HashMap<PlayerPartRole, BoundsAccum>()
    fun writeTriangleVertices(
      verts: List<com.example.model.EvoVertex>,
      face: com.example.model.EvoFace,
      role: PlayerPartRole,
      partBounds: BoundsAccum?,
    ) {
      val roleAccum = roleBounds.getOrPut(role) { BoundsAccum() }
      val v0 = verts[face.i0]
      val v1 = verts[face.i1]
      val v2 = verts[face.i2]
      for (v in arrayOf(v0, v1, v2)) {
        val px = v.x - cx
        val py = v.y - baseY
        val pz = v.z - cz
        roleAccum.add(px, py, pz)
        partBounds?.add(px, py, pz)
        triFloats[tIdx++] = px
        triFloats[tIdx++] = py
        triFloats[tIdx++] = pz
        triFloats[tIdx++] = v.nx
        triFloats[tIdx++] = v.ny
        triFloats[tIdx++] = v.nz
        triFloats[tIdx++] = v.u
        triFloats[tIdx++] = v.v
        triFloats[tIdx++] = 0.92f
        triFloats[tIdx++] = 0.62f
        triFloats[tIdx++] = 0.16f
        vertCursor++
      }
    }

    for (mesh in model.subMeshes) {
      if (mesh.faces.isEmpty()) continue
      val lower = mesh.name.lowercase()
      val texKey = mesh.textureName?.lowercase()

      // 1. Submeshes that need triangle-level split (independent arms/cradle & left/right springs/shocks)
      if (lower == "susp_front_independent" || lower == "susp_rear_independent") {
        val isFront = lower.startsWith("susp_front")
        val cradleFaces = if (mesh.faces.size > 12) 12 else mesh.faces.size
        val armFacesPerSide = (mesh.faces.size - cradleFaces) / 2

        if (cradleFaces > 0) {
          val start = vertCursor
          for (fi in 0 until cradleFaces) {
            writeTriangleVertices(mesh.vertices, mesh.faces[fi], PlayerPartRole.BODY, null)
          }
          batches += PlayerDrawBatch(PlayerPartRole.BODY, mesh.blendMode, texKey, start, vertCursor - start, mesh.solidColorRgb)
        }
        if (armFacesPerSide > 0) {
          val leftRole = if (isFront) PlayerPartRole.SUSP_ARM_FL else PlayerPartRole.SUSP_ARM_RL
          val rightRole = if (isFront) PlayerPartRole.SUSP_ARM_FR else PlayerPartRole.SUSP_ARM_RR
          val startL = vertCursor
          for (fi in cradleFaces until cradleFaces + armFacesPerSide) {
            writeTriangleVertices(mesh.vertices, mesh.faces[fi], leftRole, null)
          }
          batches += PlayerDrawBatch(leftRole, mesh.blendMode, texKey, startL, vertCursor - startL, mesh.solidColorRgb)

          val startR = vertCursor
          for (fi in cradleFaces + armFacesPerSide until mesh.faces.size) {
            writeTriangleVertices(mesh.vertices, mesh.faces[fi], rightRole, null)
          }
          batches += PlayerDrawBatch(rightRole, mesh.blendMode, texKey, startR, vertCursor - startR, mesh.solidColorRgb)
        }
        continue
      }

      if (lower == "susp_front_shock" ||
        lower == "susp_front_coil" ||
        lower == "susp_front_shock_only" ||
        lower == "susp_front_leaf" ||
        lower == "susp_front_leaf_shock" ||
        lower == "susp_rear_shock" ||
        lower == "susp_rear_coil" ||
        lower == "susp_rear_shock_only" ||
        lower == "susp_rear_leaf" ||
        lower == "susp_rear_leaf_shock"
      ) {
        val isFront = lower.startsWith("susp_front")
        val isLeaf = lower.endsWith("_leaf")
        val leftRole =
          when {
            isFront && isLeaf -> PlayerPartRole.SUSP_LEAF_FL
            isFront -> PlayerPartRole.SUSP_SPRING_FL
            isLeaf -> PlayerPartRole.SUSP_LEAF_RL
            else -> PlayerPartRole.SUSP_SPRING_RL
          }
        val rightRole =
          when {
            isFront && isLeaf -> PlayerPartRole.SUSP_LEAF_FR
            isFront -> PlayerPartRole.SUSP_SPRING_FR
            isLeaf -> PlayerPartRole.SUSP_LEAF_RR
            else -> PlayerPartRole.SUSP_SPRING_RR
          }
        val half = mesh.faces.size / 2
        if (half > 0) {
          val boundsL = BoundsAccum()
          val startL = vertCursor
          for (fi in 0 until half) {
            writeTriangleVertices(mesh.vertices, mesh.faces[fi], leftRole, boundsL)
          }
          batches +=
            PlayerDrawBatch(
              role = leftRole,
              blendMode = mesh.blendMode,
              textureKey = texKey,
              startVertex = startL,
              vertexCount = vertCursor - startL,
              solidColorRgb = mesh.solidColorRgb,
              boundMinY = boundsL.minY,
              boundMaxY = boundsL.maxY,
            )

          val boundsR = BoundsAccum()
          val startR = vertCursor
          for (fi in half until mesh.faces.size) {
            writeTriangleVertices(mesh.vertices, mesh.faces[fi], rightRole, boundsR)
          }
          batches +=
            PlayerDrawBatch(
              role = rightRole,
              blendMode = mesh.blendMode,
              textureKey = texKey,
              startVertex = startR,
              vertexCount = vertCursor - startR,
              solidColorRgb = mesh.solidColorRgb,
              boundMinY = boundsR.minY,
              boundMaxY = boundsR.maxY,
            )
        }
        continue
      }

      // 2. Single-role submeshes: wheels, live axles, vehicle lights, or chassis body
      val role = classifyTruckPartRole(mesh.name)
      val effectiveBlend =
        if (isAdditiveLightPartName(mesh.name) || isAdditiveLightRole(role)) {
          EvoBlendMode.ADDITIVE
        } else {
          mesh.blendMode
        }
      val batchStart = vertCursor
      for (face in mesh.faces) {
        writeTriangleVertices(mesh.vertices, face, role, null)
      }
      val batchCount = vertCursor - batchStart
      if (batchCount > 0) {
        batches +=
          PlayerDrawBatch(
            role = role,
            blendMode = effectiveBlend,
            textureKey = texKey,
            startVertex = batchStart,
            vertexCount = batchCount,
            solidColorRgb = mesh.solidColorRgb,
          )
      }
    }

    val flHub = roleBounds[PlayerPartRole.WHEEL_FL]?.centerOrNull() ?: Triple(-2.5f, 0f, 4.4f)
    val frHub = roleBounds[PlayerPartRole.WHEEL_FR]?.centerOrNull() ?: Triple(2.5f, 0f, 4.4f)
    val rlHub = roleBounds[PlayerPartRole.WHEEL_RL]?.centerOrNull() ?: Triple(-2.5f, 0f, -4.1f)
    val rrHub = roleBounds[PlayerPartRole.WHEEL_RR]?.centerOrNull() ?: Triple(2.5f, 0f, -4.1f)
    val frontMid =
      roleBounds[PlayerPartRole.AXLE_FRONT]?.centerOrNull()
        ?: Triple((flHub.first + frHub.first) * 0.5f, (flHub.second + frHub.second) * 0.5f, (flHub.third + frHub.third) * 0.5f)
    val rearMid =
      roleBounds[PlayerPartRole.AXLE_REAR]?.centerOrNull()
        ?: Triple((rlHub.first + rrHub.first) * 0.5f, (rlHub.second + rrHub.second) * 0.5f, (rlHub.third + rrHub.third) * 0.5f)

    val rearSign = if (rearMid.third <= frontMid.third) -1f else 1f
    val frontSign = -rearSign
    val lightLCenter = roleBounds[PlayerPartRole.LIGHT_BL]?.centerOrNull()
    val lightRCenter = roleBounds[PlayerPartRole.LIGHT_BR]?.centerOrNull()
    val rearLightPos =
      when {
        lightLCenter != null && lightRCenter != null ->
          Triple(
            (lightLCenter.first + lightRCenter.first) * 0.5f,
            (lightLCenter.second + lightRCenter.second) * 0.5f,
            (lightLCenter.third + lightRCenter.third) * 0.5f + rearSign * 0.25f,
          )
        lightLCenter != null -> Triple(0f, lightLCenter.second, lightLCenter.third + rearSign * 0.25f)
        lightRCenter != null -> Triple(0f, lightRCenter.second, lightRCenter.third + rearSign * 0.25f)
        else -> {
          val bodyBounds = roleBounds[PlayerPartRole.BODY]
          val bodyHeight = (bodyBounds?.let { it.maxY - it.minY } ?: (model.maxBounds.y - baseY)).coerceAtLeast(2.0f)
          val bodyRearZ =
            if (rearSign < 0f) {
              bodyBounds?.minZ?.takeIf { it.isFinite() } ?: (model.minBounds.z - cz)
            } else {
              bodyBounds?.maxZ?.takeIf { it.isFinite() } ?: (model.maxBounds.z - cz)
            }
          Triple(0f, bodyHeight * 0.45f, bodyRearZ + rearSign * 0.25f)
        }
      }
    val rearLightDir = Triple(0f, -0.22f, rearSign)

    val headLCenter = roleBounds[PlayerPartRole.LIGHT_HL]?.centerOrNull()
    val headRCenter = roleBounds[PlayerPartRole.LIGHT_HR]?.centerOrNull()
    val frontLightPos =
      when {
        headLCenter != null && headRCenter != null ->
          Triple(
            (headLCenter.first + headRCenter.first) * 0.5f,
            (headLCenter.second + headRCenter.second) * 0.5f,
            (headLCenter.third + headRCenter.third) * 0.5f + frontSign * 0.25f,
          )
        headLCenter != null -> Triple(0f, headLCenter.second, headLCenter.third + frontSign * 0.25f)
        headRCenter != null -> Triple(0f, headRCenter.second, headRCenter.third + frontSign * 0.25f)
        else -> {
          val bodyBounds = roleBounds[PlayerPartRole.BODY]
          val bodyHeight = (bodyBounds?.let { it.maxY - it.minY } ?: (model.maxBounds.y - baseY)).coerceAtLeast(2.0f)
          val bodyFrontZ =
            if (frontSign > 0f) {
              bodyBounds?.maxZ?.takeIf { it.isFinite() } ?: (model.maxBounds.z - cz)
            } else {
              bodyBounds?.minZ?.takeIf { it.isFinite() } ?: (model.minBounds.z - cz)
            }
          Triple(0f, bodyHeight * 0.45f, bodyFrontZ + frontSign * 0.25f)
        }
      }
    val frontLightDir = Triple(0f, -0.16f, frontSign)

    val antennaBase =
      roleBounds[PlayerPartRole.WHIP_ANTENNA]?.let { b ->
        if (b.minY.isFinite()) Triple((b.minX + b.maxX) * 0.5f, b.minY, (b.minZ + b.maxZ) * 0.5f) else null
      }
    val driverHeadPivot = roleBounds[PlayerPartRole.DRIVER_HEAD]?.centerOrNull()

    playerRigPivots =
      PlayerRigPivots(
        flHub = flHub,
        frHub = frHub,
        rlHub = rlHub,
        rrHub = rrHub,
        frontAxleMid = frontMid,
        rearAxleMid = rearMid,
        rearLightPos = rearLightPos,
        rearLightDir = rearLightDir,
        frontLightPos = frontLightPos,
        frontLightDir = frontLightDir,
        antennaBase = antennaBase,
        driverHeadPivot = driverHeadPivot,
      )
    playerMeshVertexBuffer = allocateFloatBuffer(triFloats)
    playerMeshVertexCount = vertCursor
    playerDrawBatches = batches
  }

  private fun uploadPlayerTextures(
    primary: DecodedTexture?,
    subMeshMap: Map<String, DecodedTexture>,
  ) {
    if (playerGlTextureId != 0) {
      GLES20.glDeleteTextures(1, intArrayOf(playerGlTextureId), 0)
      playerGlTextureId = 0
    }
    if (playerSubMeshGlTextures.isNotEmpty()) {
      val oldIds = playerSubMeshGlTextures.values.distinct().toIntArray()
      GLES20.glDeleteTextures(oldIds.size, oldIds, 0)
      playerSubMeshGlTextures.clear()
    }
    if (primary != null) {
      playerGlTextureId = uploadSingleBitmapTexture(primary)
      hasPlayerActiveTexture = playerGlTextureId != 0
    } else {
      hasPlayerActiveTexture = false
    }
    val uploadedByIdentity = HashMap<DecodedTexture, Int>()
    for ((key, tex) in subMeshMap) {
      val texId = uploadedByIdentity.getOrPut(tex) { uploadSingleBitmapTexture(tex) }
      if (texId != 0) {
        playerSubMeshGlTextures[key.lowercase()] = texId
        playerSubMeshGlTextures[tex.name.lowercase()] = texId
      }
    }
  }

  private fun buildTrackGeometry(track: EvoTrackData) {
    val heights = track.heights ?: return
    val grid = track.terrainGridSize
    if (grid < 2 || heights.size < grid * grid) return

    val cells = (grid - 1) * (grid - 1)
    val totalTris = cells * 2
    val triFloats = FloatArray(totalTris * 3 * FLOATS_PER_VERTEX)
    val wireFloats = FloatArray(totalTris * 6 * 3)
    var tIdx = 0
    var wIdx = 0

    val worldSpan = 3.6f
    val heightAmp = 0.95f

    fun posAt(gx: Int, gz: Int): Triple<Float, Float, Float> {
      val nx = (gx.toFloat() / (grid - 1)) - 0.5f
      val nz = (gz.toFloat() / (grid - 1)) - 0.5f
      val h = heights[gz * grid + gx]
      return Triple(nx * worldSpan, (h - 0.25f) * heightAmp, nz * worldSpan)
    }

    fun colorForHeight(h: Float): Triple<Float, Float, Float> {
      return when {
        h < 0.25f -> Triple(0.26f, 0.34f, 0.30f) // dry riverbed
        h < 0.55f -> Triple(0.68f, 0.43f, 0.22f) // canyon dirt
        h < 0.80f -> Triple(0.84f, 0.53f, 0.20f) // sandstone ridge
        else -> Triple(0.95f, 0.78f, 0.48f) // peak highlight
      }
    }

    for (gz in 0 until grid - 1) {
      for (gx in 0 until grid - 1) {
        val p00 = posAt(gx, gz)
        val p10 = posAt(gx + 1, gz)
        val p01 = posAt(gx, gz + 1)
        val p11 = posAt(gx + 1, gz + 1)

        val h00 = heights[gz * grid + gx]
        val h10 = heights[gz * grid + (gx + 1)]
        val h01 = heights[(gz + 1) * grid + gx]
        val h11 = heights[(gz + 1) * grid + (gx + 1)]

        val u0 = gx.toFloat() / (grid - 1)
        val u1 = (gx + 1).toFloat() / (grid - 1)
        val v0 = gz.toFloat() / (grid - 1)
        val v1 = (gz + 1).toFloat() / (grid - 1)

        // Triangle 1: p00, p01, p10
        val tris =
          arrayOf(
            arrayOf(
              VertexSpec(p00, u0, v0, colorForHeight(h00)),
              VertexSpec(p01, u0, v1, colorForHeight(h01)),
              VertexSpec(p10, u1, v0, colorForHeight(h10)),
            ),
            arrayOf(
              VertexSpec(p10, u1, v0, colorForHeight(h10)),
              VertexSpec(p01, u0, v1, colorForHeight(h01)),
              VertexSpec(p11, u1, v1, colorForHeight(h11)),
            ),
          )

        for (tri in tris) {
          val a = tri[0].pos
          val b = tri[1].pos
          val c = tri[2].pos
          val ux = b.first - a.first
          val uy = b.second - a.second
          val uz = b.third - a.third
          val vx = c.first - a.first
          val vy = c.second - a.second
          val vz = c.third - a.third
          var nx = uy * vz - uz * vy
          var ny = uz * vx - ux * vz
          var nz = ux * vy - uy * vx
          val len = kotlin.math.sqrt(nx * nx + ny * ny + nz * nz).coerceAtLeast(1e-4f)
          nx /= len
          ny /= len
          nz /= len

          for (vert in tri) {
            triFloats[tIdx++] = vert.pos.first
            triFloats[tIdx++] = vert.pos.second
            triFloats[tIdx++] = vert.pos.third
            triFloats[tIdx++] = nx
            triFloats[tIdx++] = ny
            triFloats[tIdx++] = nz
            triFloats[tIdx++] = vert.u
            triFloats[tIdx++] = vert.v
            triFloats[tIdx++] = vert.col.first
            triFloats[tIdx++] = vert.col.second
            triFloats[tIdx++] = vert.col.third
          }

          val edges = arrayOf(a to b, b to c, c to a)
          for ((e0, e1) in edges) {
            wireFloats[wIdx++] = e0.first
            wireFloats[wIdx++] = e0.second + 0.002f
            wireFloats[wIdx++] = e0.third
            wireFloats[wIdx++] = e1.first
            wireFloats[wIdx++] = e1.second + 0.002f
            wireFloats[wIdx++] = e1.third
          }
        }
      }
    }

    meshVertexBuffer = allocateFloatBuffer(triFloats)
    meshVertexCount = totalTris * 3
    wireVertexBuffer = allocateFloatBuffer(wireFloats)
    wireVertexCount = totalTris * 6

    // Build waypoint route lines + beacon poles
    if (track.waypoints.isNotEmpty()) {
      val maxCoord =
        track.waypoints
          .maxOfOrNull { max(kotlin.math.abs(it.x), kotlin.math.abs(it.z)) }
          ?.coerceAtLeast(10f) ?: 50f
      val wpLines = mutableListOf<Float>()
      val mapped =
        track.waypoints.map { wp ->
          val wx = (wp.x / maxCoord) * (worldSpan * 0.44f)
          val wz = (wp.z / maxCoord) * (worldSpan * 0.44f)
          val gx = (((wx / worldSpan) + 0.5f) * (grid - 1)).toInt().coerceIn(0, grid - 1)
          val gz = (((wz / worldSpan) + 0.5f) * (grid - 1)).toInt().coerceIn(0, grid - 1)
          val wy = (heights[gz * grid + gx] - 0.25f) * heightAmp + 0.04f
          Triple(wx, wy, wz)
        }
      for (i in mapped.indices) {
        val p = mapped[i]
        // Vertical checkpoint beacon
        wpLines += listOf(p.first, p.second, p.third, p.first, p.second + 0.35f, p.third)
        if (i + 1 < mapped.size) {
          val next = mapped[i + 1]
          wpLines += listOf(p.first, p.second + 0.08f, p.third, next.first, next.second + 0.08f, next.third)
        }
      }
      markerVertexBuffer = allocateFloatBuffer(wpLines.toFloatArray())
      markerVertexCount = wpLines.size / 3
    } else {
      markerVertexBuffer = null
      markerVertexCount = 0
    }
  }

  private fun buildGridGeometry() {
    val lines = mutableListOf<Float>()
    val extent = 2.4f
    val steps = 12
    val stepSize = (extent * 2f) / steps
    val y = -0.85f
    for (i in 0..steps) {
      val c = -extent + i * stepSize
      lines += listOf(-extent, y, c, extent, y, c)
      lines += listOf(c, y, -extent, c, y, extent)
    }
    gridVertexBuffer = allocateFloatBuffer(lines.toFloatArray())
    gridVertexCount = lines.size / 3
  }

  private fun uploadTextures(
    primary: DecodedTexture?,
    subMeshMap: Map<String, DecodedTexture>,
  ) {
    if (glTextureId != 0) {
      GLES20.glDeleteTextures(1, intArrayOf(glTextureId), 0)
      glTextureId = 0
    }
    if (subMeshGlTextures.isNotEmpty()) {
      val oldIds = subMeshGlTextures.values.distinct().toIntArray()
      GLES20.glDeleteTextures(oldIds.size, oldIds, 0)
      subMeshGlTextures.clear()
    }

    if (primary != null) {
      glTextureId = uploadSingleBitmapTexture(primary)
      hasActiveTexture = glTextureId != 0
    } else {
      hasActiveTexture = false
    }

    val uploadedByIdentity = HashMap<DecodedTexture, Int>()
    for ((key, tex) in subMeshMap) {
      val texId = uploadedByIdentity.getOrPut(tex) { uploadSingleBitmapTexture(tex) }
      if (texId != 0) {
        subMeshGlTextures[key.lowercase()] = texId
        subMeshGlTextures[tex.name.lowercase()] = texId
      }
    }
  }

  private fun uploadTerrainDetailTexture(detailTex: DecodedTexture?) {
    if (terrainDetailGlTexId != 0) {
      GLES20.glDeleteTextures(1, intArrayOf(terrainDetailGlTexId), 0)
      terrainDetailGlTexId = 0
    }
    val w = detailTex?.width ?: 0
    val h = detailTex?.height ?: 0
    val totalPixels = w * h
    if (detailTex == null || w <= 0 || h <= 0 || detailTex.argbPixels.size < totalPixels) {
      hasTerrainDetailTexture = false
      return
    }
    val ids = IntArray(1)
    GLES20.glGenTextures(1, ids, 0)
    val id = ids[0]
    if (id == 0) {
      hasTerrainDetailTexture = false
      return
    }
    try {
      var sumAlpha = 0.0
      var count = 0
      val step = max(1, totalPixels / 4096)
      var idx = 0
      while (idx < totalPixels) {
        val a = (detailTex.argbPixels[idx] ushr 24) and 0xFF
        sumAlpha += a / 255.0
        count++
        idx += step
      }
      val avgAlpha = if (count > 0) (sumAlpha / count).toFloat() else 1.0f
      terrainDetailModulateScale =
        when {
          !detailTex.hasAlphaChannel -> 0.25f
          avgAlpha >= 0.92f -> 0.30f
          else -> 1.0f
        }

      val rgbaBytes = ByteArray(totalPixels * 4)
      for (i in 0 until totalPixels) {
        val px = detailTex.argbPixels[i]
        val o = i * 4
        rgbaBytes[o] = ((px ushr 16) and 0xFF).toByte()
        rgbaBytes[o + 1] = ((px ushr 8) and 0xFF).toByte()
        rgbaBytes[o + 2] = (px and 0xFF).toByte()
        rgbaBytes[o + 3] = ((px ushr 24) and 0xFF).toByte()
      }
      val rgbaBuffer =
        ByteBuffer.allocateDirect(rgbaBytes.size)
          .order(ByteOrder.nativeOrder())
          .apply {
            put(rgbaBytes)
            position(0)
          }

      GLES20.glActiveTexture(GLES20.GL_TEXTURE0)
      GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, id)
      GLES20.glPixelStorei(GLES20.GL_UNPACK_ALIGNMENT, 1)
      GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_LINEAR)
      GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_LINEAR)
      GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_REPEAT)
      GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_REPEAT)
      GLES20.glTexImage2D(
        GLES20.GL_TEXTURE_2D,
        0,
        GLES20.GL_RGBA,
        w,
        h,
        0,
        GLES20.GL_RGBA,
        GLES20.GL_UNSIGNED_BYTE,
        rgbaBuffer,
      )
      terrainDetailGlTexId = id
      hasTerrainDetailTexture = true
    } catch (_: Throwable) {
      GLES20.glDeleteTextures(1, intArrayOf(id), 0)
      terrainDetailGlTexId = 0
      hasTerrainDetailTexture = false
    }
  }

  private fun uploadDistantTexture(bmp: Bitmap?) {
    if (distantGlTextureId != 0) {
      GLES20.glDeleteTextures(1, intArrayOf(distantGlTextureId), 0)
      distantGlTextureId = 0
    }
    if (bmp == null || bmp.isRecycled || bmp.width <= 0 || bmp.height <= 0) {
      hasDistantTexture = false
      return
    }
    val ids = IntArray(1)
    GLES20.glGenTextures(1, ids, 0)
    val id = ids[0]
    if (id == 0) {
      hasDistantTexture = false
      return
    }
    try {
      GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, id)
      GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_LINEAR)
      GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_LINEAR)
      GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_REPEAT)
      GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_REPEAT)
      GLUtils.texImage2D(GLES20.GL_TEXTURE_2D, 0, bmp, 0)
      distantGlTextureId = id
      hasDistantTexture = true
    } catch (_: Throwable) {
      GLES20.glDeleteTextures(1, intArrayOf(id), 0)
      distantGlTextureId = 0
      hasDistantTexture = false
    }
  }

  private fun uploadPropTextures(propTexMap: Map<String, DecodedTexture>) {
    if (propGlTextures.isNotEmpty()) {
      val oldIds = propGlTextures.values.distinct().toIntArray()
      GLES20.glDeleteTextures(oldIds.size, oldIds, 0)
      propGlTextures.clear()
    }
    val uploadedByIdentity = HashMap<DecodedTexture, Int>()
    for ((key, tex) in propTexMap) {
      val texId = uploadedByIdentity.getOrPut(tex) { uploadSingleBitmapTexture(tex) }
      if (texId != 0) {
        propGlTextures[key.lowercase()] = texId
        propGlTextures[tex.name.lowercase()] = texId
      }
    }
  }

  private fun uploadWeatherTextures(textures: WeatherSpriteTextures?) {
    val oldIds =
      listOf(rainDropGlTexId, rainSplashGroundGlTexId, rainSplashWaterGlTexId, snowFlakeGlTexId)
        .filter { it != 0 }
        .toIntArray()
    if (oldIds.isNotEmpty()) {
      GLES20.glDeleteTextures(oldIds.size, oldIds, 0)
    }
    val rainTex = textures?.rainDropTex ?: com.example.data.WeatherAssetsHelper.createProceduralRainDropTexture()
    val groundTex = textures?.rainSplashGroundTex ?: com.example.data.WeatherAssetsHelper.createProceduralRainGroundSplashTexture()
    val waterTex = textures?.rainSplashWaterTex ?: com.example.data.WeatherAssetsHelper.createProceduralRainWaterSplashTexture()
    val snowTex = textures?.snowFlakeTex ?: com.example.data.WeatherAssetsHelper.createProceduralSnowFlakeTexture()

    rainDropGlTexId = uploadSingleBitmapTexture(rainTex, clampToEdge = true)
    rainSplashGroundGlTexId = uploadSingleBitmapTexture(groundTex, clampToEdge = true)
    rainSplashWaterGlTexId = uploadSingleBitmapTexture(waterTex, clampToEdge = true)
    snowFlakeGlTexId = uploadSingleBitmapTexture(snowTex, clampToEdge = true)
    snowFlakeTexWidth = snowTex.width.coerceAtLeast(1)
    snowFlakeTexHeight = snowTex.height.coerceAtLeast(1)
  }

  private fun drawWeatherBuffer(
    floats: FloatArray,
    vertexCount: Int,
    glTexId: Int,
    tintR: Float,
    tintG: Float,
    tintB: Float,
  ) {
    if (vertexCount <= 0 || glTexId == 0) return
    val neededFloats = vertexCount * FLOATS_PER_VERTEX
    if (floats.size < neededFloats) return
    val buf =
      if (weatherQuadBuffer == null || weatherQuadCapFloats < neededFloats) {
        val allocCap = maxOf(neededFloats, 1024 * FLOATS_PER_VERTEX)
        weatherQuadCapFloats = allocCap
        allocateFloatBuffer(FloatArray(allocCap)).also { weatherQuadBuffer = it }
      } else {
        weatherQuadBuffer!!
      }
    buf.clear()
    buf.put(floats, 0, neededFloats)
    buf.position(0)
    bindInterleavedBuffer(buf)
    GLES20.glActiveTexture(GLES20.GL_TEXTURE0)
    GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, glTexId)
    GLES20.glUniform1i(texSamplerHandle, 0)
    GLES20.glUniform1i(useTextureHandle, 1)
    GLES20.glUniform4f(colorTintHandle, tintR, tintG, tintB, 1.0f)
    GLES20.glDrawArrays(GLES20.GL_TRIANGLES, 0, vertexCount)
  }

  private fun uploadSingleBitmapTexture(
    texture: DecodedTexture,
    clampToEdge: Boolean = false,
    forceOpaque: Boolean = false,
  ): Int {
    val bmp = UncompressedImageDecoder.toBitmapOrNull(texture, forceOpaque = forceOpaque) ?: return 0
    val ids = IntArray(1)
    GLES20.glGenTextures(1, ids, 0)
    val id = ids[0]
    if (id == 0) {
      if (!bmp.isRecycled) bmp.recycle()
      return 0
    }
    return try {
      val wrap = if (clampToEdge) GLES20.GL_CLAMP_TO_EDGE else GLES20.GL_REPEAT
      GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, id)
      GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_LINEAR)
      GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_LINEAR)
      GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_S, wrap)
      GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_T, wrap)
      GLUtils.texImage2D(GLES20.GL_TEXTURE_2D, 0, bmp, 0)
      id
    } catch (_: Throwable) {
      GLES20.glDeleteTextures(1, intArrayOf(id), 0)
      0
    } finally {
      if (!bmp.isRecycled) {
        bmp.recycle()
      }
    }
  }

  private fun allocateFloatBuffer(data: FloatArray): FloatBuffer {
    return ByteBuffer.allocateDirect(data.size * 4)
      .order(ByteOrder.nativeOrder())
      .asFloatBuffer()
      .apply {
        put(data)
        position(0)
      }
  }

  private fun buildShaderProgram(): Int {
    val vs =
      """
      uniform mat4 uMvpMatrix;
      uniform mat4 uModelMatrix;
      attribute vec3 aPosition;
      attribute vec3 aNormal;
      attribute vec2 aTexCoord;
      attribute vec3 aColor;
      varying vec3 vNormal;
      varying vec2 vTexCoord;
      varying vec3 vColor;
      varying vec3 vWorldPos;
      varying vec3 vLocalPos;
      void main() {
        vec4 worldPos = uModelMatrix * vec4(aPosition, 1.0);
        gl_Position = uMvpMatrix * vec4(aPosition, 1.0);
        vWorldPos = worldPos.xyz;
        vLocalPos = aPosition;
        vNormal = normalize((uModelMatrix * vec4(aNormal, 0.0)).xyz);
        vTexCoord = aTexCoord;
        vColor = aColor;
      }
      """.trimIndent()

    val fs =
      """
      precision mediump float;
      uniform int uUseTexture;
      uniform int uUseVertexColor;
      uniform int uIsEmissive;
      uniform int uUseDetailTexture;
      uniform vec4 uFlatColor;
      uniform vec4 uColorTint;
      uniform vec3 uLightDir;
      uniform float uAmbientIntensity;
      uniform float uDiffuseIntensity;
      uniform vec3 uSunColor;
      uniform int uFogEnabled;
      uniform vec3 uFogColor;
      uniform float uFogStartWorld;
      uniform float uFogEndWorld;
      uniform vec3 uCamPos;
      uniform float uSkyboxFogMix;
      uniform sampler2D uTexture;
      uniform sampler2D uDetailTexture;
      uniform float uDetailTileSize;
      uniform float uDetailScale;
      uniform vec2 uDetailUvOffset;
      uniform vec3 uDetailFocusPos;
      uniform float uDetailFadeStart;
      uniform float uDetailFadeEnd;
      uniform float uRearLightIntensity;
      uniform vec3 uRearLightPos;
      uniform vec3 uRearLightDir;
      uniform float uRearLightRange;
      uniform float uHeadLightIntensity;
      uniform vec3 uHeadLightPos;
      uniform vec3 uHeadLightDir;
      uniform float uHeadLightRange;
      uniform vec3 uHeadLightColor;
      varying vec3 vNormal;
      varying vec2 vTexCoord;
      varying vec3 vColor;
      varying vec3 vWorldPos;
      varying vec3 vLocalPos;
      void main() {
        vec4 baseColor = uFlatColor;
        if (uUseTexture == 1) {
          vec4 texCol = texture2D(uTexture, vTexCoord);
          if (texCol.a < 0.04) discard;
          if (uUseVertexColor == 1) {
            baseColor = (uIsEmissive == 1) ? vec4(texCol.rgb, texCol.a * vColor.r) : vec4(texCol.rgb * vColor, texCol.a);
          } else {
            baseColor = texCol;
          }
        } else if (uUseVertexColor == 1) {
          baseColor = vec4(vColor, 1.0);
        }
        baseColor *= uColorTint;
        if (uUseDetailTexture == 1) {
          vec2 detailUv = vLocalPos.xz / max(uDetailTileSize, 0.0001) + uDetailUvOffset;
          vec4 detailCol = texture2D(uDetailTexture, detailUv);
          float distXZ = length(vWorldPos.xz - uDetailFocusPos.xz);
          float fadeRange = max(uDetailFadeEnd - uDetailFadeStart, 0.0001);
          float distFade = 1.0 - clamp((distXZ - uDetailFadeStart) / fadeRange, 0.0, 1.0);
          float detailAlpha = clamp(detailCol.a * uDetailScale, 0.0, 1.0) * distFade;
          baseColor.rgb = mix(baseColor.rgb, detailCol.rgb, detailAlpha);
        }

        if (uIsEmissive == 1) {
          vec3 emRgb = (uSkyboxFogMix > 0.001) ? mix(baseColor.rgb, uFogColor, uSkyboxFogMix) : baseColor.rgb;
          gl_FragColor = vec4(emRgb, baseColor.a);
          return;
        }

        vec3 n = normalize(vNormal);
        float diff = max(dot(n, normalize(uLightDir)), 0.0);
        float rim = max(dot(-n, normalize(uLightDir)), 0.0) * (uDiffuseIntensity * 0.35);
        float lighting = uAmbientIntensity + diff * uDiffuseIntensity + rim;
        vec3 litRgb = baseColor.rgb * uSunColor * lighting;

        if (uRearLightIntensity > 0.001) {
          vec3 toFrag = vWorldPos - uRearLightPos;
          float dist = length(toFrag);
          vec3 dir = toFrag / max(dist, 0.0001);
          float spotCos = dot(dir, normalize(uRearLightDir));
          float cone = smoothstep(0.55, 0.90, spotCos);
          float dNorm = dist / max(uRearLightRange, 0.001);
          float rangeFalloff = clamp(1.0 - dNorm, 0.0, 1.0);
          float atten = (rangeFalloff * rangeFalloff) / (1.0 + dNorm * dNorm * 3.5);
          float facing = max(dot(n, -dir), 0.22);
          float beam = cone * atten * facing * uRearLightIntensity * 1.45;
          vec3 redBeam = vec3(1.0, 0.08, 0.04) * beam;
          litRgb += redBeam * mix(vec3(0.45), baseColor.rgb + vec3(0.35), 0.55);
        }

        if (uHeadLightIntensity > 0.001) {
          vec3 toFragH = vWorldPos - uHeadLightPos;
          float distH = length(toFragH);
          vec3 dirH = toFragH / max(distH, 0.0001);
          float spotCosH = dot(dirH, normalize(uHeadLightDir));
          float coneH = smoothstep(0.62, 0.93, spotCosH);
          float dNormH = distH / max(uHeadLightRange, 0.001);
          float rangeFalloffH = clamp(1.0 - dNormH, 0.0, 1.0);
          float attenH = (rangeFalloffH * rangeFalloffH) / (1.0 + dNormH * dNormH * 2.5);
          float facingH = max(dot(n, -dirH), 0.25);
          float beamH = coneH * attenH * facingH * uHeadLightIntensity * 1.40;
          litRgb += uHeadLightColor * beamH * mix(vec3(0.45), baseColor.rgb + vec3(0.35), 0.55);
        }

        if (uFogEnabled == 1) {
          float camDist = length(vWorldPos - uCamPos);
          float fogFactor = clamp((camDist - uFogStartWorld) / max(uFogEndWorld - uFogStartWorld, 0.0001), 0.0, 1.0);
          litRgb = mix(litRgb, uFogColor, fogFactor);
        }

        gl_FragColor = vec4(litRgb, baseColor.a);
      }
      """.trimIndent()

    val vShader = compileShader(GLES20.GL_VERTEX_SHADER, vs)
    val fShader = compileShader(GLES20.GL_FRAGMENT_SHADER, fs)
    return GLES20.glCreateProgram().also { prog ->
      GLES20.glAttachShader(prog, vShader)
      GLES20.glAttachShader(prog, fShader)
      GLES20.glLinkProgram(prog)
    }
  }

  private fun compileShader(type: Int, code: String): Int {
    return GLES20.glCreateShader(type).also { shader ->
      GLES20.glShaderSource(shader, code)
      GLES20.glCompileShader(shader)
    }
  }

  private data class VertexSpec(
    val pos: Triple<Float, Float, Float>,
    val u: Float,
    val v: Float,
    val col: Triple<Float, Float, Float>,
  )

  private companion object {
    const val FLOATS_PER_VERTEX = 11
  }
}

/**
 * Picks an EGL config with RGBA8888, >=16-bit depth, and >=8-bit stencil when available
 * so planar vehicle shadows prevent overlap double-darkening; falls back gracefully if no
 * stencil config exists on the device.
 */
private class StencilPreferredEglConfigChooser : GLSurfaceView.EGLConfigChooser {
  override fun chooseConfig(egl: EGL10, display: EGLDisplay): EGLConfig {
    val preferred =
      intArrayOf(
        EGL10.EGL_RENDERABLE_TYPE, 4, // EGL_OPENGL_ES2_BIT
        EGL10.EGL_RED_SIZE, 8,
        EGL10.EGL_GREEN_SIZE, 8,
        EGL10.EGL_BLUE_SIZE, 8,
        EGL10.EGL_ALPHA_SIZE, 8,
        EGL10.EGL_DEPTH_SIZE, 16,
        EGL10.EGL_STENCIL_SIZE, 8,
        EGL10.EGL_NONE,
      )
    chooseFirstMatching(egl, display, preferred)?.let { return it }

    val fallbackNoStencil =
      intArrayOf(
        EGL10.EGL_RENDERABLE_TYPE, 4,
        EGL10.EGL_RED_SIZE, 5,
        EGL10.EGL_GREEN_SIZE, 6,
        EGL10.EGL_BLUE_SIZE, 5,
        EGL10.EGL_DEPTH_SIZE, 16,
        EGL10.EGL_NONE,
      )
    chooseFirstMatching(egl, display, fallbackNoStencil)?.let { return it }

    val anyEs2 =
      intArrayOf(
        EGL10.EGL_RENDERABLE_TYPE, 4,
        EGL10.EGL_NONE,
      )
    return chooseFirstMatching(egl, display, anyEs2)
      ?: throw IllegalStateException("No compatible OpenGL ES 2.0 EGLConfig found")
  }

  private fun chooseFirstMatching(
    egl: EGL10,
    display: EGLDisplay,
    attribs: IntArray,
  ): EGLConfig? {
    val numConfigs = IntArray(1)
    if (!egl.eglChooseConfig(display, attribs, null, 0, numConfigs) || numConfigs[0] <= 0) {
      return null
    }
    val configs = arrayOfNulls<EGLConfig>(numConfigs[0])
    if (!egl.eglChooseConfig(display, attribs, configs, numConfigs[0], numConfigs)) {
      return null
    }
    return configs.firstOrNull { it != null }
  }
}
