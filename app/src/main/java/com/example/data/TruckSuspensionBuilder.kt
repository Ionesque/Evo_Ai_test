package com.example.data

import com.example.model.EvoFace
import com.example.model.EvoModel3D
import com.example.model.EvoSubMesh
import com.example.model.EvoTruckSpec
import com.example.model.EvoVertex
import com.example.model.SpringType
import com.example.model.SuspensionType
import com.example.model.TruckWheelMount
import com.example.model.Vec3
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

data class SuspensionBuildOutput(
  val bodySubMeshesWithoutMovedAxles: List<EvoSubMesh>,
  val generatedSubMeshes: List<EvoSubMesh>,
  val frontAxleSourceLabel: String,
  val rearAxleSourceLabel: String,
)

/**
 * Builds front and rear suspension / axle geometry for 4x4 Evolution Build 5 trucks:
 * - SuspensionType 0: Independent suspension (code-generated upper/lower A-arms, cradle, uprights)
 * - SuspensionType 1: Live axle (centers and repositions `axlef` / `axler` from the loaded SMF
 *   based on front/rear wheel locations, or builds a procedural live-axle beam + diff if absent)
 * - SuspensionType 2: Live axle without the pre-generated axle model
 *
 * SpringType (visual only, no performance impact):
 * - 0: Coil-over spring + visible shock absorber
 * - 1: Torsion bar setup (visible shock only, no coil spring)
 * - 2: Leaf spring pack + hangers + shock absorber
 * - 3: No spring or shock generated
 */
object TruckSuspensionBuilder {

  private val ARM_COLOR = Triple(0.24f, 0.27f, 0.31f)
  private val AXLE_COLOR = Triple(0.20f, 0.22f, 0.25f)
  private val SHOCK_COLOR = Triple(0.92f, 0.72f, 0.16f)
  private val COIL_COLOR = Triple(0.18f, 0.64f, 0.86f)
  private val LEAF_COLOR = Triple(0.32f, 0.35f, 0.39f)

  fun buildSuspensionAndAxles(
    spec: EvoTruckSpec,
    bodySubMeshes: List<EvoSubMesh>,
    externalFrontAxleModel: EvoModel3D?,
    externalRearAxleModel: EvoModel3D?,
    externalSharedAxleModel: EvoModel3D?,
    mounts: List<TruckWheelMount>,
    frontSuspType: SuspensionType = spec.frontSuspType,
    rearSuspType: SuspensionType = spec.rearSuspType,
    frontSpringType: SpringType = spec.frontSuspSpringType,
    rearSpringType: SpringType = spec.rearSuspSpringType,
    hasShockTextureLoaded: Boolean = false,
  ): SuspensionBuildOutput {
    val embeddedFrontAxles = bodySubMeshes.filter { isFrontAxleName(it.name) }
    val embeddedRearAxles = bodySubMeshes.filter { isRearAxleName(it.name) }
    val regularBody =
      bodySubMeshes.filterNot { isFrontAxleName(it.name) || isRearAxleName(it.name) }

    val (frontLeft, frontRight, rearLeft, rearRight) = resolveWheelPairs(spec, mounts)
    val shockTex = if (hasShockTextureLoaded) spec.shockTextureRef else null
    val generated = mutableListOf<EvoSubMesh>()

    // --- Front Axle & Suspension ---
    val frontMid = midpointWithOffset(frontLeft, frontRight, spec.axlebarOffset)
    val frontSourceLabel =
      when (frontSuspType) {
        SuspensionType.INDEPENDENT -> {
          generated += buildIndependentSuspension("front", frontLeft, frontRight, frontMid)
          "Code-generated IFS"
        }
        SuspensionType.LIVE_AXLE -> {
          val smfAxle =
            embeddedFrontAxles.ifEmpty { externalFrontAxleModel?.subMeshes.orEmpty() }
              .ifEmpty { externalSharedAxleModel?.subMeshes.orEmpty() }
          if (smfAxle.isNotEmpty()) {
            generated += centerAndRepositionAxleParts(smfAxle, frontMid, "axlef")
            if (embeddedFrontAxles.isNotEmpty()) "SMF: axlef (centered)" else "Model: axlef (centered)"
          } else {
            generated += buildProceduralLiveAxle("front", frontLeft, frontRight, frontMid)
            "Code-generated Live Axle"
          }
        }
        SuspensionType.LIVE_AXLE_NO_MODEL -> {
          // Type 2: Live axle behavior minus the pre-generated axle model
          "Live Axle (no model)"
        }
      }

    generated += buildSpringsAndShocks("front", frontLeft, frontRight, frontSpringType, shockTex)

    // --- Rear Axle & Suspension ---
    val rearMid = midpointWithOffset(rearLeft, rearRight, spec.axlebarOffset)
    val rearSourceLabel =
      when (rearSuspType) {
        SuspensionType.INDEPENDENT -> {
          generated += buildIndependentSuspension("rear", rearLeft, rearRight, rearMid)
          "Code-generated IRS"
        }
        SuspensionType.LIVE_AXLE -> {
          val smfAxle =
            embeddedRearAxles.ifEmpty { externalRearAxleModel?.subMeshes.orEmpty() }
              .ifEmpty {
                if (embeddedFrontAxles.isEmpty() && externalFrontAxleModel == null) {
                  externalSharedAxleModel?.subMeshes.orEmpty()
                } else {
                  emptyList()
                }
              }
          if (smfAxle.isNotEmpty()) {
            generated += centerAndRepositionAxleParts(smfAxle, rearMid, "axler")
            if (embeddedRearAxles.isNotEmpty()) "SMF: axler (centered)" else "Model: axler (centered)"
          } else {
            generated += buildProceduralLiveAxle("rear", rearLeft, rearRight, rearMid)
            "Code-generated Live Axle"
          }
        }
        SuspensionType.LIVE_AXLE_NO_MODEL -> {
          "Live Axle (no model)"
        }
      }

    generated += buildSpringsAndShocks("rear", rearLeft, rearRight, rearSpringType, shockTex)

    return SuspensionBuildOutput(
      bodySubMeshesWithoutMovedAxles = regularBody,
      generatedSubMeshes = generated,
      frontAxleSourceLabel = frontSourceLabel,
      rearAxleSourceLabel = rearSourceLabel,
    )
  }

