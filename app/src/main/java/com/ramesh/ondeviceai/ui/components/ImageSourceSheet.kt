package com.ramesh.ondeviceai.ui.components

import android.Manifest
import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import android.provider.MediaStore
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.*
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.ramesh.ondeviceai.ui.theme.AppIcons

@Composable
fun ImageSourceSheet(
    visible: Boolean,
    onImageSelected: (Bitmap) -> Unit,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current

    // Gallery picker
    val galleryLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.GetContent()
    ) { uri: Uri? ->
        uri?.toBitmap(context)?.let { onImageSelected(it) }
        onDismiss()
    }

    // Camera capture
    var cameraImageUri by remember { mutableStateOf<Uri?>(null) }
    val cameraLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.TakePicture()
    ) { success ->
        if (success) cameraImageUri?.toBitmap(context)?.let { onImageSelected(it) }
        onDismiss()
    }

    val cameraPermission = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            val uri = createTempImageUri(context)
            cameraImageUri = uri
            cameraLauncher.launch(uri)
        }
    }

    AnimatedVisibility(
        visible = visible,
        enter   = slideInVertically { it } + fadeIn(),
        exit    = slideOutVertically { it } + fadeOut(),
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(MaterialTheme.colorScheme.scrim.copy(alpha = 0.32f))
                .clickable { onDismiss() },
            contentAlignment = Alignment.BottomCenter,
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp))
                    .background(MaterialTheme.colorScheme.surfaceContainerLow)
                    .navigationBarsPadding()
                    .padding(24.dp)
                    .clickable(enabled = false) {},
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                // Handle bar
                Box(
                    modifier = Modifier
                        .width(40.dp)
                        .height(4.dp)
                        .clip(RoundedCornerShape(2.dp))
                        .background(MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.4f))
                        .align(Alignment.CenterHorizontally)
                )
                Spacer(modifier = Modifier.height(8.dp))
                Text(
                    "Add an image",
                    style = MaterialTheme.typography.titleLarge,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                Spacer(modifier = Modifier.height(4.dp))

                ImageOptionRow(
                    icon    = AppIcons.PhotoLibrary,
                    label   = "Choose from gallery",
                    subtext = "Pick any photo from your device",
                    onClick = { galleryLauncher.launch("image/*") }
                )
                ImageOptionRow(
                    icon    = AppIcons.CameraAlt,
                    label   = "Take a photo",
                    subtext = "Use your camera right now",
                    onClick = { cameraPermission.launch(Manifest.permission.CAMERA) }
                )
                Spacer(modifier = Modifier.height(8.dp))
            }
        }
    }
}

@Composable
private fun ImageOptionRow(
    icon: ImageVector,
    label: String,
    subtext: String,
    onClick: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(MaterialTheme.colorScheme.surfaceContainerHigh)
            .clickable { onClick() }
            .padding(16.dp),
        verticalAlignment     = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Box(
            modifier = Modifier
                .size(44.dp)
                .clip(RoundedCornerShape(12.dp))
                .background(MaterialTheme.colorScheme.secondaryContainer),
            contentAlignment = Alignment.Center,
        ) {
            Icon(icon, contentDescription = null, tint = MaterialTheme.colorScheme.onSecondaryContainer, modifier = Modifier.size(22.dp))
        }
        Column {
            Text(label,   style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurface)
            Text(subtext, style = MaterialTheme.typography.bodySmall,   color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

// Helpers

/** Longest side of a picked photo; plenty for the model, and a 50 MP photo no longer fills memory. */
internal const val MAX_IMAGE_SIDE = 1536

/** Power-of-two step so the decoded photo is at most about [maxSide] pixels on its longest side. */
internal fun sampleSizeFor(width: Int, height: Int, maxSide: Int = MAX_IMAGE_SIDE): Int {
    var sample = 1
    while (maxOf(width, height) / (sample * 2) >= maxSide) sample *= 2
    return sample
}

/** Decodes the photo already scaled down (and turned upright on Android 9+). */
private fun Uri.toBitmap(context: Context): Bitmap? = runCatching {
    if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.P) {
        android.graphics.ImageDecoder.decodeBitmap(android.graphics.ImageDecoder.createSource(context.contentResolver, this)) { decoder, info, _ ->
            val s = sampleSizeFor(info.size.width, info.size.height)
            decoder.setTargetSize(info.size.width / s, info.size.height / s)
            decoder.allocator = android.graphics.ImageDecoder.ALLOCATOR_SOFTWARE // the model and JPEG encoder need readable pixels
        }
    } else {
        val bounds = android.graphics.BitmapFactory.Options().apply { inJustDecodeBounds = true }
        context.contentResolver.openInputStream(this)?.use { android.graphics.BitmapFactory.decodeStream(it, null, bounds) }
        val opts = android.graphics.BitmapFactory.Options().apply { inSampleSize = sampleSizeFor(bounds.outWidth, bounds.outHeight) }
        context.contentResolver.openInputStream(this)?.use { android.graphics.BitmapFactory.decodeStream(it, null, opts) }
    }
}.getOrNull()

private fun createTempImageUri(context: Context): Uri {
    val file = java.io.File.createTempFile("camera_", ".jpg", context.cacheDir)
    return androidx.core.content.FileProvider.getUriForFile(
        context, "${context.packageName}.fileprovider", file
    )
}
