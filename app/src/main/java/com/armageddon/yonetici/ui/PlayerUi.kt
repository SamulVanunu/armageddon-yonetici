package com.armageddon.yonetici.ui

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.pm.ActivityInfo
import android.media.AudioManager
import androidx.activity.compose.BackHandler
import androidx.annotation.OptIn
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsDraggedAsState
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.rounded.AspectRatio
import androidx.compose.material.icons.rounded.Audiotrack
import androidx.compose.material.icons.rounded.BrightnessMedium
import androidx.compose.material.icons.rounded.BrokenImage
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Forward10
import androidx.compose.material.icons.rounded.LibraryMusic
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.LockOpen
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Replay
import androidx.compose.material.icons.rounded.Replay10
import androidx.compose.material.icons.rounded.ScreenRotation
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material.icons.rounded.Subtitles
import androidx.compose.material.icons.rounded.VideoLibrary
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.key.*
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.TrackSelectionOverride
import androidx.media3.common.Tracks
import androidx.media3.common.VideoSize
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.CaptionStyleCompat
import androidx.media3.ui.PlayerView
import com.armageddon.yonetici.R
import com.armageddon.yonetici.data.ARMAGEDDON_PLAY
import com.armageddon.yonetici.data.Kind
import com.armageddon.yonetici.data.kindOf
import com.armageddon.yonetici.data.mimeOf
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.math.abs
import kotlin.math.roundToInt

fun clock(ms: Long): String { val t = (ms / 1000).coerceAtLeast(0); return if (t >= 3600) "%d:%02d:%02d".format(t / 3600, t / 60 % 60, t % 60) else "%d:%02d".format(t / 60, t % 60) }

/** Dosyayı Armageddon Play'de açar. Play kuruluysa kaldığın yer ve altyazı da bulunsun diye medya dizinindeki adres verilir. */
fun openInPlay(c: Context, path: String): Boolean = try {
    val files = android.provider.MediaStore.Files.getContentUri("external")
    val media = runCatching { c.contentResolver.query(files, arrayOf("_id"), "_data=?", arrayOf(path), null)?.use { if (it.moveToFirst()) it.getLong(0) else null } }.getOrNull()
    val uri = if (media != null && kindOf(path) == Kind.VIDEO) android.content.ContentUris.withAppendedId(android.provider.MediaStore.Video.Media.EXTERNAL_CONTENT_URI, media) else uriOf(c, path)
    c.startActivity(Intent(Intent.ACTION_VIEW).setDataAndType(uri, mimeOf(path).takeIf { it.startsWith("video/") || it.startsWith("audio/") } ?: "video/*").setPackage(ARMAGEDDON_PLAY).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)); true
} catch (e: Exception) { false }

enum class Sheet { SUBS, AUDIO, SPEED, FIT, LIST }
private class Hud(val icon: ImageVector, val text: String, val level: Float = -1f)
data class Trk(val name: String, val on: Boolean, val group: Tracks.Group, val index: Int)

/** Ekranın oynatıcıdan bildiği her şey; test görüntüleri de bununla çizilir. */
@Stable
class PlayState {
    var name by mutableStateOf(""); var audioOnly by mutableStateOf(false)
    var playing by mutableStateOf(false); var loading by mutableStateOf(true); var ended by mutableStateOf(false); var error by mutableStateOf(false)
    var position by mutableLongStateOf(0L); var duration by mutableLongStateOf(0L)
    var index by mutableIntStateOf(0); var names by mutableStateOf<List<String>>(emptyList())
    var subs by mutableStateOf<List<Trk>>(emptyList()); var audio by mutableStateOf<List<Trk>>(emptyList())
    var speed by mutableFloatStateOf(1f); var fit by mutableIntStateOf(0); var portrait by mutableStateOf(false)
    var resumed by mutableStateOf<Long?>(null); var cover by mutableStateOf<android.graphics.Bitmap?>(null); var artist by mutableStateOf("")
}
class PlayAct(val toggle: () -> Unit, val seek: (Long) -> Unit, val go: (Int) -> Unit, val jump: (Int) -> Unit, val speed: (Float) -> Unit, val fit: (Int) -> Unit, val sub: (Trk?) -> Unit, val audio: (Trk) -> Unit, val retry: () -> Unit, val back: () -> Unit, val rotate: () -> Unit, val play: (() -> Unit)?)

