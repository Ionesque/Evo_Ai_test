package com.example.model

enum class EvoAssetType(val label: String) {
  MODEL_3D("3D Model"),
  TRACK_DEF("Track / Level"),
  TRUCK_DEF("Truck Spec"),
  TEXTURE_RAW("RAW Texture"),
  TEXTURE_OPA("OPA Alpha Mask"),
  TEXTURE_IMAGE("Image (TGA/BMP)"),
  AUDIO_WAV("WAV Audio"),
  AUDIO_PCM("Raw PCM"),
  PALETTE_ACT("ACT Palette"),
  ARCHIVE_POD("POD Archive"),
  PLAIN_TEXT("Plain Text"),
}

sealed interface AssetSource {
  data class DocumentUri(val uriString: String) : AssetSource

  data class LocalFile(val filePath: String) : AssetSource

  data class PodEntrySource(
    val podUriString: String?,
    val cachedPodPath: String? = null,
    val entryName: String,
    val offset: Long,
    val size: Long,
  ) : AssetSource
}

data class EvoAssetItem(
  val id: String,
  val name: String,
  val relativePath: String,
  val extension: String,
  val type: EvoAssetType,
  val sizeBytes: Long,
  val source: AssetSource,
)

data class Vec3(val x: Float, val y: Float, val z: Float)

data class EvoVertex(
  val x: Float,
  val y: Float,
  val z: Float,
  val nx: Float,
  val ny: Float,
  val nz: Float,
  val u: Float,
  val v: Float,
)

data class EvoFace(
  val i0: Int,
  val i1: Int,
  val i2: Int,
  val textureIndex: Int = 0,
)

enum class EvoBlendMode {
  OPAQUE,
  ALPHA,
  ADDITIVE,
}

fun isRearBrakeLightPartName(name: String): Boolean {
  val clean = name.trim().lowercase()
  return clean == "lightbl" ||
    clean == "lightbr" ||
    clean.endsWith("_lightbl") ||
    clean.endsWith("_lightbr")
}

fun isHeadlightPartName(name: String): Boolean {
  val clean = name.trim().lowercase()
  return clean == "lighthl" ||
    clean == "lighthr" ||
    clean.endsWith("_lighthl") ||
    clean.endsWith("_lighthr")
}

fun isFogLightPartName(name: String): Boolean {
  val clean = name.trim().lowercase()
  return clean == "lightb1" ||
    clean == "lightb2" ||
    clean == "lightb3" ||
    clean == "lightb4" ||
    clean.endsWith("_lightb1") ||
    clean.endsWith("_lightb2") ||
    clean.endsWith("_lightb3") ||
    clean.endsWith("_lightb4")
}

fun isAdditiveLightPartName(name: String): Boolean =
  isRearBrakeLightPartName(name) || isHeadlightPartName(name) || isFogLightPartName(name)

data class EvoSubMesh(
  val name: String,
  val textureName: String?,
  val vertices: List<EvoVertex>,
  val faces: List<EvoFace>,
  val solidColorRgb: Triple<Float, Float, Float>? = null,
  val animationFrames: List<List<EvoVertex>> = emptyList(),
  val blendMode: EvoBlendMode = EvoBlendMode.OPAQUE,
)

data class EvoModel3D(
  val name: String,
  val formatLabel: String,
  val subMeshes: List<EvoSubMesh>,
  val textureRefs: List<String>,
  val minBounds: Vec3,
  val maxBounds: Vec3,
  val rawSummary: String,
) {
  val totalVertices: Int
    get() = subMeshes.sumOf { it.vertices.size }

  val totalFaces: Int
    get() = subMeshes.sumOf { it.faces.size }
}

data class TrackPlacedObject(
  val modelName: String,
  val x: Float,
  val y: Float,
  val z: Float,
  val yawDeg: Float,
  val pitchDeg: Float,
  val rollDeg: Float,
  val scale: Float,
)

data class TrackCollisionBox(
  val index: Int,
  val x: Float,
  val y: Float,
  val z: Float,
  val lengthFt: Float,
  val widthFt: Float,
  val heightFt: Float,
  val yawDeg: Float,
  val pitchDeg: Float,
  val rollDeg: Float,
  val boxType: Int = 0,
  val flags: Int = 0,
)

data class TrackPropAssets(
  val modelsByName: Map<String, EvoModel3D> = emptyMap(),
  val texturesByName: Map<String, DecodedTexture> = emptyMap(),
)

