package com.android.customization.gallery

import android.content.Context
import android.content.SharedPreferences
import android.graphics.Bitmap
import android.graphics.ImageDecoder
import android.net.Uri
import java.io.File
import java.io.FileOutputStream
import java.security.MessageDigest
import java.util.UUID
import kotlin.math.max
import org.json.JSONArray
import org.json.JSONObject

/** Saved lock screens, added wallpaper packs and what the live wallpaper should draw. */
class GalleryStore private constructor(private val context: Context) {

    private val prefs: SharedPreferences =
        context.getSharedPreferences("wallpaper_gallery", Context.MODE_PRIVATE)
    private val listeners = mutableListOf<() -> Unit>()
    // Held strongly: SharedPreferences only keeps a weak reference.
    private val prefsListener =
        SharedPreferences.OnSharedPreferenceChangeListener { _, _ -> listeners.forEach { it() } }

    init {
        prefs.registerOnSharedPreferenceChangeListener(prefsListener)
    }

    fun addListener(listener: () -> Unit) {
        listeners += listener
    }

    fun removeListener(listener: () -> Unit) {
        listeners -= listener
    }

    val lockScreens: List<LockScreen>
        get() {
            val array = JSONArray(prefs.getString(KEY_LOCK_SCREENS, "[]"))
            return List(array.length()) { LockScreen.fromJson(array.getJSONObject(it)) }
        }

    val currentId: String?
        get() = prefs.getString(KEY_CURRENT, null)

    fun save(lockScreen: LockScreen) {
        val list = lockScreens.toMutableList()
        val index = list.indexOfFirst { it.id == lockScreen.id }
        if (index >= 0) list[index] = lockScreen else list += lockScreen
        write(list)
    }

    fun delete(id: String) {
        write(lockScreens.filter { it.id != id })
        if (currentId == id) prefs.edit().remove(KEY_CURRENT).apply()
    }

    fun setCurrent(id: String) {
        prefs.edit().putString(KEY_CURRENT, id).apply()
    }

    private fun write(list: List<LockScreen>) {
        prefs.edit().putString(KEY_LOCK_SCREENS,
            JSONArray().also { a -> list.forEach { a.put(it.toJson()) } }.toString()).apply()
    }

    fun newId(): String = UUID.randomUUID().toString()

    // Packs added with "Get".

    fun isAdded(pack: String) = prefs.getStringSet(KEY_PACKS, emptySet())!!.contains(pack)

    fun setAdded(pack: String, added: Boolean) {
        val packs = prefs.getStringSet(KEY_PACKS, emptySet())!!.toMutableSet()
        if (added) packs += pack else packs -= pack
        prefs.edit().putStringSet(KEY_PACKS, packs).apply()
    }

    // What the live wallpaper service draws, per screen.

    fun liveWallpaper(lock: Boolean): GalleryWallpaper? =
        prefs.getString(if (lock) KEY_LIVE_LOCK else KEY_LIVE_HOME, null)?.let {
            GalleryWallpaper.fromJson(JSONObject(it))
        }

    fun setLiveWallpaper(lock: Boolean, wallpaper: GalleryWallpaper?) {
        val key = if (lock) KEY_LIVE_LOCK else KEY_LIVE_HOME
        prefs.edit().apply {
            if (wallpaper == null) remove(key) else putString(key, wallpaper.toJson().toString())
        }.commit()
        ClockGlassWallpaperProvider.notifyChanged(context)
    }

    /** The lock wallpaper the gallery last set or adopted; any other one was set elsewhere. */
    var lockWallpaperId: Int
        get() = prefs.getInt(KEY_LOCK_WALLPAPER_ID, -1)
        set(value) = prefs.edit().putInt(KEY_LOCK_WALLPAPER_ID, value).apply()

    var shuffleIndex: Int
        get() = prefs.getInt(KEY_SHUFFLE_INDEX, 0)
        set(value) = prefs.edit().putInt(KEY_SHUFFLE_INDEX, value).apply()

