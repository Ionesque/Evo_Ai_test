package com.example.data

import com.example.model.EvoTrackData
import com.example.model.TrackCollisionBox
import com.example.model.TrackWaypoint
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

data class SimCheckpoint(
  val index: Int,
  val tileX: Float,
  val tileZ: Float,
  val worldX: Float,
  val worldY: Float,
  val worldZ: Float,
  val halfLengthFt: Float,
  val halfWidthFt: Float,
  val yawDeg: Float,
  val triggerRadiusFt: Float,
)

data class SimOverlayState(
  val odometerFt: Double = 0.0,
  val rollingOdomDigits: FloatArray = FloatArray(8),
  val raceTimeSec: Float = 0f,
  val currentLapTimeSec: Float = 0f,
  val previousLapTimeSec: Float = 0f,
  val fastestLapTimeSec: Float = 0f,
  val leadTrailSec: Float = 0f,
  val hasLeadTrail: Boolean = false,
  val lapsFinished: Int = 0,
  val totalLaps: Int = DEFAULT_TOTAL_LAPS,
  val nextCheckpointIndex: Int = 0,
  val totalCheckpoints: Int = 0,
  val sectorStartTimeSec: Float = 0f,
  val currentLapSectorTimes: List<Float> = emptyList(),
  val fastestLapSectorTimes: List<Float> = emptyList(),
  val finderAngleRad: Float = 0f,
  val finderIsAhead: Boolean = true,
  val finderDistanceFt: Float = 0f,
  val finderHasTarget: Boolean = false,
  val newLapBannerSec: Float = 0f,
  val newCheckpointBannerSec: Float = 0f,
  val newLapWasFastest: Boolean = false,
  val raceFinished: Boolean = false,
) {
  companion object {
    const val DEFAULT_TOTAL_LAPS = 3
  }

  override fun equals(other: Any?): Boolean {
    if (this === other) return true
    if (other !is SimOverlayState) return false
    return odometerFt == other.odometerFt &&
      rollingOdomDigits.contentEquals(other.rollingOdomDigits) &&
      raceTimeSec == other.raceTimeSec &&
      currentLapTimeSec == other.currentLapTimeSec &&
      previousLapTimeSec == other.previousLapTimeSec &&
      fastestLapTimeSec == other.fastestLapTimeSec &&
      leadTrailSec == other.leadTrailSec &&
      hasLeadTrail == other.hasLeadTrail &&
      lapsFinished == other.lapsFinished &&
      totalLaps == other.totalLaps &&
      nextCheckpointIndex == other.nextCheckpointIndex &&
      totalCheckpoints == other.totalCheckpoints &&
      sectorStartTimeSec == other.sectorStartTimeSec &&
      currentLapSectorTimes == other.currentLapSectorTimes &&
      fastestLapSectorTimes == other.fastestLapSectorTimes &&
      finderAngleRad == other.finderAngleRad &&
      finderIsAhead == other.finderIsAhead &&
      finderDistanceFt == other.finderDistanceFt &&
      finderHasTarget == other.finderHasTarget &&
      newLapBannerSec == other.newLapBannerSec &&
      newCheckpointBannerSec == other.newCheckpointBannerSec &&
      newLapWasFastest == other.newLapWasFastest &&
      raceFinished == other.raceFinished
  }

  override fun hashCode(): Int {
    var result = odometerFt.hashCode()
    result = 31 * result + rollingOdomDigits.contentHashCode()
    result = 31 * result + raceTimeSec.hashCode()
    result = 31 * result + currentLapTimeSec.hashCode()
    result = 31 * result + previousLapTimeSec.hashCode()
    result = 31 * result + fastestLapTimeSec.hashCode()
    result = 31 * result + leadTrailSec.hashCode()
    result = 31 * result + hasLeadTrail.hashCode()
    result = 31 * result + lapsFinished
    result = 31 * result + totalLaps
    result = 31 * result + nextCheckpointIndex
    result = 31 * result + totalCheckpoints
    result = 31 * result + sectorStartTimeSec.hashCode()
    result = 31 * result + currentLapSectorTimes.hashCode()
    result = 31 * result + fastestLapSectorTimes.hashCode()
    result = 31 * result + finderAngleRad.hashCode()
    result = 31 * result + finderIsAhead.hashCode()
    result = 31 * result + finderDistanceFt.hashCode()
    result = 31 * result + finderHasTarget.hashCode()
    result = 31 * result + newLapBannerSec.hashCode()
    result = 31 * result + newCheckpointBannerSec.hashCode()
    result = 31 * result + newLapWasFastest.hashCode()
    result = 31 * result + raceFinished.hashCode()
    return result
  }
}