data class TrackWaypoint(
  val index: Int,
  val x: Float,
  val y: Float,
  val z: Float,
)

data class TrackTileTexEntry(
  val index: Int,
  val flags: Int,
  val rotation: Int,
  val fileName: String,
  val isShadowVariant: Boolean,
)

data class TrackTerrainData(
  val gridSize: Int,
  val tileSizeFt: Float = 32.0f,
  val heightMapFt: FloatArray,
  val minHeightFt: Float,
  val maxHeightFt: Float,
  val clrIndices: IntArray?,
  val sdwIndices: IntArray?,
  val texEntries: List<TrackTileTexEntry>,
  val baseTextureCount: Int,
  val shadowTextureCount: Int,
) {
  fun wrapCoord(c: Int): Int {
    val m = c % gridSize
    return if (m < 0) m + gridSize else m
  }

  fun heightAt(tx: Int, tz: Int): Float {
    val wx = wrapCoord(tx)
    val wz = wrapCoord(tz)
    return heightMapFt[wz * gridSize + wx]
  }

  fun clrIndexAt(tx: Int, tz: Int): Int {
    val clr = clrIndices ?: return -1
    val wx = wrapCoord(tx)
    val wz = wrapCoord(tz)
    return clr[wz * gridSize + wx]
  }

  fun sdwIndexAt(tx: Int, tz: Int): Int {
    val sdw = sdwIndices ?: return UNSHADOWED_MARKER
    val wx = wrapCoord(tx)
    val wz = wrapCoord(tz)
    return sdw[wz * gridSize + wx]
  }

  fun isShadowed(tx: Int, tz: Int): Boolean {
    val idx = sdwIndexAt(tx, tz)
    return idx != UNSHADOWED_MARKER && idx != FULL_GROUND_SHADOW && idx in texEntries.indices
  }

  fun isFullShadow(tx: Int, tz: Int): Boolean = sdwIndexAt(tx, tz) == FULL_GROUND_SHADOW

  companion object {
    const val UNSHADOWED_MARKER = 32768
    const val FULL_GROUND_SHADOW = 0xFFFF
  }
}

data class EvoTrackData(
  val name: String,
  val formatLabel: String,
  val heightmapName: String?,
  val groundTextureName: String?,
  val skyboxName: String?,
  val sunColor: String?,
  val fogColor: String?,
  val fogDistance: Float?,
  val terrainGridSize: Int,
  val terrainScaleXZ: Float,
  val terrainScaleY: Float,
  val heights: FloatArray?,
  val hasRealHeightmap: Boolean,
  val placedObjects: List<TrackPlacedObject>,
  val waypoints: List<TrackWaypoint>,
  val metadataPairs: List<Pair<String, String>>,
  // Extended Build 5 / Retail .SIT + .LVL + 256x256 endless looping terrain fields
  val trackStem: String = name,
  val locale: String? = null,
  val description: String? = null,
  val levelFileName: String? = null,
  val clrFileName: String? = null,
  val texFileName: String? = null,
  val sdwFileName: String? = null,
  val paletteFileName: String? = null,
  val backdropModelName: String? = null,
  val startWorldPos: Vec3? = null,
  val terrainData: TrackTerrainData? = null,
  val atlasColumns: Int = 0,
  val atlasRows: Int = 0,
  val atlasTileToSlot: Map<Int, Int> = emptyMap(),
  val loadedTileTextureCount: Int = 0,
  val totalTileTextureCount: Int = 0,
  val hasShadowMap: Boolean = false,
  val hasClrMap: Boolean = false,
  val sitVersion: Int = 3,
  val collisionBoxes: List<TrackCollisionBox> = emptyList(),
  val loadedPropModelCount: Int = 0,
  val totalUniquePropModelCount: Int = 0,
  val waterHeightFt: Float? = null,
  val waterOpacity: Int = 0,
  val waterColorRgb: Triple<Int, Int, Int>? = null,
  val skyActName: String? = null,
) {
  val hasActiveWaterPlane: Boolean
    get() {
      val wh = waterHeightFt ?: return false
      val minH = terrainData?.minHeightFt ?: return waterOpacity > 0
      return waterOpacity > 0 || wh > minH + 0.25f
    }
}

