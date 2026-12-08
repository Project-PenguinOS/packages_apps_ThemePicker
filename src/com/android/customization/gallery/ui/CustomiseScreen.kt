package com.android.customization.gallery.ui

import android.provider.Settings
import android.app.WallpaperManager
import android.graphics.drawable.BitmapDrawable
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.ui.text.style.TextOverflow
import com.android.customization.gallery.SystemClocks
import com.android.compose.ui.graphics.painter.rememberDrawablePainter
import androidx.compose.ui.layout.ContentScale
import androidx.compose.foundation.Image
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AddPhotoAlternate
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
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
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import com.android.customization.gallery.ClockStyle
import com.android.customization.gallery.CustomClocks
import com.android.customization.gallery.GalleryEffect
import com.android.customization.gallery.GalleryRenderer
import com.android.customization.gallery.GalleryStore
import com.android.customization.gallery.GalleryWallpaper
import com.android.customization.gallery.GalleryWallpaper.Kind
import com.android.customization.gallery.GalleryWallpaper.Shuffle
import com.android.customization.gallery.GalleryWeather
import com.android.customization.gallery.HomeStyle
import com.android.customization.gallery.LockScreen
import com.android.customization.picker.quickaffordance.domain.interactor.KeyguardQuickAffordancePickerInteractor
import com.android.themepicker.R
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private val CLOCK_COLOURS = listOf(null, 0xFFFFFFFF.toInt(), 0xFFFFD60A.toInt(),
    0xFFFF9F0A.toInt(), 0xFFFF6482.toInt(), 0xFFBF5AF2.toInt(), 0xFF64D2FF.toInt(),
    0xFF30D158.toInt(), 0xFF8E8E93.toInt(), 0xFF1C1C1E.toInt())
