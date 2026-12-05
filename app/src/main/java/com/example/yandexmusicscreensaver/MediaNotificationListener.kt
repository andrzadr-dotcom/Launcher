package com.example.yandexmusicscreensaver

import android.app.Notification
import android.content.ComponentName
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable
import android.media.MediaMetadata
import android.media.session.MediaController
import android.media.session.MediaSessionManager
import android.media.session.PlaybackState
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.RemoteViews
import android.widget.TextView

class MediaNotificationListener : NotificationListenerService() {

    companion object {
        var currentTitle: String? = null
        var currentArtist: String? = null
        var currentArt: Bitmap? = null
        var isLiked: Boolean = false
        var isMusicActive: Boolean = false
        var isMusicPaused: Boolean = false

        var isNavActive: Boolean = false
        var navDistance: String? = null
        var navStreet: String? = null
        var navIcon: Bitmap? = null

        var onDataChanged: (() -> Unit)? = null

        private var activeController: MediaController? = null
        private var likedIconId: Int? = null
        private var unlikedIconId: Int? = null
        private var waitingForLikeLearn: Boolean = false
        private var appContext: Context? = null

        private const val PREFS_NAME = "ym_screensaver_prefs"
        private const val KEY_LIKED_ID = "liked_icon_id"
        private const val KEY_UNLIKED_ID = "unliked_icon_id"

        fun loadSavedLikeIds(ctx: Context) {
            appContext = ctx.applicationContext
            val prefs = ctx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            if (prefs.contains(KEY_LIKED_ID)) {
                likedIconId = prefs.getInt(KEY_LIKED_ID, -1).takeIf { it != -1 }
            }
            if (prefs.contains(KEY_UNLIKED_ID)) {
                unlikedIconId = prefs.getInt(KEY_UNLIKED_ID, -1).takeIf { it != -1 }
            }
        }

        private fun saveLikeIds() {
            val ctx = appContext ?: return
            ctx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).edit().apply {
                likedIconId?.let { putInt(KEY_LIKED_ID, it) }
                unlikedIconId?.let { putInt(KEY_UNLIKED_ID, it) }
                apply()
            }
        }

        fun playPause() {
            val ctrl = activeController ?: return
            val state = ctrl.playbackState?.state
            if (state == PlaybackState.STATE_PLAYING) {
                ctrl.transportControls.pause()
            } else {
                ctrl.transportControls.play()
            }
        }

        fun stopPlayback() {
            try {
                activeController?.transportControls?.stop()
            } catch (_: Exception) {
            }
        }


        fun skipNext() {
            activeController?.transportControls?.skipToNext()
        }

        fun skipPrevious() {
            activeController?.transportControls?.skipToPrevious()
        }

        private fun findLikeAction(actions: List<PlaybackState.CustomAction>): PlaybackState.CustomAction? {
            return actions.firstOrNull {
                val n = it.name.toString().lowercase()
                val a = it.action.lowercase()
                (n.contains("like") || n.contains("нравится") || n.contains("fav") ||
                        n.contains("избран") || n.contains("людим") || n.contains("любим") ||
                        n.contains("коллекц") || a.contains("like") || a.contains("fav")) &&
                        !n.contains("dislike") && !n.contains("не нравится") && !a.contains("dislike")
            } ?: actions.firstOrNull {
                val n = it.name.toString().lowercase()
                val a = it.action.lowercase()
                !n.contains("repeat") && !n.contains("повтор") &&
                        !n.contains("shuffle") && !n.contains("перемеш") &&
                        !n.contains("dislike") && !n.contains("не нравится") &&
                        !a.contains("repeat") && !a.contains("shuffle") && !a.contains("dislike")
            }
        }

        fun toggleLike() {
            val ctrl = activeController ?: return
            val actions = ctrl.playbackState?.customActions ?: return
            val likeAction = findLikeAction(actions) ?: return

            waitingForLikeLearn = true
            isLiked = !isLiked
            onDataChanged?.invoke()
            ctrl.transportControls.sendCustomAction(likeAction, likeAction.extras)
        }

