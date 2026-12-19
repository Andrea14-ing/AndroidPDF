// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 Andrea A (Andrea14-ing)

package com.andrea.pdfreader.pdf

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class RenderMathTest {
  @Test fun renderScaleRoundsUpAndCaps() {
    assertEquals(1, RenderMath.renderScale(1f))
    assertEquals(2, RenderMath.renderScale(1.2f))
    assertEquals(2, RenderMath.renderScale(2f))
    assertEquals(3, RenderMath.renderScale(2.5f))
    assertEquals(3, RenderMath.renderScale(5f))
    assertEquals(1, RenderMath.renderScale(0.5f))
  }

  @Test fun renderWidthFollowsViewport() {
    assertEquals(1080, RenderMath.renderWidth(1080, 1, 595f / 842f))
    assertEquals(2160, RenderMath.renderWidth(1080, 2, 595f / 842f))
  }

  @Test fun renderWidthStaysUnderPixelBudget() {
    val aspect = 595f / 842f // A4
    val w = RenderMath.renderWidth(1440, 3, aspect)
    val h = w / aspect
    assertTrue(w < 1440 * 3)
    assertTrue(w * h <= RenderMath.MAX_PAGE_PIXELS * 1.001)
  }
}
