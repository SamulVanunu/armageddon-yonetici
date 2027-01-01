package com.armageddon.yonetici.ui

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.pm.ActivityInfo
import android.media.AudioManager
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import android.content.ClipData
import android.net.Uri
import android.provider.OpenableColumns
import android.os.SystemClock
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
import androidx.compose.foundation.selection.toggleable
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
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.Forward10
import androidx.compose.material.icons.rounded.LibraryMusic
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.LockOpen
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Replay
import androidx.compose.material.icons.rounded.Replay10
import androidx.compose.material.icons.rounded.Repeat
import androidx.compose.material.icons.rounded.Timer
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
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.font.FontFamily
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
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.TrackSelectionOverride
import androidx.media3.common.Tracks
import androidx.media3.common.VideoSize
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.CaptionStyleCompat
import androidx.media3.ui.PlayerView
import com.armageddon.yonetici.R
import com.armageddon.yonetici.data.ARMAGEDDON_PLAY
import com.armageddon.yonetici.data.Kind
import com.armageddon.yonetici.data.kindOf
import com.armageddon.yonetici.data.mimeOf
import com.armageddon.yonetici.data.PlayerOptions
import com.armageddon.yonetici.data.readPlayerSubtitle
import com.armageddon.yonetici.data.shiftPlayerSubtitle
import com.armageddon.yonetici.data.validatePlayerSubtitleText
import com.armageddon.yonetici.data.playerSeekTarget
import com.armageddon.yonetici.data.MAX_PLAYER_SUBTITLE_OFFSET_MS
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import java.io.File
import java.util.Locale
import java.util.UUID
import kotlin.math.abs
import kotlin.math.roundToInt

fun clock(ms: Long): String { val t = (ms / 1000).coerceAtLeast(0); return if (t >= 3600) "%d:%02d:%02d".format(t / 3600, t / 60 % 60, t % 60) else "%d:%02d".format(t / 60, t % 60) }

/** Dosyayı Armageddon Play'de açar. Play kuruluysa kaldığın yer ve altyazı da bulunsun diye medya dizinindeki adres verilir. */
fun openInPlay(c: Context, path: String): Boolean = try {
    val files = android.provider.MediaStore.Files.getContentUri("external")
    val media = runCatching { c.contentResolver.query(files, arrayOf("_id"), "_data=?", arrayOf(path), null)?.use { if (it.moveToFirst()) it.getLong(0) else null } }.getOrNull()
    val uri = if (media != null && kindOf(path) == Kind.VIDEO) android.content.ContentUris.withAppendedId(android.provider.MediaStore.Video.Media.EXTERNAL_CONTENT_URI, media) else uriOf(c, path)
    c.startActivity(playerExternalIntent(uri, path).setPackage(ARMAGEDDON_PLAY).apply { if (Bio.activity(c) == null) addFlags(Intent.FLAG_ACTIVITY_NEW_TASK) }); true
} catch (e: Exception) { false }

/** A local ordinary file may be handed to an explicitly selected viewer, using only read permission. */
internal fun playerExternalIntent(uri: Uri, path: String) = Intent(Intent.ACTION_VIEW)
    .setDataAndType(uri, mimeOf(path).takeIf { it.startsWith("video/") || it.startsWith("audio/") }
        ?: if (kindOf(path) == Kind.AUDIO) "audio/*" else "video/*")
    .apply { clipData = ClipData.newRawUri(null, uri); addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION) }

internal fun openPlayerExternally(c: Context, path: String): Boolean = try {
    val intent = playerExternalIntent(uriOf(c, path), path)
    if (c.packageManager.queryIntentActivities(intent, 0).isEmpty()) false
    else {
        val chooser = Intent.createChooser(intent, c.getString(R.string.open_with)).apply {
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            if (Bio.activity(c) == null) addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            clipData = intent.clipData
        }
        c.startActivity(chooser); true
    }
} catch (_: Exception) { false }

enum class Sheet { SUBS, AUDIO, SPEED, FIT, LIST, MORE, GESTURES, SEEK_INTERVAL, CAPTION_STYLE, REPEAT, SLEEP }
private data class UserSubtitle(val name: String, val ext: String, val text: String)
private class Hud(val icon: ImageVector, val text: String, val level: Float = -1f)
data class Trk(val name: String, val on: Boolean, val group: Tracks.Group, val index: Int)

/** Ekranın oynatıcıdan bildiği her şey; test görüntüleri de bununla çizilir. */
@Stable
class PlayState {
    var name by mutableStateOf(""); var audioOnly by mutableStateOf(false)
    var playing by mutableStateOf(false); var loading by mutableStateOf(true); var ended by mutableStateOf(false); var error by mutableStateOf(false)
    var position by mutableLongStateOf(0L); var duration by mutableLongStateOf(0L); var buffered by mutableLongStateOf(0L)
    var index by mutableIntStateOf(0); var names by mutableStateOf<List<String>>(emptyList())
    var subs by mutableStateOf<List<Trk>>(emptyList()); var audio by mutableStateOf<List<Trk>>(emptyList())
    var speed by mutableFloatStateOf(1f); var fit by mutableIntStateOf(0); var portrait by mutableStateOf(false)
    var resumed by mutableStateOf<Long?>(null); var cover by mutableStateOf<android.graphics.Bitmap?>(null); var artist by mutableStateOf("")
    var errorCode by mutableStateOf<String?>(null)
    var locked by mutableStateOf(false)
    var options by mutableStateOf(PlayerOptions())
    var repeatMode by mutableIntStateOf(Player.REPEAT_MODE_OFF)
    var sleepUntil by mutableLongStateOf(0L)
    var sleepRemaining by mutableLongStateOf(0L)
    var subtitleBusy by mutableStateOf(false)
    var subtitleName by mutableStateOf<String?>(null)
    var subtitleCanDelay by mutableStateOf(false)
    var subtitleOffset by mutableLongStateOf(0L)
}
class PlayAct(val toggle: () -> Unit, val seek: (Long) -> Unit, val go: (Int) -> Unit, val jump: (Int) -> Unit, val speed: (Float) -> Unit, val fit: (Int) -> Unit, val sub: (Trk?) -> Unit, val audio: (Trk) -> Unit, val retry: () -> Unit, val back: () -> Unit, val rotate: () -> Unit, val play: (() -> Unit)?,
    val external: (() -> Unit)? = null, val pickSubtitle: (() -> Unit)? = null, val delaySubtitle: ((Long) -> Unit)? = null,
    val saveOptions: (PlayerOptions) -> Unit = {}, val repeat: (Int) -> Unit = {}, val sleep: (Int) -> Unit = {})

