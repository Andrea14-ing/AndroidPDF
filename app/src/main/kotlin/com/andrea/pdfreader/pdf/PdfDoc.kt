// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 Andrea A (Andrea14-ing)

package com.andrea.pdfreader.pdf

import android.content.Context
import android.graphics.Bitmap
import android.annotation.SuppressLint
import android.graphics.Color
import android.graphics.RectF
import android.graphics.pdf.PdfRenderer
import android.net.Uri
import android.os.Build
import android.os.ParcelFileDescriptor
import android.os.ext.SdkExtensions
import android.util.LruCache
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import kotlin.math.roundToInt

/** Dimensioni di una pagina in punti PDF. */
data class PageSize(val width: Int, val height: Int) {
  val aspect: Float get() = width.toFloat() / height.toFloat()
}

/** Una occorrenza trovata: pagina e rettangoli (in punti PDF; più di uno se va a capo). */
data class SearchHit(val page: Int, val rects: List<RectF>)

/** Il PDF è protetto da password: PdfRenderer non lo può aprire. */
class PasswordProtectedException : Exception()

/**
 * Documento PDF aperto con il renderer integrato in Android.
 *
 * PdfRenderer non è thread-safe e tiene aperta una pagina alla volta: ogni accesso passa
 * per [mutex]. Le pagine renderizzate restano in una cache LRU dimensionata sulla memoria.
 */
class PdfDoc private constructor(
  private val pfd: ParcelFileDescriptor,
  private val renderer: PdfRenderer,
  val pageSizes: List<PageSize>,
  /** Copia locale, se il file non era leggibile direttamente (es. stream non ricercabile). */
  val localCopy: File?,
) {
  private val mutex = Mutex()
  private var closed = false

  private val cache = object : LruCache<Long, Bitmap>(cacheBytes()) {
    override fun sizeOf(key: Long, value: Bitmap) = value.byteCount
  }

  val pageCount: Int get() = pageSizes.size

  fun cached(index: Int, widthPx: Int): Bitmap? = cache.get(key(index, widthPx))

  /** Renderizza la pagina [index] larga [widthPx] pixel (sfondo bianco). */
  suspend fun render(index: Int, widthPx: Int): Bitmap? = withContext(Dispatchers.Default) {
    val k = key(index, widthPx)
    cache.get(k)?.let { return@withContext it }
    mutex.withLock {
      ensureActive()
      if (closed) return@withContext null
      cache.get(k)?.let { return@withContext it }
      val size = pageSizes[index]
      val h = (widthPx / size.aspect).roundToInt().coerceAtLeast(1)
      val bmp = Bitmap.createBitmap(widthPx, h, Bitmap.Config.ARGB_8888)
      bmp.eraseColor(Color.WHITE)
      val page = renderer.openPage(index)
      try {
        page.render(bmp, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
      } finally {
        page.close()
      }
      cache.put(k, bmp)
      bmp
    }
  }

  /**
   * Cerca [query] pagina per pagina (senza distinguere maiuscole/minuscole).
   * Emette una lista per ogni pagina, anche vuota, così chi ascolta può mostrare l'avanzamento.
   * Il lock viene rilasciato tra una pagina e l'altra: il rendering resta reattivo.
   */
  @SuppressLint("NewApi") // protetto da isSearchSupported
  fun search(query: String): Flow<List<SearchHit>> = flow {
    for (i in 0 until pageCount) {
      val matches = mutex.withLock {
        if (closed) return@flow
        val page = renderer.openPage(i)
        try {
          page.searchText(query)
        } finally {
          page.close()
        }
      }
      emit(matches.map { m -> SearchHit(i, m.bounds.map(::RectF)) })
    }
  }.flowOn(Dispatchers.Default)

  /** Chiude il documento dopo l'eventuale rendering in corso. Non blocca il chiamante. */
  fun close() {
    CoroutineScope(Dispatchers.Default + NonCancellable).launch {
      mutex.withLock {
        if (closed) return@withLock
        closed = true
        cache.evictAll()
        runCatching { renderer.close() }
        runCatching { pfd.close() }
        localCopy?.delete()
      }
    }
  }

  companion object {
    /**
     * La ricerca nel testo di PdfRenderer esiste da Android 15, e su Android 12–14
     * con l'estensione SDK 13 (arriva con gli aggiornamenti di sistema di Google Play).
     */
    val isSearchSupported: Boolean =
      Build.VERSION.SDK_INT >= 35 ||
        (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
          SdkExtensions.getExtensionVersion(Build.VERSION_CODES.S) >= 13)

    private fun key(index: Int, widthPx: Int) = (index.toLong() shl 32) or widthPx.toLong()

    private fun cacheBytes(): Int =
      (Runtime.getRuntime().maxMemory() / 4).coerceAtMost(Int.MAX_VALUE.toLong()).toInt()

    /** Apre [uri]; se il descrittore non è ricercabile, copia prima il file nella cache. */
    suspend fun open(context: Context, uri: Uri): PdfDoc = withContext(Dispatchers.IO) {
      val cr = context.contentResolver
      val direct = runCatching {
        val pfd = cr.openFileDescriptor(uri, "r") ?: throw IOException("File non leggibile")
        try {
          pfd to PdfRenderer(pfd)
        } catch (e: Throwable) {
          pfd.close()
          throw e
        }
      }
      val (pfd, renderer, copy) = direct.fold(
        onSuccess = { Triple(it.first, it.second, null) },
        onFailure = { e ->
          if (e is SecurityException && isPasswordError(e)) throw PasswordProtectedException()
          // Fallback: copia locale (provider che restituiscono pipe o stream)
          val dir = File(context.cacheDir, "open").apply { mkdirs() }
          val stale = System.currentTimeMillis() - 24 * 3600 * 1000L
          dir.listFiles()?.filter { it.lastModified() < stale }?.forEach { it.delete() }
          val f = File.createTempFile("doc", ".pdf", dir)
          (cr.openInputStream(uri) ?: throw IOException("File non leggibile")).use { input ->
            f.outputStream().use { input.copyTo(it, 64 * 1024) }
          }
          val pfd = ParcelFileDescriptor.open(f, ParcelFileDescriptor.MODE_READ_ONLY)
          try {
            Triple(pfd, PdfRenderer(pfd), f)
          } catch (e2: SecurityException) {
            pfd.close(); f.delete()
            throw PasswordProtectedException()
          } catch (e2: Throwable) {
            pfd.close(); f.delete()
            throw e2
          }
        },
      )
      val sizes = List(renderer.pageCount) { i ->
        val p = renderer.openPage(i)
        try {
          PageSize(p.width.coerceAtLeast(1), p.height.coerceAtLeast(1))
        } finally {
          p.close()
        }
      }
      PdfDoc(pfd, renderer, sizes, copy)
    }

    // PdfRenderer segnala i PDF cifrati con SecurityException; i permessi negati del
    // provider sono anch'essi SecurityException ma con messaggi su "permission".
    private fun isPasswordError(e: SecurityException): Boolean =
      e.message?.contains("permission", ignoreCase = true) != true
  }
}
