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
  data class BundledAsset(val assetPath: String) : AssetSource

  data class DocumentUri(val uriString: String) : AssetSource

  data class LocalFile(val filePath: String) : AssetSource

  data class PodEntrySource(
    val podUriString: String?,
    val podAssetPath: String?,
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
  val isDemo: Boolean = false,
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

data class EvoSubMesh(
  val name: String,
  val textureName: String?,
  val vertices: List<EvoVertex>,
  val faces: List<EvoFace>,
  val solidColorRgb: Triple<Float, Float, Float>? = null,
  val animationFrames: List<List<EvoVertex>> = emptyList(),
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

data class TrackWaypoint(
  val index: Int,
  val x: Float,
  val y: Float,
  val z: Float,
)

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
)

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
  val axlebarOffset: Vec3 = Vec3(0f, 0f, 0f),
  val driveshaftPos: Vec3 = Vec3(0f, 0f, 0f),
  val driverHeadPos: Vec3? = null,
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