  private fun isFrontAxleName(name: String): Boolean {
    val clean = name.trim().lowercase()
    return clean == "axlef" || clean == "axle_f" || clean.startsWith("axlef_") || clean.startsWith("axlef.")
  }

  private fun isRearAxleName(name: String): Boolean {
    val clean = name.trim().lowercase()
    return clean == "axler" || clean == "axle_r" || clean.startsWith("axler_") || clean.startsWith("axler.")
  }

  private data class WheelQuad(
    val fl: Vec3,
    val fr: Vec3,
    val rl: Vec3,
    val rr: Vec3,
  )

  private fun resolveWheelPairs(spec: EvoTruckSpec, mounts: List<TruckWheelMount>): WheelQuad {
    val halfTrack = (spec.widthFt * 0.42f).coerceAtLeast(1.8f)
    val halfWb = (spec.lengthFt * 0.30f).coerceAtLeast(3.0f)

    val fl =
      mounts.firstOrNull { it.label.contains("Front Left", true) || (it.z >= 0f && it.x < 0f) }
        ?.let { Vec3(it.x, it.y, it.z) }
        ?: Vec3(-halfTrack, -0.7f, halfWb)
    val fr =
      mounts.firstOrNull { it.label.contains("Front Right", true) || (it.z >= 0f && it.x > 0f) }
        ?.let { Vec3(it.x, it.y, it.z) }
        ?: Vec3(halfTrack, -0.7f, halfWb)
    val rl =
      mounts.firstOrNull { it.label.contains("Rear Left", true) || (it.z < 0f && it.x < 0f) }
        ?.let { Vec3(it.x, it.y, it.z) }
        ?: Vec3(-halfTrack, -0.7f, -halfWb)
    val rr =
      mounts.firstOrNull { it.label.contains("Rear Right", true) || (it.z < 0f && it.x > 0f) }
        ?.let { Vec3(it.x, it.y, it.z) }
        ?: Vec3(halfTrack, -0.7f, -halfWb)

    return WheelQuad(fl, fr, rl, rr)
  }

  private fun midpointWithOffset(left: Vec3, right: Vec3, offset: Vec3): Vec3 {
    return Vec3(
      x = (left.x + right.x) * 0.5f + offset.x,
      y = (left.y + right.y) * 0.5f + offset.y,
      z = (left.z + right.z) * 0.5f + offset.z,
    )
  }

