package com.example.yandexmusicscreensaver

import android.annotation.SuppressLint
import android.app.AlertDialog
import android.app.AppOpsManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.RenderEffect
import android.graphics.Shader
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.TransitionDrawable
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.media.AudioManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.os.Process
import android.os.SystemClock
import android.provider.Settings
import android.view.Gravity
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.VelocityTracker
import android.view.View
import android.view.WindowInsets
import android.view.WindowInsetsController
import android.view.animation.DecelerateInterpolator
import android.view.animation.OvershootInterpolator
import android.widget.FrameLayout
import android.widget.ImageButton
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.cardview.widget.CardView
import androidx.core.app.ActivityCompat
import androidx.recyclerview.widget.RecyclerView
import org.json.JSONObject
import java.io.BufferedReader
import java.io.InputStreamReader
import java.net.HttpURLConnection
import java.net.URL
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.concurrent.thread
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

class MainActivity : AppCompatActivity() {

    private lateinit var shootingStarsView: ShootingStarsView

    private lateinit var snowFallView: SnowFallView
    private lateinit var snowFrontView: SnowFallView
    private lateinit var wallpaperView: ImageView
    private lateinit var bgBlurArt: ImageView
    private lateinit var albumCard: CardView
    private lateinit var pauseDimOverlay: View
    private lateinit var albumArt: ImageView
    private lateinit var clockAndTrackArea: LinearLayout
    private lateinit var clockTime: TextView
    private lateinit var clockDate: TextView
    private lateinit var spacerBetweenDateAndTrack: View
    private lateinit var trackInfoContainer: LinearLayout
    private lateinit var trackTitle: TextView
    private lateinit var trackArtist: TextView
    private lateinit var btnLike: ImageButton
    private lateinit var btnDislike: ImageButton
    private lateinit var btnSettings: ImageButton
    private lateinit var btnAppDrawer: ImageButton
    private lateinit var navContainer: LinearLayout
    private lateinit var navIcon: ImageView
    private lateinit var navDistance: TextView
    private lateinit var navStreet: TextView
    private lateinit var speedContainer: LinearLayout
    private lateinit var speedOrStopValue: TextView
    private lateinit var speedOrStopLabel: TextView
    private lateinit var weatherTemp: TextView
    private lateinit var weatherDesc: TextView

    // v.24: Переменные для Избранного
    private lateinit var middleBlockContainer: FrameLayout
    private lateinit var favoritesPanel: CardView
    private lateinit var favoritesRecyclerView: RecyclerView
    private lateinit var favoriteController: FavoriteController

    private lateinit var appDrawerController: AppDrawerController

    private val handler = Handler(Looper.getMainLooper())
    private val timeFormat = SimpleDateFormat("HH:mm", Locale.forLanguageTag("ru"))
    private val dateFormat = SimpleDateFormat("EEEE, d MMMM", Locale.forLanguageTag("ru"))

    private var lastBitmap: Bitmap? = null
    private var swipeStartX = 0f
    private var swipeStartY = 0f
    private var isSwipingOut = false
    private var waitingForNewArtAfterSwipe = false
    private var lastRawNavIcon: Bitmap? = null
    private var processedNavIcon: Bitmap? = null
    private var isNavPulsing = false

    private var locationManager: LocationManager? = null
    private var stopStartTimeMs: Long = SystemClock.elapsedRealtime()
    private var lastWeatherFetchMs: Long = 0L
    private var currentSpeedKmh: Int = 0
    private var hasBeepedForCurrentManeuver: Boolean = false
    private var waitingForBackgroundMusicReturn: Boolean = false

    private var favoritesAutoHideMs: Long = 0L // 0 = никогда

    private var screensaverEffect: String = "stars" // stars / snow / none
    private var wallpaperUri: String = ""
    private var wallpaperBitmap: Bitmap? = null
    private var wallpaperLoadedFor: String = ""
    private val reqPickWallpaper = 202
    private var snowStyle: String = SnowFallView.STYLE_CALM
    private var snowFrontEnabled: Boolean = true


    private val clockAndTimersRunnable = object : Runnable {
        override fun run() {
            updateClock()
            updateStopTimerIfStanding()
            handler.postDelayed(this, 1000)
        }
    }

