package com.mobitechtechnologies.scanviora.ui.camera

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.FlashOff
import androidx.compose.material.icons.filled.FlashOn
import androidx.compose.material.icons.filled.NoPhotography
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.mobitechtechnologies.scanviora.ui.common.appContainer
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import java.io.File
import kotlin.coroutines.resume

@Composable
fun CameraScreen(existingDocId: Long, retakePageId: Long, onDone: (Long?) -> Unit, onCancel: () -> Unit) {
    val context = LocalContext.current
    val c = appContainer()
    val scope = rememberCoroutineScope()
    var granted by remember {
        mutableStateOf(ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED)
    }
    var askedOnce by rememberSaveable { mutableStateOf(false) }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted = it; askedOnce = true }
    LaunchedEffect(Unit) { if (!granted) permission.launch(Manifest.permission.CAMERA) }

    if (!granted) {
        PermissionDenied(
            askedOnce = askedOnce,
            retry = { permission.launch(Manifest.permission.CAMERA) },
            openSettings = {
                context.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", context.packageName, null)))
            },
            onCancel = onCancel,
        )
        return
    }

    val retake = retakePageId != -1L
    var docId by rememberSaveable { mutableLongStateOf(existingDocId) }
    var batch by rememberSaveable { mutableStateOf(existingDocId != -1L) }
    var captured by rememberSaveable { mutableIntStateOf(0) }
    var working by remember { mutableStateOf(false) }
    var flash by rememberSaveable { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }

    val lifecycleOwner = LocalLifecycleOwner.current
    val previewView = remember { PreviewView(context).apply { scaleType = PreviewView.ScaleType.FILL_CENTER } }
    val imageCapture = remember {
        ImageCapture.Builder().setCaptureMode(ImageCapture.CAPTURE_MODE_MAXIMIZE_QUALITY).build()
    }
    LaunchedEffect(flash) { imageCapture.flashMode = if (flash) ImageCapture.FLASH_MODE_ON else ImageCapture.FLASH_MODE_OFF }

    DisposableEffect(lifecycleOwner) {
        val future = ProcessCameraProvider.getInstance(context)
        future.addListener({
            try {
                val provider = future.get()
                val preview = Preview.Builder().build().also { it.setSurfaceProvider(previewView.surfaceProvider) }
                provider.unbindAll()
                provider.bindToLifecycle(lifecycleOwner, CameraSelector.DEFAULT_BACK_CAMERA, preview, imageCapture)
            } catch (e: Exception) {
                error = "Camera unavailable on this device. You can still import photos or PDFs."
            }
        }, ContextCompat.getMainExecutor(context))
        onDispose { runCatching { future.get().unbindAll() } }
    }

    fun shoot() {
        if (working) return
        working = true
        scope.launch {
            val file = c.files.newCaptureFile()
            val ok = takePicture(imageCapture, file, context)
            if (!ok) { error = "Capture failed. Try again."; working = false; return@launch }
            try {
                if (retake) {
                    c.repository.retakePage(retakePageId, file)
                    onDone(null)
                    return@launch
                }
                if (docId == -1L) docId = c.repository.createDraft()
                c.repository.addCapture(docId, file)
                captured++
                if (!batch) onDone(docId)
            } catch (e: Throwable) {
                error = "Couldn't save that page: ${e.message ?: "unknown error"}"
            } finally {
                working = false
            }
        }
    }

    Box(Modifier.fillMaxSize().background(Color.Black)) {
        AndroidView({ previewView }, Modifier.fillMaxSize())
        // Framing guide
        Box(
            Modifier.align(Alignment.Center).fillMaxWidth(0.84f).fillMaxHeight(0.62f)
                .border(2.dp, MaterialTheme.colorScheme.secondary.copy(alpha = 0.8f), RoundedCornerShape(18.dp))
        )
        Row(Modifier.fillMaxWidth().systemBarsPadding().padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = { if (captured > 0 && docId != -1L) onDone(docId) else onCancel() }) { Icon(Icons.Filled.Close, "Close", tint = Color.White) }
            Spacer(Modifier.weight(1f))
            IconButton(onClick = { flash = !flash }) { Icon(if (flash) Icons.Filled.FlashOn else Icons.Filled.FlashOff, "Flash", tint = Color.White) }
        }
        Column(
            Modifier.align(Alignment.BottomCenter).fillMaxWidth().systemBarsPadding().padding(bottom = 24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            error?.let { Text(it, color = Color.White, textAlign = TextAlign.Center, modifier = Modifier.padding(12.dp)) }
            Text(
                if (retake) "Retake page" else "Edges are detected automatically after each shot",
                color = Color.White.copy(alpha = 0.85f), style = MaterialTheme.typography.bodyMedium,
            )
            Spacer(Modifier.height(12.dp))
            if (!retake && existingDocId == -1L) Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                val colors = FilterChipDefaults.filterChipColors(labelColor = Color.White, selectedContainerColor = MaterialTheme.colorScheme.secondary)
                FilterChip(!batch, { batch = false }, { Text("Single") }, colors = colors, enabled = captured == 0)
                FilterChip(batch, { batch = true }, { Text("Batch") }, colors = colors, enabled = captured == 0)
            }
            Spacer(Modifier.height(16.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly, verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(64.dp), contentAlignment = Alignment.Center) {
                    if (captured > 0) Text("$captured", color = Color.White, style = MaterialTheme.typography.titleLarge)
                }
                Box(
                    Modifier.size(78.dp).clip(CircleShape).background(Color.White).padding(5.dp).clip(CircleShape)
                        .background(MaterialTheme.colorScheme.secondary).clickable(enabled = !working) { shoot() },
                    contentAlignment = Alignment.Center,
                ) { if (working) CircularProgressIndicator(color = Color.White, modifier = Modifier.size(32.dp)) }
                Box(Modifier.size(64.dp), contentAlignment = Alignment.Center) {
                    if (batch && captured > 0) Button(onClick = { onDone(docId) }) { Text("Done") }
                }
            }
        }
    }
}

