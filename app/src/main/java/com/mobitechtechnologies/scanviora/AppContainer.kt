package com.mobitechtechnologies.scanviora

import android.app.Application
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.ProcessLifecycleOwner
import com.mobitechtechnologies.scanviora.data.DocumentRepository
import com.mobitechtechnologies.scanviora.data.FileStore
import com.mobitechtechnologies.scanviora.data.SettingsStore
import com.mobitechtechnologies.scanviora.data.db.AppDatabase
import com.mobitechtechnologies.scanviora.export.Exporter
import com.mobitechtechnologies.scanviora.ocr.OcrEngine
import com.mobitechtechnologies.scanviora.security.AppLockController
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking

class AppContainer(app: Application) {
    val appScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    val db = AppDatabase.build(app)
    val files = FileStore(app)
    val ocr = OcrEngine()
    val repository = DocumentRepository(app, db, files, ocr)
    val settings = SettingsStore(app)
    val exporter = Exporter(app)
    val appLock = AppLockController()
}

class ScanvioraApp : Application() {
    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        PDFBoxResourceLoader.init(applicationContext)
        container = AppContainer(this)
        val c = container
        // Leftovers from a previous process: decrypted copies and stale exports.
        c.files.clearUnlocked()
        java.io.File(cacheDir, "exports").deleteRecursively()

        val lockOn = runBlocking { c.settings.settings.first().appLock }
        c.appLock.setEnabled(lockOn, initial = true)
        c.appScope.launch { c.settings.settings.collect { c.appLock.setEnabled(it.appLock, initial = false) } }

        ProcessLifecycleOwner.get().lifecycle.addObserver(object : DefaultLifecycleObserver {
            override fun onStop(owner: LifecycleOwner) { c.appLock.onBackground() }
            override fun onStart(owner: LifecycleOwner) {
                if (c.appLock.onForeground()) c.repository.lockAllSessions()
            }
        })
    }
}
