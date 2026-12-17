package com.earthpanda.newsnow.homecontent

import android.content.ContentProvider
import android.content.ContentValues
import android.content.Context
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.os.SystemClock
import android.util.LruCache
import com.earthpanda.newsnow.data.NewsRepository
import java.io.File
import java.io.FileNotFoundException
import java.security.MessageDigest
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import okhttp3.OkHttpClient
import okhttp3.Request

class NewsArtworkProvider : ContentProvider() {
    override fun onCreate() = true
    override fun getType(uri: Uri) = "image/*"

    override fun openFile(uri: Uri, mode: String): ParcelFileDescriptor {
        val key = uri.pathSegments.singleOrNull()
        if (mode != "r" || key == null || !key.matches(Regex("[a-f0-9]{32}"))) throw FileNotFoundException()
        return ParcelFileDescriptor.open(NewsArtwork.file(requireNotNull(context), key), ParcelFileDescriptor.MODE_READ_ONLY)
    }

    override fun query(uri: Uri, projection: Array<out String>?, selection: String?,
        selectionArgs: Array<out String>?, sortOrder: String?) = null
    override fun insert(uri: Uri, values: ContentValues?): Uri? = null
    override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?) = 0
    override fun update(uri: Uri, values: ContentValues?, selection: String?, selectionArgs: Array<out String>?) = 0
}

@OptIn(ExperimentalCoroutinesApi::class)
internal object NewsArtwork {
    private const val MAX_IMAGE_BYTES = 2L * 1024 * 1024
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO.limitedParallelism(3))
    private val client = OkHttpClient.Builder().callTimeout(8, TimeUnit.SECONDS).build()
    private val inFlight = mutableSetOf<String>()
    private val retryAfter = LruCache<String, Long>(64)

    fun file(context: Context, key: String) = File(directory(context), "$key.image")

    fun uri(context: Context, url: String): String? {
        if (!NewsRepository.isWebUrl(url)) return null
        val key = key(url)
        if (!file(context, key).isFile) return null
        return Uri.Builder().scheme("content").authority("${context.packageName}.homeart").appendPath(key).build().toString()
    }

    @Synchronized
    fun pending(context: Context, url: String): Boolean = NewsRepository.isWebUrl(url) &&
        uri(context, url) == null && (retryAfter.get(url) ?: 0) <= SystemClock.elapsedRealtime()

    @Synchronized
    fun prepare(context: Context, url: String) {
        if (!pending(context, url) || !inFlight.add(url)) return
        val app = context.applicationContext
        scope.launch {
            val ready = runCatching { download(app, url) }.getOrDefault(false)
            synchronized(this@NewsArtwork) {
                inFlight.remove(url)
                if (!ready) retryAfter.put(url, SystemClock.elapsedRealtime() + 60_000)
            }
        }
    }

    private fun download(context: Context, url: String): Boolean {
        val request = Request.Builder().url(url)
            .header("User-Agent", "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 Chrome/131.0.0.0 Safari/537.36")
            .build()
        val bytes = client.newCall(request).execute().use { response ->
            val body = response.body ?: return false
            if (!response.isSuccessful || body.contentLength() > MAX_IMAGE_BYTES) return false
            val stream = body.source()
            if (stream.request(MAX_IMAGE_BYTES + 1)) return false
            stream.readByteArray()
        }
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
        if (bounds.outWidth !in 1..8192 || bounds.outHeight !in 1..8192) return false
        val directory = directory(context).apply { mkdirs() }
        val temp = File.createTempFile("cover-", ".tmp", directory)
        try {
            temp.writeBytes(bytes)
            if (!temp.renameTo(file(context, key(url)))) return false
        } finally {
            temp.delete()
        }
        synchronized(this) {
            directory.listFiles { candidate -> candidate.extension == "image" }
                ?.sortedByDescending(File::lastModified)?.drop(48)?.forEach(File::delete)
        }
        return true
    }

    private fun directory(context: Context) = File(context.cacheDir, "home-article-art")

    private fun key(url: String): String = MessageDigest.getInstance("SHA-256")
        .digest(url.toByteArray()).take(16).joinToString("") { "%02x".format(it) }
}
