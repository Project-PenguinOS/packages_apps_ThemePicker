package com.android.customization.gallery

import android.app.WallpaperManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.HardwareRenderer
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RenderEffect
import android.graphics.RenderNode
import android.graphics.Shader
import android.os.SystemClock
import android.provider.Settings
import android.util.Log
import android.view.WindowManager
import com.android.wallpaper.module.InjectorProvider
import com.android.wallpaper.picker.customization.data.repository.WallpaperRepository2
import kotlin.math.max
import kotlin.math.min

/** Puts a [LockScreen]'s wallpapers on the device. The clock is applied by the caller. */
object GalleryApplier {

    private const val TAG = "GalleryApplier"
    private const val DEPTH_ENABLED = "depth_wallpaper_enabled"
    private const val ACTION_EXTRACT_DEPTH = "com.android.settings.action.EXTRACT_DEPTH_SUBJECT_NOW"
    const val DEPTH_SUBJECT = "depth_wallpaper_subject_image_uri"
    private const val SUBJECT_TIMEOUT_MS = 15_000L
    // Settings can take well over half a minute to cut a subject out; the card waits for it.
    private const val KEEP_SUBJECT_TIMEOUT_MS = 120_000L
    // The photo was just put on the lock screen, so the depth extractor may cut that out
    private const val EXTRA_FROM_LOCK = "from_lock"

    fun screenSize(context: Context): Pair<Int, Int> {
        val bounds = context.getSystemService(WindowManager::class.java)!!
            .maximumWindowMetrics.bounds
        return min(bounds.width(), bounds.height()) to max(bounds.width(), bounds.height())
    }

    /** Blocking; call off the main thread. */
    fun apply(context: Context, lockScreen: LockScreen) {
        val wm = WallpaperManager.getInstance(context)
        val store = GalleryStore.get(context)
        val (w, h) = screenSize(context)
        val wallpaper = lockScreen.wallpaper
        val live = ComponentName(context, GalleryWallpaperService::class.java)
        val subjectBefore = Settings.System.getString(context.contentResolver, DEPTH_SUBJECT)
        try {
            if (wallpaper.effect != 0) {
                // An effect runs from the lock screen into the home screen, so it covers both.
                store.setLiveWallpaper(lock = false, wallpaper = null)
                store.setLiveWallpaper(lock = true, wallpaper = wallpaper)
                if (wallpaper.depth) {
                    extractSubject(context, GalleryRenderer.toBitmap(context, wallpaper, w, h))
                }
                wm.setWallpaperComponentWithFlags(
                    ComponentName(context, GalleryEffectService::class.java),
                    WallpaperManager.FLAG_SYSTEM or WallpaperManager.FLAG_LOCK)
            } else if (lockScreen.home == HomeStyle.KEEP) {
                // The gallery's live wallpaper shows the lock entry on the home screen when it has
                // none of its own, so pin that before the lock entry changes.
                if (store.liveWallpaper(lock = false) == null) {
                    store.liveWallpaper(lock = true)?.let {
                        store.setLiveWallpaper(lock = false, wallpaper = it)
                    }
                }
                if (wallpaper.kind.live) {
                    store.setLiveWallpaper(lock = true, wallpaper = wallpaper)
                    wm.setWallpaperComponentWithFlags(live, WallpaperManager.FLAG_LOCK)
                } else {
                    store.setLiveWallpaper(lock = true, wallpaper = null)
                    wm.setBitmap(GalleryRenderer.toBitmap(context, wallpaper, w, h), null, true,
                        WallpaperManager.FLAG_LOCK)
                }
            } else if (lockScreen.home == HomeStyle.PAIR) {
                store.setLiveWallpaper(lock = false, wallpaper = null)
                if (wallpaper.kind.live) {
                    store.setLiveWallpaper(lock = true, wallpaper = wallpaper)
                    wm.setWallpaperComponentWithFlags(live,
                        WallpaperManager.FLAG_SYSTEM or WallpaperManager.FLAG_LOCK)
                } else {
                    store.setLiveWallpaper(lock = true, wallpaper = null)
                    wm.setBitmap(GalleryRenderer.toBitmap(context, wallpaper, w, h), null, true,
                        WallpaperManager.FLAG_SYSTEM or WallpaperManager.FLAG_LOCK)
                }
            } else {
                // Home first, so the old shared wallpaper doesn't linger on the lock screen.
                store.setLiveWallpaper(lock = false, wallpaper = null)
                wm.setBitmap(homeBitmap(context, lockScreen, w, h), null, true,
                    WallpaperManager.FLAG_SYSTEM)
                if (wallpaper.kind.live) {
                    store.setLiveWallpaper(lock = true, wallpaper = wallpaper)
                    wm.setWallpaperComponentWithFlags(live, WallpaperManager.FLAG_LOCK)
                } else {
                    store.setLiveWallpaper(lock = true, wallpaper = null)
                    wm.setBitmap(GalleryRenderer.toBitmap(context, wallpaper, w, h), null, true,
                        WallpaperManager.FLAG_LOCK)
                }
            }
        } catch (e: Exception) {
            Log.e(TAG, "Could not set the wallpaper", e)
            return
        }
        val depth = !wallpaper.kind.live && wallpaper.depth
        applyDepth(context, depth, extract = wallpaper.effect == 0)
        if (depth) keepSubject(context, wallpaper, subjectBefore)
        // The picker caches the current wallpapers and only drops them when it sets one itself, so
        // its preview would show, and then set, the wallpapers from before this change.
        InjectorProvider.getInjector().getCurrentWallpaperInfoFactory(context)
            .clearCurrentWallpaperInfos()
        // Applied off the picker screen, which can miss the change while it is stopped.
        WallpaperRepository2.requestRefresh()
        store.setCurrent(lockScreen.id)
        store.lockWallpaperId = lockWallpaperId(context)
        store.pruneImportedPhotos()
    }

