package com.example.yandexmusicscreensaver

import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.Settings
import android.content.Context
import android.content.Intent
import android.graphics.drawable.Drawable
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.TextView
import android.widget.Toast
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.RecyclerView
import java.text.Collator
import java.util.Locale
import kotlin.concurrent.thread

class AppDrawerController(
    private val ctx: Context,
    private val rootLayout: FrameLayout,
    private val favoriteController: FavoriteController
) {
    private val context get() = ctx
    private var drawerView: View? = null
    private val inAppMenu by lazy { InAppMenu(context, rootLayout) }
    var isOpen = false

    data class AppInfo(
        val label: String,
        val packageName: String,
        val icon: Drawable
    )

    fun toggle() {
        if (isOpen) hide() else show()
    }

    fun show() {
        if (isOpen) return
        isOpen = true

        drawerView = LayoutInflater.from(context).inflate(R.layout.app_drawer, rootLayout, false)
        val recyclerView = drawerView?.findViewById<RecyclerView>(R.id.appsRecyclerView)
        val btnClose = drawerView?.findViewById<View>(R.id.btnCloseDrawer)

        btnClose?.setOnClickListener { hide() }

        // Настройка GridLayoutManager в зависимости от ширины экрана
        val spanCount = if (context.resources.configuration.screenWidthDp >= 800) 6 else 4
        recyclerView?.layoutManager = GridLayoutManager(context, spanCount)

        // Анимация появления (снизу вверх, легкая)
        drawerView?.alpha = 0f
        drawerView?.translationY = 50f
        rootLayout.addView(drawerView)
        drawerView?.animate()?.alpha(1f)?.translationY(0f)?.setDuration(200)?.start()

        loadAppsAsync(recyclerView)

    }

    fun refreshApps() {
        if (!isOpen) return
        val recyclerView = drawerView?.findViewById<RecyclerView>(R.id.appsRecyclerView) ?: return
        loadAppsAsync(recyclerView)
    }

    private fun showAppPopupMenu(anchor: View, app: AppInfo) {
        val inFav = favoriteController.isFavorite(app.packageName)
        val items = mutableListOf<InAppMenu.MenuItem>()

        if (inFav) {
            items.add(InAppMenu.MenuItem("Удалить из избранного") {
                favoriteController.removeFavorite(app.packageName)
                Toast.makeText(context, "Удалено из избранного", Toast.LENGTH_SHORT).show()
            })
        } else {
            items.add(InAppMenu.MenuItem("Добавить в избранное") {
                val ok = favoriteController.addFavorite(app.packageName)
                if (!ok) {
                    Toast.makeText(context, "Максимум 8 приложений", Toast.LENGTH_SHORT).show()
                } else {
                    Toast.makeText(context, "Добавлено в избранное", Toast.LENGTH_SHORT).show()
                }
            })
        }

        items.add(InAppMenu.MenuItem("Удалить приложение", destructive = true) {
            uninstallApp(app.packageName)
        })

        inAppMenu.show(anchor, items)
    }

    private fun uninstallApp(packageName: String) {
        try {
            val appInfo = context.packageManager.getApplicationInfo(packageName, 0)
            if ((appInfo.flags and ApplicationInfo.FLAG_SYSTEM) != 0) {
                Toast.makeText(context, "Системное приложение — удалить нельзя", Toast.LENGTH_SHORT)
                    .show()
                return
            }

            val uri = Uri.fromParts("package", packageName, null)
            val uninstallIntent = Intent(Intent.ACTION_UNINSTALL_PACKAGE, uri).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            val deleteIntent = Intent(Intent.ACTION_DELETE, uri).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            val fallbackIntent = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, uri).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }

            when {
                uninstallIntent.resolveActivity(context.packageManager) != null ->
                    context.startActivity(uninstallIntent)

                deleteIntent.resolveActivity(context.packageManager) != null ->
                    context.startActivity(deleteIntent)

                else ->
                    context.startActivity(fallbackIntent)
            }
        } catch (e: PackageManager.NameNotFoundException) {
            Toast.makeText(context, "Приложение уже удалено", Toast.LENGTH_SHORT).show()
            refreshApps()
        } catch (e: Exception) {
            Toast.makeText(context, "Ошибка: ${e.message}", Toast.LENGTH_SHORT).show()
        }
    }

    fun hide() {
        if (!isOpen) return
        isOpen = false

        drawerView?.animate()
            ?.alpha(0f)
            ?.translationY(50f)
            ?.setDuration(200)
            ?.withEndAction {
                rootLayout.removeView(drawerView)
                drawerView = null
            }
            ?.start()
    }

    private fun loadAppsAsync(recyclerView: RecyclerView?) {
        recyclerView ?: return

        // Загружаем в фоновом потоке, чтобы не вешать интерфейс
        thread {
            val pm = context.packageManager
            val intent = Intent(Intent.ACTION_MAIN, null).apply {
                addCategory(Intent.CATEGORY_LAUNCHER)
            }

            val resolveInfos = pm.queryIntentActivities(intent, 0)

            val appList = resolveInfos
                .filter { it.activityInfo.packageName != context.packageName } // Исключаем нашу "Медиа Панель"
                .map {
                    val label = it.loadLabel(pm).toString()
                    val icon = it.loadIcon(pm)
                    AppInfo(label, it.activityInfo.packageName, icon)
                }
                // Сортируем по алфавиту с поддержкой русского языка
                .sortedWith(compareBy(Collator.getInstance(Locale("ru", "RU"))) { it.label })

            // Возвращаемся в UI-поток для обновления адаптера
            (context as? android.app.Activity)?.runOnUiThread {
                if (isOpen) {
                    recyclerView.adapter = AppAdapter(appList)
                }
            }
        }
    }

    private inner class AppAdapter(private val apps: List<AppInfo>) :
        RecyclerView.Adapter<AppAdapter.ViewHolder>() {

        inner class ViewHolder(view: View) : RecyclerView.ViewHolder(view) {
            val icon: ImageView = view.findViewById(R.id.appIcon)
            val name: TextView = view.findViewById(R.id.appName)
        }

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): ViewHolder {
            val view = LayoutInflater.from(parent.context).inflate(R.layout.item_app, parent, false)
            return ViewHolder(view)
        }

        override fun onBindViewHolder(holder: ViewHolder, position: Int) {
            val app = apps[position]
            holder.name.text = app.label
            holder.icon.setImageDrawable(app.icon)

            holder.itemView.setOnClickListener {
                try {
                    val launchIntent =
                        context.packageManager.getLaunchIntentForPackage(app.packageName)
                    if (launchIntent != null) {
                        launchIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                        context.startActivity(launchIntent)
                        hide() // Закрываем App Drawer при запуске приложения
                    } else {
                        Toast.makeText(
                            context,
                            "Не удалось запустить ${app.label}",
                            Toast.LENGTH_SHORT
                        ).show()
                    }
                } catch (e: Exception) {
                    Toast.makeText(context, "Ошибка: ${e.message}", Toast.LENGTH_SHORT).show()
                }
            }
            holder.itemView.setOnLongClickListener { v ->
                showAppPopupMenu(v, app)
                true
            }
        }

        override fun getItemCount() = apps.size
    }
}