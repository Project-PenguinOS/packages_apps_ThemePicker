package com.android.customization.gallery.ui

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Typeface
import android.text.format.DateFormat
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import com.android.customization.gallery.SystemClocks
import com.android.compose.ui.graphics.painter.rememberDrawablePainter
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameMillis
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.painter.BitmapPainter
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.PlatformTextStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.coerceAtLeast
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.android.customization.gallery.ClockStyle
import com.android.customization.gallery.CustomClocks
import com.android.customization.gallery.GalleryRenderer
import com.android.customization.gallery.GalleryWallpaper
import com.android.customization.gallery.GalleryWeather
import android.graphics.BitmapFactory
import android.provider.Settings
import android.util.LruCache
import androidx.compose.ui.graphics.CompositingStrategy
import com.android.customization.gallery.GalleryApplier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Paint
import com.android.customization.gallery.GalleryStore
import java.io.File
import java.util.Calendar
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** The flex clock's weight/width presets, heaviest and narrowest first, as SystemUI has them. */
val CLOCK_PRESETS = listOf(800f to 30f, 700f to 55f, 600f to 80f, 500f to 100f, 400f to 108f,
    300f to 116f, 200f to 120f)

fun clockVariation(style: ClockStyle): String {
    val (weight, width) = CLOCK_PRESETS[(style.preset ?: 3).coerceIn(0, CLOCK_PRESETS.size - 1)]
    return "'wght' $weight, 'wdth' $width, 'ROND' ${if (style.rounded) 100 else 0}"
}

private val clockTypeface: Typeface by lazy { Typeface.create("google-sans-flex-clock",
    Typeface.NORMAL) }

/** A still of a wallpaper, drawn off the main thread at the size it is shown. */
@Composable
fun WallpaperImage(
    wallpaper: GalleryWallpaper,
    modifier: Modifier = Modifier,
    weather: GalleryWeather.Snapshot? = null,
    fullScreen: Boolean = false,
    onReady: (() -> Unit)? = null,
) {
    BoxWithConstraints(modifier) {
        val density = LocalDensity.current
        val context = LocalContext.current
        // A card that changes size every frame renders once and scales; at half the display's
        // size, as it is only full screen for a moment.
        val display = context.resources.displayMetrics
        val w = if (fullScreen) display.widthPixels / 2
            else with(density) { maxWidth.roundToPx() }.coerceAtLeast(1)
        val h = if (fullScreen) display.heightPixels / 2
            else with(density) { maxHeight.roundToPx() }.coerceAtLeast(1)
        val bitmap by produceState<Bitmap?>(null, wallpaper, w, h, weather) {
            value = withContext(Dispatchers.Default) {
                Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888).also {
                    GalleryRenderer.draw(context, android.graphics.Canvas(it), wallpaper, w, h,
                        weather = weather)
                }
            }
        }
        if (bitmap != null && onReady != null) LaunchedEffect(Unit) { onReady() }
        bitmap?.let {
            Image(it.asImageBitmap(), null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
        } ?: Box(Modifier.fillMaxSize().background(Color(0xFF1C1C1E)))
    }
}

/** A wallpaper drawn every frame, for kinds that move. */
@Composable
fun LiveWallpaper(
    wallpaper: GalleryWallpaper,
    modifier: Modifier = Modifier,
    weather: GalleryWeather.Snapshot? = null,
    shuffleIndex: Int = 0,
) {
    if (!wallpaper.kind.live || wallpaper.kind == GalleryWallpaper.Kind.SHUFFLE ||
            wallpaper.kind == GalleryWallpaper.Kind.ASTRONOMY) {
        val shown = if (wallpaper.kind == GalleryWallpaper.Kind.SHUFFLE) {
            wallpaper.copy(kind = GalleryWallpaper.Kind.PHOTO, variant = 0,
                photos = listOfNotNull(wallpaper.photos.getOrNull(
                    Math.floorMod(shuffleIndex, wallpaper.photos.size.coerceAtLeast(1)))))
        } else wallpaper
        WallpaperImage(shown, modifier, weather)
        return
    }
    val context = LocalContext.current
    var time by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(wallpaper) {
        while (true) withFrameMillis { time = System.currentTimeMillis() }
    }
    androidx.compose.foundation.Canvas(modifier) {
        drawIntoCanvas {
            GalleryRenderer.draw(context, it.nativeCanvas, wallpaper, size.width.toInt(),
                size.height.toInt(), time, weather = weather)
        }
    }
}

/**
 * The shape of the device's own lock screen. Previews use it so that on tablets and in landscape
 * they match the real screen (and the custom clock frame) instead of a portrait phone.
 */
