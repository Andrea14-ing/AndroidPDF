// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 Andrea A (Andrea14-ing)

package com.andrea.pdfreader.ui

import android.graphics.Bitmap
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateCentroid
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.layout
import androidx.compose.ui.unit.dp
import com.andrea.pdfreader.pdf.PdfDoc
import com.andrea.pdfreader.pdf.RenderMath
import com.andrea.pdfreader.pdf.SearchHit
import kotlin.math.roundToInt

/**
 * Pagine in colonna, scorrimento verticale. Zoom a due dita (1x–5x) e doppio tocco;
 * a zoom > 1 il trascinamento orizzontale sposta la pagina. Le pagine vengono
 * ri-renderizzate a risoluzione più alta solo a gesto concluso.
 *
 * [highlights]: risultati di ricerca per pagina; [focus]: risultato selezionato, che viene
 * evidenziato in modo diverso e portato in vista.
 */
@Composable
fun PdfViewer(
  doc: PdfDoc,
  listState: LazyListState,
  modifier: Modifier = Modifier,
  highlights: Map<Int, List<SearchHit>> = emptyMap(),
  focus: SearchHit? = null,
) {
  BoxWithConstraints(modifier.fillMaxSize().clipToBounds().background(Color(0xFF525659))) {
    val viewportW = constraints.maxWidth
    var scale by rememberSaveable { mutableFloatStateOf(1f) }
    var offsetX by rememberSaveable { mutableFloatStateOf(0f) }
    var renderScale by remember { mutableIntStateOf(RenderMath.renderScale(scale)) }

    fun clampX(x: Float) = x.coerceIn(viewportW - viewportW * scale, 0f)

    /**
     * Porta lo zoom a [target]: il punto del documento che era sotto [from] finisce sotto [to]
     * (from = to per il doppio tocco; durante il pizzico il centro delle dita si sposta).
     */
    fun zoomTo(target: Float, from: Offset, to: Offset = from) {
      val newScale = target.coerceIn(RenderMath.MIN_ZOOM, RenderMath.MAX_ZOOM)
      val f = newScale / scale
      if (f == 1f && from == to) return
      // Pagina sotto il dito e punto al suo interno, nelle coordinate della lista
      val info = listState.layoutInfo
      val y = from.y - info.beforeContentPadding
      val yTo = to.y - info.beforeContentPadding
      val item = info.visibleItemsInfo.firstOrNull { y < it.offset + it.size }
      scale = newScale
      offsetX = clampX(to.x - (from.x - offsetX) * f)
      if (item != null) {
        val inItem = (y - item.offset).coerceAtLeast(0f)
        // Dopo il ridimensionamento lo stesso punto della pagina resta sotto il dito
        listState.requestScrollToItem(item.index, (inItem * f - yTo).roundToInt())
      }
    }

    // Porta il risultato selezionato a un terzo dell'altezza, e in vista anche in orizzontale
    LaunchedEffect(focus) {
      val hit = focus ?: return@LaunchedEffect
      val left = hit.rects.minOf { it.left }
      val right = hit.rects.maxOf { it.right }
      val top = hit.rects.minOf { it.top }
      val k = viewportW * scale / doc.pageSizes[hit.page].width
      if (left * k < -offsetX || right * k > -offsetX + viewportW) {
        offsetX = clampX(viewportW / 2f - (left + right) / 2f * k)
      }
      val viewportH = listState.layoutInfo.viewportSize.height
      listState.scrollToItem(hit.page, (top * k - viewportH / 3f).roundToInt().coerceAtLeast(0))
    }

    Box(
      Modifier
        .fillMaxSize()
        .pointerInput(viewportW) {
          awaitEachGesture {
            awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
            do {
              val event = awaitPointerEvent(PointerEventPass.Initial)
              if (event.changes.count { it.pressed } >= 2) {
                zoomTo(
                  scale * event.calculateZoom(),
                  from = event.calculateCentroid(useCurrent = false),
                  to = event.calculateCentroid(useCurrent = true),
                )
                event.changes.forEach { it.consume() }
              } else if (scale > 1f) {
                // Un dito: lo scorrimento verticale resta alla lista, l'orizzontale lo gestiamo qui
                offsetX = clampX(offsetX + event.changes.first().positionChange().x)
              }
            } while (event.changes.any { it.pressed })
            renderScale = RenderMath.renderScale(scale)
          }
        }
        .pointerInput(viewportW) {
          detectTapGestures(onDoubleTap = { pos ->
            zoomTo(if (scale > 1.05f) 1f else 2.5f, pos)
            renderScale = RenderMath.renderScale(scale)
          })
        },
    ) {
      val contentW = (viewportW * scale).roundToInt()
      LazyColumn(
        state = listState,
        contentPadding = PaddingValues(vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
        modifier = Modifier
          .fillMaxSize()
          .layout { measurable, c ->
            val p = measurable.measure(c.copy(minWidth = contentW, maxWidth = contentW))
            // Limite anche qui: dopo una rotazione il riquadro può essersi ristretto
            val x = offsetX.coerceIn((c.maxWidth - contentW).toFloat().coerceAtMost(0f), 0f)
            layout(c.maxWidth, p.height) { p.placeRelative(x.roundToInt(), 0) }
          },
      ) {
        items(count = doc.pageCount, key = { it }) { index ->
          val aspect = doc.pageSizes[index].aspect
          PdfPage(
            doc, index, RenderMath.renderWidth(viewportW, renderScale, aspect), aspect,
            hits = highlights[index].orEmpty(),
            focus = focus?.takeIf { it.page == index },
          )
        }
      }
    }
  }
}

@Composable
private fun PdfPage(
  doc: PdfDoc,
  index: Int,
  renderWidth: Int,
  aspect: Float,
  hits: List<SearchHit>,
  focus: SearchHit?,
) {
  // Tiene il bitmap precedente finché quello nuovo (a risoluzione diversa) non è pronto
  var bitmap by remember(doc, index) { mutableStateOf<Bitmap?>(doc.cached(index, renderWidth)) }
  LaunchedEffect(doc, index, renderWidth) {
    doc.render(index, renderWidth)?.let { bitmap = it }
  }
  Box(Modifier.fillMaxWidth().aspectRatio(aspect).background(Color.White)) {
    bitmap?.let { bmp ->
      val image = remember(bmp) { bmp.asImageBitmap() }
      Image(image, contentDescription = null, contentScale = ContentScale.FillBounds, modifier = Modifier.fillMaxSize())
    }
    if (hits.isNotEmpty()) {
      val pageWidth = doc.pageSizes[index].width
      Canvas(Modifier.fillMaxSize()) {
        val k = size.width / pageWidth // punti PDF -> pixel
        for (hit in hits) {
          val color = if (hit == focus) FocusColor else HitColor
          for (r in hit.rects) {
            drawRect(color, Offset(r.left * k, r.top * k), Size(r.width() * k, r.height() * k))
          }
        }
      }
    }
  }
}

private val HitColor = Color(0x66FFD600)
private val FocusColor = Color(0x99FF6D00)
