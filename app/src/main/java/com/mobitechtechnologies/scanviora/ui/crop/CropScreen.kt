@file:OptIn(ExperimentalMaterial3Api::class, FlowPreview::class)

package com.mobitechtechnologies.scanviora.ui.crop

import android.graphics.Bitmap
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.horizontalScroll
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.AutoFixHigh
import androidx.compose.material.icons.filled.CropFree
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import com.mobitechtechnologies.scanviora.core.FilterPreset
import com.mobitechtechnologies.scanviora.core.Pt
import com.mobitechtechnologies.scanviora.core.Quad
import com.mobitechtechnologies.scanviora.imaging.ImageOps
import com.mobitechtechnologies.scanviora.ui.common.appContainer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.hypot

@Composable
fun CropScreen(pageId: Long, onDone: () -> Unit) {
    val c = appContainer()
    val repo = c.repository
    val scope = rememberCoroutineScope()
    var source by remember { mutableStateOf<Bitmap?>(null) }
    var quad by remember { mutableStateOf(Quad.FULL) }
    var preset by remember { mutableStateOf(FilterPreset.ENHANCED_COLOR) }
    var brightness by remember { mutableFloatStateOf(0f) }
    var contrast by remember { mutableFloatStateOf(1f) }
    var rotation by remember { mutableIntStateOf(0) }
    var tab by remember { mutableIntStateOf(0) }
    var preview by remember { mutableStateOf<Bitmap?>(null) }
    var saving by remember { mutableStateOf(false) }
    var note by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(pageId) {
        val p = c.db.pages().get(pageId) ?: return@LaunchedEffect
        quad = Quad.parse(p.quad) ?: Quad.FULL
        preset = FilterPreset.fromName(p.filter); brightness = p.brightness; contrast = p.contrast; rotation = p.rotation
        // Always edit from the preserved original, never from the processed copy.
        source = withContext(Dispatchers.IO) { ImageOps.decodeFile(c.files.resolve(p.originalFile), 1400) }
    }
    LaunchedEffect(source) {
        snapshotFlow { listOf(quad, preset, brightness, contrast, tab) }.debounce(150).collectLatest {
            val src = source ?: return@collectLatest
            if (tab != 1) return@collectLatest
            preview = withContext(Dispatchers.Default) {
                ImageOps.render(ImageOps.scaleDown(src.copy(Bitmap.Config.ARGB_8888, false), 900), quad, rotation, preset, brightness, contrast)
            }
        }
    }

    Scaffold(topBar = {
        TopAppBar(
            title = { Text("Crop & enhance") },
            navigationIcon = { IconButton(onClick = onDone) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Cancel") } },
            actions = {
                Button(enabled = !saving && source != null, onClick = {
                    saving = true
                    scope.launch { repo.updateAdjustments(pageId, quad, preset, brightness, contrast); saving = false; onDone() }
                }, modifier = Modifier.padding(end = 8.dp)) { Text("Apply") }
            },
        )
    }) { pad ->
        Column(Modifier.padding(pad).fillMaxSize()) {
            TabRow(selectedTabIndex = tab) {
                Tab(tab == 0, { tab = 0 }, text = { Text("Crop") })
                Tab(tab == 1, { tab = 1 }, text = { Text("Enhance") })
            }
            Box(Modifier.weight(1f).fillMaxWidth().padding(16.dp), contentAlignment = Alignment.Center) {
                val src = source
                when {
                    src == null || saving -> CircularProgressIndicator()
                    tab == 0 -> CropEditor(src, quad) { quad = it }
                    else -> preview?.let { Image(it.asImageBitmap(), "Preview", Modifier.fillMaxSize(), contentScale = ContentScale.Fit) } ?: CircularProgressIndicator()
                }
            }
            note?.let { Text(it, Modifier.padding(horizontal = 16.dp), style = MaterialTheme.typography.bodySmall) }
            if (tab == 0) {
                Row(Modifier.fillMaxWidth().padding(8.dp), horizontalArrangement = Arrangement.SpaceEvenly) {
                    TextButton(onClick = {
                        val s = source ?: return@TextButton
                        scope.launch {
                            val q = withContext(Dispatchers.Default) { ImageOps.detectQuad(s) }
                            note = if (q != null) { quad = q; null } else "Couldn't find the page edges. Drag the corners to fit the document."
                        }
                    }) { Icon(Icons.Filled.AutoFixHigh, null); Spacer(Modifier.size(6.dp)); Text("Auto-detect") }
                    TextButton(onClick = { quad = Quad.FULL; note = null }) { Icon(Icons.Filled.CropFree, null); Spacer(Modifier.size(6.dp)); Text("Full image") }
                }
            } else {
                Column(Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
                    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilterPreset.entries.forEach { f -> FilterChip(preset == f, { preset = f }, { Text(f.label) }) }
                    }
                    Text("Brightness", style = MaterialTheme.typography.labelLarge)
                    Slider(value = brightness, onValueChange = { brightness = it }, valueRange = -0.5f..0.5f)
                    Text("Contrast", style = MaterialTheme.typography.labelLarge)
                    Slider(value = contrast, onValueChange = { contrast = it }, valueRange = 0.5f..2f)
                    TextButton(onClick = { brightness = 0f; contrast = 1f }) { Text("Reset adjustments") }
                    Spacer(Modifier.height(4.dp))
                }
            }
        }
    }
}