  /**
   * Centers the axle submeshes around their own bounding-box midpoint (0,0,0) and
   * repositions them to [targetCenter] derived from the wheel locations.
   */
  private fun centerAndRepositionAxleParts(
    parts: List<EvoSubMesh>,
    targetCenter: Vec3,
    tagPrefix: String,
  ): List<EvoSubMesh> {
    var minX = Float.POSITIVE_INFINITY
    var minY = Float.POSITIVE_INFINITY
    var minZ = Float.POSITIVE_INFINITY
    var maxX = Float.NEGATIVE_INFINITY
    var maxY = Float.NEGATIVE_INFINITY
    var maxZ = Float.NEGATIVE_INFINITY

    for (part in parts) {
      for (v in part.vertices) {
        if (v.x < minX) minX = v.x
        if (v.y < minY) minY = v.y
        if (v.z < minZ) minZ = v.z
        if (v.x > maxX) maxX = v.x
        if (v.y > maxY) maxY = v.y
        if (v.z > maxZ) maxZ = v.z
      }
    }
    if (!minX.isFinite()) return emptyList()

    val cx = (minX + maxX) * 0.5f
    val cy = (minY + maxY) * 0.5f
    val cz = (minZ + maxZ) * 0.5f

    return parts.mapIndexed { idx, part ->
      EvoSubMesh(
        name = "susp_${tagPrefix}_$idx",
        textureName = part.textureName,
        vertices =
          part.vertices.map { v ->
            v.copy(
              x = (v.x - cx) + targetCenter.x,
              y = (v.y - cy) + targetCenter.y,
              z = (v.z - cz) + targetCenter.z,
            )
          },
        faces = part.faces,
        solidColorRgb = part.solidColorRgb ?: AXLE_COLOR,
      )
    }
  }

  private fun buildIndependentSuspension(
    axleTag: String,
    left: Vec3,
    right: Vec3,
    mid: Vec3,
  ): List<EvoSubMesh> {
    val verts = mutableListOf<EvoVertex>()
    val faces = mutableListOf<EvoFace>()

    // Central differential / crossmember cradle
    val diffY = mid.y + 0.35f
    addBox(verts, faces, mid.x, diffY, mid.z, 0.72f, 0.28f, 0.36f)

    for (wheel in listOf(left, right)) {
      val sign = if (wheel.x < mid.x) -1f else 1f
      val innerX = mid.x + sign * 0.55f
      val outerX = wheel.x - sign * 0.42f
      val lowerY = wheel.y - 0.14f
      val upperY = wheel.y + 0.44f
      val attachLowerY = diffY - 0.12f
      val attachUpperY = diffY + 0.32f

      // Lower A-arm (front & rear wishbone legs)
      addTube(verts, faces, Vec3(innerX, attachLowerY, wheel.z + 0.55f), Vec3(outerX, lowerY, wheel.z), 0.08f, 6)
      addTube(verts, faces, Vec3(innerX, attachLowerY, wheel.z - 0.55f), Vec3(outerX, lowerY, wheel.z), 0.08f, 6)
      // Upper A-arm (front & rear wishbone legs)
      addTube(verts, faces, Vec3(innerX, attachUpperY, wheel.z + 0.42f), Vec3(outerX, upperY, wheel.z), 0.07f, 6)
      addTube(verts, faces, Vec3(innerX, attachUpperY, wheel.z - 0.42f), Vec3(outerX, upperY, wheel.z), 0.07f, 6)
      // CV half-shaft + steering knuckle upright
      addTube(verts, faces, Vec3(innerX, diffY, wheel.z), Vec3(wheel.x - sign * 0.18f, wheel.y, wheel.z), 0.09f, 6)
      addTube(verts, faces, Vec3(outerX, lowerY, wheel.z), Vec3(outerX, upperY, wheel.z), 0.09f, 6)
    }

    return listOf(
      EvoSubMesh(
        name = "susp_${axleTag}_independent",
        textureName = null,
        vertices = verts,
        faces = faces,
        solidColorRgb = ARM_COLOR,
      ),
    )
  }

