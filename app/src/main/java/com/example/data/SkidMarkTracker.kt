package com.example.data

import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Port of Terminal Reality's 1999 `SKID.CPP` (`CSkid` / `CSkidList`) ring-buffer tire track/skid mark system.
 * Stores tire marks in wrapped terrain tile-space coordinates (ft) so rendering stays rock-solid
 * across the endless wrapping ground window.
 */
data class SkidQuad(
  val p1x: Float, val p1y: Float, val p1z: Float,
  val p2x: Float, val p2y: Float, val p2z: Float,
  val p3x: Float, val p3y: Float, val p3z: Float,
  val p4x: Float, val p4y: Float, val p4z: Float,
  val lengthV: Float,
  val tireNum: Int,
  val isDarkSkid: Boolean,
)

class SkidList(
  private val maxQuads: Int = MAX_SKID_QUAD,
) {
  private val quads = arrayOfNulls<SkidQuad>(maxQuads)
  private var next = 0
  private var wrapped = false
  private var lastGround = false
  private var startX = 0f
  private var startZ = 0f
  private var lastQuad: SkidQuad? = null
  private var danglingMark: SkidQuad? = null

  val permanentQuadCount: Int get() = if (wrapped) maxQuads else next
  val isWrapped: Boolean get() = wrapped

  fun reset() {
    quads.fill(null)
    next = 0
    wrapped = false
    lastGround = false
    lastQuad = null
    danglingMark = null
  }

  /**
   * Advances one tire (`tireNum`: 0=FR, 1=FL, 2=RR, 3=RL) using exact `SKID.CPP::trackTire` rules.
   * Positions `(posXFt, posZFt)` are unwrapped or wrapped in feet; `groundHeightFtAt` samples height in ft.
   */
  fun trackTire(
    posXFt: Float,
    posZFt: Float,
    forwardVelFtPerSec: Float,
    tireWidthFt: Float,
    onGround: Boolean,
    tireNum: Int,
    worldSpanFt: Float,
    isDarkSkid: Boolean = false,
    groundHeightFtAt: (xFt: Float, zFt: Float) -> Float,
  ) {
    if (onGround && !lastGround) {
      startX = posXFt
      startZ = posZFt
      lastQuad = null
      danglingMark = null
    }

    if (onGround && lastGround) {
      val dx = shortestWrappedDelta(posXFt, startX, worldSpanFt)
      val dz = shortestWrappedDelta(posZFt, startZ, worldSpanFt)
      val dist = sqrt(dx * dx + dz * dz)
      if (dist > MAX_SEGMENT_DIST_FT) {
        // Too big (e.g. teleport/reset), restart mark per SKID.CPP line 312
        lastGround = false
        lastQuad = null
        danglingMark = null
        return
      } else if (dist > 0.05f) {
        val dcmp = if (forwardVelFtPerSec > 20.0f) 4.0f else 1.0f
        val w = if (forwardVelFtPerSec < 0.0f) -tireWidthFt else tireWidthFt
        val endX = startX + dx
        val endZ = startZ + dz
        if (dist > dcmp) {
          lastQuad = addSkid(startX, startZ, endX, endZ, lastQuad, w, tireNum, dcmp, true, isDarkSkid, groundHeightFtAt)
          startX = posXFt
          startZ = posZFt
          danglingMark = null
        } else {
          danglingMark = addSkid(startX, startZ, endX, endZ, lastQuad, w, tireNum, dcmp, false, isDarkSkid, groundHeightFtAt)
        }
      }
    }

    if (!onGround && lastGround) {
      danglingMark = null
      lastQuad = null
    }

    lastGround = onGround
  }

  private fun addSkid(
    sx: Float,
    sz: Float,
    ex: Float,
    ez: Float,
    last: SkidQuad?,
    width: Float,
    tireNum: Int,
    lengthV: Float,
    permanent: Boolean,
    isDarkSkid: Boolean,
    groundHeightFtAt: (Float, Float) -> Float,
  ): SkidQuad {
    val uxRaw = ex - sx
    val uzRaw = ez - sz
    val uLen = sqrt(uxRaw * uxRaw + uzRaw * uzRaw).coerceAtLeast(1e-4f)
    val ux = uxRaw / uLen
    val uz = uzRaw / uLen

    // SKID.CPP line 382: perpendicular heading atan2(u1.z, u1.x) + PI/2
    val a = atan2(uz.toDouble(), ux.toDouble()).toFloat() + SimMath.PI_OVER_TWO_F
    val s = sin(a.toDouble()).toFloat()
    val c = cos(a.toDouble()).toFloat()

    val p3x: Float; val p3z: Float; val p4x: Float; val p4z: Float
    if ((tireNum and 1) != 0) {
      if (width > 0f) {
        p3x = ex - c * width; p3z = ez - s * width
        p4x = ex; p4z = ez
      } else {
        p3x = ex; p3z = ez
        p4x = ex - c * width; p4z = ez - s * width
      }
    } else {
      if (width > 0f) {
        p3x = ex; p3z = ez
        p4x = ex + c * width; p4z = ez + s * width
      } else {
        p3x = ex + c * width; p3z = ez + s * width
        p4x = ex; p4z = ez
      }
    }

    // Bias +0.1 ft above ground matching SKID.CPP lines 419-420
    val p3y = groundHeightFtAt(p3x, p3z) + GROUND_BIAS_FT
    val p4y = groundHeightFtAt(p4x, p4z) + GROUND_BIAS_FT

    val p1x: Float; val p1y: Float; val p1z: Float
    val p2x: Float; val p2y: Float; val p2z: Float
    if (last == null) {
      if ((tireNum and 1) != 0) {
        if (width > 0f) {
          p1x = sx - c * width; p1z = sz - s * width
          p2x = sx; p2z = sz
        } else {
          p1x = sx; p1z = sz
          p2x = sx - c * width; p2z = sz - s * width
        }
      } else {
        if (width > 0f) {
          p1x = sx; p1z = sz
          p2x = sx + c * width; p2z = sz + s * width
        } else {
          p1x = sx + c * width; p1z = sz + s * width
          p2x = sx; p2z = sz
        }
      }
      p1y = groundHeightFtAt(p1x, p1z) + GROUND_BIAS_FT
      p2y = groundHeightFtAt(p2x, p2z) + GROUND_BIAS_FT
    } else {
      p1x = last.p3x; p1y = last.p3y; p1z = last.p3z
      p2x = last.p4x; p2y = last.p4y; p2z = last.p4z
    }

    val quad =
      SkidQuad(
        p1x = p1x, p1y = p1y, p1z = p1z,
        p2x = p2x, p2y = p2y, p2z = p2z,
        p3x = p3x, p3y = p3y, p3z = p3z,
        p4x = p4x, p4y = p4y, p4z = p4z,
        lengthV = lengthV,
        tireNum = tireNum,
        isDarkSkid = isDarkSkid,
      )

    if (permanent) {
      quads[next] = quad
      next++
      if (next >= maxQuads) {
        next = 0
        wrapped = true
      }
    }
    return quad
  }

  /** Iterates oldest-to-newest with SKID.CPP age opacity `alpha ∈ (0, 1]`. */
  fun forEachOrdered(consumer: (quad: SkidQuad, alpha: Float) -> Unit) {
    if (!wrapped && next == 0) {
      danglingMark?.let { consumer(it, 0.5f) }
      return
    }
    var start = if (!wrapped) 0 else (next + 1) % maxQuads
    val end = next
    var op = if (!wrapped) 255 else 0
    var safety = 0
    while (safety <= maxQuads) {
      safety++
      if (start == end) {
        danglingMark?.let {
          val a = ((op + 16).coerceAtMost(255) shr 1) / 255f
          consumer(it, a)
        }
        break
      }
      val q = quads[start]
      op = (op + 16).coerceAtMost(255)
      if (q != null) {
        consumer(q, (op shr 1) / 255f)
      }
      start = (start + 1) % maxQuads
    }
  }

  companion object {
    const val ORIGINAL_1999_MAX_SKID_QUAD = 25
    const val MAX_SKID_QUAD = 128
    const val MAX_SEGMENT_DIST_FT = 16.0f
    const val GROUND_BIAS_FT = 0.1f

    private fun shortestWrappedDelta(pos: Float, target: Float, span: Float): Float {
      if (span <= 0f) return pos - target
      var d = (pos - target) % span
      if (d > span * 0.5f) d -= span
      if (d < -span * 0.5f) d += span
      return d
    }
  }
}