@OptIn(UnstableApi::class)
@Composable
fun PlayerScreen(vm: Vm, s: Screen.Player) {
    val c = LocalContext.current; val a = remember { Bio.activity(c) }
    val tv = LocalTv.current; val watch = vm.app.watch
    val st = remember { PlayState().apply { index = s.index; names = s.paths.map { File(it).name }; name = names[s.index]; audioOnly = kindOf(name) == Kind.AUDIO } }
    val player = remember { ExoPlayer.Builder(c).setAudioAttributes(androidx.media3.common.AudioAttributes.DEFAULT, true).setHandleAudioBecomingNoisy(true).build() }
    fun isVideo(i: Int) = kindOf(s.paths[i]) == Kind.VIDEO
    val saved: (Int) -> Long = { i -> if (s.secure || !isVideo(i)) 0 else watch.get(s.paths[i])?.position ?: 0 }
    val save = { if (!s.secure && isVideo(st.index) && player.duration > 0) watch.save(s.paths[st.index], player.currentPosition, player.duration) }
    val uiLocale = LocalConfiguration.current.locales[0]
    LaunchedEffect(Unit) {
        fun tracks(type: Int): List<Trk> = player.currentTracks.groups.filter { it.type == type && it.isSupported }.flatMap { g -> List(g.length) { i -> val f = g.getTrackFormat(i)
            val lang = f.language?.takeIf { it != "und" }?.let { l -> java.util.Locale.forLanguageTag(l).let { it.getDisplayLanguage(uiLocale) }.replaceFirstChar { it.uppercase() } }
            Trk(listOfNotNull(lang, f.label?.takeIf { it != lang }).joinToString(" • ").ifEmpty { "${i + 1}" }, g.isTrackSelected(i), g, i) } }
        player.addListener(object : Player.Listener {
            override fun onEvents(p: Player, e: Player.Events) { st.playing = p.isPlaying; st.loading = p.playbackState == Player.STATE_BUFFERING; st.ended = p.playbackState == Player.STATE_ENDED; st.duration = p.duration.coerceAtLeast(0); st.position = p.currentPosition; st.speed = p.playbackParameters.speed }
            override fun onMediaItemTransition(m: MediaItem?, reason: Int) {
                st.index = player.currentMediaItemIndex.coerceIn(s.paths.indices); st.name = st.names[st.index]; st.audioOnly = !isVideo(st.index); st.error = false; st.resumed = null; st.cover = null; st.artist = ""
                if (reason != Player.MEDIA_ITEM_TRANSITION_REASON_PLAYLIST_CHANGED) saved(st.index).let { if (it > 0) { player.seekTo(it); st.resumed = it } }
            }
            override fun onTracksChanged(t: Tracks) { st.subs = tracks(C.TRACK_TYPE_TEXT); st.audio = tracks(C.TRACK_TYPE_AUDIO) }
            override fun onVideoSizeChanged(v: VideoSize) { if (v.width > 0) st.portrait = v.height > v.width * v.pixelWidthHeightRatio }
            override fun onMediaMetadataChanged(m: androidx.media3.common.MediaMetadata) { st.artist = listOfNotNull(m.artist?.toString(), m.albumTitle?.toString()).joinToString(" • "); st.cover = m.artworkData?.let { runCatching { android.graphics.BitmapFactory.decodeByteArray(it, 0, it.size) }.getOrNull() } }
            override fun onPlayerError(e: PlaybackException) { st.error = true }
        })
        val l = withContext(Dispatchers.IO) { s.paths.map { mediaItem(c, it, !s.secure) } }
        val at = saved(s.index)
        player.setMediaItems(l, s.index, at); if (at > 0) st.resumed = at
        player.prepare(); player.playWhenReady = true
        var n = 0
        while (true) { delay(250); st.position = player.currentPosition; if (++n % 20 == 0 && player.isPlaying) save() }
    }
    LaunchedEffect(st.resumed) { if (st.resumed != null) { delay(8000); st.resumed = null } }
    val owner = LocalLifecycleOwner.current
    DisposableEffect(owner) {
        val o = LifecycleEventObserver { _, e -> if (e == Lifecycle.Event.ON_STOP) { save(); player.pause() } }
        owner.lifecycle.addObserver(o)
        onDispose { owner.lifecycle.removeObserver(o); save(); player.release() }
    }
    // Video tam ekran ve yatay açılır; çıkınca telefon eski hâline döner.
    val video = !st.audioOnly
    DisposableEffect(video) {
        val w = a?.window
        if (w == null || !video) return@DisposableEffect onDispose {}
        val bars = WindowCompat.getInsetsController(w, w.decorView).apply { systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE; hide(WindowInsetsCompat.Type.systemBars()) }
        onDispose { bars.show(WindowInsetsCompat.Type.systemBars()); w.attributes = w.attributes.apply { screenBrightness = -1f }; a.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED }
    }
    var turned by remember { mutableStateOf<Int?>(null) }
    LaunchedEffect(video, st.portrait, turned) { if (!tv && video) a?.requestedOrientation = turned ?: if (st.portrait) ActivityInfo.SCREEN_ORIENTATION_SENSOR_PORTRAIT else ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE }
    val conf = LocalConfiguration.current
    fun pick(t: Trk, type: Int) { player.trackSelectionParameters = player.trackSelectionParameters.buildUpon().setTrackTypeDisabled(type, false).setOverrideForType(TrackSelectionOverride(t.group.mediaTrackGroup, t.index)).build() }
    val hasPlay = remember { !s.secure && c.packageManager.getLaunchIntentForPackage(ARMAGEDDON_PLAY) != null }
    val act = PlayAct({ if (player.playbackState == Player.STATE_ENDED) player.seekTo(0); if (player.isPlaying) player.pause() else player.play() }, { player.seekTo(it); st.position = it; st.resumed = null },
        { d -> save(); if (d > 0) player.seekToNextMediaItem() else player.seekToPreviousMediaItem() }, { save(); player.seekTo(it, 0); player.play() }, { player.setPlaybackSpeed(it) }, { st.fit = it },
        { t -> if (t == null) player.trackSelectionParameters = player.trackSelectionParameters.buildUpon().setTrackTypeDisabled(C.TRACK_TYPE_TEXT, true).build() else pick(t, C.TRACK_TYPE_TEXT) }, { pick(it, C.TRACK_TYPE_AUDIO) },
        { st.error = false; player.prepare(); player.play() }, { vm.back() }, { turned = if (conf.orientation == android.content.res.Configuration.ORIENTATION_LANDSCAPE) ActivityInfo.SCREEN_ORIENTATION_SENSOR_PORTRAIT else ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE },
        if (hasPlay) ({ player.pause(); if (openInPlay(c, s.paths[st.index])) Unit else vm.ops.say(vm.app.loc.getString(R.string.no_app)) }) else null)
    Box(Modifier.fillMaxSize().background(Color.Black)) {
        AndroidView({ x ->
            PlayerView(x).apply {
                this.player = player; useController = false; setShutterBackgroundColor(android.graphics.Color.BLACK)
                // Siyah kutu yerine ince siyah kenarlı beyaz yazı.
                subtitleView?.setStyle(CaptionStyleCompat(android.graphics.Color.WHITE, 0, 0, CaptionStyleCompat.EDGE_TYPE_OUTLINE, android.graphics.Color.BLACK, null))
            }
        }, Modifier.fillMaxSize(), { v -> v.keepScreenOn = st.playing && video; v.resizeMode = when (st.fit) { 1 -> AspectRatioFrameLayout.RESIZE_MODE_ZOOM; 2 -> AspectRatioFrameLayout.RESIZE_MODE_FILL; else -> AspectRatioFrameLayout.RESIZE_MODE_FIT } }, { it.player = null })
        ArmageddonTheme(true) { if (st.audioOnly) AudioControls(st, act) else VideoControls(st, act, a) }
    }
}

