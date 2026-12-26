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
import com.example.model.DecodedTexture
import com.example.model.EvoModel3D
import com.example.model.EvoTrackData
import com.example.model.TerrainSubdivision
import com.example.model.TerrainSurfaceMode
import com.example.model.TrackPropAssets
import com.example.parser.UncompressedImageDecoder
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import javax.microedition.khronos.egl.EGLConfig
import javax.microedition.khronos.opengles.GL10
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.sin

@Composable
fun Evo3DViewport(
  model: EvoModel3D?,
  track: EvoTrackData?,
  texture: DecodedTexture?,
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
  terrainSubdivision: TerrainSubdivision = TerrainSubdivision.MEDIUM,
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
  chaseCameraEnabled: Boolean = false,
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
    chaseCameraEnabled = chaseCameraEnabled,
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
  private var pendingSubMeshTextures: Map<String, DecodedTexture> = emptyMap()
  private var sceneDirty = false
  private var textureDirty = false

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
  private var pendingSubdivision = TerrainSubdivision.MEDIUM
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
  @Volatile private var chaseCamEnabled = false

  private var playerMeshVertexBuffer: FloatBuffer? = null
  private var playerMeshVertexCount = 0
  private var playerDrawBatches: List<DrawBatch> = emptyList()
  private var playerGlTextureId = 0
  private var hasPlayerActiveTexture = false
  private val playerSubMeshGlTextures = LinkedHashMap<String, Int>()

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
  private var flatColorHandle = 0
  private var lightDirHandle = 0
  private var texSamplerHandle = 0

  private var glTextureId = 0
  private var distantGlTextureId = 0
  private var rainbowGlTextureId = 0
  private var hasActiveTexture = false
  private var hasDistantTexture = false
  private val subMeshGlTextures = LinkedHashMap<String, Int>()
  private val propGlTextures = LinkedHashMap<String, Int>()

  private data class DrawBatch(
    val subMeshIndex: Int,
    val textureKey: String?,
    val startVertex: Int,
    val vertexCount: Int,
    val wireStartVertex: Int,
    val wireVertexCount: Int,
    val solidColorRgb: Triple<Float, Float, Float>? = null,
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

  private var isTrackScene = false

  private val projMatrix = FloatArray(16)
  private val viewMatrix = FloatArray(16)
  private val modelMatrix = FloatArray(16)
  private val playerModelMatrix = FloatArray(16)
  private val mvpMatrix = FloatArray(16)
  private val tempMatrix = FloatArray(16)

  fun shutdown() {
    bgBuildExecutor.shutdownNow()
  }

  fun updateScene(
    model: EvoModel3D?,
    track: EvoTrackData?,
    texture: DecodedTexture?,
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
    chaseCameraEnabled: Boolean = false,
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
    chaseCamEnabled = chaseCameraEnabled

    val newAnchorX = kotlin.math.floor(terrainCenterX.toDouble()).toInt()
    val newAnchorZ = kotlin.math.floor(terrainCenterZ.toDouble()).toInt()

    synchronized(lock) {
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
    GLES20.glEnable(GLES20.GL_BLEND)
    GLES20.glBlendFunc(GLES20.GL_SRC_ALPHA, GLES20.GL_ONE_MINUS_SRC_ALPHA)

    programId = buildShaderProgram()
    posHandle = GLES20.glGetAttribLocation(programId, "aPosition")
    normHandle = GLES20.glGetAttribLocation(programId, "aNormal")
    uvHandle = GLES20.glGetAttribLocation(programId, "aTexCoord")
    colorHandle = GLES20.glGetAttribLocation(programId, "aColor")

    mvpHandle = GLES20.glGetUniformLocation(programId, "uMvpMatrix")
    modelMatrixHandle = GLES20.glGetUniformLocation(programId, "uModelMatrix")
    useTextureHandle = GLES20.glGetUniformLocation(programId, "uUseTexture")
    useVertexColorHandle = GLES20.glGetUniformLocation(programId, "uUseVertexColor")
    flatColorHandle = GLES20.glGetUniformLocation(programId, "uFlatColor")
    lightDirHandle = GLES20.glGetUniformLocation(programId, "uLightDir")
    texSamplerHandle = GLES20.glGetUniformLocation(programId, "uTexture")

    buildGridGeometry()
    rainbowGlTextureId = uploadSingleBitmapTexture(TrackOverlayBuilders.createRainbowTexture())
    synchronized(lock) {
      sceneDirty = true
      textureDirty = true
      distantTexDirty = true
      propTexturesDirty = true
      playerSceneDirty = true
      playerTextureDirty = true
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
    val texMapToUpload: Map<String, DecodedTexture>
    val distantBmpToUpload: Bitmap?
    var rebuildScene: Boolean
    val rebuildTex: Boolean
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

    synchronized(lock) {
      rebuildScene = sceneDirty
      rebuildTex = textureDirty
      rebuildDistantTex = distantTexDirty
      rebuildPropTex = propTexturesDirty
      modelToUpload = pendingModel
      trackToUpload = pendingTrack
      texToUpload = pendingTexture
      texMapToUpload = pendingSubMeshTextures
      distantBmpToUpload = pendingDistantBitmap
      anchorX = pendingTerrainAnchorX
      anchorZ = pendingTerrainAnchorZ
      radius = pendingTerrainRadius
      distantRadius = pendingTerrainDistantRadius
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
      sceneDirty = false
      textureDirty = false
      distantTexDirty = false
      propTexturesDirty = false
      playerSceneDirty = false
      playerTextureDirty = false
    }

    if (autoRotateEnabled && !freeCamEnabled && !chaseCamEnabled) {
      autoSpinDeg = (autoSpinDeg + 0.35f) % 360f
    }

    val endlessActive = trackToUpload?.terrainData != null
    val curCenterX = liveTerrainCenterX
    val curCenterZ = liveTerrainCenterZ
    val terrainData = trackToUpload?.terrainData

    if (terrainData != null) {
      val refHeightFt = (terrainData.minHeightFt + terrainData.maxHeightFt) * 0.5f
      val bx = kotlin.math.floor(curCenterX.toDouble()).toInt()
      val bz = kotlin.math.floor(curCenterZ.toDouble()).toInt()
      val fx = curCenterX - bx
      val fz = curCenterZ - bz
      val h00 = terrainData.heightAt(bx, bz)
      val h10 = terrainData.heightAt(bx + 1, bz)
      val h01 = terrainData.heightAt(bx, bz + 1)
      val h11 = terrainData.heightAt(bx + 1, bz + 1)
      val hInterp = (h00 + (h10 - h00) * fx) * (1f - fz) + (h01 + (h11 - h01) * fx) * fz
      centerGroundWorldY = (hInterp - refHeightFt) * EndlessTerrainBuilder.HEIGHT_WORLD_SCALE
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
    if (rebuildDistantTex) {
      uploadDistantTexture(distantBmpToUpload)
    }
    if (rebuildPropTex) {
      uploadPropTextures(propAssetsToBuild.texturesByName)
    }

    GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT or GLES20.GL_DEPTH_BUFFER_BIT)
    GLES20.glUseProgram(programId)

    Matrix.setLookAtM(viewMatrix, 0, camX, camY, camZ, lookTargetX, lookTargetY, lookTargetZ, 0f, 1f, 0f)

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
    GLES20.glUniform3f(lightDirHandle, 0.55f, 0.85f, 0.45f)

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
        for (batch in drawBatches) {
          if (batch.subMeshIndex in hiddenParts) continue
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
      } else {
        if (hasActiveTexture && glTextureId != 0) {
          GLES20.glActiveTexture(GLES20.GL_TEXTURE0)
          GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, glTextureId)
          GLES20.glUniform1i(texSamplerHandle, 0)
          GLES20.glUniform1i(useTextureHandle, 1)
        } else {
          GLES20.glUniform1i(useTextureHandle, 0)
        }
        GLES20.glDrawArrays(GLES20.GL_TRIANGLES, 0, meshVertexCount)
      }
    }

    // 2b. Full Unculled Distant Mesh lowered vertically (single merged whole-terrain texture)
    val dBuf = distantMeshVertexBuffer
    if (isTrackScene && isEndlessTerrain && dBuf != null && distantMeshVertexCount > 0) {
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

    // 3. Optional Wireframe Overlay (detail + distant)
    if (wireframeEnabled && wireVertexBuffer != null && wireVertexCount > 0) {
      if (!isTrackScene && drawBatches.isNotEmpty() && hiddenParts.isNotEmpty()) {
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

    // 7. Player Truck Vehicle Overlay (Test Drive mode on Endless Terrain)
    val pvBuf = playerMeshVertexBuffer
    if (isTrackScene && isEndlessTerrain && terrainData != null && pvBuf != null && playerMeshVertexCount > 0) {
      val footScale = EndlessTerrainBuilder.TILE_WORLD_SIZE / terrainData.tileSizeFt
      Matrix.setIdentityM(playerModelMatrix, 0)
      Matrix.translateM(playerModelMatrix, 0, 0f, centerGroundWorldY + playerWorldYOffset, 0f)
      Matrix.rotateM(playerModelMatrix, 0, 180f - playerWorldYawDeg, 0f, 1f, 0f)
      Matrix.rotateM(playerModelMatrix, 0, -playerWorldPitchDeg, 1f, 0f, 0f)
      Matrix.rotateM(playerModelMatrix, 0, -playerWorldRollDeg, 0f, 0f, 1f)
      Matrix.scaleM(playerModelMatrix, 0, footScale, footScale, footScale)

      Matrix.multiplyMM(tempMatrix, 0, viewMatrix, 0, playerModelMatrix, 0)
      Matrix.multiplyMM(mvpMatrix, 0, projMatrix, 0, tempMatrix, 0)
      GLES20.glUniformMatrix4fv(mvpHandle, 1, false, mvpMatrix, 0)
      GLES20.glUniformMatrix4fv(modelMatrixHandle, 1, false, playerModelMatrix, 0)

      bindInterleavedBuffer(pvBuf)
      GLES20.glUniform1i(useVertexColorHandle, 0)
      if (playerDrawBatches.isNotEmpty()) {
        for (batch in playerDrawBatches) {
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
      }
    }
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
    GLES20.glUniform4f(flatColorHandle, r, g, b, a)
    GLES20.glDrawArrays(GLES20.GL_LINES, 0, count)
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
    GLES20.glUniform4f(flatColorHandle, r, g, b, a)
    for (batch in batches) {
      if (batch.subMeshIndex !in hiddenParts && batch.wireVertexCount > 0) {
        GLES20.glDrawArrays(GLES20.GL_LINES, batch.wireStartVertex, batch.wireVertexCount)
      }
    }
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

    model.subMeshes.forEachIndexed { meshIndex, mesh ->
      val batchStart = vertCursor
      val wireStart = wireCursor
      for (face in mesh.faces) {
        val v0 = mesh.vertices[face.i0]
        val v1 = mesh.vertices[face.i1]
        val v2 = mesh.vertices[face.i2]
        val verts = arrayOf(v0, v1, v2)

        for (v in verts) {
          triFloats[tIdx++] = (v.x - cx) * scale
          triFloats[tIdx++] = (v.y - cy) * scale
          triFloats[tIdx++] = (v.z - cz) * scale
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
      if (batchCount > 0) {
        batches +=
          DrawBatch(
            subMeshIndex = meshIndex,
            textureKey = mesh.textureName?.lowercase(),
            startVertex = batchStart,
            vertexCount = batchCount,
            wireStartVertex = wireStart,
            wireVertexCount = batchWireCount,
            solidColorRgb = mesh.solidColorRgb,
          )
      }
    }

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
      return
    }
    val cx = (model.minBounds.x + model.maxBounds.x) * 0.5f
    val baseY = model.minBounds.y
    val cz = (model.minBounds.z + model.maxBounds.z) * 0.5f

    val triFloats = FloatArray(totalFaces * 3 * FLOATS_PER_VERTEX)
    val batches = mutableListOf<DrawBatch>()
    var tIdx = 0
    var vertCursor = 0

    model.subMeshes.forEachIndexed { meshIndex, mesh ->
      val batchStart = vertCursor
      for (face in mesh.faces) {
        val v0 = mesh.vertices[face.i0]
        val v1 = mesh.vertices[face.i1]
        val v2 = mesh.vertices[face.i2]
        val verts = arrayOf(v0, v1, v2)
        for (v in verts) {
          triFloats[tIdx++] = v.x - cx
          triFloats[tIdx++] = v.y - baseY
          triFloats[tIdx++] = v.z - cz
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
      val batchCount = vertCursor - batchStart
      if (batchCount > 0) {
        batches +=
          DrawBatch(
            subMeshIndex = meshIndex,
            textureKey = mesh.textureName?.lowercase(),
            startVertex = batchStart,
            vertexCount = batchCount,
            wireStartVertex = 0,
            wireVertexCount = 0,
            solidColorRgb = mesh.solidColorRgb,
          )
      }
    }
    playerMeshVertexBuffer = allocateFloatBuffer(triFloats)
    playerMeshVertexCount = totalFaces * 3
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

  private fun uploadDistantTexture(bmp: Bitmap?) {
    if (distantGlTextureId != 0) {
      GLES20.glDeleteTextures(1, intArrayOf(distantGlTextureId), 0)
      distantGlTextureId = 0
    }
    if (bmp == null || bmp.isRecycled) {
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
    GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, id)
    GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_LINEAR)
    GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_LINEAR)
    GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_REPEAT)
    GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_REPEAT)
    GLUtils.texImage2D(GLES20.GL_TEXTURE_2D, 0, bmp, 0)
    distantGlTextureId = id
    hasDistantTexture = true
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

  private fun uploadSingleBitmapTexture(texture: DecodedTexture): Int {
    val ids = IntArray(1)
    GLES20.glGenTextures(1, ids, 0)
    val id = ids[0]
    if (id == 0) return 0

    val bmp = UncompressedImageDecoder.toBitmap(texture)
    GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, id)
    GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_LINEAR)
    GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_LINEAR)
    GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_REPEAT)
    GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_REPEAT)
    GLUtils.texImage2D(GLES20.GL_TEXTURE_2D, 0, bmp, 0)
    bmp.recycle()
    return id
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
      void main() {
        gl_Position = uMvpMatrix * vec4(aPosition, 1.0);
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
      uniform vec4 uFlatColor;
      uniform vec3 uLightDir;
      uniform sampler2D uTexture;
      varying vec3 vNormal;
      varying vec2 vTexCoord;
      varying vec3 vColor;
      void main() {
        vec3 n = normalize(vNormal);
        float diff = max(dot(n, normalize(uLightDir)), 0.0);
        float rim = max(dot(-n, normalize(uLightDir)), 0.0) * 0.25;
        float lighting = 0.34 + diff * 0.66 + rim;
        vec4 baseColor = uFlatColor;
        if (uUseTexture == 1) {
          vec4 texCol = texture2D(uTexture, vTexCoord);
          if (texCol.a < 0.08) discard;
          baseColor = (uUseVertexColor == 1) ? vec4(texCol.rgb * vColor, texCol.a) : texCol;
        } else if (uUseVertexColor == 1) {
          baseColor = vec4(vColor, 1.0);
        }
        gl_FragColor = vec4(baseColor.rgb * lighting, baseColor.a);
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
