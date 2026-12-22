package com.ejemplo.laptimer

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.Base64
import android.util.LruCache

object CircuitCoverCache {
    private val cache = object : LruCache<String, Bitmap>(4 * 1024) {
        override fun sizeOf(key: String, value: Bitmap) = value.byteCount / 1024
    }

    fun bitmap(url: String?): Bitmap? {
        if (url.isNullOrBlank()) return null
        cache.get(url)?.let { return it }
        val separator = url.indexOf("base64,")
        if (!url.startsWith("data:image/") || separator < 0) return null
        return runCatching {
            val decoded = Base64.decode(url.substring(separator + 7), Base64.DEFAULT)
            BitmapFactory.decodeByteArray(decoded, 0, decoded.size)?.also { cache.put(url, it) }
        }.getOrNull()
    }
}