package com.vault.app

import android.content.ContentResolver
import android.content.Context
import android.graphics.Bitmap
import android.graphics.ImageDecoder
import android.graphics.pdf.PdfRenderer
import android.media.MediaDataSource
import android.media.MediaPlayer
import android.net.Uri
import android.os.*
import android.os.storage.StorageManager
import android.provider.OpenableColumns
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Image
import androidx.compose.foundation.gestures.rememberTransformableState
import androidx.compose.foundation.gestures.transformable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.util.UUID

// Reads a picked file, enforces the size limit and stores it encrypted
fun Vault.attach(resolver: ContentResolver, uri: Uri): Att {
    val type = resolver.getType(uri) ?: ""
    val limit = when {
        type.startsWith("image/") -> 5
        type == "application/pdf" -> 10
        type.startsWith("audio/") -> 4
        else -> error("Only images, PDF and audio are allowed")
    }
    val bytes = resolver.openInputStream(uri)!!.use { input ->
        val out = ByteArrayOutputStream()
        val buffer = ByteArray(65536)
        while (true) {
            val n = input.read(buffer)
            if (n < 0) break
            out.write(buffer, 0, n)
            require(out.size() <= limit * 1024 * 1024) { "File is larger than $limit MB" }
        }
        out.toByteArray()
    }
    val name = resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
        ?.use { if (it.moveToFirst()) it.getString(0) else null } ?: "File"
    return Att(UUID.randomUUID().toString(), name, type).also { writeFile(it.id, bytes) }
}

// In-app viewers work from memory: no decrypted copy is written to storage
@Composable
fun Viewer(name: String, type: String, bytes: ByteArray, active: () -> Unit, close: () -> Unit) {
    BackHandler(onBack = close)
    Column(Modifier.fillMaxSize().padding(16.dp), Arrangement.spacedBy(8.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            TextButton(close) { Text("Close") }
            Text(name, maxLines = 1)
        }
        when {
            type.startsWith("image/") -> Picture(bytes)
            type == "application/pdf" -> Pdf(bytes)
            else -> Audio(bytes, active)
        }
    }
}

@Composable
private fun Picture(bytes: ByteArray) {
    val image = remember {
        runCatching {
            ImageDecoder.decodeBitmap(ImageDecoder.createSource(ByteBuffer.wrap(bytes))) { decoder, info, _ ->
                decoder.setTargetSampleSize(maxOf(1, maxOf(info.size.width, info.size.height) / 2048))
            }.asImageBitmap()
        }.getOrNull()
    }
    var zoom by remember { mutableStateOf(1f) }
    var pan by remember { mutableStateOf(Offset.Zero) }
    val state = rememberTransformableState { z, p, _ ->
        zoom = (zoom * z).coerceIn(1f, 6f)
        pan = if (zoom == 1f) Offset.Zero else pan + p
    }
    if (image == null) Text("Cannot show this image")
    else Image(image, null, Modifier.fillMaxSize().clipToBounds().transformable(state)
        .graphicsLayer(scaleX = zoom, scaleY = zoom, translationX = pan.x, translationY = pan.y))
}

private fun openPdf(context: Context, bytes: ByteArray): PdfRenderer {
    val thread = HandlerThread("pdf").apply { start() }
    val source = object : ProxyFileDescriptorCallback() {
        override fun onGetSize() = bytes.size.toLong()
        override fun onRead(offset: Long, size: Int, data: ByteArray): Int {
            val n = minOf(size.toLong(), bytes.size - offset).toInt()
            if (n <= 0) return 0
            bytes.copyInto(data, 0, offset.toInt(), offset.toInt() + n)
            return n
        }
        override fun onRelease() { thread.quitSafely() }
    }
    val fd = context.getSystemService(StorageManager::class.java)
        .openProxyFileDescriptor(ParcelFileDescriptor.MODE_READ_ONLY, source, Handler(thread.looper))
    return PdfRenderer(fd)
}

@Composable
private fun Pdf(bytes: ByteArray) {
    val context = LocalContext.current
    val pdf = remember { runCatching { openPdf(context, bytes) }.getOrNull() }
    if (pdf == null) { Text("Cannot open this PDF (it may be password protected)"); return }
    DisposableEffect(Unit) { onDispose { pdf.close() } }
    LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        items(pdf.pageCount) { n ->
            val image = remember {
                pdf.openPage(n).use { page ->
                    val bitmap = Bitmap.createBitmap(1080, maxOf(1, 1080 * page.height / page.width), Bitmap.Config.ARGB_8888)
                    bitmap.eraseColor(android.graphics.Color.WHITE)
                    page.render(bitmap, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                    bitmap.asImageBitmap()
                }
            }
            Image(image, null, Modifier.fillMaxWidth(), contentScale = ContentScale.FillWidth)
        }
    }
}

@Composable
private fun Audio(bytes: ByteArray, active: () -> Unit) {
    val player = remember { MediaPlayer() }
    var ready by remember { mutableStateOf(false) }
    var playing by remember { mutableStateOf(false) }
    var at by remember { mutableStateOf(0f) }
    DisposableEffect(Unit) {
        runCatching {
            player.setDataSource(object : MediaDataSource() {
                override fun readAt(position: Long, buffer: ByteArray, offset: Int, size: Int): Int {
                    if (position >= bytes.size) return -1
                    val n = minOf(size.toLong(), bytes.size - position).toInt()
                    bytes.copyInto(buffer, offset, position.toInt(), position.toInt() + n)
                    return n
                }
                override fun getSize() = bytes.size.toLong()
                override fun close() {}
            })
            player.setOnPreparedListener { ready = true }
            player.prepareAsync()
        }
        onDispose { player.release() }
    }
    LaunchedEffect(ready) {
        while (ready) {
            playing = player.isPlaying
            at = player.currentPosition.toFloat()
            if (playing) active()
            delay(250)
        }
    }
    Button({ if (player.isPlaying) player.pause() else player.start() }, enabled = ready) { Text(if (playing) "Pause" else "Play") }
    if (ready) Slider(at, { at = it; player.seekTo(it.toInt()) }, valueRange = 0f..maxOf(1f, player.duration.toFloat()))
}