/**
 * Direct Kotlin port of Terminal Reality's `OVERLAY.CPP` + `SIM.C::checkpointtest()`:
 * - Scrolling drum odometer (`drawOdom`, miles or km * 1.60934721869)
 * - Speedometer (`drawSpeedo`, 0..140 MPH or 0..280 KPH) and Tachometer (`drawTach`, redline band)
 * - Checkpoint & lap progression (`vehicleReachedCheckpoint`, `getDifferenceInLapTime`, `getTimeString`)
 * - Damped 3D-style checkpoint finder arrow (`drawFinder`, green when |angle| < pi/2 else red)
 */
object SimRaceOverlayEngine {

  private const val FEET_PER_MILE = 5280.0
  private const val MILES_TO_KM = 1.60934721869
  private const val BANNER_WAIT_SEC = 4.0f
  private const val HALF_PI = (PI * 0.5).toFloat()

  fun resolveCheckpoints(track: EvoTrackData?): List<SimCheckpoint> {
    if (track == null) return emptyList()
    val terrain = track.terrainData
    val grid = terrain?.gridSize ?: track.terrainGridSize.coerceAtLeast(1)
    val tileSize = terrain?.tileSizeFt ?: 32.0f

    val cpBoxes: List<TrackCollisionBox> =
      track.collisionBoxes
        .filter { it.boxType == SimBoxTypes.BOX_CHECKPOINT }
        .sortedBy { it.index }

    if (cpBoxes.isNotEmpty()) {
      return cpBoxes.mapIndexed { idx, box ->
        val halfL = max(box.lengthFt * 0.5f, 16f)
        val halfW = max(box.widthFt * 0.5f, 16f)
        SimCheckpoint(
          index = idx,
          tileX = wrapTile(box.x / tileSize, grid),
          tileZ = wrapTile(box.z / tileSize, grid),
          worldX = box.x,
          worldY = box.y,
          worldZ = box.z,
          halfLengthFt = halfL,
          halfWidthFt = halfW,
          yawDeg = box.yawDeg,
          triggerRadiusFt = max(max(halfL, halfW), 32f),
        )
      }
    }

    val wps: List<TrackWaypoint> = track.waypoints
    if (wps.isNotEmpty()) {
      return wps.mapIndexed { idx, wp ->
        SimCheckpoint(
          index = idx,
          tileX = wrapTile(wp.x / tileSize, grid),
          tileZ = wrapTile(wp.z / tileSize, grid),
          worldX = wp.x,
          worldY = wp.y,
          worldZ = wp.z,
          halfLengthFt = 36f,
          halfWidthFt = 36f,
          yawDeg = 0f,
          triggerRadiusFt = 42f,
        )
      }
    }

    return emptyList()
  }

  fun initialOverlayState(
    track: EvoTrackData?,
    tileX: Float,
    tileZ: Float,
    headingDeg: Float,
  ): SimOverlayState {
    val checkpoints = resolveCheckpoints(track)
    val grid = track?.terrainData?.gridSize ?: track?.terrainGridSize?.coerceAtLeast(1) ?: 256
    val tileSize = track?.terrainData?.tileSizeFt ?: 32f

    val target = checkpoints.firstOrNull()
    val bearing =
      if (target != null) {
        val dxFt = shortestWrappedDelta(target.tileX, tileX, grid) * tileSize
        val dzFt = shortestWrappedDelta(target.tileZ, tileZ, grid) * tileSize
        val relRad = computeRelativeFinderAngle(dxFt, dzFt, headingDeg)
        Triple(relRad, sqrt(dxFt * dxFt + dzFt * dzFt), true)
      } else {
        Triple(0f, 0f, false)
      }

    return SimOverlayState(
      totalLaps = SimOverlayState.DEFAULT_TOTAL_LAPS,
      nextCheckpointIndex = 0,
      totalCheckpoints = checkpoints.size,
      finderAngleRad = bearing.first,
      finderIsAhead = abs(wrapPi(bearing.first)) < HALF_PI,
      finderDistanceFt = bearing.second,
      finderHasTarget = bearing.third,
    )
  }

