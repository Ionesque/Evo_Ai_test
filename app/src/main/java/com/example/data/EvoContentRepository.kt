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
import com.example.model.EvoTrackData
import com.example.model.EvoTruckSpec
import com.example.model.MountedPodInfo
import com.example.model.RawPixelFormat
import com.example.parser.SmfModelParser
import com.example.parser.TrackAndTruckParser
import com.example.parser.UncompressedAudioParser
import com.example.parser.UncompressedImageDecoder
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

  suspend fun loadModel3D(item: EvoAssetItem, catalog: List<EvoAssetItem>): Pair<EvoModel3D, DecodedTexture?> =
    withContext(Dispatchers.IO) {
      val text = readAssetText(item.source)
      val model = SmfModelParser.parse(item.name, text)
      val matchedTexture =
        model.textureRefs.firstNotNullOfOrNull { ref ->
          findMatchingAsset(ref, item, catalog)?.let { texItem ->
            decodeTextureAuto(texItem, catalog)
          }
        }
      model to matchedTexture
    }

  suspend fun loadTrackData(item: EvoAssetItem, catalog: List<EvoAssetItem>): Pair<EvoTrackData, DecodedTexture?> =
    withContext(Dispatchers.IO) {
      val text = readAssetText(item.source)
      val initialTrack = TrackAndTruckParser.parseTrack(item.name, text, null)
      val hmBytes =
        initialTrack.heightmapName?.let { hmRef ->
          findMatchingAsset(hmRef, item, catalog)?.let { readAssetBytes(it.source) }
        }
      val finalTrack =
        if (hmBytes != null) {
          TrackAndTruckParser.parseTrack(item.name, text, hmBytes)
        } else {
          initialTrack
        }
      val groundTex =
        finalTrack.groundTextureName?.let { texRef ->
          findMatchingAsset(texRef, item, catalog)?.let { decodeTextureAuto(it, catalog) }
        }
      finalTrack to groundTex
    }

  suspend fun loadTruckSpec(item: EvoAssetItem): EvoTruckSpec =
    withContext(Dispatchers.IO) {
      TrackAndTruckParser.parseTruckSpec(item.name, readAssetText(item.source))
    }

  suspend fun decodeTextureAuto(
    item: EvoAssetItem,
    catalog: List<EvoAssetItem>,
    overrideWidth: Int? = null,
    overrideHeight: Int? = null,
    overrideFormat: RawPixelFormat? = null,
    overridePaletteItem: EvoAssetItem? = null,
  ): DecodedTexture? =
    withContext(Dispatchers.IO) {
      val bytes = readAssetBytes(item.source)
      if (bytes.isEmpty()) return@withContext null

      when (item.extension) {
        "tga" -> UncompressedImageDecoder.decodeTga(item.name, bytes)
        "bmp",
        "png",
        "jpg",
        "jpeg" -> UncompressedImageDecoder.decodeBmpOrStandardImage(item.name, bytes)
        "act" -> {
          val pal = UncompressedImageDecoder.parseActPalette(bytes) ?: return@withContext null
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
          val paletteBytes = paletteItem?.let { readAssetBytes(it.source) }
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
          )
        }
      }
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

  private fun findMatchingAsset(
    reference: String,
    originItem: EvoAssetItem,
    catalog: List<EvoAssetItem>,
  ): EvoAssetItem? {
    val normalizedRef = reference.replace('\\', '/').trim().trimStart('/')
    if (normalizedRef.isEmpty()) return null
    val originPod = podContainerPrefix(originItem)

    // 1. Same POD archive relative path match
    if (originPod != null) {
      catalog.firstOrNull {
        podContainerPrefix(it) == originPod &&
          it.relativePath.endsWith("/$normalizedRef", ignoreCase = true)
      }?.let { return it }
    }

    // 2. Suffix path match across catalog
    catalog.firstOrNull {
      it.relativePath.endsWith("/$normalizedRef", ignoreCase = true) ||
        it.relativePath.equals(normalizedRef, ignoreCase = true)
    }?.let { return it }

    // 3. Filename match (prefer same POD)
    val cleanFileName = normalizedRef.substringAfterLast('/')
    if (originPod != null) {
      catalog.firstOrNull {
        podContainerPrefix(it) == originPod &&
          it.name.equals(cleanFileName, ignoreCase = true)
      }?.let { return it }
    }
    catalog.firstOrNull { it.name.equals(cleanFileName, ignoreCase = true) }?.let { return it }

    // 4. Stem match for textures
    val refStem = cleanFileName.substringBeforeLast('.')
    return catalog.firstOrNull {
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
    return when (ext.lowercase()) {
      "smf",
      "lvl",
      "sit",
      "scn",
      "trk",
      "txt",
      "ini",
      "cfg",
      "lst" -> "text/plain"
      "wav" -> "audio/wav"
      "bmp" -> "image/bmp"
      "png" -> "image/png"
      "jpg",
      "jpeg" -> "image/jpeg"
      "zip" -> "application/zip"
      else -> "application/octet-stream"
    }
  }
}
