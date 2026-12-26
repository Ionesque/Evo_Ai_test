package com.example.render

import kotlin.math.sqrt

/**
 * Lightweight camera frustum & behind-plane culler operating in tile-local XZ space.
 * Rejects terrain tiles (and track overlays) behind the camera plane or outside a generous
 * horizontal view cone so wide/landscape displays never clip screen corners.
 */
data class TerrainCameraCull(
  val enabled: Boolean = false,
  val camX: Float = 0f,
  val camZ: Float = 0f,
  val fwdX: Float = 0f,
  val fwdY: Float = 0f,
  val fwdZ: Float = -1f,
  /**
   * Cosine of horizontal half-angle cutoff (~77° half-angle = 154° cone by default).
   * Gives >30° safety margin beyond typical 48° vertical FOV on wide screens.
   */
  val cosHalfAngleCutoff: Float = 0.22f,
  /** Tiles within this distance of the camera are always retained to avoid near-plane popping. */
  val nearKeepRadius: Float = EndlessTerrainBuilder.TILE_WORLD_SIZE * 2.6f,
) {
  private val horizFwdLen: Float = sqrt(fwdX * fwdX + fwdZ * fwdZ)
  private val normFx: Float = if (horizFwdLen >= 0.25f) fwdX / horizFwdLen else 0f
  private val normFz: Float = if (horizFwdLen >= 0.25f) fwdZ / horizFwdLen else 0f
  private val active: Boolean = enabled && horizFwdLen >= 0.25f

  fun isPointVisible(worldX: Float, worldZ: Float, boundRadius: Float): Boolean {
    if (!active) return true
    val vx = worldX - camX
    val vz = worldZ - camZ
    val distSq = vx * vx + vz * vz
    val keepR = nearKeepRadius + boundRadius
    if (distSq <= keepR * keepR) return true

    val forwardDot = vx * normFx + vz * normFz
    // Reject anything strictly behind the camera plane (plus generous bounding radius slack)
    val backSlack = boundRadius + EndlessTerrainBuilder.TILE_WORLD_SIZE * 1.4f
    if (forwardDot < -backSlack) return false

    val dist = sqrt(distSq)
    // Wide horizontal cone rejection with bounding-sphere margin
    return (forwardDot + boundRadius) >= cosHalfAngleCutoff * dist
  }
}

data class TerrainCullStats(
  val visibleDetailTiles: Int = 0,
  val totalDetailTiles: Int = 0,
  val visibleDistantTiles: Int = 0,
  val totalDistantTiles: Int = 0,
) {
  val visibleTotal: Int
    get() = visibleDetailTiles + visibleDistantTiles

  val totalCandidateTiles: Int
    get() = totalDetailTiles + totalDistantTiles

  val culledTiles: Int
    get() = (totalCandidateTiles - visibleTotal).coerceAtLeast(0)

  val culledPercent: Int
    get() =
      if (totalCandidateTiles <= 0) 0
      else ((culledTiles * 100f) / totalCandidateTiles).toInt().coerceIn(0, 100)
}