@OptIn(UnstableApi::class)
@Composable
fun PlayerScreen(vm: Vm, s: Screen.Player) {
    val c = LocalContext.current; val a = remember { Bio.activity(c) }
    val tv = LocalTv.current; val watch = vm.app.watch
    val st = remember(s.paths, s.secure, s.index, s.fromCategory) { PlayState().apply { index = s.index; names = s.paths.map { File(it).name }; name = names[s.index]; audioOnly = kindOf(name) == Kind.AUDIO; options = PlayerOptions.load(c) } }
    val player = remember(st) { ExoPlayer.Builder(c, DefaultRenderersFactory(c).setEnableDecoderFallback(true)).setAudioAttributes(androidx.media3.common.AudioAttributes.DEFAULT, true).setHandleAudioBecomingNoisy(true).build() }
    val scope = rememberCoroutineScope()
    val subtitleDir = remember(player) { File(c.cacheDir, "player_subtitles/" + UUID.randomUUID()) }
    // Session-only copies of explicitly chosen subtitles. Never save paths or content in preferences.
    val manual = remember(player) { mutableMapOf<Int, Pair<UserSubtitle, Long>>() }
    val manualFiles = remember(player) { mutableMapOf<Int, File>() }
    var baseItems by remember(player) { mutableStateOf<List<MediaItem>>(emptyList()) }
    // Only the active video needs a sidecar scan. A category may contain thousands
    // of files from many directories; never inspect all those folders on tap.
    val autoPrepared = remember(player) { mutableSetOf<Int>() }
    var subtitleJob by remember(player) { mutableStateOf<Job?>(null) }
    var pendingLabel by remember(player) { mutableStateOf<String?>(null) }
    var pickerIndex by remember(player) { mutableIntStateOf(-1) }
    fun showManual(i: Int) {
        val m = manual[i]; st.subtitleName = m?.first?.name; st.subtitleOffset = m?.second ?: 0L
        st.subtitleCanDelay = m?.first?.ext?.let { it in listOf("srt", "vtt") } == true
    }
    fun setManual(i: Int, source: suspend () -> UserSubtitle, offset: Long) {
        if (s.secure || st.locked || st.audioOnly || i != st.index || i !in baseItems.indices || st.subtitleBusy) return
        val d = offset.coerceIn(-MAX_PLAYER_SUBTITLE_OFFSET_MS, MAX_PLAYER_SUBTITLE_OFFSET_MS)
        st.subtitleBusy = true
        val retainedChars = manual.filterKeys { it != i }.values.sumOf { it.first.text.length.toLong() }
        subtitleJob = scope.launch {
            var temp: File? = null
            var installed = false
            try {
                val (sub, out) = withContext(Dispatchers.IO) {
                    val sub = source()
                    require(retainedChars + sub.text.length <= 16_000_000L) { "subtitle session too large" }
                    currentCoroutineContext().ensureActive()
                    val written = if (sub.ext in listOf("srt", "vtt")) shiftPlayerSubtitle(sub.text, sub.ext, d) else sub.text.also { validatePlayerSubtitleText(it) }
                    check(subtitleDir.isDirectory || subtitleDir.mkdirs())
                    val out = File(subtitleDir, UUID.randomUUID().toString() + "." + sub.ext)
                    temp = out; out.writeText(written)
                    currentCoroutineContext().ensureActive()
                    sub to out
                }
                if (st.index != i || st.locked) return@launch
                val label = c.getString(R.string.player_subtitle_label, sub.name)
                val config = MediaItem.SubtitleConfiguration.Builder(Uri.fromFile(out))
                    .setMimeType(when (sub.ext) { "vtt" -> MimeTypes.TEXT_VTT; "ass", "ssa" -> MimeTypes.TEXT_SSA; else -> MimeTypes.APPLICATION_SUBRIP })
                    .setLabel(label).setSelectionFlags(C.SELECTION_FLAG_DEFAULT).build()
                val original = baseItems[i]
                val item = original.buildUpon().setSubtitleConfigurations(listOf(config) + original.localConfiguration?.subtitleConfigurations.orEmpty()).build()
                val was = player.playWhenReady
                val at = player.currentPosition
                pendingLabel = label
                player.trackSelectionParameters = player.trackSelectionParameters.buildUpon().clearOverridesOfType(C.TRACK_TYPE_TEXT)
                    .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, false).build()
                player.replaceMediaItem(i, item)
                manual[i] = sub to d; showManual(i)
                manualFiles.put(i, out)?.delete(); installed = true
                player.seekTo(i, at)
                player.playWhenReady = was
            } catch (e: CancellationException) { throw e }
            catch (_: Exception) { vm.ops.say(vm.app.loc.getString(R.string.player_subtitle_failed)) }
            finally { if (!installed) { temp?.delete(); subtitleDir.delete() }; st.subtitleBusy = false }
        }
    }
    val subtitlePicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        val i = pickerIndex; pickerIndex = -1
        if (uri != null && !s.secure && !st.locked && i == st.index) setManual(i, {
            val name = c.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
                ?.use { if (it.moveToFirst()) it.getString(0) else null } ?: error("missing subtitle name")
            val ext = name.substringAfterLast('.', "").lowercase(Locale.ROOT)
            require(ext in listOf("srt", "vtt", "ass", "ssa"))
            val bytes = c.contentResolver.openInputStream(uri)?.use { readPlayerSubtitle(it) } ?: error("cannot read subtitle")
            UserSubtitle(name.take(120), ext, decodeText(bytes))
        }, 0L)
    }
    fun isVideo(i: Int) = kindOf(s.paths[i]) == Kind.VIDEO
    val saved: (Int) -> Long = { i -> if (s.secure || !isVideo(i)) 0 else watch.get(s.paths[i])?.position ?: 0 }
    val save = { if (!s.secure && isVideo(st.index) && player.duration > 0) watch.save(s.paths[st.index], player.currentPosition, player.duration) }
    var restart by remember(player) { mutableIntStateOf(0) }
    var dimensionsKnown by remember(player) { mutableStateOf(false) }
    var videoSelected by remember(player) { mutableStateOf(false) }
    var firstFrame by remember(player) { mutableStateOf(false) }
    var compatibilitySurface by remember(player) { mutableStateOf(false) }
    fun fail(code: String) {
        st.errorCode = code; st.error = true; st.loading = false
    }
    val uiLocale = LocalConfiguration.current.locales[0]
    LaunchedEffect(player, restart) {
        fun tracks(type: Int): List<Trk> = player.currentTracks.groups.filter { it.type == type && it.isSupported }.flatMap { g -> List(g.length) { i -> val f = g.getTrackFormat(i)
            val lang = f.language?.takeIf { it != "und" }?.let { l -> java.util.Locale.forLanguageTag(l).let { it.getDisplayLanguage(uiLocale) }.replaceFirstChar { it.uppercase() } }
            Trk(listOfNotNull(lang, f.label?.takeIf { it != lang }).joinToString(" • ").ifEmpty { "${i + 1}" }, g.isTrackSelected(i), g, i) } }
        val listener = object : Player.Listener {
            override fun onEvents(p: Player, e: Player.Events) { st.playing = p.isPlaying; st.loading = p.playbackState == Player.STATE_BUFFERING; st.ended = p.playbackState == Player.STATE_ENDED; st.duration = p.duration.coerceAtLeast(0); st.position = p.currentPosition; st.buffered = p.bufferedPosition.coerceAtLeast(0L); st.speed = p.playbackParameters.speed }
            override fun onMediaItemTransition(m: MediaItem?, reason: Int) {
                val before = st.index
                st.index = player.currentMediaItemIndex.coerceIn(s.paths.indices); st.name = st.names[st.index]; st.audioOnly = !isVideo(st.index); st.error = false; st.errorCode = null; st.resumed = null; st.buffered = 0L
                if (before != st.index) { firstFrame = false; dimensionsKnown = false; st.cover = null; st.artist = ""; pendingLabel = manual[st.index]?.first?.let { c.getString(R.string.player_subtitle_label, it.name) }; showManual(st.index) }
                if (before != st.index && reason != Player.MEDIA_ITEM_TRANSITION_REASON_PLAYLIST_CHANGED) saved(st.index).let { if (it > 0) { player.seekTo(it); st.resumed = it } }
            }
            override fun onTracksChanged(t: Tracks) {
                st.subs = tracks(C.TRACK_TYPE_TEXT); st.audio = tracks(C.TRACK_TYPE_AUDIO)
                videoSelected = t.isTypeSelected(C.TRACK_TYPE_VIDEO)
                if (!st.audioOnly && t.groups.any { it.type == C.TRACK_TYPE_VIDEO } && !videoSelected &&
                    t.groups.filter { it.type == C.TRACK_TYPE_VIDEO }.none { it.isSupported }) {
                    player.pause()
                    fail("ERROR_CODE_DECODING_FORMAT_UNSUPPORTED")
                }
                val label = pendingLabel
                if (label != null) st.subs.firstOrNull { it.group.getTrackFormat(it.index).label == label }?.let { selected ->
                    pendingLabel = null
                    player.trackSelectionParameters = player.trackSelectionParameters.buildUpon().setTrackTypeDisabled(C.TRACK_TYPE_TEXT, false)
                        .setOverrideForType(TrackSelectionOverride(selected.group.mediaTrackGroup, selected.index)).build()
                }
            }
            override fun onVideoSizeChanged(v: VideoSize) { if (v.width > 0 && v.height > 0) { st.portrait = v.height > v.width * v.pixelWidthHeightRatio; dimensionsKnown = true } }
            override fun onMediaMetadataChanged(m: androidx.media3.common.MediaMetadata) { st.artist = listOfNotNull(m.artist?.toString(), m.albumTitle?.toString()).joinToString(" • "); st.cover = m.artworkData?.let { runCatching { android.graphics.BitmapFactory.decodeByteArray(it, 0, it.size) }.getOrNull() } }
            override fun onRenderedFirstFrame() { firstFrame = true }
            override fun onPlayerError(e: PlaybackException) { fail(e.errorCodeName) }
        }
        player.addListener(listener)
        try {
            st.loading = true
            if (baseItems.isEmpty()) {
                val index = st.index
                val l = withContext(Dispatchers.IO) {
                    val context = currentCoroutineContext()
                    preparePlayerQueue(s.paths, index, !s.secure && !s.fromCategory) { path, discover ->
                        context.ensureActive()
                        mediaItem(c, path, discover)
                    }
                }
                val at = saved(index)
                if (s.secure || !s.fromCategory) autoPrepared.add(index)
                player.setMediaItems(l, index, at)
                baseItems = l
                if (at > 0) st.resumed = at
            }
            player.prepare(); player.playWhenReady = true
            var n = 0
            while (true) { delay(250); st.position = player.currentPosition; st.buffered = player.bufferedPosition.coerceAtLeast(0L); if (++n % 20 == 0 && player.isPlaying) save() }
        } catch (e: CancellationException) { throw e }
        catch (e: Exception) { fail(if (e is java.io.IOException || e is SecurityException) "ERROR_CODE_IO_FILE_NOT_FOUND_OR_DENIED" else "ERROR_CODE_LOCAL_PREPARATION_FAILED") }
        finally { player.removeListener(listener) }
    }
    // Enrich a newly selected video only when it becomes current; this does not
    // delay first playback or read unrelated subtitle files. Never replace an item
    // after the user moves on, while a manual subtitle is being installed, or in
    // a secure session. The un-enriched media item stays playable on failure.
    LaunchedEffect(player, st.index, baseItems.isNotEmpty(), st.subtitleBusy, st.error, restart) {
        val i = st.index
        if (s.secure || st.error || st.subtitleBusy || i !in baseItems.indices ||
            i in autoPrepared || !isVideo(i) || manual.containsKey(i)) return@LaunchedEffect
        val enriched = try {
            withContext(Dispatchers.IO) { mediaItem(c, s.paths[i], true) }
        } catch (e: CancellationException) { throw e }
        catch (_: Exception) { null }
        currentCoroutineContext().ensureActive()
        if (st.index != i || player.currentMediaItemIndex != i || st.error ||
            player.playbackState == Player.STATE_ENDED ||
            st.subtitleBusy || manual.containsKey(i)) return@LaunchedEffect
        autoPrepared.add(i)
        if (enriched == null || enriched.localConfiguration?.subtitleConfigurations.isNullOrEmpty()) return@LaunchedEffect
        val position = player.currentPosition
        val wasPlaying = player.playWhenReady
        // A failure to attach an optional sidecar must not close the player.
        try {
            player.replaceMediaItem(i, enriched)
            baseItems = baseItems.toMutableList().also { it[i] = enriched }
            player.seekTo(i, position)
            player.playWhenReady = wasPlaying
        } catch (_: Exception) {
            // The ordinary URI remains usable; manual subtitle selection is still available.
        }
    }
    // Detect the specific case where audio/clock runs but the selected video surface never receives a frame.
    LaunchedEffect(player, st.index, st.playing, videoSelected, firstFrame, st.error) {
        if (!st.audioOnly && st.playing && videoSelected && !firstFrame && !st.error) {
            delay(12_000)
            if (st.playing && videoSelected && !firstFrame && !st.error) {
                player.pause()
                fail("ERROR_CODE_VIDEO_FRAME_NOT_RENDERED")
            }
        }
    }
    LaunchedEffect(st.resumed) { if (st.resumed != null) { delay(8000); st.resumed = null } }
    val owner = LocalLifecycleOwner.current
    DisposableEffect(owner, player) {
        val o = LifecycleEventObserver { _, e -> if (e == Lifecycle.Event.ON_STOP) { save(); player.pause() } }
        owner.lifecycle.addObserver(o)
        onDispose { owner.lifecycle.removeObserver(o); subtitleJob?.cancel(); save(); player.release(); subtitleDir.deleteRecursively() }
    }
    // A timer is a session choice; it pauses playback even while the controls are locked.
    LaunchedEffect(player, st.sleepUntil) {
        val deadline = st.sleepUntil
        if (deadline <= 0) { st.sleepRemaining = 0L; return@LaunchedEffect }
        while (true) {
            val remaining = deadline - SystemClock.elapsedRealtime()
            st.sleepRemaining = remaining.coerceAtLeast(0)
            if (remaining <= 0) { player.pause(); st.sleepUntil = 0L; break }
            delay(remaining.coerceAtMost(1_000L))
        }
    }
    // Video tam ekran ve yatay açılır; çıkınca telefon eski hâline döner.
    val video = !st.audioOnly
    DisposableEffect(video) {
        val w = a?.window
        if (w == null || !video) return@DisposableEffect onDispose {}
        val previousOrientation = a.requestedOrientation
        val bars = WindowCompat.getInsetsController(w, w.decorView).apply { systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE; hide(WindowInsetsCompat.Type.systemBars()) }
        onDispose { bars.show(WindowInsetsCompat.Type.systemBars()); w.attributes = w.attributes.apply { screenBrightness = -1f }; a.requestedOrientation = previousOrientation }
    }
    var turned by remember { mutableStateOf<Int?>(null) }
    LaunchedEffect(video, dimensionsKnown, st.portrait, turned) { if (!tv && video && (dimensionsKnown || turned != null)) a?.requestedOrientation = turned ?: if (st.portrait) ActivityInfo.SCREEN_ORIENTATION_SENSOR_PORTRAIT else ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE }
    val conf = LocalConfiguration.current
    fun pick(t: Trk, type: Int) { player.trackSelectionParameters = player.trackSelectionParameters.buildUpon().setTrackTypeDisabled(type, false).setOverrideForType(TrackSelectionOverride(t.group.mediaTrackGroup, t.index)).build() }
    val hasPlay = remember(s.secure) { !s.secure && c.packageManager.getLaunchIntentForPackage(ARMAGEDDON_PLAY) != null }
    val act = PlayAct(
        { if (!st.locked) { if (player.playbackState == Player.STATE_ENDED) player.seekTo(0); if (player.isPlaying) player.pause() else player.play() } },
        { if (!st.locked) { player.seekTo(it); st.position = it; st.resumed = null } },
        { d -> if (!st.locked) { save(); if (d > 0) player.seekToNextMediaItem() else player.seekToPreviousMediaItem() } },
        { if (!st.locked && it in s.paths.indices) { save(); player.seekTo(it, 0); player.play() } },
        { if (!st.locked) player.setPlaybackSpeed(it) }, { if (!st.locked) st.fit = it },
        { t -> if (!st.locked) { pendingLabel = null; if (t == null) player.trackSelectionParameters = player.trackSelectionParameters.buildUpon().setTrackTypeDisabled(C.TRACK_TYPE_TEXT, true).build() else pick(t, C.TRACK_TYPE_TEXT) } },
        { if (!st.locked) pick(it, C.TRACK_TYPE_AUDIO) },
        { if (!st.locked) {
            if (st.errorCode == "ERROR_CODE_VIDEO_FRAME_NOT_RENDERED" && !s.secure && !tv) compatibilitySurface = true
            st.error = false; st.errorCode = null; firstFrame = false
            player.stop()
            restart++
        } }, { vm.back() },
        { if (!st.locked) turned = if (conf.orientation == android.content.res.Configuration.ORIENTATION_LANDSCAPE) ActivityInfo.SCREEN_ORIENTATION_SENSOR_PORTRAIT else ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE },
        if (hasPlay) ({ if (!st.locked) { if (openInPlay(c, s.paths[st.index])) player.pause() else vm.ops.say(vm.app.loc.getString(R.string.no_app)) } }) else null,
        external = if (s.secure) null else ({ if (!st.locked) { if (openPlayerExternally(c, s.paths[st.index])) player.pause() else vm.ops.say(vm.app.loc.getString(R.string.no_app)) } }),
        pickSubtitle = if (s.secure) null else ({ if (!st.locked && !st.audioOnly && !st.subtitleBusy) { pickerIndex = st.index; runCatching { subtitlePicker.launch(arrayOf("*/*")) }.onFailure { pickerIndex = -1; vm.ops.say(vm.app.loc.getString(R.string.player_subtitle_failed)) } } }),
        delaySubtitle = if (s.secure) null else ({ offset -> manual[st.index]?.first?.takeIf { it.ext in listOf("srt", "vtt") }?.let { sub -> setManual(st.index, { sub }, offset) } }),
        saveOptions = { if (!st.locked) { st.options = it.normalized(); PlayerOptions.save(c, st.options) } },
        repeat = { if (!st.locked && it in listOf(Player.REPEAT_MODE_OFF, Player.REPEAT_MODE_ONE, Player.REPEAT_MODE_ALL)) { st.repeatMode = it; player.repeatMode = it } },
        sleep = { if (!st.locked) st.sleepUntil = if (it <= 0) 0L else SystemClock.elapsedRealtime() + it.coerceIn(1, 120) * 60_000L }
    )
    Box(Modifier.fillMaxSize().background(Color.Black)) {
        key(player, compatibilitySurface) {
            AndroidView(factory = { x ->
            val view = if (compatibilitySurface) android.view.LayoutInflater.from(x)
                .inflate(R.layout.player_texture_surface, null) as PlayerView else PlayerView(x)
            view.apply {
                setEnableComposeSurfaceSyncWorkaround(android.os.Build.VERSION.SDK_INT == 34 && !compatibilitySurface)
                this.player = player; useController = false; isFocusable = false; descendantFocusability = android.view.ViewGroup.FOCUS_BLOCK_DESCENDANTS; setShutterBackgroundColor(android.graphics.Color.BLACK)
                // Siyah kutu yerine ince siyah kenarlı beyaz yazı.
                subtitleView?.setStyle(CaptionStyleCompat(android.graphics.Color.WHITE, 0, 0, CaptionStyleCompat.EDGE_TYPE_OUTLINE, android.graphics.Color.BLACK, null))
            }
        }, modifier = Modifier.fillMaxSize(), onReset = null, onRelease = { it.player = null }, update = { v ->
            v.keepScreenOn = st.playing && video
            v.resizeMode = when (st.fit) { 1 -> AspectRatioFrameLayout.RESIZE_MODE_ZOOM; 2 -> AspectRatioFrameLayout.RESIZE_MODE_FILL; else -> AspectRatioFrameLayout.RESIZE_MODE_FIT }
            v.subtitleView?.apply {
                setApplyEmbeddedStyles(st.options.subtitleColor == -1)
                setApplyEmbeddedFontSizes(st.options.subtitleSize == 100)
                setStyle(CaptionStyleCompat(when (st.options.subtitleColor) { 1 -> android.graphics.Color.YELLOW; 2 -> android.graphics.Color.CYAN; else -> android.graphics.Color.WHITE }, 0, 0, CaptionStyleCompat.EDGE_TYPE_OUTLINE, android.graphics.Color.BLACK, null))
                setFractionalTextSize(.0533f * st.options.subtitleSize / 100f)
            }
        })
        }
        ArmageddonTheme(true) { if (st.audioOnly && !st.locked) AudioControls(st, act) else VideoControls(st, act, a) }
    }
}