  fun step30Hz(
    prev: SimOverlayState,
    track: EvoTrackData?,
    prevTileX: Float,
    prevTileZ: Float,
    nextTileX: Float,
    nextTileZ: Float,
    headingDeg: Float,
    dt: Float,
    useMetricUnits: Boolean = false,
  ): SimOverlayState {
    val terrain = track?.terrainData
    val grid = terrain?.gridSize ?: track?.terrainGridSize?.coerceAtLeast(1) ?: 256
    val tileSize = terrain?.tileSizeFt ?: 32f

    // 1. Accumulate distance driven in feet (wrapped shortest delta avoids 256x256 seam spikes)
    val stepDxFt = shortestWrappedDelta(nextTileX, prevTileX, grid) * tileSize
    val stepDzFt = shortestWrappedDelta(nextTileZ, prevTileZ, grid) * tileSize
    val stepDistFt = sqrt((stepDxFt * stepDxFt + stepDzFt * stepDzFt).toDouble())
    val nextOdomFt = prev.odometerFt + stepDistFt

    // 2. Smooth mechanical odometer drum roll (`OVERLAY.CPP::drawOdom` lines 1597-1616)
    val odomText = formatOdometer(nextOdomFt, useMetricUnits)
    val nextRolling = prev.rollingOdomDigits.copyOf()
    for (i in 0 until 8) {
      if (i == 6) {
        nextRolling[i] = 0f
        continue
      }
      val c = odomText.getOrNull(i) ?: '0'
      val desired = if (c in '0'..'9') (c - '0').toFloat() else 0f
      var actual = nextRolling[i]
      if (actual != desired) {
        // charHeight (15) * dt * 0.25f per OVERLAY.CPP, clamped to avoid overshoot
        actual += 15f * dt * 0.25f
        if (actual >= 10f) actual -= 10f
        if (actual > desired && abs(actual - desired) < 5f) actual = desired
        if (abs(desired - actual) < 0.05f) actual = desired
      }
      nextRolling[i] = actual
    }

    // 3. Advance race & lap clocks
    val nextRaceTime = prev.raceTimeSec + dt
    var nextLapTime = prev.currentLapTimeSec + dt
    var nextPrevLapTime = prev.previousLapTimeSec
    var nextFastestLapTime = prev.fastestLapTimeSec
    var nextLeadTrail = prev.leadTrailSec
    var nextHasLeadTrail = prev.hasLeadTrail
    var nextLapsFinished = prev.lapsFinished
    var nextCpIdx = prev.nextCheckpointIndex
    var nextSectorStartTime = prev.sectorStartTimeSec
    var nextCurrentSectors = prev.currentLapSectorTimes
    var nextFastestSectors = prev.fastestLapSectorTimes
    var nextLapBanner = max(0f, prev.newLapBannerSec - dt)
    var nextCpBanner = max(0f, prev.newCheckpointBannerSec - dt)
    var nextNewLapFastest = prev.newLapWasFastest
    var nextRaceFinished = prev.raceFinished

    val checkpoints = resolveCheckpoints(track)
    val totalCps = checkpoints.size

    if (totalCps > 0) {
      val clampedCpIdx = nextCpIdx.coerceIn(0, totalCps - 1)
      val activeCp = checkpoints[clampedCpIdx]
      val dxCpFt = shortestWrappedDelta(nextTileX, activeCp.tileX, grid) * tileSize
      val dzCpFt = shortestWrappedDelta(nextTileZ, activeCp.tileZ, grid) * tileSize

      if (isVehicleInsideCheckpoint(dxCpFt, dzCpFt, activeCp)) {
        val sectorDuration = (nextRaceTime - nextSectorStartTime).coerceAtLeast(0.01f)
        nextSectorStartTime = nextRaceTime
        val updatedSectors = nextCurrentSectors + sectorDuration

        val passedIdx = clampedCpIdx + 1
        if (passedIdx >= totalCps) {
          // Completed full lap (`SIM.C::vehicleReachedCheckpoint`)
          val completedLapTime = updatedSectors.sum()
          nextPrevLapTime = completedLapTime
          val isFastest = nextFastestLapTime <= 0f || completedLapTime < nextFastestLapTime
          if (isFastest) {
            nextFastestLapTime = completedLapTime
            nextFastestSectors = updatedSectors
          }
          if (prev.hasLeadTrail || nextFastestSectors.isNotEmpty()) {
            val bestTotal = nextFastestSectors.sum()
            nextLeadTrail = bestTotal - completedLapTime
            nextHasLeadTrail = true
          }
          nextLapsFinished++
          nextCpIdx = 0
          nextCurrentSectors = emptyList()
          nextLapTime = 0f
          nextLapBanner = BANNER_WAIT_SEC
          nextCpBanner = 0f
          nextNewLapFastest = isFastest
          if (nextLapsFinished >= prev.totalLaps) {
            nextRaceFinished = true
          }
        } else {
          // Intermediate checkpoint (`OVERLAY.CPP::getDifferenceInLapTime`)
          if (nextFastestSectors.size >= passedIdx) {
            var bestAtCp = 0f
            for (k in 0 until passedIdx) {
              bestAtCp += nextFastestSectors[k]
            }
            nextLeadTrail = bestAtCp - updatedSectors.sum()
            nextHasLeadTrail = true
          }
          nextCpIdx = passedIdx
          nextCurrentSectors = updatedSectors
          nextCpBanner = BANNER_WAIT_SEC
          nextLapBanner = 0f
        }
      }
    }

    // 4. Update Finder Arrow target (`OVERLAY.CPP::drawFinder` lines 1065-1140)
    var nextFinderAngle = prev.finderAngleRad
    var nextFinderDist = 0f
    var finderHasTarget = false
    val targetTilePos: Pair<Float, Float>? =
      if (totalCps > 0) {
        val cp = checkpoints[nextCpIdx.coerceIn(0, totalCps - 1)]
        finderHasTarget = true
        cp.tileX to cp.tileZ
      } else {
        track?.startWorldPos?.let { start ->
          finderHasTarget = true
          wrapTile(start.x / tileSize, grid) to wrapTile(start.z / tileSize, grid)
        }
      }

    if (targetTilePos != null) {
      val toTargetDxFt = shortestWrappedDelta(targetTilePos.first, nextTileX, grid) * tileSize
      val toTargetDzFt = shortestWrappedDelta(targetTilePos.second, nextTileZ, grid) * tileSize
      nextFinderDist = sqrt(toTargetDxFt * toTargetDxFt + toTargetDzFt * toTargetDzFt)
      val destRelRad = computeRelativeFinderAngle(toTargetDxFt, toTargetDzFt, headingDeg)
      val deltaAng = wrapPi(destRelRad - nextFinderAngle)
      nextFinderAngle = wrapPi(nextFinderAngle + deltaAng * (dt * 8.0f).coerceIn(0f, 1f))
    }

    val isAhead = abs(wrapPi(nextFinderAngle)) < HALF_PI

    return prev.copy(
      odometerFt = nextOdomFt,
      rollingOdomDigits = nextRolling,
      raceTimeSec = nextRaceTime,
      currentLapTimeSec = nextLapTime,
      previousLapTimeSec = nextPrevLapTime,
      fastestLapTimeSec = nextFastestLapTime,
      leadTrailSec = nextLeadTrail,
      hasLeadTrail = nextHasLeadTrail,
      lapsFinished = nextLapsFinished,
      nextCheckpointIndex = nextCpIdx,
      totalCheckpoints = totalCps,
      sectorStartTimeSec = nextSectorStartTime,
      currentLapSectorTimes = nextCurrentSectors,
      fastestLapSectorTimes = nextFastestSectors,
      finderAngleRad = nextFinderAngle,
      finderIsAhead = isAhead,
      finderDistanceFt = nextFinderDist,
      finderHasTarget = finderHasTarget,
      newLapBannerSec = nextLapBanner,
      newCheckpointBannerSec = nextCpBanner,
      newLapWasFastest = nextNewLapFastest,
      raceFinished = nextRaceFinished,
    )
  }