enum class TerrainSurfaceMode(val label: String, val shortLabel: String) {
  AUTO("Auto (.SIT version)", "Auto"),
  SPLINE_EVO("Spline (Evo 1/2)", "Spline"),
  FLATTEN_MTM("Flatten (MTM / EvoR)", "Flatten"),
  RAW("Raw Corners", "Raw"),
}

enum class TerrainSubdivision(val steps: Int, val label: String) {
  LOW(1, "1×1"),
  MEDIUM(2, "2×2"),
  FULL(4, "4×4"),
}

data class TerrainGraphicsSettings(
  val detailDistance: Int = DEFAULT_DETAIL_DISTANCE,
  val distantDistance: Int = DEFAULT_DISTANT_DISTANCE,
  val detailTileTextureSize: Int = DEFAULT_DETAIL_TEX_SIZE,
  val distantTextureSize: Int = DEFAULT_DISTANT_TEX_SIZE,
  val surfaceMode: TerrainSurfaceMode = TerrainSurfaceMode.AUTO,
  val subdivision: TerrainSubdivision = TerrainSubdivision.FULL,
  val cameraCullingEnabled: Boolean = false,
) {
  fun normalized(): TerrainGraphicsSettings {
    val safeDetail = detailDistance.coerceIn(DETAIL_DISTANCE_MIN, DETAIL_DISTANCE_MAX)
    val safeDistant = distantDistance.coerceIn(safeDetail, DISTANT_DISTANCE_MAX)
    val safeTileTex =
      DETAIL_TEX_SIZES.minByOrNull { kotlin.math.abs(it - detailTileTextureSize) } ?: DEFAULT_DETAIL_TEX_SIZE
    val safeDistantTex =
      DISTANT_TEX_SIZES.minByOrNull { kotlin.math.abs(it - distantTextureSize) } ?: DEFAULT_DISTANT_TEX_SIZE
    return copy(
      detailDistance = safeDetail,
      distantDistance = safeDistant,
      detailTileTextureSize = safeTileTex,
      distantTextureSize = safeDistantTex,
      subdivision = TerrainSubdivision.FULL,
    )
  }

  companion object {
    const val DETAIL_DISTANCE_MIN = 10
    const val DETAIL_DISTANCE_MAX = 40
    const val DEFAULT_DETAIL_DISTANCE = 40
    const val DISTANT_DISTANCE_MAX = 80
    const val DEFAULT_DISTANT_DISTANCE = 80
    const val DEFAULT_DETAIL_TEX_SIZE = 64
    const val DEFAULT_DISTANT_TEX_SIZE = 1024
    const val RAIN_COUNT_MIN = 40
    const val RAIN_COUNT_MAX = 800
    const val DEFAULT_RAIN_COUNT = 260
    const val SNOW_COUNT_MIN = 40
    const val SNOW_COUNT_MAX = 800
    const val DEFAULT_SNOW_COUNT = 240
    val DETAIL_TEX_SIZES = listOf(16, 32, 64)
    val DISTANT_TEX_SIZES = listOf(512, 1024, 2048, 4096)
  }
}

data class TruckPaintColor(
  val hueShift: Float,
  val satShift: Float,
  val valShift: Float,
  val r: Int,
  val g: Int,
  val b: Int,
  val altTextureName: String?,
)

data class TruckWheelMount(
  val label: String,
  val x: Float,
  val y: Float,
  val z: Float,
)

data class TruckLightDef(
  val index: Int,
  val type: Int = 0,
  val pos: Vec3 = Vec3(0f, 0f, 0f),
  val bitmapRadiusFt: Float = 0f,
  val headingRad: Float = 0f,
  val pitchRad: Float = 0f,
  val spinSpeedRadPerSec: Float = 0f,
  val coneLengthFt: Float = 0f,
  val coneBaseRadiusFt: Float = 0f,
  val coneRimRadiusFt: Float = 0f,
  val coneTextureName: String? = null,
  val sourceBitmapName: String? = null,
  val resolvedSpriteTextureName: String = "flare.raw",
  val isNullSpriteFallback: Boolean = true,
  val tintRgb: Triple<Float, Float, Float> = defaultTintForType(type),
  val msOn: Int = 0,
  val msOff: Int = 0,
) {
  companion object {
    fun defaultTintForType(type: Int): Triple<Float, Float, Float> =
      when (type) {
        0 -> Triple(1.0f, 0.90f, 0.50f) // Headlights (yellowish default; DrivingLights overrides blueish)
        1 -> Triple(1.0f, 0.14f, 0.08f) // Brake / Tail lights (crimson red)
        2 -> Triple(1.0f, 0.68f, 0.14f) // Beacon / Marker (amber)
        3 -> Triple(1.0f, 0.92f, 0.52f) // Fog / Auxiliary Spot
        4 -> Triple(1.0f, 0.72f, 0.18f) // Amber marker / flasher
        5 -> Triple(0.95f, 0.97f, 1.0f) // Reverse / White rear
        else -> Triple(1.0f, 0.92f, 0.75f)
      }
  }
}

