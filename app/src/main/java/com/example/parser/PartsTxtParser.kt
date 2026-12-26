package com.example.parser

import com.example.model.EvoAddonPart
import com.example.model.EvoPartsCatalog
import com.example.model.PrereqExpr

/**
 * Recursive-descent parser and evaluator for boolean prerequisite expressions found in
 * Terminal Reality `PARTS.TXT`, e.g.:
 *   `( ( FiberglassHood | CarbonHood ) & ( 2LiftKit | 4LiftKit ) ) | ( 8LiftKit | 10LiftKit )`
 */
object PrerequisiteExpressionParser {

  private sealed interface Token {
    data object LParen : Token
    data object RParen : Token
    data object And : Token
    data object Or : Token
    data class Ident(val value: String) : Token
  }

  private val NULL_VALUES = setOf("none", "null", "n/a", "na", "-", "nil", "empty", "")

  fun parse(raw: String): PrereqExpr? {
    val trimmed = raw.trim()
    if (trimmed.lowercase() in NULL_VALUES) return null
    val tokens = tokenize(trimmed)
    if (tokens.isEmpty()) return null
    return ExprCursor(tokens).parseOr()
  }

  private class ExprCursor(private val tokens: List<Token>) {
    private var pos = 0

    private fun peek(): Token? = tokens.getOrNull(pos)

    private fun consume(): Token = tokens[pos++]

    fun parseOr(): PrereqExpr? {
      val terms = mutableListOf<PrereqExpr>()
      val first = parseAnd() ?: return null
      terms += first
      while (peek() === Token.Or) {
        consume()
        val next = parseAnd() ?: break
        terms += next
      }
      return if (terms.size == 1) terms[0] else PrereqExpr.Or(flattenOr(terms))
    }

    private fun parseAnd(): PrereqExpr? {
      val terms = mutableListOf<PrereqExpr>()
      val first = parsePrimary() ?: return null
      terms += first
      while (peek() === Token.And) {
        consume()
        val next = parsePrimary() ?: break
        terms += next
      }
      return if (terms.size == 1) terms[0] else PrereqExpr.And(flattenAnd(terms))
    }

    private fun parsePrimary(): PrereqExpr? =
      when (peek()) {
        is Token.LParen -> {
          consume()
          val inner = parseOr()
          if (peek() === Token.RParen) consume()
          inner
        }
        is Token.Ident -> PrereqExpr.PartRef((consume() as Token.Ident).value)
        else -> null
      }
  }

  private fun flattenOr(terms: List<PrereqExpr>): List<PrereqExpr> {
    val out = mutableListOf<PrereqExpr>()
    terms.forEach { if (it is PrereqExpr.Or) out.addAll(it.terms) else out.add(it) }
    return out
  }

  private fun flattenAnd(terms: List<PrereqExpr>): List<PrereqExpr> {
    val out = mutableListOf<PrereqExpr>()
    terms.forEach { if (it is PrereqExpr.And) out.addAll(it.terms) else out.add(it) }
    return out
  }

  private fun tokenize(input: String): List<Token> {
    val out = mutableListOf<Token>()
    val sb = StringBuilder()
    fun flushIdent() {
      val v = sb.toString().trim()
      sb.clear()
      if (v.isNotEmpty() && v.lowercase() !in NULL_VALUES) {
        when (v.lowercase()) {
          "and", "&&" -> out += Token.And
          "or", "||" -> out += Token.Or
          else -> out += Token.Ident(v)
        }
      }
    }

    var i = 0
    while (i < input.length) {
      val c = input[i]
      when {
        c == '(' -> {
          flushIdent()
          out += Token.LParen
        }
        c == ')' -> {
          flushIdent()
          out += Token.RParen
        }
        c == '&' -> {
          flushIdent()
          if (i + 1 < input.length && input[i + 1] == '&') i++
          out += Token.And
        }
        c == '|' -> {
          flushIdent()
          if (i + 1 < input.length && input[i + 1] == '|') i++
          out += Token.Or
        }
        c == ',' || c == ';' || c == '+' -> {
          flushIdent()
          out += Token.And
        }
        c.isWhitespace() -> flushIdent()
        else -> sb.append(c)
      }
      i++
    }
    flushIdent()
    return out
  }

