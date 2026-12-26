package com.example.data

import com.example.model.EvoModel3D
import com.example.model.EvoSubMesh
import com.example.model.EvoTruckSpec
import com.example.model.EvoVertex
import com.example.model.Vec3
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.sin
import kotlin.math.sqrt

data class DriverBuildOutput(
  val subMeshes: List<EvoSubMesh>,
  val resolvedPartNames: List<String>,
)

/**
 * Assembles the Build 5 driver rig (`helmet`, `torso`, `larmst`, `rarmst`/`ramrst`, `stwheel`)
 * anchored to `driverHead.initBPos` from the .TRK specification.
 *
 * Coordinate notes verified against DemoData:
 * - `helmet.smf` faces +Z with chin/neck base around local Y = 0.0.
 * - `torso.smf`, `larmst.smf`, `rarmst.smf`, and `stwheel.smf` share one cockpit rig origin
 *   facing -Z (shoulders at (±0.60, 0.775, +1.285), neck collar around (0, 0.925, +1.467),
 *   steering wheel rim centered around (0, 0.32, -0.70)).
 * - Rotating the shared cockpit rig by 180° around Y maps -Z -> +Z (forward in truck space)
 *   and +X -> -X (left arm sits on the driver-left side of the cab), then translating the
 *   neck anchor to `driverHead.initBPos` aligns torso, arms, and steering wheel right under the helmet.
 * - Multi-frame C3DModel animations (38 frames: 0..18 steer left, 19..37 steer right) are
 *   sampled and interpolated smoothly by [steeringAngle] in [-1f, +1f], with procedural
 *   pivot fallback for single-frame meshes.
 */
object TruckDriverBuilder {

  // Neck collar anchor in TORSO local coordinates (before 180° Y rotation)
  private const val TORSO_NECK_LOCAL_Y = 0.925f
  private const val TORSO_NECK_LOCAL_Z = 1.467f

  // Shoulder & wheel pivot constants (in local cockpit rig space before 180° Y rotation)
  private const val STEER_HUB_LOCAL_Y = 0.32f
  private const val STEER_HUB_LOCAL_Z = -0.70f
  private val COLUMN_AXIS = normalize(Vec3(0f, -0.267f, -0.964f))

