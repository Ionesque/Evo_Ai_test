package com.example.parser

import com.example.model.EvoAddonPart
import com.example.model.EvoPartsCatalog

/**
 * Multi-format parser for Terminal Reality 4x4 Evolution / Evo 2 `parts.txt` definitions
 * (paired-line TRI blocks, indexed `part[N].*` blocks, INI `[Section]` blocks,
 * braced `{ ... }` blocks, and tab/comma-delimited upgrade tables) with optional `parts.loc` merging.
 */
object PartsTxtParser {

  private val NULL_TOKENS = setOf("none", "null", "n/a", "na", "0", "-", "nil", "empty", "")

  fun parse(
    fileName: String,
    text: String,
    sourcePath: String = fileName,
    locText: String? = null,
    locFileName: String? = null,
  ): EvoPartsCatalog {
    val cleanText = text.removePrefix("\uFEFF")
    val locMap = if (!locText.isNullOrBlank()) parseLocalization(locText) else emptyMap()

    val rawLines =
      cleanText
        .lineSequence()
        .map { it.replace('\r', ' ') }
        .toList()

    val strippedLines =
      rawLines
        .map { stripComment(it).trim() }
        .filter { it.isNotEmpty() }

    val (parsedParts, detectedFormat) =
      when {
        looksLikeBracedBlocks(strippedLines) -> parseBracedBlocks(strippedLines) to "TRI Braced Block Format"
        looksLikeIndexedTriArray(strippedLines) -> parseIndexedTriBlocks(strippedLines) to "TRI Indexed Part Array"
        looksLikeIniSections(strippedLines) -> parseIniSections(strippedLines) to "INI Sectioned Parts Spec"
        looksLikeDelimitedTable(strippedLines) -> parseDelimitedTable(rawLines) to "TRI Delimited Parts Table"
        else -> parsePairedKeyValueBlocks(strippedLines) to "TRI Paired-Line Parts Spec"
      }

    // Fallback: if primary heuristic yielded 0 parts, try alternate strategies
    val effectiveParts =
      if (parsedParts.isNotEmpty()) {
        parsedParts
      } else {
        parseDelimitedTable(rawLines).ifEmpty {
          parsePairedKeyValueBlocks(strippedLines)
        }
      }

    val normalized = normalizeAndEnrichParts(effectiveParts, locMap)
    val categories =
      normalized
        .map { it.category }
        .distinct()
        .sorted()

    val summaryNote =
      buildString {
        append("${normalized.size} part(s) across ${categories.size} category(ies)")
        val gated = normalized.count { it.prerequisites.isNotEmpty() }
        append(" • $gated gated by prerequisite(s)")
        if (locFileName != null) append(" • localized via $locFileName")
      }

    return EvoPartsCatalog(
      sourceFileName = fileName,
      sourcePath = sourcePath,
      formatLabel = detectedFormat,
      parts = normalized,
      categories = categories,
      locFileName = locFileName,
      rawNotes = summaryNote,
    )
  }

  private fun stripComment(line: String): String {
    var inQuotes = false
    for (i in line.indices) {
      val c = line[i]
      if (c == '"') {
        inQuotes = !inQuotes
      } else if (!inQuotes) {
        if (c == ';') return line.substring(0, i)
        if (c == '/' && i + 1 < line.length && line[i + 1] == '/') {
          return line.substring(0, i)
        }
        if (c == '#' && i == 0) return ""
      }
    }
    return line
  }

  private fun looksLikeBracedBlocks(lines: List<String>): Boolean =
    lines.any { it.contains('{') } && lines.any { it.contains('}') }

  private fun looksLikeIndexedTriArray(lines: List<String>): Boolean =
    lines.any { line ->
      val lower = line.lowercase()
      lower.matches(Regex("^part(s)?\\[\\d+]\\..*"))
    }