/** Matches `VEHICLE.H::ESlipDiffType` (0=Locked, 1=Open, 2=Limited) and `SIM.C::deltaTorqueTrans`. */
enum class SlipDiffType(val code: Int, val label: String, val shortLabel: String) {
  SPOOL(0, "0: Locked / Spool", "Spool"),
  OPEN(1, "1: Open", "Open"),
  LIMITED_SLIP(2, "2: Limited Slip", "LSD"),
  SELECTABLE(3, "3: Selectable", "Select"),
  BRAKE_TRACTION_CONTROL(4, "4: Open + Brake TCS", "TCS");

  companion object {
    fun fromCode(code: Int?): SlipDiffType = entries.firstOrNull { it.code == code } ?: OPEN
  }
}

enum class TransferCaseType(val code: Int, val label: String, val shortLabel: String) {
  PART_TIME_4WD(0, "0: Part-Time 2WD/4WD", "2WD/4WD"),
  TWO_WD(1, "1: 2WD", "2WD"),
  FULL_TIME_4WD(2, "2: Full-Time 4WD", "FT 4WD"),
  AWD_LSD(3, "3: AWD (F/R Limited Slip)", "AWD");

  val supportsSelectable4wd: Boolean get() = this == PART_TIME_4WD
  val supportsFourWheelDrive: Boolean get() = this != TWO_WD

  companion object {
    fun fromCode(code: Int?): TransferCaseType = entries.firstOrNull { it.code == code } ?: PART_TIME_4WD
  }
}

enum class EngineAspiration(val code: Int, val label: String, val shortLabel: String) {
  NATURALLY_ASPIRATED(0, "0: N/A", "N/A"),
  TURBOCHARGED(1, "1: Turbo", "Turbo"),
  SUPERCHARGED(2, "2: Supercharged", "Supercharged");

  companion object {
    fun fromCode(code: Int?): EngineAspiration = entries.firstOrNull { it.code == code } ?: NATURALLY_ASPIRATED
  }
}

