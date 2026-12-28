package com.example.data

import com.example.model.Vec3
import kotlin.math.sqrt

/**
 * Exact `BOX.H` enums and `BOX3D.CPP` 3D axis-aligned bounding-box geometry helpers
 * (including Woo Graphics Gems ray-box intersection).
 */
object SimBoxTypes {
  const val BOX_DEFAULT = 0
  const val BOX_SIGN = 1
  const val BOX_BARRICADE = 2
  const val BOX_TREE = 3
  const val BOX_CONE = 4
  const val BOX_VEHICLE = 5
  const val BOX_CHECKPOINT = 6
  const val BOX_NON_COLLIDE = 7
  const val BOX_NON_COLLIDE_FACING = 8
  const val BOX_TREE2 = 9
  const val BOX_TRAIN = 10
  const val BOX_CP_POST = 11
  const val BOX_CRUSH3_TREE = 12
  const val BOX_FLYING_OBJECT = 13
  const val BOX_TREASURE = 14

  const val BOX_MOVE = 1
  const val BOX_FLATTEN = 2
  const val BOX_DESTROY = 4
  const val BOX_CRUSH = 8

  const val BOX_SPARSE = 0
  const val BOX_NORMAL = 1
  const val BOX_COMPLEX = 2

  /** Returns `false` for non-solid trigger/scenery box types defined in `BOX.H`. */
  fun isCollidable(boxType: Int): Boolean =
    boxType != BOX_CHECKPOINT &&
      boxType != BOX_NON_COLLIDE &&
      boxType != BOX_NON_COLLIDE_FACING &&
      boxType != BOX_TREASURE
}

data class SimBoxRayHit(
  val t: Float,
  val nx: Float,
  val ny: Float,
  val nz: Float,
)

/**
 * Port of `BOX3D.H` / `BOX3D.CPP` (`CBox3D`).
 */
data class SimBox3D(
  val min: Vec3,
  val max: Vec3,
) {
  fun contains(p: Vec3): Boolean =
    min.x <= p.x && min.y <= p.y && min.z <= p.z &&
      max.x >= p.x && max.y >= p.y && max.z >= p.z

  fun closestPoint(p: Vec3): Vec3 =
    Vec3(
      x = p.x.coerceIn(min.x, max.x),
      y = p.y.coerceIn(min.y, max.y),
      z = p.z.coerceIn(min.z, max.z),
    )

  fun intersectSphere(center: Vec3, radius: Float): Boolean {
    val p = closestPoint(center)
    val dx = p.x - center.x
    val dy = p.y - center.y
    val dz = p.z - center.z
    return (dx * dx + dy * dy + dz * dz) <= radius * radius
  }

  fun intersects(other: SimBox3D): Boolean =
    !(min.x > other.max.x || max.x < other.min.x ||
      min.y > other.max.y || max.y < other.min.y ||
      min.z > other.max.z || max.z < other.min.z)

  fun radius(): Float {
    if (max.x > max.y && max.x > max.z) return max.x
    if (max.y > max.z) return max.y
    return max.z
  }

  /**
   * Direct port of `CBox3D::rayIntersect()` (Woo, *Graphics Gems* p. 395).
   * Returns `null` when the segment `p + delta * t` (`t in [0, 1]`) misses the box.
   */
  fun rayIntersect(p: Vec3, delta: Vec3): SimBoxRayHit? {
    var inside = true

    val xt: Float
    var xn = 0f
    if (p.x < min.x) {
      val d = min.x - p.x
      if (d > delta.x || delta.x == 0f) return null
      xt = d / delta.x
      inside = false
      xn = -1f
    } else if (p.x > max.x) {
      val d = max.x - p.x
      if (d < delta.x || delta.x == 0f) return null
      xt = d / delta.x
      inside = false
      xn = 1f
    } else {
      xt = -1f
    }

    val yt: Float
    var yn = 0f
    if (p.y < min.y) {
      val d = min.y - p.y
      if (d > delta.y || delta.y == 0f) return null
      yt = d / delta.y
      inside = false
      yn = -1f
    } else if (p.y > max.y) {
      val d = max.y - p.y
      if (d < delta.y || delta.y == 0f) return null
      yt = d / delta.y
      inside = false
      yn = 1f
    } else {
      yt = -1f
    }

    val zt: Float
    var zn = 0f
    if (p.z < min.z) {
      val d = min.z - p.z
      if (d > delta.z || delta.z == 0f) return null
      zt = d / delta.z
      inside = false
      zn = -1f
    } else if (p.z > max.z) {
      val d = max.z - p.z
      if (d < delta.z || delta.z == 0f) return null
      zt = d / delta.z
      inside = false
      zn = 1f
    } else {
      zt = -1f
    }

    if (inside) {
      val len = sqrt(delta.x * delta.x + delta.y * delta.y + delta.z * delta.z)
      return if (len > 1e-6f) {
        SimBoxRayHit(0f, -delta.x / len, -delta.y / len, -delta.z / len)
      } else {
        SimBoxRayHit(0f, 0f, 1f, 0f)
      }
    }

    var which = 0
    var t = xt
    if (yt > t) {
      which = 1
      t = yt
    }
    if (zt > t) {
      which = 2
      t = zt
    }
    if (t < 0f || t > 1f) return null

    return when (which) {
      0 -> {
        val y = p.y + delta.y * t
        val z = p.z + delta.z * t
        if (y < min.y || y > max.y || z < min.z || z > max.z) null
        else SimBoxRayHit(t, xn, 0f, 0f)
      }
      1 -> {
        val x = p.x + delta.x * t
        val z = p.z + delta.z * t
        if (x < min.x || x > max.x || z < min.z || z > max.z) null
        else SimBoxRayHit(t, 0f, yn, 0f)
      }
      else -> {
        val x = p.x + delta.x * t
        val y = p.y + delta.y * t
        if (x < min.x || x > max.x || y < min.y || y > max.y) null
        else SimBoxRayHit(t, 0f, 0f, zn)
      }
    }
  }
}