  private fun buildProceduralLiveAxle(
    axleTag: String,
    left: Vec3,
    right: Vec3,
    mid: Vec3,
  ): List<EvoSubMesh> {
    val verts = mutableListOf<EvoVertex>()
    val faces = mutableListOf<EvoFace>()

    val leftTubeEnd = Vec3(left.x + 0.32f, left.y, left.z)
    val rightTubeEnd = Vec3(right.x - 0.32f, right.y, right.z)

    // Solid axle housing tube spanning left to right wheel hubs
    addTube(verts, faces, leftTubeEnd, rightTubeEnd, 0.15f, 8)
    // Central differential pumpkin
    addBox(verts, faces, mid.x, mid.y, mid.z, 0.42f, 0.36f, 0.40f)
    // Axle hub backing flanges
    addTube(verts, faces, Vec3(left.x + 0.25f, left.y, left.z), Vec3(left.x + 0.42f, left.y, left.z), 0.24f, 8)
    addTube(verts, faces, Vec3(right.x - 0.25f, right.y, right.z), Vec3(right.x - 0.42f, right.y, right.z), 0.24f, 8)
    // Trailing link / Panhard track bar
    addTube(
      verts,
      faces,
      Vec3(leftTubeEnd.x + 0.35f, mid.y + 0.12f, mid.z),
      Vec3(rightTubeEnd.x - 0.35f, mid.y + 0.55f, mid.z - 0.18f),
      0.06f,
      6,
    )

    return listOf(
      EvoSubMesh(
        name = "susp_${axleTag}_live_axle",
        textureName = null,
        vertices = verts,
        faces = faces,
        solidColorRgb = AXLE_COLOR,
      ),
    )
  }

  private fun buildSpringsAndShocks(
    axleTag: String,
    left: Vec3,
    right: Vec3,
    springType: SpringType,
    shockTex: String?,
  ): List<EvoSubMesh> {
    if (springType == SpringType.NONE) return emptyList()

    val out = mutableListOf<EvoSubMesh>()
    val midX = (left.x + right.x) * 0.5f

    when (springType) {
      SpringType.COIL_OVER_SHOCK -> {
        val shockVerts = mutableListOf<EvoVertex>()
        val shockFaces = mutableListOf<EvoFace>()
        val coilVerts = mutableListOf<EvoVertex>()
        val coilFaces = mutableListOf<EvoFace>()

        for (wheel in listOf(left, right)) {
          val sign = if (wheel.x < midX) -1f else 1f
          val bottom = Vec3(wheel.x - sign * 0.55f, wheel.y + 0.08f, wheel.z)
          val top = Vec3(wheel.x - sign * 0.85f, wheel.y + 1.65f, wheel.z)
          val midShock = Vec3((bottom.x + top.x) * 0.5f, (bottom.y + top.y) * 0.5f, (bottom.z + top.z) * 0.5f)
          // Telescopic damper body & piston rod
          addTube(shockVerts, shockFaces, bottom, midShock, 0.07f, 6)
          addTube(shockVerts, shockFaces, midShock, top, 0.11f, 6)
          // Helical coil spring around damper
          addHelicalCoil(
            coilVerts,
            coilFaces,
            start = lerpVec3(bottom, top, 0.15f),
            end = lerpVec3(bottom, top, 0.88f),
            coilRadius = 0.21f,
            wireRadius = 0.045f,
            turns = 6,
          )
        }
        out += EvoSubMesh("susp_${axleTag}_shock", shockTex, shockVerts, shockFaces, SHOCK_COLOR)
        out += EvoSubMesh("susp_${axleTag}_coil", null, coilVerts, coilFaces, COIL_COLOR)
      }

      SpringType.TORSION_BAR_SHOCK_ONLY -> {
        val shockVerts = mutableListOf<EvoVertex>()
        val shockFaces = mutableListOf<EvoFace>()
        for (wheel in listOf(left, right)) {
          val sign = if (wheel.x < midX) -1f else 1f
          val bottom = Vec3(wheel.x - sign * 0.55f, wheel.y + 0.10f, wheel.z + 0.12f)
          val top = Vec3(wheel.x - sign * 0.85f, wheel.y + 1.60f, wheel.z)
          val midShock = Vec3((bottom.x + top.x) * 0.5f, (bottom.y + top.y) * 0.5f, (bottom.z + top.z) * 0.5f)
          addTube(shockVerts, shockFaces, bottom, midShock, 0.07f, 6)
          addTube(shockVerts, shockFaces, midShock, top, 0.115f, 6)
        }
        out += EvoSubMesh("susp_${axleTag}_shock_only", shockTex, shockVerts, shockFaces, SHOCK_COLOR)
      }

      SpringType.LEAF_SPRING -> {
        val leafVerts = mutableListOf<EvoVertex>()
        val leafFaces = mutableListOf<EvoFace>()
        val shockVerts = mutableListOf<EvoVertex>()
        val shockFaces = mutableListOf<EvoFace>()
        for (wheel in listOf(left, right)) {
          val sign = if (wheel.x < midX) -1f else 1f
          val leafX = wheel.x - sign * 0.65f
          // Multi-segment arched leaf pack running longitudinally under/over the axle perch
          val segs = 8
          val halfSpanZ = 1.45f
          var prevPt: Vec3? = null
          for (s in 0..segs) {
            val t = (s.toFloat() / segs) * 2f - 1f // -1..+1
            val pz = wheel.z + t * halfSpanZ
            val archDrop = (1f - t * t) * 0.34f
            val py = wheel.y + 0.52f - archDrop
            val pt = Vec3(leafX, py, pz)
            if (prevPt != null) {
              addBoxSegment(leafVerts, leafFaces, prevPt, pt, halfWidth = 0.12f, halfThick = 0.06f)
            }
            prevPt = pt
          }
          // Paired shock absorber mounted near the leaf perch
          val bottom = Vec3(leafX - sign * 0.12f, wheel.y + 0.16f, wheel.z)
          val top = Vec3(leafX - sign * 0.34f, wheel.y + 1.55f, wheel.z - 0.15f)
          addTube(shockVerts, shockFaces, bottom, top, 0.095f, 6)
        }
        out += EvoSubMesh("susp_${axleTag}_leaf", null, leafVerts, leafFaces, LEAF_COLOR)
        out += EvoSubMesh("susp_${axleTag}_leaf_shock", shockTex, shockVerts, shockFaces, SHOCK_COLOR)
      }

      SpringType.NONE -> Unit
    }

    return out
  }