data class EvoTruckSpec(
  val name: String,
  val make: String = "",
  val model: String = "",
  val truckClass: String = "",
  val year: String = "",
  val cost: Int? = null,
  val quickClass: Int? = null,
  val horsepower: Float? = null,
  val torque: Float? = null,
  val dryWeight: Float? = null,
  val lengthFt: Float = 14.8f,
  val widthFt: Float = 5.8f,
  val heightFt: Float = 5.8f,
  val wheelbaseFt: Float = 8.7f,
  val frontTrackFt: Float = 5.0f,
  val rearTrackFt: Float = 5.0f,
  val truckAccelerationRating: Float? = null,
  val truckTopSpeedHint: Float? = null,
  val truckHandlingRating: Float? = null,
  val driveTypeCode: Int = 1,
  val transferCaseType: TransferCaseType = TransferCaseType.PART_TIME_4WD,
  val frontSlipDiffType: SlipDiffType = SlipDiffType.OPEN,
  val rearSlipDiffType: SlipDiffType = SlipDiffType.OPEN,
  val aspiration: EngineAspiration = EngineAspiration.NATURALLY_ASPIRATED,
  val dragCoeff: Float = 0.40f,
  val steeringScaler: Float = 0.45f,
  val maxBrakeForcePct: Float = 1.0f,
  val frontTorquePct: Float = 0.45f,
  val rearTorquePct: Float = 0.55f,
  val frontSpringRate: Float = 1050f,
  val rearSpringRate: Float = 1120f,
  val maxCompressionFt: Float = 1.25f,
  val frontMaxCompressionFt: Float = 1.25f,
  val rearMaxCompressionFt: Float = 1.25f,
  val frontMaxAngleRad: Float = 0.50f,
  val rearMaxAngleRad: Float = 0.50f,
  val frontRightSpringArm: Float = 5.0f,
  val frontLeftSpringArm: Float = -5.0f,
  val rearRightSpringArm: Float = 5.0f,
  val rearLeftSpringArm: Float = -5.0f,
  val tireCorneringGrip: Float = 1.75f,
  val frontRightTireCF: Float = 1.75f,
  val frontLeftTireCF: Float = 1.75f,
  val rearRightTireCF: Float = 1.75f,
  val rearLeftTireCF: Float = 1.75f,
  val frontAxleBias: Float = 1.0f,
  val rearAxleBias: Float = 1.0f,
  val drivetrainPctLoss: Float = 0.0f,
  val engineFrictionCf: Float = 0.0f,
  val redlineTimer: Float = 30.0f,
  val fuelWeightLbs: Float = 0.0f,
  val gearRatios: List<Float> = emptyList(),
  val gearInertias: List<Float> = emptyList(),
  val finalDriveRatio: Float = 4.10f,
  val axleRatio: Float = 1.0f,
  val lowRangeRatio: Float = 2.12f,
  val maxHpRpm: Float = 4800f,
  val maxTorqueRpm: Float = 2800f,
  val redlineRpm: Float = 5600f,
  val upshiftRpm: Float = 4600f,
  val downshiftRpm: Float = 2000f,
  val torqueTable: List<Float> = emptyList(),
  val modelRef: String?,
  val tireModelRef: String?,
  val axleModelRef: String? = null,
  val shockTextureRef: String? = null,
  val barTextureRef: String? = null,
  val wheelMounts: List<TruckWheelMount> = emptyList(),
  val stockParts: List<String> = emptyList(),
  val paintColors: List<TruckPaintColor> = emptyList(),
  val collisionPoints: List<Vec3> = emptyList(),
  val frontSuspType: SuspensionType = SuspensionType.INDEPENDENT,
  val rearSuspType: SuspensionType = SuspensionType.INDEPENDENT,
  val frontSuspSpringType: SpringType = SpringType.COIL_OVER_SHOCK,
  val rearSuspSpringType: SpringType = SpringType.COIL_OVER_SHOCK,
  val ixx: Float = 2500f,
  val iyy: Float = 2500f,
  val izz: Float = 3750f,
  val refAreaSideSqFt: Float = 125f,
  val refAreaPlanformSqFt: Float = 150f,
  val refAreaFrontalSqFt: Float = 75f,
  val liftCoeffCL: Float = 1.5f,
  val sideForceCoeffCY: Float = 5.0f,
  val clp: Float = -0.2f,
  val cmq: Float = -0.2f,
  val cnr: Float = -0.4f,
  val cgModifier: Vec3 = Vec3(0f, 0f, 0f),
  val brakeBalance: Float = 0.5f,
  val axlebarOffset: Vec3 = Vec3(0f, 0f, 0f),
  val driveshaftPos: Vec3 = Vec3(0f, 0f, 0f),
  val driverHeadPos: Vec3? = null,
  val whipAntennaPos: Vec3? = null,
  val lights: List<TruckLightDef> = emptyList(),
  val specs: List<Pair<String, String>>,
)

enum class SuspensionType(val code: Int, val label: String) {
  INDEPENDENT(0, "0: Independent"),
  LIVE_AXLE(1, "1: Live Axle"),
  LIVE_AXLE_NO_MODEL(2, "2: Live Axle (No Model)");

  companion object {
    fun fromCode(code: Int?): SuspensionType = entries.firstOrNull { it.code == code } ?: INDEPENDENT
  }
}

enum class SpringType(val code: Int, val label: String) {
  COIL_OVER_SHOCK(0, "0: Coil + Shock"),
  TORSION_BAR_SHOCK_ONLY(1, "1: Torsion (Shock)"),
  LEAF_SPRING(2, "2: Leaf Spring"),
  NONE(3, "3: No Spring/Shock");

  companion object {
    fun fromCode(code: Int?): SpringType = entries.firstOrNull { it.code == code } ?: COIL_OVER_SHOCK
  }
}

enum class TruckDetailLevel(
  val label: String,
  val tireSuffixCode: String,
  val usesLowDetailBody: Boolean,
) {
  HIGH("High", "16", false),
  MEDIUM("Med", "12", true),
  LOW("Low", "08", true),
}

