package com.chatsoul.her.ui

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.media.ExifInterface
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.Send
import androidx.compose.material.icons.rounded.AddPhotoAlternate
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Psychology
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.chatsoul.her.bridge.LocalMessage
import com.chatsoul.her.bridge.PythonRuntime
import com.chatsoul.her.data.BackupManager
import com.chatsoul.her.service.HerEngineService
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun LocalChatScreen(
    onBack: () -> Unit,
    onJumpToMind: () -> Unit,
    onShowMessage: (String) -> Unit,
    snackbarHostState: SnackbarHostState = remember { SnackbarHostState() }
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val status by PythonRuntime.status.collectAsState()
    val initialized by PythonRuntime.initialized.collectAsState()
    val starting by PythonRuntime.starting.collectAsState()
    val messages by PythonRuntime.localMessages.collectAsState()
    val herTyping by PythonRuntime.herTyping.collectAsState()

    var input by remember { mutableStateOf("") }
    var pickedImagePaths by remember { mutableStateOf<List<String>>(emptyList()) }
    var previewImagePath by remember { mutableStateOf<String?>(null) }
    val listState = rememberLazyListState()

    val pickImages = rememberLauncherForActivityResult(
        ActivityResultContracts.PickMultipleVisualMedia(maxItems = 4)
    ) { uris ->
        if (uris.isNotEmpty()) {
            scope.launch {
                val paths = uris.mapNotNull { BackupManager.copyImageToCache(context, it) }
                pickedImagePaths = (pickedImagePaths + paths).take(4)
            }
        }
    }

    LaunchedEffect(messages.size, messages.lastOrNull()?.id, messages.lastOrNull()?.ts) {
        if (messages.isNotEmpty()) {
            listState.animateScrollToItem(messages.lastIndex)
        }
    }

    LaunchedEffect(input) {
        if (input.isNotBlank() && status.running) {
            // 与电脑版 NapCat input_status 同口径：每次键入续期 typing_note_seconds（6秒）自然过期，
            // 不在 2.5 秒提前清零，避免思考措辞时被插话。
            PythonRuntime.noteLocalTyping(true)
        }
    }

    Scaffold(
        snackbarHost = { SnackbarHost(snackbarHostState) },
        topBar = {
            TopAppBar(
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "返回")
                    }
                },
                title = {
                    Column {
                        Text(status.cardName.ifBlank { "chat-soul" })
                        Text(
                            text = when {
                                !status.running -> if (starting) "正在启动引擎…" else "引擎未启动"
                                herTyping -> "对方正在输入…"
                                else -> modeDisplayName(status.mode)
                            },
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                },
                actions = {
                    IconButton(onClick = onJumpToMind) {
                        Icon(Icons.Rounded.Psychology, contentDescription = "查看心声")
                    }
                }
            )
        }
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .consumeWindowInsets(innerPadding)
                .imePadding()
        ) {
            if (!status.running) {
                Card(
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.secondaryContainer
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 8.dp)
                ) {
                    Row(
                        modifier = Modifier.padding(12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = "尚未开启引擎，点右侧按钮可直接以「本地试聊」模式启动。",
                            style = MaterialTheme.typography.bodySmall,
                            modifier = Modifier.weight(1f)
                        )
                        Button(
                            enabled = initialized && !starting,
                            onClick = {
                                if (!HerEngineService.start(context, "local")) {
                                    onShowMessage("系统限制后台启动前台服务，请重试或开启电池白名单")
                                }
                            }
                        ) {
                            if (starting || !initialized) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(16.dp),
                                    strokeWidth = 2.dp
                                )
                                Spacer(Modifier.width(6.dp))
                                Text(if (!initialized) "初始化中…" else "启动中…")
                            } else {
                                Text("启动试聊")
                            }
                        }
                    }
                }
                if (status.error.isNotBlank()) {
                    Card(
                        colors = CardDefaults.cardColors(
                            containerColor = MaterialTheme.colorScheme.errorContainer
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 4.dp)
                    ) {
                        Text(
                            text = status.error,
                            color = MaterialTheme.colorScheme.onErrorContainer,
                            style = MaterialTheme.typography.bodySmall,
                            modifier = Modifier.padding(12.dp)
                        )
                    }
                }
            } else if (status.mode != "local") {
                Card(
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.tertiaryContainer
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 8.dp)
                ) {
                    Text(
                        text = "当前运行于「${modeDisplayName(status.mode)}」通道；如需在 App 内试聊，请先回控制台停止并切到「本地试聊」模式。",
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.padding(12.dp)
                    )
                }
            }

            LazyColumn(
                state = listState,
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth(),
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                itemsIndexed(
                    messages,
                    key = { idx, it -> "${idx}_${it.id}_${it.ts}" }
                ) { _, msg ->
                    ChatBubbleRow(
                        msg = msg,
                        onImageClick = { previewImagePath = it }
                    )
                }
            }

            if (pickedImagePaths.isNotEmpty()) {
                FlowRow(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    pickedImagePaths.forEach { path ->
                        Box(modifier = Modifier.size(64.dp)) {
                            LocalPhotoView(
                                path = path,
                                maxDimPx = 240,
                                contentScale = ContentScale.Crop,
                                modifier = Modifier
                                    .fillMaxSize()
                                    .clip(RoundedCornerShape(10.dp))
                                    .clickable { previewImagePath = path }
                            )
                            Box(
                                modifier = Modifier
                                    .align(Alignment.TopEnd)
                                    .padding(2.dp)
                                    .size(20.dp)
                                    .clip(CircleShape)
                                    .background(Color.Black.copy(alpha = 0.6f))
                                    .clickable { pickedImagePaths = pickedImagePaths - path },
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    Icons.Rounded.Close,
                                    contentDescription = "移除图片",
                                    tint = Color.White,
                                    modifier = Modifier.size(14.dp)
                                )
                            }
                        }
                    }
                }
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                IconButton(onClick = {
                    pickImages.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                }) {
                    Icon(Icons.Rounded.AddPhotoAlternate, contentDescription = "发图片")
                }

                OutlinedTextField(
                    value = input,
                    onValueChange = { input = it },
                    placeholder = { Text("跟 chat-soul 说句什么…") },
                    maxLines = 4,
                    modifier = Modifier.weight(1f)
                )

                IconButton(
                    onClick = {
                        if (status.running && status.mode != "local") {
                            onShowMessage("当前引擎运行于外部通道，切回「本地试聊」模式再试聊")
                            return@IconButton
                        }
                        val txt = input.trim()
                        val imgs = pickedImagePaths
                        if (txt.isEmpty() && imgs.isEmpty()) return@IconButton
                        input = ""
                        pickedImagePaths = emptyList()
                        scope.launch {
                            val res = if (imgs.isNotEmpty()) {
                                PythonRuntime.sendLocalImages(txt, imgs)
                            } else {
                                PythonRuntime.sendLocalText(txt)
                            }
                            if (!res.ok) {
                                if (input.isEmpty()) input = txt
                                if (pickedImagePaths.isEmpty()) pickedImagePaths = imgs
                                onShowMessage(res.error.ifBlank { "发送失败" })
                            }
                        }
                    }
                ) {
                    Icon(Icons.AutoMirrored.Rounded.Send, contentDescription = "发送")
                }
            }
        }
    }

    previewImagePath?.let { path ->
        Dialog(
            onDismissRequest = { previewImagePath = null },
            properties = DialogProperties(usePlatformDefaultWidth = false)
        ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color.Black.copy(alpha = 0.9f))
                    .clickable { previewImagePath = null }
                    .padding(16.dp),
                contentAlignment = Alignment.Center
            ) {
                LocalPhotoView(
                    path = path,
                    maxDimPx = 1600,
                    contentScale = ContentScale.Fit,
                    modifier = Modifier.fillMaxSize()
                )
            }
        }
    }
}

