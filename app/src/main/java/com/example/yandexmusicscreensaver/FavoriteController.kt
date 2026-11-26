package com.example.yandexmusicscreensaver

import android.widget.PopupMenu
import android.app.AlertDialog
import android.content.Context
import android.content.Intent
import android.graphics.drawable.Drawable
import android.os.Handler
import android.os.Looper
import android.view.LayoutInflater
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.cardview.widget.CardView
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.RecyclerView
import kotlin.concurrent.thread

class FavoriteController(
    private val context: Context,
    private val middleBlockContainer: FrameLayout,
    private val favoritesPanel: CardView,
    private val favoritesRecyclerView: RecyclerView
) {
    var isOpen = false
    private var autoHideMs = 0L
    private var currentColumns = 2
    private var currentIconSizePx = 0
    private val handler = Handler(Looper.getMainLooper())
    private var hideRunnable: Runnable? = null

    private val prefs by lazy { context.getSharedPreferences("favorites_prefs", Context.MODE_PRIVATE) }
    private var favoritePackages = mutableListOf<String>()

    // Кэш всех приложений, чтобы не грузить каждый раз при открытии диалога
    private var allInstalledApps: List<AppDrawerController.AppInfo> = emptyList()

    data class FavAppInfo(val label: String, val packageName: String, val icon: Drawable)

    init {
        // Настройка сетки избранного (2 колонки)
        favoritesRecyclerView.layoutManager = GridLayoutManager(context, 2)
        // v.25: грузим избранное сразу, чтобы App Drawer видел состояние
        loadSavedFavorites()
    }

    fun setAutoHideTime(ms: Long) {
        autoHideMs = ms
    }

    private fun loadSavedFavorites() {
        val savedStr = prefs.getString("fav_packages", "") ?: ""
        favoritePackages = if (savedStr.isEmpty()) mutableListOf() else savedStr.split(",").toMutableList()
    }

    private fun saveFavorites() {
        prefs.edit().putString("fav_packages", favoritePackages.joinToString(",")).apply()
    }
    fun isFavorite(pkg: String): Boolean = favoritePackages.contains(pkg)

    fun addFavorite(pkg: String): Boolean {
        if (favoritePackages.contains(pkg)) return true
        if (favoritePackages.size >= 8) return false
        favoritePackages.add(pkg)
        saveFavorites()
        if (isOpen) refreshGrid()
        return true
    }

    fun removeFavorite(pkg: String) {
        favoritePackages.remove(pkg)
        saveFavorites()
        if (isOpen) refreshGrid()
    }

    fun openPanel() {
        if (isOpen) return
        isOpen = true
        loadSavedFavorites()

        favoritesPanel.visibility = View.VISIBLE
        favoritesPanel.animate()
            .translationX(0f)
            .setDuration(250)
            .start()

        // v.26: Ждем отрисовки панели, чтобы узнать реальные размеры
        favoritesRecyclerView.post {
            recalcGridParams()
            refreshGrid()
        }

        scheduleAutoHide()
    }
    fun closePanel() {
        if (!isOpen) return
        isOpen = false
        cancelAutoHide()

        val widthPx = favoritesPanel.width.toFloat()
        favoritesPanel.animate()
            .translationX(-widthPx - 100f)
            .setDuration(250)
            .withEndAction { favoritesPanel.visibility = View.INVISIBLE }
            .start()
    }
    private fun recalcGridParams() {
        val w = favoritesRecyclerView.width - favoritesRecyclerView.paddingLeft - favoritesRecyclerView.paddingRight
        val h = favoritesRecyclerView.height - favoritesRecyclerView.paddingTop - favoritesRecyclerView.paddingBottom
        if (w <= 0 || h <= 0) return

        var bestCols = 2
        var bestIconSize = 0

        // Перебираем от 2 до 4 колонок, ищем самый крупный размер иконки для 8 ячеек
        for (cols in 2..4) {
            val rows = (8 + cols - 1) / cols
            val cellW = w / cols
            val cellH = h / rows
            // 0.65 - коэффициент, чтобы иконка не прилипала к краям
            val iconSize = (minOf(cellW, cellH) * 0.65f).toInt()

            if (iconSize > bestIconSize) {
                bestIconSize = iconSize
                bestCols = cols
            }
        }

        if (bestCols != currentColumns || bestIconSize != currentIconSizePx) {
            currentColumns = bestCols
            currentIconSizePx = bestIconSize
            favoritesRecyclerView.layoutManager = GridLayoutManager(context, currentColumns)
            // Принудительно перерисовываем сетку, чтобы применились новые размеры
            favoritesRecyclerView.adapter?.notifyDataSetChanged()
        }
    }
    private fun scheduleAutoHide() {
        cancelAutoHide()
        if (autoHideMs > 0L) {
            hideRunnable = Runnable { closePanel() }
            handler.postDelayed(hideRunnable!!, autoHideMs)
        }
    }

    private fun cancelAutoHide() {
        hideRunnable?.let { handler.removeCallbacks(it) }
        hideRunnable = null
    }

    private fun refreshGrid() {
        val pm = context.packageManager
        val favApps = mutableListOf<FavAppInfo>()

        // Загружаем сохраненные приложения
        for (pkg in favoritePackages) {
            if (favApps.size >= 8) break
            try {
                val appInfo = pm.getApplicationInfo(pkg, 0)
                val label = pm.getApplicationLabel(appInfo).toString()
                val icon = pm.getApplicationIcon(appInfo)
                favApps.add(FavAppInfo(label, pkg, icon))
            } catch (_: Exception) {
                // Приложение было удалено с телефона
            }
        }

        favoritesRecyclerView.adapter = FavAdapter(favApps)
    }

    private fun showAddAppDialog() {
        Toast.makeText(context, "Загрузка списка приложений...", Toast.LENGTH_SHORT).show()
        cancelAutoHide() // v.26: Пауза таймера

        thread {
            if (allInstalledApps.isEmpty()) {
                val intent = Intent(Intent.ACTION_MAIN, null).apply { addCategory(Intent.CATEGORY_LAUNCHER) }
                val resolveInfos = context.packageManager.queryIntentActivities(intent, 0)
                allInstalledApps = resolveInfos.map {
                    AppDrawerController.AppInfo(
                        it.loadLabel(context.packageManager).toString(),
                        it.activityInfo.packageName,
                        it.loadIcon(context.packageManager)
                    )
                }.filter { it.packageName != context.packageName }.sortedBy { it.label }
            }

            (context as? MainActivity)?.runOnUiThread {
                val dialogView = LinearLayout(context).apply {
                    orientation = LinearLayout.VERTICAL
                    setPadding(32, 32, 32, 32)
                }
                val listView = RecyclerView(context)
                listView.layoutManager = GridLayoutManager(context, 4)
                dialogView.addView(listView)

                val dialog = AlertDialog.Builder(context)
                    .setTitle("Добавить в избранное")
                    .setView(dialogView)
                    .setNegativeButton("Отмена", null)
                    .create()

// v.26: Возвращаем таймер и полный экран после закрытия диалога
                dialog.setOnDismissListener {
                    scheduleAutoHide()
                    (context as? MainActivity)?.enableFullscreen()
                }

                listView.adapter = object : RecyclerView.Adapter<RecyclerView.ViewHolder>() {
                    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): RecyclerView.ViewHolder {
                        val v = LayoutInflater.from(parent.context).inflate(R.layout.item_app, parent, false)
                        return object : RecyclerView.ViewHolder(v) {}
                    }
                    override fun onBindViewHolder(holder: RecyclerView.ViewHolder, position: Int) {
                        val app = allInstalledApps[position]
                        holder.itemView.findViewById<ImageView>(R.id.appIcon).setImageDrawable(app.icon)
                        holder.itemView.findViewById<TextView>(R.id.appName).text = app.label
                        holder.itemView.setOnClickListener {
                            if (!favoritePackages.contains(app.packageName)) {
                                if (favoritePackages.size < 8) {
                                    favoritePackages.add(app.packageName)
                                    saveFavorites()
                                    refreshGrid()
                                } else {
                                    Toast.makeText(context, "Максимум 8 приложений", Toast.LENGTH_SHORT).show()
                                }
                            }
                            dialog.dismiss()
                        }
                    }
                    override fun getItemCount() = allInstalledApps.size
                }
                dialog.show()
            }
        }
    }

    private fun showRemoveDialog(app: FavAppInfo) {
        AlertDialog.Builder(context)
            .setTitle("Избранное")
            .setMessage("Удалить «${app.label}» из избранного?")
            .setPositiveButton("Удалить") { _, _ ->
                favoritePackages.remove(app.packageName)
                saveFavorites()
                refreshGrid()
            }
            .setNegativeButton("Отмена", null)
            .show()
    }
    private fun showFavPopupMenu(anchor: View, app: FavAppInfo) {
        cancelAutoHide() // v.26: Пауза таймера, пока меню открыто

        val popup = PopupMenu(context, anchor)
        popup.menu.add(0, 1, 0, "Удалить из избранного")
        popup.setOnMenuItemClickListener { item ->
            when (item.itemId) {
                1 -> {
                    removeFavorite(app.packageName)
                    true
                }
                else -> false
            }
        }

        // v.26: Возвращаем таймер и полный экран после закрытия
        popup.setOnDismissListener {
            scheduleAutoHide()
            (context as? MainActivity)?.enableFullscreen()
        }

        popup.show()
    }
    private inner class FavAdapter(private val apps: List<FavAppInfo>) : RecyclerView.Adapter<FavAdapter.ViewHolder>() {

        inner class ViewHolder(view: View) : RecyclerView.ViewHolder(view) {
            val icon: ImageView = view.findViewById(R.id.favIcon)
        }

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): ViewHolder {
            val view = LayoutInflater.from(parent.context).inflate(R.layout.item_favorite, parent, false)
            return ViewHolder(view)
        }

        override fun onBindViewHolder(holder: ViewHolder, position: Int) {
            // v.26: Применяем динамический размер иконки
            if (currentIconSizePx > 0) {
                val params = holder.icon.layoutParams
                params.width = currentIconSizePx
                params.height = currentIconSizePx
                holder.icon.layoutParams = params
            }

            // Если это последняя ячейка и приложений меньше 8 — показываем кнопку "+"
            if (position == apps.size && apps.size < 8) {
                holder.icon.setImageResource(android.R.drawable.ic_input_add)
                holder.icon.setColorFilter(android.graphics.Color.WHITE)
                holder.itemView.setOnClickListener { showAddAppDialog() }
                holder.itemView.setOnLongClickListener(null) // Сбрасываем долгий тап для кнопки "+"
            } else {
                val app = apps[position]
                holder.icon.setImageDrawable(app.icon)
                holder.icon.clearColorFilter()

                holder.itemView.setOnClickListener {
                    val intent = context.packageManager.getLaunchIntentForPackage(app.packageName)
                    if (intent != null) {
                        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                        context.startActivity(intent)
                        closePanel()
                    }
                }

                holder.itemView.setOnLongClickListener { v ->
                    showFavPopupMenu(v, app)
                    true
                }
            }
        }
        override fun getItemCount(): Int {
            return if (apps.size < 8) apps.size + 1 else apps.size
        }
    }
}