/** İnce ilerleme çubuğu. Kumandada sağ sol tuşlarıyla da kayar. */
@kotlin.OptIn(ExperimentalMaterial3Api::class)
@Composable
fun Seek(v: Float, onV: (Float) -> Unit, modifier: Modifier = Modifier, track: Color = ak.track, onDone: () -> Unit) {
    val a = ak; val src = remember { MutableInteractionSource() }; val on by src.collectIsFocusedAsState(); val hold by src.collectIsDraggedAsState()
    Slider(v, onV, modifier, onValueChangeFinished = onDone, interactionSource = src,
        thumb = { Box(Modifier.size(22.dp), contentAlignment = Alignment.Center) { Box(Modifier.size(if (on || hold) 22.dp else 16.dp).clip(CircleShape).background(if (on) Color.White else a.blue).then(if (on) Modifier.border(4.dp, a.blue, CircleShape) else Modifier)) } },
        track = { s -> Canvas(Modifier.fillMaxWidth().height(5.dp)) { val r = CornerRadius(size.height / 2); drawRoundRect(track, cornerRadius = r); val x = size.width * s.value.coerceIn(0f, 1f); if (x > 0) drawRoundRect(a.blue, Offset.Zero, Size(x, size.height), r) } })
}

@Composable
private fun BigPlay(on: Boolean, size: Dp, modifier: Modifier = Modifier, onClick: () -> Unit) = Box(modifier.size(size).tvRing(CircleShape).clip(CircleShape).background(ak.blue).clickable(onClick = onClick), contentAlignment = Alignment.Center) { Icon(if (on) Icons.Rounded.Pause else Icons.Rounded.PlayArrow, stringResource(if (on) R.string.pause else R.string.play), Modifier.size(size * .56f), tint = Color.White) }
@Composable
private fun Round(icon: ImageVector, label: Int, onClick: () -> Unit) = Box(Modifier.size(56.dp).clip(CircleShape).background(Color(0x66060A14)).clickable(onClick = onClick), contentAlignment = Alignment.Center) { Icon(icon, stringResource(label), Modifier.size(32.dp), tint = Color.White) }