private val ACCENT = Color(0xFF0A84FF)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CustomiseScreen(
    initial: LockScreen,
    isNew: Boolean,
    affordanceInteractor: KeyguardQuickAffordancePickerInteractor,
    onCancel: () -> Unit,
    onDone: (LockScreen, CustomClocks.Tuning) -> Unit,
    initialSheet: String? = null,
    /** Set from "Lock screen" in Wallpaper and style: never touch the home screen. */
    lockOnly: Boolean = false,
) {
    val context = LocalContext.current
    var wallpaper by remember { mutableStateOf(initial.wallpaper) }
    var clock by remember {
        mutableStateOf(
            initial.clock.let {
                if (it.face == 0 && it.clockId == null) it.copy(clockId = SystemClocks.selectedId)
                else it
            }
        )
    }
    var tuning by remember { mutableStateOf(CustomClocks.Tuning.load(context)) }
    var sheet by remember { mutableStateOf(initialSheet) }
    var askHome by remember { mutableStateOf(false) }
    var weather by remember { mutableStateOf<GalleryWeather.Snapshot?>(null) }
    LaunchedEffect(Unit) {
        weather = withContext(Dispatchers.IO) { GalleryWeather.query(context) }
    }
    // The preview is already on screen from the switcher; only the controls fade in.
    val appear = remember { Animatable(0f) }
    LaunchedEffect(Unit) { appear.animateTo(1f, tween(320, delayMillis = 60)) }

    Box(Modifier.fillMaxSize().background(Color.Black)) {
        LiveWallpaper(wallpaper, Modifier.fillMaxSize(), weather)
        // A photo can be zoomed and moved; drawn from the photo itself so it follows the fingers.
        val isPhoto = wallpaper.kind == Kind.PHOTO
        val frame = rememberPhotoFrame(wallpaper)
        if (isPhoto) FramedPhoto(wallpaper, frame, Modifier.fillMaxSize())
        val effect = GalleryEffect.of(wallpaper.effect)
        // Any still wall can take an effect; the ones that are not photos are drawn to a file.
        val source by produceState<String?>(null, wallpaper.copy(effect = 0, depth = false)) {
            value = withContext(Dispatchers.IO) {
                runCatching { GalleryRenderer.effectSource(context, wallpaper) }.getOrNull()
            }
        }
        val photo = source
        if (effect != GalleryEffect.NONE && photo != null && !frame.moving) {
            EffectPreview(photo, effect, Modifier.fillMaxSize())
        }
        if (isPhoto) {
            Box(Modifier.fillMaxSize().photoFraming(wallpaper, frame) { wallpaper = it })
        }
        val onLight = rememberTopLight(wallpaper)
        if (clock.face > 0) {
            CustomClockLayer(clock, tuning = tuning)
            // The clock area stays tappable, as iOS lets you tap the clock to edit it.
            Box(Modifier.fillMaxWidth().fillMaxHeight(0.3f).clickable { sheet = "clock" })
        } else BoxWithConstraints(Modifier.fillMaxSize()) {
            // Same proportions as the switcher's cards, so zooming in lines up.
            val screenHeight = maxHeight
            val dateSize = (maxWidth.value * 0.055f).sp
            Column(
                Modifier.fillMaxWidth().padding(top = maxHeight * 0.1f),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text(dateString(), color = if (onLight) Color(0xFF1C1C1E) else Color.White,
                    fontSize = dateSize, fontWeight = FontWeight.Medium)
                // Framed, as iOS marks what can be edited.
                Box(
                    Modifier.clip(RoundedCornerShape(16.dp))
                        .border(1.dp, Color(0x66FFFFFF).copy(alpha = 0.4f * appear.value),
                            RoundedCornerShape(16.dp))
                        .background(Color(0x14FFFFFF).copy(alpha = 0.08f * appear.value))
                        .clickable { sheet = "clock" }
                        .padding(horizontal = 16.dp),
                ) {
                    ClockText(clock, screenHeight * if (clock.small) 0.06f else 0.24f,
                        fixedTime = false, onLight = onLight)
                }
            }
        }

        // The subject over the clock, as on the lock screen, once this photo was applied with it.
        rememberDepthSubject(wallpaper, sampleSize = 1)?.let { if (!frame.moving) DepthSubject(it) }

        Row(
            Modifier.statusBarsPadding().fillMaxWidth().padding(horizontal = 20.dp,
                vertical = 12.dp).alpha(appear.value),
        ) {
            Pill(stringResource(android.R.string.cancel), Color(0xCC2C2C2E), onCancel)
            Spacer(Modifier.weight(1f))
            Pill(stringResource(if (isNew) R.string.gallery_add else R.string.gallery_done),
                ACCENT) {
                // An effect plays from the lock screen into the home screen, so it's a pair.
                if (wallpaper.effect != 0) {
                    onDone(initial.copy(wallpaper = wallpaper, clock = clock,
                        home = HomeStyle.PAIR), tuning)
                } else if (lockOnly) {
                    onDone(initial.copy(wallpaper = wallpaper, clock = clock,
                        home = HomeStyle.KEEP), tuning)
                } else askHome = true
            }
        }

        Column(
            Modifier.align(Alignment.BottomCenter).fillMaxWidth()
                .background(Brush.verticalGradient(listOf(Color.Transparent,
                    Color(0xCC000000))))
                .navigationBarsPadding().padding(bottom = 16.dp, top = 40.dp)
                .alpha(appear.value),
        ) {
            KindControls(wallpaper) { wallpaper = it }
            Row(
                Modifier.fillMaxWidth().padding(top = 16.dp),
                horizontalArrangement = Arrangement.SpaceEvenly,
            ) {
                RoundAction(Icons.Rounded.Schedule, stringResource(R.string.gallery_clock)) {
                    sheet = "clock"
                }
                RoundAction(Icons.Rounded.Bolt, stringResource(R.string.gallery_shortcuts)) {
                    sheet = "shortcuts"
                }
            }
        }
    }

    if (sheet == "clock") {
        ModalBottomSheet(onDismissRequest = { sheet = null }, containerColor = Color(0xFF1C1C1E)) {
            ClockSheet(clock, tuning, { clock = it }, { tuning = it })
        }
    }
    if (sheet == "shortcuts") {
        ModalBottomSheet(onDismissRequest = { sheet = null }, containerColor = Color(0xFF1C1C1E)) {
            ShortcutsSheet(affordanceInteractor)
        }
    }
    if (askHome) {
        HomeDialog(wallpaper, initial.homePhoto, onDismiss = { askHome = false }) { home, photo ->
            askHome = false
            onDone(initial.copy(wallpaper = wallpaper, clock = clock, home = home,
                homePhoto = photo ?: initial.homePhoto), tuning)
        }
    }
}

