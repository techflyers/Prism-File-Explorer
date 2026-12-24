package com.techflyers.compose.file.explorer.screen.main.tab.files.search.ai

import android.content.Context

object OcrEngineProvider {
    fun create(context: Context): OcrEngine = TesseractOcrEngine(context.applicationContext)
}