  private fun lerpVec3(a: Vec3, b: Vec3, t: Float): Vec3 =
    Vec3(a.x + (b.x - a.x) * t, a.y + (b.y - a.y) * t, a.z + (b.z - a.z) * t)

  private fun addHelicalCoil(
    verts: MutableList<EvoVertex>,
    faces: MutableList<EvoFace>,
    start: Vec3,
    end: Vec3,
    coilRadius: Float,
    wireRadius: Float,
    turns: Int,
  ) {
    val axis = Vec3(end.x - start.x, end.y - start.y, end.z - start.z)
    val len = sqrt(axis.x * axis.x + axis.y * axis.y + axis.z * axis.z).coerceAtLeast(0.001f)
    val dir = Vec3(axis.x / len, axis.y / len, axis.z / len)
    val ref = if (kotlin.math.abs(dir.z) < 0.9f) Vec3(0f, 0f, 1f) else Vec3(1f, 0f, 0f)
    val u = normalize(cross(ref, dir))
    val v = normalize(cross(dir, u))

    val steps = turns * 10
    var prevPt: Vec3? = null
    for (s in 0..steps) {
      val t = s.toFloat() / steps
      val angle = (t * turns * 2.0 * PI).toFloat()
      val cx = start.x + axis.x * t + (u.x * cos(angle) + v.x * sin(angle)) * coilRadius
      val cy = start.y + axis.y * t + (u.y * cos(angle) + v.y * sin(angle)) * coilRadius
      val cz = start.z + axis.z * t + (u.z * cos(angle) + v.z * sin(angle)) * coilRadius
      val pt = Vec3(cx, cy, cz)
      if (prevPt != null) {
        addTube(verts, faces, prevPt, pt, wireRadius, sides = 4)
      }
      prevPt = pt
    }
  }