  private fun looksLikeIniSections(lines: List<String>): Boolean {
    val sectionCount = lines.count { it.startsWith("[") && it.endsWith("]") }
    val kvCount = lines.count { it.contains('=') }
    return sectionCount >= 1 && kvCount >= 1
  }

  private fun looksLikeDelimitedTable(lines: List<String>): Boolean {
    val tabLines = lines.count { it.count { ch -> ch == '\t' } >= 2 }
    if (tabLines >= 2) return true
    val multiCommaLines =
      lines.count { line ->
        !line.contains('=') && splitDelimitedRow(line, ',').size >= 3
      }
    return multiCommaLines >= 2
  }

  private fun parseBracedBlocks(lines: List<String>): List<MutablePartBuilder> {
    val builders = mutableListOf<MutablePartBuilder>()
    var current: MutablePartBuilder? = null
    var pendingHeader: String? = null
    var idx = 0

    while (idx < lines.size) {
      val line = lines[idx]
      when {
        line == "{" -> {
          current = MutablePartBuilder(id = pendingHeader ?: "Part_${builders.size + 1}")
          pendingHeader = null
        }
        line.endsWith("{") -> {
          val idToken = line.dropLast(1).trim().trim('"', '\'')
          current = MutablePartBuilder(id = idToken.ifBlank { pendingHeader ?: "Part_${builders.size + 1}" })
          pendingHeader = null
        }
        line == "}" || line.startsWith("}") -> {
          current?.let { builders += it }
          current = null
        }
        current != null -> {
          val eqIdx = line.indexOf('=')
          if (eqIdx > 0) {
            val k = line.substring(0, eqIdx).trim()
            val v = line.substring(eqIdx + 1).trim().trim('"', '\'')
            current.applyField(k, v)
          } else if (idx + 1 < lines.size && !lines[idx + 1].contains('}') && !lines[idx + 1].contains('=')) {
            val next = lines[idx + 1].trim().trim('"', '\'')
            if (isKnownFieldKey(line)) {
              current.applyField(line, next)
              idx++
            } else {
              val wsParts = line.split(Regex("\\s+"), limit = 2)
              if (wsParts.size == 2) current.applyField(wsParts[0], wsParts[1].trim('"', '\''))
            }
          }
        }
        else -> {
          pendingHeader = line.trim('"', '\'')
        }
      }
      idx++
    }
    current?.let { builders += it }
    return builders
  }

  private fun parseIndexedTriBlocks(lines: List<String>): List<MutablePartBuilder> {
    val map = linkedMapOf<Int, MutablePartBuilder>()
    var i = 0
    while (i < lines.size) {
      val line = lines[i]
      val match = Regex("^parts?\\[(\\d+)]\\.(.+)$", RegexOption.IGNORE_CASE).find(line)
      if (match != null) {
        val index = match.groupValues[1].toIntOrNull() ?: 0
        val fieldPart = match.groupValues[2].trim()
        val builder = map.getOrPut(index) { MutablePartBuilder(id = "Part_$index") }
        val eqIdx = fieldPart.indexOf('=')
        if (eqIdx > 0) {
          builder.applyField(fieldPart.substring(0, eqIdx).trim(), fieldPart.substring(eqIdx + 1).trim())
        } else if (i + 1 < lines.size) {
          val value = lines[i + 1].trim().trim('"', '\'')
          builder.applyField(fieldPart, value)
          i++
        }
      }
      i++
    }
    return map.values.toList()
  }

