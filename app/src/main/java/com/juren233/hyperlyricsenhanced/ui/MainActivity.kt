package com.juren233.hyperlyricsenhanced.ui

import android.content.Intent
import android.content.res.Configuration
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.os.Bundle
import android.os.Build
import android.os.PersistableBundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import com.juren233.hyperlyricsenhanced.BuildConfig
import com.juren233.hyperlyricsenhanced.common.SetupFlowVersion
import com.juren233.hyperlyricsenhanced.common.MoreSettingsPreferences
import com.juren233.hyperlyricsenhanced.common.UIConstants
import com.juren233.hyperlyricsenhanced.provider.auto.ProviderAutoUpdateScheduler
import com.juren233.hyperlyricsenhanced.update.ModuleUpdateProgressNotifier
import com.juren233.hyperlyricsenhanced.update.ModuleUpdateScheduler
import com.juren233.hyperlyricsenhanced.update.ModuleUpdateSession
import com.juren233.hyperlyricsenhanced.update.RootPackageInstaller
import com.juren233.hyperlyricsenhanced.ui.page.ModuleUpdateSessionDialog
import com.juren233.hyperlyricsenhanced.ui.navigation.AppNavigation
import com.juren233.hyperlyricsenhanced.ui.navigation.Navigator
import com.juren233.hyperlyricsenhanced.ui.navigation.PersistentRoutes
import com.juren233.hyperlyricsenhanced.ui.navigation.Route
import com.juren233.hyperlyricsenhanced.ui.page.main.OneTapRefreshRequest
import com.juren233.hyperlyricsenhanced.ui.utils.AppUtils
import com.juren233.hyperlyricsenhanced.ui.utils.LocaleUtils
import com.juren233.hyperlyricsenhanced.ui.utils.ThemeUtils
import com.juren233.hyperlyricsenhanced.utils.UpdateData
import com.juren233.hyperlyricsenhanced.update.ModuleUpdatePrefs
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import java.lang.ref.WeakReference

class MainActivity : ComponentActivity() {
    private val updateCheckScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var updateCheckJob: Job? = null

    private var navigator: Navigator? = null
    private var persistedRoutes: String? = null

    override fun onCreate(savedInstanceState: Bundle?, persistentState: PersistableBundle?) {
        // 普通重建优先用 Compose 的 savedInstanceState。
        if (savedInstanceState == null) persistedRoutes = persistentState?.getString("routes")
        super.onCreate(savedInstanceState, persistentState)
    }