enum class RawPixelFormat(val label: String) {
  INDEXED_8("8-bit Indexed (.RAW + .ACT)"),
  GRAYSCALE_8("8-bit Grayscale / Heightmap"),
  RGB_565("16-bit RGB565"),
  RGB_888("24-bit Uncompressed RGB"),
  RGBA_8888("32-bit Uncompressed RGBA"),
  HEIGHTMAP_16("16-bit Heightmap (LE)"),
}

data class DecodedTexture(
  val name: String,
  val formatLabel: String,
  val width: Int,
  val height: Int,
  val argbPixels: IntArray,
  val hasPalette: Boolean,
  val paletteName: String?,
  val paletteColors: IntArray?,
  val opaName: String? = null,
  val hasAlphaChannel: Boolean = false,
  val appliedPaintRgb: Triple<Int, Int, Int>? = null,
)

data class DecodedAudio(
  val name: String,
  val formatLabel: String,
  val sampleRate: Int,
  val channels: Int,
  val bitsPerSample: Int,
  val pcmData: ByteArray,
  val isWav: Boolean,
  val durationSec: Float,
  val waveformPeaks: FloatArray,
)

enum class PodFormat(val label: String) {
  POD1("POD1 (TRI Legacy)"),
  POD2("POD2 (4x4 Evolution 1)"),
  POD3("POD3 (4x4 Evolution 2)"),
  POD5("POD5 (TRI Extended)"),
  EPD("EPD (TRI Dev Archive)"),
}

data class PodEntry(
  val name: String,
  val size: Long,
  val offset: Long,
  val timestamp: Long,
  val checksum: Long = 0L,
)

data class PodArchive(
  val name: String,
  val format: PodFormat,
  val magic: String,
  val description: String,
  val author: String = "",
  val copyright: String = "",
  val revision: Int = 0,
  val priority: Int = 0,
  val dirOffset: Long = 0L,
  val entries: List<PodEntry>,
) {
  val totalPayloadBytes: Long
    get() = entries.sumOf { it.size }
}

data class MountedPodInfo(
  val id: String,
  val archive: PodArchive,
  val sourceLabel: String,
  val totalFileBytes: Long,
)

sealed interface PrereqExpr {
  data class PartRef(val code: String) : PrereqExpr

  data class And(val terms: List<PrereqExpr>) : PrereqExpr

  data class Or(val terms: List<PrereqExpr>) : PrereqExpr
}

data class EvoAddonPart(
  val id: String,
  val displayName: String,
  val category: String,
  val cost: Int? = null,
  val tier: Int? = null,
  val description: String = "",
  val notes: String = "",
  val models: List<String> = emptyList(),
  val prerequisites: List<String> = emptyList(),
  val rawPrerequisiteExpr: String = "",
  val prerequisiteExpr: PrereqExpr? = null,
  val incompatibles: List<String> = emptyList(),
  val incompatibleTrucks: List<String> = emptyList(),
  val statModifiers: List<Pair<String, String>> = emptyList(),
  val compatibilityHint: String? = null,
)

data class EvoPartsCatalog(
  val sourceFileName: String,
  val sourcePath: String,
  val formatLabel: String,
  val parts: List<EvoAddonPart>,
  val categories: List<String>,
  val locFileName: String? = null,
  val rawNotes: String = "",
)

enum class SkyboxProjection(val label: String) {
  CUBE("Cube"),
  CYLINDER("Cylinder"),
  SPHERE("Sphere"),
}