  private fun addBoxSegment(
    verts: MutableList<EvoVertex>,
    faces: MutableList<EvoFace>,
    a: Vec3,
    b: Vec3,
    halfWidth: Float,
    halfThick: Float,
  ) {
    val base = verts.size
    val corners =
      listOf(
        Vec3(a.x - halfWidth, a.y - halfThick, a.z),
        Vec3(a.x + halfWidth, a.y - halfThick, a.z),
        Vec3(a.x + halfWidth, a.y + halfThick, a.z),
        Vec3(a.x - halfWidth, a.y + halfThick, a.z),
        Vec3(b.x - halfWidth, b.y - halfThick, b.z),
        Vec3(b.x + halfWidth, b.y - halfThick, b.z),
        Vec3(b.x + halfWidth, b.y + halfThick, b.z),
        Vec3(b.x - halfWidth, b.y + halfThick, b.z),
      )
    for (p in corners) {
      verts += EvoVertex(p.x, p.y, p.z, 0f, 1f, 0f, 0.5f, 0.5f)
    }
    val tris =
      arrayOf(
        intArrayOf(0, 2, 1), intArrayOf(0, 3, 2),
        intArrayOf(4, 5, 6), intArrayOf(4, 6, 7),
        intArrayOf(0, 1, 5), intArrayOf(0, 5, 4),
        intArrayOf(2, 3, 7), intArrayOf(2, 7, 6),
        intArrayOf(1, 2, 6), intArrayOf(1, 6, 5),
        intArrayOf(0, 4, 7), intArrayOf(0, 7, 3),
      )
    for (t in tris) {
      faces += EvoFace(base + t[0], base + t[1], base + t[2])
    }
  }

  private fun addTube(
    verts: MutableList<EvoVertex>,
    faces: MutableList<EvoFace>,
    a: Vec3,
    b: Vec3,
    radius: Float,
    sides: Int,
  ) {
    val dx = b.x - a.x
    val dy = b.y - a.y
    val dz = b.z - a.z
    val len = sqrt(dx * dx + dy * dy + dz * dz)
    if (len < 1e-4f) return
    val dir = Vec3(dx / len, dy / len, dz / len)
    val ref = if (kotlin.math.abs(dir.y) < 0.9f) Vec3(0f, 1f, 0f) else Vec3(1f, 0f, 0f)
    val u = normalize(cross(ref, dir))
    val v = normalize(cross(dir, u))

    val base = verts.size
    for (s in 0 until sides) {
      val ang = (2.0 * PI * s / sides).toFloat()
      val nx = u.x * cos(ang) + v.x * sin(ang)
      val ny = u.y * cos(ang) + v.y * sin(ang)
      val nz = u.z * cos(ang) + v.z * sin(ang)
      val uCoord = s.toFloat() / sides
      verts += EvoVertex(a.x + nx * radius, a.y + ny * radius, a.z + nz * radius, nx, ny, nz, uCoord, 0f)
      verts += EvoVertex(b.x + nx * radius, b.y + ny * radius, b.z + nz * radius, nx, ny, nz, uCoord, 1f)
    }
    for (s in 0 until sides) {
      val next = (s + 1) % sides
      val a0 = base + s * 2
      val b0 = a0 + 1
      val a1 = base + next * 2
      val b1 = a1 + 1
      faces += EvoFace(a0, b0, b1)
      faces += EvoFace(a0, b1, a1)
    }
  }

  private fun addBox(
    verts: MutableList<EvoVertex>,
    faces: MutableList<EvoFace>,
    cx: Float,
    cy: Float,
    cz: Float,
    hx: Float,
    hy: Float,
    hz: Float,
  ) {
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
      verts += EvoVertex(p.x, p.y, p.z, 0f, 1f, 0f, 0.5f, 0.5f)
    }
    val tris =
      arrayOf(
        intArrayOf(0, 2, 1), intArrayOf(0, 3, 2),
        intArrayOf(4, 5, 6), intArrayOf(4, 6, 7),
        intArrayOf(0, 1, 5), intArrayOf(0, 5, 4),
        intArrayOf(2, 3, 7), intArrayOf(2, 7, 6),
        intArrayOf(1, 2, 6), intArrayOf(1, 6, 5),
        intArrayOf(0, 4, 7), intArrayOf(0, 7, 3),
      )
    for (t in tris) {
      faces += EvoFace(base + t[0], base + t[1], base + t[2])
    }
  }

  private fun cross(a: Vec3, b: Vec3): Vec3 =
    Vec3(a.y * b.z - a.z * b.y, a.z * b.x - a.x * b.z, a.x * b.y - a.y * b.x)

  private fun normalize(v: Vec3): Vec3 {
    val len = sqrt(v.x * v.x + v.y * v.y + v.z * v.z).coerceAtLeast(1e-5f)
    return Vec3(v.x / len, v.y / len, v.z / len)
  }
}
