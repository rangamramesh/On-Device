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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CameraAlt
import androidx.compose.material.icons.outlined.PhotoLibrary
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.ramesh.ondeviceai.ui.theme.*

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
                .background(Obsidian.copy(alpha = 0.7f))
                .clickable { onDismiss() },
            contentAlignment = Alignment.BottomCenter,
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp))
                    .background(SurfaceCard)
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
                        .background(BorderGlow)
                        .align(Alignment.CenterHorizontally)
                )
                Spacer(modifier = Modifier.height(8.dp))
                Text(
                    "Add Image",
                    style = MaterialTheme.typography.titleLarge,
                    color = TextPrimary,
                )
                Spacer(modifier = Modifier.height(4.dp))

                ImageOptionRow(
                    icon    = Icons.Outlined.PhotoLibrary,
                    label   = "Choose from gallery",
                    subtext = "Pick any photo from your device",
                    onClick = { galleryLauncher.launch("image/*") }
                )
                ImageOptionRow(
                    icon    = Icons.Outlined.CameraAlt,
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
            .clip(RoundedCornerShape(14.dp))
            .background(SurfaceRaised)
            .clickable { onClick() }
            .padding(16.dp),
        verticalAlignment     = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Box(
            modifier = Modifier
                .size(44.dp)
                .clip(RoundedCornerShape(12.dp))
                .background(ArcaneViolet.copy(alpha = 0.15f)),
            contentAlignment = Alignment.Center,
        ) {
            Icon(icon, contentDescription = null, tint = ArcaneLight, modifier = Modifier.size(22.dp))
        }
        Column {
            Text(label,   style = MaterialTheme.typography.titleMedium, color = TextPrimary)
            Text(subtext, style = MaterialTheme.typography.bodySmall,   color = TextSecondary)
        }
    }
}

// Helpers
private fun Uri.toBitmap(context: Context): Bitmap? = runCatching {
    @Suppress("DEPRECATION")
    MediaStore.Images.Media.getBitmap(context.contentResolver, this)
}.getOrNull()

private fun createTempImageUri(context: Context): Uri {
    val file = java.io.File.createTempFile("camera_", ".jpg", context.cacheDir)
    return androidx.core.content.FileProvider.getUriForFile(
        context, "${context.packageName}.fileprovider", file
    )
}
