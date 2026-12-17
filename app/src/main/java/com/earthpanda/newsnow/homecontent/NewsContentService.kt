package com.earthpanda.newsnow.homecontent

import android.app.Service
import android.content.ComponentName
import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.Message
import android.os.Messenger
import android.os.RemoteException
import com.earthpanda.newsnow.MainActivity
import com.earthpanda.newsnow.data.NewsRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

class NewsContentService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val messenger = Messenger(Handler(Looper.getMainLooper(), ::reply))

    override fun onBind(intent: Intent) = messenger.binder

    private fun reply(request: Message): Boolean {
        val caller = request.replyTo ?: return true
        val launcher = ComponentName(this, MainActivity::class.java)
        if (request.what != 1 || request.data.getInt("protocolMajor") != 1 ||
            request.data.getString("component")?.let(ComponentName::unflattenFromString) != launcher
        ) return true
        val token = request.arg1
        val grid = request.data.getBoolean("mediaGrid")
        scope.launch {
            val repository = NewsRepository.shared(applicationContext)
            val feeds = repository.feeds.filter { feed -> HomeNews.headlines.any { it.first == feed.id } }
            val cached = feeds.mapNotNull { feed ->
                repository.cached(feed)?.let { feed.id to it.take(3) }
            }
            val snapshot = HomeNews.snapshot(applicationContext, grid, cached.toMap())
            try {
                caller.send(Message.obtain(null, 2).apply {
                    arg1 = token
                    data = Bundle().apply { putString("snapshot", snapshot) }
                })
            } catch (_: RemoteException) {
                return@launch
            }
            feeds.forEach { feed ->
                launch {
                    try {
                        repository.load(feed, 60_000).take(3).forEach { item ->
                            NewsArtwork.prepare(applicationContext, item.image)
                        }
                    } catch (error: CancellationException) {
                        throw error
                    } catch (_: Exception) {
                        // Leave the last available headlines in place.
                    }
                }
            }
        }
        return true
    }

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }
}
