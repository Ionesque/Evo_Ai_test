package com.example.data

import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import android.provider.OpenableColumns
import com.example.io.DataSourceFactory
import com.example.io.PodArchiveReader
import com.example.model.AssetSource
import com.example.model.DecodedAudio
import com.example.model.DecodedTexture
import com.example.model.EvoAssetItem
import com.example.model.EvoAssetType
import com.example.model.EvoModel3D
import com.example.model.EvoPartsCatalog
import com.example.model.EvoSubMesh
import com.example.model.EvoTrackData
import com.example.model.EvoTruckSpec
import com.example.model.EvoVertex
import com.example.model.EvoFace
import com.example.model.MountedPodInfo
import com.example.model.RawPixelFormat
import com.example.model.SpringType
import com.example.model.SuspensionType
import com.example.model.TimeOfDay
import com.example.model.TrackPropAssets
import com.example.model.TruckDetailLevel
import com.example.model.Vec3
import com.example.model.WeatherType
import com.example.parser.BinModelParser
import com.example.parser.SmfModelParser
import com.example.parser.TrackAndTruckParser
import com.example.parser.UncompressedAudioParser
import com.example.parser.UncompressedImageDecoder
import kotlin.math.cos
import kotlin.math.sin
import java.io.File
import java.io.InputStream
import java.io.OutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

data class LoadedWorkspace(
  val items: List<EvoAssetItem>,
  val mountedPods: List<MountedPodInfo>,
)

data class ExtractionResult(
  val extractedCount: Int,
  val totalBytes: Long,
  val failedNames: List<String>,
)

data class TruckAssemblyResult(
  val spec: EvoTruckSpec,
  val model: EvoModel3D,
  val unrestrictedModel: EvoModel3D = model,
  val texturesByName: Map<String, DecodedTexture>,
  val primaryTexture: DecodedTexture?,
  val detailLevel: TruckDetailLevel,
  val activeFrontSuspType: SuspensionType,
  val activeRearSuspType: SuspensionType,
  val activeFrontSpringType: SpringType,
  val activeRearSpringType: SpringType,
  val frontAxleSourceLabel: String,
  val rearAxleSourceLabel: String,
  val bodyAssetFound: Boolean,
  val leftTireAssetFound: Boolean,
  val rightTireAssetFound: Boolean,
  val resolvedBodyName: String?,
  val resolvedLeftTireName: String?,
  val resolvedRightTireName: String?,
  val driverPartsFound: List<String> = emptyList(),
  val partsResolution: TruckPartsResolution? = null,
) {
  val tireAssetFound: Boolean
    get() = leftTireAssetFound || rightTireAssetFound

  val resolvedTireName: String?
    get() =
      listOfNotNull(resolvedLeftTireName, resolvedRightTireName)
        .distinct()
        .takeIf { it.isNotEmpty() }
        ?.joinToString(" / ")

  val fogLightsInstalled: Boolean
    get() =
      partsResolution?.isPartEquipped("FogLights")
        ?: spec.stockParts.any { it.equals("FogLights", ignoreCase = true) }

  val drivingLightsInstalled: Boolean
    get() =
      partsResolution?.isPartEquipped("DrivingLights")
        ?: spec.stockParts.any { it.equals("DrivingLights", ignoreCase = true) }
}

class EvoContentRepository(private val context: Context) {

  suspend fun loadBundledDemoAssets(): LoadedWorkspace =
    withContext(Dispatchers.IO) {
      val root = "sample_evo"
      val fileNames = context.assets.list(root)?.sorted().orEmpty()
      val items = mutableListOf<EvoAssetItem>()
      val mountedPods = mutableListOf<MountedPodInfo>()

      for (name in fileNames) {
        val assetPath = "$root/$name"
        val ext = name.substringAfterLast('.', "").lowercase()
        val type = classifyExtension(ext, name)
        val size =
          DataSourceFactory.openBundledAsset(context, assetPath).use { src ->
            if (type == EvoAssetType.ARCHIVE_POD) {
              val archive = PodArchiveReader.parseArchive(name, src)
              if (archive != null) {
                mountedPods +=
                  MountedPodInfo(
                    id = "demo_pod:$assetPath",
                    archive = archive,
                    sourceLabel = "Heritage Demo/$name",
                    totalFileBytes = src.size,
                  )
                for (entry in archive.entries) {
                  val entryName = entry.name.substringAfterLast('/')
                  val entryExt = entryName.substringAfterLast('.', "").lowercase()
                  items +=
                    EvoAssetItem(
                      id = "demo_pod:$assetPath:${entry.name}",
                      name = entryName,
                      relativePath = "$name/${entry.name}",
                      extension = entryExt,
                      type = classifyExtension(entryExt, entryName),
                      sizeBytes = entry.size,
                      source =
                        AssetSource.PodEntrySource(
                          podUriString = null,
                          podAssetPath = assetPath,
                          entryName = entry.name,
                          offset = entry.offset,
                          size = entry.size,
                        ),
                      isDemo = true,
                    )
                }
              }
            }
            src.size
          }

        items +=
          EvoAssetItem(
            id = "demo:$assetPath",
            name = name,
            relativePath = "Heritage Demo/$name",
            extension = ext,
            type = type,
            sizeBytes = size,
            source = AssetSource.BundledAsset(assetPath),
            isDemo = true,
          )
      }
      LoadedWorkspace(items = items, mountedPods = mountedPods)
    }

  suspend fun scanTreeUri(treeUri: Uri): LoadedWorkspace =
    withContext(Dispatchers.IO) {
      val items = mutableListOf<EvoAssetItem>()
      val mountedPods = mutableListOf<MountedPodInfo>()
      val rootDocId = DocumentsContract.getTreeDocumentId(treeUri)
      traverseDocumentTree(treeUri, rootDocId, "", depth = 0, out = items, outPods = mountedPods)
      LoadedWorkspace(items = items, mountedPods = mountedPods)
    }

  suspend fun importDocumentUris(uris: List<Uri>): LoadedWorkspace =
    withContext(Dispatchers.IO) {
      val items = mutableListOf<EvoAssetItem>()
      val mountedPods = mutableListOf<MountedPodInfo>()
      for (uri in uris) {
        val (name, size) = queryDisplayNameAndSize(uri)
        val ext = name.substringAfterLast('.', "").lowercase()
        val type = classifyExtension(ext, name)
        val docSource = AssetSource.DocumentUri(uri.toString())
        items +=
          EvoAssetItem(
            id = "doc:${uri}:${name}",
            name = name,
            relativePath = name,
            extension = ext,
            type = type,
            sizeBytes = size,
            source = docSource,
            isDemo = false,
          )
        if (type == EvoAssetType.ARCHIVE_POD) {
          mountPodUri(
            uri = uri,
            name = name,
            relPath = name,
            knownSize = size,
            isDemo = false,
            outItems = items,
            outPods = mountedPods,
          )
        } else if (ext == "zip") {
          mountZipUri(
            uri = uri,
            zipName = name,
            outItems = items,
            outPods = mountedPods,
          )
        }
      }
      LoadedWorkspace(items = items, mountedPods = mountedPods)
    }