private suspend fun takePicture(capture: ImageCapture, file: File, context: android.content.Context): Boolean =
    suspendCancellableCoroutine { cont ->
        capture.takePicture(
            ImageCapture.OutputFileOptions.Builder(file).build(),
            ContextCompat.getMainExecutor(context),
            object : ImageCapture.OnImageSavedCallback {
                override fun onImageSaved(output: ImageCapture.OutputFileResults) { if (cont.isActive) cont.resume(true) }
                override fun onError(exception: ImageCaptureException) { if (cont.isActive) cont.resume(false) }
            },
        )
    }

@Composable
private fun PermissionDenied(askedOnce: Boolean, retry: () -> Unit, openSettings: () -> Unit, onCancel: () -> Unit) {
    Column(Modifier.fillMaxSize().systemBarsPadding().padding(32.dp), verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) {
        Icon(Icons.Filled.NoPhotography, null, Modifier.size(56.dp), tint = MaterialTheme.colorScheme.primary)
        Spacer(Modifier.height(16.dp))
        Text("Camera access needed to scan", style = MaterialTheme.typography.titleLarge, textAlign = TextAlign.Center)
        Spacer(Modifier.height(8.dp))
        Text(
            "Scanviora only uses the camera while you're scanning. Photos stay on this device. " +
                "You can also import existing photos or PDFs from the home screen without granting camera access.",
            textAlign = TextAlign.Center, style = MaterialTheme.typography.bodyMedium,
        )
        Spacer(Modifier.height(24.dp))
        Button(onClick = retry) { Text("Allow camera") }
        if (askedOnce) { Spacer(Modifier.height(8.dp)); OutlinedButton(onClick = openSettings) { Text("Open app settings") } }
        Spacer(Modifier.height(8.dp))
        OutlinedButton(onClick = onCancel) { Text("Back") }
    }
}