enum class TimeOfDay(
  val label: String,
  val skyTextureName: String,
  val ambientIntensity: Float,
  val diffuseIntensity: Float,
  val sunColorRgb: Triple<Float, Float, Float>,
  val skyTintRgb: Triple<Float, Float, Float>,
  val baseFogColorRgb: Triple<Float, Float, Float>,
) {
  DAWN(
    label = "Dawn",
    skyTextureName = "dusksky.raw",
    ambientIntensity = 0.28f,
    diffuseIntensity = 0.44f,
    sunColorRgb = Triple(1.0f, 0.70f, 0.50f),
    skyTintRgb = Triple(1.0f, 0.78f, 0.72f),
    baseFogColorRgb = Triple(0.58f, 0.44f, 0.48f),
  ),
  DAY(
    label = "Day",
    skyTextureName = "Cloudsky.raw",
    ambientIntensity = 0.42f,
    diffuseIntensity = 0.68f,
    sunColorRgb = Triple(1.0f, 0.98f, 0.94f),
    skyTintRgb = Triple(1.0f, 1.0f, 1.0f),
    baseFogColorRgb = Triple(0.68f, 0.76f, 0.86f),
  ),
  DUSK(
    label = "Dusk",
    skyTextureName = "dusksky.raw",
    ambientIntensity = 0.24f,
    diffuseIntensity = 0.40f,
    sunColorRgb = Triple(1.0f, 0.56f, 0.34f),
    skyTintRgb = Triple(0.96f, 0.74f, 0.78f),
    baseFogColorRgb = Triple(0.42f, 0.28f, 0.36f),
  ),
  NIGHT(
    label = "Night",
    skyTextureName = "nitesky.raw",
    ambientIntensity = 0.11f,
    diffuseIntensity = 0.18f,
    sunColorRgb = Triple(0.52f, 0.62f, 0.88f),
    skyTintRgb = Triple(0.46f, 0.52f, 0.72f),
    baseFogColorRgb = Triple(0.06f, 0.08f, 0.14f),
  ),
  PITCH_BLACK(
    label = "Pitch Black",
    skyTextureName = "nitesky.raw",
    ambientIntensity = 0.015f,
    diffuseIntensity = 0.02f,
    sunColorRgb = Triple(0.14f, 0.16f, 0.22f),
    skyTintRgb = Triple(0.04f, 0.04f, 0.06f),
    baseFogColorRgb = Triple(0.008f, 0.008f, 0.012f),
  ),
}

enum class WeatherType(
  val label: String,
  val fogStartUnits: Float,
  val fogEndUnits: Float,
  val disablesDistantMesh: Boolean,
  val skyTextureOverride: String?,
  val summaryBadge: String,
) {
  CLEAR(
    label = "Clear",
    fogStartUnits = 70f,
    fogEndUnits = 80f,
    disablesDistantMesh = false,
    skyTextureOverride = null,
    summaryBadge = "70–80 pts",
  ),
  FOG(
    label = "Fog",
    fogStartUnits = 10f,
    fogEndUnits = 20f,
    disablesDistantMesh = true,
    skyTextureOverride = "defsky.raw",
    summaryBadge = "10–20 pts • No Far Mesh",
  ),
  DENSE_FOG(
    label = "Dense Fog",
    fogStartUnits = 0f,
    fogEndUnits = 10f,
    disablesDistantMesh = true,
    skyTextureOverride = "defsky.raw",
    summaryBadge = "0–10 pts • No Far Mesh",
  ),
  RAIN(
    label = "Rain",
    fogStartUnits = 10f,
    fogEndUnits = 20f,
    disablesDistantMesh = true,
    skyTextureOverride = "rainsky.raw",
    summaryBadge = "10–20 pts + rain4.wav",
  ),
  SNOW(
    label = "Snow",
    fogStartUnits = 10f,
    fogEndUnits = 20f,
    disablesDistantMesh = true,
    skyTextureOverride = "rainsky.raw",
    summaryBadge = "10–20 pts + Frozen Water",
  ),
}

object WeatherSpriteUvs {
  fun rainDropU(useRightHalf: Boolean): Pair<Float, Float> =
    if (useRightHalf) 0.5f to 1.0f else 0.0f to 0.5f

  fun rainSplashU(frameIndex: Int): Pair<Float, Float> =
    if ((frameIndex and 1) == 0) 0.0f to 0.5f else 0.5f to 1.0f

  /** Returns (u0, v0, u1, v1) for one of 16 snowflake sprites inside snowflke.raw. */
  fun snowFlakeUvRect(spriteIndex: Int, texWidth: Int = 256, texHeight: Int = 256): FloatArray {
    val idx = ((spriteIndex % 16) + 16) % 16
    return when {
      texWidth >= texHeight * 8 -> {
        val stepU = 1f / 16f
        val u0 = idx * stepU
        floatArrayOf(u0, 0f, u0 + stepU, 1f)
      }
      texHeight >= texWidth * 8 -> {
        val stepV = 1f / 16f
        val v0 = idx * stepV
        floatArrayOf(0f, v0, 1f, v0 + stepV)
      }
      else -> {
        val col = idx % 4
        val row = idx / 4
        val u0 = col * 0.25f
        val v0 = row * 0.25f
        floatArrayOf(u0, v0, u0 + 0.25f, v0 + 0.25f)
      }
    }
  }
}