  fun buildDriverAndWheel(
    spec: EvoTruckSpec,
    helmetModel: EvoModel3D?,
    torsoModel: EvoModel3D?,
    leftArmModel: EvoModel3D?,
    rightArmModel: EvoModel3D?,
    steeringWheelModel: EvoModel3D?,
    steeringAngle: Float,
  ): DriverBuildOutput {
    if (
      helmetModel == null &&
      torsoModel == null &&
      leftArmModel == null &&
      rightArmModel == null &&
      steeringWheelModel == null
    ) {
      return DriverBuildOutput(emptyList(), emptyList())
    }

    val headPos =
      spec.driverHeadPos
        ?: Vec3(
          x = -(spec.widthFt * 0.24f).coerceIn(1.0f, 1.8f),
          y = (spec.heightFt * 0.52f).coerceIn(2.4f, 3.6f),
          z = -0.15f,
        )

    // After 180° Y rotation (x' = -x, z' = -z), neck local (0, +0.925, +1.467) becomes (0, +0.925, -1.467).
    // Offset by rigOrigin so that neck lands right at headPos = driverHead.initBPos.
    val rigOrigin =
      Vec3(
        x = headPos.x,
        y = headPos.y - TORSO_NECK_LOCAL_Y,
        z = headPos.z + TORSO_NECK_LOCAL_Z,
      )

    val steerClamped = steeringAngle.coerceIn(-1f, 1f)
    val subMeshes = mutableListOf<EvoSubMesh>()
    val found = mutableListOf<String>()

    if (helmetModel != null) {
      found += helmetModel.name
      helmetModel.subMeshes.forEachIndexed { idx, mesh ->
        subMeshes +=
          EvoSubMesh(
            name = "driver_helmet${if (idx > 0) "_$idx" else ""}",
            textureName = mesh.textureName,
            vertices =
              mesh.vertices.map { v ->
                v.copy(
                  x = v.x + headPos.x,
                  y = v.y + headPos.y,
                  z = v.z + headPos.z,
                )
              },
            faces = mesh.faces,
            solidColorRgb = mesh.solidColorRgb,
          )
      }
    }

    if (torsoModel != null) {
      found += torsoModel.name
      torsoModel.subMeshes.forEachIndexed { idx, mesh ->
        subMeshes +=
          EvoSubMesh(
            name = "driver_torso${if (idx > 0) "_$idx" else ""}",
            textureName = mesh.textureName,
            vertices = transformCockpitRigVertices(mesh.vertices, rigOrigin),
            faces = mesh.faces,
            solidColorRgb = mesh.solidColorRgb,
          )
      }
    }

    if (leftArmModel != null) {
      found += leftArmModel.name
      leftArmModel.subMeshes.forEachIndexed { idx, mesh ->
        val posed = poseSteeringSubMesh(mesh, steerClamped, proceduralKind = ProceduralSteerPart.LEFT_ARM)
        subMeshes +=
          EvoSubMesh(
            name = "driver_larm${if (idx > 0) "_$idx" else ""}",
            textureName = mesh.textureName,
            vertices = transformCockpitRigVertices(posed, rigOrigin),
            faces = mesh.faces,
            solidColorRgb = mesh.solidColorRgb,
          )
      }
    }

    if (rightArmModel != null) {
      found += rightArmModel.name
      rightArmModel.subMeshes.forEachIndexed { idx, mesh ->
        val posed = poseSteeringSubMesh(mesh, steerClamped, proceduralKind = ProceduralSteerPart.RIGHT_ARM)
        subMeshes +=
          EvoSubMesh(
            name = "driver_rarm${if (idx > 0) "_$idx" else ""}",
            textureName = mesh.textureName,
            vertices = transformCockpitRigVertices(posed, rigOrigin),
            faces = mesh.faces,
            solidColorRgb = mesh.solidColorRgb,
          )
      }
    }

    if (steeringWheelModel != null) {
      found += steeringWheelModel.name
      steeringWheelModel.subMeshes.forEachIndexed { idx, mesh ->
        val posed = poseSteeringSubMesh(mesh, steerClamped, proceduralKind = ProceduralSteerPart.STEERING_WHEEL)
        subMeshes +=
          EvoSubMesh(
            name = "driver_stwheel${if (idx > 0) "_$idx" else ""}",
            textureName = mesh.textureName,
            vertices = transformCockpitRigVertices(posed, rigOrigin),
            faces = mesh.faces,
            solidColorRgb = mesh.solidColorRgb,
          )
      }
    }

    return DriverBuildOutput(subMeshes = subMeshes, resolvedPartNames = found)
  }

  private enum class ProceduralSteerPart {
    STEERING_WHEEL,
    LEFT_ARM,
    RIGHT_ARM,
  }

