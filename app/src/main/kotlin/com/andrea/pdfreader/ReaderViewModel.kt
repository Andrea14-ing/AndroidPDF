// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 Andrea A (Andrea14-ing)

package com.andrea.pdfreader

import android.app.Application
import android.net.Uri
import android.provider.OpenableColumns
import androidx.core.content.FileProvider
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.viewModelScope
import com.andrea.pdfreader.pdf.PasswordProtectedException
import com.andrea.pdfreader.pdf.PdfDoc
import com.andrea.pdfreader.pdf.SearchHit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException

sealed interface ReaderState {
  data object Empty : ReaderState
  data object Loading : ReaderState
  data class Ready(val doc: PdfDoc, val name: String, val uri: Uri) : ReaderState
  data class Error(val message: String) : ReaderState
}

/** Stato della barra di ricerca (null nel ViewModel = barra chiusa). */
data class SearchState(
  val query: String = "",
  val hits: List<SearchHit> = emptyList(),
  /** Indice in [hits] del risultato selezionato, -1 se nessuno. */
  val current: Int = -1,
  val pagesDone: Int = 0,
  val running: Boolean = false,
) {
  val currentHit: SearchHit? get() = hits.getOrNull(current)
}

class ReaderViewModel(app: Application, private val saved: SavedStateHandle) : AndroidViewModel(app) {
  private val _state = MutableStateFlow<ReaderState>(ReaderState.Empty)
  val state = _state.asStateFlow()

  private val _messages = Channel<String>(Channel.BUFFERED)
  val messages = _messages.receiveAsFlow()

  private val _search = MutableStateFlow<SearchState?>(null)
  val search = _search.asStateFlow()

  private var openJob: Job? = null
  private var searchJob: Job? = null
  private val cr get() = getApplication<Application>().contentResolver

  init {
    // Dopo la chiusura del processo riapre l'ultimo documento
    saved.get<String>(KEY_URI)?.let { open(Uri.parse(it)) }
  }

  fun open(uri: Uri) {
    closeSearch()
    openJob?.cancel()
    (_state.value as? ReaderState.Ready)?.doc?.close()
    _state.value = ReaderState.Loading
    saved[KEY_URI] = uri.toString()
    openJob = viewModelScope.launch {
      _state.value = try {
        val doc = PdfDoc.open(getApplication(), uri)
        if (doc.pageCount == 0) {
          doc.close()
          ReaderState.Error(str(R.string.err_empty))
        } else {
          ReaderState.Ready(doc, displayName(uri), uri)
        }
      } catch (e: PasswordProtectedException) {
        ReaderState.Error(str(R.string.err_password))
      } catch (e: SecurityException) {
        ReaderState.Error(str(R.string.err_permission))
      } catch (e: Exception) {
        if (e is kotlinx.coroutines.CancellationException) throw e
        ReaderState.Error(str(R.string.err_open, e.localizedMessage ?: e.javaClass.simpleName))
      }
      if (_state.value !is ReaderState.Ready) saved.remove<String>(KEY_URI)
    }
  }

  fun openSearch() {
    if (_search.value == null) _search.value = SearchState()
  }

  fun closeSearch() {
    searchJob?.cancel()
    _search.value = null
  }

  /**
   * Nuova ricerca di [query]; il primo risultato selezionato è il primo da [startPage]
   * in poi (la pagina che si sta guardando), altrimenti il primo del documento.
   */
  fun setQuery(query: String, startPage: Int) {
    if (_search.value?.query == query) return
    searchJob?.cancel()
    _search.value = SearchState(query = query)
    val doc = (_state.value as? ReaderState.Ready)?.doc ?: return
    val q = query.trim()
    if (q.isEmpty()) return
    searchJob = viewModelScope.launch {
      delay(300) // attende che si smetta di scrivere
      _search.update { it?.copy(running = true) }
      doc.search(q).collect { pageHits ->
        _search.update { s ->
          s ?: return@update null
          val hits = s.hits + pageHits
          val current = if (s.current < 0 && pageHits.isNotEmpty() && pageHits[0].page >= startPage) {
            s.hits.size
          } else {
            s.current
          }
          s.copy(hits = hits, current = current, pagesDone = s.pagesDone + 1)
        }
      }
      _search.update { s ->
        s?.copy(running = false, current = if (s.current < 0 && s.hits.isNotEmpty()) 0 else s.current)
      }
    }
  }

  /** Passa al risultato successivo (+1) o precedente (-1), ricominciando dall'altro capo. */
  fun moveHit(step: Int) {
    _search.update { s ->
      if (s == null || s.hits.isEmpty()) s
      else s.copy(current = Math.floorMod(s.current + step, s.hits.size))
    }
  }

  /** Copia il documento aperto in [dest], scelto dall'utente con il selettore di sistema. */
  fun saveTo(dest: Uri) {
    val ready = _state.value as? ReaderState.Ready ?: return
    viewModelScope.launch {
      val ok = runCatching {
        withContext(Dispatchers.IO) {
          openSource(ready).use { input ->
            (cr.openOutputStream(dest, "wt") ?: throw IOException()).use { input.copyTo(it, 64 * 1024) }
          }
        }
      }
      _messages.send(
        ok.fold({ str(R.string.msg_saved) }, { str(R.string.err_save, it.localizedMessage ?: "") }),
      )
    }
  }

  /** Prepara una copia condivisibile e restituisce l'Uri del FileProvider (null se fallisce). */
  suspend fun prepareShare(): Uri? {
    val ready = _state.value as? ReaderState.Ready ?: return null
    val app = getApplication<Application>()
    return runCatching {
      withContext(Dispatchers.IO) {
        val dir = File(app.cacheDir, "shared").apply { mkdirs() }
        dir.listFiles()?.forEach { it.delete() }
        val out = File(dir, ready.name)
        openSource(ready).use { input -> out.outputStream().use { input.copyTo(it, 64 * 1024) } }
        FileProvider.getUriForFile(app, "${app.packageName}.fileprovider", out)
      }
    }.onFailure { _messages.send(str(R.string.err_share, it.localizedMessage ?: "")) }.getOrNull()
  }

  private fun openSource(ready: ReaderState.Ready) =
    ready.doc.localCopy?.inputStream() ?: cr.openInputStream(ready.uri) ?: throw IOException()

  private fun displayName(uri: Uri): String {
    val raw = runCatching {
      cr.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
        if (c.moveToFirst()) c.getString(0) else null
      }
    }.getOrNull() ?: uri.lastPathSegment?.substringAfterLast('/')
    val name = raw?.replace(Regex("[\\\\/:*?\"<>|]"), "_")?.takeIf { it.isNotBlank() } ?: "documento"
    return if (name.endsWith(".pdf", ignoreCase = true)) name else "$name.pdf"
  }

  private fun str(id: Int, vararg args: Any) = getApplication<Application>().getString(id, *args)

  override fun onCleared() {
    (_state.value as? ReaderState.Ready)?.doc?.close()
  }

  private companion object {
    const val KEY_URI = "uri"
  }
}
