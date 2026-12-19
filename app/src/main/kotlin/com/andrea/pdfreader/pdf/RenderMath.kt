// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 Andrea A (Andrea14-ing)

package com.andrea.pdfreader.pdf

import kotlin.math.ceil
import kotlin.math.min
import kotlin.math.sqrt

/** Regole di risoluzione del rendering, separate dalla UI per poterle testare. */
object RenderMath {
  const val MIN_ZOOM = 1f
  const val MAX_ZOOM = 5f
  private const val MAX_RENDER_SCALE = 3

  /** Tetto di pixel per pagina: ~48 MB in ARGB_8888. */
  const val MAX_PAGE_PIXELS = 12_000_000

  /** Fattore di risoluzione (1, 2 o 3) per lo zoom [zoom]: arrotondato in su per restare nitidi. */
  fun renderScale(zoom: Float): Int = ceil(zoom.coerceIn(MIN_ZOOM, MAX_ZOOM)).toInt().coerceIn(1, MAX_RENDER_SCALE)

  /**
   * Larghezza in pixel del bitmap per una pagina con rapporto [aspect] (larghezza/altezza),
   * mostrata in un riquadro largo [viewportWidthPx] al fattore [scale], entro [MAX_PAGE_PIXELS].
   */
  fun renderWidth(viewportWidthPx: Int, scale: Int, aspect: Float): Int {
    val wanted = viewportWidthPx * scale
    val maxByPixels = sqrt(MAX_PAGE_PIXELS * aspect.toDouble()).toInt()
    return min(wanted, maxByPixels).coerceAtLeast(1)
  }
}
