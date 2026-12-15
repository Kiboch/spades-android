package com.kiboch.spades

import android.app.Activity
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.util.Rational
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.togetherWith
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.ContentPaste
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.LibraryMusic
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Warning
import androidx.compose.material.icons.rounded.PictureInPictureAlt
import androidx.compose.material3.*
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.core.graphics.drawable.toBitmap
import androidx.compose.animation.core.keyframes
import androidx.work.WorkManager
import coil.ImageLoader
import coil.compose.AsyncImage
import coil.request.ImageRequest
import coil.request.SuccessResult
import androidx.media3.common.MediaItem as PlayerMediaItem
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.PlayerView
import androidx.media3.ui.PlayerControlView
import com.kiboch.spades.data.DownloadEntity
import com.kiboch.spades.data.DownloadsRepository
import com.kiboch.spades.data.Extractor
import com.kiboch.spades.data.MediaChoice
import com.kiboch.spades.data.MediaPreview
import kotlinx.coroutines.launch
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import androidx.core.view.WindowCompat
import androidx.core.content.ContextCompat

private val Night = Color(0xFF090D13)
private val Panel: Color @Composable get() = if (LocalDarkTheme.current) Color(0xFF151C26) else Color(0xFFFFFFFF)
private val AccentPalette = listOf(
    "Amethyst" to Color(0xFF8055FF),
    "Arctic" to Color(0xFF31B7D5),
    "Jade" to Color(0xFF36B88A),
    "Rose" to Color(0xFFE36B9A),
    "Amber" to Color(0xFFE5A83B),
)
private val LocalAccent = staticCompositionLocalOf { Color(0xFF8055FF) }
private val LocalDarkTheme = staticCompositionLocalOf { true }
private val LocalAnimationsEnabled = staticCompositionLocalOf { true }
private val LocalLiquidGlassEnabled = staticCompositionLocalOf { true }
private val Violet: Color @Composable get() = LocalAccent.current
private val Lilac: Color @Composable get() = LocalAccent.current.copy(alpha = .78f)
private val Muted: Color @Composable get() = if (LocalDarkTheme.current) Color(0xFFAAB5C4) else Color(0xFF65717D)

private data class PendingDownload(val url: String, val preview: MediaPreview, val choice: MediaChoice, val hyper: Boolean, val saveTreeUri: String?)