private val VISION_PLACEHOLDER_REGEX = Regex("""\[图片(?:：[\s\S]*?)?\]""")

@Composable
private fun ChatBubbleRow(
    msg: LocalMessage,
    onImageClick: (String) -> Unit
) {
    val isUser = msg.role == "user"
    val validImages = remember(msg.images) {
        msg.images.filter { it.isNotBlank() && File(it).isFile }
    }
    val displayText = remember(msg.text, msg.caption, validImages, isUser) {
        if (!isUser) {
            msg.text
        } else if (msg.caption != null) {
            val cap = msg.caption.trim()
            if (validImages.isEmpty() && cap.isEmpty()) "[图片]" else cap
        } else if (msg.text.contains("[图片：") || msg.text.contains("[图片]")) {
            val stripped = VISION_PLACEHOLDER_REGEX.replace(msg.text, "").trim()
            if (validImages.isNotEmpty()) {
                stripped
            } else if (stripped.isEmpty()) {
                "[图片]"
            } else {
                "[图片] $stripped"
            }
        } else {
            msg.text
        }
    }

    Box(
        modifier = Modifier.fillMaxWidth(),
        contentAlignment = if (isUser) Alignment.CenterEnd else Alignment.CenterStart
    ) {
        Surface(
            shape = RoundedCornerShape(14.dp),
            color = if (isUser) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceVariant,
            modifier = Modifier.widthIn(max = 276.dp)
        ) {
            Column(
                modifier = Modifier.padding(
                    horizontal = if (validImages.isNotEmpty() && displayText.isBlank()) 6.dp else 10.dp,
                    vertical = if (validImages.isNotEmpty() && displayText.isBlank()) 6.dp else 8.dp
                ),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                validImages.forEach { imgPath ->
                    LocalPhotoView(
                        path = imgPath,
                        maxDimPx = 960,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 120.dp, max = 220.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .clickable { onImageClick(imgPath) }
                    )
                }
                if (displayText.isNotBlank()) {
                    Text(
                        text = displayText,
                        color = if (isUser) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant,
                        style = MaterialTheme.typography.bodyMedium,
                        modifier = if (validImages.isNotEmpty()) Modifier.padding(horizontal = 2.dp) else Modifier
                    )
                }
            }
        }
    }
}

