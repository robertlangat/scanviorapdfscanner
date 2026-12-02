package com.mobitechtechnologies.scanviora.ui.common

import android.graphics.Bitmap
import android.util.LruCache
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.unit.dp
import com.mobitechtechnologies.scanviora.AppContainer
import com.mobitechtechnologies.scanviora.ScanvioraApp
import com.mobitechtechnologies.scanviora.imaging.ImageOps
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

@Composable
fun appContainer(): AppContainer = (LocalContext.current.applicationContext as ScanvioraApp).container

private object BitmapCache {
    val cache = object : LruCache<String, Bitmap>(24 * 1024 * 1024) {
        override fun sizeOf(key: String, value: Bitmap) = value.byteCount
    }
}

/** Loads a page image off the main thread; [version] forces reload after reprocessing. */
@Composable
fun FileImage(
    file: File?, modifier: Modifier = Modifier, maxSide: Int = ImageOps.THUMB_MAX,
    version: Long = 0, contentScale: ContentScale = ContentScale.Fit, contentDescription: String? = null,
) {
    val bmp by produceState<Bitmap?>(null, file?.path, version, maxSide) {
        value = if (file == null) null else withContext(Dispatchers.IO) {
            val key = "${file.path}@${file.lastModified()}#$maxSide"
            BitmapCache.cache.get(key) ?: ImageOps.decodeFile(file, maxSide)?.also { BitmapCache.cache.put(key, it) }
        }
    }
    Box(modifier, contentAlignment = Alignment.Center) {
        val b = bmp
        when {
            file == null -> Icon(Icons.Filled.Lock, "Locked", tint = MaterialTheme.colorScheme.outline)
            b == null -> Box(Modifier.size(1.dp))
            else -> Image(b.asImageBitmap(), contentDescription, contentScale = contentScale)
        }
    }
}

@Composable
fun BusyOverlay(message: String) {
    Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background.copy(alpha = 0.7f)), contentAlignment = Alignment.Center) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            CircularProgressIndicator()
            Spacer(Modifier.height(12.dp))
            Text(message, style = MaterialTheme.typography.bodyMedium)
        }
    }
}

@Composable
fun TextPromptDialog(
    title: String, initial: String = "", label: String, confirm: String = "OK", password: Boolean = false,
    supporting: String? = null, onDismiss: () -> Unit, onConfirm: (String) -> Unit,
) {
    var text by remember { mutableStateOf(initial) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column {
                if (supporting != null) { Text(supporting, style = MaterialTheme.typography.bodyMedium); Spacer(Modifier.height(8.dp)) }
                OutlinedTextField(
                    value = text, onValueChange = { text = it }, label = { Text(label) }, singleLine = !label.contains("Note"),
                    visualTransformation = if (password) PasswordVisualTransformation() else androidx.compose.ui.text.input.VisualTransformation.None,
                    keyboardOptions = if (password) KeyboardOptions(keyboardType = KeyboardType.Password) else KeyboardOptions.Default,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        },
        confirmButton = { TextButton(onClick = { onConfirm(text) }, enabled = text.isNotBlank()) { Text(confirm) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

@Composable
fun SectionLabel(text: String, modifier: Modifier = Modifier) {
    Text(text.uppercase(), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary, modifier = modifier.padding(vertical = 8.dp))
}