  fun collectCodes(expr: PrereqExpr?): List<String> {
    if (expr == null) return emptyList()
    val out = linkedSetOf<String>()
    fun walk(node: PrereqExpr) {
      when (node) {
        is PrereqExpr.PartRef -> out += node.code
        is PrereqExpr.And -> node.terms.forEach(::walk)
        is PrereqExpr.Or -> node.terms.forEach(::walk)
      }
    }
    walk(expr)
    return out.toList()
  }

  fun evaluate(expr: PrereqExpr?, installedCodes: Set<String>): Boolean {
    if (expr == null) return true
    return when (expr) {
      is PrereqExpr.PartRef -> installedCodes.any { it.equals(expr.code, ignoreCase = true) }
      is PrereqExpr.And -> expr.terms.all { evaluate(it, installedCodes) }
      is PrereqExpr.Or -> expr.terms.any { evaluate(it, installedCodes) }
    }
  }
}

/**
 * Parser for Terminal Reality 4x4 Evolution `PARTS.TXT` files.
 * Primarily supports the authentic `--- Part N ---` paired-line format (preserving empty
 * value lines for lossless field alignment), with fallback support for delimited tables,
 * braced blocks, and INI sections.
 */
object PartsTxtParser {

  private val PART_HEADER_REGEX = Regex("^---\\s*Part\\s+\\d+\\s*---$", RegexOption.IGNORE_CASE)
  private val NULL_TOKENS = setOf("none", "null", "n/a", "na", "-", "nil", "empty", "")

  fun parse(
    fileName: String,
    text: String,
    sourcePath: String = fileName,
    locText: String? = null,
    locFileName: String? = null,
  ): EvoPartsCatalog {
    val cleanText = text.removePrefix("\uFEFF")
    val locMap = if (!locText.isNullOrBlank()) parseLocalization(locText) else emptyMap()
    val rawLines = cleanText.replace("\r\n", "\n").replace('\r', '\n').split('\n')

    val (parts, formatLabel) =
      when {
        rawLines.any { PART_HEADER_REGEX.matches(it.trim()) } -> {
          parseTriPartSections(rawLines, locMap) to "TRI 4x4 Evo PARTS.TXT"
        }
        looksLikeDelimitedTable(rawLines) -> {
          parseDelimitedTable(rawLines, locMap) to "Delimited Parts Table"
        }
        else -> {
          parseKeyValueFallback(rawLines, locMap) to "Key-Value Parts Spec"
        }
      }

    val categories =
      parts
        .map { it.category }
        .distinct()
        .sorted()

    val gatedCount = parts.count { it.prerequisiteExpr != null || it.prerequisites.isNotEmpty() }
    val summary =
      buildString {
        append("${parts.size} parts • ${categories.size} types • $gatedCount with prerequisites")
        if (locFileName != null) append(" • localized via $locFileName")
      }

    return EvoPartsCatalog(
      sourceFileName = fileName,
      sourcePath = sourcePath,
      formatLabel = formatLabel,
      parts = parts,
      categories = categories,
      locFileName = locFileName,
      rawNotes = summary,
    )
  }