  private fun parseIniSections(lines: List<String>): List<MutablePartBuilder> {
    val builders = mutableListOf<MutablePartBuilder>()
    var current: MutablePartBuilder? = null
    var activeSectionCategory: String? = null
    var i = 0

    while (i < lines.size) {
      val line = lines[i]
      if (line.startsWith("[") && line.endsWith("]")) {
        val secName = line.removePrefix("[").removeSuffix("]").trim()
        val lowerSec = secName.lowercase()
        if (lowerSec in setOf("parts", "partlist", "categories", "header", "general", "settings")) {
          activeSectionCategory = null
        } else if (isCategorySectionName(lowerSec)) {
          activeSectionCategory = normalizeCategory(secName)
        } else {
          current?.let { if (it.hasMeaningfulData()) builders += it }
          current = MutablePartBuilder(id = secName, category = activeSectionCategory)
        }
        i++
        continue
      }

      val eqIdx = line.indexOf('=')
      if (eqIdx > 0) {
        val key = line.substring(0, eqIdx).trim()
        val value = line.substring(eqIdx + 1).trim().trim('"', '\'')
        val lowerKey = key.lowercase()
        if (
          current == null ||
          (lowerKey in START_OF_PART_KEYS && current.hasAnyField(START_OF_PART_KEYS)) ||
          (lowerKey == "name" && current.hasAnyField(setOf("name", "cost", "price", "prereq", "prerequisites")))
        ) {
          current?.let { if (it.hasMeaningfulData()) builders += it }
          current = MutablePartBuilder(id = value, category = activeSectionCategory)
        } else {
          current.applyField(key, value)
        }
      } else if (activeSectionCategory != null) {
        val delim = if (line.contains('\t')) '\t' else ','
        val cols = splitDelimitedRow(line, delim)
        if (cols.size >= 2) {
          builders += parsePositionalRow(cols, defaultCategory = activeSectionCategory)
        }
      }
      i++
    }
    current?.let { if (it.hasMeaningfulData()) builders += it }
    return builders
  }

  private fun parsePairedKeyValueBlocks(lines: List<String>): List<MutablePartBuilder> {
    val builders = mutableListOf<MutablePartBuilder>()
    var current: MutablePartBuilder? = null
    var i = 0

    while (i < lines.size) {
      val keyLine = lines[i]
      val lower = keyLine.lowercase()

      if (lower == "version" || lower == "numparts" || lower == "partcount" || lower == "partslist[]") {
        // Consume scalar count lines like `version / 6` or `numParts / 24`
        if (lower != "partslist[]" && i + 1 < lines.size && lines[i + 1].toIntOrNull() != null) {
          i += 2
          continue
        }
        i++
        continue
      }

      val eqIdx = keyLine.indexOf('=')
      if (eqIdx > 0) {
        val key = keyLine.substring(0, eqIdx).trim()
        val value = keyLine.substring(eqIdx + 1).trim().trim('"', '\'')
        val kLower = key.lowercase()
        val startsNew =
          kLower in START_OF_PART_KEYS ||
            (kLower == "name" && (current == null || current.hasAnyField(setOf("name", "cost", "price", "prereq", "prerequisites"))))
        if (startsNew) {
          current?.let { if (it.hasMeaningfulData()) builders += it }
          current = MutablePartBuilder(id = value)
        } else {
          current?.applyField(key, value)
        }
        i++
        continue
      }

      val startsPairedNew =
        isStartOfPartKey(lower) ||
          (lower == "name" && (current == null || current.hasAnyField(setOf("name", "cost", "price", "prereq", "prerequisites"))))
      if (startsPairedNew && i + 1 < lines.size) {
        current?.let { if (it.hasMeaningfulData()) builders += it }
        val nextVal = lines[i + 1].trim().trim('"', '\'')
        current = MutablePartBuilder(id = nextVal)
        i += 2
        continue
      }

      if (current != null && lower in setOf("prereqlist[]", "prereqs[]", "requires[]") && i + 1 < lines.size) {
        var j = i + 1
        while (j < lines.size && !isKnownFieldKey(lines[j]) && !isStartOfPartKey(lines[j].lowercase())) {
          val tok = lines[j].trim().trim('"', '\'')
          if (tok.lowercase() !in NULL_TOKENS) current.prerequisites += tok
          j++
        }
        i = j
        continue
      }

      if (current != null && isKnownFieldKey(keyLine) && i + 1 < lines.size) {
        val nextVal = lines[i + 1].trim().trim('"', '\'')
        current.applyField(keyLine, nextVal)
        i += 2
        continue
      }

      i++
    }
    current?.let { if (it.hasMeaningfulData()) builders += it }
    return builders
  }