@Composable
fun lockScreenAspectRatio(): Float {
    val configuration = LocalConfiguration.current
    val metrics = LocalContext.current.resources.displayMetrics
    return remember(configuration.orientation, metrics.widthPixels, metrics.heightPixels) {
        metrics.widthPixels.toFloat() / metrics.heightPixels.coerceAtLeast(1)
    }
}

/** A lightweight stand-in for SystemUI's clock, for tiles, the switcher and customising. */
@Composable
fun ClockText(
    style: ClockStyle,
    heightDp: Dp,
    modifier: Modifier = Modifier,
    fixedTime: Boolean = false,
    onLight: Boolean = false,
) {
    // Another of SystemUI's faces: it draws itself, so its picker thumbnail stands in for it.
    if (style.face == 0 && !style.isDefaultClock) {
        SystemClocks.thumbnail(style.clockId)?.let { thumbnail ->
            val w = thumbnail.intrinsicWidth.coerceAtLeast(1)
            val h = thumbnail.intrinsicHeight.coerceAtLeast(1)
            val toned = style.color?.let { color ->
                remember(style.clockId, color) { SystemClocks.toned(style.clockId!!, color) }
            }
            Image(
                toned?.let { BitmapPainter(it.asImageBitmap()) } ?: rememberDrawablePainter(thumbnail),
                contentDescription = null,
                modifier = modifier.height(if (style.small) heightDp else heightDp * 1.6f)
                    .aspectRatio(w.toFloat() / h),
                contentScale = ContentScale.Fit,
            )
            return
        }
    }
    val context = LocalContext.current
    val text = clockString(context, style.small, fixedTime)
    val color = style.color ?: if (onLight) 0xFF1C1C1E.toInt() else android.graphics.Color.WHITE
    val lines = if (style.small) 1 else 2
    val family = remember(style.preset, style.rounded) { clockFontFamily(clockVariation(style)) }
    val fontScale = LocalDensity.current.fontScale
    val size = (heightDp.value / lines * 0.95f / fontScale).sp
    Text(
        text,
        color = Color(color),
        fontFamily = family,
        fontSize = size,
        lineHeight = size * 0.9f,
        textAlign = TextAlign.Center,
        maxLines = lines,
        softWrap = false,
        style = TextStyle(platformStyle = PlatformTextStyle(includeFontPadding = false)),
        modifier = modifier,
    )
}

private val clockFamilies = HashMap<String, FontFamily>()

/** The system clock font with the preset's axes baked in, which Compose can't set itself. */
private fun clockFontFamily(variation: String): FontFamily =
    clockFamilies.getOrPut(variation) {
        val typeface = CLOCK_FONT_FILES.map(::File).firstOrNull(File::exists)?.let {
            Typeface.Builder(it).setFontVariationSettings(variation).build()
        } ?: clockTypeface
        FontFamily(typeface)
    }

private val CLOCK_FONT_FILES = listOf("/system/fonts/GoogleSansFlexClock-Regular.ttf",
    "/product/fonts/GoogleSansFlexClock-Regular.ttf")

/** A clock thumbnail: SystemUI's own clock, or a custom style cropped to fit. */
@Composable
fun LockClock(
    style: ClockStyle,
    heightDp: Dp,
    widthDp: Dp,
    modifier: Modifier = Modifier,
    fixedTime: Boolean = false,
    onLight: Boolean = false,
) {
    if (style.face <= 0) {
        ClockText(style, heightDp, modifier, fixedTime, onLight)
        return
    }
    val context = LocalContext.current
    val preview by produceState<Bitmap?>(null, style.face, style.color) {
        value = withContext(Dispatchers.Default) {
            CustomClocks.preview(context, style.face, CustomClocks.frame(context).width,
                style.color, trim = true)
        }
    }
    preview?.let {
        Image(it.asImageBitmap(), null, modifier.width(widthDp).height(heightDp),
            contentScale = ContentScale.Fit)
    }
}

/**
 * A custom clock style laid over a full lock screen preview exactly where SystemUI puts it,
 * shrunk with the preview, so cards, customising and the lock screen all match.
 */
