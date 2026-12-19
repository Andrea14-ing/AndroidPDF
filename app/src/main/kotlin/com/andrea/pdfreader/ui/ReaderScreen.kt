// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 Andrea A (Andrea14-ing)

package com.andrea.pdfreader.ui

import android.content.ActivityNotFoundException
import android.content.Intent
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.andrea.pdfreader.R
import com.andrea.pdfreader.ReaderState
import com.andrea.pdfreader.ReaderViewModel
import com.andrea.pdfreader.SearchState
import com.andrea.pdfreader.pdf.PdfDoc
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ReaderScreen(vm: ReaderViewModel) {
  val state by vm.state.collectAsStateWithLifecycle()
  val search by vm.search.collectAsStateWithLifecycle()
  val context = LocalContext.current
  val scope = rememberCoroutineScope()
  val snackbar = remember { SnackbarHostState() }

  LaunchedEffect(vm) { vm.messages.collect { snackbar.showSnackbar(it) } }

  val openLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
    if (uri != null) {
      // Permesso persistente: il file resta apribile anche dopo il riavvio dell'app
      runCatching {
        context.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
      }
      vm.open(uri)
    }
  }
  val saveLauncher = rememberLauncherForActivityResult(
    ActivityResultContracts.CreateDocument("application/pdf"),
  ) { uri: Uri? -> uri?.let(vm::saveTo) }

  val openPdf = { openLauncher.launch(arrayOf("application/pdf")) }
  val ready = state as? ReaderState.Ready
  // Pagina visibile: la ricerca parte da qui. Aggiornata dal visualizzatore.
  var visiblePage by remember { mutableStateOf(0) }

  val unsupportedMsg = stringResource(R.string.search_unsupported)
  val shareTitle = stringResource(R.string.share_title)

  BackHandler(enabled = search != null) { vm.closeSearch() }

  Scaffold(
    topBar = {
      val s = search
      if (s != null && ready != null) {
        SearchBar(
          state = s,
          onQuery = { vm.setQuery(it, visiblePage) },
          onMove = vm::moveHit,
          onClose = vm::closeSearch,
        )
      } else TopAppBar(
        title = {
          Text(
            ready?.name ?: stringResource(R.string.app_name),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            style = MaterialTheme.typography.titleMedium,
          )
        },
        actions = {
          if (ready != null) {
            IconButton(onClick = {
              if (PdfDoc.isSearchSupported) vm.openSearch()
              else scope.launch { snackbar.showSnackbar(unsupportedMsg) }
            }) {
              Icon(painterResource(R.drawable.ic_search), stringResource(R.string.action_search))
            }
          }
          IconButton(onClick = openPdf) {
            Icon(painterResource(R.drawable.ic_open), stringResource(R.string.action_open))
          }
          if (ready != null) {
            IconButton(onClick = { saveLauncher.launch(ready.name) }) {
              Icon(painterResource(R.drawable.ic_save), stringResource(R.string.action_save))
            }
            IconButton(onClick = {
              scope.launch {
                val uri = vm.prepareShare() ?: return@launch
                val send = Intent(Intent.ACTION_SEND).apply {
                  type = "application/pdf"
                  putExtra(Intent.EXTRA_STREAM, uri)
                  addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                }
                try {
                  context.startActivity(Intent.createChooser(send, shareTitle))
                } catch (_: ActivityNotFoundException) {
                }
              }
            }) {
              Icon(painterResource(R.drawable.ic_share), stringResource(R.string.action_share))
            }
          }
        },
      )
    },
    snackbarHost = { SnackbarHost(snackbar) },
  ) { padding ->
    Box(Modifier.fillMaxSize().padding(padding)) {
      when (val s = state) {
        ReaderState.Empty -> Message(
          title = stringResource(R.string.empty_title),
          body = stringResource(R.string.empty_hint),
          onOpen = openPdf,
        )
        ReaderState.Loading -> CircularProgressIndicator(Modifier.align(Alignment.Center))
        is ReaderState.Error -> Message(title = s.message, body = null, onOpen = openPdf)
        is ReaderState.Ready -> key(s.doc) {
          val listState = rememberLazyListState()
          val hits = search?.hits.orEmpty()
          val byPage = remember(hits) { hits.groupBy { it.page } }
          PdfViewer(s.doc, listState, highlights = byPage, focus = search?.currentHit)
          PageIndicator(listState, s.doc.pageCount, Modifier.align(Alignment.BottomCenter)) { visiblePage = it }
        }
      }
    }
  }
}

