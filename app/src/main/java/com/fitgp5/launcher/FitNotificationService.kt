
package com.fitgp5.launcher

import android.app.Notification
import android.content.ComponentName
import android.content.Context
import android.media.MediaMetadata
import android.media.session.MediaController
import android.media.session.MediaSessionManager
import android.media.session.PlaybackState
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow

data class MusicState(
    val title: String = "VLC Player",
    val artist: String = "Tap to play",
    val isPlaying: Boolean = false
)

data class NavState(
    val isNavigating: Boolean = false,
    val distance: String = "Google Maps",
    val instruction: String = "Tap to navigate"
)

object LiveDataBridge {
    private val _musicState = MutableStateFlow(MusicState())
    val musicState = _musicState.asStateFlow()

    private val _navState = MutableStateFlow(NavState())
    val navState = _navState.asStateFlow()

    fun updateMusic(title: String, artist: String, isPlaying: Boolean) {
        _musicState.value = MusicState(title, artist, isPlaying)
    }

    fun updateNav(isNavigating: Boolean, distance: String, instruction: String) {
        _navState.value = NavState(isNavigating, distance, instruction)
    }
}

class FitNotificationService : NotificationListenerService() {

    private var mediaSessionManager: MediaSessionManager? = null
    private var activeController: MediaController? = null

    private val controllerCallback = object : MediaController.Callback() {
        override fun onMetadataChanged(metadata: MediaMetadata?) {
            updateFromController(activeController)
        }

        override fun onPlaybackStateChanged(state: PlaybackState?) {
            updateFromController(activeController)
        }
    }

    private val sessionsChangedListener = MediaSessionManager.OnActiveSessionsChangedListener { controllers ->
        attachTopController(controllers)
    }

    override fun onListenerConnected() {
        super.onListenerConnected()
        try {
            mediaSessionManager = getSystemService(Context.MEDIA_SESSION_SERVICE) as MediaSessionManager
            val component = ComponentName(this, FitNotificationService::class.java)
            mediaSessionManager?.addOnActiveSessionsChangedListener(sessionsChangedListener, component)
            attachTopController(mediaSessionManager?.getActiveSessions(component))
        } catch (_: Exception) {}

        // Check existing notifications (e.g. if Google Maps is already running)
        try {
            activeNotifications?.forEach { parseNavigationNotification(it) }
        } catch (_: Exception) {}
    }

    override fun onDestroy() {
        super.onDestroy()
        try {
            activeController?.unregisterCallback(controllerCallback)
            mediaSessionManager?.removeOnActiveSessionsChangedListener(sessionsChangedListener)
        } catch (_: Exception) {}
    }

    private fun attachTopController(controllers: List<MediaController>?) {
        activeController?.unregisterCallback(controllerCallback)
        val controller = controllers?.firstOrNull()
        activeController = controller
        if (controller != null) {
            controller.registerCallback(controllerCallback)
            updateFromController(controller)
        }
    }

    private fun updateFromController(controller: MediaController?) {
        if (controller == null) return
        val meta = controller.metadata
        val state = controller.playbackState
        val title = meta?.getString(MediaMetadata.METADATA_KEY_TITLE)
            ?: meta?.getString(MediaMetadata.METADATA_KEY_DISPLAY_TITLE)
            ?: "Playing Media"
        val artist = meta?.getString(MediaMetadata.METADATA_KEY_ARTIST)
            ?: meta?.getString(MediaMetadata.METADATA_KEY_ALBUM_ARTIST)
            ?: controller.packageName.substringAfterLast(".")
        val isPlaying = state?.state == PlaybackState.STATE_PLAYING
        LiveDataBridge.updateMusic(title, artist, isPlaying)
    }

    override fun onNotificationPosted(sbn: StatusBarNotification?) {
        if (sbn == null) return
        parseNavigationNotification(sbn)
    }

    override fun onNotificationRemoved(sbn: StatusBarNotification?) {
        if (sbn?.packageName == "com.google.android.apps.maps") {
            LiveDataBridge.updateNav(false, "Google Maps", "Tap to navigate")
        }
    }

    private fun parseNavigationNotification(sbn: StatusBarNotification) {
        if (sbn.packageName != "com.google.android.apps.maps") return
        val extras = sbn.notification?.extras ?: return
        val title = extras.getCharSequence(Notification.EXTRA_TITLE)?.toString()?.trim().orEmpty()
        val text = extras.getCharSequence(Notification.EXTRA_TEXT)?.toString()?.trim().orEmpty()

        if (title.isNotEmpty() || text.isNotEmpty()) {
            LiveDataBridge.updateNav(
                isNavigating = true,
                distance = if (title.isNotEmpty()) title else "Navigating",
                instruction = if (text.isNotEmpty()) text else "Follow route"
            )
        }
    }
}