@Composable
fun CustomClockLayer(
    style: ClockStyle,
    modifier: Modifier = Modifier,
    tuning: CustomClocks.Tuning? = null,
    onReady: (() -> Unit)? = null,
) {
    val context = LocalContext.current
    val frame = remember(tuning) {
        if (tuning != null) CustomClocks.frame(context, tuning) else CustomClocks.frame(context)
    }
    val color = when {
        tuning?.gradient == true -> tuning.gradientStart
        tuning?.accent == true -> context.getColor(android.R.color.system_accent1_100)
        else -> style.color
    }
    val gradient = tuning?.takeIf { it.gradient }
    val preview by produceState<Bitmap?>(null, style.face, color, frame.width, gradient) {
        value = withContext(Dispatchers.Default) {
            CustomClocks.preview(context, style.face, frame.width, color, gradient = gradient)
        }
    }
    if (preview != null && onReady != null) LaunchedEffect(Unit) { onReady() }
    BoxWithConstraints(modifier.fillMaxSize()) {
        val bitmap = preview ?: return@BoxWithConstraints
        val k = constraints.maxWidth / context.resources.displayMetrics.widthPixels.toFloat()
        val density = LocalDensity.current
        Image(
            bitmap.asImageBitmap(), null,
            Modifier
                .offset { IntOffset((frame.side * k).toInt(), (frame.top * k).toInt()) }
                .size(with(density) { (frame.width * k).toDp() },
                    with(density) { (bitmap.height * k).toDp() })
                .graphicsLayer {
                    transformOrigin = TransformOrigin(
                        if (CustomClocks.isStartAligned(style.face)) 0f else 0.5f, 0f)
                    scaleX = frame.scale
                    scaleY = frame.scale
                    alpha = frame.alpha
                },
            contentScale = ContentScale.FillBounds,
        )
    }
}

fun clockString(context: Context, small: Boolean, fixedTime: Boolean): String {
    val now = Calendar.getInstance()
    val hour = if (fixedTime) 9 else if (DateFormat.is24HourFormat(context))
        now.get(Calendar.HOUR_OF_DAY) else (now.get(Calendar.HOUR) + 11) % 12 + 1
    val minute = if (fixedTime) 41 else now.get(Calendar.MINUTE)
    return if (small) "%d:%02d".format(hour, minute) else "%02d\n%02d".format(hour, minute)
}

/** A phone-shaped preview of a lock screen, as the gallery and switcher show them. */
@Composable
fun LockScreenCard(
    wallpaper: GalleryWallpaper,
    clock: ClockStyle,
    modifier: Modifier = Modifier,
    live: Boolean = false,
    fixedTime: Boolean = true,
    corner: Dp = 24.dp,
    weather: GalleryWeather.Snapshot? = null,
    onClick: (() -> Unit)? = null,
    fullScreen: Boolean = false,
    onReady: (() -> Unit)? = null,
) {
    val shape = RoundedCornerShape(corner.coerceAtLeast(0.dp))
    var wallpaperReady by remember { mutableStateOf(false) }
    var clockReady by remember { mutableStateOf(clock.face == 0) }
    if (wallpaperReady && clockReady && onReady != null) LaunchedEffect(Unit) { onReady() }
    val onLight = rememberTopLight(wallpaper)
    val glass = rememberClockGlass()
    val subject = rememberDepthSubject(wallpaper)
    BoxWithConstraints(
        modifier
            .clip(shape)
            .border(1.dp, Color(0x33FFFFFF), shape)
            .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier)
    ) {
        // The still stays underneath, so turning live never flashes an empty card.
        WallpaperImage(wallpaper, Modifier.fillMaxSize(), weather, fullScreen) {
            wallpaperReady = true
        }
        if (live && wallpaper.isAnimated) LiveWallpaper(wallpaper, Modifier.fillMaxSize(), weather)
        if (clock.face > 0) {
            GlassClock(wallpaper, weather, glass) {
                CustomClockLayer(clock) { clockReady = true }
            }
            subject?.let { DepthSubject(it) }
            return@BoxWithConstraints
        }
        val clockHeight = maxHeight * if (clock.small) 0.06f else 0.24f
        val dateSize = (maxWidth.value * 0.055f).sp
        val top = maxHeight * 0.1f
        GlassClock(wallpaper, weather, glass) {
            Column(
                Modifier.fillMaxWidth().padding(top = top),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text(
                    dateString(),
                    color = if (onLight) Color(0xFF1C1C1E) else Color.White,
                    fontSize = dateSize,
                    fontWeight = FontWeight.Medium,
                )
                ClockText(clock, clockHeight, fixedTime = fixedTime, onLight = onLight)
            }
        }
        subject?.let { DepthSubject(it) }
    }
}

/** Whether the lock screen clock is drawn as glass (the picker's clock glass switch). */
@Composable
private fun rememberClockGlass(): Boolean {
    val context = LocalContext.current
    return remember {
        Settings.Secure.getInt(context.contentResolver, "lock_screen_clock_glass", 0) != 0
    }
}

/**
 * The depth subject cut from [wallpaper] when it was applied: the copy the gallery kept for it, or
 * SystemUI's own while it is the lock screen on now. Null for a photo never applied with depth.
 */
