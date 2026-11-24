package com.example.yandexmusicscreensaver

import android.annotation.SuppressLint
import android.app.AlertDialog
import android.app.AppOpsManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.RenderEffect
import android.graphics.Shader
import android.graphics.drawable.BitmapDrawable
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

        appDrawerController = AppDrawerController(this, findViewById(R.id.rootLayout))
        favoriteController = FavoriteController(this, middleBlockContainer, favoritesPanel, favoritesRecyclerView)

        loadSettings()
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) {
            enableFullscreen()
            if (!MediaNotificationListener.isMusicActive) {
                shootingStarsView.visibility = View.VISIBLE
                shootingStarsView.start()
            }
        }
    }

    override fun onResume() {
        super.onResume()
        enableFullscreen()

        handler.removeCallbacks(clockAndTimersRunnable)
        handler.post(clockAndTimersRunnable)

        MediaNotificationListener.onDataChanged = {
            runOnUiThread { updateMediaAndNavUI() }
        }
        updateMediaAndNavUI()
    }

    override fun onPause() {
        super.onPause()
        shootingStarsView.stop()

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
        favoriteController.setAutoHideTime(favoritesAutoHideMs)
    }

    private fun initViews() {
        shootingStarsView = findViewById(R.id.shootingStarsView)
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

        navContainer.setOnClickListener {
            openYandexNavigator()
        }

        speedContainer.setOnClickListener {
            openYandexNavigator()
        }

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