    override fun onSaveInstanceState(outState: Bundle, outPersistentState: PersistableBundle) {
        super.onSaveInstanceState(outState, outPersistentState)
        if (Build.VERSION.SDK_INT >= 37) {
            navigator?.backStack?.let(PersistentRoutes::encode)?.let { outPersistentState.putString("routes", it) }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val prefs = getSharedPreferences(UIConstants.PREF_NAME, MODE_PRIVATE)
        val themeMode = prefs.getInt(UIConstants.KEY_THEME_MODE, UIConstants.DEFAULT_THEME_MODE)
        val systemDark = resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK ==
            Configuration.UI_MODE_NIGHT_YES
        val isDark = when (themeMode) {
            1, 4 -> false
            2, 5 -> true
            else -> systemDark
        }
        window.setBackgroundDrawable(ColorDrawable(if (isDark) Color.BLACK else 0xFFF7F7F7.toInt()))

        val setupCompleted = prefs.getBoolean(UIConstants.KEY_SETUP_COMPLETED, UIConstants.DEFAULT_SETUP_COMPLETED) &&
            SetupFlowVersion.isCompleted(prefs)
        
        val excludeFromRecents = MoreSettingsPreferences.excludeFromRecents(prefs)
        if (excludeFromRecents) {
            try {
                val am = getSystemService(ACTIVITY_SERVICE) as android.app.ActivityManager
                am.appTasks?.forEach { it.setExcludeFromRecents(true) }
            } catch (_: Exception) { }
        }

        // 隐藏图标状态持久保存在 PackageManager，这里按偏好收敛一次（如备份恢复后的漂移）
        AppUtils.applyLauncherIconVisibility(this, MoreSettingsPreferences.hideAppIcon(prefs))

        // 后台插件自动更新：注册周期任务，并按节流触发一次打开 App 的检查。
        ProviderAutoUpdateScheduler.onAppOpened(this)
        // 模块自动更新：按用户选的频率注册周期任务，到点时补一次检查。
        ModuleUpdateScheduler.refresh(this)

        // 从插件更新通知进入：首页据此打开一键刷新面板（重建时不重复处理，不被持久化路由跳过）。
        if (savedInstanceState == null) OneTapRefreshRequest.handle(intent)
        // 从模块更新的进度通知进入：重新显示进度弹窗；没有更新在跑就收起上次留下的进度通知。
        if (savedInstanceState == null) ModuleUpdateSession.handleIntent(intent)
        // 前台发起的自更新安装成功后被 root 拉回前台：恢复原导航栈（与 MY_PACKAGE_REPLACED 收尾互不干扰）。
        if (savedInstanceState == null &&
            intent?.getBooleanExtra(RootPackageInstaller.EXTRA_MODULE_UPDATE_RELAUNCH, false) == true
        ) {
            intent.removeExtra(RootPackageInstaller.EXTRA_MODULE_UPDATE_RELAUNCH)
            val savedRelaunchRoutes = ModuleUpdatePrefs(this).consumePendingRelaunchRoutes()
            if (persistedRoutes == null && savedRelaunchRoutes != null) {
                persistedRoutes = savedRelaunchRoutes
            }
        }
        ModuleUpdateProgressNotifier.clearStale(this)

        enableEdgeToEdge()
        window.isNavigationBarContrastEnforced = false

        setContent {
            LocaleUtils.ProvideAppLocale {
                ThemeUtils.MiuixThemeWrapper {
                    AppNavigation(
                        startRoute = if (setupCompleted) Route.Main else Route.Setup,
                        persistedRoutes = persistedRoutes,
                        onNavigatorReady = { navigator = it },
                    )
                    // 模块更新进度弹窗放在最外层：关于页、设置页、定时检查共用，换页也不会丢。
                    ModuleUpdateSessionDialog()
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        OneTapRefreshRequest.handle(intent)
        ModuleUpdateSession.handleIntent(intent)
    }

    override fun onStart() {
        super.onStart()
        updateCheckJob?.cancel()
        updateCheckJob = updateCheckScope.launch {
            val updatePrefs = ModuleUpdatePrefs(this@MainActivity)
            UpdateData.refresh(
                channel = updatePrefs.channel,
                variant = updatePrefs.wantedVariant,
                currentVersionName = BuildConfig.VERSION_NAME,
                currentVersionCode = BuildConfig.VERSION_CODE.toLong(),
            )
        }
    }

    override fun onResume() {
        super.onResume()
        resumedActivityRef = WeakReference(this)
        isForegroundResumed = true
        lastResumedRoutes = navigator?.backStack?.let(PersistentRoutes::encode)
    }

    override fun onPause() {
        lastResumedRoutes = navigator?.backStack?.let(PersistentRoutes::encode)
        if (resumedActivityRef?.get() === this) {
            resumedActivityRef = null
            isForegroundResumed = false
        }
        super.onPause()
    }

    override fun onDestroy() {
        if (resumedActivityRef?.get() === this) {
            resumedActivityRef = null
            isForegroundResumed = false
        }
        updateCheckScope.cancel()
        super.onDestroy()
    }

    companion object {
        @Volatile
        private var isForegroundResumed: Boolean = false

        @Volatile
        private var lastResumedRoutes: String? = null

        @Volatile
        private var resumedActivityRef: WeakReference<MainActivity>? = null

        /** 供自更新安装瞬间查询当前是否处于前台 resumed 状态以及最新编码后的导航栈。 */
        internal fun foregroundInstallState(): Pair<Boolean, String?> {
            val activity = resumedActivityRef?.get()
            val resumed = isForegroundResumed && activity != null && !activity.isFinishing && !activity.isDestroyed
            if (!resumed) return false to null
            val liveRoutes = activity.navigator?.backStack?.let(PersistentRoutes::encode)
            return true to (liveRoutes ?: lastResumedRoutes)
        }
    }
}