  /**
   * Parses authentic Terminal Reality `PARTS.TXT` sections:
   * ```
   * partCount
   * 99
   * --- Part 1 ---
   * Name
   * Driving Lights
   * Code
   * DrivingLights
   * Type
   * Lights
   * ...
   * ```
   * Empty value lines MUST be preserved so fields with blank values (e.g., `Models`, `Prerequisite`,
   * `Incompatible`, `Notes`) never desync subsequent keys.
   */
  private fun parseTriPartSections(
    rawLines: List<String>,
    locMap: Map<String, Pair<String, String>>,
  ): List<EvoAddonPart> {
    val result = mutableListOf<EvoAddonPart>()
    var fields: LinkedHashMap<String, String>? = null
    var i = 0

    fun flushCurrent() {
      val map = fields ?: return
      val rawCode = map["code"].orEmpty().trim()
      val rawName = map["name"].orEmpty().trim()
      val id = rawCode.ifBlank { rawName }
      if (id.isBlank()) return

      val locEntry = locMap[id.lowercase()]
      val displayName =
        locEntry?.first?.takeIf { it.isNotBlank() }
          ?: rawName.ifBlank { id }
      val type = map["type"].orEmpty().trim().ifBlank { "General" }
      val cost = map["cost"]?.trim()?.replace("$", "")?.replace(",", "")?.toIntOrNull()
      val desc =
        locEntry?.second?.takeIf { it.isNotBlank() }
          ?: map["description"].orEmpty().trim()
      val notes = map["notes"].orEmpty().trim()
      val models = splitSpaceTokens(map["models"].orEmpty())
      val rawPrereq = map["prerequisite"].orEmpty().trim()
      val prereqExpr = PrerequisiteExpressionParser.parse(rawPrereq)
      val prereqCodes = PrerequisiteExpressionParser.collectCodes(prereqExpr)
      val incompatibles = splitSpaceTokens(map["incompatible"].orEmpty()).filterNot { it.equals(id, ignoreCase = true) }
      val incompatTrucks = splitSpaceTokens(map["incompatible trucks"].orEmpty())

      val statOrder =
        listOf(
          "aero mod" to "Aero",
          "brake mod" to "Brake",
          "cg mod" to "CG",
          "tire cf mod" to "Tire CF",
          "torque mod" to "Torque",
          "weight mod" to "Weight",
        )
      val stats =
        statOrder.mapNotNull { (rawKey, label) ->
          val v = map[rawKey]?.trim().orEmpty()
          if (v.isNotEmpty()) label to v else null
        }

      result +=
        EvoAddonPart(
          id = id,
          displayName = displayName,
          category = type,
          cost = cost,
          description = desc,
          notes = notes,
          models = models,
          prerequisites = prereqCodes,
          rawPrerequisiteExpr = rawPrereq,
          prerequisiteExpr = prereqExpr,
          incompatibles = incompatibles.distinct(),
          incompatibleTrucks = incompatTrucks.distinct(),
          statModifiers = stats,
          compatibilityHint =
            if (incompatTrucks.isNotEmpty()) "Excludes trucks: ${incompatTrucks.joinToString(", ")}" else null,
        )
    }

    while (i < rawLines.size) {
      val trimmed = rawLines[i].trim()
      if (PART_HEADER_REGEX.matches(trimmed)) {
        flushCurrent()
        fields = linkedMapOf()
        i++
        continue
      }

      val curFields = fields
      if (curFields == null) {
        i++
        continue
      }

      // Skip blank separator lines between blocks before the next key
      if (trimmed.isEmpty()) {
        i++
        continue
      }

      val keyLower = trimmed.lowercase()
      val nextValue = if (i + 1 < rawLines.size && !PART_HEADER_REGEX.matches(rawLines[i + 1].trim())) {
        rawLines[i + 1].trim()
      } else {
        ""
      }
      curFields[keyLower] = nextValue
      i += if (i + 1 < rawLines.size && !PART_HEADER_REGEX.matches(rawLines[i + 1].trim())) 2 else 1
    }
    flushCurrent()
    return result
  }

  private fun looksLikeDelimitedTable(rawLines: List<String>): Boolean {
    val nonEmpty = rawLines.map { it.trim() }.filter { it.isNotEmpty() && !it.startsWith("//") && !it.startsWith(";") }
    val tabLines = nonEmpty.count { it.count { ch -> ch == '\t' } >= 2 }
    return tabLines >= 2
  }