    /** The wallpaper the lock screen shows: its own, or the home one it shares. */
    fun lockWallpaperId(context: Context): Int {
        val wm = WallpaperManager.getInstance(context)
        val lock = wm.getWallpaperId(WallpaperManager.FLAG_LOCK)
        return if (lock >= 0) lock else wm.getWallpaperId(WallpaperManager.FLAG_SYSTEM)
    }

    /** SystemUI's depth wallpaper lifts the photo's subject over the clock, like iOS's 3D. */
    private fun applyDepth(context: Context, depth: Boolean, extract: Boolean = true) {
        val resolver = context.contentResolver
        val enabled = Settings.System.getInt(resolver, DEPTH_ENABLED, 0) != 0
        if (!depth && !enabled) return
        try {
            Settings.System.putInt(resolver, DEPTH_ENABLED, if (depth) 1 else 0)
            if (depth && extract) {
                context.startService(Intent(ACTION_EXTRACT_DEPTH).setPackage("com.android.settings"))
            }
        } catch (e: RuntimeException) {
            Log.w(TAG, "Could not change the depth effect", e)
        }
    }

    /**
     * The depth wallpaper only cuts subjects out of a still lock screen, so the photo stands in
     * there until its subject is ready for the effect's mask.
     */
    private fun extractSubject(context: Context, photo: Bitmap) {
        val resolver = context.contentResolver
        val before = Settings.System.getString(resolver, DEPTH_SUBJECT)
        try {
            WallpaperManager.getInstance(context).setBitmap(photo, null, true,
                WallpaperManager.FLAG_LOCK)
            Settings.System.putInt(resolver, DEPTH_ENABLED, 1)
            context.startService(Intent(ACTION_EXTRACT_DEPTH).setPackage("com.android.settings")
                .putExtra(EXTRA_FROM_LOCK, true))
        } catch (e: Exception) {
            Log.w(TAG, "Could not extract the depth subject", e)
            return
        }
        val deadline = SystemClock.uptimeMillis() + SUBJECT_TIMEOUT_MS
        while (SystemClock.uptimeMillis() < deadline &&
                Settings.System.getString(resolver, DEPTH_SUBJECT) == before) {
            SystemClock.sleep(200)
        }
    }

    /** Waits for the subject cut from [wallpaper], then keeps a copy for its card. */
    private fun keepSubject(context: Context, wallpaper: GalleryWallpaper, before: String?) {
        val resolver = context.contentResolver
        val deadline = SystemClock.uptimeMillis() + KEEP_SUBJECT_TIMEOUT_MS
        var path = Settings.System.getString(resolver, DEPTH_SUBJECT)
        while (path == before && SystemClock.uptimeMillis() < deadline) {
            SystemClock.sleep(200)
            path = Settings.System.getString(resolver, DEPTH_SUBJECT)
        }
        if (path.isNullOrEmpty() || path == before) {
            Log.w(TAG, "No depth subject to keep for the gallery card")
            return
        }
        GalleryStore.get(context).keepDepthSubject(wallpaper, path)
    }

    fun homeBitmap(context: Context, lockScreen: LockScreen, w: Int, h: Int): Bitmap =
        when (lockScreen.home) {
            HomeStyle.BLUR -> blur(GalleryRenderer.toBitmap(context, lockScreen.wallpaper, w, h),
                context.resources.displayMetrics.density * 40)
            HomeStyle.COLOUR, HomeStyle.GRADIENT -> {
                val color = GalleryRenderer.dominantColor(context, lockScreen.wallpaper)
                Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888).also { bitmap ->
                    val canvas = Canvas(bitmap)
                    if (lockScreen.home == HomeStyle.COLOUR) {
                        canvas.drawColor(color)
                    } else {
                        val paint = Paint()
                        paint.shader = LinearGradient(0f, 0f, 0f, h.toFloat(),
                            GalleryRenderer.blend(color, Color.WHITE, 0.3f),
                            GalleryRenderer.blend(color, Color.BLACK, 0.45f), Shader.TileMode.CLAMP)
                        canvas.drawRect(0f, 0f, w.toFloat(), h.toFloat(), paint)
                    }
                }
            }
            HomeStyle.KEEP, HomeStyle.PAIR ->
                GalleryRenderer.toBitmap(context, lockScreen.wallpaper, w, h)
            HomeStyle.PHOTO -> GalleryRenderer.toBitmap(context,
                lockScreen.homePhoto?.let {
                    GalleryWallpaper(GalleryWallpaper.Kind.PHOTO, photos = listOf(it))
                } ?: lockScreen.wallpaper, w, h)
        }

    fun blur(source: Bitmap, radius: Float): Bitmap {
        val w = source.width
        val h = source.height
        val content = RenderNode("GalleryBlur").apply {
            setPosition(0, 0, w, h)
            setRenderEffect(RenderEffect.createBlurEffect(radius, radius, Shader.TileMode.CLAMP))
        }
        content.beginRecording().apply {
            drawBitmap(source, 0f, 0f, null)
            drawColor(0x33000000)
        }
        content.endRecording()
        val root = RenderNode("GalleryBlurRoot").apply { setPosition(0, 0, w, h) }
        root.beginRecording().drawRenderNode(content)
        root.endRecording()
        return HardwareRenderer.createHardwareBitmap(root, w, h)
            ?.copy(Bitmap.Config.ARGB_8888, false) ?: source
    }
}