// Keep playback chrome consistently dark and legible, even when a video frame is white.
// Navigation and shared app colors stay unchanged.
private val PlayerInk = Color(0xFFF3F7FD)
private val PlayerMuted = Color(0xFFB8C6D9)
private val PlayerPanelColor = Color(0xF20D1725)
private val PlayerControlColor = Color(0xF0213045)
private val PlayerOutline = Color(0xFF344861)
private val PlayerBlue = Color(0xFF1263D2)
private val PlayerAccent = Color(0xFF93C9FF)
private val PlayerSelected = Color(0xFF203B60)
private val PlayerInactive = Color(0xFF738198)

private fun Modifier.playerChrome(shape: RoundedCornerShape = RoundedCornerShape(20.dp), color: Color = PlayerPanelColor) =
    clip(shape).background(color).border(1.dp, PlayerOutline, shape)

/** İnce ilerleme çubuğu. Kumandada sağ sol tuşlarıyla da kayar. */
@kotlin.OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun PlayerSeekBar(v: Float, onV: (Float) -> Unit, modifier: Modifier = Modifier, track: Color = Color(0xFF3B4B60),
         buffered: Float = 0f, enabled: Boolean = true, onDone: () -> Unit) {
    val src = remember { MutableInteractionSource() }; val on by src.collectIsFocusedAsState(); val hold by src.collectIsDraggedAsState()
    val progressLabel = stringResource(R.string.player_progress)
    val safe = if (v.isFinite()) v.coerceIn(0f, 1f) else 0f
    val available = if (buffered.isFinite()) buffered.coerceIn(safe, 1f) else safe
    Slider(safe, onV, modifier.semantics { contentDescription = progressLabel }, enabled = enabled,
        onValueChangeFinished = onDone, interactionSource = src,
        thumb = { Box(Modifier.size(26.dp), contentAlignment = Alignment.Center) {
            Box(Modifier.size(if (on || hold) 24.dp else 16.dp).clip(CircleShape)
                .background(if (enabled) Color.White else PlayerInactive)
                .border(if (on || hold) 4.dp else 2.dp, if (enabled) PlayerBlue else PlayerInactive, CircleShape))
        } },
        track = { s -> Canvas(Modifier.fillMaxWidth().height(if (on || hold) 7.dp else 5.dp)) {
            val r = CornerRadius(size.height / 2)
            drawRoundRect(track, cornerRadius = r)
            val ready = size.width * available
            if (ready > 0) drawRoundRect(Color(0xFF647E9C), size = Size(ready, size.height), cornerRadius = r)
            val played = size.width * s.value.coerceIn(0f, 1f)
            if (played > 0) drawRoundRect(PlayerAccent, size = Size(played, size.height), cornerRadius = r)
        } })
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
private fun PlayerIcon(icon: ImageVector, label: String, onClick: () -> Unit, modifier: Modifier = Modifier,
                       selected: Boolean = false, enabled: Boolean = true) {
    IconButton(onClick, modifier.size(48.dp).tvRing(CircleShape), enabled = enabled,
        colors = IconButtonDefaults.iconButtonColors(
            containerColor = if (selected) PlayerSelected else Color.Transparent,
            contentColor = if (selected) PlayerAccent else PlayerInk, disabledContentColor = PlayerInactive)) {
        Icon(icon, label, Modifier.size(24.dp))
    }
}

@Composable
private fun BigPlay(on: Boolean, size: Dp, modifier: Modifier = Modifier, onClick: () -> Unit) {
    IconButton(onClick, modifier.size(size).tvRing(CircleShape),
        colors = IconButtonDefaults.iconButtonColors(containerColor = PlayerBlue, contentColor = Color.White)) {
        Icon(if (on) Icons.Rounded.Pause else Icons.Rounded.PlayArrow, stringResource(if (on) R.string.pause else R.string.play), Modifier.size(size * .52f))
    }
}

@Composable
private fun SeekRound(seconds: Int, forward: Boolean, size: Dp = 56.dp, onClick: () -> Unit) {
    val label = stringResource(if (forward) R.string.player_seek_forward else R.string.player_seek_back, seconds)
    Box(Modifier.size(size).tvRing(CircleShape).clip(CircleShape).background(PlayerControlColor)
        .border(1.dp, PlayerOutline, CircleShape).clickable(onClickLabel = label, role = Role.Button, onClick = onClick)
        .semantics { contentDescription = label }, contentAlignment = Alignment.Center) {
        if (seconds == 10) Icon(if (forward) Icons.Rounded.Forward10 else Icons.Rounded.Replay10, null, Modifier.size(if (size >= 56.dp) 30.dp else 26.dp), tint = PlayerInk)
        else Text((if (forward) "+" else "−") + seconds, color = PlayerInk, fontSize = 18.sp, fontWeight = FontWeight.SemiBold)
    }
}

@Composable
private fun PlayerTitle(st: PlayState, video: Boolean, modifier: Modifier = Modifier) {
    val ext = st.name.substringAfterLast('.', "").uppercase(Locale.ROOT)
    val type = ext.ifEmpty { stringResource(if (video) R.string.player_video_label else R.string.player_audio_label) }
    val queue = if (st.names.size > 1) "  ·  ${st.index + 1}/${st.names.size}" else ""
    val sleep = if (st.sleepUntil > 0) "  ·  " + stringResource(R.string.player_sleep_active, clock(st.sleepRemaining)) else ""
    Column(modifier, verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(st.name.substringBeforeLast('.').ifEmpty { stringResource(R.string.now_playing) }, color = PlayerInk,
            fontSize = if (LocalTv.current) 19.sp else 17.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text(type + queue + sleep, color = PlayerMuted, fontSize = if (LocalTv.current) 14.sp else 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
private fun PlayerProgress(st: PlayState, position: Long, compact: Boolean, onV: (Float) -> Unit, onDone: () -> Unit) {
    val duration = st.duration.coerceAtLeast(0L)
    val pos = position.coerceIn(0L, duration)
    val frac = if (duration > 0) pos.toFloat() / duration else 0f
    val ready = if (duration > 0) st.buffered.coerceIn(0L, duration).toFloat() / duration else 0f
    @Composable fun time(n: Long, color: Color = PlayerMuted) {
        Text(clock(n), color = color, fontSize = if (LocalTv.current) 14.sp else 12.sp, fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Medium, maxLines = 1)
    }
    if (compact) Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        time(pos, PlayerInk)
        PlayerSeekBar(frac, onV, Modifier.weight(1f).padding(horizontal = 8.dp), buffered = ready, enabled = duration > 0, onDone = onDone)
        time(duration)
    } else Column(Modifier.fillMaxWidth()) {
        PlayerSeekBar(frac, onV, Modifier.fillMaxWidth(), buffered = ready, enabled = duration > 0, onDone = onDone)
        Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp), horizontalArrangement = Arrangement.SpaceBetween) {
            time(pos, PlayerInk); time(duration)
        }
    }
}

@Composable
fun VideoControls(st: PlayState, act: PlayAct, a: Activity?, open: Sheet? = null, settleSeek: suspend () -> Unit = { delay(350) }) {
    val tv = LocalTv.current; val c = LocalContext.current
    var show by remember { mutableStateOf(true) }; var sheet by remember { mutableStateOf(open) }
    var hud by remember { mutableStateOf<Hud?>(null) }; var poke by remember { mutableIntStateOf(0) }
    var drag by remember(st.index) { mutableStateOf<Long?>(null) }; var target by remember(st.index) { mutableStateOf<Long?>(null) }
    val conf = LocalConfiguration.current
    val narrow = !tv && conf.screenWidthDp < 560
    // Short landscape screens and TVs use a single transport dock instead of overlapping center controls.
    val inlineTransport = tv || (conf.screenHeightDp < 380 && conf.screenWidthDp > conf.screenHeightDp)
    val compactInline = inlineTransport && conf.screenWidthDp < 680
    val root = remember { FocusRequester() }; val playBtn = remember { FocusRequester() }; val unlockBtn = remember { FocusRequester() }
    val am = remember { c.getSystemService(Context.AUDIO_SERVICE) as AudioManager }
    val latestAct by rememberUpdatedState(act)
    var previousIndex by remember { mutableIntStateOf(st.index) }
    fun setLocked(value: Boolean) {
        // Remove the old controls immediately rather than leaving clickable fading controls.
        target = null; drag = null; hud = null; sheet = null; st.locked = value; show = !value; poke++
    }
    LaunchedEffect(hud) { if (hud != null) { delay(900); hud = null } }
    LaunchedEffect(st.index) {
        if (previousIndex != st.index) { previousIndex = st.index; hud = null; if (!st.locked) show = true; poke++ }
    }
    LaunchedEffect(show, poke, st.playing, sheet, drag, st.locked) {
        if (!st.locked && show && sheet == null && drag == null && st.playing) { delay(if (tv) 5000 else 3500); show = false }
    }
    LaunchedEffect(show, sheet, st.error, st.ended, st.locked) {
        if (st.locked || tv) {
            val f = if (st.locked) unlockBtn else if (show && !st.error) playBtn else root
            if (sheet == null && (st.locked || !st.error)) repeat(8) {
                delay(60); if (runCatching { f.requestFocus() }.getOrDefault(false)) return@LaunchedEffect
            }
        } else if (sheet == null) runCatching { root.requestFocus() }
    }
    fun goBack() { when { st.locked -> setLocked(false); sheet != null -> sheet = null; tv && show && st.playing -> show = false; else -> latestAct.back() } }
    BackHandler(sheet != null || st.locked || (tv && show && st.playing)) { goBack() }
    // Pending seek must not run after locking, opening a menu, or changing media.
    LaunchedEffect(target, st.locked, st.index, sheet) {
        val at = target
        val i = st.index
        if (at != null && !st.locked && sheet == null) {
            settleSeek()
            if (!st.locked && st.index == i && sheet == null && target == at) latestAct.seek(at)
            target = null
        } else if (target != null) target = null
    }
    fun step(ms: Long) {
        if (st.locked || sheet != null || st.error || st.loading || st.ended) return
        val t = playerSeekTarget(target ?: st.position, ms, st.duration) ?: return
        target = t; hud = Hud(if (ms < 0) Icons.Rounded.Replay10 else Icons.Rounded.Forward10, clock(t) + " / " + clock(st.duration)); poke++
    }
    fun delta() = st.options.seekSeconds * 1000L
    val keys = Modifier.onPreviewKeyEvent { k ->
        val ok = isOk(k.key)
        val dpad = ok || k.key in listOf(Key.DirectionLeft, Key.DirectionRight, Key.DirectionUp, Key.DirectionDown)
        val media = k.key in listOf(Key.MediaPlayPause, Key.Spacebar, Key.MediaPlay, Key.MediaPause, Key.MediaStop,
            Key.MediaFastForward, Key.MediaRewind, Key.MediaNext, Key.MediaPrevious, Key.Captions)
        // This is a player-controls lock only. System keys such as Home, Power and volume keep normal Android behavior.
        if (st.locked) {
            if (k.key == Key.Back) { if (k.type == KeyEventType.KeyUp) setLocked(false); return@onPreviewKeyEvent true }
            // The actual unlock Button owns OK/Enter activation. All other player commands are consumed.
            if (ok) return@onPreviewKeyEvent false
            return@onPreviewKeyEvent dpad || media
        }
        // Compose geri tuşunu önce odağı bir üste taşımak için harcar; o zaman iki kez basmak gerekirdi.
        if (tv && k.key == Key.Back) { if (k.type == KeyEventType.KeyUp) goBack(); return@onPreviewKeyEvent true }
        if (sheet != null && media) return@onPreviewKeyEvent true
        if (k.type != KeyEventType.KeyDown) return@onPreviewKeyEvent !show && sheet == null && dpad
        poke++
        when (k.key) {
            Key.MediaPlayPause, Key.Spacebar -> { latestAct.toggle(); show = true; true }
            Key.MediaPlay -> { if (!st.playing) latestAct.toggle(); true }
            Key.MediaPause -> { if (st.playing) latestAct.toggle(); show = true; true }
            Key.MediaStop -> { latestAct.back(); true }
            Key.MediaFastForward -> { step(delta()); true }
            Key.MediaRewind -> { step(-delta()); true }
            Key.MediaNext -> { target = null; latestAct.go(1); true }
            Key.MediaPrevious -> { target = null; latestAct.go(-1); true }
            Key.Captions -> { sheet = Sheet.SUBS; true }
            else -> if (!tv || show || sheet != null || st.error) false else when {
                ok -> { latestAct.toggle(); show = true; true }
                k.key == Key.DirectionLeft -> { step(-delta()); true }
                k.key == Key.DirectionRight -> { step(delta()); true }
                k.key == Key.DirectionUp || k.key == Key.DirectionDown -> { show = true; true }
                else -> false
            }
        }
    }
    val touch = if (tv || st.locked || sheet != null) Modifier else Modifier.pointerInput(st.index, st.options.seekGestures) {
        detectTapGestures(onTap = { if (!st.locked) { show = !show; poke++ } }, onDoubleTap = { o ->
            if (!st.locked && st.options.seekGestures) when { o.x < size.width * .35f -> step(-delta()); o.x > size.width * .65f -> step(delta()); else -> latestAct.toggle() }
        })
    }.pointerInput(st.index, st.options) {
        var mode = 0; var base = 0f; var sum = Offset.Zero; var from = 0L; var left = false
        detectDragGestures({ o ->
            mode = if (o.y < size.height * .1f || o.y > size.height * .92f) 9 else 0
            sum = Offset.Zero; left = o.x < size.width / 2; from = st.position; target = null
        }, {
            if (!st.locked && mode == 1) drag?.let { latestAct.seek(it) }
            drag = null; poke++
        }, { drag = null }) { ch, d ->
            if (st.locked) return@detectDragGestures
            sum += d
            if (mode == 0 && (abs(sum.x) > 24 || abs(sum.y) > 24)) {
                mode = if (abs(sum.x) > abs(sum.y)) { if (st.options.seekGestures && st.duration > 0) 1 else 9 }
                    else if (left) { if (st.options.brightnessGestures) 2 else 9 } else if (st.options.volumeGestures) 3 else 9
                base = when (mode) { 2 -> a?.window?.attributes?.screenBrightness?.takeIf { it >= 0 } ?: runCatching { android.provider.Settings.System.getInt(c.contentResolver, android.provider.Settings.System.SCREEN_BRIGHTNESS) / 255f }.getOrDefault(.5f)
                    3 -> am.getStreamVolume(AudioManager.STREAM_MUSIC).toFloat() / am.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1); else -> 0f }
                sum = Offset.Zero
            }
            when (mode) {
                1 -> { val t = playerSeekTarget(from, (sum.x / size.width.coerceAtLeast(1) * 120_000).toLong(), st.duration) ?: return@detectDragGestures; drag = t; hud = Hud(if (sum.x < 0) Icons.Rounded.Replay10 else Icons.Rounded.Forward10, clock(t) + "  " + (if (t >= from) "+" else "−") + clock(abs(t - from))) }
                2 -> { val v = (base - sum.y / size.height.coerceAtLeast(1) * 1.3f).coerceIn(.01f, 1f); a?.window?.let { w -> w.attributes = w.attributes.apply { screenBrightness = v } }; hud = Hud(Icons.Rounded.BrightnessMedium, "%" + (v * 100).roundToInt(), v) }
                3 -> { val v = (base - sum.y / size.height.coerceAtLeast(1) * 1.3f).coerceIn(0f, 1f); runCatching { am.setStreamVolume(AudioManager.STREAM_MUSIC, (v * am.getStreamMaxVolume(AudioManager.STREAM_MUSIC)).roundToInt(), 0) }; hud = Hud(Icons.AutoMirrored.Rounded.VolumeUp, "%" + (v * 100).roundToInt(), v) }
            }
            if (mode in 1..3) ch.consume()
        }
    }
    Box(Modifier.fillMaxSize().then(keys).then(touch).focusRequester(root).focusable()) {
        if (st.locked) {
            // This is the ONLY control left in the hierarchy while locked, including during errors.
            val unlockLabel = stringResource(R.string.unlock_screen)
            Column(
                Modifier.align(Alignment.CenterStart).windowInsetsPadding(WindowInsets.displayCutout)
                    .padding(if (tv) 28.dp else 14.dp).widthIn(max = if (tv) 230.dp else 184.dp)
                    .playerChrome(RoundedCornerShape(18.dp)).padding(12.dp),
                horizontalAlignment = Alignment.Start
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Icon(Icons.Rounded.Lock, null, Modifier.size(20.dp), tint = PlayerAccent)
                    Text(stringResource(R.string.player_controls_locked), color = PlayerInk, fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
                }
                Text(stringResource(if (tv) R.string.player_unlock_tv_hint else R.string.player_unlock_touch_hint),
                    Modifier.padding(top = 4.dp, bottom = 10.dp), color = PlayerMuted, fontSize = 12.sp, lineHeight = 16.sp)
                Button(onClick = { setLocked(false) },
                    modifier = Modifier.fillMaxWidth().focusRequester(unlockBtn).tvRing(CircleShape)
                        .semantics { contentDescription = unlockLabel },
                    colors = ButtonDefaults.buttonColors(containerColor = PlayerBlue, contentColor = Color.White),
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp)) {
                    Icon(Icons.Rounded.LockOpen, null, Modifier.size(20.dp), tint = Color.White)
                    Text(unlockLabel, Modifier.padding(start = 6.dp), color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                }
            }
        } else {
            if (st.loading && !st.error) {
                Box(Modifier.align(Alignment.Center).playerChrome(RoundedCornerShape(24.dp)).padding(16.dp)) {
                    CircularProgressIndicator(Modifier.size(42.dp), color = PlayerAccent, strokeWidth = 3.dp)
                }
            }
            // Modal panels own focus and accessibility; do not leave transport hit targets underneath.
            if (sheet == null) AnimatedVisibility(show, enter = fadeIn(), exit = fadeOut()) {
                Box(Modifier.fillMaxSize()) {
                    Box(Modifier.fillMaxWidth().height(106.dp).background(Brush.verticalGradient(listOf(Color(0xA6000000), Color.Transparent))))
                    Box(Modifier.align(Alignment.BottomCenter).fillMaxWidth().height(154.dp).background(Brush.verticalGradient(listOf(Color.Transparent, Color(0xA6000000)))))
                    Column(Modifier.fillMaxSize()) {
                        Box(Modifier.fillMaxWidth().then(if (tv) Modifier.padding(horizontal = 24.dp, vertical = 12.dp)
                            else Modifier.windowInsetsPadding(WindowInsets.displayCutout).padding(horizontal = 8.dp, vertical = 6.dp)), contentAlignment = Alignment.Center) {
                            Row(Modifier.widthIn(max = 1040.dp).fillMaxWidth().playerChrome().padding(horizontal = 4.dp, vertical = 3.dp), verticalAlignment = Alignment.CenterVertically) {
                                if (!tv) PlayerIcon(Icons.AutoMirrored.Rounded.ArrowBack, stringResource(R.string.back), latestAct.back)
                                PlayerTitle(st, video = true, modifier = Modifier.weight(1f).padding(start = if (tv) 12.dp else 5.dp, end = 4.dp))
                                PlayerIcon(Icons.Rounded.Lock, stringResource(R.string.lock_screen), { setLocked(true) })
                                if (!tv && !narrow && !st.error) PlayerIcon(Icons.Rounded.ScreenRotation, stringResource(R.string.rotate), latestAct.rotate)
                                PlayerIcon(Icons.Rounded.MoreVert, stringResource(R.string.player_more), { sheet = Sheet.MORE }, selected = sheet == Sheet.MORE)
                            }
                        }
                        // Reserve real space for center transport and progress: no intersecting hit targets.
                        Box(Modifier.weight(1f).fillMaxWidth()) {
                            if (!inlineTransport && !st.error && !st.ended && !st.loading) {
                                Row(Modifier.align(Alignment.Center).playerChrome(RoundedCornerShape(44.dp), Color(0xC90D1725))
                                    .padding(horizontal = if (narrow) 12.dp else 18.dp, vertical = 8.dp),
                                    horizontalArrangement = Arrangement.spacedBy(if (narrow) 14.dp else 24.dp), verticalAlignment = Alignment.CenterVertically) {
                                    SeekRound(st.options.seekSeconds, false) { step(-delta()) }
                                    BigPlay(st.playing, if (narrow) 64.dp else 76.dp, Modifier.focusRequester(playBtn)) { latestAct.toggle(); poke++ }
                                    SeekRound(st.options.seekSeconds, true) { step(delta()) }
                                }
                            }
                            st.resumed?.let { at ->
                                if (sheet == null && !st.error) Box(Modifier.align(Alignment.BottomStart).padding(start = if (tv) 32.dp else 14.dp, bottom = 6.dp)) {
                                    Pill(Icons.Rounded.Replay, stringResource(R.string.resumed_at, clock(at)) + "  •  " + stringResource(R.string.from_start)) { latestAct.seek(0) }
                                }
                            }
                        }
                        if (!st.error) {
                            Box(Modifier.fillMaxWidth().then(if (tv) Modifier.padding(start = 24.dp, end = 24.dp, bottom = 20.dp)
                                else Modifier.windowInsetsPadding(WindowInsets.displayCutout).padding(horizontal = 8.dp, vertical = 6.dp)), contentAlignment = Alignment.Center) {
                                Column(Modifier.widthIn(max = 1040.dp).fillMaxWidth().playerChrome().padding(horizontal = if (tv) 12.dp else 8.dp, vertical = 6.dp)) {
                                    if (st.duration > 0) PlayerProgress(st, drag ?: target ?: st.position,
                                        compact = inlineTransport || conf.screenHeightDp < 520,
                                        onV = { target = null; drag = (it * st.duration).toLong(); poke++ },
                                        onDone = { if (!st.locked) drag?.let { latestAct.seek(it) }; drag = null; target = null })
                                    Row(Modifier.fillMaxWidth(),
                                        horizontalArrangement = if (compactInline) Arrangement.Center else Arrangement.Start,
                                        verticalAlignment = Alignment.CenterVertically) {
                                        if (st.names.size > 1) PlayerIcon(Icons.Rounded.SkipPrevious, stringResource(R.string.previous),
                                            { target = null; latestAct.go(-1) }, enabled = st.index > 0 || st.repeatMode == Player.REPEAT_MODE_ALL)
                                        if (inlineTransport) {
                                            SeekRound(st.options.seekSeconds, false, size = 48.dp) { step(-delta()) }
                                            Spacer(Modifier.width(4.dp))
                                            BigPlay(st.playing, 52.dp, Modifier.focusRequester(playBtn)) { latestAct.toggle(); poke++ }
                                            Spacer(Modifier.width(4.dp))
                                            SeekRound(st.options.seekSeconds, true, size = 48.dp) { step(delta()) }
                                        }
                                        if (st.names.size > 1) {
                                            PlayerIcon(Icons.Rounded.SkipNext, stringResource(R.string.next),
                                                { target = null; latestAct.go(1) }, enabled = st.index < st.names.lastIndex || st.repeatMode == Player.REPEAT_MODE_ALL)
                                            if (!narrow && !compactInline) PlayerIcon(Icons.Rounded.VideoLibrary, stringResource(R.string.queue), { sheet = Sheet.LIST })
                                        }
                                        if (!compactInline) {
                                            Spacer(Modifier.weight(1f))
                                            if (st.subs.isNotEmpty() || latestAct.pickSubtitle != null) PlayerIcon(Icons.Rounded.Subtitles, stringResource(R.string.subtitles),
                                                { sheet = Sheet.SUBS }, selected = st.subs.any { it.on })
                                            if (!narrow && st.audio.size > 1) PlayerIcon(Icons.Rounded.Audiotrack, stringResource(R.string.audio_track), { sheet = Sheet.AUDIO })
                                            PlayerIcon(Icons.Rounded.Speed, stringResource(R.string.speed), { sheet = Sheet.SPEED }, selected = st.speed != 1f)
                                            if (!narrow) PlayerIcon(Icons.Rounded.AspectRatio, stringResource(R.string.picture_size), { sheet = Sheet.FIT }, selected = st.fit != 0)
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
            hud?.let { h ->
                Column(Modifier.align(Alignment.TopCenter).padding(top = if (tv) 84.dp else 78.dp)
                    .playerChrome(RoundedCornerShape(18.dp)).padding(horizontal = 16.dp, vertical = 10.dp),
                    horizontalAlignment = Alignment.CenterHorizontally) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Icon(h.icon, null, Modifier.size(24.dp), tint = PlayerAccent)
                        Text(h.text, color = PlayerInk, fontSize = 16.sp, fontWeight = FontWeight.SemiBold, fontFamily = FontFamily.Monospace)
                    }
                    if (h.level >= 0) Bar(h.level, Modifier.padding(top = 8.dp).width(144.dp), 4.dp)
                }
            }
            if (st.error && sheet == null) Failed(st, latestAct, Modifier.align(Alignment.Center))
            else if (st.ended && sheet == null) Box(Modifier.align(Alignment.Center)) {
                Pill(Icons.Rounded.Replay, stringResource(R.string.watch_again)) { latestAct.toggle() }
            }
            sheet?.let { s -> Side(st, latestAct, s, onNavigate = { sheet = it }) { sheet = null; poke++ } }
        }
    }
}

@Composable
private fun Pill(icon: ImageVector, text: String, onClick: () -> Unit) = Row(
    Modifier.tvRing(CircleShape).clip(CircleShape).background(PlayerControlColor).border(1.dp, PlayerOutline, CircleShape)
        .clickable(role = Role.Button, onClick = onClick).padding(horizontal = 14.dp, vertical = 10.dp),
    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
    Icon(icon, null, Modifier.size(20.dp), tint = PlayerAccent)
    Text(text, color = PlayerInk, fontSize = 13.sp, fontWeight = FontWeight.Medium, maxLines = 2, overflow = TextOverflow.Ellipsis)
}

@Composable
private fun Failed(st: PlayState, act: PlayAct, modifier: Modifier) = Column(
    modifier.padding(14.dp).widthIn(max = 420.dp).heightIn(max = (LocalConfiguration.current.screenHeightDp * .78f).dp)
        .playerChrome(RoundedCornerShape(22.dp)).verticalScroll(rememberScrollState()).padding(16.dp),
    horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
    Box(Modifier.size(44.dp).clip(CircleShape).background(Color(0xFF3C2530)), contentAlignment = Alignment.Center) {
        Icon(Icons.Rounded.BrokenImage, null, Modifier.size(26.dp), tint = Color(0xFFFFA7AE))
    }
    Text(stringResource(R.string.cannot_play), color = PlayerInk, fontSize = 18.sp, fontWeight = FontWeight.SemiBold)
    Text(stringResource(when {
        st.errorCode == "ERROR_CODE_VIDEO_FRAME_NOT_RENDERED" -> R.string.player_error_frame
        st.errorCode?.contains("DECOD") == true -> R.string.player_error_decoder
        st.errorCode?.startsWith("ERROR_CODE_IO") == true -> R.string.player_error_read
        st.errorCode?.contains("PARSING") == true -> R.string.player_error_format
        st.errorCode == "ERROR_CODE_LOCAL_PREPARATION_FAILED" -> R.string.player_error_preparation
        else -> if (act.play != null) R.string.cannot_play_try else R.string.cannot_play_sub
    }), color = PlayerMuted,
        fontSize = 14.sp, lineHeight = 19.sp, textAlign = androidx.compose.ui.text.style.TextAlign.Center)
    st.errorCode?.let { Text(it, color = PlayerMuted, fontSize = 11.sp) }
    val f = remember { FocusRequester() }; val tv = LocalTv.current
    LaunchedEffect(Unit) { if (tv) repeat(10) { delay(80); if (runCatching { f.requestFocus() }.getOrDefault(false)) return@LaunchedEffect } }
    Button(act.retry, Modifier.fillMaxWidth().focusRequester(f).tvRing(CircleShape),
        colors = ButtonDefaults.buttonColors(containerColor = PlayerBlue, contentColor = Color.White)) { Text(stringResource(R.string.try_again)) }
    act.play?.let { OutlinedButton(it, Modifier.fillMaxWidth().tvRing(CircleShape), border = BorderStroke(1.dp, PlayerOutline),
        colors = ButtonDefaults.outlinedButtonColors(contentColor = PlayerAccent)) { Text(stringResource(R.string.open_in_play)) } }
    act.external?.let { OutlinedButton(it, Modifier.fillMaxWidth().tvRing(CircleShape), border = BorderStroke(1.dp, PlayerOutline),
        colors = ButtonDefaults.outlinedButtonColors(contentColor = PlayerAccent)) { Text(stringResource(R.string.player_other_app)) } }
    if (st.index < st.names.lastIndex) TextBtn(stringResource(R.string.next), { act.go(1) }) else TextBtn(stringResource(R.string.back), act.back)
}

/** Shared playback panel: a docked drawer on TV/landscape and a sheet on portrait. */
@Composable
private fun BoxScope.Side(st: PlayState, act: PlayAct, s: Sheet, onNavigate: (Sheet) -> Unit = {}, onClose: () -> Unit) {
    val conf = LocalConfiguration.current
    val tv = LocalTv.current
    val wide = tv || conf.screenWidthDp > conf.screenHeightDp
    Box(Modifier.fillMaxSize().background(Color(0x92000000)).pointerInput(Unit) { detectTapGestures { onClose() } })
    val f = remember { FocusRequester() }
    LaunchedEffect(s) { if (tv) repeat(10) { delay(60); if (runCatching { f.requestFocus() }.getOrDefault(false)) return@LaunchedEffect } }
    val rowShape = RoundedCornerShape(12.dp)
    @Composable fun row(text: String, on: Boolean, onClick: () -> Unit) = Row(
        Modifier.fillMaxWidth().padding(vertical = 2.dp).tvRing(rowShape).clip(rowShape)
            .background(if (on) PlayerSelected else Color.Transparent)
            .selectable(on, role = Role.RadioButton, onClick = onClick).heightIn(min = 48.dp).padding(horizontal = 12.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Box(Modifier.size(22.dp).clip(CircleShape).background(if (on) PlayerBlue else Color.Transparent)
            .border(1.dp, if (on) PlayerAccent else PlayerOutline, CircleShape), contentAlignment = Alignment.Center) {
            if (on) Icon(Icons.Rounded.Check, null, Modifier.size(16.dp), tint = Color.White)
        }
        Text(text, Modifier.weight(1f), color = if (on) PlayerAccent else PlayerInk, fontSize = if (tv) 17.sp else 15.sp,
            fontWeight = if (on) FontWeight.SemiBold else FontWeight.Normal, maxLines = 2, overflow = TextOverflow.Ellipsis)
    }
    @Composable fun action(text: String, enabled: Boolean = true, icon: ImageVector? = null, detail: String? = null, navigate: Boolean = false, onClick: () -> Unit) = Row(
        Modifier.fillMaxWidth().padding(vertical = 2.dp).tvRing(rowShape).clip(rowShape).background(Color(0xFF192536))
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick).heightIn(min = 50.dp).padding(horizontal = 12.dp, vertical = 7.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        if (icon != null) Box(Modifier.size(32.dp).clip(RoundedCornerShape(10.dp)).background(Color(0xFF203653)), contentAlignment = Alignment.Center) {
            Icon(icon, null, Modifier.size(18.dp), tint = PlayerAccent)
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(text, color = if (enabled) PlayerInk else PlayerInactive, fontSize = if (tv) 17.sp else 15.sp, fontWeight = FontWeight.Medium, maxLines = 3, overflow = TextOverflow.Ellipsis)
            detail?.let { Text(it, color = PlayerMuted, fontSize = if (tv) 14.sp else 12.sp, maxLines = 2, overflow = TextOverflow.Ellipsis) }
        }
        if (navigate) Icon(Icons.Rounded.ChevronRight, null, Modifier.size(20.dp), tint = PlayerMuted)
    }
    @Composable fun toggle(text: String, value: Boolean, onClick: () -> Unit) = Row(
        Modifier.fillMaxWidth().padding(vertical = 2.dp).tvRing(rowShape).clip(rowShape).background(Color(0xFF192536))
            .toggleable(value = value, role = Role.Switch) { onClick() }.heightIn(min = 54.dp).padding(horizontal = 12.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(text, Modifier.weight(1f), color = PlayerInk, fontSize = if (tv) 17.sp else 15.sp, lineHeight = 22.sp)
        Switch(value, onCheckedChange = null, colors = SwitchDefaults.colors(checkedThumbColor = Color.White, checkedTrackColor = PlayerBlue))
    }
    @Composable fun section(text: String) {
        Text(text, Modifier.fillMaxWidth().padding(start = 8.dp, top = 12.dp, bottom = 4.dp),
            color = PlayerAccent, fontSize = if (tv) 14.sp else 12.sp, fontWeight = FontWeight.SemiBold)
    }
    fun options(value: PlayerOptions) { st.options = value.normalized(); act.saveOptions(st.options) }
    val heading = when (s) {
        Sheet.SUBS -> R.string.subtitles; Sheet.AUDIO -> R.string.audio_track; Sheet.SPEED -> R.string.speed
        Sheet.FIT -> R.string.picture_size; Sheet.LIST -> R.string.queue; Sheet.MORE -> R.string.player_more
        Sheet.GESTURES -> R.string.player_gestures; Sheet.SEEK_INTERVAL -> R.string.player_seek_interval
        Sheet.CAPTION_STYLE -> R.string.player_subtitle_style; Sheet.REPEAT -> R.string.player_repeat; Sheet.SLEEP -> R.string.player_sleep
    }
    val shape = if (wide) RoundedCornerShape(topStart = 24.dp, bottomStart = 24.dp)
        else RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp)
    Column(Modifier.then(if (wide) Modifier.align(Alignment.CenterEnd).fillMaxHeight().width((conf.screenWidthDp * .58f).coerceAtMost(420f).dp)
        else Modifier.align(Alignment.BottomCenter).fillMaxWidth().heightIn(max = (conf.screenHeightDp * .78f).dp))
        .playerChrome(shape, Color(0xFF101A29)).statusBarsPadding().navigationBarsPadding().pointerInput(Unit) { detectTapGestures { } }.focusGroup()
        .padding(start = 12.dp, end = 12.dp, top = 8.dp, bottom = 12.dp)) {
        if (!wide) Box(Modifier.align(Alignment.CenterHorizontally).padding(bottom = 2.dp).size(36.dp, 4.dp).clip(CircleShape).background(PlayerOutline))
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            // Always reachable on TV, even for a panel with no available tracks.
            PlayerIcon(Icons.AutoMirrored.Rounded.ArrowBack, stringResource(R.string.back),
                { if (s == Sheet.MORE) onClose() else onNavigate(Sheet.MORE) }, Modifier.focusRequester(f))
            Text(stringResource(heading), Modifier.weight(1f).padding(start = 6.dp), color = PlayerInk,
                fontSize = 19.sp, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
            PlayerIcon(Icons.Rounded.Close, stringResource(R.string.player_close_panel), onClose)
        }
        HorizontalDivider(color = PlayerOutline, modifier = Modifier.padding(top = 2.dp, bottom = 8.dp))
        if (s == Sheet.LIST) LazyColumn(Modifier.weight(1f, fill = false), state = rememberLazyListState((st.index - 2).coerceAtLeast(0)),
            verticalArrangement = Arrangement.spacedBy(2.dp)) {
            itemsIndexed(st.names) { i, n -> row("${i + 1}. " + n.substringBeforeLast('.'), i == st.index) { act.jump(i); onClose() } }
        } else Column(Modifier.weight(1f, fill = false).verticalScroll(key(s) { rememberScrollState() })) { when (s) {
            Sheet.SUBS -> {
                row(stringResource(R.string.off), st.subs.none { it.on }) { act.sub(null); onClose() }
                st.subs.forEach { t -> row(t.name, t.on) { act.sub(t); onClose() } }
                act.pickSubtitle?.let { action(stringResource(R.string.player_subtitle_choose), !st.subtitleBusy, Icons.Rounded.Subtitles) { it(); onClose() } }
                if (st.subtitleBusy) Text(stringResource(R.string.player_subtitle_loading), Modifier.padding(12.dp), color = PlayerMuted)
                st.subtitleName?.let { Text(it, Modifier.padding(12.dp), color = PlayerMuted, maxLines = 2, overflow = TextOverflow.Ellipsis) }
                action(stringResource(R.string.player_subtitle_style), icon = Icons.Rounded.Settings, navigate = true) { onNavigate(Sheet.CAPTION_STYLE) }
                if (st.subtitleCanDelay && act.delaySubtitle != null) {
                    section(stringResource(R.string.player_subtitle_offset, String.format(conf.locales[0], "%+.1f", st.subtitleOffset / 1000f)))
                    Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), horizontalArrangement = Arrangement.SpaceEvenly) {
                        OutlinedButton(onClick = { act.delaySubtitle((st.subtitleOffset - 500).coerceAtLeast(-MAX_PLAYER_SUBTITLE_OFFSET_MS)) }, enabled = !st.subtitleBusy,
                            modifier = Modifier.tvRing(CircleShape), border = BorderStroke(1.dp, PlayerOutline), colors = ButtonDefaults.outlinedButtonColors(contentColor = PlayerAccent)) { Text("−0.5 s") }
                        TextButton(onClick = { act.delaySubtitle(0L) }, enabled = !st.subtitleBusy, modifier = Modifier.tvRing(CircleShape)) { Text("0", color = PlayerAccent) }
                        OutlinedButton(onClick = { act.delaySubtitle((st.subtitleOffset + 500).coerceAtMost(MAX_PLAYER_SUBTITLE_OFFSET_MS)) }, enabled = !st.subtitleBusy,
                            modifier = Modifier.tvRing(CircleShape), border = BorderStroke(1.dp, PlayerOutline), colors = ButtonDefaults.outlinedButtonColors(contentColor = PlayerAccent)) { Text("+0.5 s") }
                    }
                } else if (act.pickSubtitle != null) Text(stringResource(R.string.player_subtitle_offset_hint), Modifier.padding(12.dp), color = PlayerMuted, fontSize = 13.sp, lineHeight = 18.sp)
            }
            Sheet.AUDIO -> st.audio.forEach { t -> row(t.name, t.on) { act.audio(t); onClose() } }
            Sheet.SPEED -> listOf(.5f, .75f, 1f, 1.25f, 1.5f, 1.75f, 2f).forEach { r ->
                row(if (r == 1f) stringResource(R.string.normal) else java.text.NumberFormat.getInstance(conf.locales[0]).format(r) + "x", st.speed == r) { act.speed(r); onClose() }
            }
            Sheet.FIT -> listOf(R.string.fit, R.string.fill, R.string.stretch).forEachIndexed { i, n ->
                row(stringResource(n), st.fit == i) { act.fit(i); onClose() }
            }
            Sheet.MORE -> {
                section(stringResource(R.string.player_section_playback))
                if (st.names.size > 1) action(stringResource(R.string.queue), icon = Icons.Rounded.VideoLibrary,
                    detail = "${st.index + 1}/${st.names.size}", navigate = true) { onNavigate(Sheet.LIST) }
                action(stringResource(R.string.speed), icon = Icons.Rounded.Speed,
                    detail = java.text.NumberFormat.getInstance(conf.locales[0]).format(st.speed) + "x", navigate = true) { onNavigate(Sheet.SPEED) }
                action(stringResource(R.string.player_seek_interval), icon = Icons.Rounded.Forward10,
                    detail = stringResource(R.string.player_seconds, st.options.seekSeconds), navigate = true) { onNavigate(Sheet.SEEK_INTERVAL) }
                action(stringResource(R.string.player_repeat), icon = Icons.Rounded.Repeat,
                    detail = stringResource(when (st.repeatMode) { Player.REPEAT_MODE_ONE -> R.string.player_repeat_one; Player.REPEAT_MODE_ALL -> R.string.player_repeat_all; else -> R.string.off }),
                    navigate = true) { onNavigate(Sheet.REPEAT) }
                action(stringResource(R.string.player_sleep), icon = Icons.Rounded.Timer,
                    detail = if (st.sleepUntil > 0) clock(st.sleepRemaining) else stringResource(R.string.off), navigate = true) { onNavigate(Sheet.SLEEP) }
                if (!st.audioOnly) {
                    section(stringResource(R.string.player_section_display))
                    action(stringResource(R.string.subtitles), icon = Icons.Rounded.Subtitles,
                        detail = st.subs.firstOrNull { it.on }?.name ?: stringResource(R.string.off), navigate = true) { onNavigate(Sheet.SUBS) }
                    if (st.audio.size > 1) action(stringResource(R.string.audio_track), icon = Icons.Rounded.Audiotrack, navigate = true) { onNavigate(Sheet.AUDIO) }
                    action(stringResource(R.string.picture_size), icon = Icons.Rounded.AspectRatio,
                        detail = stringResource(when (st.fit) { 1 -> R.string.fill; 2 -> R.string.stretch; else -> R.string.fit }), navigate = true) { onNavigate(Sheet.FIT) }
                    if (!tv) {
                        action(stringResource(R.string.rotate), icon = Icons.Rounded.ScreenRotation) { act.rotate(); onClose() }
                        action(stringResource(R.string.player_gestures), icon = Icons.Rounded.BrightnessMedium, navigate = true) { onNavigate(Sheet.GESTURES) }
                    }
                }
                if (act.play != null || act.external != null) section(stringResource(R.string.player_section_external))
                act.play?.let { action(stringResource(R.string.open_in_play), icon = Icons.AutoMirrored.Rounded.OpenInNew) { it(); onClose() } }
                act.external?.let { action(stringResource(R.string.player_other_app), icon = Icons.AutoMirrored.Rounded.OpenInNew) { it(); onClose() } }
            }
            Sheet.GESTURES -> {
                toggle(stringResource(R.string.player_seek_gestures), st.options.seekGestures) { options(st.options.copy(seekGestures = !st.options.seekGestures)) }
                toggle(stringResource(R.string.player_brightness_gestures), st.options.brightnessGestures) { options(st.options.copy(brightnessGestures = !st.options.brightnessGestures)) }
                toggle(stringResource(R.string.player_volume_gestures), st.options.volumeGestures) { options(st.options.copy(volumeGestures = !st.options.volumeGestures)) }
            }
            Sheet.SEEK_INTERVAL -> listOf(5, 10, 15, 30).forEach { n -> row(stringResource(R.string.player_seconds, n), st.options.seekSeconds == n) { options(st.options.copy(seekSeconds = n)); onClose() } }
            Sheet.CAPTION_STYLE -> {
                section(stringResource(R.string.player_subtitle_size))
                listOf(75, 100, 125, 150).forEach { n -> row("$n%", st.options.subtitleSize == n) { options(st.options.copy(subtitleSize = n)) } }
                section(stringResource(R.string.player_subtitle_color))
                listOf(-1 to R.string.player_caption_auto, 0 to R.string.player_white, 1 to R.string.player_yellow, 2 to R.string.player_cyan).forEach { (color, n) ->
                    row(stringResource(n), st.options.subtitleColor == color) { options(st.options.copy(subtitleColor = color)) }
                }
            }
            Sheet.REPEAT -> listOf(R.string.off, R.string.player_repeat_one, R.string.player_repeat_all).forEachIndexed { i, n ->
                row(stringResource(n), st.repeatMode == i) { st.repeatMode = i; act.repeat(i); onClose() }
            }
            Sheet.SLEEP -> {
                if (st.sleepUntil > 0) section(stringResource(R.string.player_sleep_active, clock(st.sleepRemaining)))
                action(stringResource(R.string.off)) { act.sleep(0); onClose() }
                listOf(15, 30, 45, 60, 90, 120).forEach { n -> action(stringResource(R.string.player_minutes, n)) { act.sleep(n); onClose() } }
            }
            Sheet.LIST -> Unit
        } }
    }
}

/** Audio shares the same dark transport and settings components, with a responsive cover layout. */
@Composable
fun AudioControls(st: PlayState, act: PlayAct) {
    var drag by remember(st.index) { mutableStateOf<Float?>(null) }; var panel by remember { mutableStateOf<Sheet?>(null) }
    val conf = LocalConfiguration.current; val tv = LocalTv.current; val wide = tv || conf.screenWidthDp > conf.screenHeightDp
    val narrow = !wide && conf.screenWidthDp < 420
    val f = remember { FocusRequester() }
    LaunchedEffect(panel) { if (tv && panel == null) repeat(10) { delay(60); if (runCatching { f.requestFocus() }.getOrDefault(false)) return@LaunchedEffect } }
    BackHandler(panel != null) { panel = null }
    val art: @Composable (Modifier) -> Unit = { m ->
        Box(m.clip(RoundedCornerShape(26.dp)).background(Brush.linearGradient(listOf(Color(0xFF274467), Color(0xFF101D30))))
            .border(1.dp, PlayerOutline, RoundedCornerShape(26.dp)), contentAlignment = Alignment.Center) {
            val cover = st.cover
            if (cover != null) Image(cover.asImageBitmap(), null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
            else Box(Modifier.fillMaxSize(.48f).aspectRatio(1f).clip(CircleShape).background(Color(0xFF34577E)),
                contentAlignment = Alignment.Center) {
                Icon(Icons.Rounded.MusicNote, null, Modifier.fillMaxSize(.48f), tint = PlayerAccent)
            }
        }
    }
    val body: @Composable ColumnScope.() -> Unit = {
        Text(st.name.substringBeforeLast('.'), color = PlayerInk, fontSize = if (wide) 20.sp else 22.sp,
            lineHeight = 26.sp, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
        Text(st.artist.ifEmpty { st.name.substringAfterLast('.', "").uppercase(Locale.ROOT) }, Modifier.padding(bottom = 6.dp),
            color = PlayerMuted, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        val pos = drag?.let { (it * st.duration).toLong() } ?: st.position
        PlayerProgress(st, pos, compact = wide, onV = { drag = it }, onDone = {
            if (st.duration > 0) drag?.let { act.seek((it * st.duration).toLong()) }; drag = null
        })
        Row(Modifier.fillMaxWidth().padding(top = 4.dp), horizontalArrangement = Arrangement.SpaceEvenly, verticalAlignment = Alignment.CenterVertically) {
            PlayerIcon(Icons.Rounded.SkipPrevious, stringResource(R.string.previous), { act.go(-1) },
                enabled = st.index > 0 || st.repeatMode == Player.REPEAT_MODE_ALL)
            SeekRound(st.options.seekSeconds, false, size = if (narrow || wide) 48.dp else 56.dp) { playerSeekTarget(st.position, -st.options.seekSeconds * 1000L, st.duration)?.let(act.seek) }
            BigPlay(st.playing, if (narrow) 56.dp else 64.dp, Modifier.focusRequester(f)) { act.toggle() }
            SeekRound(st.options.seekSeconds, true, size = if (narrow || wide) 48.dp else 56.dp) { playerSeekTarget(st.position, st.options.seekSeconds * 1000L, st.duration)?.let(act.seek) }
            PlayerIcon(Icons.Rounded.SkipNext, stringResource(R.string.next), { act.go(1) },
                enabled = st.index < st.names.lastIndex || st.repeatMode == Player.REPEAT_MODE_ALL)
        }
        HorizontalDivider(Modifier.padding(vertical = 6.dp), color = PlayerOutline)
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
            if (st.names.size > 1) PlayerIcon(Icons.Rounded.LibraryMusic, stringResource(R.string.queue), { panel = Sheet.LIST })
            PlayerIcon(Icons.Rounded.Speed, stringResource(R.string.speed), { panel = Sheet.SPEED }, selected = st.speed != 1f)
            PlayerIcon(Icons.Rounded.Repeat, stringResource(R.string.player_repeat), { panel = Sheet.REPEAT }, selected = st.repeatMode != Player.REPEAT_MODE_OFF)
            PlayerIcon(Icons.Rounded.Timer, stringResource(R.string.player_sleep), { panel = Sheet.SLEEP }, selected = st.sleepUntil > 0)
        }
        if (st.sleepUntil > 0) Text(stringResource(R.string.player_sleep_active, clock(st.sleepRemaining)), color = PlayerAccent,
            fontSize = 12.sp, fontWeight = FontWeight.Medium, modifier = Modifier.align(Alignment.CenterHorizontally))
    }
    Box(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(Color(0xFF182D48), Color(0xFF080E18))))) {
        if (panel == null) Column(Modifier.fillMaxSize()) {
            Box(Modifier.fillMaxWidth().then(if (tv) Modifier.padding(horizontal = 24.dp, vertical = 12.dp)
                else Modifier.statusBarsPadding().windowInsetsPadding(WindowInsets.displayCutout).padding(horizontal = 8.dp, vertical = 6.dp)), contentAlignment = Alignment.Center) {
                Row(Modifier.widthIn(max = 1040.dp).fillMaxWidth().playerChrome().padding(horizontal = 4.dp, vertical = 3.dp), verticalAlignment = Alignment.CenterVertically) {
                    PlayerIcon(Icons.AutoMirrored.Rounded.ArrowBack, stringResource(R.string.back), act.back)
                    Text(stringResource(R.string.now_playing), Modifier.weight(1f).padding(start = 8.dp), color = PlayerInk, fontSize = if (tv) 19.sp else 17.sp, fontWeight = FontWeight.SemiBold)
                    PlayerIcon(Icons.Rounded.MoreVert, stringResource(R.string.player_more), { panel = Sheet.MORE })
                }
            }
            if (wide) {
                BoxWithConstraints(Modifier.weight(1f).fillMaxWidth().navigationBarsPadding().padding(horizontal = if (tv) 32.dp else 12.dp, vertical = 8.dp)) {
                    val cover = minOf(maxWidth * .34f, maxHeight * .88f, 320.dp)
                    Row(Modifier.fillMaxSize(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(if (tv) 24.dp else 12.dp)) {
                        art(Modifier.size(cover))
                        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).playerChrome().padding(12.dp), verticalArrangement = Arrangement.spacedBy(2.dp), content = body)
                    }
                }
            } else {
                Column(Modifier.weight(1f).fillMaxWidth().navigationBarsPadding().padding(horizontal = 12.dp, vertical = 8.dp)) {
                    BoxWithConstraints(Modifier.weight(1f).fillMaxWidth().padding(bottom = 12.dp), contentAlignment = Alignment.Center) {
                        art(Modifier.size(minOf(maxWidth * .86f, maxHeight, 332.dp)))
                    }
                    Column(Modifier.widthIn(max = 540.dp).fillMaxWidth().align(Alignment.CenterHorizontally).heightIn(max = (conf.screenHeightDp * .78f).dp).verticalScroll(rememberScrollState()).playerChrome().padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(2.dp), content = body)
                }
            }
        } else {
            // Keep a noninteractive cover behind the modal; no stray D-pad focus on hidden playback buttons.
            BoxWithConstraints(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                art(Modifier.size(minOf(maxWidth * .55f, maxHeight * .58f, 280.dp)))
            }
        }
        if (st.error && panel == null) Failed(st, act, Modifier.align(Alignment.Center))
        panel?.let { Side(st, act, it, onNavigate = { next -> panel = next }) { panel = null } }
    }
}