@Composable
fun VideoControls(st: PlayState, act: PlayAct, a: Activity?, open: Sheet? = null) {
    val tv = LocalTv.current; val c = LocalContext.current
    var show by remember { mutableStateOf(true) }; var sheet by remember { mutableStateOf(open) }; var locked by remember { mutableStateOf(false) }
    var hud by remember { mutableStateOf<Hud?>(null) }; var poke by remember { mutableIntStateOf(0) }; var drag by remember { mutableStateOf<Long?>(null) }; var target by remember { mutableStateOf<Long?>(null) }
    val narrow = !tv && LocalConfiguration.current.screenWidthDp < 560
    val root = remember { FocusRequester() }; val playBtn = remember { FocusRequester() }
    val am = remember { c.getSystemService(Context.AUDIO_SERVICE) as AudioManager }
    LaunchedEffect(hud) { if (hud != null) { delay(900); hud = null } }
    LaunchedEffect(st.index) { show = true; poke++ }
    LaunchedEffect(show, poke, st.playing, sheet, drag) { if (show && sheet == null && drag == null && st.playing) { delay(if (tv) 5000 else 3500); show = false } }
    LaunchedEffect(show, sheet, st.error, st.ended) { if (tv) { delay(80); if (sheet == null) runCatching { if (show) playBtn.requestFocus() else if (!st.error) root.requestFocus() } } }
    fun goBack() { when { sheet != null -> sheet = null; locked -> { show = true; poke++ }; tv && show && st.playing -> show = false; else -> act.back() } }
    BackHandler(sheet != null || locked || (tv && show && st.playing)) { goBack() }
    // Tuş basılı kalınca her adımda değil, durunca atlar.
    LaunchedEffect(target) { target?.let { delay(350); act.seek(it); target = null } }
    fun step(ms: Long) { val t = ((target ?: st.position) + ms).coerceIn(0, st.duration.coerceAtLeast(0)); target = t; hud = Hud(if (ms < 0) Icons.Rounded.Replay10 else Icons.Rounded.Forward10, clock(t) + " / " + clock(st.duration)) }
    val keys = Modifier.onPreviewKeyEvent { k ->
        // Compose geri tuşunu önce odağı bir üste taşımak için harcar; o zaman iki kez basmak gerekirdi.
        if (tv && k.key == Key.Back) { if (k.type == KeyEventType.KeyUp) goBack(); return@onPreviewKeyEvent true }
        val dpad = isOk(k.key) || k.key in listOf(Key.DirectionLeft, Key.DirectionRight, Key.DirectionUp, Key.DirectionDown)
        if (k.type != KeyEventType.KeyDown) return@onPreviewKeyEvent !show && sheet == null && dpad
        poke++
        when (k.key) {
            Key.MediaPlayPause, Key.Spacebar -> { act.toggle(); show = true; true }
            Key.MediaPlay -> { if (!st.playing) act.toggle(); true }
            Key.MediaPause -> { if (st.playing) act.toggle(); show = true; true }
            Key.MediaStop -> { act.back(); true }
            Key.MediaFastForward -> { step(30_000); true }
            Key.MediaRewind -> { step(-30_000); true }
            Key.MediaNext -> { act.go(1); true }
            Key.MediaPrevious -> { act.go(-1); true }
            Key.Captions -> { sheet = Sheet.SUBS; true }
            else -> if (!tv || show || sheet != null || st.error) false else when {
                isOk(k.key) -> { act.toggle(); show = true; true }
                k.key == Key.DirectionLeft -> { step(-10_000); true }
                k.key == Key.DirectionRight -> { step(10_000); true }
                k.key == Key.DirectionUp || k.key == Key.DirectionDown -> { show = true; true }
                else -> false
            }
        }
    }
    val touch = if (tv) Modifier else Modifier.pointerInput(locked) {
        detectTapGestures(onTap = { show = !show; poke++ }, onDoubleTap = { o -> if (!locked) when { o.x < size.width * .35f -> step(-10_000); o.x > size.width * .65f -> step(10_000); else -> act.toggle() } })
    }.pointerInput(locked, st.index) {
        if (locked) return@pointerInput
        var mode = 0; var base = 0f; var sum = Offset.Zero; var from = 0L; var left = false
        detectDragGestures({ o -> mode = if (o.y < size.height * .1f || o.y > size.height * .92f) 9 else 0; sum = Offset.Zero; left = o.x < size.width / 2; from = st.position },
            { if (mode == 1) drag?.let { act.seek(it) }; drag = null; poke++ }, { drag = null }) { ch, d ->
            sum += d
            if (mode == 0 && (abs(sum.x) > 24 || abs(sum.y) > 24)) {
                mode = if (abs(sum.x) > abs(sum.y)) 1 else if (left) 2 else 3
                base = when (mode) { 2 -> a?.window?.attributes?.screenBrightness?.takeIf { it >= 0 } ?: runCatching { android.provider.Settings.System.getInt(c.contentResolver, android.provider.Settings.System.SCREEN_BRIGHTNESS) / 255f }.getOrDefault(.5f); 3 -> am.getStreamVolume(AudioManager.STREAM_MUSIC).toFloat() / am.getStreamMaxVolume(AudioManager.STREAM_MUSIC); else -> 0f }
                sum = Offset.Zero
            }
            when (mode) {
                1 -> { val t = (from + (sum.x / size.width * 120_000)).toLong().coerceIn(0, st.duration.coerceAtLeast(0)); drag = t; hud = Hud(if (sum.x < 0) Icons.Rounded.Replay10 else Icons.Rounded.Forward10, clock(t) + "  " + (if (t >= from) "+" else "−") + clock(abs(t - from))) }
                2 -> { val v = (base - sum.y / size.height * 1.3f).coerceIn(.01f, 1f); a?.window?.let { w -> w.attributes = w.attributes.apply { screenBrightness = v } }; hud = Hud(Icons.Rounded.BrightnessMedium, "%" + (v * 100).roundToInt(), v) }
                3 -> { val v = (base - sum.y / size.height * 1.3f).coerceIn(0f, 1f); runCatching { am.setStreamVolume(AudioManager.STREAM_MUSIC, (v * am.getStreamMaxVolume(AudioManager.STREAM_MUSIC)).roundToInt(), 0) }; hud = Hud(Icons.AutoMirrored.Rounded.VolumeUp, "%" + (v * 100).roundToInt(), v) }
            }
            ch.consume()
        }
    }
    Box(Modifier.fillMaxSize().then(keys).then(touch).then(if (tv) Modifier.focusRequester(root).focusable() else Modifier)) {
        if (st.loading && !st.error) CircularProgressIndicator(Modifier.align(Alignment.Center).size(54.dp), color = Color.White, strokeWidth = 3.dp)
        AnimatedVisibility(show && !locked, enter = fadeIn(), exit = fadeOut()) {
            Box(Modifier.fillMaxSize()) {
                Box(Modifier.fillMaxWidth().height(120.dp).background(Brush.verticalGradient(listOf(Color(0xC4000000), Color.Transparent))))
                Box(Modifier.align(Alignment.BottomCenter).fillMaxWidth().height(180.dp).background(Brush.verticalGradient(listOf(Color.Transparent, Color(0xE0000000)))))
                Row(Modifier.fillMaxWidth().then(if (tv) Modifier.padding(start = 40.dp, end = 34.dp, top = 24.dp) else Modifier.windowInsetsPadding(WindowInsets.displayCutout).padding(6.dp)), verticalAlignment = Alignment.CenterVertically) {
                    if (!tv) Ic(Icons.AutoMirrored.Rounded.ArrowBack, stringResource(R.string.back), act.back, Color.White)
                    Text(st.name.substringBeforeLast('.'), Modifier.weight(1f).padding(horizontal = 8.dp), color = Color.White, fontSize = if (tv) 22.sp else 18.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    if (narrow && !st.error) { Ic(Icons.Rounded.Lock, stringResource(R.string.lock_screen), { locked = true; show = false }, Color.White); Ic(Icons.Rounded.ScreenRotation, stringResource(R.string.rotate), act.rotate, Color.White) }
                    act.play?.let { Ic(Icons.AutoMirrored.Rounded.OpenInNew, stringResource(R.string.open_in_play), it, Color.White) }
                }
                if (!tv && !st.error && !st.ended && !st.loading) Row(Modifier.align(Alignment.Center), horizontalArrangement = Arrangement.spacedBy(30.dp), verticalAlignment = Alignment.CenterVertically) {
                    Round(Icons.Rounded.Replay10, R.string.back_10) { step(-10_000) }; BigPlay(st.playing, 74.dp) { act.toggle(); poke++ }; Round(Icons.Rounded.Forward10, R.string.forward_10) { step(10_000) }
                }
                if (!st.error) Column(Modifier.align(Alignment.BottomCenter).fillMaxWidth().then(if (tv) Modifier.padding(start = 40.dp, end = 40.dp, bottom = 26.dp) else Modifier.windowInsetsPadding(WindowInsets.displayCutout).padding(start = if (narrow) 10.dp else 16.dp, end = if (narrow) 10.dp else 16.dp, bottom = 10.dp))) {
                    if (st.duration > 0) { val pos = drag ?: target ?: st.position
                        Row(verticalAlignment = Alignment.CenterVertically) { Text(clock(pos), color = Color.White, fontSize = 14.sp); Seek((pos.toFloat() / st.duration).coerceIn(0f, 1f), { drag = (it * st.duration).toLong(); poke++ }, Modifier.weight(1f).padding(horizontal = 12.dp), Color(0x66FFFFFF)) { drag?.let { act.seek(it) }; drag = null }; Text(clock(st.duration), color = Color.White, fontSize = 14.sp) }
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        if (tv) Box(Modifier.focusRequester(playBtn).focusGroup()) { Ic(if (st.playing) Icons.Rounded.Pause else Icons.Rounded.PlayArrow, stringResource(if (st.playing) R.string.pause else R.string.play), act.toggle, Color.White) }
                        if (st.names.size > 1) { Ic(Icons.Rounded.SkipPrevious, stringResource(R.string.previous), { act.go(-1) }, Color.White, st.index > 0); Ic(Icons.Rounded.SkipNext, stringResource(R.string.next), { act.go(1) }, Color.White, st.index < st.names.lastIndex); Ic(Icons.Rounded.VideoLibrary, stringResource(R.string.queue), { sheet = Sheet.LIST }, Color.White) }
                        if (!tv && !narrow) Ic(Icons.Rounded.Lock, stringResource(R.string.lock_screen), { locked = true; show = false }, Color.White)
                        Spacer(Modifier.weight(1f))
                        if (st.subs.isNotEmpty()) Ic(Icons.Rounded.Subtitles, stringResource(R.string.subtitles), { sheet = Sheet.SUBS }, if (st.subs.any { it.on }) ak.blueText else Color.White)
                        if (st.audio.size > 1) Ic(Icons.Rounded.Audiotrack, stringResource(R.string.audio_track), { sheet = Sheet.AUDIO }, Color.White)
                        Ic(Icons.Rounded.Speed, stringResource(R.string.speed), { sheet = Sheet.SPEED }, if (st.speed != 1f) ak.blueText else Color.White)
                        Ic(Icons.Rounded.AspectRatio, stringResource(R.string.picture_size), { sheet = Sheet.FIT }, if (st.fit != 0) ak.blueText else Color.White)
                        if (!tv && !narrow) Ic(Icons.Rounded.ScreenRotation, stringResource(R.string.rotate), act.rotate, Color.White)
                    }
                }
            }
        }
        if (locked) AnimatedVisibility(show, Modifier.align(Alignment.CenterStart).padding(start = 26.dp), enter = fadeIn(), exit = fadeOut()) { Pill(Icons.Rounded.LockOpen, stringResource(R.string.unlock_screen)) { locked = false; show = true; poke++ } }
        st.resumed?.let { at -> if (!locked && sheet == null && !st.error) Box(Modifier.align(Alignment.BottomStart).padding(start = if (tv) 40.dp else 20.dp, bottom = if (tv) 130.dp else 112.dp)) { Pill(Icons.Rounded.Replay, stringResource(R.string.resumed_at, clock(at)) + "  •  " + stringResource(R.string.from_start)) { act.seek(0) } } }
        hud?.let { h -> Column(Modifier.align(Alignment.TopCenter).padding(top = 60.dp).clip(RoundedCornerShape(16.dp)).background(Color(0xCC0B101B)).padding(horizontal = 20.dp, vertical = 12.dp), horizontalAlignment = Alignment.CenterHorizontally) { Row(verticalAlignment = Alignment.CenterVertically) { Icon(h.icon, null, Modifier.size(24.dp), tint = Color.White); Text(h.text, Modifier.padding(start = 12.dp), color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.SemiBold) }; if (h.level >= 0) Bar(h.level, Modifier.padding(top = 10.dp).width(150.dp), 4.dp) } }
        if (st.error) Failed(st, act, Modifier.align(Alignment.Center))
        else if (st.ended && sheet == null) Box(Modifier.align(Alignment.Center)) { Pill(Icons.Rounded.Replay, stringResource(R.string.watch_again)) { act.toggle() } }
        sheet?.let { s -> Side(st, act, s) { sheet = null; poke++ } }
    }
}

@Composable
private fun Pill(icon: ImageVector, text: String, onClick: () -> Unit) = Row(Modifier.clip(CircleShape).background(Color(0xCC0E1626)).tvRing(CircleShape).clickable(onClick = onClick).padding(horizontal = 18.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) { Icon(icon, null, Modifier.size(20.dp), tint = ak.blueText); Text(text, Modifier.padding(start = 10.dp), color = Color.White, fontSize = 15.sp) }

@Composable
private fun Failed(st: PlayState, act: PlayAct, modifier: Modifier) = Column(modifier.padding(24.dp).widthIn(max = 460.dp).clip(RoundedCornerShape(16.dp)).background(Color(0xE60E121C)).padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
    Icon(Icons.Rounded.BrokenImage, null, Modifier.size(38.dp), tint = Danger); Text(stringResource(R.string.cannot_play), Modifier.padding(top = 12.dp), color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.SemiBold)
    Text(stringResource(if (act.play != null) R.string.cannot_play_try else R.string.cannot_play_sub), Modifier.padding(top = 6.dp, bottom = 16.dp), color = ak.dim, fontSize = 15.sp, lineHeight = 21.sp)
    // Kumandada seçim bu düğmede başlar.
    val f = remember { FocusRequester() }; val tv = LocalTv.current
    LaunchedEffect(Unit) { if (tv) repeat(10) { delay(80); if (runCatching { f.requestFocus() }.getOrDefault(false)) return@LaunchedEffect } }
    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) { if (act.play != null) MainBtn(stringResource(R.string.open_in_play), act.play, Modifier.focusRequester(f)) else MainBtn(stringResource(R.string.try_again), act.retry, Modifier.focusRequester(f)); if (st.index < st.names.lastIndex) TextBtn(stringResource(R.string.next), { act.go(1) }) else TextBtn(stringResource(R.string.back), act.back) }
}

/** Yatayda sağdan, dikeyde alttan açılan bölüm. */
@Composable
private fun BoxScope.Side(st: PlayState, act: PlayAct, s: Sheet, onClose: () -> Unit) {
    val conf = LocalConfiguration.current; val wide = conf.screenWidthDp > conf.screenHeightDp
    Box(Modifier.fillMaxSize().background(Color(0x55000000)).pointerInput(Unit) { detectTapGestures { onClose() } })
    val f = remember { FocusRequester() }; val tv = LocalTv.current
    LaunchedEffect(Unit) { if (tv) repeat(10) { delay(60); if (runCatching { f.requestFocus() }.getOrDefault(false)) return@LaunchedEffect } }
    @Composable fun row(text: String, on: Boolean, first: Boolean, onClick: () -> Unit) = Row(Modifier.fillMaxWidth().then(if (first) Modifier.focusRequester(f) else Modifier).clip(RoundedCornerShape(12.dp)).selectable(on, role = Role.RadioButton, onClick = onClick).heightIn(min = 50.dp).padding(horizontal = 12.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(22.dp)) { if (on) Icon(Icons.Rounded.Check, null, tint = ak.blueText) }; Text(text, Modifier.padding(start = 12.dp), color = if (on) ak.blueText else Color.White, fontSize = 16.sp, fontWeight = if (on) FontWeight.SemiBold else FontWeight.Normal, maxLines = 2, overflow = TextOverflow.Ellipsis)
    }
    Column(Modifier.then(if (wide) Modifier.align(Alignment.CenterEnd).fillMaxHeight().width(376.dp) else Modifier.align(Alignment.BottomCenter).fillMaxWidth().heightIn(max = (conf.screenHeightDp * .66f).dp)).background(Color(0xF20B0F18)).pointerInput(Unit) { detectTapGestures { } }.focusGroup().padding(start = 10.dp, end = 10.dp, top = 18.dp, bottom = 10.dp)) {
        Text(stringResource(when (s) { Sheet.SUBS -> R.string.subtitles; Sheet.AUDIO -> R.string.audio_track; Sheet.SPEED -> R.string.speed; Sheet.FIT -> R.string.picture_size; Sheet.LIST -> R.string.queue }), Modifier.padding(start = 14.dp, bottom = 10.dp), color = Color.White, fontSize = 19.sp, fontWeight = FontWeight.SemiBold)
        if (s == Sheet.LIST) LazyColumn(state = rememberLazyListState((st.index - 2).coerceAtLeast(0))) { itemsIndexed(st.names) { i, n -> row("${i + 1}. " + n.substringBeforeLast('.'), i == st.index, i == st.index) { act.jump(i); onClose() } } }
        else Column(Modifier.verticalScroll(rememberScrollState())) { when (s) {
            Sheet.SUBS -> { row(stringResource(R.string.off), st.subs.none { it.on }, true) { act.sub(null); onClose() }; st.subs.forEach { t -> row(t.name, t.on, false) { act.sub(t); onClose() } } }
            Sheet.AUDIO -> st.audio.forEachIndexed { i, t -> row(t.name, t.on, i == 0) { act.audio(t); onClose() } }
            Sheet.SPEED -> listOf(.5f, .75f, 1f, 1.25f, 1.5f, 1.75f, 2f).forEach { r -> row(if (r == 1f) stringResource(R.string.normal) else java.text.NumberFormat.getInstance(conf.locales[0]).format(r) + "x", st.speed == r, st.speed == r) { act.speed(r); onClose() } }
            else -> listOf(R.string.fit, R.string.fill, R.string.stretch).forEachIndexed { i, n -> row(stringResource(n), st.fit == i, st.fit == i) { act.fit(i); onClose() } }
        } }
    }
}

/** Ses dosyası: kapak, ad, ilerleme ve büyük düğmeler. */
@Composable
fun AudioControls(st: PlayState, act: PlayAct) {
    var drag by remember { mutableStateOf<Float?>(null) }; var list by remember { mutableStateOf(false) }; var speed by remember { mutableStateOf(false) }
    val conf = LocalConfiguration.current; val tv = LocalTv.current; val wide = tv || conf.screenWidthDp > conf.screenHeightDp
    val f = remember { FocusRequester() }
    LaunchedEffect(Unit) { if (tv) repeat(10) { delay(60); if (runCatching { f.requestFocus() }.getOrDefault(false)) return@LaunchedEffect } }
    BackHandler(list || speed) { list = false; speed = false }
    val art: @Composable (Modifier) -> Unit = { m -> Box(m.clip(RoundedCornerShape(20.dp)).background(ak.cardHi), contentAlignment = Alignment.Center) { val b = st.cover; if (b != null) Image(b.asImageBitmap(), null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop) else Icon(Icons.Rounded.MusicNote, null, Modifier.size(104.dp), tint = Color(0xFF17A9E6)) } }
    val body: @Composable ColumnScope.() -> Unit = {
        Text(st.name.substringBeforeLast('.'), color = ak.text, fontSize = 22.sp, lineHeight = 28.sp, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
        Text(st.artist.ifEmpty { st.name.substringAfterLast('.', "").uppercase() }, Modifier.padding(top = 4.dp, bottom = 12.dp), color = ak.dim, fontSize = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Seek(drag ?: if (st.duration > 0) (st.position.toFloat() / st.duration).coerceIn(0f, 1f) else 0f, { drag = it }, Modifier.fillMaxWidth()) { drag?.let { act.seek((it * st.duration).toLong()) }; drag = null }
        Row { Text(clock(drag?.let { (it * st.duration).toLong() } ?: st.position), Modifier.weight(1f), color = ak.dim, fontSize = 14.sp); Text(clock(st.duration), color = ak.dim, fontSize = 14.sp) }
        Row(Modifier.fillMaxWidth().padding(top = 10.dp), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            Ic(Icons.Rounded.Replay10, stringResource(R.string.back_10), { act.seek((st.position - 10_000).coerceAtLeast(0)) }); Ic(Icons.Rounded.SkipPrevious, stringResource(R.string.previous), { act.go(-1) }, enabled = st.index > 0)
            BigPlay(st.playing, 70.dp, Modifier.focusRequester(f)) { act.toggle() }
            Ic(Icons.Rounded.SkipNext, stringResource(R.string.next), { act.go(1) }, enabled = st.index < st.names.lastIndex); Ic(Icons.Rounded.Forward10, stringResource(R.string.forward_10), { act.seek((st.position + 10_000).coerceAtMost(st.duration)) })
        }
        Row(Modifier.fillMaxWidth().padding(top = 8.dp), horizontalArrangement = Arrangement.SpaceEvenly) {
            if (st.names.size > 1) Ic(Icons.Rounded.LibraryMusic, stringResource(R.string.queue), { list = true }, ak.dim)
            Ic(Icons.Rounded.Speed, stringResource(R.string.speed), { speed = true }, if (st.speed != 1f) ak.blueText else ak.dim)
            act.play?.let { Ic(Icons.AutoMirrored.Rounded.OpenInNew, stringResource(R.string.open_in_play), it, ak.dim) }
        }
    }
    Box(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(Color(0xFF0C2352), ak.bg), endY = 1100f))) {
        Column(Modifier.fillMaxSize()) {
            TopBar(stringResource(R.string.now_playing), act.back)
            if (wide) Row(Modifier.weight(1f).padding(horizontal = 40.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) { art(Modifier.fillMaxHeight(.86f).aspectRatio(1f)); Column(Modifier.weight(1f).padding(start = 40.dp), content = body) }
            else Column(Modifier.weight(1f).padding(horizontal = 28.dp)) { Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) { art(Modifier.fillMaxWidth().aspectRatio(1f, false)) }; Spacer(Modifier.height(16.dp)); body(); Spacer(Modifier.navigationBarsPadding().height(16.dp)) }
        }
        if (st.error) Failed(st, act, Modifier.align(Alignment.Center))
        if (list) Side(st, act, Sheet.LIST) { list = false }; if (speed) Side(st, act, Sheet.SPEED) { speed = false }
    }
}