  private fun traverseDocumentTree(
    treeUri: Uri,
    docId: String,
    prefix: String,
    depth: Int,
    out: MutableList<EvoAssetItem>,
    outPods: MutableList<MountedPodInfo>,
  ) {
    if (depth > 5 || out.size > 5000) return
    val childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(treeUri, docId)
    val projection =
      arrayOf(
        DocumentsContract.Document.COLUMN_DOCUMENT_ID,
        DocumentsContract.Document.COLUMN_DISPLAY_NAME,
        DocumentsContract.Document.COLUMN_MIME_TYPE,
        DocumentsContract.Document.COLUMN_SIZE,
      )

    context.contentResolver.query(childrenUri, projection, null, null, null)?.use { cursor ->
      val idCol = cursor.getColumnIndexOrThrow(DocumentsContract.Document.COLUMN_DOCUMENT_ID)
      val nameCol = cursor.getColumnIndexOrThrow(DocumentsContract.Document.COLUMN_DISPLAY_NAME)
      val mimeCol = cursor.getColumnIndexOrThrow(DocumentsContract.Document.COLUMN_MIME_TYPE)
      val sizeCol = cursor.getColumnIndexOrThrow(DocumentsContract.Document.COLUMN_SIZE)

      while (cursor.moveToNext() && out.size <= 5000) {
        val childId = cursor.getString(idCol) ?: continue
        val name = cursor.getString(nameCol) ?: continue
        val mime = cursor.getString(mimeCol) ?: ""
        val size = cursor.getLong(sizeCol)
        val relPath = if (prefix.isEmpty()) name else "$prefix/$name"

        if (mime == DocumentsContract.Document.MIME_TYPE_DIR) {
          traverseDocumentTree(treeUri, childId, relPath, depth + 1, out, outPods)
        } else {
          val ext = name.substringAfterLast('.', "").lowercase()
          val type = classifyExtension(ext, name)
          val docUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, childId)
          val docSource = AssetSource.DocumentUri(docUri.toString())
          out +=
            EvoAssetItem(
              id = "tree:$docUri",
              name = name,
              relativePath = relPath,
              extension = ext,
              type = type,
              sizeBytes = size,
              source = docSource,
              isDemo = false,
            )

          if (type == EvoAssetType.ARCHIVE_POD && size >= 84L) {
            mountPodUri(
              uri = docUri,
              name = name,
              relPath = relPath,
              knownSize = size,
              isDemo = false,
              outItems = out,
              outPods = outPods,
            )
          } else if (ext == "zip") {
            mountZipUri(
              uri = docUri,
              zipName = relPath,
              outItems = out,
              outPods = outPods,
            )
          }
        }
      }
    }
  }

  private fun mountPodUri(
    uri: Uri,
    name: String,
    relPath: String,
    knownSize: Long,
    isDemo: Boolean,
    outItems: MutableList<EvoAssetItem>,
    outPods: MutableList<MountedPodInfo>,
  ) {
    DataSourceFactory.openUri(context, uri, knownSize).use { source ->
      val archive = PodArchiveReader.parseArchive(name, source) ?: return
      outPods +=
        MountedPodInfo(
          id = "pod:$uri",
          archive = archive,
          sourceLabel = relPath,
          totalFileBytes = source.size,
        )
      for (entry in archive.entries) {
        val entryName = entry.name.substringAfterLast('/')
        val entryExt = entryName.substringAfterLast('.', "").lowercase()
        outItems +=
          EvoAssetItem(
            id = "pod:$uri:${entry.name}",
            name = entryName,
            relativePath = "$relPath/${entry.name}",
            extension = entryExt,
            type = classifyExtension(entryExt, entryName),
            sizeBytes = entry.size,
            source =
              AssetSource.PodEntrySource(
                podUriString = uri.toString(),
                podAssetPath = null,
                entryName = entry.name,
                offset = entry.offset,
                size = entry.size,
              ),
            isDemo = isDemo,
          )
      }
    }
  }

  private fun mountZipUri(
    uri: Uri,
    zipName: String,
    outItems: MutableList<EvoAssetItem>,
    outPods: MutableList<MountedPodInfo>,
  ) {
    val stream = context.contentResolver.openInputStream(uri) ?: return
    val cacheKey = (uri.toString().hashCode() and 0x7FFFFFFF).toString(16)
    stream.use { input ->
      mountZipStream(input, zipName, cacheKey, outItems, outPods)
    }
  }

  fun mountZipStream(
    inputStream: InputStream,
    zipName: String,
    cacheKey: String,
    outItems: MutableList<EvoAssetItem>,
    outPods: MutableList<MountedPodInfo>,
  ) {
    val cacheRoot = File(context.cacheDir, "evo_zip_$cacheKey").apply { mkdirs() }
    val rootCanonical = cacheRoot.canonicalPath
    val buffer = ByteArray(16 * 1024)

    ZipInputStream(inputStream).use { zis ->
      var entry = zis.nextEntry
      while (entry != null) {
        val rawPath = entry.name.replace('\\', '/').trimStart('/')
        if (!entry.isDirectory && rawPath.isNotEmpty() && !rawPath.contains("..")) {
          val destFile = File(cacheRoot, rawPath)
          if (destFile.canonicalPath.startsWith(rootCanonical + File.separator)) {
            destFile.parentFile?.mkdirs()
            destFile.outputStream().use { out ->
              while (true) {
                val n = zis.read(buffer)
                if (n <= 0) break
                out.write(buffer, 0, n)
              }
            }

            val fileName = rawPath.substringAfterLast('/')
            val ext = fileName.substringAfterLast('.', "").lowercase()
            val type = classifyExtension(ext, fileName)
            val fileSize = destFile.length()

            outItems +=
              EvoAssetItem(
                id = "zip:$cacheKey:$rawPath",
                name = fileName,
                relativePath = "$zipName/$rawPath",
                extension = ext,
                type = type,
                sizeBytes = fileSize,
                source = AssetSource.LocalFile(destFile.absolutePath),
                isDemo = false,
              )

            if (type == EvoAssetType.ARCHIVE_POD && fileSize >= 84L) {
              DataSourceFactory.openFile(destFile).use { source ->
                val archive = PodArchiveReader.parseArchive(fileName, source)
                if (archive != null) {
                  outPods +=
                    MountedPodInfo(
                      id = "zip_pod:$cacheKey:$rawPath",
                      archive = archive,
                      sourceLabel = "$zipName/$rawPath",
                      totalFileBytes = source.size,
                    )
                  for (podEntry in archive.entries) {
                    val podEntryName = podEntry.name.substringAfterLast('/')
                    val podEntryExt = podEntryName.substringAfterLast('.', "").lowercase()
                    outItems +=
                      EvoAssetItem(
                        id = "zip_pod:$cacheKey:$rawPath:${podEntry.name}",
                        name = podEntryName,
                        relativePath = "$zipName/$rawPath/${podEntry.name}",
                        extension = podEntryExt,
                        type = classifyExtension(podEntryExt, podEntryName),
                        sizeBytes = podEntry.size,
                        source =
                          AssetSource.PodEntrySource(
                            podUriString = null,
                            podAssetPath = null,
                            cachedPodPath = destFile.absolutePath,
                            entryName = podEntry.name,
                            offset = podEntry.offset,
                            size = podEntry.size,
                          ),
                        isDemo = false,
                      )
                  }
                }
              }
            }
          }
        }
        zis.closeEntry()
        entry = zis.nextEntry
      }
    }
  }

  suspend fun readAssetBytes(source: AssetSource): ByteArray =
    withContext(Dispatchers.IO) {
      when (source) {
        is AssetSource.BundledAsset -> {
          context.assets.open(source.assetPath).use { it.readBytes() }
        }
        is AssetSource.DocumentUri -> {
          context.contentResolver.openInputStream(Uri.parse(source.uriString))?.use { it.readBytes() }
            ?: ByteArray(0)
        }
        is AssetSource.LocalFile -> {
          File(source.filePath).takeIf { it.exists() }?.readBytes() ?: ByteArray(0)
        }
        is AssetSource.PodEntrySource -> {
          val dataSource =
            when {
              source.cachedPodPath != null -> {
                val f = File(source.cachedPodPath)
                if (f.exists()) DataSourceFactory.openFile(f) else null
              }
              source.podAssetPath != null ->
                DataSourceFactory.openBundledAsset(context, source.podAssetPath)
              source.podUriString != null ->
                DataSourceFactory.openUri(
                  context,
                  Uri.parse(source.podUriString),
                  knownSize = source.offset + source.size,
                )
              else -> null
            }
          dataSource?.use { src ->
            val safeSize = source.size.coerceIn(0L, 64L * 1024L * 1024L).toInt()
            src.readAt(source.offset, safeSize)
          } ?: ByteArray(0)
        }
      }
    }

  suspend fun readAssetText(source: AssetSource): String =
    withContext(Dispatchers.IO) {
      readAssetBytes(source).toString(Charsets.UTF_8)
    }

  suspend fun loadModel3D(
    item: EvoAssetItem,
    catalog: List<EvoAssetItem>,
    applyOpa: Boolean = true,
  ): Pair<EvoModel3D, DecodedTexture?> =
    withContext(Dispatchers.IO) {
      val (model, texMap) = loadModel3DWithTextures(item, catalog, applyOpa = applyOpa)
      val primary = texMap.values.firstOrNull()
      model to primary
    }

  suspend fun loadModel3DWithTextures(
    item: EvoAssetItem,
    catalog: List<EvoAssetItem>,
    applyOpa: Boolean = true,
  ): Pair<EvoModel3D, Map<String, DecodedTexture>> =
    withContext(Dispatchers.IO) {
      val rawModel =
        if (item.extension == "bin") {
          val bytes = readAssetBytes(item.source)
          val parsedBin = BinModelParser.parse(item.name, bytes)
          if (parsedBin.subMeshes.isEmpty() && parsedBin.formatLabel.contains("Animated") && parsedBin.textureRefs.isNotEmpty()) {
            val frame0 = findMatchingAsset(parsedBin.textureRefs.first(), item, catalog)
            if (frame0 != null) {
              BinModelParser.parse(frame0.name, readAssetBytes(frame0.source))
            } else {
              parsedBin
            }
          } else {
            parsedBin
          }
        } else {
          SmfModelParser.parse(item.name, readAssetText(item.source))
        }

      val texRefs =
        (rawModel.textureRefs + rawModel.subMeshes.mapNotNull { it.textureName })
          .map { it.trim() }
          .filter { it.isNotEmpty() && !it.equals("null", ignoreCase = true) && !it.equals("null.raw", ignoreCase = true) }
          .distinctBy { it.lowercase() }

      val texMap = LinkedHashMap<String, DecodedTexture>()
      for (ref in texRefs) {
        val texItem = findMatchingAsset(ref, item, catalog) ?: continue
        val decoded = decodeTextureAuto(texItem, catalog, applyOpa = applyOpa) ?: continue
        texMap[ref.lowercase()] = decoded
        texMap[texItem.name.lowercase()] = decoded
      }
      rawModel to texMap
    }

  suspend fun loadTrackData(
    item: EvoAssetItem,
    catalog: List<EvoAssetItem>,
    detailTileTexSize: Int = com.example.model.TerrainGraphicsSettings.DEFAULT_DETAIL_TEX_SIZE,
    onProgress: (Float, String) -> Unit = { _, _ -> },
  ): Pair<EvoTrackData, DecodedTexture?> =
    withContext(Dispatchers.IO) {
      onProgress(0.05f, "Reading track definition (${item.name})")
      val text = readAssetText(item.source)

      // Check if this is a .SIT track or a .LVL track that has a companion .SIT in the workspace
      val sitItem =
        if (item.extension.equals("sit", ignoreCase = true) ||
          com.example.parser.EvoSitTrackParser.isSitFormat(item.name, text)
        ) {
          item
        } else {
          val stem = item.name.substringBeforeLast('.')
          catalog.firstOrNull {
            it.extension.equals("sit", ignoreCase = true) &&
              it.name.substringBeforeLast('.').equals(stem, ignoreCase = true)
          }
        }

      if (sitItem != null) {
        onProgress(0.12f, "Parsing .SIT scene & level references")
        val sitText = if (sitItem.id == item.id) text else readAssetText(sitItem.source)
        val sitInfo = com.example.parser.EvoSitTrackParser.parseSit(sitItem.name, sitText)

        // Resolve companion .LVL from levels/ subfolder (or matching name)
        val lvlRefName = sitInfo.levelFileName ?: "${sitInfo.trackStem}.lvl"
        val lvlItem =
          findTrackCompanion(lvlRefName, listOf("levels", "level"), sitItem, catalog)
        val lvlRefs =
          lvlItem?.let {
            runCatching { com.example.parser.EvoSitTrackParser.parseLvl(readAssetText(it.source)) }.getOrNull()
          }

        val descRef = sitInfo.descriptionFileName ?: lvlRefs?.descriptionFileName
        val descText =
          descRef?.let { ref ->
            findTrackCompanion(ref, listOf("world", "levels", "data"), sitItem, catalog)
              ?.let { runCatching { readAssetText(it.source) }.getOrNull() }
          }

        val rawRef = lvlRefs?.heightmapRawName ?: "${sitInfo.trackStem}.raw"
        val clrRef = lvlRefs?.clrFileName ?: "${sitInfo.trackStem}.clr"
        val texRef = lvlRefs?.texListName ?: "${sitInfo.trackStem}.tex"
        val sdwRef = "${sitInfo.trackStem}.sdw"

        onProgress(0.24f, "Loading terrain heightmap & tile tables")
        val rawBytes =
          findTrackCompanion(rawRef, listOf("data"), sitItem, catalog)
            ?.let { runCatching { readAssetBytes(it.source) }.getOrNull() }
        val clrBytes =
          findTrackCompanion(clrRef, listOf("data"), sitItem, catalog)
            ?.let { runCatching { readAssetBytes(it.source) }.getOrNull() }
        val sdwBytes =
          findTrackCompanion(sdwRef, listOf("data"), sitItem, catalog)
            ?.let { runCatching { readAssetBytes(it.source) }.getOrNull() }
        val texTable =
          findTrackCompanion(texRef, listOf("data"), sitItem, catalog)?.let {
            runCatching { com.example.parser.EvoSitTrackParser.parseTexTable(readAssetText(it.source)) }.getOrNull()
          }

        onProgress(0.36f, "Building 256×256 terrain grid")
        val baseTrack =
          com.example.parser.EvoSitTrackParser.buildEvoTrackData(
            sitFileName = sitItem.name,
            sitInfo = sitInfo,
            lvlRefs = lvlRefs,
            descriptionText = descText,
            rawBytes = rawBytes,
            clrBytes = clrBytes,
            sdwBytes = sdwBytes,
            texTable = texTable,
          )

        val atlasRes =
          runCatching {
            buildTrackTileAtlas(baseTrack, sitItem, catalog, detailTileTexSize) { p ->
              onProgress(0.40f + p * 0.60f, "Baking terrain tile atlas (${(p * 100).toInt()}%)")
            }
          }.getOrNull()
        val finalTrack =
          if (atlasRes != null) {
            baseTrack.copy(
              atlasColumns = atlasRes.cols,
              atlasRows = atlasRes.rows,
              atlasTileToSlot = atlasRes.tileToSlot,
              loadedTileTextureCount = atlasRes.loadedCount,
            )
          } else {
            baseTrack
          }
        onProgress(1f, "Terrain data ready")
        return@withContext finalTrack to atlasRes?.atlasTexture
      }

      // Fallback for standalone legacy key=value .LVL files (e.g. bundled canyon_run.lvl demo)
      onProgress(0.35f, "Parsing legacy level terrain")
      val initialTrack = TrackAndTruckParser.parseTrack(item.name, text, null)
      val hmBytes =
        initialTrack.heightmapName?.let { hmRef ->
          findMatchingAsset(hmRef, item, catalog)?.let { runCatching { readAssetBytes(it.source) }.getOrNull() }
        }
      onProgress(0.70f, "Decoding ground texture")
      val finalTrack =
        if (hmBytes != null) {
          TrackAndTruckParser.parseTrack(item.name, text, hmBytes)
        } else {
          initialTrack
        }
      val groundTex =
        finalTrack.groundTextureName?.let { texRef ->
          findMatchingAsset(texRef, item, catalog)?.let {
            runCatching { decodeTextureAuto(it, catalog) }.getOrNull()
          }
        }
      onProgress(1f, "Terrain data ready")
      finalTrack to groundTex
    }

  suspend fun loadTrackPropAssets(
    track: EvoTrackData,
    originItem: EvoAssetItem,
    catalog: List<EvoAssetItem>,
    onProgress: (Float, String) -> Unit = { _, _ -> },
  ): TrackPropAssets =
    withContext(Dispatchers.IO) {
      val uniqueNames =
        track.placedObjects
          .map { it.modelName.trim() }
          .filter { it.isNotEmpty() && !it.equals("null", ignoreCase = true) && !it.equals("none", ignoreCase = true) }
          .distinctBy { it.lowercase() }
      if (uniqueNames.isEmpty()) {
        onProgress(1f, "No scenery models")
        return@withContext TrackPropAssets()
      }

      val modelsByName = LinkedHashMap<String, EvoModel3D>()
      val texturesByName = LinkedHashMap<String, DecodedTexture>()
      val texDecodedByAssetId = HashMap<String, DecodedTexture>()
      val total = uniqueNames.size

      uniqueNames.forEachIndexed { idx, refName ->
        val lowerRef = refName.lowercase()
        val modelItem =
          findTrackCompanion(refName, listOf("models", "model"), originItem, catalog)
            ?.takeIf { it.type == EvoAssetType.MODEL_3D }
            ?: findModelAssetByBaseOrRef(refName, originItem, catalog)
        if (modelItem != null) {
          val parsed = runCatching { parseModelAsset(modelItem) }.getOrNull()
          if (parsed != null && parsed.subMeshes.isNotEmpty()) {
            modelsByName[lowerRef] = parsed
            val texRefs =
              (parsed.textureRefs + parsed.subMeshes.mapNotNull { it.textureName })
                .map { it.trim() }
                .filter { it.isNotEmpty() && !it.equals("null", ignoreCase = true) && !it.equals("null.raw", ignoreCase = true) }
                .distinctBy { it.lowercase() }

            for (texRef in texRefs) {
              val lowerTex = texRef.lowercase()
              if (texturesByName.containsKey(lowerTex)) continue
              val texItem = findTrackCompanion(texRef, listOf("art", "textures"), modelItem, catalog) ?: continue
              val decoded =
                texDecodedByAssetId[texItem.id]
                  ?: runCatching { decodeTextureAuto(texItem, catalog, applyOpa = true) }.getOrNull()?.also {
                    texDecodedByAssetId[texItem.id] = it
                  }
                  ?: continue
              texturesByName[lowerTex] = decoded
              texturesByName[texItem.name.lowercase()] = decoded
            }
          }
        }
        onProgress((idx + 1).toFloat() / total.toFloat(), "Loading track props (${idx + 1}/$total)")
      }

      TrackPropAssets(
        modelsByName = modelsByName,
        texturesByName = texturesByName,
      )
    }

  private data class TrackAtlasResult(
    val atlasTexture: DecodedTexture,
    val cols: Int,
    val rows: Int,
    val tileToSlot: Map<Int, Int>,
    val loadedCount: Int,
  )

  suspend fun rebuildTrackDetailAtlas(
    track: EvoTrackData,
    originItem: EvoAssetItem,
    catalog: List<EvoAssetItem>,
    detailTileTexSize: Int,
  ): Pair<EvoTrackData, DecodedTexture?> =
    withContext(Dispatchers.IO) {
      val atlasRes = buildTrackTileAtlas(track, originItem, catalog, detailTileTexSize)
      if (atlasRes != null) {
        track.copy(
          atlasColumns = atlasRes.cols,
          atlasRows = atlasRes.rows,
          atlasTileToSlot = atlasRes.tileToSlot,
          loadedTileTextureCount = atlasRes.loadedCount,
        ) to atlasRes.atlasTexture
      } else {
        track to null
      }
    }

  private suspend fun buildTrackTileAtlas(
    track: EvoTrackData,
    originItem: EvoAssetItem,
    catalog: List<EvoAssetItem>,
    requestedTilePx: Int = com.example.model.TerrainGraphicsSettings.DEFAULT_DETAIL_TEX_SIZE,
    onProgress: (Float) -> Unit = {},
  ): TrackAtlasResult? {
    val terrain = track.terrainData ?: return null
    if (terrain.texEntries.isEmpty()) return null

    // Find available tile texture assets from ART/ (preferring exact subfolder matches)
    val resolvedEntries = mutableListOf<Pair<Int, EvoAssetItem>>()
    for (entry in terrain.texEntries) {
      val asset = findTrackCompanion(entry.fileName, listOf("art"), originItem, catalog) ?: continue
      resolvedEntries += entry.index to asset
      if (resolvedEntries.size >= 1024) break
    }
    if (resolvedEntries.isEmpty()) return null

    val tilePx =
      com.example.model.TerrainGraphicsSettings.DETAIL_TEX_SIZES.minByOrNull {
        kotlin.math.abs(it - requestedTilePx)
      } ?: com.example.model.TerrainGraphicsSettings.DEFAULT_DETAIL_TEX_SIZE
    val cols = kotlin.math.ceil(kotlin.math.sqrt(resolvedEntries.size.toDouble())).toInt().coerceAtLeast(1)
    val rows = kotlin.math.ceil(resolvedEntries.size.toDouble() / cols).toInt().coerceAtLeast(1)
    val atlasW = cols * tilePx
    val atlasH = rows * tilePx
    val atlasPixels = IntArray(atlasW * atlasH) { 0xFF8A7A68.toInt() }

    val decodedCache = HashMap<String, DecodedTexture?>()
    val tileToSlot = LinkedHashMap<Int, Int>(resolvedEntries.size)
    var slot = 0

    val trackPaletteItem =
      track.paletteFileName?.let { palName ->
        findTrackCompanion(palName, listOf("art", "data", "levels"), originItem, catalog)
      }

    val totalEntries = resolvedEntries.size
    val reportStep = (totalEntries / 16).coerceAtLeast(1)
    resolvedEntries.forEachIndexed { idx, (texIndex, asset) ->
      val tex =
        decodedCache.getOrPut(asset.id) {
          runCatching {
            val direct = decodeTextureAuto(asset, catalog, applyOpa = false)
            if (direct != null && !direct.hasPalette && trackPaletteItem != null) {
              decodeTextureAuto(asset, catalog, overridePaletteItem = trackPaletteItem, applyOpa = false) ?: direct
            } else {
              direct
            }
          }.getOrNull()
        }
      if (tex != null &&
        tex.width > 0 &&
        tex.height > 0 &&
        tex.argbPixels.size >= tex.width * tex.height
      ) {
        val col = slot % cols
        val row = slot / cols
        val dstBaseX = col * tilePx
        val dstBaseY = row * tilePx
        val srcW = tex.width
        val srcH = tex.height
        for (dy in 0 until tilePx) {
          val sy = (dy * srcH) / tilePx
          val srcRowOff = sy * srcW
          val dstRowOff = (dstBaseY + dy) * atlasW + dstBaseX
          for (dx in 0 until tilePx) {
            val sx = (dx * srcW) / tilePx
            atlasPixels[dstRowOff + dx] = tex.argbPixels[srcRowOff + sx] or (0xFF shl 24)
          }
        }
        tileToSlot[texIndex] = slot
        slot++
      }
      if (idx % reportStep == 0 || idx == totalEntries - 1) {
        onProgress((idx + 1).toFloat() / totalEntries.toFloat())
      }
    }

    if (slot == 0) return null
    val atlasTex =
      DecodedTexture(
        name = "${track.trackStem}_atlas (${slot} tiles)",
        formatLabel = "Per-Tile Terrain Atlas (${cols}×${rows} @ ${tilePx}px)",
        width = atlasW,
        height = atlasH,
        argbPixels = atlasPixels,
        hasPalette = false,
        paletteName = null,
        paletteColors = null,
        hasAlphaChannel = false,
      )
    return TrackAtlasResult(
      atlasTexture = atlasTex,
      cols = cols,
      rows = rows,
      tileToSlot = tileToSlot,
      loadedCount = tileToSlot.keys.count { it < terrain.baseTextureCount },
    )
  }

  private fun findTrackCompanion(
    refName: String,
    preferredDirs: List<String>,
    originItem: EvoAssetItem,
    catalog: List<EvoAssetItem>,
  ): EvoAssetItem? {
    val cleanName = refName.replace('\\', '/').trim().substringAfterLast('/')
    if (cleanName.isEmpty()) return null
    val originPod = podContainerPrefix(originItem)

    // 1. Prefer same POD/folder inside one of preferredDirs (e.g. DATA/ZONA.RAW, ART/RKCR1001.RAW)
    for (dir in preferredDirs) {
      val suffix = "/$dir/$cleanName"
      if (originPod != null) {
        catalog.firstOrNull {
          podContainerPrefix(it) == originPod &&
            it.relativePath.replace('\\', '/').endsWith(suffix, ignoreCase = true)
        }?.let { return it }
      }
      catalog.firstOrNull {
        it.relativePath.replace('\\', '/').endsWith(suffix, ignoreCase = true) ||
          it.relativePath.replace('\\', '/').equals("$dir/$cleanName", ignoreCase = true)
      }?.let { return it }
    }

    // 2. Fall back to generic matching (same POD first, then basename)
    return findMatchingAsset(cleanName, originItem, catalog)
  }

  suspend fun loadTruckSpec(item: EvoAssetItem): EvoTruckSpec =
    withContext(Dispatchers.IO) {
      TrackAndTruckParser.parseTruckSpec(item.name, readAssetText(item.source))
    }

  suspend fun loadTruckAssembly(
    truckItem: EvoAssetItem,
    catalog: List<EvoAssetItem>,
    paintIndex: Int = 0,
    applyPaintTint: Boolean = true,
    opaAsPaintMask: Boolean = true,
    detailLevel: TruckDetailLevel = TruckDetailLevel.HIGH,
    frontSuspOverride: SuspensionType? = null,
    rearSuspOverride: SuspensionType? = null,
    frontSpringOverride: SpringType? = null,
    rearSpringOverride: SpringType? = null,
    steeringAngle: Float = 0f,
    partsCatalog: EvoPartsCatalog? = null,
    equippedPartIds: Set<String>? = null,
  ): TruckAssemblyResult =
    withContext(Dispatchers.IO) {
      val spec = TrackAndTruckParser.parseTruckSpec(truckItem.name, readAssetText(truckItem.source))
      val activeFrontSusp = frontSuspOverride ?: spec.frontSuspType
      val activeRearSusp = rearSuspOverride ?: spec.rearSuspType
      val activeFrontSpring = frontSpringOverride ?: spec.frontSuspSpringType
      val activeRearSpring = rearSpringOverride ?: spec.rearSuspSpringType

      val activePaint =
        if (applyPaintTint && spec.paintColors.isNotEmpty()) {
          spec.paintColors.getOrElse(paintIndex) { spec.paintColors.first() }
        } else {
          null
        }

      val bodyItem = spec.modelRef?.let { findTruckBodyAsset(it, detailLevel, truckItem, catalog) }
      val axleItem = spec.axleModelRef?.let { findModelAssetByBaseOrRef(it, truckItem, catalog) }
      val frontAxleFileItem = findModelAssetByBaseOrRef("axlef", truckItem, catalog)
      val rearAxleFileItem = findModelAssetByBaseOrRef("axler", truckItem, catalog)

      val texturesByName = LinkedHashMap<String, DecodedTexture>()
      val allBodySubMeshes = mutableListOf<EvoSubMesh>()
      val wheelSubMeshes = mutableListOf<EvoSubMesh>()
      val textureRefs = mutableListOf<String>()

      suspend fun loadModelTextures(modelAsset: EvoAssetItem, model: EvoModel3D, withPaint: Boolean) {
        val refs =
          (
            (if (withPaint) listOfNotNull(activePaint?.altTextureName) else emptyList()) +
              model.textureRefs +
              model.subMeshes.mapNotNull { it.textureName }
          ).distinctBy { it.lowercase() }
        for (ref in refs) {
          if (texturesByName.containsKey(ref.lowercase())) continue
          val texItem = findMatchingAsset(ref, modelAsset, catalog) ?: continue
          val decoded =
            decodeTextureAuto(
              item = texItem,
              catalog = catalog,
              applyOpa = true,
              opaAsPaintMask = withPaint && opaAsPaintMask && activePaint != null,
              paintHsvShift = if (withPaint) activePaint?.let { Triple(it.hueShift, it.satShift, it.valShift) } else null,
              paintPreviewRgb = if (withPaint) activePaint?.let { Triple(it.r, it.g, it.b) } else null,
            ) ?: continue
          texturesByName[ref.lowercase()] = decoded
          texturesByName[texItem.name.lowercase()] = decoded
          if (texItem.name !in textureRefs) textureRefs += texItem.name
        }
      }

      if (bodyItem != null) {
        val bodyModel = parseModelAsset(bodyItem)
        allBodySubMeshes += bodyModel.subMeshes
        loadModelTextures(bodyItem, bodyModel, withPaint = true)
      }

      val partsResolution =
        TruckPartsResolver.resolve(
          spec = spec,
          truckFileName = truckItem.name,
          bodySubMeshes = allBodySubMeshes,
          partsCatalog = partsCatalog,
          equippedOverrideIds = equippedPartIds,
        )

      val rawBodySubMeshes =
        allBodySubMeshes.filterIndexed { idx, _ -> idx in partsResolution.enabledSubMeshIndices }

      // Tire exception: an equipped tire addon's model prefix (e.g. 31x10_) completely replaces spec.tireModelRef
      val effectiveTireRef = partsResolution.activeTireModelOverride ?: spec.tireModelRef
      val effectiveSpec =
        if (effectiveTireRef != spec.tireModelRef) spec.copy(tireModelRef = effectiveTireRef) else spec

      val leftTireItem = effectiveTireRef?.let { findTruckTireAsset(it, 'L', detailLevel, truckItem, catalog) }
      val rightTireItem = effectiveTireRef?.let { findTruckTireAsset(it, 'R', detailLevel, truckItem, catalog) }

      // Load optional shock texture (e.g. susp.raw)
      var shockTextureLoaded = false
      spec.shockTextureRef?.let { shockRef ->
        val shockTexItem = findMatchingAsset(shockRef, truckItem, catalog)
        if (shockTexItem != null) {
          val decoded = decodeTextureAuto(shockTexItem, catalog, applyOpa = true)
          if (decoded != null) {
            texturesByName[shockRef.lowercase()] = decoded
            texturesByName[shockTexItem.name.lowercase()] = decoded
            if (shockTexItem.name !in textureRefs) textureRefs += shockTexItem.name
            shockTextureLoaded = true
          }
        }
      }

      val leftTireModel = leftTireItem?.let { parseModelAsset(it) }
      val rightTireModel =
        when {
          rightTireItem == null -> null
          rightTireItem.id == leftTireItem?.id -> leftTireModel
          else -> parseModelAsset(rightTireItem)
        }

      if (leftTireItem != null && leftTireModel != null) {
        loadModelTextures(leftTireItem, leftTireModel, withPaint = false)
      }
      if (rightTireItem != null && rightTireModel != null && rightTireItem.id != leftTireItem?.id) {
        loadModelTextures(rightTireItem, rightTireModel, withPaint = false)
      }

      val mounts =
        spec.wheelMounts.ifEmpty {
          val halfTrack = (spec.widthFt * 0.42f)
          val halfWb = (spec.lengthFt * 0.30f)
          listOf(
            com.example.model.TruckWheelMount("Front Right", halfTrack, -0.7f, halfWb),
            com.example.model.TruckWheelMount("Front Left", -halfTrack, -0.7f, halfWb),
            com.example.model.TruckWheelMount("Rear Right", halfTrack, -0.7f, -halfWb),
            com.example.model.TruckWheelMount("Rear Left", -halfTrack, -0.7f, -halfWb),
          )
        }

      if (leftTireModel != null || rightTireModel != null) {
        for (mount in mounts) {
          val isLeftMount =
            mount.x < 0f || (mount.x == 0f && mount.label.contains("Left", ignoreCase = true))
          val chosenAsset =
            if (isLeftMount) (leftTireItem ?: rightTireItem) else (rightTireItem ?: leftTireItem)
          val chosenModel =
            if (isLeftMount) (leftTireModel ?: rightTireModel) else (rightTireModel ?: leftTireModel)
          if (chosenAsset == null || chosenModel == null) continue

          // Side-specific tire meshes (e.g. xtire16L.smf / xtire16R.smf) already match their side orientation;
          // only mirror X when falling back to a single generic unsuffixed tire mesh.
          val hasSideSuffix = hasTireSideSuffix(chosenAsset.name)
          val mirrorX = isLeftMount && !hasSideSuffix

          for (tireMesh in chosenModel.subMeshes) {
            val transformedVerts =
              tireMesh.vertices.map { v ->
                val vx = if (mirrorX) -v.x else v.x
                val nx = if (mirrorX) -v.nx else v.nx
                v.copy(
                  x = vx + mount.x,
                  y = v.y + mount.y,
                  z = v.z + mount.z,
                  nx = nx,
                )
              }
            val fixedFaces =
              if (mirrorX) {
                tireMesh.faces.map { f -> f.copy(i0 = f.i0, i1 = f.i2, i2 = f.i1) }
              } else {
                tireMesh.faces
              }
            wheelSubMeshes +=
              EvoSubMesh(
                name = "${tireMesh.name}_${mount.label}",
                textureName = tireMesh.textureName,
                vertices = transformedVerts,
                faces = fixedFaces,
              )
          }
        }
      }

      val externalFrontAxleModel =
        frontAxleFileItem?.let { item -> parseModelAsset(item).also { loadModelTextures(item, it, false) } }
      val externalRearAxleModel =
        rearAxleFileItem?.let { item -> parseModelAsset(item).also { loadModelTextures(item, it, false) } }
      val externalSharedAxleModel =
        axleItem?.let { item -> parseModelAsset(item).also { loadModelTextures(item, it, false) } }

      val suspensionOutput =
        TruckSuspensionBuilder.buildSuspensionAndAxles(
          spec = spec,
          bodySubMeshes = rawBodySubMeshes,
          externalFrontAxleModel = externalFrontAxleModel,
          externalRearAxleModel = externalRearAxleModel,
          externalSharedAxleModel = externalSharedAxleModel,
          mounts = mounts,
          frontSuspType = activeFrontSusp,
          rearSuspType = activeRearSusp,
          frontSpringType = activeFrontSpring,
          rearSpringType = activeRearSpring,
          hasShockTextureLoaded = shockTextureLoaded,
        )

      val helmetItem = findModelAssetByBaseOrRef("helmet", truckItem, catalog)
      val torsoItem = findModelAssetByBaseOrRef("torso", truckItem, catalog)
      val leftArmItem = findModelAssetByBaseOrRef("larmst", truckItem, catalog)
      val rightArmItem =
        findModelAssetByBaseOrRef("rarmst", truckItem, catalog)
          ?: findModelAssetByBaseOrRef("ramrst", truckItem, catalog)
      val stWheelItem = findModelAssetByBaseOrRef("stwheel", truckItem, catalog)

      val helmetModel = helmetItem?.let { item -> parseModelAsset(item).also { loadModelTextures(item, it, false) } }
      val torsoModel = torsoItem?.let { item -> parseModelAsset(item).also { loadModelTextures(item, it, false) } }
      val leftArmModel = leftArmItem?.let { item -> parseModelAsset(item).also { loadModelTextures(item, it, false) } }
      val rightArmModel = rightArmItem?.let { item -> parseModelAsset(item).also { loadModelTextures(item, it, false) } }
      val stWheelModel = stWheelItem?.let { item -> parseModelAsset(item).also { loadModelTextures(item, it, false) } }

      val driverOutput =
        TruckDriverBuilder.buildDriverAndWheel(
          spec = spec,
          helmetModel = helmetModel,
          torsoModel = torsoModel,
          leftArmModel = leftArmModel,
          rightArmModel = rightArmModel,
          steeringWheelModel = stWheelModel,
          steeringAngle = steeringAngle,
        )

      val whipAntennaSubMesh =
        spec.whipAntennaPos?.let { anchor ->
          TruckWhipAntennaBuilder.buildWhipAntennaSubMesh(anchor)
        }

      // Load light sprite textures from `.TRK` Light section (`NULL.RAW` -> `flare.raw` + procedural fallback)
      if (spec.lights.isNotEmpty()) {
        val spriteRefs = spec.lights.map { it.resolvedSpriteTextureName }.distinctBy { it.lowercase() }
        for (spriteRef in spriteRefs) {
          val key = spriteRef.lowercase()
          if (texturesByName.containsKey(key)) continue
          val spriteItem = findMatchingAsset(spriteRef, truckItem, catalog)
          val decoded =
            if (spriteItem != null) {
              decodeTextureAuto(spriteItem, catalog, applyOpa = true)
            } else {
              null
            }
          if (decoded != null) {
            texturesByName[key] = decoded
            texturesByName[spriteItem!!.name.lowercase()] = decoded
            if (spriteItem.name !in textureRefs) textureRefs += spriteItem.name
          } else if (key == "flare.raw" || key == "flare") {
            val proceduralFlare = TruckWhipAntennaBuilder.createProceduralFlareTexture()
            texturesByName["flare.raw"] = proceduralFlare
            texturesByName["flare"] = proceduralFlare
          }
        }
      }

      val combinedSubMeshes = mutableListOf<EvoSubMesh>()
      combinedSubMeshes += suspensionOutput.bodySubMeshesWithoutMovedAxles
      combinedSubMeshes += wheelSubMeshes
      combinedSubMeshes += suspensionOutput.generatedSubMeshes
      combinedSubMeshes += driverOutput.subMeshes
      if (whipAntennaSubMesh != null) {
        combinedSubMeshes += whipAntennaSubMesh
      }

      // If no .SMF/.BIN models are loaded yet, build a clean 3D silhouette/wheel cage from the .TRK geometry
      // and attach the active suspension & spring geometry so users can inspect suspension setups immediately.
      val assembledModel =
        if (rawBodySubMeshes.isNotEmpty() || wheelSubMeshes.isNotEmpty() || driverOutput.subMeshes.isNotEmpty()) {
          computeBoundsModel(
            name = spec.name,
            formatLabel = "Assembled 4x4 (${detailLevel.label} LOD • ${combinedSubMeshes.size} parts)",
            subMeshes = combinedSubMeshes,
            textureRefs = textureRefs,
            summary =
              "${spec.make} ${spec.model} [${detailLevel.label}] • " +
                "Body: ${bodyItem?.name ?: "missing"} • " +
                "L Tire: ${leftTireItem?.name ?: "missing"} • " +
                "R Tire: ${rightTireItem?.name ?: "missing"} • " +
                "Front: ${activeFrontSusp.label}/${activeFrontSpring.label} • " +
                "Rear: ${activeRearSusp.label}/${activeRearSpring.label}" +
                if (driverOutput.resolvedPartNames.isNotEmpty()) {
                  " • Driver: ${driverOutput.resolvedPartNames.joinToString(", ")}"
                } else {
                  ""
                },
          )
        } else {
          val wirePreview = buildTrkWirePreviewModel(spec)
          val mergedPreviewMeshes =
            wirePreview.subMeshes +
              suspensionOutput.generatedSubMeshes +
              driverOutput.subMeshes +
              listOfNotNull(whipAntennaSubMesh)
          computeBoundsModel(
            name = wirePreview.name,
            formatLabel = wirePreview.formatLabel,
            subMeshes = mergedPreviewMeshes,
            textureRefs = textureRefs,
            summary = wirePreview.rawSummary,
          )
        }

      val unrestrictedModel =
        if (rawBodySubMeshes.size == allBodySubMeshes.size && partsResolution.activeTireModelOverride == null) {
          assembledModel
        } else {
          val fullSusp =
            TruckSuspensionBuilder.buildSuspensionAndAxles(
              spec = spec,
              bodySubMeshes = allBodySubMeshes,
              externalFrontAxleModel = externalFrontAxleModel,
              externalRearAxleModel = externalRearAxleModel,
              externalSharedAxleModel = externalSharedAxleModel,
              mounts = mounts,
              frontSuspType = activeFrontSusp,
              rearSuspType = activeRearSusp,
              frontSpringType = activeFrontSpring,
              rearSpringType = activeRearSpring,
              hasShockTextureLoaded = shockTextureLoaded,
            )
          val fullSubMeshes =
            fullSusp.bodySubMeshesWithoutMovedAxles +
              wheelSubMeshes +
              fullSusp.generatedSubMeshes +
              driverOutput.subMeshes +
              listOfNotNull(whipAntennaSubMesh)
          computeBoundsModel(
            name = spec.name,
            formatLabel = "Full Truck Model (All ${fullSubMeshes.size} parts • Unrestricted)",
            subMeshes = fullSubMeshes,
            textureRefs = textureRefs,
            summary =
              "${spec.make} ${spec.model} • All ${allBodySubMeshes.size} body submesh(es) shown without parts.txt restrictions",
          )
        }

      TruckAssemblyResult(
        spec = effectiveSpec,
        model = assembledModel,
        unrestrictedModel = unrestrictedModel,
        texturesByName = texturesByName,
        primaryTexture = texturesByName.values.firstOrNull(),
        detailLevel = detailLevel,
        activeFrontSuspType = activeFrontSusp,
        activeRearSuspType = activeRearSusp,
        activeFrontSpringType = activeFrontSpring,
        activeRearSpringType = activeRearSpring,
        frontAxleSourceLabel = suspensionOutput.frontAxleSourceLabel,
        rearAxleSourceLabel = suspensionOutput.rearAxleSourceLabel,
        bodyAssetFound = bodyItem != null,
        leftTireAssetFound = leftTireItem != null,
        rightTireAssetFound = rightTireItem != null,
        resolvedBodyName = bodyItem?.name,
        resolvedLeftTireName = leftTireItem?.name,
        resolvedRightTireName = rightTireItem?.name,
        driverPartsFound = driverOutput.resolvedPartNames,
        partsResolution = partsResolution,
      )
    }

  suspend fun decodeTextureAuto(
    item: EvoAssetItem,
    catalog: List<EvoAssetItem>,
    overrideWidth: Int? = null,
    overrideHeight: Int? = null,
    overrideFormat: RawPixelFormat? = null,
    overridePaletteItem: EvoAssetItem? = null,
    applyOpa: Boolean = true,
    opaAsPaintMask: Boolean = false,
    paintHsvShift: Triple<Float, Float, Float>? = null,
    paintPreviewRgb: Triple<Int, Int, Int>? = null,
  ): DecodedTexture? =
    withContext(Dispatchers.IO) {
      runCatching {
        val bytes = readAssetBytes(item.source)
        if (bytes.isEmpty()) return@runCatching null

        val opaItem = if (applyOpa && item.extension != "opa" && item.extension != "act") findMatchingOpa(item, catalog) else null
        val opaBytes = opaItem?.let { runCatching { readAssetBytes(it.source) }.getOrNull() }

        when (item.extension) {
          "tga" -> {
            val tga = UncompressedImageDecoder.decodeTga(item.name, bytes) ?: return@runCatching null
            if (opaBytes != null && !opaAsPaintMask) {
              UncompressedImageDecoder.applyOpaAlpha(tga, opaBytes, opaItem.name)
            } else {
              tga
            }
          }
          "bmp",
          "png",
          "jpg",
          "jpeg" -> {
            val img = UncompressedImageDecoder.decodeBmpOrStandardImage(item.name, bytes) ?: return@runCatching null
            if (opaBytes != null && !opaAsPaintMask) {
              UncompressedImageDecoder.applyOpaAlpha(img, opaBytes, opaItem.name)
            } else {
              img
            }
          }
          "opa" -> {
            val (_, inferredW, inferredH) =
              UncompressedImageDecoder.inferRawFormatAndSize(bytes.size, hasPalette = false)
            UncompressedImageDecoder.decodeRaw(
              name = item.name,
              bytes = bytes,
              width = overrideWidth ?: inferredW,
              height = overrideHeight ?: inferredH,
              format = overrideFormat ?: RawPixelFormat.GRAYSCALE_8,
              palette = null,
              paletteName = null,
            )
          }
          "act" -> {
            val pal = UncompressedImageDecoder.parseActPalette(bytes) ?: return@runCatching null
            val swatchW = 256
            val swatchH = 256
            val pixels = IntArray(swatchW * swatchH)
            for (y in 0 until swatchH) {
              val row = y / 16
              for (x in 0 until swatchW) {
                val col = x / 16
                pixels[y * swatchW + x] = pal[row * 16 + col]
              }
            }
            DecodedTexture(
              name = item.name,
              formatLabel = "Adobe Color Table (.ACT 256-color palette)",
              width = swatchW,
              height = swatchH,
              argbPixels = pixels,
              hasPalette = true,
              paletteName = item.name,
              paletteColors = pal,
            )
          }
          else -> {
            val paletteItem = overridePaletteItem ?: findMatchingPalette(item, catalog)
            val paletteBytes = paletteItem?.let { runCatching { readAssetBytes(it.source) }.getOrNull() }
            val palette = paletteBytes?.let { UncompressedImageDecoder.parseActPalette(it) }
            val (inferredFmt, inferredW, inferredH) =
              UncompressedImageDecoder.inferRawFormatAndSize(bytes.size, hasPalette = palette != null)

            val w = overrideWidth ?: inferredW
            val h = overrideHeight ?: inferredH
            val fmt = overrideFormat ?: inferredFmt
            UncompressedImageDecoder.decodeRaw(
              name = item.name,
              bytes = bytes,
              width = w,
              height = h,
              format = fmt,
              palette = palette,
              paletteName = paletteItem?.name,
              opaBytes = opaBytes,
              opaName = opaItem?.name,
              opaAsPaintMask = opaAsPaintMask,
              paintHsvShift = paintHsvShift,
              paintPreviewRgb = paintPreviewRgb,
            )
          }
        }
      }.getOrNull()
    }

  suspend fun decodeAudio(
    item: EvoAssetItem,
    sampleRate: Int = 22050,
    channels: Int = 1,
    bitsPerSample: Int = 16,
  ): DecodedAudio? =
    withContext(Dispatchers.IO) {
      val bytes = readAssetBytes(item.source)
      if (bytes.isEmpty()) return@withContext null
      if (item.extension == "wav" || (bytes.size >= 4 && String(bytes, 0, 4, Charsets.US_ASCII) == "RIFF")) {
        UncompressedAudioParser.parseWav(item.name, bytes)
      } else {
        UncompressedAudioParser.parseRawPcm(
          name = item.name,
          bytes = bytes,
          sampleRate = sampleRate,
          channels = channels,
          bitsPerSample = bitsPerSample,
        )
      }
    }

  suspend fun loadSkyTextureForAtmosphere(
    catalog: List<EvoAssetItem>,
    track: EvoTrackData?,
    timeOfDay: TimeOfDay,
    weather: WeatherType,
  ): DecodedTexture =
    withContext(Dispatchers.IO) {
      val requestedName =
        weather.skyTextureOverride
          ?: if (timeOfDay == TimeOfDay.DAY && !track?.skyboxName.isNullOrBlank()) {
            track!!.skyboxName!!
          } else {
            timeOfDay.skyTextureName
          }

      val candidates =
        listOfNotNull(
          requestedName,
          weather.skyTextureOverride,
          timeOfDay.skyTextureName,
          track?.skyboxName,
        ).distinctBy { it.lowercase() }

      for (candidate in candidates) {
        val texItem =
          catalog.firstOrNull { it.name.equals(candidate, ignoreCase = true) }
            ?: catalog.firstOrNull {
              it.type == EvoAssetType.TEXTURE_RAW &&
                it.name.substringBeforeLast('.').equals(candidate.substringBeforeLast('.'), ignoreCase = true)
            }
            ?: continue
        val stem = texItem.name.substringBeforeLast('.')
        val palItem =
          catalog.firstOrNull {
            it.type == EvoAssetType.PALETTE_ACT && it.name.substringBeforeLast('.').equals(stem, ignoreCase = true)
          } ?: track?.skyActName?.let { actName ->
            catalog.firstOrNull { it.type == EvoAssetType.PALETTE_ACT && it.name.equals(actName, ignoreCase = true) }
          } ?: track?.paletteFileName?.let { palName ->
            catalog.firstOrNull { it.type == EvoAssetType.PALETTE_ACT && it.name.equals(palName, ignoreCase = true) }
          }
        val decoded =
          runCatching {
            decodeTextureAuto(
              item = texItem,
              catalog = catalog,
              overridePaletteItem = palItem,
              applyOpa = false,
            )
          }.getOrNull()
        if (decoded != null &&
          decoded.width > 0 &&
          decoded.height > 0 &&
          decoded.argbPixels.size >= decoded.width * decoded.height
        ) {
          return@withContext applyTimeTintIfNeeded(decoded, timeOfDay)
        }
      }

      WeatherAssetsHelper.createProceduralSkyTexture(
        timeOfDay = timeOfDay,
        weather = weather,
        displayName = requestedName,
      )
    }

  private fun applyTimeTintIfNeeded(tex: DecodedTexture, timeOfDay: TimeOfDay): DecodedTexture {
    if (timeOfDay == TimeOfDay.DAY) return tex
    val (tr, tg, tb) = timeOfDay.skyTintRgb
    val out = IntArray(tex.argbPixels.size)
    for (i in tex.argbPixels.indices) {
      val c = tex.argbPixels[i]
      val a = (c ushr 24) and 0xFF
      val r = (((c ushr 16) and 0xFF) * tr).toInt().coerceIn(0, 255)
      val g = (((c ushr 8) and 0xFF) * tg).toInt().coerceIn(0, 255)
      val b = ((c and 0xFF) * tb).toInt().coerceIn(0, 255)
      out[i] = (a shl 24) or (r shl 16) or (g shl 8) or b
    }
    return tex.copy(argbPixels = out)
  }

  suspend fun loadWeatherSpriteTextures(catalog: List<EvoAssetItem>): WeatherSpriteTextures =
    withContext(Dispatchers.IO) {
      suspend fun loadOrFallback(fileName: String, fallback: () -> DecodedTexture): DecodedTexture {
        val asset =
          catalog.firstOrNull { it.name.equals(fileName, ignoreCase = true) }
            ?: catalog.firstOrNull {
              (it.type == EvoAssetType.TEXTURE_RAW || it.type == EvoAssetType.TEXTURE_IMAGE) &&
                it.name.substringBeforeLast('.').equals(fileName.substringBeforeLast('.'), ignoreCase = true)
            }
        val decoded =
          if (asset != null) {
            runCatching { decodeTextureAuto(asset, catalog, applyOpa = true) }.getOrNull()
          } else {
            null
          }
        return if (decoded != null &&
          decoded.width > 0 &&
          decoded.height > 0 &&
          decoded.argbPixels.size >= decoded.width * decoded.height
        ) {
          convertDarkKeyToAlphaIfOpaque(decoded)
        } else {
          fallback()
        }
      }

      WeatherSpriteTextures(
        rainDropTex = loadOrFallback("raindrp1.raw") { WeatherAssetsHelper.createProceduralRainDropTexture() },
        rainSplashGroundTex = loadOrFallback("rainsplt.raw") { WeatherAssetsHelper.createProceduralRainGroundSplashTexture() },
        rainSplashWaterTex = loadOrFallback("rainspl2.raw") { WeatherAssetsHelper.createProceduralRainWaterSplashTexture() },
        snowFlakeTex = loadOrFallback("snowflke.raw") { WeatherAssetsHelper.createProceduralSnowFlakeTexture() },
      )
    }

  suspend fun loadTerrainDetailTexture(
    catalog: List<EvoAssetItem>,
    originItem: EvoAssetItem? = null,
  ): DecodedTexture? =
    withContext(Dispatchers.IO) {
      val preferredDirs = listOf("art", "data", "levels")
      val candidate =
        if (originItem != null) {
          findTrackCompanion("detail.raw", preferredDirs, originItem, catalog)
        } else {
          preferredDirs.firstNotNullOfOrNull { dir ->
            catalog.firstOrNull {
              val norm = it.relativePath.replace('\\', '/')
              norm.endsWith("/$dir/detail.raw", ignoreCase = true) ||
                norm.equals("$dir/detail.raw", ignoreCase = true)
            }
          } ?: catalog.firstOrNull { it.name.equals("detail.raw", ignoreCase = true) }
        } ?: return@withContext null

      runCatching {
        val bytes = readAssetBytes(candidate.source)
        if (bytes.isEmpty()) return@runCatching null

        // Pair detail.raw only with an explicit detail.act (prefer same POD/archive); never grab unrelated track .ACT palettes.
        val originPod = podContainerPrefix(candidate)
        val detailAct =
          (if (originPod != null) {
            catalog.firstOrNull {
              it.type == EvoAssetType.PALETTE_ACT &&
                podContainerPrefix(it) == originPod &&
                it.name.equals("detail.act", ignoreCase = true)
            }
          } else {
            null
          }) ?: catalog.firstOrNull {
            it.type == EvoAssetType.PALETTE_ACT && it.name.equals("detail.act", ignoreCase = true)
          }

        // Pair detail.raw with detail.opa (prefer same POD/archive, then preferred dirs/catalog).
        val detailOpa =
          findMatchingOpa(candidate, catalog)
            ?: preferredDirs.firstNotNullOfOrNull { dir ->
              catalog.firstOrNull {
                val norm = it.relativePath.replace('\\', '/')
                norm.endsWith("/$dir/detail.opa", ignoreCase = true) ||
                  norm.equals("$dir/detail.opa", ignoreCase = true)
              }
            }
            ?: catalog.firstOrNull { it.name.equals("detail.opa", ignoreCase = true) }

        val paletteBytes = detailAct?.let { runCatching { readAssetBytes(it.source) }.getOrNull() }
        val detailPalette = paletteBytes?.let { UncompressedImageDecoder.parseActPalette(it) }
        val (fmt, w, h) =
          UncompressedImageDecoder.inferRawFormatAndSize(bytes.size, hasPalette = detailPalette != null)
        if (w < 16 || h < 16 || bytes.size < w * h) return@runCatching null

        val totalPixels = w * h
        val opaBytes =
          detailOpa?.let { runCatching { readAssetBytes(it.source) }.getOrNull() }
            ?.takeIf { it.size >= totalPixels }

        val decoded =
          UncompressedImageDecoder.decodeRaw(
            name = candidate.name,
            bytes = bytes,
            width = w,
            height = h,
            format = fmt,
            palette = detailPalette,
            paletteName = detailAct?.name,
            opaBytes = opaBytes,
            opaName = if (opaBytes != null) detailOpa?.name else null,
            opaAsPaintMask = false,
          )
        if (decoded.width > 0 &&
          decoded.height > 0 &&
          decoded.argbPixels.size >= decoded.width * decoded.height
        ) {
          decoded
        } else {
          null
        }
      }.getOrNull()
    }

  private fun convertDarkKeyToAlphaIfOpaque(tex: DecodedTexture): DecodedTexture {
    if (tex.hasAlphaChannel) return tex
    // Check if any pixel already has alpha < 255
    val hasPartialAlpha = tex.argbPixels.any { ((it ushr 24) and 0xFF) < 250 }
    if (hasPartialAlpha) return tex.copy(hasAlphaChannel = true)
    // Legacy Evo weather textures without .OPA use black/near-black color key for additive/transparent sprites
    val out = IntArray(tex.argbPixels.size)
    for (i in tex.argbPixels.indices) {
      val c = tex.argbPixels[i]
      val r = (c ushr 16) and 0xFF
      val g = (c ushr 8) and 0xFF
      val b = c and 0xFF
      val lum = maxOf(r, maxOf(g, b))
      val alpha = if (lum <= 16) 0 else ((lum - 16) * 255 / 239).coerceIn(0, 255)
      out[i] = (alpha shl 24) or (r shl 16) or (g shl 8) or b
    }
    return tex.copy(argbPixels = out, hasAlphaChannel = true)
  }

  suspend fun loadRainAmbientAudio(catalog: List<EvoAssetItem>): DecodedAudio? =
    withContext(Dispatchers.IO) {
      val item =
        catalog.firstOrNull { it.name.equals("rain4.wav", ignoreCase = true) }
          ?: catalog.firstOrNull {
            it.type == EvoAssetType.AUDIO_WAV && it.name.contains("rain4", ignoreCase = true)
          }
          ?: return@withContext null
      runCatching { decodeAudio(item) }.getOrNull()
    }

  private fun findMatchingPalette(rawItem: EvoAssetItem, catalog: List<EvoAssetItem>): EvoAssetItem? {
    val stem = rawItem.name.substringBeforeLast('.')
    val rawPodPrefix = podContainerPrefix(rawItem)

    // Prefer same-archive .ACT with matching stem
    if (rawPodPrefix != null) {
      catalog.firstOrNull {
        it.type == EvoAssetType.PALETTE_ACT &&
          podContainerPrefix(it) == rawPodPrefix &&
          it.name.substringBeforeLast('.').equals(stem, ignoreCase = true)
      }?.let { return it }
    }

    val exactMatch =
      catalog.firstOrNull {
        it.type == EvoAssetType.PALETTE_ACT &&
          it.name.substringBeforeLast('.').equals(stem, ignoreCase = true)
      }
    if (exactMatch != null) return exactMatch

    val parent = rawItem.relativePath.substringBeforeLast('/', "")
    val sameFolderAct =
      catalog.firstOrNull {
        it.type == EvoAssetType.PALETTE_ACT &&
          it.relativePath.substringBeforeLast('/', "") == parent
      }
    return sameFolderAct ?: catalog.firstOrNull { it.type == EvoAssetType.PALETTE_ACT }
  }

  private fun findMatchingOpa(rawItem: EvoAssetItem, catalog: List<EvoAssetItem>): EvoAssetItem? {
    val stem = rawItem.name.substringBeforeLast('.')
    val originPod = podContainerPrefix(rawItem)
    if (originPod != null) {
      catalog.firstOrNull {
        it.type == EvoAssetType.TEXTURE_OPA &&
          podContainerPrefix(it) == originPod &&
          it.name.substringBeforeLast('.').equals(stem, ignoreCase = true)
      }?.let { return it }
    }
    return catalog.firstOrNull {
      it.type == EvoAssetType.TEXTURE_OPA &&
        it.name.substringBeforeLast('.').equals(stem, ignoreCase = true)
    }
  }

  private suspend fun parseModelAsset(item: EvoAssetItem): EvoModel3D {
    return if (item.extension == "bin") {
      BinModelParser.parse(item.name, readAssetBytes(item.source))
    } else {
      SmfModelParser.parse(item.name, readAssetText(item.source))
    }
  }

  private fun cleanModelStem(baseOrFile: String): String {
    val clean = baseOrFile.replace('\\', '/').substringAfterLast('/').trim()
    return if (clean.contains('.')) clean.substringBeforeLast('.') else clean
  }

  private fun hasTireSideSuffix(fileName: String): Boolean {
    val stem = fileName.substringBeforeLast('.')
    return stem.matches(Regex(".*(?:16|12|08)[lr]$", RegexOption.IGNORE_CASE))
  }

  private fun findTruckBodyAsset(
    baseOrFile: String,
    detailLevel: TruckDetailLevel,
    originItem: EvoAssetItem,
    catalog: List<EvoAssetItem>,
  ): EvoAssetItem? {
    val clean = baseOrFile.replace('\\', '/').substringAfterLast('/').trim()
    if (clean.isEmpty() || clean.equals("NULL", ignoreCase = true)) return null
    val stem = cleanModelStem(clean)
    val explicitExt = clean.substringAfterLast('.', "").lowercase().takeIf { clean.contains('.') && it.isNotEmpty() }

    val highCandidates =
      if (explicitExt != null) {
        listOf(clean, "$stem.smf", "$stem.bin", "${stem}0.smf", "${stem}0.bin")
      } else {
        listOf("$stem.smf", "$stem.bin", "${stem}0.smf", "${stem}0.bin")
      }
    val lowCandidates =
      if (explicitExt != null) {
        listOf("${stem}0.$explicitExt", "${stem}0.smf", "${stem}0.bin", clean, "$stem.smf", "$stem.bin")
      } else {
        listOf("${stem}0.smf", "${stem}0.bin", "$stem.smf", "$stem.bin")
      }

    val candidates = (if (detailLevel.usesLowDetailBody) lowCandidates else highCandidates).distinctBy { it.lowercase() }
    return findModelAssetByCandidates(candidates, fallbackStem = stem, originItem = originItem, catalog = catalog)
  }

  private fun findTruckTireAsset(
    baseOrFile: String,
    side: Char,
    detailLevel: TruckDetailLevel,
    originItem: EvoAssetItem,
    catalog: List<EvoAssetItem>,
  ): EvoAssetItem? {
    val clean = baseOrFile.replace('\\', '/').substringAfterLast('/').trim()
    if (clean.isEmpty() || clean.equals("NULL", ignoreCase = true)) return null
    val stem = cleanModelStem(clean)
    val sideUpper = side.uppercaseChar()
    val suffixPriority =
      when (detailLevel) {
        TruckDetailLevel.HIGH -> listOf("16", "12", "08")
        TruckDetailLevel.MEDIUM -> listOf("12", "08", "16")
        TruckDetailLevel.LOW -> listOf("08", "12", "16")
      }

    val candidates = buildList {
      for (lod in suffixPriority) {
        add("$stem$lod$sideUpper.smf")
        add("$stem$lod$sideUpper.bin")
      }
      if (clean.contains('.')) add(clean)
      add("$stem.smf")
      add("$stem.bin")
    }.distinctBy { it.lowercase() }

    return findModelAssetByCandidates(candidates, fallbackStem = stem, originItem = originItem, catalog = catalog)
  }

  private fun findModelAssetByBaseOrRef(
    baseOrFile: String,
    originItem: EvoAssetItem,
    catalog: List<EvoAssetItem>,
  ): EvoAssetItem? {
    val clean = baseOrFile.replace('\\', '/').substringAfterLast('/').trim()
    if (clean.isEmpty() || clean.equals("NULL", ignoreCase = true)) return null
    val stem = cleanModelStem(clean)
    val candidates =
      if (clean.contains('.')) {
        listOf(clean, "$stem.smf", "$stem.bin").distinctBy { it.lowercase() }
      } else {
        listOf("$stem.smf", "$stem.bin", "${stem}0.smf", "${stem}0.bin")
      }
    return findModelAssetByCandidates(candidates, fallbackStem = stem, originItem = originItem, catalog = catalog)
  }

  private fun findModelAssetByCandidates(
    candidates: List<String>,
    fallbackStem: String,
    originItem: EvoAssetItem,
    catalog: List<EvoAssetItem>,
  ): EvoAssetItem? {
    for (c in candidates) {
      findMatchingAsset(c, originItem, catalog, requiredType = EvoAssetType.MODEL_3D)?.let { return it }
    }
    val originPod = podContainerPrefix(originItem)
    if (originPod != null) {
      catalog.firstOrNull {
        podContainerPrefix(it) == originPod &&
          it.type == EvoAssetType.MODEL_3D &&
          it.name.substringBeforeLast('.').equals(fallbackStem, ignoreCase = true)
      }?.let { return it }
    }
    return catalog.firstOrNull {
      it.type == EvoAssetType.MODEL_3D &&
        it.name.substringBeforeLast('.').equals(fallbackStem, ignoreCase = true)
    }
  }

  private fun findMatchingAsset(
    reference: String,
    originItem: EvoAssetItem,
    catalog: List<EvoAssetItem>,
    requiredType: EvoAssetType? = null,
  ): EvoAssetItem? {
    val normalizedRef = reference.replace('\\', '/').trim().trimStart('/')
    if (normalizedRef.isEmpty()) return null
    val originPod = podContainerPrefix(originItem)
    val pool =
      if (requiredType != null) {
        catalog.filter { it.type == requiredType }
      } else {
        catalog
      }

    // 1. Same POD archive relative path match
    if (originPod != null) {
      pool.firstOrNull {
        podContainerPrefix(it) == originPod &&
          it.relativePath.endsWith("/$normalizedRef", ignoreCase = true)
      }?.let { return it }
    }

    // 2. Suffix path match across catalog
    pool.firstOrNull {
      it.relativePath.endsWith("/$normalizedRef", ignoreCase = true) ||
        it.relativePath.equals(normalizedRef, ignoreCase = true)
    }?.let { return it }

    // 3. Filename match (prefer same POD)
    val cleanFileName = normalizedRef.substringAfterLast('/')
    if (originPod != null) {
      pool.firstOrNull {
        podContainerPrefix(it) == originPod &&
          it.name.equals(cleanFileName, ignoreCase = true)
      }?.let { return it }
    }
    pool.firstOrNull { it.name.equals(cleanFileName, ignoreCase = true) }?.let { return it }

    if (requiredType == EvoAssetType.MODEL_3D) return null

    // 4. Stem match for textures
    val refStem = cleanFileName.substringBeforeLast('.')
    return pool.firstOrNull {
      it.name.substringBeforeLast('.').equals(refStem, ignoreCase = true) &&
        (it.type == EvoAssetType.TEXTURE_RAW || it.type == EvoAssetType.TEXTURE_IMAGE)
    }
  }

  private fun podContainerPrefix(item: EvoAssetItem): String? {
    return when (val src = item.source) {
      is AssetSource.PodEntrySource -> src.cachedPodPath ?: src.podUriString ?: src.podAssetPath
      else -> null
    }
  }

  private fun computeBoundsModel(
    name: String,
    formatLabel: String,
    subMeshes: List<EvoSubMesh>,
    textureRefs: List<String>,
    summary: String,
  ): EvoModel3D {
    var minX = Float.POSITIVE_INFINITY
    var minY = Float.POSITIVE_INFINITY
    var minZ = Float.POSITIVE_INFINITY
    var maxX = Float.NEGATIVE_INFINITY
    var maxY = Float.NEGATIVE_INFINITY
    var maxZ = Float.NEGATIVE_INFINITY
    for (mesh in subMeshes) {
      for (v in mesh.vertices) {
        if (v.x < minX) minX = v.x
        if (v.y < minY) minY = v.y
        if (v.z < minZ) minZ = v.z
        if (v.x > maxX) maxX = v.x
        if (v.y > maxY) maxY = v.y
        if (v.z > maxZ) maxZ = v.z
      }
    }
    if (!minX.isFinite()) {
      minX = 0f; minY = 0f; minZ = 0f; maxX = 0f; maxY = 0f; maxZ = 0f
    }
    return EvoModel3D(
      name = name,
      formatLabel = formatLabel,
      subMeshes = subMeshes,
      textureRefs = textureRefs,
      minBounds = Vec3(minX, minY, minZ),
      maxBounds = Vec3(maxX, maxY, maxZ),
      rawSummary = summary,
    )
  }

  /**
   * Builds a clean 3D geometric chassis & 4-wheel stance preview directly from .TRK collision points
   * and static_bpos wheel positions when the referenced .SMF/.BIN models haven't been loaded yet.
   */
  private fun buildTrkWirePreviewModel(spec: EvoTruckSpec): EvoModel3D {
    val verts = mutableListOf<EvoVertex>()
    val faces = mutableListOf<EvoFace>()

    fun addBox(cx: Float, cy: Float, cz: Float, hx: Float, hy: Float, hz: Float) {
      val base = verts.size
      val corners =
        listOf(
          Vec3(cx - hx, cy - hy, cz - hz),
          Vec3(cx + hx, cy - hy, cz - hz),
          Vec3(cx + hx, cy + hy, cz - hz),
          Vec3(cx - hx, cy + hy, cz - hz),
          Vec3(cx - hx, cy - hy, cz + hz),
          Vec3(cx + hx, cy - hy, cz + hz),
          Vec3(cx + hx, cy + hy, cz + hz),
          Vec3(cx - hx, cy + hy, cz + hz),
        )
      for (p in corners) {
        verts += EvoVertex(p.x, p.y, p.z, 0f, 1f, 0f, 0f, 0f)
      }
      val boxTris =
        listOf(
          intArrayOf(0, 2, 1), intArrayOf(0, 3, 2),
          intArrayOf(4, 5, 6), intArrayOf(4, 6, 7),
          intArrayOf(0, 1, 5), intArrayOf(0, 5, 4),
          intArrayOf(2, 3, 7), intArrayOf(2, 7, 6),
          intArrayOf(1, 2, 6), intArrayOf(1, 6, 5),
          intArrayOf(0, 4, 7), intArrayOf(0, 7, 3),
        )
      for (t in boxTris) {
        faces += EvoFace(base + t[0], base + t[1], base + t[2])
      }
    }

    val hx = (spec.widthFt * 0.5f).coerceIn(1.5f, 6f)
    val hz = (spec.lengthFt * 0.5f).coerceIn(3f, 12f)
    val hy = (spec.heightFt * 0.35f).coerceIn(1f, 4f)
    addBox(0f, hy + 0.5f, 0f, hx, hy, hz)

    val mounts =
      spec.wheelMounts.ifEmpty {
        listOf(
          com.example.model.TruckWheelMount("FR", hx * 0.85f, -0.7f, hz * 0.6f),
          com.example.model.TruckWheelMount("FL", -hx * 0.85f, -0.7f, hz * 0.6f),
          com.example.model.TruckWheelMount("RR", hx * 0.85f, -0.7f, -hz * 0.55f),
          com.example.model.TruckWheelMount("RL", -hx * 0.85f, -0.7f, -hz * 0.55f),
        )
      }

    val tireRad = 1.45f
    val tireHalfW = 0.55f
    for (m in mounts) {
      val segs = 10
      val ringLeft = verts.size
      for (s in 0 until segs) {
        val ang = (2.0 * Math.PI * s / segs).toFloat()
        val cy = cos(ang) * tireRad
        val cz = sin(ang) * tireRad
        verts += EvoVertex(m.x - tireHalfW, m.y + cy, m.z + cz, -1f, 0f, 0f, 0f, 0f)
        verts += EvoVertex(m.x + tireHalfW, m.y + cy, m.z + cz, 1f, 0f, 0f, 1f, 1f)
      }
      for (s in 0 until segs) {
        val next = (s + 1) % segs
        val l0 = ringLeft + s * 2
        val r0 = l0 + 1
        val l1 = ringLeft + next * 2
        val r1 = l1 + 1
        faces += EvoFace(l0, r0, r1)
        faces += EvoFace(l0, r1, l1)
      }
    }

    val mesh = EvoSubMesh("${spec.name}_trk_stance", null, verts, faces)
    return computeBoundsModel(
      name = spec.name,
      formatLabel = "TRK Stance Preview (${spec.modelRef ?: "body"}.smf/.bin not mounted)",
      subMeshes = listOf(mesh),
      textureRefs = emptyList(),
      summary = "Dimensions ${spec.lengthFt}×${spec.widthFt}×${spec.heightFt} ft • ${mounts.size} wheel mounts",
    )
  }

  private fun queryDisplayNameAndSize(uri: Uri): Pair<String, Long> {
    var name = uri.lastPathSegment?.substringAfterLast('/') ?: "asset.dat"
    var size = 0L
    context.contentResolver.query(uri, null, null, null, null)?.use { cursor ->
      if (cursor.moveToFirst()) {
        val nameIdx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
        val sizeIdx = cursor.getColumnIndex(OpenableColumns.SIZE)
        if (nameIdx >= 0) name = cursor.getString(nameIdx) ?: name
        if (sizeIdx >= 0) size = cursor.getLong(sizeIdx)
      }
    }
    return name to size
  }

  private fun classifyExtension(ext: String, fileName: String): EvoAssetType {
    return when (ext) {
      "smf",
      "obj",
      "bin" -> EvoAssetType.MODEL_3D
      "lvl",
      "sit",
      "scn" -> EvoAssetType.TRACK_DEF
      "trk" -> EvoAssetType.TRUCK_DEF
      "raw" -> {
        if (fileName.contains("sound", ignoreCase = true) || fileName.contains("sfx", ignoreCase = true)) {
          EvoAssetType.AUDIO_PCM
        } else {
          EvoAssetType.TEXTURE_RAW
        }
      }
      "tga",
      "bmp",
      "png",
      "jpg" -> EvoAssetType.TEXTURE_IMAGE
      "opa" -> EvoAssetType.TEXTURE_OPA
      "act" -> EvoAssetType.PALETTE_ACT
      "wav" -> EvoAssetType.AUDIO_WAV
      "pcm",
      "snd" -> EvoAssetType.AUDIO_PCM
      "pod",
      "epd" -> EvoAssetType.ARCHIVE_POD
      "txt",
      "lst",
      "ini",
      "cfg" -> {
        if (fileName.contains("truck", ignoreCase = true) || fileName.contains("evo", ignoreCase = true)) {
          EvoAssetType.TRUCK_DEF
        } else {
          EvoAssetType.PLAIN_TEXT
        }
      }
      else -> EvoAssetType.PLAIN_TEXT
    }
  }

  suspend fun extractItemsToZip(items: List<EvoAssetItem>, destZipUri: Uri): ExtractionResult =
    withContext(Dispatchers.IO) {
      val outStream =
        context.contentResolver.openOutputStream(destZipUri)
          ?: return@withContext ExtractionResult(0, 0L, items.map { it.name })
      outStream.use { writeItemsToZipStream(items, it) }
    }

  suspend fun writeItemsToZipStream(items: List<EvoAssetItem>, outputStream: OutputStream): ExtractionResult =
    withContext(Dispatchers.IO) {
      var count = 0
      var totalBytes = 0L
      val failed = mutableListOf<String>()
      val usedPaths = HashSet<String>()

      ZipOutputStream(outputStream).use { zos ->
        for (item in items) {
          runCatching {
            val bytes = readAssetBytes(item.source)
            val basePath = sanitizeRelativeExportPath(item.relativePath, item.name)
            val uniquePath = deduplicatePath(basePath, usedPaths)
            zos.putNextEntry(ZipEntry(uniquePath))
            zos.write(bytes)
            zos.closeEntry()
            count++
            totalBytes += bytes.size.toLong()
          }.onFailure {
            failed += item.name
          }
        }
      }
      ExtractionResult(count, totalBytes, failed)
    }

  suspend fun extractItemsToTree(items: List<EvoAssetItem>, destTreeUri: Uri): ExtractionResult =
    withContext(Dispatchers.IO) {
      val rootDocId = DocumentsContract.getTreeDocumentId(destTreeUri)
      val rootDocUri = DocumentsContract.buildDocumentUriUsingTree(destTreeUri, rootDocId)
      val folderCache = HashMap<String, Uri>()
      folderCache[""] = rootDocUri

      var count = 0
      var totalBytes = 0L
      val failed = mutableListOf<String>()

      for (item in items) {
        runCatching {
          val rel = sanitizeRelativeExportPath(item.relativePath, item.name)
          val segments = rel.split('/').filter { it.isNotEmpty() }
          val fileName = segments.lastOrNull() ?: item.name
          val dirSegments = if (segments.size > 1) segments.dropLast(1) else emptyList()

          var parentUri = rootDocUri
          var pathAcc = ""
          for (dir in dirSegments) {
            pathAcc = if (pathAcc.isEmpty()) dir else "$pathAcc/$dir"
            parentUri =
              folderCache.getOrPut(pathAcc) {
                findOrCreateSubdir(destTreeUri, parentUri, dir)
              }
          }

          val bytes = readAssetBytes(item.source)
          val mime = mimeTypeForExtension(item.extension)
          val createdUri =
            DocumentsContract.createDocument(context.contentResolver, parentUri, mime, fileName)
              ?: error("Failed to create $fileName")
          context.contentResolver.openOutputStream(createdUri)?.use { out ->
            out.write(bytes)
          } ?: error("Failed to write $fileName")
          count++
          totalBytes += bytes.size.toLong()
        }.onFailure {
          failed += item.name
        }
      }
      ExtractionResult(count, totalBytes, failed)
    }

  suspend fun exportSingleItem(item: EvoAssetItem, destUri: Uri): Long =
    withContext(Dispatchers.IO) {
      val bytes = readAssetBytes(item.source)
      context.contentResolver.openOutputStream(destUri)?.use { out ->
        out.write(bytes)
      } ?: error("Unable to open output stream for ${item.name}")
      bytes.size.toLong()
    }

  suspend fun loadPartsCatalogs(catalog: List<EvoAssetItem>): List<com.example.model.EvoPartsCatalog> =
    withContext(Dispatchers.IO) {
      val partCandidates =
        catalog.filter { item ->
          item.name.equals("parts.txt", ignoreCase = true) ||
            item.relativePath.replace('\\', '/').endsWith("/parts.txt", ignoreCase = true)
        }
      if (partCandidates.isEmpty()) return@withContext emptyList()

      val locCandidates =
        catalog.filter { item ->
          item.name.equals("parts.loc", ignoreCase = true) ||
            item.relativePath.replace('\\', '/').endsWith("/parts.loc", ignoreCase = true)
        }

      // Prefer loose filesystem overrides before POD entries, then keep all unique sources
      val ordered =
        partCandidates.sortedBy { item ->
          when (item.source) {
            is AssetSource.DocumentUri -> 0
            is AssetSource.LocalFile -> 1
            is AssetSource.PodEntrySource -> 2
            is AssetSource.BundledAsset -> 3
          }
        }

      ordered.mapNotNull { item ->
        runCatching {
          val text = readAssetText(item.source)
          if (text.isBlank()) return@mapNotNull null

          val parentPrefix = item.relativePath.replace('\\', '/').substringBeforeLast('/', "")
          val locItem =
            locCandidates.firstOrNull { loc ->
              val locParent = loc.relativePath.replace('\\', '/').substringBeforeLast('/', "")
              locParent.equals(parentPrefix, ignoreCase = true)
            } ?: locCandidates.firstOrNull()

          val locText = locItem?.let { runCatching { readAssetText(it.source) }.getOrNull() }
          com.example.parser.PartsTxtParser.parse(
            fileName = item.name,
            text = text,
            sourcePath = item.relativePath,
            locText = locText,
            locFileName = locItem?.relativePath,
          )
        }.getOrNull()?.takeIf { it.parts.isNotEmpty() || textIsNonEmpty(item) }
      }
    }

  private suspend fun textIsNonEmpty(item: EvoAssetItem): Boolean =
    runCatching { item.sizeBytes > 0L }.getOrDefault(false)

  private fun findOrCreateSubdir(treeUri: Uri, parentDocUri: Uri, dirName: String): Uri {
    val parentDocId = DocumentsContract.getDocumentId(parentDocUri)
    val childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(treeUri, parentDocId)
    val projection =
      arrayOf(
        DocumentsContract.Document.COLUMN_DOCUMENT_ID,
        DocumentsContract.Document.COLUMN_DISPLAY_NAME,
        DocumentsContract.Document.COLUMN_MIME_TYPE,
      )
    context.contentResolver.query(childrenUri, projection, null, null, null)?.use { cursor ->
      val idCol = cursor.getColumnIndexOrThrow(DocumentsContract.Document.COLUMN_DOCUMENT_ID)
      val nameCol = cursor.getColumnIndexOrThrow(DocumentsContract.Document.COLUMN_DISPLAY_NAME)
      val mimeCol = cursor.getColumnIndexOrThrow(DocumentsContract.Document.COLUMN_MIME_TYPE)
      while (cursor.moveToNext()) {
        if (
          cursor.getString(mimeCol) == DocumentsContract.Document.MIME_TYPE_DIR &&
            cursor.getString(nameCol) == dirName
        ) {
          return DocumentsContract.buildDocumentUriUsingTree(treeUri, cursor.getString(idCol))
        }
      }
    }
    return DocumentsContract.createDocument(
      context.contentResolver,
      parentDocUri,
      DocumentsContract.Document.MIME_TYPE_DIR,
      dirName,
    ) ?: error("Unable to create folder $dirName")
  }

  private fun sanitizeRelativeExportPath(relativePath: String, fallbackName: String): String {
    val cleanSegments =
      relativePath
        .replace('\\', '/')
        .split('/')
        .map { it.trim() }
        .filter { it.isNotEmpty() && it != "." && it != ".." }
    return if (cleanSegments.isEmpty()) fallbackName else cleanSegments.joinToString("/")
  }

  private fun deduplicatePath(path: String, used: MutableSet<String>): String {
    if (used.add(path)) return path
    val dir = path.substringBeforeLast('/', "")
    val name = path.substringAfterLast('/')
    val stem = name.substringBeforeLast('.', name)
    val ext = if (name.contains('.')) ".${name.substringAfterLast('.')}" else ""
    var idx = 2
    while (true) {
      val candidateName = "${stem}_$idx$ext"
      val candidate = if (dir.isEmpty()) candidateName else "$dir/$candidateName"
      if (used.add(candidate)) return candidate
      idx++
    }
  }

  private fun mimeTypeForExtension(ext: String): String {
    // Only use standard MIME types whose MimeTypeMap extension matches the exact extension.
    // Using "text/plain" for .SMF/.TRK/.LVL causes Android SAF ExternalStorageProvider to append ".txt".
    return when (ext.lowercase()) {
      "txt" -> "text/plain"
      "wav" -> "audio/wav"
      "bmp" -> "image/bmp"
      "png" -> "image/png"
      "jpg",
      "jpeg" -> "image/jpeg"
      "zip" -> "application/zip"
      else -> "application/x-evo4x4"
    }
  }
}