/**
 * Tracks rear tire tracks/skids for the active player vehicle (matching `SKID.CPP` rear-tire loop).
 */
class SkidMarkTracker(maxQuadsPerTire: Int = SkidList.MAX_SKID_QUAD) {
  val rearRight = SkidList(maxQuadsPerTire)
  val rearLeft = SkidList(maxQuadsPerTire)

  @Volatile
  var version: Long = 0L
    private set

  fun reset() {
    rearRight.reset()
    rearLeft.reset()
    version++
  }

  fun updateFromDriveState(
    state: TruckDriveState,
    profile: TruckPhysicsProfile,
    tileSizeFt: Float,
    gridSize: Int,
    tireWidthFt: Float = 1.05f,
    groundHeightFtAt: (tileX: Float, tileZ: Float) -> Float,
  ) {
    val worldSpanFt = gridSize * tileSizeFt
    val canLeaveMark =
      (state.groundActions and (GroundTypes.CAN_LEAVE_TRACKS or GroundTypes.CAN_LEAVE_SKID)) != 0
    val isDarkSkid = state.isBraking || (state.groundActions and GroundTypes.CAN_LEAVE_SKID) != 0

    val headingRad = (state.headingDeg * SimMath.DEG_TO_RAD).toDouble()
    val fwdX = sin(headingRad).toFloat()
    val fwdZ = -cos(headingRad).toFloat()
    val rightX = cos(headingRad).toFloat()
    val rightZ = sin(headingRad).toFloat()

    val halfWb = profile.wheelbaseFt * 0.5f
    val halfTw = profile.trackWidthFt * 0.5f

    val centerXFt = state.tileX * tileSizeFt
    val centerZFt = state.tileZ * tileSizeFt

    val rrXFt = centerXFt - fwdX * halfWb - rightX * halfTw
    val rrZFt = centerZFt - fwdZ * halfWb - rightZ * halfTw
    val rlXFt = centerXFt - fwdX * halfWb + rightX * halfTw
    val rlZFt = centerZFt - fwdZ * halfWb + rightZ * halfTw

    val beforeRR = rearRight.permanentQuadCount
    val beforeRL = rearLeft.permanentQuadCount

    val onGndRR = !state.isAirborne && state.onGroundRR && canLeaveMark
    val onGndRL = !state.isAirborne && state.onGroundRL && canLeaveMark

    rearRight.trackTire(
      posXFt = rrXFt,
      posZFt = rrZFt,
      forwardVelFtPerSec = state.bodyVelZ,
      tireWidthFt = tireWidthFt,
      onGround = onGndRR,
      tireNum = 2,
      worldSpanFt = worldSpanFt,
      isDarkSkid = isDarkSkid,
    ) { xFt, zFt -> groundHeightFtAt(xFt / tileSizeFt, zFt / tileSizeFt) }

    rearLeft.trackTire(
      posXFt = rlXFt,
      posZFt = rlZFt,
      forwardVelFtPerSec = state.bodyVelZ,
      tireWidthFt = tireWidthFt,
      onGround = onGndRL,
      tireNum = 3,
      worldSpanFt = worldSpanFt,
      isDarkSkid = isDarkSkid,
    ) { xFt, zFt -> groundHeightFtAt(xFt / tileSizeFt, zFt / tileSizeFt) }

    if (rearRight.permanentQuadCount != beforeRR || rearLeft.permanentQuadCount != beforeRL || onGndRR || onGndRL) {
      version++
    }
  }

  /** Returns a flat snapshot of all active quads across both rear tires for GL upload. */
  fun snapshotQuads(): List<Pair<SkidQuad, Float>> {
    val out = ArrayList<Pair<SkidQuad, Float>>(rearRight.permanentQuadCount + rearLeft.permanentQuadCount + 4)
    rearRight.forEachOrdered { q, a -> out.add(q to a) }
    rearLeft.forEachOrdered { q, a -> out.add(q to a) }
    return out
  }
}