  /**
   * Relative angle in radians (`0` = straight ahead along vehicle heading, `+pi/2` = right, `-pi/2` = left, `pi` = behind).
   * Matches `heading 0° = North = -tileZ`, `heading 90° = East = +tileX`.
   */
  fun computeRelativeFinderAngle(dxFt: Float, dzFt: Float, headingDeg: Float): Float {
    if (dxFt * dxFt + dzFt * dzFt < 1e-4f) return 0f
    val bearingFromNorthRad = atan2(dxFt.toDouble(), (-dzFt).toDouble()).toFloat()
    val headingRad = (headingDeg * SimMath.DEG_TO_RAD)
    return wrapPi(bearingFromNorthRad - headingRad)
  }

  fun isVehicleInsideCheckpoint(dxFt: Float, dzFt: Float, cp: SimCheckpoint): Boolean {
    val yawRad = Math.toRadians((-cp.yawDeg).toDouble())
    val cosY = cos(yawRad).toFloat()
    val sinY = sin(yawRad).toFloat()
    val localX = abs(dxFt * cosY - dzFt * sinY)
    val localZ = abs(dxFt * sinY + dzFt * cosY)
    val boxBufferFt = 12f
    if (localX <= cp.halfLengthFt + boxBufferFt && localZ <= cp.halfWidthFt + boxBufferFt) {
      return true
    }
    return (dxFt * dxFt + dzFt * dzFt) <= cp.triggerRadiusFt * cp.triggerRadiusFt
  }