@Composable
private fun Pill(text: String, color: Color, onClick: () -> Unit) {
    Box(
        Modifier.clip(RoundedCornerShape(22.dp)).background(color).clickable(onClick = onClick)
            .padding(horizontal = 20.dp, vertical = 10.dp),
    ) {
        Text(text, color = Color.White, fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
    }
}

@Composable
private fun RoundAction(icon: ImageVector, label: String, onClick: () -> Unit) {
    Column(horizontalAlignment = Alignment.CenterHorizontally,
        modifier = Modifier.clickable(onClick = onClick)) {
        Box(Modifier.size(52.dp).clip(CircleShape).background(Color(0x993A3A3C)),
            contentAlignment = Alignment.Center) {
            Icon(icon, null, tint = Color.White, modifier = Modifier.size(24.dp))
        }
        Text(label, color = Color.White, fontSize = 13.sp, modifier = Modifier.padding(top = 6.dp))
    }
}

@Composable
private fun Chips(labels: List<String>, selected: Int, onSelect: (Int) -> Unit) {
    Row(
        Modifier.fillMaxWidth().horizontalScroll(rememberScrollState())
            .padding(horizontal = 16.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        labels.forEachIndexed { i, label ->
            val on = i == selected
            Box(
                Modifier.clip(RoundedCornerShape(18.dp))
                    .background(if (on) Color.White else Color(0x993A3A3C))
                    .clickable { onSelect(i) }.padding(horizontal = 16.dp, vertical = 8.dp),
            ) {
                Text(label, color = if (on) Color.Black else Color.White, fontSize = 15.sp,
                    fontWeight = FontWeight.Medium)
            }
        }
    }
}

@Composable
private fun Swatches(colors: List<Int?>, selected: Int?, onSelect: (Int?) -> Unit) {
    Row(
        Modifier.fillMaxWidth().horizontalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        colors.forEach { c ->
            val on = c == selected
            Box(
                Modifier.size(38.dp).clip(CircleShape)
                    .border(if (on) 3.dp else 1.dp, if (on) Color.White else Color(0x55FFFFFF),
                        CircleShape)
                    .padding(if (on) 5.dp else 0.dp).clip(CircleShape)
                    .background(if (c == null) Brush.sweepGradient(listOf(Color.Red,
                        Color.Yellow, Color.Green, Color.Cyan, Color.Blue, Color.Magenta,
                        Color.Red)) else SolidColor(Color(c)))
                    .clickable { onSelect(c) },
            )
        }
    }
}

@Composable
private fun KindControls(wallpaper: GalleryWallpaper, onChange: (GalleryWallpaper) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        when (wallpaper.kind) {
            Kind.PHOTO -> {
                Chips(listOf(stringResource(R.string.gallery_filter_natural),
                    stringResource(R.string.gallery_filter_mono),
                    stringResource(R.string.gallery_filter_duotone),
                    stringResource(R.string.gallery_filter_wash)), wallpaper.variant) {
                    onChange(wallpaper.copy(variant = it))
                }
            }
            Kind.SHUFFLE -> Chips(listOf(stringResource(R.string.gallery_shuffle_tap),
                stringResource(R.string.gallery_shuffle_lock),
                stringResource(R.string.gallery_shuffle_hourly),
                stringResource(R.string.gallery_shuffle_daily)), wallpaper.shuffle.ordinal) {
                onChange(wallpaper.copy(shuffle = Shuffle.entries[it]))
            }
            Kind.COLOUR -> {
                Swatches(GalleryRenderer.COLOURS.toList(), wallpaper.colors.firstOrNull()) {
                    onChange(wallpaper.copy(colors = listOfNotNull(it)))
                }
                Chips(listOf(stringResource(R.string.gallery_colour_vibrant),
                    stringResource(R.string.gallery_colour_tone),
                    stringResource(R.string.gallery_colour_deep),
                    stringResource(R.string.gallery_colour_solid)), wallpaper.variant) {
                    onChange(wallpaper.copy(variant = it))
                }
            }
            Kind.EMOJI -> {
                Box(
                    Modifier.padding(horizontal = 16.dp).fillMaxWidth()
                        .clip(RoundedCornerShape(14.dp)).background(Color(0x993A3A3C))
                        .padding(horizontal = 16.dp, vertical = 10.dp),
                ) {
                    BasicTextField(
                        value = wallpaper.emojis,
                        onValueChange = { text ->
                            val emojis = GalleryRenderer.splitEmoji(text).take(6)
                            onChange(wallpaper.copy(emojis = emojis.joinToString("")))
                        },
                        textStyle = TextStyle(fontSize = 26.sp, color = Color.White,
                            textAlign = TextAlign.Center),
                        cursorBrush = SolidColor(Color.White),
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
                Chips(listOf(stringResource(R.string.gallery_emoji_small),
                    stringResource(R.string.gallery_emoji_medium),
                    stringResource(R.string.gallery_emoji_large),
                    stringResource(R.string.gallery_emoji_rings),
                    stringResource(R.string.gallery_emoji_spiral)), wallpaper.variant) {
                    onChange(wallpaper.copy(variant = it))
                }
                Swatches(listOf(0xFFBFE3F2.toInt(), 0xFFF6D7E0.toInt(), 0xFFF3D36B.toInt(),
                    0xFFC8E6C9.toInt(), 0xFFE1D5F5.toInt(), 0xFF1D3B5A.toInt(),
                    0xFF2B2B2B.toInt(), 0xFFFFFFFF.toInt()), wallpaper.colors.firstOrNull()) {
                    onChange(wallpaper.copy(colors = listOfNotNull(it)))
                }
            }
            Kind.KALEIDOSCOPE -> Chips(listOf("6", "8", "12"), wallpaper.variant) {
                onChange(wallpaper.copy(variant = it))
            }
            Kind.ASTRONOMY -> Chips(listOf(stringResource(R.string.gallery_astro_earth),
                stringResource(R.string.gallery_astro_earth_detail),
                stringResource(R.string.gallery_astro_moon),
                stringResource(R.string.gallery_astro_moon_detail),
                stringResource(R.string.gallery_astro_solar),
                stringResource(R.string.gallery_astro_mars)), wallpaper.variant) {
                onChange(wallpaper.copy(variant = it))
            }
            Kind.BUBBLES, Kind.STRIPES, Kind.WAVES, Kind.PETALS -> {
                val count = when (wallpaper.kind) {
                    Kind.BUBBLES -> GalleryRenderer.BUBBLE_VARIANTS
                    Kind.STRIPES -> GalleryRenderer.STRIPE_VARIANTS
                    Kind.WAVES -> GalleryRenderer.WAVE_VARIANTS
                    else -> GalleryRenderer.PETAL_VARIANTS
                }
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.Center,
                ) {
                    repeat(count) { i ->
                        Box(
                            Modifier.padding(horizontal = 6.dp).width(44.dp).aspectRatio(0.5f)
                                .clip(RoundedCornerShape(10.dp))
                                .border(if (i == wallpaper.variant) 2.dp else 1.dp,
                                    if (i == wallpaper.variant) Color.White else Color(0x55FFFFFF),
                                    RoundedCornerShape(10.dp))
                                .clickable { onChange(wallpaper.copy(variant = i)) },
                        ) {
                            WallpaperImage(wallpaper.copy(variant = i), Modifier.fillMaxSize())
                        }
                    }
                }
            }
            Kind.WEATHER -> {}
            Kind.PAPER -> {
                // Choose among the wallpaper's own set: the Collections or the PenguinOS walls.
                val collection = GalleryRenderer.isCollectionPaper(wallpaper.variant)
                val variants =
                    if (collection) 0 until GalleryRenderer.PAPER_COLLECTIONS
                    else GalleryRenderer.PAPER_COLLECTIONS until GalleryRenderer.PAPERS.size
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Center) {
                    variants.forEach { i ->
                        Box(
                            Modifier.padding(horizontal = 6.dp).width(44.dp).aspectRatio(0.5f)
                                .clip(RoundedCornerShape(10.dp))
                                .border(if (i == wallpaper.variant) 2.dp else 1.dp,
                                    if (i == wallpaper.variant) Color.White else Color(0x55FFFFFF),
                                    RoundedCornerShape(10.dp))
                                .clickable { onChange(wallpaper.copy(variant = i)) },
                        ) {
                            WallpaperImage(wallpaper.copy(variant = i), Modifier.fillMaxSize())
                        }
                    }
                }
            }
        }
        // Depth and the unlock effects work from a still image, which every wall but the
        // moving and shuffling ones can give.
        if (!wallpaper.kind.live) {
            Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp),
                verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(stringResource(R.string.gallery_depth), color = Color.White,
                        fontSize = 16.sp, fontWeight = FontWeight.Medium)
                    Text(stringResource(R.string.gallery_depth_summary),
                        color = Color(0xB3FFFFFF), fontSize = 13.sp)
                }
                Switch(wallpaper.depth, { onChange(wallpaper.copy(depth = it)) },
                    colors = switchColors())
            }
            Text(stringResource(R.string.gallery_effect), color = Color.White,
                fontSize = 16.sp, fontWeight = FontWeight.Medium,
                modifier = Modifier.padding(horizontal = 20.dp))
            Chips(GalleryEffect.entries.map { stringResource(it.label) }, wallpaper.effect) {
                onChange(wallpaper.copy(effect = it))
            }
        }
    }
}

