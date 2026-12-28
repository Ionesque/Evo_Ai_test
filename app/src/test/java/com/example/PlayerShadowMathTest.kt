package com.example

import com.example.model.TimeOfDay
import com.example.model.WeatherType
import com.example.render.PlayerShadowMath
import kotlin.math.sqrt
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PlayerShadowMathTest {

  private fun mulMat4Vec4(m: FloatArray, x: Float, y: Float, z: Float, w: Float): FloatArray {
    return floatArrayOf(
      m[0] * x + m[4] * y + m[8] * z + m[12] * w,
      m[1] * x + m[5] * y + m[9] * z + m[13] * w,
      m[2] * x + m[6] * y + m[10] * z + m[14] * w,
      m[3] * x + m[7] * y + m[11] * z + m[15] * w,
    )
  }

  @Test
  fun planarShadowProjectsOntoFlatAndSlopedPlanes() {
    val mat = FloatArray(16)
    val planeY = 0.25f
    assertTrue(
      PlayerShadowMath.buildPlanarShadowMatrix(
        out = mat,
        nx = 0f,
        ny = 1f,
        nz = 0f,
        planeD = -planeY,
      ),
    )

    // Point above plane projects exactly onto y = planeY along -sunDir
    val v = mulMat4Vec4(mat, 1.0f, 1.25f, 2.0f, 1.0f)
    val px = v[0] / v[3]
    val py = v[1] / v[3]
    val pz = v[2] / v[3]
    assertEquals(planeY, py, 1e-4f)
    val expected = PlayerShadowMath.projectPointOntoPlane(1.0f, 1.25f, 2.0f, 0f, 1f, 0f, -planeY)
    assertNotNull(expected)
    assertEquals(expected!!.first, px, 1e-4f)
    assertEquals(expected.third, pz, 1e-4f)
    assertTrue("Shadow shifts opposite positive sun X", px < 1.0f)
    assertTrue("Shadow shifts opposite positive sun Z", pz < 2.0f)

    // Sloped terrain plane check
    val (nx, ny, nz) = PlayerShadowMath.computeTerrainNormal(dyDx = 0.3f, dyDz = -0.2f)
    val nLen = sqrt(nx * nx + ny * ny + nz * nz)
    assertEquals(1.0f, nLen, 1e-5f)
    val planeD = -(ny * 0.5f)
    assertTrue(PlayerShadowMath.buildPlanarShadowMatrix(mat, nx, ny, nz, planeD))
    val sv = mulMat4Vec4(mat, 0.2f, 0.9f, -0.1f, 1.0f)
    val spx = sv[0] / sv[3]
    val spy = sv[1] / sv[3]
    val spz = sv[2] / sv[3]
    assertEquals(0f, nx * spx + ny * spy + nz * spz + planeD, 1e-4f)
  }

  @Test
  fun verticalCliffNormalIsSafelyRejected() {
    val mat = FloatArray(16)
    // Normal opposing light direction
    assertFalse(
      PlayerShadowMath.buildPlanarShadowMatrix(
        out = mat,
        nx = -1f,
        ny = 0f,
        nz = 0f,
        planeD = 0f,
      ),
    )
  }

  @Test
  fun shadowAlphaScalesWithTimeWeatherAndAirborneHeight() {
    val dayClear = PlayerShadowMath.computeShadowAlpha(TimeOfDay.DAY, WeatherType.CLEAR, 0f)
    val duskClear = PlayerShadowMath.computeShadowAlpha(TimeOfDay.DUSK, WeatherType.CLEAR, 0f)
    val nightClear = PlayerShadowMath.computeShadowAlpha(TimeOfDay.NIGHT, WeatherType.CLEAR, 0f)
    val dayRain = PlayerShadowMath.computeShadowAlpha(TimeOfDay.DAY, WeatherType.RAIN, 0f)
    val dayFog = PlayerShadowMath.computeShadowAlpha(TimeOfDay.DAY, WeatherType.DENSE_FOG, 0f)
    val dayJump = PlayerShadowMath.computeShadowAlpha(TimeOfDay.DAY, WeatherType.CLEAR, 20f)
    val dayHighJump = PlayerShadowMath.computeShadowAlpha(TimeOfDay.DAY, WeatherType.CLEAR, 60f)

    assertTrue(dayClear > duskClear && duskClear > nightClear)
    assertTrue(dayClear > dayRain && dayRain > dayFog)
    assertTrue(dayClear > dayJump && dayJump > dayHighJump)
    assertTrue(dayHighJump > 0.05f)
  }
}