  private fun parseDelimitedTable(rawLines: List<String>): List<MutablePartBuilder> {
    var headers: List<String>? = null
    val dataRows = mutableListOf<List<String>>()
    var detectedDelimiter: Char? = null

    for (raw in rawLines) {
      val trimmed = raw.trim()
      if (trimmed.isEmpty()) continue

      // Comment line might actually be a column header! e.g., `// id, name, category, cost, prereq`
      if (trimmed.startsWith("//") || trimmed.startsWith(";") || trimmed.startsWith("#")) {
        val commentBody = trimmed.trimStart('/', ';', '#', ' ').trim()
        val delim = if (commentBody.contains('\t')) '\t' else ','
        val cols = splitDelimitedRow(commentBody, delim)
        if (headers == null && looksLikeHeaderRow(cols)) {
          headers = cols.map { it.lowercase().trim() }
          detectedDelimiter = delim
        }
        continue
      }

      val line = stripComment(trimmed).trim()
      if (line.isEmpty()) continue
      // Skip standalone count line
      if (line.toIntOrNull() != null) continue

      val delim =
        detectedDelimiter
          ?: when {
            line.contains('\t') -> '\t'
            else -> ','
          }
      val cols = splitDelimitedRow(line, delim)
      if (cols.size < 2) continue

      if (headers == null && dataRows.isEmpty() && looksLikeHeaderRow(cols)) {
        headers = cols.map { it.lowercase().trim() }
        detectedDelimiter = delim
        continue
      }
      dataRows += cols
    }

    if (dataRows.isEmpty()) return emptyList()

    return dataRows.mapIndexed { rowIdx, cols ->
      if (headers != null) {
        val builder = MutablePartBuilder(id = "Part_${rowIdx + 1}")
        cols.forEachIndexed { colIdx, rawVal ->
          val headerName = headers!!.getOrNull(colIdx) ?: return@forEachIndexed
          val v = rawVal.trim().trim('"', '\'')
          when {
            headerName in listOf("id", "partid", "part_id", "partname", "part", "code", "internal", "internalname") -> {
              if (v.isNotBlank()) builder.id = v
            }
            headerName in listOf("name", "displayname", "display_name", "title", "label") -> {
              if (builder.id.startsWith("Part_") && !v.contains(' ')) builder.id = v
              builder.displayName = v
            }
            else -> builder.applyField(headerName, v)
          }
        }
        builder
      } else {
        parsePositionalRow(cols)
      }
    }
  }

  private fun parsePositionalRow(
    cols: List<String>,
    defaultCategory: String? = null,
  ): MutablePartBuilder {
    val clean = cols.map { it.trim().trim('"', '\'') }
    val id = clean.firstOrNull { it.isNotBlank() } ?: "Part"
    val builder = MutablePartBuilder(id = id, category = defaultCategory)

    // Look for integer cost column, category column, displayName, and prereq column
    val remaining = clean.drop(1)
    var costFound = false
    for (col in remaining) {
      val lower = col.lowercase()
      val intVal = col.replace("$", "").replace(",", "").toIntOrNull()
      when {
        !costFound && intVal != null && intVal >= 50 -> {
          builder.cost = intVal
          costFound = true
        }
        builder.category == null && isLikelyCategoryToken(lower) -> {
          builder.category = normalizeCategory(col)
        }
        lower.startsWith("req:") || lower.startsWith("prereq:") -> {
          val reqBody = col.substringAfter(':').trim()
          parseIdList(reqBody).forEach { builder.prerequisites += it }
        }
        builder.displayName == null && col.contains(' ') && col.length in 3..64 -> {
          builder.displayName = col
        }
        lower !in NULL_TOKENS && col.isNotBlank() -> {
          // If it looks like identifier(s) (no spaces or '+' / ',' separated tokens), treat as prereq or desc
          val tokens = parseIdList(col)
          if (tokens.isNotEmpty() && tokens.all { it.matches(Regex("[A-Za-z0-9_\\-]+")) && it.length <= 40 }) {
            builder.prerequisites += tokens
          } else if (builder.description.isBlank()) {
            builder.description = col
          }
        }
      }
    }
    return builder
  }