@Composable
private fun PageIndicator(
  listState: LazyListState,
  pageCount: Int,
  modifier: Modifier,
  onPageChange: (Int) -> Unit,
) {
  val scope = rememberCoroutineScope()
  var showDialog by rememberSaveable { mutableStateOf(false) }
  // Pagina corrente = quella che occupa il centro dello schermo
  val current by remember(listState) {
    derivedStateOf {
      val info = listState.layoutInfo
      val center = (info.viewportStartOffset + info.viewportEndOffset) / 2
      (info.visibleItemsInfo.firstOrNull { it.offset <= center && it.offset + it.size > center }?.index
        ?: listState.firstVisibleItemIndex) + 1
    }
  }

  LaunchedEffect(current) { onPageChange(current - 1) }

  Surface(
    onClick = { showDialog = true },
    shape = MaterialTheme.shapes.extraLarge,
    color = MaterialTheme.colorScheme.inverseSurface.copy(alpha = 0.85f),
    contentColor = MaterialTheme.colorScheme.inverseOnSurface,
    modifier = modifier.padding(16.dp),
  ) {
    Text(
      stringResource(R.string.page_indicator, current, pageCount),
      style = MaterialTheme.typography.labelLarge,
      modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
    )
  }

  if (showDialog) {
    GoToPageDialog(
      pageCount = pageCount,
      onDismiss = { showDialog = false },
      onGo = { page ->
        showDialog = false
        scope.launch { listState.scrollToItem(page - 1) }
      },
    )
  }
}

@Composable
private fun GoToPageDialog(pageCount: Int, onDismiss: () -> Unit, onGo: (Int) -> Unit) {
  var text by rememberSaveable { mutableStateOf("") }
  val page = text.toIntOrNull()?.takeIf { it in 1..pageCount }
  AlertDialog(
    onDismissRequest = onDismiss,
    title = { Text(stringResource(R.string.action_goto)) },
    text = {
      OutlinedTextField(
        value = text,
        onValueChange = { v -> text = v.filter(Char::isDigit).take(6) },
        label = { Text(stringResource(R.string.goto_hint, pageCount)) },
        singleLine = true,
        isError = text.isNotEmpty() && page == null,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number, imeAction = ImeAction.Go),
        keyboardActions = KeyboardActions(onGo = { page?.let(onGo) }),
      )
    },
    confirmButton = {
      TextButton(onClick = { page?.let(onGo) }, enabled = page != null) { Text(stringResource(R.string.action_go)) }
    },
    dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_cancel)) } },
  )
}

@Composable
private fun Message(title: String, body: String?, onOpen: () -> Unit) {
  Column(
    Modifier.fillMaxSize().padding(32.dp),
    verticalArrangement = Arrangement.Center,
    horizontalAlignment = Alignment.CenterHorizontally,
  ) {
    Icon(
      painterResource(R.drawable.ic_document),
      contentDescription = null,
      tint = MaterialTheme.colorScheme.primary,
      modifier = Modifier.size(72.dp),
    )
    Spacer(Modifier.height(16.dp))
    Text(title, style = MaterialTheme.typography.titleMedium, textAlign = TextAlign.Center)
    if (body != null) {
      Spacer(Modifier.height(8.dp))
      Text(
        body,
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        textAlign = TextAlign.Center,
      )
    }
    Spacer(Modifier.height(24.dp))
    Button(onClick = onOpen) { Text(stringResource(R.string.action_open)) }
  }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SearchBar(
  state: SearchState,
  onQuery: (String) -> Unit,
  onMove: (Int) -> Unit,
  onClose: () -> Unit,
) {
  val focus = remember { FocusRequester() }
  val keyboard = LocalSoftwareKeyboardController.current
  LaunchedEffect(Unit) { focus.requestFocus() }

  TopAppBar(
    navigationIcon = {
      IconButton(onClick = onClose) {
        Icon(painterResource(R.drawable.ic_close), stringResource(R.string.search_close))
      }
    },
    title = {
      TextField(
        value = state.query,
        onValueChange = onQuery,
        placeholder = { Text(stringResource(R.string.search_hint)) },
        singleLine = true,
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
        keyboardActions = KeyboardActions(onSearch = {
          keyboard?.hide()
          onMove(1)
        }),
        colors = TextFieldDefaults.colors(
          focusedContainerColor = Color.Transparent,
          unfocusedContainerColor = Color.Transparent,
          focusedIndicatorColor = Color.Transparent,
          unfocusedIndicatorColor = Color.Transparent,
        ),
        modifier = Modifier.focusRequester(focus),
      )
    },
    actions = {
      if (state.query.isNotBlank()) {
        val counter = when {
          state.hits.isEmpty() && state.running -> "…"
          state.hits.isEmpty() -> stringResource(R.string.search_none)
          else -> stringResource(R.string.search_counter, state.current + 1, state.hits.size) +
            if (state.running) "…" else ""
        }
        Text(counter, style = MaterialTheme.typography.labelLarge)
      }
      IconButton(onClick = { onMove(-1) }, enabled = state.hits.isNotEmpty()) {
        Icon(painterResource(R.drawable.ic_up), stringResource(R.string.search_prev))
      }
      IconButton(onClick = { onMove(1) }, enabled = state.hits.isNotEmpty()) {
        Icon(painterResource(R.drawable.ic_down), stringResource(R.string.search_next))
      }
    },
  )
}