    var shuffleChangedAt: Long
        get() = prefs.getLong(KEY_SHUFFLE_AT, 0)
        set(value) = prefs.edit().putLong(KEY_SHUFFLE_AT, value).apply()

    /** Copies a picked photo into the app, scaled to the screen, and returns its path. */
    fun importPhoto(uri: Uri): String? =
        runCatching {
            val maxSide = max(context.resources.displayMetrics.widthPixels,
                context.resources.displayMetrics.heightPixels) * 3 / 2
            val bitmap = ImageDecoder.decodeBitmap(ImageDecoder.createSource(
                context.contentResolver, uri)) { decoder, info, _ ->
                val side = max(info.size.width, info.size.height)
                if (side > maxSide) {
                    decoder.setTargetSize(info.size.width * maxSide / side,
                        info.size.height * maxSide / side)
                }
                decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
            }
            val dir = File(context.filesDir, "gallery").apply { mkdirs() }
            val file = File(dir, "${UUID.randomUUID()}.jpg")
            FileOutputStream(file).use { bitmap.compress(Bitmap.CompressFormat.JPEG, 92, it) }
            file.absolutePath
        }.getOrNull()

    /** Removes imported photos no saved lock screen uses any more. */
    fun pruneImportedPhotos() {
        val used = lockScreens.flatMap { it.wallpaper.photos + listOfNotNull(it.homePhoto) }
            .toSet() +
            listOfNotNull(liveWallpaper(true), liveWallpaper(false)).flatMap { it.photos }
        File(context.filesDir, "gallery").listFiles()?.forEach {
            if (it.absolutePath !in used) it.delete()
        }
        val subjects = lockScreens.filter { it.wallpaper.depth }
            .map { depthSubjectFile(it.wallpaper).name }.toSet()
        File(context.filesDir, DEPTH_DIR).listFiles()?.forEach {
            if (it.name !in subjects) it.delete()
        }
    }

    /**
     * The depth subject cut from [wallpaper] when it was last applied. SystemUI keeps only the
     * subject of the lock screen on now, so the cards of the others keep their own copy.
     */
    fun depthSubjectFile(wallpaper: GalleryWallpaper): File {
        val json = wallpaper.copy(depth = false, effect = 0).toJson().toString()
        val key = MessageDigest.getInstance("SHA-256").digest(json.toByteArray())
            .take(16).joinToString("") { "%02x".format(it) }
        return File(File(context.filesDir, DEPTH_DIR), "$key.png")
    }

    /** Blocking. Keeps a copy of the subject SystemUI uses for [wallpaper]. */
    fun keepDepthSubject(wallpaper: GalleryWallpaper, path: String) {
        val target = depthSubjectFile(wallpaper)
        runCatching {
            target.parentFile?.mkdirs()
            val temp = File(target.parentFile, target.name + ".tmp")
            File(path).copyTo(temp, overwrite = true)
            if (!temp.renameTo(target)) temp.delete()
        }
    }

    companion object {
        private const val KEY_LOCK_SCREENS = "lock_screens"
        private const val KEY_CURRENT = "current"
        private const val KEY_PACKS = "packs"
        private const val KEY_LIVE_LOCK = "live_lock"
        private const val KEY_LIVE_HOME = "live_home"
        private const val KEY_SHUFFLE_INDEX = "shuffle_index"
        private const val KEY_SHUFFLE_AT = "shuffle_at"
        private const val KEY_LOCK_WALLPAPER_ID = "lock_wallpaper_id"
        private const val DEPTH_DIR = "gallery-depth"

        const val PACK_EMOJI = "emoji"
        const val PACK_KALEIDOSCOPE = "kaleidoscope"

        @Volatile private var instance: GalleryStore? = null

        fun get(context: Context): GalleryStore =
            instance ?: synchronized(this) {
                instance ?: GalleryStore(context.applicationContext).also { instance = it }
            }
    }
}