@Composable
private fun ClockSheet(
    clock: ClockStyle,
    tuning: CustomClocks.Tuning,
    onChange: (ClockStyle) -> Unit,
    onTuning: (CustomClocks.Tuning) -> Unit,
) {
    val context = LocalContext.current
    val styles by produceState(emptyList<String>()) {
        value = withContext(Dispatchers.IO) { CustomClocks.names(context) }
    }
    // Kept to half the screen and scrolled inside, so the clock preview above stays in view.
    val maxHeight = (LocalConfiguration.current.screenHeightDp * 0.5f).dp
    Column(Modifier.fillMaxWidth().heightIn(max = maxHeight)
        .verticalScroll(rememberScrollState()).navigationBarsPadding().padding(bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)) {
        // SystemUI's own faces first, where its default clock was, then the custom styles.
        val systemFaces = SystemClocks.faces
        val entries =
            remember(styles, systemFaces) {
                val system =
                    if (systemFaces.isEmpty()) {
                        styles.take(1).map { ClockEntry(0, null, it, null) }
                    } else {
                        systemFaces.map { ClockEntry(0, it.id, it.name, it.thumbnail) }
                    }
                system + styles.drop(1).mapIndexed { i, name -> ClockEntry(i + 1, null, name, null) }
            }
        if (entries.size > 1) {
            Text(stringResource(R.string.gallery_clock_style), color = Color.White,
                fontSize = 20.sp, fontWeight = FontWeight.Bold,
                modifier = Modifier.padding(horizontal = 20.dp))
            LazyRow(
                contentPadding = PaddingValues(horizontal = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                items(entries) { entry ->
                    val on = clock.face == entry.face && (entry.face > 0 ||
                        (clock.clockId ?: ClockStyle.DEFAULT_CLOCK_ID) ==
                            (entry.clockId ?: ClockStyle.DEFAULT_CLOCK_ID))
                    Column(horizontalAlignment = Alignment.CenterHorizontally,
                        modifier = Modifier.width(104.dp)
                            .clickable {
                                onChange(clock.copy(face = entry.face, clockId = entry.clockId))
                            }) {
                        Box(
                            Modifier.fillMaxWidth().height(96.dp)
                                .clip(RoundedCornerShape(14.dp))
                                .background(if (on) Color(0xFF48484A) else Color(0xFF2C2C2E))
                                .border(if (on) 2.dp else 0.dp,
                                    if (on) Color.White else Color.Transparent,
                                    RoundedCornerShape(14.dp))
                                .padding(6.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            val thumbnail = entry.thumbnail
                            if (thumbnail != null) {
                                Image(rememberDrawablePainter(thumbnail), contentDescription = null,
                                    modifier = Modifier.fillMaxSize(),
                                    contentScale = ContentScale.Fit)
                            } else {
                                LockClock(
                                    clock.copy(face = entry.face, clockId = null,
                                        small = entry.face == 0),
                                    if (entry.face == 0) 30.dp else 84.dp, 92.dp,
                                    fixedTime = entry.face == 0)
                            }
                        }
                        Text(entry.name, color = Color.White, fontSize = 12.sp, maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.padding(top = 4.dp))
                    }
                }
            }
        }
        // The font presets and rounding only mean anything to the default flex clock.
        if (clock.isDefaultClock) {
            Text(stringResource(R.string.gallery_clock_font), color = Color.White,
                fontSize = 20.sp, fontWeight = FontWeight.Bold,
                modifier = Modifier.padding(horizontal = 20.dp))
            Row(
                Modifier.fillMaxWidth().horizontalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                CLOCK_PRESETS.indices.forEach { i ->
                    val on = (clock.preset ?: 3) == i
                    Box(
                        Modifier.size(width = 64.dp, height = 72.dp)
                            .clip(RoundedCornerShape(14.dp))
                            .background(if (on) Color(0xFF48484A) else Color(0xFF2C2C2E))
                            .border(if (on) 2.dp else 0.dp,
                                if (on) Color.White else Color.Transparent,
                                RoundedCornerShape(14.dp))
                            .clickable { onChange(clock.copy(preset = i)) },
                        contentAlignment = Alignment.Center,
                    ) {
                        ClockText(ClockStyle(preset = i, rounded = clock.rounded, small = true),
                            30.dp, fixedTime = true)
                    }
                }
            }
            Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp),
                verticalAlignment = Alignment.CenterVertically) {
                Text(stringResource(R.string.gallery_clock_rounded), color = Color.White,
                    fontSize = 16.sp, modifier = Modifier.weight(1f))
                Switch(clock.rounded, { onChange(clock.copy(rounded = it)) },
                    colors = switchColors())
            }
        }
        // Some custom styles keep their own colours on the lock screen.
        if (clock.face == 0 || CustomClocks.isColourable(clock.face)) {
            Text(stringResource(R.string.gallery_clock_colour), color = Color.White,
                fontSize = 20.sp, fontWeight = FontWeight.Bold,
                modifier = Modifier.padding(horizontal = 20.dp))
            if (clock.face > 0) {
                val mode = when {
                    tuning.gradient -> 2
                    tuning.accent -> 1
                    else -> 0
                }
                Chips(listOf(stringResource(R.string.gallery_clock_colour_custom),
                    stringResource(R.string.gallery_clock_colour_accent),
                    stringResource(R.string.gallery_clock_colour_gradient)), mode) {
                    onTuning(tuning.copy(accent = it == 1, gradient = it == 2))
                }
            }
            if (clock.face == 0 || (!tuning.accent && !tuning.gradient)) {
                Swatches(CLOCK_COLOURS, clock.color) { onChange(clock.copy(color = it)) }
            }
            if (clock.face > 0 && tuning.gradient) {
                SheetLabel(stringResource(R.string.gallery_clock_gradient_start))
                Swatches(GRADIENT_COLOURS, tuning.gradientStart) {
                    onTuning(tuning.copy(gradientStart = it ?: tuning.gradientStart))
                }
                SheetLabel(stringResource(R.string.gallery_clock_gradient_end))
                Swatches(GRADIENT_COLOURS, tuning.gradientEnd) {
                    onTuning(tuning.copy(gradientEnd = it ?: tuning.gradientEnd))
                }
                TuningSlider(stringResource(R.string.gallery_clock_gradient_position),
                    tuning.gradientAnchorY, 0..100, "%") {
                    onTuning(tuning.copy(gradientAnchorY = it))
                }
                TuningSlider(stringResource(R.string.gallery_clock_gradient_spread),
                    tuning.gradientRadius, 25..200, "%") {
                    onTuning(tuning.copy(gradientRadius = it))
                }
            }
        }
        // Glass: the lock screen clock filled with the blurred wallpaper instead of a colour.
        // SystemUI reads the same secure setting for every clock face.
        var glass by remember {
            mutableStateOf(Settings.Secure.getInt(context.contentResolver, CLOCK_GLASS_SETTING, 0) != 0)
        }
        TuningSwitch(stringResource(R.string.gallery_clock_glass), glass) {
            glass = it
            Settings.Secure.putInt(context.contentResolver, CLOCK_GLASS_SETTING, if (it) 1 else 0)
        }
        // Only the time gets the glass; the date and weather stay plain and sharp.
        if (glass) {
            var clockOnly by remember {
                mutableStateOf(
                    Settings.Secure.getInt(context.contentResolver, CLOCK_GLASS_CLOCK_ONLY_SETTING, 0)
                        != 0
                )
            }
            TuningSwitch(stringResource(R.string.gallery_clock_glass_clock_only), clockOnly) {
                clockOnly = it
                Settings.Secure.putInt(
                    context.contentResolver,
                    CLOCK_GLASS_CLOCK_ONLY_SETTING,
                    if (it) 1 else 0,
                )
            }
        }
        // Pixel style: the clock turns small when notifications show instead of staying large.
        var pixelDynamic by remember {
            mutableStateOf(
                Settings.Secure.getInt(context.contentResolver, PIXEL_DYNAMIC_CLOCK_SETTING, 0) != 0
            )
        }
        TuningSwitch(stringResource(R.string.gallery_clock_pixel_dynamic), pixelDynamic) {
            pixelDynamic = it
            Settings.Secure.putInt(
                context.contentResolver, PIXEL_DYNAMIC_CLOCK_SETTING, if (it) 1 else 0)
        }
        if (clock.face > 0) {
            Text(stringResource(R.string.gallery_clock_adjust), color = Color.White,
                fontSize = 20.sp, fontWeight = FontWeight.Bold,
                modifier = Modifier.padding(horizontal = 20.dp))
            TuningSlider(stringResource(R.string.gallery_clock_size), tuning.scale, 50..150, "%") {
                onTuning(tuning.copy(scale = it))
            }
            TuningSlider(stringResource(R.string.gallery_clock_opacity), tuning.opacity, 0..100,
                "%") { onTuning(tuning.copy(opacity = it)) }
            TuningSlider(stringResource(R.string.gallery_clock_margin_top), tuning.marginTop,
                0..100, " dp") { onTuning(tuning.copy(marginTop = it)) }
            TuningSlider(stringResource(R.string.gallery_clock_margin_start), tuning.marginStart,
                -100..100, " dp") { onTuning(tuning.copy(marginStart = it)) }
            TuningSwitch(stringResource(R.string.gallery_clock_album_art),
                tuning.albumArtColour) { onTuning(tuning.copy(albumArtColour = it)) }
            TuningSwitch(stringResource(R.string.gallery_clock_aod_animation),
                tuning.aodAnimation) { onTuning(tuning.copy(aodAnimation = it)) }
            TuningSwitch(stringResource(R.string.gallery_clock_wobble), tuning.wobbleOnCharge) {
                onTuning(tuning.copy(wobbleOnCharge = it))
            }
            TuningSwitch(stringResource(R.string.gallery_clock_weather), tuning.weather) {
                onTuning(tuning.copy(weather = it))
            }
        }
        if (clock.face == 0) {
            Chips(listOf(stringResource(R.string.gallery_clock_large),
                stringResource(R.string.gallery_clock_small)), if (clock.small) 1 else 0) {
                onChange(clock.copy(small = it == 1))
            }
        }
    }
}