  private fun parseDelimitedTable(
    rawLines: List<String>,
    locMap: Map<String, Pair<String, String>>,
  ): List<EvoAddonPart> {
    var headers: List<String>? = null
    val rows = mutableListOf<List<String>>()
    for (raw in rawLines) {
      val trimmed = raw.trim()
      if (trimmed.isEmpty()) continue
      if (trimmed.startsWith("//") || trimmed.startsWith(";") || trimmed.startsWith("#")) {
        val body = trimmed.trimStart('/', ';', '#', ' ').trim()
        val cols = splitDelimitedRow(body, if (body.contains('\t')) '\t' else ',')
        if (headers == null && cols.size >= 3) headers = cols.map { it.lowercase() }
        continue
      }
      val cols = splitDelimitedRow(trimmed, if (trimmed.contains('\t')) '\t' else ',')
      if (cols.size < 2) continue
      if (headers == null && rows.isEmpty() && cols.any { it.lowercase() in setOf("id", "code", "name", "type", "category") }) {
        headers = cols.map { it.lowercase() }
        continue
      }
      rows += cols
    }

    val h = headers ?: return emptyList()
    return rows.mapNotNull { cols ->
      fun col(vararg names: String): String {
        val idx = h.indexOfFirst { it in names }
        return if (idx >= 0) cols.getOrNull(idx)?.trim().orEmpty() else ""
      }
      val id = col("code", "id", "partid", "partname").ifBlank { col("name") }
      if (id.isBlank()) return@mapNotNull null
      val loc = locMap[id.lowercase()]
      val rawPrereq = col("prereq", "prereqs", "prerequisite", "prerequisites", "requires")
      val expr = PrerequisiteExpressionParser.parse(rawPrereq)
      EvoAddonPart(
        id = id,
        displayName = loc?.first?.takeIf { it.isNotBlank() } ?: col("name", "displayname").ifBlank { id },
        category = col("type", "category", "slot").ifBlank { "General" },
        cost = col("cost", "price").replace("$", "").replace(",", "").toIntOrNull(),
        description = loc?.second?.takeIf { it.isNotBlank() } ?: col("description", "desc"),
        prerequisites = PrerequisiteExpressionParser.collectCodes(expr),
        rawPrerequisiteExpr = rawPrereq,
        prerequisiteExpr = expr,
        incompatibles = splitSpaceTokens(col("incompatible", "incompatibles")),
        models = splitSpaceTokens(col("models")),
      )
    }
  }

  private fun parseKeyValueFallback(
    rawLines: List<String>,
    locMap: Map<String, Pair<String, String>>,
  ): List<EvoAddonPart> {
    val result = mutableListOf<EvoAddonPart>()
    var map: LinkedHashMap<String, String>? = null
    fun flush() {
      val cur = map ?: return
      val id = cur["code"] ?: cur["partname"] ?: cur["id"] ?: cur["name"] ?: return
      if (id.isBlank()) return
      val loc = locMap[id.lowercase()]
      val rawPrereq = cur["prerequisite"] ?: cur["prereq"] ?: cur["requires"] ?: ""
      val expr = PrerequisiteExpressionParser.parse(rawPrereq)
      result +=
        EvoAddonPart(
          id = id,
          displayName = loc?.first?.takeIf { it.isNotBlank() } ?: cur["name"] ?: id,
          category = cur["type"] ?: cur["category"] ?: "General",
          cost = (cur["cost"] ?: cur["price"])?.toIntOrNull(),
          description = loc?.second?.takeIf { it.isNotBlank() } ?: cur["description"].orEmpty(),
          prerequisites = PrerequisiteExpressionParser.collectCodes(expr),
          rawPrerequisiteExpr = rawPrereq,
          prerequisiteExpr = expr,
          incompatibles = splitSpaceTokens(cur["incompatible"].orEmpty()),
          models = splitSpaceTokens(cur["models"].orEmpty()),
        )
    }
    for (raw in rawLines) {
      val line = raw.trim().trim('{', '}')
      if (line.isEmpty() || line.startsWith("//") || line.startsWith(";")) continue
      val eq = line.indexOf('=')
      if (eq <= 0) continue
      val k = line.substring(0, eq).trim().lowercase()
      val v = line.substring(eq + 1).trim().trim('"', '\'')
      if (k in setOf("code", "partname", "id") && map != null && map!!.containsKey(k)) {
        flush()
        map = linkedMapOf()
      }
      if (map == null) map = linkedMapOf()
      map!![k] = v
    }
    flush()
    return result
  }

  private fun splitSpaceTokens(raw: String): List<String> =
    raw
      .split(Regex("[\\s,;]+"))
      .map { it.trim() }
      .filter { it.isNotEmpty() && it.lowercase() !in NULL_TOKENS }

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
      val line = raw.trim()
      if (line.isEmpty() || line.startsWith("//") || line.startsWith(";")) continue
      val eqIdx = line.indexOf('=')
      if (eqIdx > 0) {
        val k = line.substring(0, eqIdx).trim().removePrefix("PART_").removePrefix("part_")
        val v = line.substring(eqIdx + 1).trim().trim('"', '\'')
        val parts = v.split('|', limit = 2)
        map[k.lowercase()] = parts[0].trim() to (parts.getOrNull(1)?.trim() ?: "")
      }
    }
    return map
  }
}