  private fun looksLikeHeaderRow(cols: List<String>): Boolean {
    if (cols.size < 2) return false
    val lowerSet = cols.map { it.lowercase().trim() }.toSet()
    val headerKeywords =
      setOf(
        "id", "part", "partid", "part_id", "partname", "name", "displayname", "title",
        "category", "type", "slot", "group", "cost", "price",
        "prereq", "prereqs", "prerequisite", "prerequisites", "requires", "required",
        "description", "desc", "tier", "level",
      )
    return lowerSet.count { it in headerKeywords } >= 2
  }

  private fun splitDelimitedRow(line: String, delimiter: Char): List<String> {
    val result = mutableListOf<String>()
    val sb = StringBuilder()
    var inQuotes = false
    for (i in line.indices) {
      val c = line[i]
      when {
        c == '"' && !inQuotes && sb.isBlank() -> {
          inQuotes = true
          sb.append(c)
        }
        c == '"' && inQuotes && (i + 1 == line.length || line[i + 1] == delimiter) -> {
          inQuotes = false
          sb.append(c)
        }
        c == delimiter && !inQuotes -> {
          result += sb.toString().trim()
          sb.clear()
        }
        else -> sb.append(c)
      }
    }
    result += sb.toString().trim()
    return result
  }

  private fun parseLocalization(locText: String): Map<String, Pair<String, String>> {
    val map = mutableMapOf<String, Pair<String, String>>()
    for (raw in locText.lineSequence()) {
      val line = stripComment(raw).trim()
      if (line.isEmpty()) continue
      val eqIdx = line.indexOf('=')
      if (eqIdx > 0) {
        val k = line.substring(0, eqIdx).trim().removePrefix("PART_").removePrefix("part_")
        val v = line.substring(eqIdx + 1).trim().trim('"', '\'')
        val parts = v.split('|', limit = 2)
        map[k.lowercase()] = parts[0].trim() to (parts.getOrNull(1)?.trim() ?: "")
      } else {
        val quoted = Regex("^([A-Za-z0-9_\\-]+)\\s+\"([^\"]+)\"(?:\\s+\"([^\"]+)\")?").find(line)
        if (quoted != null) {
          val k = quoted.groupValues[1].removePrefix("PART_").removePrefix("part_")
          map[k.lowercase()] = quoted.groupValues[2] to quoted.groupValues[3]
        }
      }
    }
    return map
  }

