// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 Andrea A (Andrea14-ing)

package com.andrea.pdfreader

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.core.content.IntentCompat
import com.andrea.pdfreader.ui.ReaderScreen
import com.andrea.pdfreader.ui.theme.PDFReaderTheme

class MainActivity : ComponentActivity() {
  private val vm: ReaderViewModel by viewModels()

  override fun onCreate(savedInstanceState: Bundle?) {
    super.onCreate(savedInstanceState)
    enableEdgeToEdge()
    if (savedInstanceState == null) handleIntent(intent)
    addOnNewIntentListener(::handleIntent)
    setContent { PDFReaderTheme { ReaderScreen(vm) } }
  }

  /** PDF ricevuto con "Apri con" (VIEW) o condiviso verso l'app (SEND). */
  private fun handleIntent(intent: Intent?) {
    val uri = when (intent?.action) {
      Intent.ACTION_VIEW -> intent.data
      Intent.ACTION_SEND -> IntentCompat.getParcelableExtra(intent, Intent.EXTRA_STREAM, Uri::class.java)
      else -> null
    }
    uri?.let(vm::open)
  }
}