        fun triggerDislike() {
            val ctrl = activeController ?: return
            val actions = ctrl.playbackState?.customActions ?: return
            val dislikeAction = actions.firstOrNull {
                val n = it.name.toString().lowercase()
                val a = it.action.lowercase()
                n.contains("dislike") || n.contains("не нравится") || a.contains("dislike")
            } ?: return

            isLiked = false
            onDataChanged?.invoke()
            ctrl.transportControls.sendCustomAction(dislikeAction, dislikeAction.extras)
        }
    }

    private var sessionManager: MediaSessionManager? = null

    private val sessionListener =
        MediaSessionManager.OnActiveSessionsChangedListener { controllers ->
            updateActiveController(controllers)
        }

    private val controllerCallback = object : MediaController.Callback() {
        override fun onMetadataChanged(metadata: MediaMetadata?) {
            extractMetadata(metadata)
        }

        override fun onPlaybackStateChanged(state: PlaybackState?) {
            updatePlaybackFlags(state)
            extractLikeState(state)
        }

        override fun onSessionDestroyed() {
            activeController = null
            isMusicActive = false
            isMusicPaused = false
            onDataChanged?.invoke()
        }
    }

    override fun onListenerConnected() {
        super.onListenerConnected()
        loadSavedLikeIds(this)
        try {
            sessionManager = getSystemService(Context.MEDIA_SESSION_SERVICE) as MediaSessionManager
            val cn = ComponentName(this, MediaNotificationListener::class.java)
            sessionManager?.addOnActiveSessionsChangedListener(sessionListener, cn)
            updateActiveController(sessionManager?.getActiveSessions(cn))
        } catch (_: Exception) {
        }
        try {
            activeNotifications?.forEach { sbn ->
                if (isNavigatorPackage(sbn.packageName)) {
                    parseNavigationNotification(sbn)
                }
            }
        } catch (_: Exception) {
        }
    }

    override fun onListenerDisconnected() {
        super.onListenerDisconnected()
        try {
            sessionManager?.removeOnActiveSessionsChangedListener(sessionListener)
            activeController?.unregisterCallback(controllerCallback)
        } catch (_: Exception) {
        }
    }

    private fun updateActiveController(controllers: List<MediaController>?) {
        val yandexController = controllers?.firstOrNull {
            it.packageName.contains("yandex", ignoreCase = true) ||
                    it.packageName.contains("music", ignoreCase = true)
        }

        if (yandexController == null) {
            activeController?.unregisterCallback(controllerCallback)
            activeController = null
            isMusicActive = false
            isMusicPaused = false
            onDataChanged?.invoke()
            return
        }

        isMusicActive = true
        if (activeController?.sessionToken != yandexController.sessionToken) {
            activeController?.unregisterCallback(controllerCallback)
            activeController = yandexController
            yandexController.registerCallback(controllerCallback)
        }
        extractMetadata(yandexController.metadata)
        updatePlaybackFlags(yandexController.playbackState)
        extractLikeState(yandexController.playbackState)
    }

    private fun updatePlaybackFlags(state: PlaybackState?) {
        val s = state?.state ?: PlaybackState.STATE_NONE
        isMusicActive = activeController != null && s != PlaybackState.STATE_NONE
        isMusicPaused = (s == PlaybackState.STATE_PAUSED || s == PlaybackState.STATE_STOPPED)
    }

    private fun extractMetadata(metadata: MediaMetadata?) {
        if (metadata == null) return
        isMusicActive = true
        currentTitle = metadata.getString(MediaMetadata.METADATA_KEY_TITLE)
            ?: metadata.getString(MediaMetadata.METADATA_KEY_DISPLAY_TITLE)
        currentArtist = metadata.getString(MediaMetadata.METADATA_KEY_ARTIST)
            ?: metadata.getString(MediaMetadata.METADATA_KEY_ALBUM_ARTIST)

        val art = metadata.getBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART)
            ?: metadata.getBitmap(MediaMetadata.METADATA_KEY_ART)
            ?: metadata.getBitmap(MediaMetadata.METADATA_KEY_DISPLAY_ICON)
        if (art != null) {
            currentArt = art
        }
        onDataChanged?.invoke()
    }

    override fun onNotificationPosted(sbn: StatusBarNotification?) {
        if (sbn == null) return
        if (isNavigatorPackage(sbn.packageName)) {
            parseNavigationNotification(sbn)
        }
    }

    override fun onNotificationRemoved(sbn: StatusBarNotification?) {
        if (sbn == null || !isNavigatorPackage(sbn.packageName)) return
        // v.22: не сбрасываем состояние навигатора, если от навигатора ещё есть другие активные
        // уведомления (например, удалили только уведомление о камере — манёвр должен остаться).
        val stillActive = try {
            activeNotifications?.any {
                isNavigatorPackage(it.packageName) && it.key != sbn.key
            } ?: false
        } catch (_: Exception) {
            false
        }
        if (stillActive) return

        isNavActive = false
        navDistance = null
        navStreet = null
        navIcon = null
        onDataChanged?.invoke()
    }

    @Suppress("DEPRECATION")
    private fun parseNavigationNotification(sbn: StatusBarNotification) {
        val extras = sbn.notification.extras
        val texts = mutableListOf<String>()
        extras.getCharSequence(Notification.EXTRA_TITLE)?.let { texts.add(it.toString()) }
        extras.getCharSequence(Notification.EXTRA_TEXT)?.let { texts.add(it.toString()) }
        extras.getCharSequence(Notification.EXTRA_BIG_TEXT)?.let { texts.add(it.toString()) }
        extras.getCharSequence(Notification.EXTRA_SUB_TEXT)?.let { texts.add(it.toString()) }

        // v.22: уведомления о камерах / контроле скорости не должны перетирать текущий манёвр.
        // Если это камера — просто выходим, оставляя последние валидные стрелку, расстояние и улицу.
        val earlyText = texts.joinToString(" ").lowercase()
        val isCameraNotification =
            earlyText.contains("камер") ||
                    earlyText.contains("camera") ||
                    earlyText.contains("контроль скорости") ||
                    earlyText.contains("speed camera") ||
                    earlyText.contains("speedcam")
        if (isCameraNotification) return

        var maneuverNearDistance: Bitmap? = null
        var fallbackMonochromeIcon: Bitmap? = null
        var bestFallbackScore = 0

        val distanceRegex =
            Regex("""(\d+(?:[.,]\d+)?\s*(?:м|км|m|km))(?=\s|$)""", RegexOption.IGNORE_CASE)

        try {
            val recovered = Notification.Builder.recoverBuilder(this, sbn.notification)
            val viewsToCheck = listOfNotNull(
                recovered.createContentView(),
                recovered.createBigContentView(),
                sbn.notification.contentView,
                sbn.notification.bigContentView
            )

            for (rv in viewsToCheck) {
                try {
                    val container = FrameLayout(this)
                    val inflated = rv.apply(this, container)
                    collectTextsAndIcons(
                        inflated, texts, distanceRegex,
                        onIconNearDistance = { bmp ->
                            if (maneuverNearDistance == null) {
                                maneuverNearDistance = bmp
                            }
                        },
                        onAnyMonochromeIcon = { bmp ->
                            val score = bmp.width * bmp.height
                            if (score > bestFallbackScore) {
                                bestFallbackScore = score
                                fallbackMonochromeIcon = bmp
                            }
                        }
                    )
                } catch (_: Exception) {
                }
            }
        } catch (_: Exception) {
        }

        sbn.notification.bigContentView?.let {
            texts.addAll(extractTextsFromRemoteViews(it))
        }
        sbn.notification.contentView?.let {
            texts.addAll(extractTextsFromRemoteViews(it))
        }

        // v.22: повторная проверка после полного сбора текстов (на случай, если «камера» во вложенном TextView)
        val fullText = texts.joinToString(" ").lowercase()
        if (fullText.contains("камер") ||
            fullText.contains("camera") ||
            fullText.contains("контроль скорости") ||
            fullText.contains("speed camera") ||
            fullText.contains("speedcam")
        ) {
            return
        }

        val combined = texts.joinToString(" ")
        val match = distanceRegex.find(combined)

        if (match != null) {
            navDistance = match.value
            val cleanedStreet = texts
                .map { it.replace(distanceRegex, "").trim(' ', '•', '-', ',', '.') }
                .firstOrNull { line ->
                    line.length in 2..45 &&
                            !line.equals("Яндекс Навигатор", ignoreCase = true) &&
                            !line.equals("Яндекс Карты", ignoreCase = true) &&
                            !line.contains("маршрут", ignoreCase = true)
                }
            navStreet = cleanedStreet

            val chosenIcon = maneuverNearDistance ?: fallbackMonochromeIcon
            if (chosenIcon != null) {
                navIcon = chosenIcon
            }
            isNavActive = true
            onDataChanged?.invoke()
        }
    }

    private fun collectTextsAndIcons(
        view: View,
        texts: MutableList<String>,
        distanceRegex: Regex,
        onIconNearDistance: (Bitmap) -> Unit,
        onAnyMonochromeIcon: (Bitmap) -> Unit
    ) {
        if (view is TextView) {
            val t = view.text?.toString()?.trim()
            if (!t.isNullOrEmpty()) {
                texts.add(t)
                if (distanceRegex.containsMatchIn(t)) {
                    var parent = view.parent as? ViewGroup
                    var depth = 0
                    while (parent != null && depth < 3) {
                        val icon = findMonochromeImageInGroup(parent)
                        if (icon != null) {
                            onIconNearDistance(icon)
                            break
                        }
                        parent = parent.parent as? ViewGroup
                        depth++
                    }
                }
            }
        } else if (view is ImageView) {
            extractValidManeuverBitmap(view)?.let { onAnyMonochromeIcon(it) }
        } else if (view is ViewGroup) {
            for (i in 0 until view.childCount) {
                collectTextsAndIcons(
                    view.getChildAt(i),
                    texts,
                    distanceRegex,
                    onIconNearDistance,
                    onAnyMonochromeIcon
                )
            }
        }
    }

    private fun findMonochromeImageInGroup(group: ViewGroup): Bitmap? {
        for (i in 0 until group.childCount) {
            val child = group.getChildAt(i)
            if (child is ImageView) {
                val bmp = extractValidManeuverBitmap(child)
                if (bmp != null) return bmp
            } else if (child is ViewGroup) {
                val nested = findMonochromeImageInGroup(child)
                if (nested != null) return nested
            }
        }
        return null
    }

    private fun extractValidManeuverBitmap(view: ImageView): Bitmap? {
        val resName = try {
            if (view.id != View.NO_ID) resources.getResourceEntryName(view.id).lowercase() else ""
        } catch (_: Exception) {
            ""
        }
        if (resName == "icon" || resName.contains("app_icon")) return null

        val bmp = drawableToBitmap(view.drawable) ?: return null
        if (bmp.width < 48 || bmp.height < 48) return null
        if (bmp.width > bmp.height * 1.5 || bmp.height > bmp.width * 1.5) return null
        return if (isMonochromeManeuverIcon(bmp)) bmp else null
    }

    private fun isMonochromeManeuverIcon(bmp: Bitmap): Boolean {
        val w = bmp.width
        val h = bmp.height
        val stepX = (w / 12).coerceAtLeast(1)
        val stepY = (h / 12).coerceAtLeast(1)
        var colorfulPixels = 0
        var totalSampled = 0
        for (y in 0 until h step stepY) {
            for (x in 0 until w step stepX) {
                val c = bmp.getPixel(x, y)
                val a = android.graphics.Color.alpha(c)
                if (a > 80) {
                    totalSampled++
                    val r = android.graphics.Color.red(c)
                    val g = android.graphics.Color.green(c)
                    val b = android.graphics.Color.blue(c)
                    val maxDiff = maxOf(
                        kotlin.math.abs(r - g),
                        kotlin.math.abs(g - b),
                        kotlin.math.abs(r - b)
                    )
                    if (maxDiff > 45) colorfulPixels++
                }
            }
        }
        if (totalSampled == 0) return false
        return colorfulPixels.toFloat() / totalSampled < 0.12f
    }

    private fun isNavigatorPackage(pkg: String): Boolean {
        return pkg.contains("yandexnavi", ignoreCase = true) ||
                pkg.contains("yandexmaps", ignoreCase = true) ||
                pkg.contains("navigator", ignoreCase = true)
    }

    private fun extractLikeState(state: PlaybackState?) {
        if (state == null) return
        val likeAction = findLikeAction(state.customActions) ?: return

        val iconId = likeAction.icon
        val nameLower = likeAction.name.toString().lowercase()
        val resName = try {
            val pkg = activeController?.packageName
            if (!pkg.isNullOrEmpty() && iconId != 0) {
                packageManager.getResourcesForApplication(pkg)
                    .getResourceEntryName(iconId)
                    .lowercase()
            } else ""
        } catch (_: Exception) {
            ""
        }

        if (waitingForLikeLearn) {
            waitingForLikeLearn = false
            if (isLiked) {
                likedIconId = iconId
            } else {
                unlikedIconId = iconId
            }
            saveLikeIds()
        } else {
            val isUnlikedByRes = resName.contains("unactive") ||
                    resName.contains("inactive") ||
                    resName.contains("unlike") ||
                    resName.contains("outline") ||
                    resName.contains("off")

            val isLikedByRes = resName.isNotEmpty() &&
                    !isUnlikedByRes &&
                    (resName.contains("like") || resName.contains("heart") || resName.contains("fav"))

            when {
                likedIconId != null && iconId == likedIconId -> isLiked = true
                unlikedIconId != null && iconId == unlikedIconId -> isLiked = false
                isUnlikedByRes -> {
                    isLiked = false
                    unlikedIconId = iconId
                    saveLikeIds()
                }

                isLikedByRes || nameLower.contains("unlike") || nameLower.contains("убрать") ||
                        nameLower.contains("удалить") || nameLower.contains("в коллекции") -> {
                    isLiked = true
                    likedIconId = iconId
                    saveLikeIds()
                }

                else -> {
                    if (likedIconId != null && iconId != likedIconId) {
                        isLiked = false
                        unlikedIconId = iconId
                        saveLikeIds()
                    }
                }
            }
        }
        onDataChanged?.invoke()
    }

    private fun drawableToBitmap(drawable: Drawable?): Bitmap? {
        if (drawable == null) return null
        if (drawable is BitmapDrawable && drawable.bitmap != null) {
            return drawable.bitmap
        }
        val w = if (drawable.intrinsicWidth > 0) drawable.intrinsicWidth else 128
        val h = if (drawable.intrinsicHeight > 0) drawable.intrinsicHeight else 128
        val bitmap = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        drawable.setBounds(0, 0, canvas.width, canvas.height)
        drawable.draw(canvas)
        return bitmap
    }

    @Suppress("DiscouragedPrivateApi", "UNCHECKED_CAST")
    private fun extractTextsFromRemoteViews(rv: RemoteViews): List<String> {
        val result = mutableListOf<String>()
        try {
            val actionsField = RemoteViews::class.java.getDeclaredField("mActions")
            actionsField.isAccessible = true
            val actions = actionsField.get(rv) as? ArrayList<Any> ?: return result
            for (action in actions) {
                val fields = action.javaClass.declaredFields
                var methodName = ""
                var value: Any? = null
                for (f in fields) {
                    f.isAccessible = true
                    val v = f.get(action)
                    if (f.name == "methodName" && v is String) methodName = v
                    if (f.name == "value") value = v
                }
                if (methodName == "setText" && value is CharSequence) {
                    result.add(value.toString())
                }
            }
        } catch (_: Exception) {
        }
        return result
    }
}