  private fun normalizeAndEnrichParts(
    builders: List<MutablePartBuilder>,
    locMap: Map<String, Pair<String, String>>,
  ): List<EvoAddonPart> {
    val deduped = linkedMapOf<String, MutablePartBuilder>()
    for (b in builders) {
      val cleanId = b.id.trim().trim('"', '\'')
      if (cleanId.isEmpty() || cleanId.lowercase() in NULL_TOKENS) continue
      deduped[cleanId.lowercase()] = b.apply { id = cleanId }
    }

    val idByLower = deduped.values.associate { it.id.lowercase() to it.id }

    return deduped.values.map { b ->
      val locEntry = locMap[b.id.lowercase()]
      val displayName =
        locEntry?.first?.takeIf { it.isNotBlank() }
          ?: b.displayName?.takeIf { it.isNotBlank() }
          ?: humanizePartId(b.id)
      val desc =
        locEntry?.second?.takeIf { it.isNotBlank() }
          ?: b.description.takeIf { it.isNotBlank() }
          ?: ""
      val resolvedCategory = b.category?.takeIf { it.isNotBlank() } ?: inferCategoryFromId(b.id)

      val resolvedPrereqs =
        b.prerequisites
          .mapNotNull { token ->
            val clean = token.trim()
            if (clean.lowercase() in NULL_TOKENS || clean.equals(b.id, ignoreCase = true)) {
              null
            } else {
              idByLower[clean.lowercase()] ?: clean
            }
          }
          .distinct()

      val resolvedIncompat =
        b.incompatibles
          .mapNotNull { token ->
            val clean = token.trim()
            if (clean.lowercase() in NULL_TOKENS || clean.equals(b.id, ignoreCase = true)) {
              null
            } else {
              idByLower[clean.lowercase()] ?: clean
            }
          }
          .distinct()

      EvoAddonPart(
        id = b.id,
        displayName = displayName,
        category = resolvedCategory,
        cost = b.cost,
        tier = b.tier,
        description = desc,
        prerequisites = resolvedPrereqs,
        incompatibles = resolvedIncompat,
        statModifiers = b.stats.distinctBy { it.first },
        compatibilityHint = b.compatibilityHint,
      )
    }
  }

  private fun parseIdList(raw: String): List<String> =
    raw
      .split(Regex("[,;+|/&]+"))
      .map { it.trim().trim('"', '\'') }
      .filter { it.isNotEmpty() && it.lowercase() !in NULL_TOKENS }

  private fun humanizePartId(id: String): String =
    id
      .replace('_', ' ')
      .replace(Regex("(?<=\\d)(?=[A-Za-z])"), "\" ")
      .replace(Regex("(?<=[a-z])(?=[A-Z])"), " ")
      .trim()

  private fun inferCategoryFromId(id: String): String {
    val l = id.lowercase()
    return when {
      l.contains("tire") || l.contains("wheel") || l.contains("rim") -> "Tires & Wheels"
      l.contains("lift") || l.contains("spring") || l.contains("shock") || l.contains("susp") || l.contains("sway") -> "Suspension"
      l.contains("gear") || l.contains("diff") || l.contains("axle") || l.contains("trans") || l.contains("clutch") || l.contains("transfer") -> "Drivetrain"
      l.contains("brake") || l.contains("rotor") || l.contains("caliper") -> "Brakes"
      l.contains("intake") || l.contains("header") || l.contains("exhaust") || l.contains("ecu") ||
        l.contains("head") || l.contains("throttle") || l.contains("turbo") || l.contains("supercharger") ||
        l.contains("cam") || l.contains("engine") || l.contains("nitrous") || l.contains("carb") ||
        l.contains("piston") || l.contains("intercooler") -> "Engine & Intake"
      l.contains("skid") || l.contains("bush") || l.contains("bumper") || l.contains("light") ||
        l.contains("winch") || l.contains("cage") || l.contains("snorkel") -> "Armor & Exterior"
      else -> "General Upgrades"
    }
  }

  private fun isLikelyCategoryToken(lower: String): Boolean =
    lower in setOf(
      "engine", "intake", "exhaust", "suspension", "lift", "tires", "tire", "wheels",
      "drivetrain", "transmission", "differential", "brakes", "brake", "armor", "exterior",
      "ecu", "electronics", "misc", "accessories", "body", "chassis",
    )

  private fun isCategorySectionName(lower: String): Boolean =
    lower in setOf(
      "tires", "tires & wheels", "suspension", "engine", "engine & intake",
      "exhaust", "drivetrain", "transmission", "brakes", "armor", "exterior", "accessories",
    )

