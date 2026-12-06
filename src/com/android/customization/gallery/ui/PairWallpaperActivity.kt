/*
 * Copyright (C) 2026 The PenguinOS Project
 * SPDX-License-Identifier: Apache-2.0
 */

package com.android.customization.gallery.ui

import android.content.Context
import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.lifecycle.lifecycleScope
import com.android.customization.gallery.GalleryApplier
import com.android.customization.gallery.GalleryStore
import com.android.customization.gallery.GalleryWallpaper
import com.android.customization.gallery.GalleryWallpaper.Kind
import com.android.customization.gallery.HomeStyle
import com.android.customization.gallery.LockScreen
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * "Lock screen wallpaper" and "Home screen wallpaper" in Wallpaper and style: pick a photo and it
 * goes straight onto that screen of the current pair, with no preview or "Set wallpaper for".
 */
class PairWallpaperActivity : ComponentActivity() {

    private val pick =
        registerForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
            if (uri == null) {
                finish()
                return@registerForActivityResult
            }
            val home = intent.getBooleanExtra(EXTRA_HOME, false)
            val app = applicationContext
            lifecycleScope.launch {
                // Copied while this activity still holds the picker's grant to read the photo.
                val pair = withContext(Dispatchers.IO) { pairWith(app, uri, home) }
                // Applied outside this activity, so closing it does not cut the wallpaper off.
                if (pair != null) ApplyScope.launch { GalleryApplier.apply(app, pair) }
                finish()
            }
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        overrideActivityTransition(OVERRIDE_TRANSITION_OPEN, 0, 0)
        overrideActivityTransition(OVERRIDE_TRANSITION_CLOSE, 0, 0)
        super.onCreate(savedInstanceState)
        if (savedInstanceState == null) {
            pick.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
        }
    }

    companion object {
        const val EXTRA_HOME = "home"
        private val ApplyScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

        /** The current pair with the photo on one of its screens, saved; null if unreadable. */
        private fun pairWith(context: Context, uri: Uri, home: Boolean): LockScreen? {
            val store = GalleryStore.get(context)
            LockScreenGalleryActivity.adoptCurrentWallpaper(context, store)
            val path = store.importPhoto(uri) ?: return null
            val photo = GalleryWallpaper(Kind.PHOTO, photos = listOf(path))
            val current =
                store.lockScreens.let { all ->
                    all.firstOrNull { it.id == store.currentId } ?: all.firstOrNull()
                }
            val pair =
                when {
                    current == null ->
                        if (home) {
                            LockScreen(store.newId(), photo, home = HomeStyle.PHOTO,
                                homePhoto = path)
                        } else {
                            LockScreen(store.newId(), photo, home = HomeStyle.KEEP)
                        }
                    // An effect covers both screens, so a screen of its own ends it.
                    home ->
                        current.copy(
                            wallpaper = current.wallpaper.copy(effect = 0),
                            home = HomeStyle.PHOTO,
                            homePhoto = path,
                        )
                    // The effect stays on the new photo; it still runs into the home screen.
                    current.wallpaper.effect != 0 ->
                        current.copy(
                            wallpaper =
                                photo.copy(
                                    effect = current.wallpaper.effect,
                                    depth = current.wallpaper.depth,
                                )
                        )
                    else -> {
                        val old = current.wallpaper
                        // A home screen that was the same photo keeps that photo.
                        val keepsPhoto =
                            current.home == HomeStyle.PAIR && old.kind == Kind.PHOTO &&
                                old.photos.size == 1
                        current.copy(
                            // The depth effect belongs to the pair, so the new photo keeps it.
                            wallpaper = photo.copy(depth = old.depth),
                            home =
                                when {
                                    keepsPhoto -> HomeStyle.PHOTO
                                    current.home == HomeStyle.PAIR -> HomeStyle.KEEP
                                    else -> current.home
                                },
                            homePhoto = if (keepsPhoto) old.photos[0] else current.homePhoto,
                        )
                    }
                }
            store.save(pair)
            return pair
        }
    }
}