  private fun poseSteeringSubMesh(
    mesh: EvoSubMesh,
    steeringAngle: Float,
    proceduralKind: ProceduralSteerPart,
  ): List<EvoVertex> {
    val frames = mesh.animationFrames
    if (frames.size >= 2) {
      val framePos =
        when (frames.size) {
          // TRI Build 5 38-frame cycle:
          // Frames 0..18: center -> left lock
          // Frames 19..37: center -> right lock
          38 -> {
            if (steeringAngle < 0f) {
              (-steeringAngle) * 18f
            } else if (steeringAngle > 0f) {
              19f + steeringAngle * 18f
            } else {
              0f
            }
          }
          else -> {
            val mid = (frames.size - 1) * 0.5f
            (mid + steeringAngle * mid).coerceIn(0f, (frames.size - 1).toFloat())
          }
        }
      val i0 = floor(framePos).toInt().coerceIn(0, frames.lastIndex)
      val i1 = (i0 + 1).coerceAtMost(frames.lastIndex)
      val alpha = (framePos - i0).coerceIn(0f, 1f)
      val f0 = frames[i0]
      val f1 = frames[i1]
      if (alpha <= 0.0001f || i0 == i1) return f0
      return f0.mapIndexed { idx, a ->
        val b = f1.getOrElse(idx) { a }
        EvoVertex(
          x = a.x + (b.x - a.x) * alpha,
          y = a.y + (b.y - a.y) * alpha,
          z = a.z + (b.z - a.z) * alpha,
          nx = a.nx + (b.nx - a.nx) * alpha,
          ny = a.ny + (b.ny - a.ny) * alpha,
          nz = a.nz + (b.nz - a.nz) * alpha,
          u = a.u,
          v = a.v,
        )
      }
    }

    // Procedural fallback when loaded SMF/BIN has only 1 static frame
    if (kotlin.math.abs(steeringAngle) < 0.001f) return mesh.vertices
    val wheelRotRad = (-steeringAngle * PI * 0.85).toFloat()
    val pivot = Vec3(0f, STEER_HUB_LOCAL_Y, STEER_HUB_LOCAL_Z)

    return when (proceduralKind) {
      ProceduralSteerPart.STEERING_WHEEL -> {
        mesh.vertices.map { v -> rotateAroundAxis(v, pivot, COLUMN_AXIS, wheelRotRad) }
      }
      ProceduralSteerPart.LEFT_ARM,
      ProceduralSteerPart.RIGHT_ARM -> {
        // Weight motion from 0 at the shoulder (z ~ +1.28) to 1 at the steering wheel grip (z ~ -0.85)
        mesh.vertices.map { v ->
          val weight = ((1.285f - v.z) / (1.285f - STEER_HUB_LOCAL_Z)).coerceIn(0f, 1f)
          if (weight <= 0.02f) {
            v
          } else {
            val rotated = rotateAroundAxis(v, pivot, COLUMN_AXIS, wheelRotRad)
            v.copy(
              x = v.x + (rotated.x - v.x) * weight,
              y = v.y + (rotated.y - v.y) * weight,
              z = v.z + (rotated.z - v.z) * weight,
            )
          }
        }
      }
    }
  }

  private fun rotateAroundAxis(
    v: EvoVertex,
    pivot: Vec3,
    axis: Vec3,
    angleRad: Float,
  ): EvoVertex {
    val c = cos(angleRad)
    val s = sin(angleRad)
    val px = v.x - pivot.x
    val py = v.y - pivot.y
    val pz = v.z - pivot.z
    val dotP = axis.x * px + axis.y * py + axis.z * pz
    val cxP = axis.y * pz - axis.z * py
    val cyP = axis.z * px - axis.x * pz
    val czP = axis.x * py - axis.y * px

    val rx = px * c + cxP * s + axis.x * dotP * (1f - c)
    val ry = py * c + cyP * s + axis.y * dotP * (1f - c)
    val rz = pz * c + czP * s + axis.z * dotP * (1f - c)

    val dotN = axis.x * v.nx + axis.y * v.ny + axis.z * v.nz
    val cxN = axis.y * v.nz - axis.z * v.ny
    val cyN = axis.z * v.nx - axis.x * v.nz
    val czN = axis.x * v.ny - axis.y * v.nx

    val rnx = v.nx * c + cxN * s + axis.x * dotN * (1f - c)
    val rny = v.ny * c + cyN * s + axis.y * dotN * (1f - c)
    val rnz = v.nz * c + czN * s + axis.z * dotN * (1f - c)

    return v.copy(
      x = pivot.x + rx,
      y = pivot.y + ry,
      z = pivot.z + rz,
      nx = rnx,
      ny = rny,
      nz = rnz,
    )
  }

  private fun transformCockpitRigVertices(
    verts: List<EvoVertex>,
    rigOrigin: Vec3,
  ): List<EvoVertex> {
    // Rotate 180° around Y (x' = -x, z' = -z) then translate to rigOrigin
    return verts.map { v ->
      v.copy(
        x = -v.x + rigOrigin.x,
        y = v.y + rigOrigin.y,
        z = -v.z + rigOrigin.z,
        nx = -v.nx,
        nz = -v.nz,
      )
    }
  }

  private fun normalize(v: Vec3): Vec3 {
    val len = sqrt(v.x * v.x + v.y * v.y + v.z * v.z).coerceAtLeast(1e-5f)
    return Vec3(v.x / len, v.y / len, v.z / len)
  }
}