private const val CLOCK_GLASS_SETTING = "lock_screen_clock_glass"
private const val CLOCK_GLASS_CLOCK_ONLY_SETTING = "lock_screen_clock_glass_clock_only"
private const val PIXEL_DYNAMIC_CLOCK_SETTING = "lock_screen_clock_pixel_dynamic"

private val GRADIENT_COLOURS = listOf(0xFF00E5FF.toInt(), 0xFFFF2DAA.toInt(),
    0xFFFFD60A.toInt(), 0xFFFF9F0A.toInt(), 0xFF30D158.toInt(), 0xFFBF5AF2.toInt(),
    0xFF0A84FF.toInt(), 0xFFFFFFFF.toInt())

@Composable
private fun switchColors() = SwitchDefaults.colors(
    checkedThumbColor = Color.White,
    checkedTrackColor = ACCENT,
    checkedBorderColor = ACCENT,
    uncheckedThumbColor = Color(0xFFAEAEB2),
    uncheckedTrackColor = Color(0xFF3A3A3C),
    uncheckedBorderColor = Color(0xFF3A3A3C),
)

@Composable
private fun SheetLabel(text: String) {
    Text(text, color = Color(0xB3FFFFFF), fontSize = 14.sp,
        modifier = Modifier.padding(horizontal = 20.dp))
}