  private fun normalizeCategory(raw: String): String {
    val t = raw.trim()
    val l = t.lowercase()
    return when {
      l.contains("tire") || l.contains("wheel") -> "Tires & Wheels"
      l.contains("susp") || l.contains("lift") || l.contains("spring") -> "Suspension"
      l.contains("drive") || l.contains("trans") || l.contains("diff") || l.contains("gear") -> "Drivetrain"
      l.contains("brake") -> "Brakes"
      l.contains("engine") || l.contains("intake") || l.contains("exhaust") || l.contains("ecu") -> "Engine & Intake"
      l.contains("armor") || l.contains("ext") || l.contains("body") -> "Armor & Exterior"
      else -> t.replaceFirstChar { if (it.isLowerCase()) it.titlecase() else it.toString() }
    }
  }

  private fun isStartOfPartKey(lower: String): Boolean = lower in START_OF_PART_KEYS

  private fun isKnownFieldKey(raw: String): Boolean {
    val l = raw.trim().lowercase()
    return l in START_OF_PART_KEYS ||
      l in setOf(
        "displayname", "display_name", "title", "label",
        "category", "parttype", "type", "slot", "group",
        "cost", "price", "value", "tier", "level",
        "desc", "description", "notes", "info",
        "prereq", "prereqs", "prerequisite", "prerequisites", "requires", "required", "requiredpart", "req",
        "incompatible", "incompatibles", "excludes", "conflicts", "conflict", "replaces",
        "hp", "horsepower", "torque", "weight", "acceleration", "topspeed", "handling", "traction", "clearance",
        "trucks", "classes", "compatibility", "truckclass",
      )
  }

  private val START_OF_PART_KEYS =
    setOf("partname", "part_name", "partid", "part_id", "internalname", "id", "part")

  private class MutablePartBuilder(
    var id: String,
    var displayName: String? = null,
    var category: String? = null,
    var cost: Int? = null,
    var tier: Int? = null,
    var description: String = "",
    var compatibilityHint: String? = null,
  ) {
    val prerequisites = mutableListOf<String>()
    val incompatibles = mutableListOf<String>()
    val stats = mutableListOf<Pair<String, String>>()
    private val seenFields = mutableSetOf<String>()

    fun hasAnyField(keys: Set<String>): Boolean = keys.any { it in seenFields }

    fun hasMeaningfulData(): Boolean =
      id.isNotBlank() && (cost != null || category != null || displayName != null || prerequisites.isNotEmpty() || stats.isNotEmpty())

    fun applyField(rawKey: String, rawValue: String) {
      val key = rawKey.trim().lowercase()
      val value = rawValue.trim().trim('"', '\'')
      seenFields += key
      if (value.isEmpty()) return

      when (key) {
        "id", "partid", "part_id", "partname", "part_name", "internalname" -> id = value
        "name", "displayname", "display_name", "title", "label" -> {
          if (id.startsWith("Part_") && !value.contains(' ')) id = value
          displayName = value
        }
        "category", "parttype", "type", "slot", "group" -> category = normalizeCategory(value)
        "cost", "price", "value" -> cost = value.replace("$", "").replace(",", "").toIntOrNull()
        "tier", "level" -> tier = value.toIntOrNull()
        "desc", "description", "notes", "info" -> description = value
        "prereq", "prereqs", "prerequisite", "prerequisites", "requires", "required", "requiredpart", "req" -> {
          prerequisites += parseIdList(value)
        }
        "incompatible", "incompatibles", "excludes", "conflicts", "conflict", "replaces" -> {
          incompatibles += parseIdList(value)
        }
        "trucks", "classes", "compatibility", "truckclass" -> compatibilityHint = value
        "hp", "horsepower" -> stats += "HP" to value
        "torque" -> stats += "Torque" to value
        "weight" -> stats += "Weight" to value
        "acceleration", "accel" -> stats += "Accel" to value
        "topspeed", "speed" -> stats += "Top Speed" to value
        "handling" -> stats += "Handling" to value
        "traction" -> stats += "Traction" to value
        "clearance", "lift" -> stats += "Lift/Clearance" to value
      }
    }
  }
}
