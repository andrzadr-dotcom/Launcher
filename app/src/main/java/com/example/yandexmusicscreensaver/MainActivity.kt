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
import android.view.animation.AccelerateInterpolator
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
    private lateinit var barTextBlock: LinearLayout
    private var barSwitchWaiting = false
    private var barSwitchFromRight = false

    private lateinit var snowFallView: SnowFallView
    private lateinit var wallpaperView: ImageView
    private lateinit var bgBlurArt: ImageView
    private lateinit var albumCard: CardView
    private lateinit var pauseDimOverlay: View
    private lateinit var albumArt: ImageView
    private lateinit var clockTime: TextView
    private lateinit var clockDate: TextView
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

    private lateinit var starFieldView: StarFieldView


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

    // v.39: темы и прозрачность панели
    private lateinit var sceneBackground: View
    private lateinit var leftSidePanel: View
    private var themeId: String = "custom"
    private var panelAlpha: Int = 0x33

    private var wallpaperUri: String = ""
    private var wallpaperBitmap: Bitmap? = null
    private var wallpaperLoadedFor: String = ""
    private val reqPickWallpaper = 202

    // v.36: свёрнутая обложка
    private lateinit var mainContentRow: View
    private lateinit var collapsedBar: LinearLayout
    private lateinit var barArtist: TextView
    private lateinit var barTitle: TextView
    private lateinit var btnBarLike: ImageButton
    private lateinit var btnBarDislike: ImageButton
    private lateinit var btnBarExpand: ImageButton
    private lateinit var btnBarClose: ImageButton
    private var isCardCollapsed = false
    private var isWaveRunning = false
    private var wasPausedBefore = true
    private var swipeOutStartedMs = 0L
    private var isMusicClosed = false
    private var closedAtMs = 0L
    private lateinit var btnCollapseCard: ImageButton
    private lateinit var albumArea: LinearLayout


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
        setupCollapsedBar()
        setupPhysicalCardSwipe()
        checkNotificationPermission()
        initLocationAndWeather()

        favoriteController =
            FavoriteController(this, middleBlockContainer, favoritesPanel, favoritesRecyclerView)
        appDrawerController =
            AppDrawerController(this, findViewById(R.id.rootLayout), favoriteController)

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
                    if (!favoriteController.isOpen && swipeStartX < screenWidth * 0.25f && dx > 60f && Math.abs(
                            dx
                        ) > Math.abs(dy)
                    ) {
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
            if (!isAlbumFullScreen()) {
                applyScreensaverEffect()
                applyWallpaper()
            }
            updateGestureExclusions()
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
        starFieldView.stop()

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
        themeId = prefs.getString("theme_id", "custom") ?: "custom"
        panelAlpha = prefs.getInt("panel_alpha", 0x33)
        favoriteController.setAutoHideTime(favoritesAutoHideMs)
        applyPanelTransparency()
        applyTheme()
    }

    /** Какой эффект заставки даёт тема. */
    private fun themeEffect(id: String): String = when (id) {
        "snow_night" -> "snow"
        "star_night" -> "stars"
        else -> "none"
    }

    /** Применяет фон темы (градиент) или убирает его в режиме «Своё». */
    private fun applyTheme() {
        val colors: IntArray? = when (themeId) {
            "snow_night" -> intArrayOf(
                Color.parseColor("#0A1020"),
                Color.parseColor("#1B2A44")
            )

            "star_night" -> intArrayOf(
                Color.parseColor("#05050A"),
                Color.parseColor("#0D1226")
            )

            "warm_evening" -> intArrayOf(
                Color.parseColor("#1A0F0A"),
                Color.parseColor("#2A1810")
            )

            "pure_black" -> intArrayOf(Color.BLACK, Color.BLACK)
            else -> null
        }

        sceneBackground.background = if (colors == null) {
            null
        } else {
            GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, colors)
        }

        applyWallpaper()
        applyScreensaverEffect()
    }

    /** Красит левую панель по выбранной прозрачности. */
    private fun applyPanelTransparency() {
        leftSidePanel.setBackgroundColor(Color.argb(panelAlpha, 0, 0, 0))
    }

    private fun applyScreensaverEffect() {
        if (isAlbumFullScreen()) {
            shootingStarsView.stop()
            snowFallView.stop()
            starFieldView.stop()
            return
        }

        val effect = if (themeId == "custom") screensaverEffect else themeEffect(themeId)

        // Небо — только в теме «Звёздное небо»
        val showStarField = themeId == "star_night"
        if (showStarField) starFieldView.start() else starFieldView.stop()

        when (effect) {
            "snow" -> {
                shootingStarsView.stop()
                snowFallView.start()
            }

            "none" -> {
                shootingStarsView.stop()
                snowFallView.stop()
            }

            else -> {
                snowFallView.stop()
                shootingStarsView.start()
            }
        }
    }
    /**
     * Показывает или прячет обои.
     * Прячем, когда играет музыка (там своя размытая обложка).
     */
    /**
     * Показывает или прячет обои.
     * Прячем только когда обложка занимает весь экран (музыка идёт полным видом).
     */
    private fun applyWallpaper() {
        if (isAlbumFullScreen()) {
            wallpaperView.visibility = View.GONE
            return
        }
        // v.39: в режиме темы обои не используются, показывает градиент темы
        if (themeId != "custom") {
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
                if (bmp != null && !isAlbumFullScreen() && themeId == "custom") {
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
        starFieldView = findViewById(R.id.starFieldView)

        wallpaperView = findViewById(R.id.wallpaperView)
        sceneBackground = findViewById(R.id.sceneBackground)
        leftSidePanel = findViewById(R.id.leftSidePanel)

        bgBlurArt = findViewById(R.id.bgBlurArt)
        albumArea = findViewById(R.id.albumArea)
        albumCard = findViewById(R.id.albumCard)
        pauseDimOverlay = findViewById(R.id.pauseDimOverlay)
        albumArt = findViewById(R.id.albumArt)
        clockTime = findViewById(R.id.clockTime)
        clockDate = findViewById(R.id.clockDate)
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

        // v.36: свёрнутая обложка
        mainContentRow = findViewById(R.id.mainContentRow)
        collapsedBar = findViewById(R.id.collapsedBar)
        barArtist = findViewById(R.id.barArtist)
        barTitle = findViewById(R.id.barTitle)
        barTextBlock = findViewById(R.id.barTextBlock)
        btnBarLike = findViewById(R.id.btnBarLike)
        btnBarDislike = findViewById(R.id.btnBarDislike)
        btnBarExpand = findViewById(R.id.btnBarExpand)
        btnBarClose = findViewById(R.id.btnBarClose)
        btnCollapseCard = findViewById(R.id.btnCollapseCard)

        // Бегущие строки работают только у «выбранных» TextView

        findViewById<TextView>(R.id.buildVersionTag).text = "v." + BuildConfig.VERSION_NAME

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
        val clockLongClick = View.OnLongClickListener {
            if (!isMusicLive()) {
                launchYandexMusicInBackground()
                true
            } else {
                false
            }
        }
        clockTime.setOnLongClickListener(clockLongClick)
        clockDate.setOnLongClickListener(clockLongClick)


    }

    @SuppressLint("ClickableViewAccessibility")
    private fun setupCollapsedBar() {
        collapsedBar.post {
            val lp = collapsedBar.layoutParams as FrameLayout.LayoutParams
            lp.width = (resources.displayMetrics.widthPixels * 0.80f).toInt() - dpToPx(48)
            collapsedBar.layoutParams = lp
        }

        barArtist.isSelected = true
        barTitle.isSelected = true

        btnBarLike.setOnClickListener {
            MediaNotificationListener.toggleLike()
            it.animate().scaleX(1.25f).scaleY(1.25f).setDuration(120).withEndAction {
                it.animate().scaleX(1f).scaleY(1f).setDuration(120).start()
            }.start()
        }

        btnBarDislike.setOnClickListener {
            MediaNotificationListener.triggerDislike()
            it.animate().scaleX(0.8f).scaleY(0.8f).setDuration(120).withEndAction {
                it.animate().scaleX(1f).scaleY(1f).setDuration(120).start()
            }.start()
        }

        btnBarExpand.setOnClickListener {
            if (isCardCollapsed) animateExpandCard()
        }

        btnBarClose.setOnClickListener {
            closeMusic()
        }

        btnCollapseCard.setOnClickListener {
            closeMusic()
        }

        // Жесты по полоске: текст едет за пальцем, кнопки стоят на месте
        var downX = 0f
        var downY = 0f
        var isSwipe = false
        var isHorizontal = false
        var isLongPressTriggered = false

        val longPressRunnable = Runnable {
            if (!isSwipe) {
                isLongPressTriggered = true
                openYandexMusicApp()
            }
        }

        collapsedBar.setOnTouchListener { _, event ->
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    downX = event.rawX
                    downY = event.rawY
                    isSwipe = false
                    isHorizontal = false
                    isLongPressTriggered = false
                    barTextBlock.animate().cancel()
                    handler.postDelayed(longPressRunnable, 550L)
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = event.rawX - downX
                    val dy = event.rawY - downY

                    if (!isSwipe) {
                        if (abs(dx) > 16f && abs(dx) > abs(dy)) {
                            isSwipe = true
                            isHorizontal = true
                            handler.removeCallbacks(longPressRunnable)
                        } else if (abs(dy) > 20f) {
                            isSwipe = true
                            isHorizontal = false
                            handler.removeCallbacks(longPressRunnable)
                        }
                    }

                    if (isSwipe && isHorizontal) {
                        barTextBlock.translationX = dx * 0.6f
                        val maxShift = (collapsedBar.width * 0.5f).coerceAtLeast(1f)
                        val progress = (abs(dx) / maxShift).coerceIn(0f, 1f)
                        barTextBlock.alpha = 1f - progress * 0.7f
                    }
                    true
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    handler.removeCallbacks(longPressRunnable)
                    val dx = event.rawX - downX
                    val dy = event.rawY - downY

                    when {
                        isLongPressTriggered -> {
                        }
                        isSwipe && isHorizontal -> {
                            if (abs(dx) > 70f) {
                                animateBarSwitch(dx < 0f)
                            } else {
                                barTextBlock.animate()
                                    .translationX(0f)
                                    .alpha(1f)
                                    .setDuration(220)
                                    .setInterpolator(OvershootInterpolator(1.1f))
                                    .start()
                            }
                        }
                        isSwipe && dy < -70f -> {
                            if (isCardCollapsed) animateExpandCard()
                        }
                        event.actionMasked == MotionEvent.ACTION_UP && !isSwipe -> {
                            MediaNotificationListener.playPause()
                        }
                    }

                    isSwipe = false
                    isHorizontal = false
                    true
                }
                else -> false
            }
        }
    }

    /** Свайп по полоске: текст уезжает в сторону, трек переключается. */
    private fun animateBarSwitch(toLeft: Boolean) {
        barSwitchWaiting = true
        barSwitchFromRight = !toLeft

        val target = (collapsedBar.width * 0.5f).coerceAtLeast(dpToPx(80).toFloat())
        barTextBlock.animate().cancel()
        barTextBlock.animate()
            .translationX(if (toLeft) -target else target)
            .alpha(0f)
            .setDuration(160)
            .setInterpolator(DecelerateInterpolator())
            .start()

        if (toLeft) MediaNotificationListener.skipNext()
        else MediaNotificationListener.skipPrevious()

        handler.postDelayed({
            if (barSwitchWaiting) revealBarText()
        }, 600L)
    }

    /** Новый текст приезжает с противоположной стороны. */
    private fun revealBarText() {
        if (!barSwitchWaiting) return
        barSwitchWaiting = false

        val start = (collapsedBar.width * 0.35f).coerceAtLeast(dpToPx(60).toFloat())
        barTextBlock.animate().cancel()
        barTextBlock.translationX = if (barSwitchFromRight) start else -start
        barTextBlock.alpha = 0f
        barTextBlock.animate()
            .translationX(0f)
            .alpha(1f)
            .setDuration(260)
            .setInterpolator(DecelerateInterpolator())
            .start()
    }

    private fun flashBar() {
        collapsedBar.animate().cancel()
        collapsedBar.animate().alpha(0.55f).setDuration(110).withEndAction {
            if (isCardCollapsed) {
                collapsedBar.animate().alpha(1f).setDuration(160).start()
            }
        }.start()
    }

    private fun closeMusic() {
        if (isMusicClosed) {
            // Флаг завис, хотя музыка реально играет — сбрасываем и закрываем заново
            if (MediaNotificationListener.isMusicActive && !MediaNotificationListener.isMusicPaused) {
                isMusicClosed = false
            } else {
                return
            }
        }
        isMusicClosed = true
        closedAtMs = SystemClock.elapsedRealtime()

        val fromCard = !isCardCollapsed
        isCardCollapsed = false

        // Яндекс Музыка иногда проглатывает первую команду — отправляем дважды
        MediaNotificationListener.stopPlayback()
        handler.postDelayed({ MediaNotificationListener.stopPlayback() }, 400L)

        if (fromCard) {
            isWaveRunning = true
            val dur = 400L

            applyScreensaverEffect()
            applyWallpaper()

            albumCard.animate().cancel()
            albumCard.animate()
                .translationY(albumCard.height * 1.15f)
                .setDuration(dur)
                .setInterpolator(DecelerateInterpolator())
                .start()

            albumArea.animate().cancel()
            albumArea.animate().alpha(0f).setDuration(dur).start()

            // v.37: подпись трека уходит вместе с обложкой
            trackInfoContainer.animate().cancel()
            trackInfoContainer.animate().alpha(0f).setDuration(dur).start()

            bgBlurArt.animate().cancel()
            bgBlurArt.animate().alpha(0f).setDuration(dur).start()

            collapsedBar.animate().cancel()
            collapsedBar.visibility = View.GONE

            handler.postDelayed({
                isWaveRunning = false
                updateMediaAndNavUI()
            }, dur + 60)
        } else {
            collapsedBar.animate().cancel()
            collapsedBar.animate().alpha(0f).setDuration(260).start()
            handler.postDelayed({ updateMediaAndNavUI() }, 280L)
        }
    }

    private fun updateBarText() {
        val title = MediaNotificationListener.currentTitle
        val artist = MediaNotificationListener.currentArtist
        barTitle.text = if (title.isNullOrEmpty()) "Яндекс Музыка" else title
        if (artist.isNullOrEmpty()) {
            barArtist.visibility = View.GONE
        } else {
            barArtist.visibility = View.VISIBLE
            barArtist.text = artist
        }
        // v.40: новый трек приехал — впускаем текст
        if (barSwitchWaiting) revealBarText()
    }
    /**
     * Обложка занимает весь экран (обычный вид с музыкой).
     */
    /**
     * Музыка «живая»: играет и пользователь её не закрыл крестиком.
     */
    private fun isMusicLive(): Boolean =
        MediaNotificationListener.isMusicActive && !isMusicClosed

    /**
     * Обложка занимает весь экран (обычный вид с музыкой).
     */
    private fun isAlbumFullScreen(): Boolean =
        isMusicLive() && !isCardCollapsed


    /**
     * Области, где система не перехватывает свайпы.
     * Левая панель — всегда, полоска — только когда она видна.
     */
    private fun updateGestureExclusions() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return
        val w = resources.displayMetrics.widthPixels
        val h = resources.displayMetrics.heightPixels
        val rects = mutableListOf(android.graphics.Rect(0, 0, (w * 0.20f).toInt(), h))
        if (collapsedBar.visibility == View.VISIBLE) {
            val barHeight =
                if (collapsedBar.height > 0) collapsedBar.height + dpToPx(36) else dpToPx(120)
            rects.add(android.graphics.Rect((w * 0.20f).toInt(), h - barHeight, w, h))
        }
        findViewById<View>(R.id.rootLayout).systemGestureExclusionRects = rects
    }

    private fun animateCollapseCard() {
        if (isCardCollapsed) return
        isCardCollapsed = true
        isWaveRunning = true
        isSwipingOut = false
        waitingForNewArtAfterSwipe = false

        val dur = 480L

        pauseDimOverlay.visibility = View.GONE

        // Полоска приходит
        barSwitchWaiting = false
        barTextBlock.animate().cancel()
        barTextBlock.translationX = 0f
        barTextBlock.alpha = 1f

        collapsedBar.animate().cancel()
        collapsedBar.visibility = View.VISIBLE
        collapsedBar.alpha = 0f
        collapsedBar.translationY = 0f
        collapsedBar.animate()
            .alpha(1f)
            .setDuration(320)
            .setInterpolator(DecelerateInterpolator())
            .start()

        // Обложка продолжает путь с того места, где её отпустил палец:
        // ничего не сбрасываем и не ждём
        albumArea.animate().cancel()
        albumArea.visibility = View.VISIBLE
        albumArea.alpha = 1f

        albumCard.animate().cancel()
        albumCard.visibility = View.VISIBLE
        albumCard.animate()
            .translationY(
                if (albumCard.height > 0) albumCard.height * 1.15f else dpToPx(400).toFloat()
            )
            .alpha(0f)
            .scaleX(0.96f)
            .scaleY(0.96f)
            .setDuration(dur)
            .setInterpolator(DecelerateInterpolator())
            .start()

        trackInfoContainer.animate().cancel()
        trackInfoContainer.visibility = View.VISIBLE
        trackInfoContainer.alpha = 1f
        trackInfoContainer.animate()
            .alpha(0f)
            .setDuration(dur)
            .setInterpolator(DecelerateInterpolator())
            .start()

        // Обои показываем сразу (дёшево), эффекты — после волны
        applyWallpaper()

        bgBlurArt.animate().cancel()
        bgBlurArt.visibility = View.VISIBLE
        bgBlurArt.alpha = 0.45f
        bgBlurArt.animate()
            .alpha(0f)
            .setDuration(dur)
            .setInterpolator(DecelerateInterpolator())
            .start()

        handler.postDelayed({
            applyScreensaverEffect()
        }, dur + 80)

        handler.postDelayed({
            isWaveRunning = false
            if (isCardCollapsed) updateMediaAndNavUI()
        }, dur + 160)
    }

    private fun animateExpandCard() {
        if (!isCardCollapsed) return
        isCardCollapsed = false
        isWaveRunning = true

        val dur = 480L

        // Уходит полоска
        collapsedBar.animate().cancel()
        collapsedBar.animate()
            .alpha(0f)
            .setDuration(320)
            .setInterpolator(AccelerateInterpolator())
            .start()

        barSwitchWaiting = false
        barTextBlock.animate().cancel()
        barTextBlock.translationX = 0f
        barTextBlock.alpha = 1f

        // Приходит обложка — мягко, с задержкой 60 мс
        albumArea.animate().cancel()
        albumArea.visibility = View.VISIBLE
        albumArea.alpha = 0f
        albumArea.animate()
            .alpha(1f)
            .setStartDelay(60)
            .setDuration(dur)
            .setInterpolator(DecelerateInterpolator())
            .start()

        albumCard.animate().cancel()
        albumCard.visibility = View.VISIBLE
        albumCard.translationX = 0f
        albumCard.rotation = 0f
        albumCard.alpha = 0f
        albumCard.scaleX = 0.96f
        albumCard.scaleY = 0.96f
        albumCard.translationY =
            if (albumCard.height > 0) albumCard.height * 1.15f else dpToPx(400).toFloat()
        albumCard.animate()
            .translationY(0f)
            .alpha(1f)
            .scaleX(1f)
            .scaleY(1f)
            .setStartDelay(60)
            .setDuration(dur)
            .setInterpolator(DecelerateInterpolator())
            .start()

        trackInfoContainer.animate().cancel()
        trackInfoContainer.visibility = View.VISIBLE
        trackInfoContainer.alpha = 0f
        trackInfoContainer.animate()
            .alpha(1f)
            .setStartDelay(60)
            .setDuration(dur)
            .setInterpolator(DecelerateInterpolator())
            .start()

        bgBlurArt.animate().cancel()
        bgBlurArt.visibility = View.VISIBLE
        bgBlurArt.alpha = 0f
        bgBlurArt.animate()
            .alpha(0.45f)
            .setStartDelay(60)
            .setDuration(dur)
            .setInterpolator(DecelerateInterpolator())
            .start()

        shootingStarsView.stop()
        snowFallView.stop()
        starFieldView.stop()
        wallpaperView.animate().cancel()
        wallpaperView.visibility = View.GONE

        pauseDimOverlay.visibility = if (MediaNotificationListener.isMusicPaused) View.VISIBLE else View.GONE

        handler.postDelayed({
            isWaveRunning = false
            if (!isCardCollapsed) updateMediaAndNavUI()
        }, dur + 80)
    }

    /**
     * Мгновенно приводит часы к нужному виду (без анимации).
     * toRight = true — часы в правом верхнем углу, большие слева скрыты.
     */
    @SuppressLint("ClickableViewAccessibility")
    private fun setupPhysicalCardSwipe() {
        var downX = 0f
        var downY = 0f
        var isDragging = false
        var isVerticalDrag = false
        var isLongPressTriggered = false
        var velocityTracker: VelocityTracker? = null

        val longPressRunnable = Runnable {
            if (!isDragging && !isVerticalDrag && !isSwipingOut) {
                isLongPressTriggered = true
                openYandexMusicApp()
            }
        }

        albumCard.setOnTouchListener { _, event ->
            if (isSwipingOut || isCardCollapsed) return@setOnTouchListener true

            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    downX = event.rawX
                    downY = event.rawY
                    isDragging = false
                    isVerticalDrag = false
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

                    if (!isDragging && !isVerticalDrag) {
                        if (dy > 24f && abs(dy) > abs(dx) * 1.2f) {
                            isVerticalDrag = true
                            handler.removeCallbacks(longPressRunnable)
                        } else if (abs(dx) > 18f && abs(dx) > abs(dy)) {
                            isDragging = true
                            handler.removeCallbacks(longPressRunnable)
                        }
                    }

                    if (isVerticalDrag) {
                        val height = if (albumCard.height > 0) albumCard.height.toFloat() else 1f
                        val progress = (dy / (height * 0.9f)).coerceIn(0f, 1f)
                        albumCard.translationY = dy * (1f - progress * 0.35f)
                        val scale = 1f - progress * 0.12f
                        albumCard.scaleX = scale
                        albumCard.scaleY = scale
                        albumCard.alpha = 1f - progress * 0.55f
                    } else if (isDragging) {
                        albumCard.translationX = dx
                        if (albumCard.width > 0) {
                            albumCard.rotation = (dx / albumCard.width) * 10f
                        }
                        val progress = min(1f, abs(dx) / (albumCard.width.coerceAtLeast(1) * 0.75f))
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
                    val vy = velocityTracker?.yVelocity ?: 0f
                    velocityTracker?.recycle()
                    velocityTracker = null

                    if (isLongPressTriggered) {
                        true
                    } else if (isVerticalDrag) {
                        val dy = event.rawY - downY
                        val threshold = albumCard.height * 0.16f
                        if (dy > threshold || vy > 1200f) {
                            animateCollapseCard()
                        } else {
                            albumCard.animate()
                                .translationY(0f)
                                .scaleX(1f)
                                .scaleY(1f)
                                .alpha(1f)
                                .setDuration(240)
                                .setInterpolator(OvershootInterpolator(1.05f))
                                .start()
                        }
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
                        albumCard.animate().scaleX(0.95f).scaleY(0.95f).setDuration(90)
                            .withEndAction {
                                albumCard.animate().scaleX(1f).scaleY(1f).setDuration(110).start()
                            }.start()
                        MediaNotificationListener.playPause()
                    }
                    isDragging = false
                    isVerticalDrag = false
                    true
                }

                else -> false
            }
        }
    }

    private fun animateCardOutAndSwitch(toRight: Boolean, velocity: Float) {
        isSwipingOut = true
        swipeOutStartedMs = SystemClock.elapsedRealtime()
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
        isSwipingOut = false
        swipeOutStartedMs = 0L
        albumCard.animate().cancel()
        albumCard.animate()
            .translationX(0f)
            .rotation(0f)
            .scaleX(1f)
            .scaleY(1f)
            .alpha(1f)
            .setDuration(240)
            .setInterpolator(DecelerateInterpolator())
            .start()
    }

    /**
     * Приводит карточку в порядок, но только если она свободна.
     * Во время свайпа/ожидания обложки не трогаем — иначе анимация
     * обрывается и карточка навсегда остаётся «занятой».
     */
    private fun resetAlbumCardIfIdle() {
        if (isSwipingOut || waitingForNewArtAfterSwipe) return
        albumCard.animate().cancel()
        albumCard.translationX = 0f
        albumCard.translationY = 0f
        albumCard.rotation = 0f
        albumCard.scaleX = 1f
        albumCard.scaleY = 1f
        albumCard.alpha = 1f
    }

    private fun updateMediaAndNavUI() {
        // Пока идёт волна растворения, экран не трогаем
        if (isWaveRunning) return

        // Страховка: признак «идёт свайп» завис — возвращаем карточку
        if (isSwipingOut && swipeOutStartedMs > 0L &&
            SystemClock.elapsedRealtime() - swipeOutStartedMs > 2000L
        ) {
            revealNewCardAfterSwipe()
        }

        // «Закрыто» снимаем только при реальном переходе «пауза → играет»
        val rawActive = MediaNotificationListener.isMusicActive
        val rawPaused = MediaNotificationListener.isMusicPaused
        if (isMusicClosed && rawActive && !rawPaused && wasPausedBefore) {
            isMusicClosed = false
        }
        wasPausedBefore = !rawActive || rawPaused

        val musicActive = isMusicLive()
        val musicPaused = rawPaused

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

        if (!musicActive) isCardCollapsed = false
        val collapsed = musicActive && isCardCollapsed

        if (collapsed) {
            // ---------- СВЁРНУТО ----------
            bgBlurArt.animate().cancel()
            bgBlurArt.alpha = 0.45f
            bgBlurArt.visibility = View.GONE

            resetAlbumCardIfIdle()
            albumArea.animate().cancel()
            albumArea.alpha = 1f
            albumArea.visibility = View.INVISIBLE
            trackInfoContainer.animate().cancel()
            trackInfoContainer.alpha = 1f
            trackInfoContainer.visibility = View.INVISIBLE


            collapsedBar.animate().cancel()
            collapsedBar.visibility = View.VISIBLE
            collapsedBar.alpha = 1f
            collapsedBar.translationY = 0f
            barSwitchWaiting = false
            barTextBlock.animate().cancel()
            barTextBlock.translationX = 0f
            barTextBlock.alpha = 1f
            pauseDimOverlay.visibility = View.GONE

            applyScreensaverEffect()
            applyWallpaper()

        } else if (musicActive) {
            // ---------- ОБЫЧНЫЙ ВИД ----------
            shootingStarsView.stop()
            snowFallView.stop()
            starFieldView.stop()
            wallpaperView.animate().cancel()
            wallpaperView.alpha = 1f

            wallpaperView.visibility = View.GONE

            bgBlurArt.animate().cancel()
            bgBlurArt.alpha = 0.45f
            bgBlurArt.visibility = View.VISIBLE

            resetAlbumCardIfIdle()
            albumArea.animate().cancel()
            albumArea.alpha = 1f
            albumArea.visibility = View.VISIBLE
            trackInfoContainer.animate().cancel()
            trackInfoContainer.alpha = 1f
            trackInfoContainer.visibility = View.VISIBLE


            collapsedBar.animate().cancel()
            collapsedBar.visibility = View.GONE
            collapsedBar.alpha = 1f
            collapsedBar.translationY = 0f

            pauseDimOverlay.visibility = if (musicPaused) View.VISIBLE else View.GONE

        } else {
            // ---------- МУЗЫКИ НЕТ ----------
            resetAlbumCardIfIdle()
            albumArea.animate().cancel()
            albumArea.alpha = 1f
            albumArea.visibility = View.INVISIBLE
            trackInfoContainer.animate().cancel()
            trackInfoContainer.alpha = 1f
            trackInfoContainer.visibility = View.INVISIBLE


            bgBlurArt.animate().cancel()
            bgBlurArt.alpha = 0.45f
            bgBlurArt.visibility = View.GONE

            collapsedBar.animate().cancel()
            collapsedBar.visibility = View.GONE
            collapsedBar.alpha = 1f
            collapsedBar.translationY = 0f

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
        updateBarText()

        if (art != null && art != lastBitmap) {
            lastBitmap = art
            if (waitingForNewArtAfterSwipe) {
                albumArt.setImageBitmap(art)
                setImageWithCrossfade(bgBlurArt, art)
                revealNewCardAfterSwipe()
            } else {
                setImageWithCrossfade(albumArt, art)
                setImageWithCrossfade(bgBlurArt, art)
            }
        }

        val likeIcon = if (isLiked) R.drawable.ic_like_filled else R.drawable.ic_like_outline
        btnLike.setImageResource(likeIcon)
        btnBarLike.setImageResource(likeIcon)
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

        updateGestureExclusions()
    }

    private fun setImageWithCrossfade(
        imageView: ImageView,
        newBitmap: Bitmap,
        durationMs: Int = 400
    ) {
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
        val num =
            Regex("""(\d+(?:\.\d+)?)""").find(lower)?.groupValues?.getOrNull(1)?.toFloatOrNull()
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
                text =
                    "⏱ Автоскрытие избранного: ${timeLabels[selectedTimeIdx]} (нажмите для смены)"
            }
        }
        mainPage.addView(tvFavHide)

        val hasUsage = hasUsageStatsPermission()
        mainPage.addView(
            makeRow(
                if (hasUsage) "✓ Доступ к проверке окон выдан" else "⚠ Выдать разрешение на проверку окон",
                if (hasUsage) Color.parseColor("#4CAF50") else Color.parseColor("#FF9800")
            ) {
                dialog.dismiss()
                try {
                    startActivity(Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS))
                } catch (_: Exception) {
                }
            })

        val hasOverlay = Settings.canDrawOverlays(this)
        mainPage.addView(
            makeRow(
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
                    } catch (_: Exception) {
                    }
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

        mainPage.addView(
            makeRow(
                "🚀 Сделать Медиа Панель лаунчером",
                Color.parseColor("#99FFFFFF"),
                15f
            ) {
                try {
                    val intent = Intent(Intent.ACTION_MAIN).apply {
                        addCategory(Intent.CATEGORY_HOME)
                        flags = Intent.FLAG_ACTIVITY_NEW_TASK
                    }
                    startActivity(intent)
                } catch (_: Exception) {
                    Toast.makeText(
                        this@MainActivity,
                        "Не удалось открыть выбор лаунчера",
                        Toast.LENGTH_SHORT
                    ).show()
                }
            })

        mainPage.addView(
            makeRow(
                "⚠️ Сбросить лаунчер по умолчанию",
                Color.parseColor("#99FFFFFF"),
                15f
            ) {
                try {
                    startActivity(Intent(Settings.ACTION_HOME_SETTINGS))
                } catch (_: Exception) {
                    Toast.makeText(
                        this@MainActivity,
                        "Откройте Настройки -> Приложения -> Лаунчер",
                        Toast.LENGTH_LONG
                    ).show()
                }
            })

        // ================= ВКЛАДКА «ПЕРСОНАЛИЗАЦИЯ» =================
        val personalPage = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dpToPx(4), dpToPx(6), dpToPx(4), dpToPx(6))
        }

        var pendingEffect = screensaverEffect
        var pendingTheme = themeId


        // ---------- ТЕМЫ ----------
        personalPage.addView(TextView(this).apply {
            text = "Тема (фон + заставка)"
            textSize = 14f
            setTextColor(Color.parseColor("#66FFFFFF"))
            setPadding(dpToPx(4), dpToPx(4), dpToPx(4), dpToPx(4))
        })

        val themeLabels = mapOf(
            "snow_night" to "Снежная ночь",
            "star_night" to "Звёздное небо",
            "warm_evening" to "Тёплый вечер",
            "pure_black" to "Чистый чёрный",
            "custom" to "Своё (обои и заставка вручную)"
        )
        val themeOrder = listOf("snow_night", "star_night", "warm_evening", "pure_black", "custom")
        val themeRows = mutableListOf<Pair<String, TextView>>()

        // Ручная настройка — показывается только в теме «Своё»
        val fineTuning = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
        }

        fun refreshThemeRows() {
            themeRows.forEach { (key, tv) ->
                val selected = pendingTheme == key
                tv.text = (if (selected) "●  " else "○  ") + (themeLabels[key] ?: key)
                tv.setTextColor(if (selected) Color.WHITE else Color.parseColor("#99FFFFFF"))
            }
            fineTuning.visibility = if (pendingTheme == "custom") View.VISIBLE else View.GONE
        }

        themeOrder.forEach { key ->
            val tv = makeRow("○  ${themeLabels[key]}", Color.parseColor("#99FFFFFF")) {
                pendingTheme = key
                refreshThemeRows()
            }
            themeRows.add(key to tv)
            personalPage.addView(tv)
        }

        // ---------- ТОНКАЯ НАСТРОЙКА (только «Своё») ----------
        fineTuning.addView(makeDivider())
        fineTuning.addView(TextView(this).apply {
            text = "Заставка (когда музыка не играет)"
            textSize = 14f
            setTextColor(Color.parseColor("#66FFFFFF"))
            setPadding(dpToPx(4), dpToPx(4), dpToPx(4), dpToPx(4))
        })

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

        effectOptions.forEach { (key, label) ->
            val tv = makeRow("○  $label", Color.parseColor("#99FFFFFF")) {
                pendingEffect = key
                refreshEffectRows()
            }
            effectRows.add(key to tv)
            fineTuning.addView(tv)
        }
        refreshEffectRows()

        fineTuning.addView(makeDivider())
        fineTuning.addView(TextView(this).apply {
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
        fineTuning.addView(tvWallpaperStatus)

        fineTuning.addView(makeRow("🖼 Выбрать обои из галереи", Color.WHITE) {
            dialog.dismiss()
            pickWallpaper()
        })

        fineTuning.addView(makeRow("⬛ Нет — чёрный фон", Color.parseColor("#CCFFFFFF")) {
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

        personalPage.addView(fineTuning)
        refreshThemeRows()

        // ---------- ПАНЕЛЬ ----------
        personalPage.addView(makeDivider())
        personalPage.addView(TextView(this).apply {
            text = "Прозрачность панели"
            textSize = 14f
            setTextColor(Color.parseColor("#66FFFFFF"))
            setPadding(dpToPx(4), dpToPx(4), dpToPx(4), dpToPx(4))
        })

        val panelOptions = intArrayOf(0x14, 0x33, 0x73)
        val panelLabels = arrayOf("Прозрачная (8%)", "Лёгкая (20%)", "Плотная (45%)")
        var selectedPanelIdx = panelOptions.indexOf(panelAlpha)
        if (selectedPanelIdx < 0) selectedPanelIdx = 1

        val panelRows = mutableListOf<Pair<Int, TextView>>()

        fun refreshPanelRows() {
            panelRows.forEach { (idx, tv) ->
                val selected = selectedPanelIdx == idx
                tv.text = (if (selected) "●  " else "○  ") + panelLabels[idx]
                tv.setTextColor(if (selected) Color.WHITE else Color.parseColor("#99FFFFFF"))
            }
        }

        panelOptions.indices.forEach { idx ->
            val tv = makeRow("○  ${panelLabels[idx]}", Color.parseColor("#99FFFFFF")) {
                selectedPanelIdx = idx
                refreshPanelRows()
            }
            panelRows.add(idx to tv)
            personalPage.addView(tv)
        }
        refreshPanelRows()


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
                    themeId = pendingTheme
                    panelAlpha = panelOptions[selectedPanelIdx]
                    favoriteController.setAutoHideTime(favoritesAutoHideMs)
                    getSharedPreferences("screensaver_settings_v21", Context.MODE_PRIVATE)
                        .edit()
                        .putLong("fav_auto_hide_ms", favoritesAutoHideMs)
                        .putString("screensaver_effect", screensaverEffect)
                        .putString("theme_id", themeId)
                        .putInt("panel_alpha", panelAlpha)
                        .apply()
                    applyPanelTransparency()
                    applyTheme()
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
                    putExtra(
                        Intent.EXTRA_KEY_EVENT,
                        KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_MEDIA_PLAY)
                    )
                }
                sendBroadcast(down)
                val up = Intent(Intent.ACTION_MEDIA_BUTTON).apply {
                    setPackage("ru.yandex.music")
                    putExtra(
                        Intent.EXTRA_KEY_EVENT,
                        KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_MEDIA_PLAY)
                    )
                }
                sendBroadcast(up)
            } catch (_: Exception) {
            }
            am.dispatchMediaKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_MEDIA_PLAY))
            am.dispatchMediaKeyEvent(KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_MEDIA_PLAY))
        }

        fun sendPause() {
            try {
                val down = Intent(Intent.ACTION_MEDIA_BUTTON).apply {
                    setPackage("ru.yandex.music")
                    putExtra(
                        Intent.EXTRA_KEY_EVENT,
                        KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_MEDIA_PAUSE)
                    )
                }
                sendBroadcast(down)
                val up = Intent(Intent.ACTION_MEDIA_BUTTON).apply {
                    setPackage("ru.yandex.music")
                    putExtra(
                        Intent.EXTRA_KEY_EVENT,
                        KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_MEDIA_PAUSE)
                    )
                }
                sendBroadcast(up)
            } catch (_: Exception) {
            }
            am.dispatchMediaKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_MEDIA_PAUSE))
            am.dispatchMediaKeyEvent(KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_MEDIA_PAUSE))
        }

        sendPlay()
        handler.postDelayed({ sendPause() }, 500L)

        handler.postDelayed({
            if (!MediaNotificationListener.isMusicActive) {
                val intent = packageManager.getLaunchIntentForPackage("ru.yandex.music")
                    ?: return@postDelayed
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
        if (ActivityCompat.checkSelfPermission(
                this,
                android.Manifest.permission.ACCESS_FINE_LOCATION
            )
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
                lm.requestLocationUpdates(
                    LocationManager.NETWORK_PROVIDER,
                    10_000L,
                    10f,
                    gpsListener
                )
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
            val hours = elapsedSec / 3600L
            val mins = (elapsedSec % 3600L) / 60L
            val secs = elapsedSec % 60L
            speedOrStopValue.text = if (hours > 0) {
                String.format(Locale.US, "%d:%02d:%02d", hours, mins, secs)
            } else {
                String.format(Locale.US, "%02d:%02d", mins, secs)
            }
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

            pixels[i] = if (isArrowPixel) Color.argb(
                if (hasTransparentBg) a else 255,
                255,
                255,
                255
            ) else Color.TRANSPARENT
        }

        return Bitmap.createBitmap(pixels, w, h, Bitmap.Config.ARGB_8888)
    }

    private fun updateClock() {
        val now = Date()
        clockTime.text = timeFormat.format(now)
        clockDate.text = dateFormat.format(now).replaceFirstChar { it.uppercase() }
    }

    private fun checkNotificationPermission() {
        val enabledListeners =
            Settings.Secure.getString(contentResolver, "enabled_notification_listeners")
        val myComponent =
            ComponentName(this, MediaNotificationListener::class.java).flattenToString()
        if (enabledListeners == null || !enabledListeners.contains(myComponent)) {
            startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))
        }
    }

    fun enableFullscreen() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            window.setDecorFitsSystemWindows(false)
            window.insetsController?.let { controller ->
                controller.hide(WindowInsets.Type.statusBars() or WindowInsets.Type.navigationBars())
                controller.systemBarsBehavior =
                    WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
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
