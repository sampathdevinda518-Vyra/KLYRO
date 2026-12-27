package com.example.ui.components

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.view.WindowManager
import android.widget.Toast
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.BrokenImage
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import kotlinx.coroutines.launch
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider
import com.example.media.FreeCloudImageService
import com.example.media.MediaCompression
import com.example.media.MediaDownloadHelper
import com.example.media.PhotoLoadState
import com.example.ui.theme.CrimsonPrimary
import com.example.ui.theme.CrimsonSoft
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary
import com.google.firebase.Firebase
import com.google.firebase.auth.auth

@Composable
fun ImageLightboxDialog(
    imageSource: String,
    isEncrypted: Boolean = false,
    chatId: String? = null,
    encKeys: Map<String, Map<String, String>> = emptyMap(),
    isProfilePhoto: Boolean = false,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var downloading by remember { mutableStateOf(false) }
    var retryTick by remember { mutableIntStateOf(0) }
    val loadState by produceState<PhotoLoadState>(
        initialValue = if (!isEncrypted && !imageSource.startsWith("https://")) {
            MediaCompression.decodeImageBitmap(imageSource.hashCode().toString(), imageSource)
                ?.let { PhotoLoadState.Loaded(it) }
                ?: PhotoLoadState.Loading
        } else {
            PhotoLoadState.Loading
        },
        key1 = imageSource,
        key2 = isEncrypted,
        key3 = retryTick
    ) {
        if (retryTick > 0) value = PhotoLoadState.Loading
        value = if (isEncrypted && !chatId.isNullOrBlank()) {
            val myUid = Firebase.auth.currentUser?.uid.orEmpty()
            FreeCloudImageService.loadEncryptedImageState(
                context = context,
                cacheKey = "enc_${chatId}_${imageSource.hashCode()}",
                source = imageSource,
                chatId = chatId,
                myUid = myUid,
                encKeys = encKeys
            )
        } else {
            FreeCloudImageService.loadImageState(
                context = context,
                cacheKey = imageSource.hashCode().toString(),
                source = imageSource,
                forceRefresh = retryTick > 0
            )
        }
    }
    var scale by remember { mutableFloatStateOf(1f) }
    var offset by remember { mutableStateOf(Offset.Zero) }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false, dismissOnClickOutside = true)
    ) {
        val view = LocalView.current
        DisposableEffect(isProfilePhoto, view, context) {
            val activityWindow = context.findHostActivity()?.window
            val dialogWindow = (view.parent as? DialogWindowProvider)?.window
            val hadActivitySecure =
                ((activityWindow?.attributes?.flags ?: 0) and WindowManager.LayoutParams.FLAG_SECURE) != 0
            val hadDialogSecure =
                ((dialogWindow?.attributes?.flags ?: 0) and WindowManager.LayoutParams.FLAG_SECURE) != 0

            if (isProfilePhoto) {
                activityWindow?.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
                dialogWindow?.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
            }
            onDispose {
                if (isProfilePhoto) {
                    if (!hadActivitySecure) activityWindow?.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
                    if (!hadDialogSecure) dialogWindow?.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
                }
            }
        }
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black.copy(alpha = 0.96f))
                .pointerInput(Unit) {
                    detectTransformGestures { _, pan, zoom, _ ->
                        val nextScale = (scale * zoom).coerceIn(1f, 4f)
                        scale = nextScale
                        offset = if (nextScale > 1f) offset + pan else Offset.Zero
                    }
                }
                .pointerInput(Unit) {
                    detectTapGestures(
                        onDoubleTap = {
                            if (scale > 1.2f) {
                                scale = 1f
                                offset = Offset.Zero
                            } else {
                                scale = 2.4f
                            }
                        }
                    )
                }
        ) {
            when (val state = loadState) {
                PhotoLoadState.Loading -> CircularProgressIndicator(color = CrimsonPrimary)

                is PhotoLoadState.Loaded -> Image(
                    bitmap = state.bitmap,
                    contentDescription = "Full screen photo preview",
                    contentScale = ContentScale.Fit,
                    filterQuality = FilterQuality.High,
                    modifier = Modifier
                        .fillMaxSize()
                        .graphicsLayer {
                            scaleX = scale
                            scaleY = scale
                            translationX = offset.x
                            translationY = offset.y
                        }
                )

                is PhotoLoadState.Failed -> Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center,
                    modifier = Modifier.padding(24.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.BrokenImage,
                        contentDescription = null,
                        tint = CrimsonSoft,
                        modifier = Modifier.size(48.dp)
                    )
                    Spacer(Modifier.height(10.dp))
                    Text(
                        text = state.reason,
                        style = MaterialTheme.typography.bodyMedium,
                        color = TextSecondary
                    )
                    Spacer(Modifier.height(14.dp))
                    Button(
                        onClick = { retryTick++ },
                        shape = RoundedCornerShape(12.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = CrimsonPrimary),
                        modifier = Modifier.height(48.dp).testTag("lightbox_retry_btn")
                    ) {
                        Icon(Icons.Rounded.Refresh, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.size(6.dp))
                        Text("Retry")
                    }
                }
            }

            Row(
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .statusBarsPadding()
                    .padding(16.dp)
            ) {
                if (!isProfilePhoto) {
                    IconButton(
                        enabled = !downloading,
                        onClick = {
                            downloading = true
                            scope.launch {
                                val myUid = Firebase.auth.currentUser?.uid.orEmpty()
                                val res = MediaDownloadHelper.saveMediaToDownloads(
                                    context = context,
                                    source = imageSource,
                                    fileName = "klyro_photo_${System.currentTimeMillis()}.jpg",
                                    mimeType = "image/jpeg",
                                    isEncrypted = isEncrypted,
                                    chatId = chatId,
                                    myUid = myUid,
                                    encKeys = encKeys
                                )
                                downloading = false
                                Toast.makeText(
                                    context,
                                    res.getOrElse { it.message ?: "Download failed" },
                                    Toast.LENGTH_SHORT
                                ).show()
                            }
                        },
                        modifier = Modifier
                            .clip(CircleShape)
                            .background(Color.Black.copy(alpha = 0.6f))
                            .testTag("lightbox_download_btn")
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Download,
                            contentDescription = "Download photo",
                            tint = TextPrimary,
                            modifier = Modifier.size(22.dp)
                        )
                    }
                }
                IconButton(
                    onClick = onDismiss,
                    modifier = Modifier
                        .clip(CircleShape)
                        .background(Color.Black.copy(alpha = 0.6f))
                        .testTag("lightbox_close_btn")
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Close,
                        contentDescription = "Close photo viewer",
                        tint = TextPrimary,
                        modifier = Modifier.size(24.dp)
                    )
                }
            }
        }
    }
}

private tailrec fun Context.findHostActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findHostActivity()
    else -> null
}