@Composable
internal fun rememberDepthSubject(wallpaper: GalleryWallpaper, sampleSize: Int = 2): Bitmap? {
    val context = LocalContext.current
    val subject by produceState<Bitmap?>(null, wallpaper, sampleSize) {
        value = if (!wallpaper.depth || wallpaper.kind.live) null else withContext(Dispatchers.IO) {
            val store = GalleryStore.get(context)
            val kept = store.depthSubjectFile(wallpaper)
            val path = if (kept.exists()) kept.path else {
                val current = store.lockScreens.firstOrNull { it.id == store.currentId }
                val resolver = context.contentResolver
                val system = Settings.System.getString(resolver, GalleryApplier.DEPTH_SUBJECT)
                if (current?.wallpaper != wallpaper || system.isNullOrEmpty() ||
                        Settings.System.getInt(resolver, "depth_wallpaper_enabled", 0) == 0) {
                    null
                } else {
                    // Applied before the gallery kept subjects: keep this one now.
                    store.keepDepthSubject(wallpaper, system)
                    system
                }
            }
            path?.let {
                val options = BitmapFactory.Options().apply { inSampleSize = sampleSize }
                runCatching { BitmapFactory.decodeFile(it, options) }.getOrNull()
            }
        }
    }
    return subject
}

@Composable
internal fun DepthSubject(subject: Bitmap) {
    Image(subject.asImageBitmap(), null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
}

/** Draws [content] (the clock) as the lock screen's clock glass when [glass] is on. */
@Composable
private fun GlassClock(
    wallpaper: GalleryWallpaper,
    weather: GalleryWeather.Snapshot?,
    glass: Boolean,
    content: @Composable () -> Unit,
) {
    if (!glass) {
        content()
        return
    }
    val blurred = rememberGlassWallpaper(wallpaper, weather)
    Box(
        Modifier.fillMaxSize().graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
    ) {
        blurred?.let {
            Image(it.asImageBitmap(), null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
        }
        Box(Modifier.fillMaxSize().background(Color.White.copy(alpha = 0.22f)))
        Box(
            Modifier.fillMaxSize().drawWithContent {
                val mask = Paint().apply { blendMode = BlendMode.DstIn }
                drawIntoCanvas { it.saveLayer(Rect(Offset.Zero, size), mask) }
                drawContent()
                drawIntoCanvas { it.restore() }
            }
        ) { content() }
    }
}

private val glassWallpapers = object : LruCache<GalleryWallpaper, Bitmap>(8) {}

/** [wallpaper] drawn at a sixth of the screen and blurred, shared by every card showing it. */
@Composable
private fun rememberGlassWallpaper(
    wallpaper: GalleryWallpaper,
    weather: GalleryWeather.Snapshot?,
): Bitmap? {
    val context = LocalContext.current
    val blurred by produceState(glassWallpapers.get(wallpaper), wallpaper) {
        if (value != null) return@produceState
        value = withContext(Dispatchers.Default) {
            val display = context.resources.displayMetrics
            val w = (display.widthPixels / 6).coerceAtLeast(1)
            val h = (display.heightPixels / 6).coerceAtLeast(1)
            val small = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
            GalleryRenderer.draw(context, android.graphics.Canvas(small), wallpaper, w, h,
                weather = weather)
            GalleryApplier.blur(small, 4f).also { glassWallpapers.put(wallpaper, it) }
        }
    }
    return blurred
}

/** The clock turns dark over light wallpapers, as the real one does. */
@Composable
fun rememberTopLight(wallpaper: GalleryWallpaper): Boolean {
    val context = LocalContext.current
    val light by produceState(false, wallpaper) {
        value = withContext(Dispatchers.Default) { GalleryRenderer.isTopLight(context, wallpaper) }
    }
    return light
}

fun dateString(): String =
    DateFormat.format(DateFormat.getBestDateTimePattern(java.util.Locale.getDefault(),
        "EEEdMMM"), System.currentTimeMillis()).toString()

/** A round source button at the top of the gallery, drawn from the wallpaper it opens. */
@Composable
fun SourceButton(label: String, preview: GalleryWallpaper?, icon: ImageVector?,
        onClick: () -> Unit) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = Modifier.padding(horizontal = 6.dp).clickable(onClick = onClick),
    ) {
        Box(
            Modifier.size(76.dp).clip(CircleShape).background(Color(0xFF2C2C2E))
                .border(1.dp, Color(0x22FFFFFF), CircleShape),
            contentAlignment = Alignment.Center,
        ) {
            if (preview != null) WallpaperImage(preview, Modifier.fillMaxSize())
            if (icon != null) {
                Icon(icon, null, tint = Color.White, modifier = Modifier.size(32.dp))
            }
        }
        Text(label, color = Color.White, fontSize = 14.sp,
            modifier = Modifier.padding(top = 8.dp))
    }
}