@Composable
private fun LocalPhotoView(
    path: String,
    maxDimPx: Int,
    contentScale: ContentScale,
    modifier: Modifier = Modifier
) {
    val state by produceState<PhotoLoadState>(initialValue = PhotoLoadState.Loading, path, maxDimPx) {
        value = withContext(Dispatchers.IO) {
            val bmp = loadSampledBitmap(path, maxDimPx)
            if (bmp != null) PhotoLoadState.Ready(bmp) else PhotoLoadState.Failed
        }
    }
    when (val s = state) {
        is PhotoLoadState.Ready -> {
            Image(
                bitmap = s.bitmap,
                contentDescription = "已发送图片",
                contentScale = contentScale,
                modifier = modifier
            )
        }
        PhotoLoadState.Loading, PhotoLoadState.Failed -> {
            Box(
                modifier = modifier.background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f)),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = if (s == PhotoLoadState.Loading) "图片加载中…" else "图片不可用",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

private sealed interface PhotoLoadState {
    data object Loading : PhotoLoadState
    data class Ready(val bitmap: ImageBitmap) : PhotoLoadState
    data object Failed : PhotoLoadState
}

private fun loadSampledBitmap(path: String, maxDimPx: Int): ImageBitmap? {
    return try {
        val f = File(path)
        if (!f.isFile) return null
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(path, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
        var sample = 1
        while (bounds.outWidth / sample > maxDimPx || bounds.outHeight / sample > maxDimPx) {
            sample *= 2
        }
        val opts = BitmapFactory.Options().apply { inSampleSize = sample }
        val decoded = BitmapFactory.decodeFile(path, opts) ?: return null
        val rotated = applyExifOrientation(path, decoded)
        rotated.asImageBitmap()
    } catch (_: Exception) {
        null
    }
}

private fun applyExifOrientation(path: String, bmp: Bitmap): Bitmap {
    return try {
        val orientation = ExifInterface(path).getAttributeInt(
            ExifInterface.TAG_ORIENTATION,
            ExifInterface.ORIENTATION_NORMAL
        )
        val matrix = Matrix()
        when (orientation) {
            ExifInterface.ORIENTATION_ROTATE_90 -> matrix.postRotate(90f)
            ExifInterface.ORIENTATION_ROTATE_180 -> matrix.postRotate(180f)
            ExifInterface.ORIENTATION_ROTATE_270 -> matrix.postRotate(270f)
            ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> matrix.postScale(-1f, 1f)
            ExifInterface.ORIENTATION_FLIP_VERTICAL -> matrix.postScale(1f, -1f)
            ExifInterface.ORIENTATION_TRANSPOSE -> {
                matrix.postRotate(90f)
                matrix.postScale(-1f, 1f)
            }
            ExifInterface.ORIENTATION_TRANSVERSE -> {
                matrix.postRotate(270f)
                matrix.postScale(-1f, 1f)
            }
            else -> return bmp
        }
        val transformed = Bitmap.createBitmap(bmp, 0, 0, bmp.width, bmp.height, matrix, true)
        if (transformed !== bmp) bmp.recycle()
        transformed
    } catch (_: Exception) {
        bmp
    }
}