@androidx.annotation.OptIn(markerClass = [androidx.media3.common.util.UnstableApi::class])
@Composable
fun SpadesApp(sharedLink: String = "") {
    val context = LocalContext.current
    val view = LocalView.current
    val preferences = remember { context.getSharedPreferences("spades_appearance", Context.MODE_PRIVATE) }
    var accentIndex by remember { mutableIntStateOf(preferences.getInt("accent", 2).coerceIn(0, AccentPalette.lastIndex)) }
    var useCustomAccent by remember { mutableStateOf(preferences.getBoolean("useCustomAccent", false)) }
    var customAccentArgb by remember { mutableIntStateOf(preferences.getInt("customAccent", 0xFF36B88A.toInt())) }
    var themeMode by remember { mutableStateOf(preferences.getString("themeMode", "system") ?: "system") }
    var animationsEnabled by remember { mutableStateOf(preferences.getBoolean("animations", true)) }
    var liquidGlassEnabled by remember { mutableStateOf(preferences.getBoolean("liquidGlass", true)) }
    val darkTheme = when (themeMode) { "dark" -> true; "light" -> false; else -> isSystemInDarkTheme() }
    val accent = if (useCustomAccent) Color(customAccentArgb) else AccentPalette[accentIndex].second
    val backgroundColor = if (darkTheme) Night else Color(0xFFF3F5F8)
    val surfaceColor = if (darkTheme) Panel else Color.White
    val contentColor = if (darkTheme) Color(0xFFF3F6FA) else Color(0xFF17202A)
    androidx.compose.runtime.SideEffect {
        val window = (view.context as? Activity)?.window
        if (window != null) {
            val controller = WindowCompat.getInsetsController(window, view)
            controller.isAppearanceLightStatusBars = !darkTheme
            controller.isAppearanceLightNavigationBars = !darkTheme
        }
    }
    val textMuted = if (darkTheme) Color(0xFFAAB5C4) else Color(0xFF65717D)
    val scope = rememberCoroutineScope()
    val repo = remember { DownloadsRepository(context) }
    var tab by remember { mutableStateOf("Home") }
    var link by remember(sharedLink) { mutableStateOf(sharedLink.substringBefore('\n').trim()) }
    var preview by remember { mutableStateOf<MediaPreview?>(null) }
    var selected by remember { mutableStateOf<MediaChoice?>(null) }
    var hyperDownload by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf<String?>(null) }
    var playing by remember { mutableStateOf<DownloadEntity?>(null) }
    var previewAmbient by remember { mutableStateOf<Color?>(null) }
    var saveTreeUri by remember { mutableStateOf(preferences.getString("saveTreeUri", null)) }
    val saveLocationName = remember(saveTreeUri) {
        saveTreeUri?.let { tree -> runCatching { android.provider.DocumentsContract.getTreeDocumentId(Uri.parse(tree)).substringAfterLast(':').ifBlank { "Selected folder" } }.getOrDefault("Selected folder") }
            ?: "Downloads/SPADES"
    }
    val folderPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri != null) runCatching {
            context.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
            saveTreeUri = uri.toString()
            preferences.edit().putString("saveTreeUri", saveTreeUri).apply()
        }.onFailure { Toast.makeText(context, "Could not access that folder. Choose another location.", Toast.LENGTH_LONG).show() }
    }
    val previewAmbientTint by androidx.compose.animation.animateColorAsState(
        targetValue = previewAmbient?.copy(alpha = .30f) ?: Color.Transparent,
        animationSpec = tween(if (animationsEnabled && liquidGlassEnabled) 480 else 0, easing = FastOutSlowInEasing),
        label = "thumbnail-ambient",
    )
    val ambientFlowPhase = if (darkTheme && liquidGlassEnabled && animationsEnabled) {
        val flow = rememberInfiniteTransition(label = "liquid-ambient-flow")
        val phase by flow.animateFloat(0f, 1f, infiniteRepeatable(tween(10400, easing = LinearEasing)), label = "ambient-flow-phase")
        phase
    } else 0f
    var pendingDownload by remember { mutableStateOf<PendingDownload?>(null) }
    val extractor = remember { Extractor(context) }
    LaunchedEffect(extractor) { withContext(Dispatchers.IO) { runCatching { extractor.warmUp() } } }
    val enqueueDownload: (PendingDownload) -> Unit = { pending ->
        scope.launch {
            try {
                repo.enqueue(pending.url, pending.preview, pending.choice, pending.hyper, pending.saveTreeUri)
                Toast.makeText(context, "Added to downloads", Toast.LENGTH_SHORT).show()
                preview = null; selected = null; link = ""; tab = "Downloads"
            } catch (e: Exception) { message = friendlyMessage(e) }
        }
    }
    val notificationPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        val pending = pendingDownload
        pendingDownload = null
        if (!granted) Toast.makeText(context, "Download will continue. Enable notifications for download progress, network status, and the completion chime.", Toast.LENGTH_LONG).show()
        if (pending != null) enqueueDownload(pending)
    }
    LaunchedEffect(preview?.thumbnail) { if (preview?.thumbnail == null) previewAmbient = null }
    val deleteDownload: (String) -> Unit = { id ->
        scope.launch {
            try { repo.remove(id) }
            catch (_: Exception) { Toast.makeText(context, "Could not delete this media file.", Toast.LENGTH_SHORT).show() }
        }
    }

    LaunchedEffect(accentIndex, useCustomAccent, customAccentArgb, themeMode, animationsEnabled, liquidGlassEnabled) {
        preferences.edit().putInt("accent", accentIndex).putBoolean("useCustomAccent", useCustomAccent).putInt("customAccent", customAccentArgb).putString("themeMode", themeMode).putBoolean("animations", animationsEnabled).putBoolean("liquidGlass", liquidGlassEnabled).apply()
    }
    val scheme = if (darkTheme) darkColorScheme(primary = accent, secondary = accent, background = backgroundColor, surface = surfaceColor, onBackground = contentColor, onSurface = contentColor, onSurfaceVariant = textMuted) else lightColorScheme(primary = accent, secondary = accent, background = backgroundColor, surface = surfaceColor, onBackground = contentColor, onSurface = contentColor, onSurfaceVariant = textMuted)
    CompositionLocalProvider(LocalAccent provides accent, LocalDarkTheme provides darkTheme, LocalAnimationsEnabled provides animationsEnabled, LocalLiquidGlassEnabled provides liquidGlassEnabled) {
    MaterialTheme(colorScheme = scheme) {
        val backdrop = if (darkTheme) Brush.verticalGradient(listOf(Color(0xFF131A24), Color(0xFF0C1118), Night)) else Brush.verticalGradient(listOf(Color(0xFFF9FAFC), Color(0xFFF0F3F7), backgroundColor))
        Box(Modifier.fillMaxSize().background(backdrop)) {
            Box(Modifier.fillMaxSize().drawBehind {
                val glow = previewAmbientTint
                if (darkTheme) {
                    drawLiquidAmbient(glow, ambientFlowPhase, liquidGlassEnabled)
                } else {
                    drawRect(Brush.linearGradient(
                        colors = listOf(glow.copy(alpha = .54f), glow.copy(alpha = .24f), glow.copy(alpha = .07f), Color.Transparent),
                        start = Offset.Zero,
                        end = Offset(size.width * .78f, size.height * .58f),
                    ))
                    drawCircle(glow.copy(alpha = .12f), radius = size.height * .34f, center = Offset.Zero)
                }
            })
            if (playing != null) {
                NativePlayer(playing!!, onClose = { playing = null })
            } else {
            CompositionLocalProvider(LocalContentColor provides contentColor) {
            Column(Modifier.fillMaxSize()) {
                Row(Modifier.fillMaxWidth().statusBarsPadding().padding(horizontal = 22.dp, vertical = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                    SpadeMark(34)
                    Column(Modifier.padding(start = 11.dp)) {
                        Text("SPADES", fontSize = 18.sp, fontWeight = FontWeight.ExtraBold, letterSpacing = 4.sp)
                        Text("YOUR MEDIA. YOUR SPACE.", fontSize = 11.sp, color = Muted, letterSpacing = 1.1.sp)
                    }
                    Spacer(Modifier.weight(1f))
                }

                Box(Modifier.weight(1f).pointerInput(tab) {
                    var drag = 0f
                    detectHorizontalDragGestures(
                        onHorizontalDrag = { _, amount -> drag += amount },
                        onDragEnd = {
                            if (kotlin.math.abs(drag) >= 72f) {
                                val order = listOf("Home", "Downloads", "Library", "Settings")
                                val next = order.indexOf(tab) + if (drag < 0f) 1 else -1
                                if (next in order.indices) tab = order[next]
                            }
                            drag = 0f
                        },
                        onDragCancel = { drag = 0f },
                    )
                }) {
                    AnimatedContent(targetState = tab, transitionSpec = {
                        val forward = listOf("Home", "Downloads", "Library", "Settings").indexOf(targetState) >= listOf("Home", "Downloads", "Library", "Settings").indexOf(initialState)
                        (androidx.compose.animation.fadeIn(tween(if (animationsEnabled) 240 else 0)) + androidx.compose.animation.slideInHorizontally(animationSpec = tween(if (animationsEnabled) 300 else 0, easing = FastOutSlowInEasing), initialOffsetX = { if (forward) it / 18 else -it / 18 })) togetherWith
                            (androidx.compose.animation.fadeOut(tween(if (animationsEnabled) 180 else 0)) + androidx.compose.animation.slideOutHorizontally(animationSpec = tween(if (animationsEnabled) 220 else 0, easing = FastOutSlowInEasing), targetOffsetX = { if (forward) -it / 28 else it / 28 }))
                    }, label = "tab-content") { screen -> when (screen) {
                        "Home" -> HomeContent(
                            link = link, onLink = { link = it }, preview = preview, selected = selected,
                            saveLocationName = saveLocationName, onChooseSaveLocation = { folderPicker.launch(saveTreeUri?.let(Uri::parse)) },
                            busy = busy, message = message,
                            hyperDownload = hyperDownload,
                            onHyperDownload = { hyperDownload = it },
                            onPaste = {
                                val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                                val pasted = clipboard.primaryClip?.getItemAt(0)?.coerceToText(context)?.toString().orEmpty()
                                val url = Regex("https?://[^\\s<>\\\"]+", RegexOption.IGNORE_CASE).find(pasted)?.value ?: pasted.trim()
                                if (url.isNotBlank()) link = url else message = "Copy a media link first, then tap Paste."
                            },
                            onResolve = {
                                scope.launch {
                                    busy = true; message = null; preview = null; selected = null
                                    try {
                                        val url = link.trim()
                                        require(url.startsWith("https://") || url.startsWith("http://")) { "Enter a complete http or https media link." }
                                        val found = extractor.resolve(url)
                                        require(found.choices.isNotEmpty()) { "No downloadable media formats were found." }
                                        preview = found
                                        selected = found.choices.firstOrNull { it.kind == "video" }
                                            ?: found.choices.firstOrNull { it.kind == "audio" && it.extension == "mp3" && it.bitrateKbps == 128 }
                                            ?: found.choices.first()
                                    } catch (e: Exception) { message = friendlyMessage(e) }
                                    finally { busy = false }
                                }
                            },
                            onChoice = { selected = it },
                            onPreviewPalette = { sample -> previewAmbient = sample },
                            onDownload = { choice ->
                                val p = preview
                                if (p != null) scope.launch {
                                    val pending = PendingDownload(link.trim(), p, choice, hyperDownload, saveTreeUri)
                                    val needsPermission = android.os.Build.VERSION.SDK_INT >= 33 &&
                                        ContextCompat.checkSelfPermission(context, android.Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
                                    if (needsPermission) {
                                        pendingDownload = pending
                                        notificationPermission.launch(android.Manifest.permission.POST_NOTIFICATIONS)
                                    } else enqueueDownload(pending)
                                }
                            },
                        )
                        "Downloads" -> DownloadsRoute(repository = repo, onPlay = { media -> playing = media }, onDelete = deleteDownload, onRetry = { scope.launch { repo.retry(it) } }, onCancel = { id -> scope.launch { repo.cancel(id) } })
                        "Library" -> DownloadsRoute(repository = repo, onPlay = { media -> playing = media }, onDelete = deleteDownload, onRetry = { scope.launch { repo.retry(it) } }, onCancel = { id -> scope.launch { repo.cancel(id) } }, library = true)
                        else -> SettingsContent(themeMode = themeMode, onThemeMode = { themeMode = it }, accentIndex = accentIndex, customAccentArgb = customAccentArgb, useCustomAccent = useCustomAccent, onAccentChange = { accentIndex = it; useCustomAccent = false }, onCustomAccent = { customAccentArgb = it; useCustomAccent = true }, animationsEnabled = animationsEnabled, onAnimationsChange = { animationsEnabled = it }, liquidGlassEnabled = liquidGlassEnabled, onLiquidGlassChange = { liquidGlassEnabled = it }, saveLocationName = saveLocationName, onChooseSaveLocation = { folderPicker.launch(saveTreeUri?.let(Uri::parse)) }, onAppDataCleared = {
                            accentIndex = 2; useCustomAccent = false; customAccentArgb = 0xFF36B88A.toInt()
                            themeMode = "system"; animationsEnabled = true; liquidGlassEnabled = true
                            saveTreeUri = null; previewAmbient = null; preview = null; selected = null
                            link = ""; hyperDownload = false; busy = false; message = null
                            pendingDownload = null; playing = null; tab = "Home"
                        })
                    } }
                }

                NavigationBar(containerColor = if (darkTheme) Color(0xF20E1019) else Color(0xFFFDFEFF), tonalElevation = 0.dp, modifier = Modifier.navigationBarsPadding()) {
                    listOf("Home", "Downloads", "Library", "Settings").forEach { name ->
                        val icon = when (name) {
                            "Home" -> Icons.Rounded.Home
                            "Downloads" -> Icons.Rounded.Download
                            "Library" -> Icons.Rounded.LibraryMusic
                            else -> Icons.Rounded.Settings
                        }
                        NavigationBarItem(selected = tab == name, onClick = { tab = name }, icon = { Icon(icon, null) }, label = { Text(localizedText(name), fontSize = 11.sp) }, colors = NavigationBarItemDefaults.colors(selectedIconColor = Lilac, selectedTextColor = Lilac, indicatorColor = Violet.copy(alpha = .18f), unselectedIconColor = Muted, unselectedTextColor = Muted))
                    }
                }
            }
            }
            }
        }
    }
    }
}

@Composable
private fun HomeContent(
    link: String, onLink: (String) -> Unit, preview: MediaPreview?, selected: MediaChoice?, busy: Boolean,
    message: String?, onPaste: () -> Unit, onResolve: () -> Unit, onChoice: (MediaChoice) -> Unit,
    saveLocationName: String, onChooseSaveLocation: () -> Unit,
    onPreviewPalette: (Color?) -> Unit, hyperDownload: Boolean, onHyperDownload: (Boolean) -> Unit, onDownload: (MediaChoice) -> Unit,
) {
    val inputText = MaterialTheme.colorScheme.onSurface
    val inputSurface = MaterialTheme.colorScheme.surface
    val dark = LocalDarkTheme.current
    var formatTab by remember(preview?.thumbnail) { mutableStateOf("Video") }
    LaunchedEffect(preview?.choices) {
        val choices = preview?.choices.orEmpty()
        formatTab = when {
            choices.any { it.kind == "video" } -> "Video"
            choices.any { it.kind == "audio" } -> "Audio"
            else -> "Other"
        }
    }
    LazyColumn(contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 10.dp, bottom = 24.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        item {
            Row(Modifier.fillMaxWidth().padding(vertical = 5.dp), verticalAlignment = Alignment.CenterVertically) {
                val motionEnabled = LocalAnimationsEnabled.current
                val pulse = if (motionEnabled) {
                    val animatedPulse by rememberInfiniteTransition(label = "brand-mark").animateFloat(0.985f, 1.015f, infiniteRepeatable(tween(2200, easing = FastOutSlowInEasing), RepeatMode.Reverse), label = "brand-pulse")
                    animatedPulse
                } else 1f
                Box(Modifier.size(62.dp).graphicsLayer { scaleX = pulse; scaleY = pulse }.clip(CircleShape).background(Brush.linearGradient(listOf(Violet.copy(alpha = .22f), Color.White.copy(alpha = .035f)))).border(1.dp, Color.White.copy(alpha = .11f), CircleShape), contentAlignment = Alignment.Center) { SpadeMark(39) }
                Column(Modifier.weight(1f).padding(start = 15.dp)) {
                    Text(localizedText("Save your media"), fontSize = 23.sp, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onSurface, letterSpacing = (-.35).sp)
                    Text("Paste a link to see available formats", Modifier.padding(top = 4.dp), color = Muted, fontSize = 13.sp)
                }
            }
        }
        item { DownloadBuddy(isPasting = link.isNotBlank()) }
        item {
            GlassCard {
                Text("MEDIA LINK", fontSize = 11.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.25.sp, color = Muted)
                Spacer(Modifier.height(10.dp))
                OutlinedTextField(
                    value = link, onValueChange = onLink, modifier = Modifier.fillMaxWidth(),
                    placeholder = { Text(localizedText("Paste a link"), color = Muted, fontSize = 15.sp) }, singleLine = true,
                    shape = RoundedCornerShape(15.dp), textStyle = MaterialTheme.typography.bodyLarge.copy(color = inputText),
                    colors = OutlinedTextFieldDefaults.colors(focusedTextColor = inputText, unfocusedTextColor = inputText, focusedBorderColor = Lilac.copy(alpha = .75f), unfocusedBorderColor = Color.White.copy(alpha = .10f), focusedContainerColor = inputSurface.copy(alpha = if (dark) .80f else .96f), unfocusedContainerColor = inputSurface.copy(alpha = if (dark) .80f else .96f), cursorColor = Lilac),
                )
                Spacer(Modifier.height(11.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedButton(onClick = onPaste, modifier = Modifier.weight(.88f).height(48.dp), shape = RoundedCornerShape(15.dp), border = androidx.compose.foundation.BorderStroke(1.dp, Color.White.copy(alpha = .16f)), colors = ButtonDefaults.outlinedButtonColors(contentColor = Color(0xFFE5EAF1))) {
                        Icon(Icons.Rounded.ContentPaste, null, Modifier.size(17.dp)); Spacer(Modifier.width(7.dp)); Text(localizedText("Paste"), fontWeight = FontWeight.Medium)
                    }
                    Button(onClick = onResolve, enabled = link.isNotBlank() && !busy, modifier = Modifier.weight(1.12f).height(48.dp), shape = RoundedCornerShape(15.dp), colors = ButtonDefaults.buttonColors(containerColor = Violet, contentColor = Color.White)) {
                        if (busy) CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp, color = Color.White) else SpadeMark(17)
                        Spacer(Modifier.width(8.dp)); Text(if (busy) "Checking…" else "Find media", fontWeight = FontWeight.SemiBold)
                    }
                }
            }
        }
        if (message != null) item {
            GlassCard { Row(verticalAlignment = Alignment.CenterVertically) { Icon(Icons.Rounded.Warning, null, tint = Color(0xFFFF9AA9)); Spacer(Modifier.width(10.dp)); Text(message, fontSize = 13.sp, color = Color(0xFFFFD5DC)) } }
        }
        if (preview != null) item {
            GlassCard {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Thumbnail(preview.thumbnail, Modifier.width(104.dp).height(70.dp).clip(RoundedCornerShape(13.dp)), onPreviewPalette)
                    Column(Modifier.padding(start = 13.dp).weight(1f)) {
                        Text(preview.title, maxLines = 2, overflow = TextOverflow.Ellipsis, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.onSurface)
                        Text(stringResource(R.string.formats_available, preview.choices.size), Modifier.padding(top = 5.dp), color = Muted, fontSize = 12.sp)
                    }
                }
                Text("FORMAT & QUALITY", Modifier.padding(top = 18.dp, bottom = 2.dp), fontSize = 11.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.15.sp, color = Muted)
                val formatTabs = listOf("Audio", "Video", "Other")
                Row(Modifier.fillMaxWidth().padding(top = 8.dp).clip(RoundedCornerShape(14.dp)).background(Color.White.copy(alpha = .045f)).padding(4.dp), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    formatTabs.forEach { category ->
                        val count = preview.choices.count { choice -> when (category) { "Audio" -> choice.kind == "audio"; "Video" -> choice.kind == "video"; else -> choice.kind != "audio" && choice.kind != "video" } }
                        FilterChip(
                            selected = formatTab == category,
                            onClick = { formatTab = category },
                            label = { Text("$category  $count", maxLines = 1, fontSize = 12.sp) },
                            modifier = Modifier.weight(1f),
                            shape = RoundedCornerShape(11.dp),
                            colors = FilterChipDefaults.filterChipColors(selectedContainerColor = Violet.copy(alpha = .23f), selectedLabelColor = Lilac),
                        )
                    }
                }
                val visibleChoices = preview.choices.filter { choice ->
                    when (formatTab) { "Audio" -> choice.kind == "audio"; "Video" -> choice.kind == "video"; else -> choice.kind != "audio" && choice.kind != "video" }
                }
                Column(Modifier.fillMaxWidth().padding(top = 8.dp).clip(RoundedCornerShape(16.dp)).background(MaterialTheme.colorScheme.surface.copy(alpha = if (dark) .48f else .86f)).border(1.dp, Color.White.copy(alpha = .10f), RoundedCornerShape(16.dp))) {
                    Row(Modifier.fillMaxWidth().background(Color.White.copy(alpha = .045f)).padding(horizontal = 12.dp, vertical = 11.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text("FILE TYPE", Modifier.weight(1.55f), fontSize = 10.sp, fontWeight = FontWeight.Bold, letterSpacing = .6.sp, color = Muted)
                        Text("FORMAT", Modifier.weight(.68f), fontSize = 10.sp, fontWeight = FontWeight.Bold, letterSpacing = .6.sp, color = Muted)
                        Text("ACTION", Modifier.weight(1.10f), fontSize = 10.sp, fontWeight = FontWeight.Bold, letterSpacing = .6.sp, color = Muted, textAlign = androidx.compose.ui.text.style.TextAlign.Center)
                    }
                    visibleChoices.forEachIndexed { index, option ->
                        val active = selected?.id == option.id
                        Row(
                            Modifier.fillMaxWidth()
                                .then(if (active) Modifier.background(Violet.copy(alpha = .09f)) else Modifier)
                                .clickable { onChoice(option) }
                                .padding(horizontal = 12.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(Modifier.weight(1.55f).padding(end = 5.dp)) {
                                Text(option.label, fontWeight = if (active) FontWeight.SemiBold else FontWeight.Medium, fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurface, maxLines = 2, overflow = TextOverflow.Ellipsis)
                                if (option.size > 0) Text(formatBytes(option.size), color = Muted, fontSize = 10.sp, maxLines = 1)
                            }
                            Text(if (option.kind == "video") "MP4" else option.extension.uppercase(), Modifier.weight(.68f), color = Muted, fontSize = 12.sp, maxLines = 1)
                            Button(
                                onClick = { onChoice(option); onDownload(option) },
                                modifier = Modifier.weight(1.10f).height(38.dp),
                                contentPadding = PaddingValues(horizontal = 6.dp),
                                shape = RoundedCornerShape(11.dp),
                                colors = ButtonDefaults.buttonColors(containerColor = Violet, contentColor = Color.White),
                            ) {
                                Icon(Icons.Rounded.Download, null, Modifier.size(15.dp))
                                Spacer(Modifier.width(4.dp))
                                Text("Download", fontSize = 11.sp, maxLines = 1)
                            }
                        }
                        if (index < visibleChoices.lastIndex) HorizontalDivider(color = MaterialTheme.colorScheme.onSurface.copy(alpha = .07f))
                    }
                    if (visibleChoices.isEmpty()) Text("No $formatTab formats available for this link.", Modifier.padding(15.dp), color = Muted, fontSize = 12.sp)
                }
                Row(Modifier.fillMaxWidth().padding(top = 7.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("Hyper download", fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.onSurface)
                        Text("Use more parallel media fragments when supported", fontSize = 12.sp, color = Muted)
                    }
                    Switch(checked = hyperDownload, onCheckedChange = onHyperDownload)
                }
                Spacer(Modifier.height(10.dp))
                OutlinedButton(onClick = onChooseSaveLocation, modifier = Modifier.fillMaxWidth().height(44.dp), shape = RoundedCornerShape(13.dp)) {
                    Text("Save location", fontWeight = FontWeight.SemiBold)
                    Spacer(Modifier.width(8.dp))
                    Text(saveLocationName, maxLines = 1, overflow = TextOverflow.Ellipsis, color = Muted, fontSize = 11.sp)
                }
            }
        }
    }
}
@Composable
private fun DownloadBuddy(isPasting: Boolean) {
    val motion = LocalAnimationsEnabled.current
    val foreground = MaterialTheme.colorScheme.onSurface
    val accent = Violet
    val buddyMotion = if (motion) {
        val transition = rememberInfiniteTransition(label = "download-buddy")
        val blink by transition.animateFloat(
            initialValue = 1f,
            targetValue = 1f,
            animationSpec = infiniteRepeatable(remember(isPasting) { keyframes {
                    durationMillis = if (isPasting) 1900 else 3400
                    1f at 0
                    1f at if (isPasting) 780 else 1600
                    .12f at if (isPasting) 840 else 1660
                    1f at if (isPasting) 910 else 1730
                    1f at if (isPasting) 1900 else 3400
                } }),
            label = "buddy-eyes",
        )
        val bob by transition.animateFloat(0f, -1.8f, infiniteRepeatable(tween(1250, easing = FastOutSlowInEasing), RepeatMode.Reverse), label = "buddy-float")
        val badgePulse by transition.animateFloat(
            initialValue = 1f,
            targetValue = if (isPasting) 1.1f else 1f,
            animationSpec = infiniteRepeatable(tween(680, easing = FastOutSlowInEasing), RepeatMode.Reverse),
            label = "buddy-download-badge",
        )
        Triple(blink, bob, badgePulse)
    } else Triple(1f, 0f, 1f)
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically) {
        Canvas(Modifier.size(66.dp).graphicsLayer { translationY = buddyMotion.second.dp.toPx() }) {
            val u = size.minDimension / 48f
            val stroke = 1.8f*u
            val lineCap = androidx.compose.ui.graphics.StrokeCap.Round
            val outline = androidx.compose.ui.graphics.drawscope.Stroke(width = stroke, cap = lineCap)
            val head = Offset(8*u, 4*u)
            val headSize = Size(27*u, 22*u)
            drawLine(accent, Offset(21.5f*u, 4*u), Offset(21.5f*u, 1.2f*u), stroke, cap = lineCap)
            drawCircle(accent, 1.6f*u, Offset(21.5f*u, 1.2f*u))
            drawRoundRect(accent.copy(alpha = .14f), head, headSize, androidx.compose.ui.geometry.CornerRadius(7*u))
            drawRoundRect(accent.copy(alpha = .9f), head, headSize, androidx.compose.ui.geometry.CornerRadius(7*u), style = outline)
            drawOval(foreground, Offset(14*u, 11*u), Size(3.4f*u, 5*u*buddyMotion.first))
            drawOval(foreground, Offset(25*u, 11*u), Size(3.4f*u, 5*u*buddyMotion.first))
            drawLine(foreground.copy(alpha = .8f), Offset(18*u, 21.3f*u), Offset(26*u, 21.3f*u), stroke*.7f, cap = lineCap)
            drawLine(accent, Offset(21.5f*u, 26*u), Offset(21.5f*u, 28*u), stroke, cap = lineCap)
            drawRoundRect(accent.copy(alpha = .2f), Offset(12*u, 28*u), Size(19*u, 12*u), androidx.compose.ui.geometry.CornerRadius(4*u))
            drawRoundRect(accent.copy(alpha = .85f), Offset(12*u, 28*u), Size(19*u, 12*u), androidx.compose.ui.geometry.CornerRadius(4*u), style = outline)
            drawLine(accent, Offset(12.5f*u, 30*u), Offset(7.8f*u, 33.5f*u), stroke, cap = lineCap)
            drawCircle(accent, 1.2f*u, Offset(7.8f*u, 33.5f*u))
            drawLine(accent, Offset(30.5f*u, 30*u), Offset(33.7f*u, 32.4f*u), stroke, cap = lineCap)
            drawCircle(accent, 1.2f*u, Offset(33.7f*u, 32.4f*u))
            drawLine(accent, Offset(17*u, 40*u), Offset(15.3f*u, 44*u), stroke, cap = lineCap)
            drawLine(accent, Offset(26*u, 40*u), Offset(28*u, 44*u), stroke, cap = lineCap)
            drawLine(accent, Offset(12.8f*u, 44*u), Offset(17*u, 44*u), stroke, cap = lineCap)
            drawLine(accent, Offset(26.5f*u, 44*u), Offset(30.5f*u, 44*u), stroke, cap = lineCap)
            val badgeRadius = 6.1f*u*buddyMotion.third
            drawCircle(accent.copy(alpha = .22f), badgeRadius + 1.5f*u, Offset(38*u, 35*u))
            drawCircle(accent, badgeRadius, Offset(38*u, 35*u))
            drawLine(Color.White, Offset(38*u, 31.8f*u), Offset(38*u, 36.7f*u), stroke, cap = lineCap)
            drawLine(Color.White, Offset(35.7f*u, 34.8f*u), Offset(38*u, 37.1f*u), stroke, cap = lineCap)
            drawLine(Color.White, Offset(40.3f*u, 34.8f*u), Offset(38*u, 37.1f*u), stroke, cap = lineCap)
        }
        Text(if (isPasting) "Link ready — let's find your media" else "Paste a link and I'll help", Modifier.padding(start = 8.dp), color = Muted, fontSize = 12.sp)
    }
}

@Composable
private fun DownloadsRoute(
    repository: DownloadsRepository,
    onPlay: (DownloadEntity) -> Unit,
    onDelete: (String) -> Unit,
    onRetry: (DownloadEntity) -> Unit,
    onCancel: (String) -> Unit,
    library: Boolean = false,
) {
    val downloads by repository.items.collectAsStateWithLifecycle(initialValue = emptyList())
    val visibleItems = remember(downloads, library) {
        if (library) downloads.filter { it.status == "completed" } else downloads
    }
    DownloadsContent(visibleItems, onPlay, onDelete, library, onRetry, onCancel)
}
@Composable
private fun DownloadsContent(
    items: List<DownloadEntity>,
    onPlay: (DownloadEntity) -> Unit,
    onDelete: (String) -> Unit,
    library: Boolean = false,
    onRetry: (DownloadEntity) -> Unit,
    onCancel: (String) -> Unit,
) {
    val context = LocalContext.current
    Column(Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 22.dp, vertical = 17.dp)) {
            Text(localizedText(if (library) "Library" else "Downloads"), fontSize = 29.sp, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onSurface, letterSpacing = (-.45).sp)
            Text(localizedText(if (library) "Your saved media" else "Your download queue"), Modifier.padding(top = 4.dp), color = Muted, fontSize = 13.sp)
        }
        if (items.isEmpty()) {
            Box(Modifier.fillMaxSize().padding(bottom = 40.dp), contentAlignment = Alignment.Center) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Box(Modifier.size(66.dp).clip(CircleShape).background(Color.White.copy(alpha = .045f)), contentAlignment = Alignment.Center) {
                        Icon(if (library) Icons.Rounded.LibraryMusic else Icons.Rounded.Download, null, Modifier.size(29.dp), tint = Lilac)
                    }
                    Text(localizedText(if (library) "Your library is ready" else "Nothing downloading"), Modifier.padding(top = 15.dp), fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.onSurface, fontSize = 16.sp)
                    Text(localizedText(if (library) "Completed downloads appear here." else "Choose a link on Home to get started."), Modifier.padding(top = 5.dp), color = Muted, fontSize = 12.sp)
                }
            }
        } else LazyColumn(contentPadding = PaddingValues(horizontal = 18.dp, vertical = 5.dp), verticalArrangement = Arrangement.spacedBy(11.dp)) {
            items(items, key = { it.id }) { item ->
                GlassCard {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Thumbnail(item.thumbnail, Modifier.size(width = 92.dp, height = 66.dp).clip(RoundedCornerShape(12.dp)))
                        Column(Modifier.weight(1f).padding(start = 12.dp)) {
                            Text(item.title, maxLines = 2, overflow = TextOverflow.Ellipsis, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.onSurface, lineHeight = 18.sp)
                            Text("${item.quality}  ·  ${item.status.replaceFirstChar { it.uppercase() }}", Modifier.padding(top = 5.dp), color = when (item.status) { "completed" -> Color(0xFF67D6B7); "failed" -> Color(0xFFFF9AA9); else -> Lilac }, fontSize = 11.sp, fontWeight = FontWeight.Medium)
                            if (item.error != null) Text(item.error, Modifier.padding(top = 5.dp), maxLines = 2, overflow = TextOverflow.Ellipsis, color = Color(0xFFFFB2BC), fontSize = 11.sp, lineHeight = 15.sp)
                            if (item.status == "downloading") {
                                val animatedProgress by animateFloatAsState(item.progress.coerceIn(0, 100) / 100f, animationSpec = tween(if (LocalAnimationsEnabled.current) 300 else 0, easing = FastOutSlowInEasing), label = "transfer-progress")
                                Row(Modifier.fillMaxWidth().padding(top = 9.dp), verticalAlignment = Alignment.CenterVertically) {
                                    LinearProgressIndicator(progress = { animatedProgress }, modifier = Modifier.weight(1f).height(4.dp).clip(CircleShape), color = Lilac, trackColor = Color.White.copy(alpha = .10f))
                                    Text("${item.progress.coerceIn(0, 100)}%", Modifier.padding(start = 8.dp), color = Lilac, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                                }
                            }
                        }
                    }
                    Row(Modifier.fillMaxWidth().padding(top = 5.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            when (item.status) {
                                "completed" -> "Saved on this device"
                                "downloading" -> "Downloading now"
                                "queued" -> "Waiting to start"
                                "failed" -> "Download stopped"
                                else -> item.status.replaceFirstChar { it.uppercase() }
                            },
                            Modifier.weight(1f), color = Muted, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
                        )
                        if (!library && item.status == "failed") TextButton(onClick = { onRetry(item) }, contentPadding = PaddingValues(horizontal = 5.dp)) { Text(localizedText("Retry"), color = Lilac, fontSize = 12.sp) }
                        if (!library && (item.status == "queued" || item.status == "downloading")) TextButton(onClick = { onCancel(item.id) }, contentPadding = PaddingValues(horizontal = 5.dp)) { Text(localizedText("Cancel"), color = Muted, fontSize = 12.sp) }
                        if (item.status == "completed" && item.savedUri != null) {
                            IconButton(onClick = {
                                val intent = Intent(Intent.ACTION_SEND).apply {
                                    type = item.mimeType
                                    putExtra(Intent.EXTRA_STREAM, Uri.parse(item.savedUri))
                                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                                }
                                context.startActivity(Intent.createChooser(intent, "Share media"))
                            }, modifier = Modifier.size(40.dp)) { Icon(Icons.Rounded.Share, "Share", tint = Lilac, modifier = Modifier.size(20.dp)) }
                            IconButton(onClick = { onPlay(item) }, modifier = Modifier.size(40.dp)) { Icon(Icons.Rounded.PlayArrow, "Play", tint = Lilac, modifier = Modifier.size(23.dp)) }
                        }
                        if (item.status == "completed" || item.status == "failed" || library) IconButton(onClick = { onDelete(item.id) }, modifier = Modifier.size(40.dp)) { Icon(Icons.Rounded.Delete, localizedText("Delete"), tint = Color(0xFFFF8294), modifier = Modifier.size(20.dp)) }
                    }
                }
            }
        }
    }
}
@Composable
private fun SettingsContent(
    themeMode: String,
    onThemeMode: (String) -> Unit,
    accentIndex: Int,
    customAccentArgb: Int,
    useCustomAccent: Boolean,
    onAccentChange: (Int) -> Unit,
    onCustomAccent: (Int) -> Unit,
    animationsEnabled: Boolean,
    onAnimationsChange: (Boolean) -> Unit,
    liquidGlassEnabled: Boolean,
    onLiquidGlassChange: (Boolean) -> Unit,
    saveLocationName: String,
    onChooseSaveLocation: () -> Unit,
    onAppDataCleared: () -> Unit,
) {
    val context = LocalContext.current
    val localPrefs = remember { context.getSharedPreferences("spades_appearance", Context.MODE_PRIVATE) }
    var section by remember { mutableStateOf("General") }
    var aboutExpanded by remember { mutableStateOf(false) }
    var whatsNewOpen by remember { mutableStateOf(false) }
    var updatePolicyTab by remember { mutableStateOf("Updates") }
    var releaseNotes by remember { mutableStateOf(localPrefs.getString("releaseNotes", "English-only interface; faster startup; parallel downloads; completion chime; Liquid Glass transitions.") ?: "") }
    var feedbackMessage by remember { mutableStateOf("") }
    var customColorOpen by remember { mutableStateOf(false) }
    var clearCacheDialogOpen by remember { mutableStateOf(false) }
    var clearingCache by remember { mutableStateOf(false) }
    var clearDataDialogOpen by remember { mutableStateOf(false) }
    var clearingData by remember { mutableStateOf(false) }
    val cacheRepository = remember { DownloadsRepository(context) }
    val settingsScope = rememberCoroutineScope()
    var customColorText by remember(customAccentArgb) { mutableStateOf("#%06X".format(0xFFFFFF and customAccentArgb)) }

    val parsedCustomColor = runCatching { android.graphics.Color.parseColor(customColorText.trim()) }.getOrNull()

    LazyColumn(contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 16.dp, bottom = 24.dp), verticalArrangement = Arrangement.spacedBy(13.dp)) {
        item {
            Text(localizedText("Settings"), fontSize = 29.sp, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onSurface, letterSpacing = (-.45).sp)
            PrimaryScrollableTabRow(selectedTabIndex = listOf("General", "About", "Support", "Feedback", "Privacy", "Clear data").indexOf(section).coerceAtLeast(0), edgePadding = 0.dp, containerColor = Color.Transparent, contentColor = Violet, divider = {}) {
                listOf("General", "About", "Support", "Feedback", "Privacy", "Clear data").forEach { label ->
                    Tab(selected = section == label, onClick = { section = label }, text = { Text(localizedText(label), fontSize = 12.sp) })
                }
            }
        }
        when (section) {
            "General" -> {
                item {
                    GlassCard {
                        Text(localizedText("Theme"), fontWeight = FontWeight.SemiBold, fontSize = 16.sp, color = MaterialTheme.colorScheme.onSurface)
                        Text("Choose how SPADES follows your device", Modifier.padding(top = 4.dp), color = Muted, fontSize = 12.sp)
                        Row(Modifier.fillMaxWidth().padding(top = 13.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            listOf("system" to localizedText("System"), "dark" to localizedText("Dark"), "light" to localizedText("Light")).forEach { (value, label) ->
                                FilterChip(selected = themeMode == value, onClick = { onThemeMode(value) }, label = { Text(label) }, modifier = Modifier.weight(1f), leadingIcon = if (themeMode == value) ({ Icon(Icons.Rounded.CheckCircle, null, Modifier.size(16.dp)) }) else null)
                            }
                        }
                    }
                }
                item {
                    GlassCard {
                        Text(localizedText("Colour"), fontWeight = FontWeight.SemiBold, fontSize = 16.sp, color = MaterialTheme.colorScheme.onSurface)
                        Text("Pick an accent or enter a custom colour", Modifier.padding(top = 4.dp), color = Muted, fontSize = 12.sp)
                        Row(Modifier.fillMaxWidth().padding(top = 15.dp), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                            AccentPalette.forEachIndexed { index, option ->
                                val scale by androidx.compose.animation.core.animateFloatAsState(if (!useCustomAccent && accentIndex == index) 1.08f else 1f, animationSpec = tween(if (animationsEnabled) 180 else 0), label = "accent-scale")
                                Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.clickable { onAccentChange(index) }) {
                                    Box(Modifier.size(30.dp).graphicsLayer { scaleX = scale; scaleY = scale }.background(option.second, CircleShape).border(if (!useCustomAccent && accentIndex == index) 2.dp else 1.dp, if (!useCustomAccent && accentIndex == index) MaterialTheme.colorScheme.onSurface else Color.Gray.copy(alpha = .35f), CircleShape))
                                    Text(option.first, Modifier.padding(top = 6.dp), fontSize = 11.sp, color = if (!useCustomAccent && accentIndex == index) Violet else Muted)
                                }
                            }
                        }
                        OutlinedButton(onClick = { customColorText = "#%06X".format(0xFFFFFF and customAccentArgb); customColorOpen = true }, modifier = Modifier.fillMaxWidth().padding(top = 13.dp), shape = RoundedCornerShape(13.dp)) {
                            Box(Modifier.size(17.dp).background(if (useCustomAccent) Color(customAccentArgb) else Violet, CircleShape))
                            Spacer(Modifier.width(9.dp)); Text(if (useCustomAccent) "Custom: $customColorText" else "Custom colour")
                        }
                    }
                }
                item {
                    GlassCard {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text(localizedText("Animations"), fontWeight = FontWeight.SemiBold, fontSize = 16.sp, color = MaterialTheme.colorScheme.onSurface)
                                Text("Use motion for screen and progress changes", Modifier.padding(top = 4.dp), color = Muted, fontSize = 12.sp)
                            }
                            Switch(checked = animationsEnabled, onCheckedChange = onAnimationsChange)
                        }
                    }
                }
                item {
                    GlassCard {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text("Liquid glass", fontWeight = FontWeight.SemiBold, fontSize = 16.sp, color = MaterialTheme.colorScheme.onSurface)
                                Text("Use translucent, softly layered cards", Modifier.padding(top = 4.dp), color = Muted, fontSize = 12.sp)
                            }
                            Switch(checked = liquidGlassEnabled, onCheckedChange = onLiquidGlassChange)
                        }
                    }
                }
                item {
                    GlassCard {
                        Text(localizedText("Storage"), fontWeight = FontWeight.SemiBold, fontSize = 16.sp, color = MaterialTheme.colorScheme.onSurface)
                        Text("Download folder", Modifier.padding(top = 7.dp), color = MaterialTheme.colorScheme.onSurface, fontSize = 13.sp, fontWeight = FontWeight.Medium)
                        Text(saveLocationName, Modifier.padding(top = 3.dp), color = Muted, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        OutlinedButton(onClick = onChooseSaveLocation, modifier = Modifier.fillMaxWidth().padding(top = 8.dp), shape = RoundedCornerShape(13.dp)) {
                            Text("Choose download folder")
                        }
                        Text("Clear SPADES temporary files and image cache. Active downloads are kept safe.", Modifier.padding(top = 4.dp), color = Muted, fontSize = 12.sp, lineHeight = 18.sp)
                        OutlinedButton(onClick = { clearCacheDialogOpen = true }, modifier = Modifier.fillMaxWidth().padding(top = 10.dp), shape = RoundedCornerShape(13.dp)) {
                            Icon(Icons.Rounded.Delete, null, Modifier.size(17.dp)); Spacer(Modifier.width(8.dp)); Text(localizedText("Clear cache"))
                        }
                    }
                }
            }
            "About" -> {
                item {
                    GlassCard {
                        Row(Modifier.fillMaxWidth().clickable { aboutExpanded = !aboutExpanded }, verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text(localizedText("About"), fontWeight = FontWeight.SemiBold, fontSize = 16.sp, color = MaterialTheme.colorScheme.onSurface)
                                Text("App features and credits", Modifier.padding(top = 4.dp), color = Muted, fontSize = 13.sp)
                            }
                            IconButton(onClick = { whatsNewOpen = true }, modifier = Modifier.size(40.dp)) {
                                Icon(Icons.Rounded.Info, contentDescription = "What is new", tint = Violet, modifier = Modifier.size(21.dp))
                            }
                            Text(if (aboutExpanded) "-" else "+", color = Violet, fontSize = 24.sp, fontWeight = FontWeight.Medium)
                        }
                        AnimatedVisibility(
                            visible = aboutExpanded,
                            enter = androidx.compose.animation.fadeIn(tween(if (animationsEnabled) 220 else 0)),
                            exit = androidx.compose.animation.fadeOut(tween(if (animationsEnabled) 160 else 0)),
                        ) {
                            Column(Modifier.padding(top = 15.dp), verticalArrangement = Arrangement.spacedBy(11.dp)) {
                                Text("SPADES finds media formats from a link, downloads them in the background, saves files to your device, and lets you organize, share, delete, or play your library offline.", color = Muted, fontSize = 14.sp, lineHeight = 22.sp)
                                HorizontalDivider(color = Color.Gray.copy(alpha = .2f))
                                Text("Author & developer", fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.onSurface, fontSize = 14.sp)
                                Text("KIBOCH - Built solo", color = Muted, fontSize = 14.sp)
                                Text("Version 2.0.0", color = Violet, fontSize = 13.sp)
                            }
                        }
                    }
                }
            }
            "Support" -> {
                item {
                    GlassCard {
                        Text(localizedText("Support"), fontWeight = FontWeight.SemiBold, fontSize = 16.sp, color = MaterialTheme.colorScheme.onSurface)
                        Text("Donations are processed securely by PayPal. This checkout is set to a one-time donation of $5 USD.", Modifier.padding(top = 6.dp), color = Muted, fontSize = 12.sp, lineHeight = 18.sp)
                        Button(
                            onClick = {
                                val checkout = Intent(Intent.ACTION_VIEW, Uri.parse("https://www.paypal.com/ncp/payment/QRYSVU699QSMA"))
                                try { context.startActivity(checkout) } catch (_: android.content.ActivityNotFoundException) {
                                    Toast.makeText(context, "No browser is available to open PayPal.", Toast.LENGTH_LONG).show()
                                }
                            },
                            modifier = Modifier.fillMaxWidth().padding(top = 14.dp).height(48.dp),
                            shape = RoundedCornerShape(14.dp),
                            colors = ButtonDefaults.buttonColors(containerColor = Violet, contentColor = Color.White),
                        ) { Text(localizedText("Donate $5 USD with PayPal")) }
                        Text("PayPal opens its checkout page. Review the amount and payment details there before confirming.", Modifier.padding(top = 8.dp), color = Muted, fontSize = 11.sp, lineHeight = 16.sp)
                    }
                }
            }
            "Feedback" -> {
                item {
                    GlassCard {
                        Text("Send feedback", fontWeight = FontWeight.SemiBold, fontSize = 17.sp, color = MaterialTheme.colorScheme.onSurface)
                        Text("Opens your default email app with the recipient and message filled in. Review it and tap Send there.", Modifier.padding(top = 5.dp), color = Muted, fontSize = 13.sp, lineHeight = 19.sp)
                        OutlinedTextField(
                            value = feedbackMessage, onValueChange = { feedbackMessage = it.take(4000) },
                            modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
                            label = { Text("Feedback") }, placeholder = { Text("Tell me what works or needs attention") },
                            minLines = 4, maxLines = 8,
                        )
                        Button(
                            onClick = {
                                val uri = Uri.fromParts("mailto", "kibochuk@gmail.com", null)
                                val intent = Intent(Intent.ACTION_SENDTO, uri).putExtra(Intent.EXTRA_SUBJECT, "SPADES app feedback").putExtra(Intent.EXTRA_TEXT, feedbackMessage.trim())
                                try { context.startActivity(intent) }
                                catch (_: android.content.ActivityNotFoundException) { Toast.makeText(context, "Add an email app to send feedback.", Toast.LENGTH_LONG).show() }
                            },
                            enabled = feedbackMessage.isNotBlank(),
                            modifier = Modifier.fillMaxWidth().padding(top = 12.dp).height(48.dp),
                        ) { Text("Open email to send") }
                    }
                }
            }
            "Clear data" -> {
                item {
                    GlassCard {
                        Text("Clear app data", fontWeight = FontWeight.SemiBold, fontSize = 17.sp, color = MaterialTheme.colorScheme.onSurface)
                        Text("Remove download history, files saved by SPADES, cached temporary files, and app preferences from this device. This cannot be undone.", Modifier.padding(top = 6.dp), color = Muted, fontSize = 13.sp, lineHeight = 20.sp)
                        Button(onClick = { clearDataDialogOpen = true }, modifier = Modifier.fillMaxWidth().padding(top = 14.dp).height(48.dp), shape = RoundedCornerShape(14.dp), colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error, contentColor = Color.White)) {
                            Icon(Icons.Rounded.Delete, null, Modifier.size(17.dp)); Spacer(Modifier.width(8.dp)); Text("Clear all app data")
                        }
                        Text("Active downloads will be cancelled. Public files outside SPADES' download records are not included.", Modifier.padding(top = 8.dp), color = Muted, fontSize = 11.sp, lineHeight = 16.sp)
                    }
                }
            }
            else -> {
                item {
                    GlassCard {
                        Text(localizedText("Privacy"), fontWeight = FontWeight.SemiBold, fontSize = 16.sp, color = MaterialTheme.colorScheme.onSurface)
                        Text("Last updated: December 2026", Modifier.padding(top = 4.dp), color = Muted, fontSize = 11.sp)
                        Spacer(Modifier.height(12.dp))
                        Text(
                            "SPADES does not require an account and does not send your library to a SPADES server. When you ask the app to inspect or download a link, that link and related requests are sent to the linked media service and its delivery hosts so the app can retrieve the media. Those services apply their own privacy practices.\n\nThe app reads clipboard text only when you tap Paste. Download records (such as title, format, status, and saved file URI) are kept in the apps local database. Files are saved in your selected folder or public Downloads/SPADES by default and may be visible to other apps on your device.\n\nNotifications are used to show background download status. If you share a file, Android opens the share sheet and passes the selected file to the app you choose. SPADES does not include advertising, analytics, or a remote account service.\n\nYou can delete saved files from Downloads or Library. Uninstalling the app removes its private database; public downloads may remain until you delete them from your devices file manager. Network access is required to resolve and download media. Use the app only for media you are allowed to save.",
                            color = Muted, fontSize = 13.sp, lineHeight = 21.sp,
                        )
                    }
                }
            }
        }
    }
    if (whatsNewOpen) AlertDialog(
        onDismissRequest = { whatsNewOpen = false },
        title = { Text(when (updatePolicyTab) { "Privacy" -> "Privacy policy"; "Terms" -> "Terms of use"; else -> "What's new in SPADES" }) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(if (updatePolicyTab == "Updates") "Recent updates" else updatePolicyTab, fontWeight = FontWeight.SemiBold, fontSize = 16.sp, color = MaterialTheme.colorScheme.onSurface)
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf("Updates", "Privacy", "Terms").forEach { tabName ->
                        FilterChip(selected = updatePolicyTab == tabName, onClick = { updatePolicyTab = tabName }, label = { Text(tabName) })
                    }
                }
                when (updatePolicyTab) {
                    "Privacy" -> Text("SPADES has no account, ads, analytics or SPADES server. Link lookups contact the media source and extractor. Download records and settings stay on this device. Files are saved in your selected folder or public Downloads/SPADES by default and may be visible to other apps. Clipboard text is read only when you tap Paste. You can delete saved items in the app; public files can remain after uninstall.", color = Muted, fontSize = 13.sp, lineHeight = 20.sp)
                    "Terms" -> Text("Use SPADES only for media you own or have permission to save. Respect copyright, licenses and each source's terms. SPADES does not bypass DRM, logins, paywalls or access controls. Availability and speed depend on the media source and your connection. The app is provided as is, without warranty.", color = Muted, fontSize = 13.sp, lineHeight = 20.sp)
                    else -> Text(releaseNotes, color = Muted, fontSize = 13.sp, lineHeight = 20.sp)
                }
                if (updatePolicyTab == "Updates") listOf(
                    "English-only controls for a consistent interface",
                    "Faster startup with the media engine warming in the background",
                    "Parallel media fragments where the source supports them",
                    "A short custom tone when a download finishes",
                    "New Liquid Glass on/off control and smoother transitions",
                ).forEach { update ->
                    Row(verticalAlignment = Alignment.Top) {
                        Text("•", color = Violet, fontWeight = FontWeight.Bold)
                        Text(update, Modifier.padding(start = 8.dp), color = Muted, fontSize = 14.sp, lineHeight = 21.sp)
                    }
                }
            }
        },
        confirmButton = {
            Row {
                TextButton(onClick = { whatsNewOpen = false }) { Text("Done") }
            }
        },
    )
    if (clearCacheDialogOpen) AlertDialog(
        onDismissRequest = { clearCacheDialogOpen = false },
        title = { Text(localizedText("Clear cache?")) },
        text = { Text("SPADES temporary files and cached images will be removed. Saved media, history and settings stay. Files used by active downloads are preserved.") },
        confirmButton = { TextButton(enabled = !clearingCache, onClick = {
            clearingCache = true
            settingsScope.launch {
                try {
                    val removed = cacheRepository.clearTemporaryCache()
                    Toast.makeText(context, "Cache cleared · ${formatBytes(removed)} freed", Toast.LENGTH_LONG).show()
                } catch (_: Exception) {
                    Toast.makeText(context, "Could not clear SPADES cache", Toast.LENGTH_SHORT).show()
                } finally {
                    clearingCache = false
                    clearCacheDialogOpen = false
                }
            }
        }) { Text(if (clearingCache) "Clearing…" else localizedText("Clear cache")) } },
        dismissButton = { TextButton(onClick = { clearCacheDialogOpen = false }) { Text(localizedText("Cancel")) } },
    )
    if (clearDataDialogOpen) AlertDialog(
        onDismissRequest = { if (!clearingData) clearDataDialogOpen = false },
        title = { Text("Clear all app data?") },
        text = { Text("SPADES will cancel active downloads and delete its download history, saved download files, temporary files, and preferences. This cannot be undone.") },
        confirmButton = { TextButton(enabled = !clearingData, onClick = {
            clearingData = true
            settingsScope.launch {
                try {
                    val removed = cacheRepository.clearAllData()
                    localPrefs.edit().clear().apply()
                    onAppDataCleared()
                    Toast.makeText(context, "App data cleared · $removed download records removed", Toast.LENGTH_LONG).show()
                    (context as? android.app.Activity)?.recreate()
                } catch (_: Exception) {
                    Toast.makeText(context, "Could not clear all app data", Toast.LENGTH_LONG).show()
                } finally {
                    clearingData = false
                    clearDataDialogOpen = false
                }
            }
        }) { Text(if (clearingData) "Clearing…" else "Clear all data") } },
        dismissButton = { TextButton(enabled = !clearingData, onClick = { clearDataDialogOpen = false }) { Text(localizedText("Cancel")) } },
    )
    if (customColorOpen) AlertDialog(
        onDismissRequest = { customColorOpen = false },
        title = { Text("Custom colour") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(32.dp).background(parsedCustomColor?.let { Color(it) } ?: Violet, CircleShape))
                    Spacer(Modifier.width(10.dp))
                    Text("Enter a hex value such as #36B88A", color = Muted, fontSize = 12.sp)
                }
                OutlinedTextField(value = customColorText, onValueChange = { customColorText = it.take(7) }, label = { Text("Hex colour") }, singleLine = true)
            }
        },
        confirmButton = { TextButton(onClick = { parsedCustomColor?.let(onCustomAccent); customColorOpen = false }, enabled = parsedCustomColor != null) { Text("Apply") } },
        dismissButton = { TextButton(onClick = { customColorOpen = false }) { Text(localizedText("Cancel")) } },
    )
}
@androidx.annotation.OptIn(markerClass = [androidx.media3.common.util.UnstableApi::class])
@Composable
private fun NativePlayer(media: DownloadEntity, onClose: () -> Unit) {
    val context = LocalContext.current
    BackHandler(enabled = true, onBack = onClose)
    val mediaUri = media.savedUri?.let(Uri::parse)
    if (mediaUri == null) {
        Box(Modifier.fillMaxSize().background(Color(0xFF070A0F)), contentAlignment = Alignment.Center) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text("This file is no longer available", color = Color.White, fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
                TextButton(onClick = onClose) { Text("Close") }
            }
        }
        return
    }
    val isAudio = media.mimeType.startsWith("audio/")
    if (media.mimeType.startsWith("image/")) {
        Box(Modifier.fillMaxSize().background(Color(0xFF070A0F))) {
            AsyncImage(model = mediaUri, contentDescription = media.title, modifier = Modifier.fillMaxSize().padding(top = 76.dp, bottom = 20.dp), contentScale = ContentScale.Fit)
            Row(Modifier.align(Alignment.TopCenter).statusBarsPadding().fillMaxWidth().padding(horizontal = 18.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                Surface(Modifier.clickable { onClose() }, color = Color.White.copy(alpha = .10f), shape = CircleShape) {
                    Text("‹", Modifier.padding(horizontal = 16.dp, vertical = 7.dp), fontSize = 25.sp, color = Color.White)
                }
                Text(media.title, Modifier.weight(1f).padding(start = 14.dp), maxLines = 1, overflow = TextOverflow.Ellipsis, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = Color.White)
            }
        }
        return
    }
    var playerAmbient by remember(media.id) { mutableStateOf(Color(0xFF111821)) }
    LaunchedEffect(media.id, media.thumbnail, mediaUri) {
        val bitmap = withContext(Dispatchers.IO) {
            val videoFrame = runCatching {
                android.media.MediaMetadataRetriever().let { retriever ->
                    try {
                        retriever.setDataSource(context, mediaUri)
                        retriever.getFrameAtTime(1_000_000L, android.media.MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
                    } finally { retriever.release() }
                }
            }.getOrNull()
            videoFrame ?: runCatching {
                val thumbnail = media.thumbnail ?: return@runCatching null
                val request = ImageRequest.Builder(context).data(thumbnail).allowHardware(false).build()
                (ImageLoader(context).execute(request) as? SuccessResult)?.drawable?.toBitmap()
            }.getOrNull()
        }
        if (bitmap != null && bitmap.width > 0 && bitmap.height > 0) {
            var red = 0L; var green = 0L; var blue = 0L; var count = 0
            for (row in 0..4) for (column in 0..4) {
                val x = (bitmap.width * (column + 1) / 6).coerceIn(0, bitmap.width - 1)
                val y = (bitmap.height * (row + 1) / 6).coerceIn(0, bitmap.height - 1)
                val pixel = bitmap.getPixel(x, y)
                red += android.graphics.Color.red(pixel); green += android.graphics.Color.green(pixel); blue += android.graphics.Color.blue(pixel); count++
            }
            playerAmbient = Color(android.graphics.Color.rgb((red / count).toInt(), (green / count).toInt(), (blue / count).toInt()))
            bitmap.recycle()
        }
    }
    val playerAmbientTint by androidx.compose.animation.animateColorAsState(
        targetValue = playerAmbient.copy(alpha = .30f),
        animationSpec = tween(if (LocalAnimationsEnabled.current && LocalLiquidGlassEnabled.current) 700 else 0, easing = FastOutSlowInEasing),
        label = "player-video-ambient",
    )
    val player = remember(mediaUri) { ExoPlayer.Builder(context).build().apply { setMediaItem(PlayerMediaItem.fromUri(mediaUri)); prepare(); playWhenReady = true } }
    var videoAspectRatio by remember(mediaUri) { mutableFloatStateOf(16f / 9f) }
    var audioPlaying by remember(player) { mutableStateOf(player.isPlaying) }
    var playbackError by remember(player) { mutableStateOf<String?>(null) }
    DisposableEffect(player) {
        val listener = object : androidx.media3.common.Player.Listener {
            override fun onVideoSizeChanged(videoSize: androidx.media3.common.VideoSize) {
                if (videoSize.width <= 0 || videoSize.height <= 0) return
                val ratio = videoSize.width * videoSize.pixelWidthHeightRatio / videoSize.height
                if (ratio.isFinite() && ratio > 0f) videoAspectRatio = ratio
            }
            override fun onIsPlayingChanged(isPlaying: Boolean) { audioPlaying = isPlaying }
            override fun onPlayerError(error: androidx.media3.common.PlaybackException) { playbackError = error.localizedMessage ?: "This media could not be played." }
        }
        player.addListener(listener)
        onDispose { player.removeListener(listener); player.release() }
    }
    val dark = LocalDarkTheme.current
    val glass = LocalLiquidGlassEnabled.current
    val motion = LocalAnimationsEnabled.current
    val playerFlowPhase = if (dark && glass && motion) {
        val transition = rememberInfiniteTransition(label = "player-ambient-flow")
        val phase by transition.animateFloat(0f, 1f, infiniteRepeatable(tween(10400, easing = LinearEasing)), label = "player-flow-phase")
        phase
    } else 0f
    BoxWithConstraints(Modifier.fillMaxSize().drawBehind {
        drawLiquidAmbient(playerAmbientTint, playerFlowPhase, glass)
    }, contentAlignment = Alignment.Center) {
        if (isAudio) {
            Column(Modifier.fillMaxWidth().padding(horizontal = 26.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
                if (!media.thumbnail.isNullOrBlank()) {
                    Thumbnail(media.thumbnail, Modifier.size(220.dp).clip(RoundedCornerShape(26.dp)))
                } else {
                    Box(Modifier.size(220.dp).clip(RoundedCornerShape(26.dp)).background(playerAmbientTint.copy(alpha = .20f)), contentAlignment = Alignment.Center) { SpadeMark(84) }
                }
                Text(media.title, Modifier.fillMaxWidth().padding(top = 22.dp), maxLines = 2, overflow = TextOverflow.Ellipsis, textAlign = androidx.compose.ui.text.style.TextAlign.Center, fontSize = 19.sp, fontWeight = FontWeight.SemiBold, color = Color.White)
                Text(media.quality, Modifier.padding(top = 5.dp), fontSize = 12.sp, color = Color.White.copy(alpha = .66f))
                AudioWaveform(isPlaying = audioPlaying, accent = playerAmbient, motionEnabled = motion, modifier = Modifier.fillMaxWidth().padding(top = 18.dp).height(66.dp))
                AndroidView(
                    factory = { PlayerControlView(it).apply { this.player = player; showTimeoutMs = 0 } },
                    modifier = Modifier.fillMaxWidth().padding(top = 10.dp).height(56.dp),
                )
            }
        } else {
            val fittedWidth = minOf(maxWidth, maxHeight * videoAspectRatio)
            val fittedHeight = fittedWidth / videoAspectRatio
            AndroidView(
                factory = { PlayerView(it).apply { this.player = player; useController = true; controllerShowTimeoutMs = 3500; resizeMode = androidx.media3.ui.AspectRatioFrameLayout.RESIZE_MODE_FIT } },
                modifier = Modifier.width(fittedWidth).height(fittedHeight),
            )
        }
        Row(Modifier.align(Alignment.TopCenter).statusBarsPadding().fillMaxWidth().padding(horizontal = 18.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            Surface(Modifier.clickable { onClose() }, color = Color.White.copy(alpha = .10f), shape = CircleShape) {
                Text("‹", Modifier.padding(horizontal = 16.dp, vertical = 7.dp), fontSize = 25.sp, color = Color.White)
            }
            Column(Modifier.weight(1f).padding(start = 14.dp)) {
                Text(media.title, maxLines = 1, overflow = TextOverflow.Ellipsis, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = Color.White)
                        Text("OFFLINE PLAYBACK  ·  ${media.quality}", Modifier.padding(top = 3.dp), fontSize = 11.sp, letterSpacing = .7.sp, color = Muted)
            }
            IconButton(onClick = { enterPlayerPictureInPicture(context, if (isAudio) 1f else videoAspectRatio) }) {
                Icon(Icons.Rounded.PictureInPictureAlt, contentDescription = "Pop out player", tint = Color.White)
            }
        }
        if (playbackError != null) {
            Surface(Modifier.align(Alignment.Center).padding(24.dp), color = Color(0xEE151C26), shape = RoundedCornerShape(18.dp)) {
                Column(Modifier.padding(18.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    Text("Can't play this media", color = Color.White, fontWeight = FontWeight.SemiBold)
                    Text(playbackError.orEmpty(), Modifier.padding(top = 6.dp), color = Color(0xFFFFB2BC), fontSize = 12.sp, maxLines = 3, overflow = TextOverflow.Ellipsis)
                    TextButton(onClick = { playbackError = null; player.seekTo(0); player.prepare(); player.play() }) { Text("Try again") }
                }
            }
        }
    }
}

@Composable
private fun AudioWaveform(isPlaying: Boolean, accent: Color, motionEnabled: Boolean, modifier: Modifier = Modifier) {
    val phase = if (isPlaying && motionEnabled) {
        val transition = rememberInfiniteTransition(label = "audio-waveform")
        val value by transition.animateFloat(0f, (2f * Math.PI).toFloat(), infiniteRepeatable(tween(1500, easing = LinearEasing)), label = "waveform-phase")
        value
    } else 0f
    Canvas(modifier) {
        val bars = 42
        val gap = size.width / (bars * 1.65f)
        val barWidth = gap * .65f
        val centerY = size.height / 2f
        for (index in 0 until bars) {
            val envelope = .18f + .82f * kotlin.math.abs(kotlin.math.sin(index * .47f + phase))
            val taper = 1f - kotlin.math.abs(index - (bars - 1) / 2f) / bars
            val barHeight = (size.height * envelope * taper).coerceAtLeast(4.dp.toPx())
            val x = index * gap + (gap - barWidth) / 2f
            drawRoundRect(
                brush = Brush.verticalGradient(listOf(accent.copy(alpha = .58f), accent, accent.copy(alpha = .72f))),
                topLeft = Offset(x, centerY - barHeight / 2f),
                size = Size(barWidth, barHeight),
                cornerRadius = androidx.compose.ui.geometry.CornerRadius(barWidth / 2f),
            )
        }
    }
}

private fun DrawScope.drawLiquidAmbient(glow: Color, phase: Float, enabled: Boolean) {
    drawRect(Brush.linearGradient(
        colors = listOf(glow.copy(alpha = .10f), glow.copy(alpha = .27f), glow.copy(alpha = .08f), Color.Transparent),
        start = Offset(size.width, 0f),
        end = Offset(size.width * .82f, size.height * .76f),
    ))
    if (!enabled) {
        drawRect(Brush.radialGradient(
            colors = listOf(glow.copy(alpha = .10f), glow.copy(alpha = .035f), Color.Transparent),
            center = Offset(size.width * .94f, size.height * .18f),
            radius = size.height * .52f,
        ))
        return
    }
    val progress = phase.coerceIn(0f, 1f)
    for (offset in listOf(0f, .5f)) {
        val flow = (progress + offset) % 1f
        val opacity = kotlin.math.sin(flow * Math.PI).toFloat().coerceAtLeast(0f)
        val center = Offset(size.width * (.97f - .035f * flow), size.height * (.02f + .74f * flow))
        val color = glow.copy(alpha = .30f * opacity)
        drawRect(Brush.radialGradient(
            colors = listOf(color, color.copy(alpha = .45f * opacity), Color.Transparent),
            center = center,
            radius = size.height * .50f,
        ))
    }
}

private fun enterPlayerPictureInPicture(context: Context, ratio: Float) {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
    val activity = context as? Activity ?: return
    val safeRatio = ratio.coerceIn(1f / 2.39f, 2.39f)
    runCatching {
        activity.enterPictureInPictureMode(
            android.app.PictureInPictureParams.Builder()
                .setAspectRatio(Rational((safeRatio * 1000).toInt().coerceAtLeast(1), 1000))
                .build(),
        )
    }
}
@Composable
private fun localizedText(label: String): String {
    val id = when (label) {
        "Save your media" -> R.string.home_title
        "Paste a link to see available formats" -> R.string.home_prompt
        "VIDEO OR AUDIO LINK" -> R.string.link_label
        "Paste a link" -> R.string.link_hint
        "FORMAT & QUALITY" -> R.string.format_title
        "Saved to Downloads/SPADES" -> R.string.saved_folder
        "Your library is ready" -> R.string.library_ready
        "Completed downloads appear here." -> R.string.library_empty
        "Nothing downloading" -> R.string.downloads_empty
        "Choose a link on Home to get started." -> R.string.downloads_empty_hint
        "Choose how SPADES follows your device" -> R.string.theme_description
        "Pick an accent or enter a custom colour" -> R.string.colour_description
        "Choose the language used in the app" -> R.string.language_description
        "Use motion for screen and progress changes" -> R.string.animations_description
        "Clear temporary cache without removing downloads or settings." -> R.string.storage_description
        "Saved" -> R.string.status_saved
        "Downloading now" -> R.string.status_downloading
        "Waiting to start" -> R.string.status_waiting
        "Download stopped" -> R.string.status_failed
        "Home" -> R.string.nav_home
        "Downloads" -> R.string.nav_downloads
        "Library" -> R.string.nav_library
        "Settings" -> R.string.nav_settings
        "Your saved media" -> R.string.your_saved
        "Your download queue" -> R.string.download_queue
        "Theme" -> R.string.theme
        "System" -> R.string.system
        "Dark" -> R.string.dark
        "Light" -> R.string.light
        "Colour" -> R.string.colour
        "Language" -> R.string.language
        "Animations" -> R.string.animations
        "Storage" -> R.string.storage
        "Clear cache" -> R.string.clear_cache
        "General" -> R.string.general
        "About" -> R.string.about
        "Support" -> R.string.support
        "Privacy" -> R.string.privacy
        "Paste" -> R.string.paste
        "Find media" -> R.string.find_media
        "Download to device" -> R.string.download_device
        "Retry" -> R.string.retry
        "Cancel" -> R.string.cancel
        "Delete" -> R.string.delete
        "Clear cache?" -> R.string.cache_title
        "Only temporary cache files will be removed. Downloaded videos, history, and settings will remain." -> R.string.cache_body
        "Donate $5 USD with PayPal" -> R.string.donate
        else -> 0
    }
    return if (id == 0) label else stringResource(id)
}

@Composable
private fun GlassCard(content: @Composable ColumnScope.() -> Unit) {
    val dark = LocalDarkTheme.current
    val motion = LocalAnimationsEnabled.current
    val glass = LocalLiquidGlassEnabled.current
    val fills = when {
        !glass -> listOf(MaterialTheme.colorScheme.surface, MaterialTheme.colorScheme.surface, MaterialTheme.colorScheme.surface)
        dark -> listOf(Color(0xE61C2530), Color(0xD9121922), Color(0xC50E151D))
        else -> listOf(Color(0xFFFDFEFF), Color(0xFFF4F7FA), Color(0xFFEDF2F7))
    }
    val edge = if (dark) Color.White.copy(alpha = if (glass) .16f else .10f) else Color(0xFF667482).copy(alpha = if (glass) .22f else .16f)
    Column(Modifier.fillMaxWidth().animateContentSize(animationSpec = tween(if (motion) 280 else 0, easing = FastOutSlowInEasing)).shadow(if (glass && dark) 10.dp else 3.dp, RoundedCornerShape(20.dp)).clip(RoundedCornerShape(20.dp)).background(Brush.linearGradient(fills)).border(1.dp, Brush.linearGradient(listOf(edge, Violet.copy(alpha = if (glass) .22f else .12f), edge.copy(alpha = .5f))), RoundedCornerShape(20.dp)).padding(16.dp), content = content)
}

@Composable
private fun Thumbnail(url: String?, modifier: Modifier = Modifier, onDominantColor: ((Color?) -> Unit)? = null) {
    val context = LocalContext.current
    val request = remember(url, context, onDominantColor) { url?.let {
        val builder = ImageRequest.Builder(context).data(it).crossfade(false)
        if (onDominantColor != null) builder.allowHardware(false).listener(onSuccess = { _, result ->
                onDominantColor.invoke(runCatching {
                    val bitmap = result.drawable.toBitmap(24, 24)
                    val pixels = IntArray(24 * 24)
                    bitmap.getPixels(pixels, 0, 24, 0, 0, 24, 24)
                    dominantThumbnailColor(pixels)
                }.getOrNull())
            })
        builder.build()
    } }
    if (url.isNullOrBlank()) {
        Box(modifier.background(Brush.linearGradient(listOf(Violet.copy(alpha = .3f), Panel))), contentAlignment = Alignment.Center) { SpadeMark(31) }
    } else {
        AsyncImage(model = request, contentDescription = "Video thumbnail", modifier = modifier.background(Panel))
    }
}

private fun dominantThumbnailColor(pixels: IntArray): Color? {
    val buckets = HashMap<Int, FloatArray>()
    var fallbackR = 0f
    var fallbackG = 0f
    var fallbackB = 0f
    var fallbackCount = 0
    for (pixel in pixels) {
        if (android.graphics.Color.alpha(pixel) < 128) continue
        val red = android.graphics.Color.red(pixel)
        val green = android.graphics.Color.green(pixel)
        val blue = android.graphics.Color.blue(pixel)
        fallbackR += red; fallbackG += green; fallbackB += blue; fallbackCount++
        val high = maxOf(red, green, blue).toFloat()
        val low = minOf(red, green, blue).toFloat()
        val saturation = if (high == 0f) 0f else (high - low) / high
        val lightness = (0.2126f * red + 0.7152f * green + 0.0722f * blue) / 255f
        if (saturation < .14f || lightness < .06f || lightness > .95f) continue
        val key = ((red shr 3) shl 10) or ((green shr 3) shl 5) or (blue shr 3)
        val weight = .5f + saturation
        val bucket = buckets.getOrPut(key) { FloatArray(4) }
        bucket[0] += weight
        bucket[1] += red * weight
        bucket[2] += green * weight
        bucket[3] += blue * weight
    }
    val dominant = buckets.values.maxByOrNull { it[0] }
    if (dominant != null && dominant[0] > 0f) {
        return Color(dominant[1] / dominant[0] / 255f, dominant[2] / dominant[0] / 255f, dominant[3] / dominant[0] / 255f)
    }
    if (fallbackCount == 0) return null
    return Color(fallbackR / fallbackCount / 255f, fallbackG / fallbackCount / 255f, fallbackB / fallbackCount / 255f)
}

@Composable
private fun SpadeMark(size: Int) {
    Canvas(Modifier.size(size.dp)) {
        val sx = this.size.width / 100f
        val sy = this.size.height / 100f
        val p = Path().apply {
            moveTo(50*sx, 5*sy); cubicTo(50*sx,5*sy,13*sx,33*sy,13*sx,58*sy)
            cubicTo(13*sx,71*sy,23*sx,80*sy,34*sx,80*sy); cubicTo(40*sx,80*sy,44*sx,78*sy,47*sx,74*sy)
            cubicTo(46.5f*sx,83*sy,43*sx,90*sy,36*sx,94*sy); lineTo(64*sx,94*sy)
            cubicTo(57*sx,90*sy,53.5f*sx,83*sy,53*sx,74*sy); cubicTo(56*sx,78*sy,60*sx,80*sy,66*sx,80*sy)
            cubicTo(77*sx,80*sy,87*sx,71*sy,87*sx,58*sy); cubicTo(87*sx,33*sy,50*sx,5*sy,50*sx,5*sy); close()
        }
        drawPath(p, Brush.linearGradient(listOf(Color(0xFFD9CEFF), Color(0xFF8F6BFF), Color(0xFF4A22C4))))
        drawPath(p, Color.White.copy(alpha = .48f), style = Stroke(width = 1.4f*sx))
    }
}

private fun formatBitrate(kbps: Int): String = if (kbps >= 1000) {
    String.format(java.util.Locale.US, "%.1f Mbps", kbps / 1000.0)
} else "$kbps kbps"

private fun formatBytes(bytes: Long): String = when {
    bytes >= 1024L * 1024 * 1024 -> "%.1f GB".format(bytes / (1024.0 * 1024 * 1024))
    bytes >= 1024L * 1024 -> "%.0f MB".format(bytes / (1024.0 * 1024))
    bytes >= 1024 -> "%.0f KB".format(bytes / 1024.0)
    else -> "$bytes B"
}

private fun friendlyMessage(error: Exception): String {
    val text = error.message.orEmpty().substringAfterLast(": ").trim()
    return when {
        text.contains("private", true) || text.contains("login", true) || text.contains("sign in", true) -> "This media needs authorization and cant be downloaded."
        text.contains("unsupported", true) || text.contains("not available", true) -> "This link isnt available for download. Check that its public and try again."
        text.contains("network", true) || text.contains("timed out", true) -> "Couldnt connect. Check your internet and try again."
        text.isBlank() -> "Couldnt read this link. Please try again."
        else -> text.take(150)
    }
}