/** Shows the original image with four draggable corner handles (manual crop fallback). */
@Composable
private fun CropEditor(bitmap: Bitmap, quad: Quad, onChange: (Quad) -> Unit) {
    val image = remember(bitmap) { bitmap.asImageBitmap() }
    val accent = MaterialTheme.colorScheme.secondary
    val density = LocalDensity.current
    BoxWithConstraints(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        val maxW = with(density) { maxWidth.toPx() }; val maxH = with(density) { maxHeight.toPx() }
        val scale = minOf(maxW / bitmap.width, maxH / bitmap.height)
        val w = bitmap.width * scale; val h = bitmap.height * scale
        val left = (maxW - w) / 2; val top = (maxH - h) / 2
        var current by remember(quad) { mutableStateOf(quad) }
        var dragging by remember { mutableIntStateOf(-1) }
        Image(image, null, Modifier.size(with(density) { w.toDp() }, with(density) { h.toDp() }), contentScale = ContentScale.FillBounds)
        Canvas(
            Modifier.fillMaxSize().pointerInput(w, h) {
                detectDragGestures(
                    onDragStart = { pos ->
                        val pts = current.points.map { Offset(left + it.x * w, top + it.y * h) }
                        val nearest = pts.indices.minBy { hypot(pts[it].x - pos.x, pts[it].y - pos.y) }
                        dragging = if (hypot(pts[nearest].x - pos.x, pts[nearest].y - pos.y) < 48.dp.toPx()) nearest else -1
                    },
                    onDragEnd = { if (dragging >= 0) onChange(current); dragging = -1 },
                    onDragCancel = { dragging = -1 },
                    onDrag = { change, delta ->
                        if (dragging < 0) return@detectDragGestures
                        change.consume()
                        val p = current.points.toMutableList()
                        val old = p[dragging]
                        p[dragging] = Pt((old.x + delta.x / w).coerceIn(0f, 1f), (old.y + delta.y / h).coerceIn(0f, 1f))
                        current = Quad(p[0], p[1], p[2], p[3])
                    },
                )
            }
        ) {
            val pts = current.points.map { Offset(left + it.x * w, top + it.y * h) }
            val path = Path().apply { moveTo(pts[0].x, pts[0].y); pts.drop(1).forEach { lineTo(it.x, it.y) }; close() }
            drawPath(path, accent.copy(alpha = 0.18f))
            drawPath(path, accent, style = Stroke(width = 3.dp.toPx()))
            pts.forEachIndexed { i, o ->
                drawCircle(Color.White, radius = 14.dp.toPx(), center = o)
                drawCircle(if (i == dragging) accent else Color(0xFF0F6E73), radius = 10.dp.toPx(), center = o)
            }
        }
        if (!current.isConvex()) Text("Corners overlap — drag them apart", color = MaterialTheme.colorScheme.error, modifier = Modifier.align(Alignment.TopCenter).offset(y = 4.dp))
    }
}
