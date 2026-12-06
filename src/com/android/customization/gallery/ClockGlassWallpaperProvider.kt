/*
 * Copyright (C) 2026 The PenguinOS Project
 * SPDX-FileCopyrightText: Lunaris AOSP
 * SPDX-License-Identifier: Apache-2.0
 */

package com.android.customization.gallery

import android.content.ContentProvider
import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.graphics.Bitmap
import android.net.Uri
import android.os.ParcelFileDescriptor
import java.io.FileNotFoundException
import java.io.FileOutputStream

/**
 * Draws the gallery's live wallpaper as a still picture for SystemUI's clock glass, which can't
 * sample a live wallpaper, the way Lunaris' lock styles supply theirs.
 */
class ClockGlassWallpaperProvider : ContentProvider() {
    override fun onCreate() = true

    override fun openFile(uri: Uri, mode: String): ParcelFileDescriptor {
        if (mode != "r" || uri.path != "/wallpaper") {
            throw FileNotFoundException("Unsupported wallpaper request")
        }
        val app = requireNotNull(context)
        val width = uri.getQueryParameter("width")?.toIntOrNull()?.coerceIn(1, 2048) ?: 1080
        val height = uri.getQueryParameter("height")?.toIntOrNull()?.coerceIn(1, 4096) ?: 2400
        val lock = uri.getQueryParameter("lock") != "0"
        val store = GalleryStore.get(app)
        // The live wallpaper shows the lock entry on the home screen when it has none of its own.
        val spec = store.liveWallpaper(lock) ?: store.liveWallpaper(!lock)
            ?: throw FileNotFoundException("No gallery wallpaper")
        val index = store.shuffleIndex
        return openPipeHelper(uri, "image/png", null, spec) { output, _, _, _, wallpaper ->
            val bitmap = GalleryRenderer.toBitmap(app, requireNotNull(wallpaper), width, height,
                shuffleIndex = index)
            try {
                FileOutputStream(output.fileDescriptor).use {
                    bitmap.compress(Bitmap.CompressFormat.PNG, 100, it)
                }
            } finally {
                bitmap.recycle()
            }
        }
    }

    override fun getType(uri: Uri) = "image/png"

    override fun query(uri: Uri, projection: Array<out String>?, selection: String?,
            selectionArgs: Array<out String>?, sortOrder: String?): Cursor? = null

    override fun insert(uri: Uri, values: ContentValues?): Uri? =
        throw UnsupportedOperationException()

    override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?): Int =
        throw UnsupportedOperationException()

    override fun update(uri: Uri, values: ContentValues?, selection: String?,
            selectionArgs: Array<out String>?): Int = throw UnsupportedOperationException()

    companion object {
        val URI: Uri = Uri.parse("content://com.android.wallpaper.clockglass/wallpaper")

        /** Tells the clock glass the gallery's picture changed. */
        fun notifyChanged(context: Context) {
            context.contentResolver.notifyChange(URI, null)
        }
    }
}
