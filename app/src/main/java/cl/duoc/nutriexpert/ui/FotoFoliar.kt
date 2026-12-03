package cl.duoc.nutriexpert.ui

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.media.ExifInterface
import android.net.Uri
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.IOException

sealed interface EstadoFoto {
    data object Cargando : EstadoFoto
    data class Lista(val imagen: ImageBitmap) : EstadoFoto
    data object NoDisponible : EstadoFoto // el archivo ya no está o no se puede leer
}

// Lee la foto en segundo plano para no trabar la pantalla. ladoMaximo: píxeles que se necesitan.
@Composable
fun recordarFoto(uri: String, ladoMaximo: Int): EstadoFoto {
    val contexto = LocalContext.current
    val estado by produceState<EstadoFoto>(EstadoFoto.Cargando, uri, ladoMaximo) {
        value = EstadoFoto.Cargando
        value = withContext(Dispatchers.IO) { leerFoto(contexto, uri, ladoMaximo) }
            ?.let { EstadoFoto.Lista(it.asImageBitmap()) }
            ?: EstadoFoto.NoDisponible
    }
    return estado
}

// Miniatura del Historial: al tocarla se abre la foto en grande.
@Composable
fun MiniaturaFoto(uri: String, onAbrir: () -> Unit, modifier: Modifier = Modifier) {
    when (val foto = recordarFoto(uri, ladoMaximo = 300)) {
        EstadoFoto.Cargando -> Box(modifier.size(96.dp), contentAlignment = Alignment.Center) {
            CircularProgressIndicator(Modifier.size(20.dp), color = ColoresMarca.Verde, strokeWidth = 2.dp)
        }
        is EstadoFoto.Lista -> Image(
            bitmap = foto.imagen,
            contentDescription = "Foto foliar, tocar para ampliar",
            contentScale = ContentScale.Crop,
            modifier = modifier
                .size(96.dp)
                .clip(RoundedCornerShape(12.dp))
                .clickable(onClick = onAbrir)
        )
        EstadoFoto.NoDisponible ->
            Text("Foto no disponible", color = ColoresMarca.Subtitulo, fontSize = 13.sp, modifier = modifier)
    }
}

// Foto a pantalla completa. Se cierra con "Cerrar", tocando la foto o con el botón atrás.
@Composable
fun VisorFoto(uri: String, titulo: String, onCerrar: () -> Unit) {
    Dialog(onDismissRequest = onCerrar, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black)
                .clickable(onClick = onCerrar)
                .systemBarsPadding(),
            contentAlignment = Alignment.Center
        ) {
            when (val foto = recordarFoto(uri, ladoMaximo = 2000)) {
                EstadoFoto.Cargando -> CircularProgressIndicator(color = Color.White)
                is EstadoFoto.Lista -> Image(
                    bitmap = foto.imagen,
                    contentDescription = "Foto foliar de $titulo",
                    contentScale = ContentScale.Fit,
                    modifier = Modifier.fillMaxSize()
                )
                EstadoFoto.NoDisponible -> Text("Foto no disponible", color = Color.White)
            }
            Text(
                titulo,
                color = Color.White,
                fontWeight = FontWeight.Bold,
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .background(Color.Black.copy(alpha = 0.5f), RoundedCornerShape(8.dp))
                    .padding(horizontal = 12.dp, vertical = 6.dp)
            )
            TextButton(
                onClick = onCerrar,
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(8.dp)
                    .background(Color.Black.copy(alpha = 0.5f), RoundedCornerShape(8.dp))
            ) {
                Text("Cerrar", color = Color.White, fontWeight = FontWeight.Bold)
            }
        }
    }
}

// null si el archivo no existe o está dañado: una foto perdida no debe cerrar la app.
private fun leerFoto(contexto: Context, direccion: String, ladoMaximo: Int): Bitmap? = try {
    val uri = Uri.parse(direccion)
    val resolver = contexto.contentResolver

    // Primero solo el tamaño, para no cargar en memoria la imagen completa de la cámara.
    val medidas = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    resolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, medidas) }
    var reduccion = 1
    while (maxOf(medidas.outWidth, medidas.outHeight) / (reduccion * 2) >= ladoMaximo) reduccion *= 2

    val opciones = BitmapFactory.Options().apply { inSampleSize = reduccion }
    val bitmap = resolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, opciones) }
    // La cámara guarda la foto acostada y anota aparte (EXIF) cuánto hay que girarla.
    val giro = resolver.openInputStream(uri)?.use { gradosDeGiro(ExifInterface(it)) } ?: 0f
    bitmap?.let { girar(it, giro) }
} catch (e: IOException) {
    null
} catch (e: SecurityException) {
    null
} catch (e: IllegalArgumentException) {
    null
}

private fun gradosDeGiro(exif: ExifInterface): Float =
    when (exif.getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)) {
        ExifInterface.ORIENTATION_ROTATE_90 -> 90f
        ExifInterface.ORIENTATION_ROTATE_180 -> 180f
        ExifInterface.ORIENTATION_ROTATE_270 -> 270f
        else -> 0f
    }

private fun girar(bitmap: Bitmap, grados: Float): Bitmap {
    if (grados == 0f) return bitmap
    val matriz = Matrix().apply { postRotate(grados) }
    return Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, matriz, true)
}