  /**
   * Exact port of `COverlay::getTimeString()` (`MM:SS.mmm` or `+/-MM:SS.mmm`).
   */
  fun formatTime(timeSec: Float, includePlusOrMinus: Boolean = false): String {
    val absTime = abs(timeSec)
    val totalWholeSec = floor(absTime.toDouble()).toInt()
    val minutes = (totalWholeSec / 60).coerceAtMost(99)
    val seconds = totalWholeSec % 60
    val millis = (((absTime - floor(absTime)) * 1000f).toInt()).coerceIn(0, 999)
    val prefix =
      if (includePlusOrMinus && timeSec != 0f) {
        if (timeSec > 0f) "+" else "-"
      } else {
        ""
      }
    return String.format("%s%02d:%02d.%03d", prefix, minutes, seconds, millis)
  }

  /**
   * Exact port of `drawOdom()` (`000000.0`, miles or `miles * 1.60934721869` km).
   */
  fun formatOdometer(distanceFt: Double, useMetricUnits: Boolean): String {
    val miles = max(0.0, distanceFt) / FEET_PER_MILE
    val display = if (useMetricUnits) miles * MILES_TO_KM else miles
    val whole = display.toInt().coerceAtMost(999999)
    val tenth = (((display - whole) * 10.0).toInt()).coerceIn(0, 9)
    return String.format("%06d.%d", whole, tenth)
  }

  fun wrapPi(rad: Float): Float = SimMath.wrapPi(rad)

  private fun shortestWrappedDelta(pos: Float, target: Float, grid: Int): Float {
    val g = grid.toFloat()
    var d = (pos - target) % g
    if (d > g * 0.5f) d -= g
    if (d < -g * 0.5f) d += g
    return d
  }

  private fun wrapTile(v: Float, grid: Int): Float {
    val g = grid.toFloat()
    val m = v % g
    return if (m < 0f) m + g else m
  }
}