    private val gpsListener = object : LocationListener {
        override fun onLocationChanged(location: Location) {
            val speedKmh = if (location.hasSpeed()) (location.speed * 3.6f).toInt() else 0
            currentSpeedKmh = speedKmh
            if (speedKmh > 2) {
                stopStartTimeMs = 0L
                speedOrStopValue.text = speedKmh.toString()
                speedOrStopLabel.text = "км/ч"
            } else {
                if (stopStartTimeMs == 0L) {
                    stopStartTimeMs = SystemClock.elapsedRealtime()
                }
            }
            fetchWeatherIfNeeded(location.latitude, location.longitude)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        enableFullscreen()
        initViews()
        setupControls()
        setupPhysicalCardSwipe()
        checkNotificationPermission()
        initLocationAndWeather()

        favoriteController = FavoriteController(this, middleBlockContainer, favoritesPanel, favoritesRecyclerView)
        appDrawerController = AppDrawerController(this, findViewById(R.id.rootLayout), favoriteController)

        loadSettings()
    }
    override fun dispatchTouchEvent(ev: MotionEvent?): Boolean {
        // Пока открыто наше меню — не обрабатываем свайпы Избранного
        if (InAppMenu.isAnyShowing || InAppDialog.isAnyShowing) {
            return super.dispatchTouchEvent(ev)
        }

        ev?.let { event ->
            val screenWidth = resources.displayMetrics.widthPixels
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    swipeStartX = event.rawX
                    swipeStartY = event.rawY
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = event.rawX - swipeStartX
                    val dy = event.rawY - swipeStartY

                    // Свайп вправо для открытия
                    if (!favoriteController.isOpen && swipeStartX < screenWidth * 0.25f && dx > 60f && Math.abs(dx) > Math.abs(dy)) {
                        favoriteController.openPanel()
                    }
                    // Свайп влево для закрытия
                    else if (favoriteController.isOpen && dx < -60f && Math.abs(dx) > Math.abs(dy)) {
                        favoriteController.closePanel()
                    }
                }
            }
        }
        return super.dispatchTouchEvent(ev)
    }
    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) {
            enableFullscreen()
            if (!MediaNotificationListener.isMusicActive) {
                applyScreensaverEffect()
                applyWallpaper()
            }

            // Запрещаем системе Android перехватывать свайпы в левой панели
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                val exclusionRect = android.graphics.Rect(
                    0, 0,
                    (resources.displayMetrics.widthPixels * 0.20f).toInt(),
                    resources.displayMetrics.heightPixels
                )
                findViewById<View>(R.id.rootLayout).systemGestureExclusionRects = listOf(exclusionRect)
            }
        }
    }


    override fun onResume() {
        super.onResume()
        enableFullscreen()

        handler.removeCallbacks(clockAndTimersRunnable)
        handler.post(clockAndTimersRunnable)

        // Обновляем список приложений, если App Drawer открыт (например, после удаления приложения)
        if (appDrawerController.isOpen) {
            appDrawerController.refreshApps()
        }

        MediaNotificationListener.onDataChanged = {
            runOnUiThread { updateMediaAndNavUI() }
        }
        updateMediaAndNavUI()
    }
    @Suppress("DEPRECATION")
    override fun onBackPressed() {
        // Сначала закрываем наше окно, потом меню, и только потом выходим
        if (InAppDialog.isAnyShowing) {
            InAppDialog.dismissCurrent()
            return
        }
        if (InAppMenu.isAnyShowing) {
            InAppMenu.dismissCurrent()
            return
        }
        super.onBackPressed()
    }
    override fun onPause() {
        super.onPause()
        shootingStarsView.stop()
        snowFallView.stop()
        snowFrontView.stop()

        if (!waitingForBackgroundMusicReturn) {
            MediaNotificationListener.onDataChanged = null
        }
    }
    override fun onDestroy() {
        super.onDestroy()
        handler.removeCallbacksAndMessages(null)
        shootingStarsView.stop()
        try {
            locationManager?.removeUpdates(gpsListener)
        } catch (_: Exception) {
        }
    }

    private fun loadSettings() {
        val prefs = getSharedPreferences("screensaver_settings_v21", Context.MODE_PRIVATE)
        favoritesAutoHideMs = prefs.getLong("fav_auto_hide_ms", 0L)
        screensaverEffect = prefs.getString("screensaver_effect", "stars") ?: "stars"
        wallpaperUri = prefs.getString("wallpaper_uri", "") ?: ""
        snowStyle = prefs.getString("snow_style", SnowFallView.STYLE_CALM)
            ?: SnowFallView.STYLE_CALM
        snowFrontEnabled = prefs.getBoolean("snow_front", true)
        favoriteController.setAutoHideTime(favoritesAutoHideMs)
        applyWallpaper()
    }        private fun applyScreensaverEffect() {
        if (MediaNotificationListener.isMusicActive) {
            shootingStarsView.stop()
            snowFallView.stop()
            snowFrontView.stop()
            return
        }
        when (screensaverEffect) {
            "snow" -> {
                shootingStarsView.stop()
                snowFallView.style = snowStyle
                snowFrontView.style = snowStyle
                snowFallView.start()
                if (snowFrontEnabled) snowFrontView.start() else snowFrontView.stop()
            }
            "none" -> {
                shootingStarsView.stop()
                snowFallView.stop()
                snowFrontView.stop()
            }
            else -> {
                snowFallView.stop()
                snowFrontView.stop()
                shootingStarsView.start()
            }
        }
    }
    /**
     * Показывает или прячет обои.
     * Прячем, когда играет музыка (там своя размытая обложка).
     */
    private fun applyWallpaper() {
        if (MediaNotificationListener.isMusicActive) {
            wallpaperView.visibility = View.GONE
            return
        }
        if (wallpaperUri.isEmpty()) {
            wallpaperView.setImageDrawable(null)
            wallpaperView.visibility = View.GONE
            return
        }
        if (wallpaperBitmap != null && wallpaperLoadedFor == wallpaperUri) {
            wallpaperView.setImageBitmap(wallpaperBitmap)
            wallpaperView.visibility = View.VISIBLE
            return
        }
        val target = wallpaperUri
        thread {
            val bmp = loadScaledWallpaper(target)
            runOnUiThread {
                if (wallpaperUri != target) return@runOnUiThread
                wallpaperBitmap = bmp
                wallpaperLoadedFor = if (bmp != null) target else ""
                if (bmp != null && !MediaNotificationListener.isMusicActive) {
                    wallpaperView.setImageBitmap(bmp)
                    wallpaperView.visibility = View.VISIBLE
                } else {
                    wallpaperView.visibility = View.GONE
                }
            }
        }
    }

    /**
     * Загружает картинку обоев в уменьшенном размере,
     * чтобы не съедать память на фото из галереи.
     */
    private fun loadScaledWallpaper(uriStr: String): Bitmap? {
        return try {
            val uri = Uri.parse(uriStr)
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            contentResolver.openInputStream(uri)?.use {
                BitmapFactory.decodeStream(it, null, bounds)
            }
            if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null

            val reqW = resources.displayMetrics.widthPixels.coerceAtLeast(1)
            val reqH = resources.displayMetrics.heightPixels.coerceAtLeast(1)
            var sample = 1
            while (bounds.outWidth / (sample * 2) >= reqW &&
                bounds.outHeight / (sample * 2) >= reqH
            ) {
                sample *= 2
            }

            val opts = BitmapFactory.Options().apply { inSampleSize = sample }
            contentResolver.openInputStream(uri)?.use {
                BitmapFactory.decodeStream(it, null, opts)
            }
        } catch (_: Exception) {
            null
        }
    }

    private fun pickWallpaper() {
        try {
            val intent = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
                addCategory(Intent.CATEGORY_OPENABLE)
                type = "image/*"
                addFlags(
                    Intent.FLAG_GRANT_READ_URI_PERMISSION or
                            Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION
                )
            }
            startActivityForResult(intent, reqPickWallpaper)
        } catch (_: Exception) {
            Toast.makeText(this, "На этом устройстве нет выбора файлов", Toast.LENGTH_SHORT).show()
        }
    }

    private fun initViews() {
        shootingStarsView = findViewById(R.id.shootingStarsView)
        snowFallView = findViewById(R.id.snowFallView)
        wallpaperView = findViewById(R.id.wallpaperView)
        snowFrontView = findViewById(R.id.snowFrontView)
        snowFrontView.isFrontLayer = true
        bgBlurArt = findViewById(R.id.bgBlurArt)
        albumCard = findViewById(R.id.albumCard)
        pauseDimOverlay = findViewById(R.id.pauseDimOverlay)
        albumArt = findViewById(R.id.albumArt)
        clockAndTrackArea = findViewById(R.id.clockAndTrackArea)
        clockTime = findViewById(R.id.clockTime)
        clockDate = findViewById(R.id.clockDate)
        spacerBetweenDateAndTrack = findViewById(R.id.spacerBetweenDateAndTrack)
        trackInfoContainer = findViewById(R.id.trackInfoContainer)
        trackTitle = findViewById(R.id.trackTitle)
        trackArtist = findViewById(R.id.trackArtist)
        btnLike = findViewById(R.id.btnLike)
        btnDislike = findViewById(R.id.btnDislike)
        btnSettings = findViewById(R.id.btnSettings)
        btnAppDrawer = findViewById(R.id.btnAppDrawer)
        navContainer = findViewById(R.id.navContainer)
        navIcon = findViewById(R.id.navIcon)
        navDistance = findViewById(R.id.navDistance)
        navStreet = findViewById(R.id.navStreet)
        speedContainer = findViewById(R.id.speedContainer)
        speedOrStopValue = findViewById(R.id.speedOrStopValue)
        speedOrStopLabel = findViewById(R.id.speedOrStopLabel)
        weatherTemp = findViewById(R.id.weatherTemp)
        weatherDesc = findViewById(R.id.weatherDesc)

        middleBlockContainer = findViewById(R.id.middleBlockContainer)
        favoritesPanel = findViewById(R.id.favoritesPanel)
        favoritesRecyclerView = findViewById(R.id.favoritesRecyclerView)

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            bgBlurArt.setRenderEffect(
                RenderEffect.createBlurEffect(65f, 65f, Shader.TileMode.CLAMP)
            )
        }
    }

    private fun setupControls() {
        btnLike.setOnClickListener {
            MediaNotificationListener.toggleLike()
            it.animate().scaleX(1.25f).scaleY(1.25f).setDuration(120).withEndAction {
                it.animate().scaleX(1f).scaleY(1f).setDuration(120).start()
            }.start()
        }

        btnDislike.setOnClickListener {
            MediaNotificationListener.triggerDislike()
            it.animate().scaleX(0.8f).scaleY(0.8f).setDuration(120).withEndAction {
                it.animate().scaleX(1f).scaleY(1f).setDuration(120).start()
            }.start()
        }

        btnSettings.setOnClickListener {
            showSettingsDialog()
        }

        btnAppDrawer.setOnClickListener {
            appDrawerController.toggle()
        }

        // v.24.1: Теперь навигатор открывается ДОЛГИМ нажатием (зажимом), чтобы не мешать свайпу
        val navLongClick = View.OnLongClickListener {
            openYandexNavigator()
            true
        }
        navContainer.setOnClickListener(null)
        navContainer.setOnLongClickListener(navLongClick)
        speedContainer.setOnClickListener(null)
        speedContainer.setOnLongClickListener(navLongClick)

        clockTime.setOnLongClickListener {
            if (!MediaNotificationListener.isMusicActive) {
                launchYandexMusicInBackground()
                true
            } else {
                false
            }
        }
    }
    @SuppressLint("ClickableViewAccessibility")
    private fun setupPhysicalCardSwipe() {
        var downX = 0f
        var downY = 0f
        var isDragging = false
        var isLongPressTriggered = false
        var velocityTracker: VelocityTracker? = null

        val longPressRunnable = Runnable {
            if (!isDragging && !isSwipingOut) {
                isLongPressTriggered = true
                openYandexMusicApp()
            }
        }

        albumCard.setOnTouchListener { _, event ->
            if (isSwipingOut) return@setOnTouchListener true

            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    downX = event.rawX
                    downY = event.rawY
                    isDragging = false
                    isLongPressTriggered = false
                    velocityTracker = VelocityTracker.obtain()
                    velocityTracker?.addMovement(event)
                    albumCard.animate().cancel()
                    handler.postDelayed(longPressRunnable, 550L)
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    velocityTracker?.addMovement(event)
                    val dx = event.rawX - downX
                    val dy = event.rawY - downY
                    if (!isDragging && abs(dx) > 18f && abs(dx) > abs(dy)) {
                        isDragging = true
                        handler.removeCallbacks(longPressRunnable)
                    }
                    if (isDragging) {
                        albumCard.translationX = dx
                        albumCard.rotation = (dx / albumCard.width) * 10f
                        val progress = min(1f, abs(dx) / (albumCard.width * 0.75f))
                        albumCard.alpha = 1f - (progress * 0.35f)
                        val scale = 1f - (progress * 0.05f)
                        albumCard.scaleX = scale
                        albumCard.scaleY = scale
                    }
                    true
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    handler.removeCallbacks(longPressRunnable)
                    velocityTracker?.addMovement(event)
                    velocityTracker?.computeCurrentVelocity(1000)
                    val vx = velocityTracker?.xVelocity ?: 0f
                    velocityTracker?.recycle()
                    velocityTracker = null

                    if (isLongPressTriggered) {
                        true
                    } else if (isDragging) {
                        val dx = event.rawX - downX
                        val threshold = albumCard.width * 0.25f
                        if (abs(dx) > threshold || abs(vx) > 950f) {
                            val toRight = if (abs(vx) > 950f) vx > 0 else dx > 0
                            animateCardOutAndSwitch(toRight, abs(vx))
                        } else {
                            albumCard.animate()
                                .translationX(0f)
                                .rotation(0f)
                                .scaleX(1f)
                                .scaleY(1f)
                                .alpha(1f)
                                .setDuration(240)
                                .setInterpolator(OvershootInterpolator(1.1f))
                                .start()
                        }
                    } else if (event.actionMasked == MotionEvent.ACTION_UP) {
                        albumCard.animate().scaleX(0.95f).scaleY(0.95f).setDuration(90).withEndAction {
                            albumCard.animate().scaleX(1f).scaleY(1f).setDuration(110).start()
                        }.start()
                        MediaNotificationListener.playPause()
                    }
                    isDragging = false
                    true
                }
                else -> false
            }
        }
    }

    private fun animateCardOutAndSwitch(toRight: Boolean, velocity: Float) {
        isSwipingOut = true
        val targetX = if (toRight) albumCard.width * 1.4f else -albumCard.width * 1.4f
        val targetRotation = if (toRight) 12f else -12f
        val duration = min(240L, max(130L, (350000f / max(velocity, 1000f)).toLong()))

        albumCard.animate()
            .translationX(targetX)
            .rotation(targetRotation)
            .scaleX(0.90f)
            .scaleY(0.90f)
            .alpha(0f)
            .setDuration(duration)
            .setInterpolator(DecelerateInterpolator())
            .withEndAction {
                albumCard.translationX = 0f
                albumCard.rotation = 0f
                albumCard.scaleX = 0.90f
                albumCard.scaleY = 0.90f
                albumCard.alpha = 0f
                waitingForNewArtAfterSwipe = true

                if (toRight) MediaNotificationListener.skipPrevious()
                else MediaNotificationListener.skipNext()

                handler.postDelayed({
                    if (waitingForNewArtAfterSwipe) revealNewCardAfterSwipe()
                }, 550L)
            }
            .start()
    }

    private fun revealNewCardAfterSwipe() {
        waitingForNewArtAfterSwipe = false
        albumCard.animate().cancel()
        albumCard.animate()
            .scaleX(1f)
            .scaleY(1f)
            .alpha(1f)
            .setDuration(240)
            .setInterpolator(DecelerateInterpolator())
            .withEndAction { isSwipingOut = false }
            .start()
    }
    private fun updateMediaAndNavUI() {
        val musicActive = MediaNotificationListener.isMusicActive
        val musicPaused = MediaNotificationListener.isMusicPaused

        if (musicActive && waitingForBackgroundMusicReturn) {
            waitingForBackgroundMusicReturn = false
            try {
                val am = getSystemService(Context.ACTIVITY_SERVICE) as android.app.ActivityManager
                am.moveTaskToFront(taskId, android.app.ActivityManager.MOVE_TASK_NO_USER_ACTION)
            } catch (_: Exception) {
                val back = Intent(this, MainActivity::class.java).apply {
                    flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_REORDER_TO_FRONT
                }
                startActivity(back)
            }
        }

        if (musicActive) {
            shootingStarsView.stop()
            snowFallView.stop()
            snowFrontView.stop()
            wallpaperView.visibility = View.GONE
            bgBlurArt.visibility = View.VISIBLE
            albumCard.visibility = View.VISIBLE
            trackInfoContainer.visibility = View.VISIBLE

            clockAndTrackArea.setPadding(dpToPx(8), 0, dpToPx(28), 0)
            clockAndTrackArea.gravity = Gravity.TOP
            clockTime.gravity = Gravity.TOP or Gravity.START
            clockDate.gravity = Gravity.START
            spacerBetweenDateAndTrack.visibility = View.VISIBLE
            pauseDimOverlay.visibility = if (musicPaused) View.VISIBLE else View.GONE
        } else {
            albumCard.visibility = View.GONE
            trackInfoContainer.visibility = View.GONE
            bgBlurArt.visibility = View.GONE

            clockAndTrackArea.setPadding(dpToPx(8), 0, dpToPx(8), 0)
            clockAndTrackArea.gravity = Gravity.CENTER_VERTICAL
            clockTime.gravity = Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL
            clockDate.gravity = Gravity.CENTER_HORIZONTAL
            spacerBetweenDateAndTrack.visibility = View.GONE
            pauseDimOverlay.visibility = View.GONE

            applyScreensaverEffect()
            applyWallpaper()
        }

        val title = MediaNotificationListener.currentTitle
        val artist = MediaNotificationListener.currentArtist
        val art = MediaNotificationListener.currentArt
        val isLiked = MediaNotificationListener.isLiked

        if (!title.isNullOrEmpty()) trackTitle.text = title
        if (!artist.isNullOrEmpty()) trackArtist.text = artist

        if (art != null && art != lastBitmap) {
            lastBitmap = art
            if (waitingForNewArtAfterSwipe) {
                // Обложку ставим мгновенно — её в этот момент вдвигает свайп-анимация
                albumArt.setImageBitmap(art)
                // Фон меняем плавно, как при переключении с руля
                setImageWithCrossfade(bgBlurArt, art)
                revealNewCardAfterSwipe()
            } else {
                setImageWithCrossfade(albumArt, art)
                setImageWithCrossfade(bgBlurArt, art)
            }
        }

        btnLike.setImageResource(
            if (isLiked) R.drawable.ic_like_filled else R.drawable.ic_like_outline
        )
        btnLike.alpha = 1.0f
        btnDislike.alpha = 1.0f

        if (MediaNotificationListener.isNavActive) {
            navContainer.visibility = View.VISIBLE
            speedContainer.visibility = View.GONE

            val distStr = MediaNotificationListener.navDistance ?: ""
            navDistance.text = distStr

            val streetStr = MediaNotificationListener.navStreet
            if (!streetStr.isNullOrEmpty()) {
                navStreet.text = streetStr
                navStreet.visibility = View.VISIBLE
            } else {
                navStreet.visibility = View.GONE
            }

            val rawIcon = MediaNotificationListener.navIcon
            if (rawIcon != null) {
                if (rawIcon != lastRawNavIcon) {
                    lastRawNavIcon = rawIcon
                    processedNavIcon = extractCleanWhiteArrow(rawIcon)
                }
                navIcon.setImageBitmap(processedNavIcon)
                navIcon.visibility = View.VISIBLE
            } else {
                navIcon.visibility = View.GONE
            }

            updateNavPulse(distStr)
        } else {
            navContainer.visibility = View.GONE
            speedContainer.visibility = View.VISIBLE
            hasBeepedForCurrentManeuver = false
            stopNavPulse()
        }
    }

    private fun setImageWithCrossfade(imageView: ImageView, newBitmap: Bitmap, durationMs: Int = 400) {
        val oldDrawable = imageView.drawable
        val newDrawable = BitmapDrawable(resources, newBitmap)

        if (oldDrawable == null) {
            imageView.setImageDrawable(newDrawable)
            return
        }

        val transition = TransitionDrawable(arrayOf(oldDrawable, newDrawable))
        transition.isCrossFadeEnabled = true
        imageView.setImageDrawable(transition)
        transition.startTransition(durationMs)
    }

    private fun updateNavPulse(distStr: String) {
        val lower = distStr.lowercase().replace(",", ".")
        val num = Regex("""(\d+(?:\.\d+)?)""").find(lower)?.groupValues?.getOrNull(1)?.toFloatOrNull()
        val distanceMeters = when {
            num == null -> Int.MAX_VALUE
            lower.contains("км") || lower.contains("km") -> (num * 1000f).toInt()
            else -> num.toInt()
        }

        val thresholdMeters = when {
            currentSpeedKmh > 100 -> 1000
            currentSpeedKmh > 77 -> 500
            else -> 200
        }

        val shouldPulse = distanceMeters in 1..thresholdMeters

        if (shouldPulse) {
            if (!isNavPulsing) {
                isNavPulsing = true
                startNavPulseLoop()
            }
            if (currentSpeedKmh >= 90 && !hasBeepedForCurrentManeuver) {
                hasBeepedForCurrentManeuver = true
                playShortDoubleBeep()
            }
        } else {
            hasBeepedForCurrentManeuver = false
            if (isNavPulsing) {
                stopNavPulse()
            }
        }
    }

    private fun playShortDoubleBeep() {
        try {
            val toneGen = android.media.ToneGenerator(AudioManager.STREAM_NOTIFICATION, 85)
            toneGen.startTone(android.media.ToneGenerator.TONE_PROP_BEEP2, 220)
            handler.postDelayed({
                try {
                    toneGen.release()
                } catch (_: Exception) {
                }
            }, 350L)
        } catch (_: Exception) {
        }
    }

    private fun startNavPulseLoop() {
        if (!isNavPulsing) return
        navContainer.animate()
            .scaleX(1.07f)
            .scaleY(1.07f)
            .alpha(0.75f)
            .setDuration(450L)
            .withEndAction {
                if (!isNavPulsing) return@withEndAction
                navContainer.animate()
                    .scaleX(1.0f)
                    .scaleY(1.0f)
                    .alpha(1.0f)
                    .setDuration(450L)
                    .withEndAction { startNavPulseLoop() }
                    .start()
            }
            .start()
    }

    private fun stopNavPulse() {
        isNavPulsing = false
        navContainer.animate().cancel()
        navContainer.scaleX = 1.0f
        navContainer.scaleY = 1.0f
        navContainer.alpha = 1.0f
    }

    private fun dpToPx(dp: Int): Int = (dp * resources.displayMetrics.density).toInt()

    private fun showSettingsDialog() {
        val root = findViewById<FrameLayout>(R.id.rootLayout)
        val dialog = InAppDialog(this, root)

        fun makeRow(text: String, color: Int, size: Float = 17f, action: () -> Unit): TextView {
            return TextView(this).apply {
                this.text = text
                textSize = size
                setTextColor(color)
                setPadding(dpToPx(4), dpToPx(12), dpToPx(4), dpToPx(12))
                isClickable = true
                isFocusable = true
                setOnClickListener { action() }
            }
        }

        fun makeDivider(): View = View(this).apply {
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, dpToPx(1)
            ).apply {
                topMargin = dpToPx(18)
                bottomMargin = dpToPx(6)
            }
            setBackgroundColor(Color.parseColor("#22FFFFFF"))
        }

        fun makeScroll(): ScrollView = ScrollView(this).apply { isFillViewport = true }

        // ================= ВКЛАДКА «ОСНОВНЫЕ» =================
        val mainPage = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dpToPx(4), dpToPx(6), dpToPx(4), dpToPx(6))
        }

        val timeOptions = arrayOf(0L, 3000L, 5000L, 10000L)
        val timeLabels = arrayOf("Никогда", "3 сек", "5 сек", "10 сек")
        var selectedTimeIdx = timeOptions.indexOf(favoritesAutoHideMs).coerceAtLeast(0)

        val tvFavHide = TextView(this).apply {
            textSize = 17f
            setTextColor(Color.WHITE)
            setPadding(dpToPx(4), dpToPx(12), dpToPx(4), dpToPx(12))
            isClickable = true
            isFocusable = true
            text = "⏱ Автоскрытие избранного: ${timeLabels[selectedTimeIdx]} (нажмите для смены)"
            setOnClickListener {
                selectedTimeIdx = (selectedTimeIdx + 1) % timeOptions.size
                text = "⏱ Автоскрытие избранного: ${timeLabels[selectedTimeIdx]} (нажмите для смены)"
            }
        }
        mainPage.addView(tvFavHide)

        val hasUsage = hasUsageStatsPermission()
        mainPage.addView(makeRow(
            if (hasUsage) "✓ Доступ к проверке окон выдан" else "⚠ Выдать разрешение на проверку окон",
            if (hasUsage) Color.parseColor("#4CAF50") else Color.parseColor("#FF9800")
        ) {
            dialog.dismiss()
            try {
                startActivity(Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS))
            } catch (_: Exception) {}
        })

        val hasOverlay = Settings.canDrawOverlays(this)
        mainPage.addView(makeRow(
            if (hasOverlay) "✓ Разрешение «Поверх других» выдано" else "⚠ Разрешить поверх других приложений",
            if (hasOverlay) Color.parseColor("#4CAF50") else Color.parseColor("#FF9800")
        ) {
            if (!Settings.canDrawOverlays(this@MainActivity)) {
                try {
                    dialog.dismiss()
                    startActivity(
                        Intent(
                            Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                            Uri.parse("package:$packageName")
                        )
                    )
                } catch (_: Exception) {}
            }
        })

        // Служебный блок — внизу, приглушённый
        mainPage.addView(makeDivider())

        mainPage.addView(TextView(this).apply {
            text = "Служебное"
            textSize = 13f
            setTextColor(Color.parseColor("#66FFFFFF"))
            setPadding(dpToPx(4), dpToPx(2), dpToPx(4), dpToPx(2))
        })

        mainPage.addView(makeRow("🚀 Сделать Медиа Панель лаунчером", Color.parseColor("#99FFFFFF"), 15f) {
            try {
                val intent = Intent(Intent.ACTION_MAIN).apply {
                    addCategory(Intent.CATEGORY_HOME)
                    flags = Intent.FLAG_ACTIVITY_NEW_TASK
                }
                startActivity(intent)
            } catch (_: Exception) {
                Toast.makeText(this@MainActivity, "Не удалось открыть выбор лаунчера", Toast.LENGTH_SHORT).show()
            }
        })

        mainPage.addView(makeRow("⚠️ Сбросить лаунчер по умолчанию", Color.parseColor("#99FFFFFF"), 15f) {
            try {
                startActivity(Intent(Settings.ACTION_HOME_SETTINGS))
            } catch (_: Exception) {
                Toast.makeText(this@MainActivity, "Откройте Настройки -> Приложения -> Лаунчер", Toast.LENGTH_LONG).show()
            }
        })

        // ================= ВКЛАДКА «ПЕРСОНАЛИЗАЦИЯ» =================
        val personalPage = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dpToPx(4), dpToPx(6), dpToPx(4), dpToPx(6))
        }

        var pendingEffect = screensaverEffect

        val effectOptions = listOf(
            "stars" to "Звёзды (падающие)",
            "snow" to "Снег",
            "none" to "Ничего (только часы)"
        )
        val effectRows = mutableListOf<Pair<String, TextView>>()

        fun refreshEffectRows() {
            effectRows.forEach { (key, tv) ->
                val label = effectOptions.first { it.first == key }.second
                val selected = pendingEffect == key
                tv.text = (if (selected) "●  " else "○  ") + label
                tv.setTextColor(if (selected) Color.WHITE else Color.parseColor("#99FFFFFF"))
            }
        }

        personalPage.addView(TextView(this).apply {
            text = "Заставка (когда музыка не играет)"
            textSize = 14f
            setTextColor(Color.parseColor("#66FFFFFF"))
            setPadding(dpToPx(4), dpToPx(4), dpToPx(4), dpToPx(4))
        })

        effectOptions.forEach { (key, label) ->
            val tv = makeRow("○  $label", Color.parseColor("#99FFFFFF")) {
                pendingEffect = key
                refreshEffectRows()
            }
            effectRows.add(key to tv)
            personalPage.addView(tv)
        }
        refreshEffectRows()

        personalPage.addView(makeDivider())

        // ---------- СНЕГ ----------
        var pendingSnowStyle = snowStyle
        var pendingSnowFront = snowFrontEnabled

        val snowOptions = listOf(
            SnowFallView.STYLE_CALM to "Спокойный",
            SnowFallView.STYLE_WINDY to "Активный (с ветром)",
            SnowFallView.STYLE_STORM to "Метель"
        )
        val snowRows = mutableListOf<Pair<String, TextView>>()

        fun refreshSnowRows() {
            snowRows.forEach { (key, tv) ->
                val label = snowOptions.first { it.first == key }.second
                val selected = pendingSnowStyle == key
                tv.text = (if (selected) "●  " else "○  ") + label
                tv.setTextColor(if (selected) Color.WHITE else Color.parseColor("#99FFFFFF"))
            }
        }

        personalPage.addView(TextView(this).apply {
            text = "Снег"
            textSize = 14f
            setTextColor(Color.parseColor("#66FFFFFF"))
            setPadding(dpToPx(4), dpToPx(4), dpToPx(4), dpToPx(4))
        })

        snowOptions.forEach { (key, label) ->
            val tv = makeRow("○  $label", Color.parseColor("#99FFFFFF")) {
                pendingSnowStyle = key
                refreshSnowRows()
            }
            snowRows.add(key to tv)
            personalPage.addView(tv)
        }
        refreshSnowRows()

        val tvSnowFront = TextView(this).apply {
            textSize = 16f
            setTextColor(Color.WHITE)
            setPadding(dpToPx(4), dpToPx(12), dpToPx(4), dpToPx(6))
            isClickable = true
            isFocusable = true
            text = if (pendingSnowFront) "☑ Снег перед интерфейсом" else "☐ Снег перед интерфейсом"
            setOnClickListener {
                pendingSnowFront = !pendingSnowFront
                text = if (pendingSnowFront) "☑ Снег перед интерфейсом" else "☐ Снег перед интерфейсом"
            }
        }
        personalPage.addView(tvSnowFront)

        personalPage.addView(makeDivider())

        personalPage.addView(TextView(this).apply {
            text = "Обои (когда музыка не играет)"
            textSize = 14f
            setTextColor(Color.parseColor("#66FFFFFF"))
            setPadding(dpToPx(4), dpToPx(4), dpToPx(4), dpToPx(4))
        })

        val tvWallpaperStatus = TextView(this).apply {
            textSize = 15f
            setPadding(dpToPx(4), dpToPx(6), dpToPx(4), dpToPx(6))
        }

        fun refreshWallpaperStatus() {
            if (wallpaperUri.isEmpty()) {
                tvWallpaperStatus.text = "Сейчас: чёрный фон"
                tvWallpaperStatus.setTextColor(Color.parseColor("#99FFFFFF"))
            } else {
                tvWallpaperStatus.text = "Сейчас: обои выбраны"
                tvWallpaperStatus.setTextColor(Color.parseColor("#4CAF50"))
            }
        }
        refreshWallpaperStatus()
        personalPage.addView(tvWallpaperStatus)

        personalPage.addView(makeRow("🖼 Выбрать обои из галереи", Color.WHITE) {
            dialog.dismiss()
            pickWallpaper()
        })

        personalPage.addView(makeRow("⬛ Нет — чёрный фон", Color.parseColor("#CCFFFFFF")) {
            wallpaperUri = ""
            wallpaperBitmap = null
            wallpaperLoadedFor = ""
            wallpaperView.setImageDrawable(null)
            wallpaperView.visibility = View.GONE
            getSharedPreferences("screensaver_settings_v21", Context.MODE_PRIVATE)
                .edit().remove("wallpaper_uri").apply()
            refreshWallpaperStatus()
            Toast.makeText(this@MainActivity, "Обои отключены", Toast.LENGTH_SHORT).show()
        })

        personalPage.addView(makeDivider())

        personalPage.addView(TextView(this).apply {
            text = "Скоро здесь появятся:"
            textSize = 15f
            setTextColor(Color.parseColor("#99FFFFFF"))
            setPadding(dpToPx(4), dpToPx(8), dpToPx(4), dpToPx(8))
        })

        listOf(
            "• Прозрачность панели",
            "• Зеркальный режим для праворульной машины"
        ).forEach { line ->
            personalPage.addView(TextView(this).apply {
                text = line
                textSize = 15f
                setTextColor(Color.parseColor("#66FFFFFF"))
                setPadding(dpToPx(4), dpToPx(6), dpToPx(4), dpToPx(6))
            })
        }

        // ================= КАРКАС С ВКЛАДКАМИ =================
        val content = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }

        val tabMain = TextView(this).apply {
            text = "Основные"
            textSize = 17f
            gravity = Gravity.CENTER
            setPadding(dpToPx(20), dpToPx(10), dpToPx(20), dpToPx(10))
            isClickable = true
            isFocusable = true
        }

        val tabPersonal = TextView(this).apply {
            text = "Персонализация"
            textSize = 17f
            gravity = Gravity.CENTER
            setPadding(dpToPx(20), dpToPx(10), dpToPx(20), dpToPx(10))
            isClickable = true
            isFocusable = true
        }

        val tabRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, 0, 0, dpToPx(10))
        }

        val scroll = makeScroll()

        fun activeTabBg(): GradientDrawable = GradientDrawable().apply {
            cornerRadius = dpToPx(12).toFloat()
            setColor(Color.parseColor("#33FFFFFF"))
        }

        fun selectTab(isMain: Boolean) {
            tabMain.setTextColor(if (isMain) Color.WHITE else Color.parseColor("#80FFFFFF"))
            tabPersonal.setTextColor(if (isMain) Color.parseColor("#80FFFFFF") else Color.WHITE)
            tabMain.background = if (isMain) activeTabBg() else null
            tabPersonal.background = if (isMain) null else activeTabBg()

            scroll.removeAllViews()
            scroll.addView(if (isMain) mainPage else personalPage)
        }

        tabMain.setOnClickListener { selectTab(true) }
        tabPersonal.setOnClickListener { selectTab(false) }

        tabRow.addView(tabMain)
        tabRow.addView(View(this).apply {
            layoutParams = LinearLayout.LayoutParams(dpToPx(8), dpToPx(1))
        })
        tabRow.addView(tabPersonal)

        content.addView(
            tabRow,
            LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            )
        )
        content.addView(
            scroll,
            LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f)
        )

        selectTab(true)

        dialog.show(
            title = "Настройки Медиа Панели",
            content = content,
            buttons = listOf(
                InAppDialog.DialogButton("Отмена") { },
                InAppDialog.DialogButton("Сохранить") {
                    favoritesAutoHideMs = timeOptions[selectedTimeIdx]
                    screensaverEffect = pendingEffect
                    snowStyle = pendingSnowStyle
                    snowFrontEnabled = pendingSnowFront
                    favoriteController.setAutoHideTime(favoritesAutoHideMs)
                    getSharedPreferences("screensaver_settings_v21", Context.MODE_PRIVATE)
                        .edit()
                        .putLong("fav_auto_hide_ms", favoritesAutoHideMs)
                        .putString("screensaver_effect", screensaverEffect)
                        .putString("snow_style", snowStyle)
                        .putBoolean("snow_front", snowFrontEnabled)
                        .apply()
                    applyScreensaverEffect()
                }
            ),
            contentHeightPx = (root.height * 0.62f).toInt()
        )
    }
    private fun hasUsageStatsPermission(): Boolean {
        val appOps = getSystemService(Context.APP_OPS_SERVICE) as AppOpsManager
        val mode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            appOps.unsafeCheckOpNoThrow(
                AppOpsManager.OPSTR_GET_USAGE_STATS,
                Process.myUid(),
                packageName
            )
        } else {
            @Suppress("DEPRECATION")
            appOps.checkOpNoThrow(
                AppOpsManager.OPSTR_GET_USAGE_STATS,
                Process.myUid(),
                packageName
            )
        }
        return mode == AppOpsManager.MODE_ALLOWED
    }

    private fun openYandexMusicApp() {
        val intent = packageManager.getLaunchIntentForPackage("ru.yandex.music")
        if (intent != null) {
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            startActivity(intent)
        } else {
            Toast.makeText(this, "Яндекс Музыка не установлена", Toast.LENGTH_SHORT).show()
        }
    }

    private fun launchYandexMusicInBackground() {
        Toast.makeText(this, "Запускаю Яндекс Музыку в фоне...", Toast.LENGTH_SHORT).show()
        val am = getSystemService(Context.AUDIO_SERVICE) as AudioManager

        fun sendPlay() {
            try {
                val down = Intent(Intent.ACTION_MEDIA_BUTTON).apply {
                    setPackage("ru.yandex.music")
                    putExtra(Intent.EXTRA_KEY_EVENT, KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_MEDIA_PLAY))
                }
                sendBroadcast(down)
                val up = Intent(Intent.ACTION_MEDIA_BUTTON).apply {
                    setPackage("ru.yandex.music")
                    putExtra(Intent.EXTRA_KEY_EVENT, KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_MEDIA_PLAY))
                }
                sendBroadcast(up)
            } catch (_: Exception) {}
            am.dispatchMediaKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_MEDIA_PLAY))
            am.dispatchMediaKeyEvent(KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_MEDIA_PLAY))
        }

        fun sendPause() {
            try {
                val down = Intent(Intent.ACTION_MEDIA_BUTTON).apply {
                    setPackage("ru.yandex.music")
                    putExtra(Intent.EXTRA_KEY_EVENT, KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_MEDIA_PAUSE))
                }
                sendBroadcast(down)
                val up = Intent(Intent.ACTION_MEDIA_BUTTON).apply {
                    setPackage("ru.yandex.music")
                    putExtra(Intent.EXTRA_KEY_EVENT, KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_MEDIA_PAUSE))
                }
                sendBroadcast(up)
            } catch (_: Exception) {}
            am.dispatchMediaKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_MEDIA_PAUSE))
            am.dispatchMediaKeyEvent(KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_MEDIA_PAUSE))
        }

        sendPlay()
        handler.postDelayed({ sendPause() }, 500L)

        handler.postDelayed({
            if (!MediaNotificationListener.isMusicActive) {
                val intent = packageManager.getLaunchIntentForPackage("ru.yandex.music") ?: return@postDelayed
                waitingForBackgroundMusicReturn = true
                intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                startActivity(intent)

                handler.postDelayed({ sendPlay() }, 2000L)
                handler.postDelayed({ sendPause() }, 2500L)
            }
        }, 3500L)
    }

    private fun openYandexNavigator() {
        val intent = packageManager.getLaunchIntentForPackage("ru.yandex.yandexnavi")
            ?: packageManager.getLaunchIntentForPackage("ru.yandex.yandexmaps")
        if (intent != null) {
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            startActivity(intent)
        } else {
            Toast.makeText(this, "Яндекс Навигатор не установлен", Toast.LENGTH_SHORT).show()
        }
    }

    private fun initLocationAndWeather() {
        locationManager = getSystemService(Context.LOCATION_SERVICE) as LocationManager
        if (ActivityCompat.checkSelfPermission(this, android.Manifest.permission.ACCESS_FINE_LOCATION)
            != PackageManager.PERMISSION_GRANTED
        ) {
            ActivityCompat.requestPermissions(
                this,
                arrayOf(
                    android.Manifest.permission.ACCESS_FINE_LOCATION,
                    android.Manifest.permission.ACCESS_COARSE_LOCATION
                ),
                101
            )
            return
        }
        startLocationUpdates()
    }

    @SuppressLint("MissingPermission")
    private fun startLocationUpdates() {
        val lm = locationManager ?: return
        try {
            if (lm.isProviderEnabled(LocationManager.GPS_PROVIDER)) {
                lm.requestLocationUpdates(LocationManager.GPS_PROVIDER, 1500L, 1f, gpsListener)
            }
            if (lm.isProviderEnabled(LocationManager.NETWORK_PROVIDER)) {
                lm.requestLocationUpdates(LocationManager.NETWORK_PROVIDER, 10_000L, 10f, gpsListener)
            }
        } catch (_: Exception) {
        }

        try {
            var bestLoc: Location? = null
            for (provider in lm.getProviders(true)) {
                val loc = lm.getLastKnownLocation(provider) ?: continue
                if (bestLoc == null || loc.time > bestLoc.time) {
                    bestLoc = loc
                }
            }
            if (bestLoc != null) {
                fetchWeatherIfNeeded(bestLoc.latitude, bestLoc.longitude)
            }
        } catch (_: Exception) {
        }
    }
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == reqPickWallpaper && resultCode == RESULT_OK) {
            val uri = data?.data ?: return
            try {
                contentResolver.takePersistableUriPermission(
                    uri, Intent.FLAG_GRANT_READ_URI_PERMISSION
                )
            } catch (_: Exception) {
            }
            wallpaperUri = uri.toString()
            wallpaperBitmap = null
            wallpaperLoadedFor = ""
            getSharedPreferences("screensaver_settings_v21", Context.MODE_PRIVATE)
                .edit().putString("wallpaper_uri", wallpaperUri).apply()
            applyWallpaper()
            Toast.makeText(this, "Обои установлены", Toast.LENGTH_SHORT).show()
        }
    }

    override fun onRequestPermissionsResult(
        requestCode: Int,
        permissions: Array<out String>,
        grantResults: IntArray
    ) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == 101 && grantResults.isNotEmpty() &&
            grantResults.firstOrNull() == PackageManager.PERMISSION_GRANTED
        ) {
            startLocationUpdates()
        }
    }

    private fun updateStopTimerIfStanding() {
        if (stopStartTimeMs > 0L) {
            val elapsedSec = (SystemClock.elapsedRealtime() - stopStartTimeMs) / 1000L
            val mins = elapsedSec / 60L
            val secs = elapsedSec % 60L
            speedOrStopValue.text = String.format(Locale.US, "%02d:%02d", mins, secs)
            speedOrStopLabel.text = "стоянка"
        }
    }

    private fun fetchWeatherIfNeeded(lat: Double, lon: Double) {
        val now = SystemClock.elapsedRealtime()

        val hasWeather = weatherTemp.text != "--°"
        if (now - lastWeatherFetchMs < 15 * 60_000L && hasWeather) return
        if (!hasWeather && now - lastWeatherFetchMs < 2 * 60_000L) return

        lastWeatherFetchMs = now

        thread {
            try {
                val urlStr = "https://api.open-meteo.com/v1/forecast" +
                        "?latitude=$lat&longitude=$lon&current_weather=true"
                val conn = (URL(urlStr).openConnection() as HttpURLConnection).apply {
                    connectTimeout = 7000
                    readTimeout = 7000
                    requestMethod = "GET"
                }
                val body = conn.inputStream.use { input ->
                    BufferedReader(InputStreamReader(input)).readText()
                }
                conn.disconnect()

                val current = JSONObject(body).getJSONObject("current_weather")
                val temp = Math.round(current.getDouble("temperature")).toInt()
                val code = current.getInt("weathercode")
                val desc = mapWeatherCode(code)

                runOnUiThread {
                    weatherTemp.text = if (temp > 0) "+$temp°" else "$temp°"
                    weatherDesc.text = desc
                }
            } catch (_: Exception) {
            }
        }
    }

    private fun mapWeatherCode(code: Int): String = when (code) {
        0 -> "Ясно"
        1, 2, 3 -> "Облачно"
        45, 48 -> "Туман"
        51, 53, 55, 61, 63, 65, 80, 81, 82 -> "Дождь"
        71, 73, 75, 77, 85, 86 -> "Снег"
        95, 96, 99 -> "Гроза"
        else -> "Погода"
    }

    private fun extractCleanWhiteArrow(src: Bitmap): Bitmap {
        val w = src.width
        val h = src.height
        val pixels = IntArray(w * h)
        src.getPixels(pixels, 0, w, 0, 0, w, h)

        var transparentCount = 0
        var darkCount = 0
        var brightCount = 0

        for (p in pixels) {
            val a = Color.alpha(p)
            if (a < 40) {
                transparentCount++
            } else {
                val lum = (Color.red(p) * 299 + Color.green(p) * 587 + Color.blue(p) * 114) / 1000
                if (lum < 110) darkCount++ else brightCount++
            }
        }

        val total = pixels.size
        val hasTransparentBg = transparentCount > total * 0.25f

        for (i in pixels.indices) {
            val p = pixels[i]
            val a = Color.alpha(p)
            val lum = (Color.red(p) * 299 + Color.green(p) * 587 + Color.blue(p) * 114) / 1000

            val isArrowPixel = if (hasTransparentBg) {
                a > 60
            } else if (brightCount > darkCount) {
                lum < 120
            } else {
                lum > 140
            }

            pixels[i] = if (isArrowPixel) Color.argb(if (hasTransparentBg) a else 255, 255, 255, 255) else Color.TRANSPARENT
        }

        return Bitmap.createBitmap(pixels, w, h, Bitmap.Config.ARGB_8888)
    }

    private fun updateClock() {
        val now = Date()
        clockTime.text = timeFormat.format(now)
        val rawDate = dateFormat.format(now)
        clockDate.text = rawDate.replaceFirstChar { it.uppercase() }
    }

    private fun checkNotificationPermission() {
        val enabledListeners = Settings.Secure.getString(contentResolver, "enabled_notification_listeners")
        val myComponent = ComponentName(this, MediaNotificationListener::class.java).flattenToString()
        if (enabledListeners == null || !enabledListeners.contains(myComponent)) {
            startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))
        }
    }

    fun enableFullscreen() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            window.setDecorFitsSystemWindows(false)
            window.insetsController?.let { controller ->
                controller.hide(WindowInsets.Type.statusBars() or WindowInsets.Type.navigationBars())
                controller.systemBarsBehavior = WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            }
        } else {
            @Suppress("DEPRECATION")
            window.decorView.systemUiVisibility = (
                    View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
                            or View.SYSTEM_UI_FLAG_LAYOUT_STABLE
                            or View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
                            or View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
                            or View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
                            or View.SYSTEM_UI_FLAG_FULLSCREEN
                    )
        }
    }
}