@Composable
private fun TuningSlider(
    label: String,
    value: Int,
    range: IntRange,
    unit: String,
    onChange: (Int) -> Unit,
) {
    Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(label, color = Color.White, fontSize = 16.sp, modifier = Modifier.weight(1f))
            Text("$value$unit", color = Color(0xB3FFFFFF), fontSize = 14.sp)
        }
        Slider(
            value = value.toFloat(),
            onValueChange = { onChange(it.roundToInt()) },
            valueRange = range.first.toFloat()..range.last.toFloat(),
            colors = SliderDefaults.colors(thumbColor = Color.White,
                activeTrackColor = ACCENT, inactiveTrackColor = Color(0xFF3A3A3C)),
        )
    }
}

@Composable
private fun TuningSwitch(label: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp),
        verticalAlignment = Alignment.CenterVertically) {
        Text(label, color = Color.White, fontSize = 16.sp, modifier = Modifier.weight(1f))
        Switch(checked, onChange,
            colors = switchColors())
    }
}

@Composable
private fun ShortcutsSheet(interactor: KeyguardQuickAffordancePickerInteractor) {
    val scope = rememberCoroutineScope()
    val slots by interactor.slots.collectAsState(initial = emptyList())
    val affordances by interactor.affordances.collectAsState(initial = emptyList())
    val selections by interactor.selections.collectAsState(initial = emptyList())
    // SystemUI saves a pick without the selections flow re-emitting, so the chips follow what was
    // tapped here, as the stock picker does, or the old pick stays lit and looks unchanged.
    var picked by remember { mutableStateOf(mapOf<String, String?>()) }
    Column(Modifier.fillMaxWidth().padding(bottom = 32.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(stringResource(R.string.gallery_shortcuts), color = Color.White, fontSize = 20.sp,
            fontWeight = FontWeight.Bold, modifier = Modifier.padding(horizontal = 20.dp))
        slots.forEachIndexed { index, slot ->
            Text(stringResource(if (index == 0) R.string.gallery_shortcut_left
                else R.string.gallery_shortcut_right),
                color = Color(0xB3FFFFFF), fontSize = 14.sp,
                modifier = Modifier.padding(horizontal = 20.dp))
            val chosen =
                if (slot.id in picked) picked[slot.id]
                else selections.firstOrNull { it.slotId == slot.id }?.affordanceId
            val options = listOf(null to stringResource(R.string.gallery_shortcut_none)) +
                affordances.filter { it.isEnabled }.map { it.id to it.name }
            Chips(options.map { it.second }, options.indexOfFirst { it.first == chosen }
                .coerceAtLeast(0)) { i ->
                val id = options[i].first
                picked = picked + (slot.id to id)
                scope.launch {
                    // A pick replaces the slot's shortcut; select() alone adds to what is there.
                    interactor.unselectAllFromSlot(slot.id)
                    if (id != null) interactor.select(slot.id, id)
                }
            }
        }
    }
}

@Composable
internal fun HomeDialog(
    wallpaper: GalleryWallpaper,
    homePhoto: String?,
    onDismiss: () -> Unit,
    onPick: (HomeStyle, String?) -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val pickPhoto = rememberLauncherForActivityResult(
        ActivityResultContracts.PickVisualMedia()) { uri ->
        uri ?: return@rememberLauncherForActivityResult
        scope.launch {
            val path = withContext(Dispatchers.IO) { GalleryStore.get(context).importPhoto(uri) }
                ?: return@launch
            onPick(HomeStyle.PHOTO, path)
        }
    }
    var dominant by remember { mutableStateOf<Int?>(null) }
    LaunchedEffect(wallpaper) {
        dominant = withContext(Dispatchers.Default) {
            GalleryRenderer.dominantColor(context, wallpaper)
        }
    }
    val currentHome = rememberCurrentHome()
    Dialog(onDismissRequest = onDismiss) {
        Column(
            Modifier.clip(RoundedCornerShape(28.dp)).background(Color(0xFF1C1C1E))
                .padding(20.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text(stringResource(R.string.gallery_home_title), color = Color.White,
                fontSize = 20.sp, fontWeight = FontWeight.Bold)
            Text(stringResource(R.string.gallery_home_summary), color = Color(0xB3FFFFFF),
                fontSize = 14.sp, textAlign = TextAlign.Center,
                modifier = Modifier.padding(top = 6.dp, bottom = 16.dp))
            Row(
                Modifier.horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                HomeStyle.entries.forEach { style ->
                    Column(horizontalAlignment = Alignment.CenterHorizontally,
                        modifier = Modifier.width(62.dp).clickable {
                            if (style == HomeStyle.PHOTO) {
                                pickPhoto.launch(PickVisualMediaRequest(
                                    ActivityResultContracts.PickVisualMedia.ImageOnly))
                            } else {
                                onPick(style, null)
                            }
                        }) {
                        val shape = RoundedCornerShape(12.dp)
                        val base = Color(dominant ?: 0xFF444444.toInt())
                        HomePreview(style, wallpaper, homePhoto, base, currentHome,
                            Modifier.fillMaxWidth().aspectRatio(lockScreenAspectRatio()).clip(shape)
                                .border(1.dp, Color(0x33FFFFFF), shape))
                        Text(stringResource(when (style) {
                            HomeStyle.KEEP -> R.string.gallery_home_keep
                            HomeStyle.PAIR -> R.string.gallery_home_pair
                            HomeStyle.BLUR -> R.string.gallery_home_blur
                            HomeStyle.COLOUR -> R.string.gallery_colour
                            HomeStyle.GRADIENT -> R.string.gallery_home_gradient
                            HomeStyle.PHOTO -> R.string.gallery_home_photo
                        }), color = Color.White, fontSize = 12.sp,
                            modifier = Modifier.padding(top = 6.dp))
                    }
                }
            }
            Spacer(Modifier.height(8.dp))
        }
    }
}

/** One choice in the clock style row: a SystemUI face ([face] 0) or a custom style. */
private data class ClockEntry(
    val face: Int,
    val clockId: String?,
    val name: String,
    val thumbnail: android.graphics.drawable.Drawable?,
)

/** What a [HomeStyle] makes of the home screen, for the dialog and the switcher. */
@Composable
internal fun HomePreview(
    style: HomeStyle,
    wallpaper: GalleryWallpaper,
    homePhoto: String?,
    base: Color,
    currentHome: ImageBitmap?,
    modifier: Modifier = Modifier,
) {
    Box(modifier) {
        when (style) {
            HomeStyle.KEEP -> {
                Box(Modifier.fillMaxSize().background(Color(0xFF2C2C2E)))
                currentHome?.let {
                    Image(it, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                }
            }
            HomeStyle.PAIR -> WallpaperImage(wallpaper, Modifier.fillMaxSize())
            HomeStyle.BLUR -> WallpaperImage(wallpaper, Modifier.fillMaxSize().blur(8.dp))
            HomeStyle.COLOUR -> Box(Modifier.fillMaxSize().background(base))
            HomeStyle.GRADIENT -> Box(Modifier.fillMaxSize().background(
                Brush.verticalGradient(listOf(
                    Color(GalleryRenderer.blend(base.toArgb(), 0xFFFFFFFF.toInt(), 0.3f)),
                    Color(GalleryRenderer.blend(base.toArgb(), 0xFF000000.toInt(), 0.45f))))))
            HomeStyle.PHOTO ->
                if (homePhoto != null) {
                    WallpaperImage(GalleryWallpaper(GalleryWallpaper.Kind.PHOTO,
                        photos = listOf(homePhoto)), Modifier.fillMaxSize())
                } else {
                    Box(Modifier.fillMaxSize().background(Color(0xFF2C2C2E)),
                        contentAlignment = Alignment.Center) {
                        Icon(Icons.Rounded.AddPhotoAlternate, null, tint = Color.White,
                            modifier = Modifier.size(22.dp))
                    }
                }
        }
    }
}

/** The home screen's current wallpaper, when it is a still image. */
@Composable
internal fun rememberCurrentHome(): ImageBitmap? {
    val context = LocalContext.current
    val bitmap by produceState<ImageBitmap?>(null) {
        value = withContext(Dispatchers.IO) {
            runCatching {
                (WallpaperManager.getInstance(context).getDrawable(WallpaperManager.FLAG_SYSTEM)
                    as? BitmapDrawable)?.bitmap?.asImageBitmap()
            }.getOrNull()
        }
    }
    return bitmap
}
