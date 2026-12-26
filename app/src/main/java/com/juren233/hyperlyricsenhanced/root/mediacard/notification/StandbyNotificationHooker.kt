/* Copyright 2026 juren233 */
@file:Suppress("PrivateApi")

package com.juren233.hyperlyricsenhanced.root.mediacard.notification

import android.app.ActivityManager
import android.app.KeyguardManager
import android.app.Notification
import android.app.NotificationManager
import android.content.Context
import android.graphics.Color
import android.graphics.drawable.Drawable
import android.graphics.drawable.Icon
import android.os.Handler
import android.os.Looper
import android.os.Parcelable
import android.provider.Settings
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import com.juren233.hyperlyricsenhanced.BuildConfig
import com.juren233.hyperlyricsenhanced.root.reload.SystemUiHookLifetime
import com.juren233.hyperlyricsenhanced.root.utils.HookLogger
import io.github.libxposed.api.XposedInterface.Chain
import io.github.libxposed.api.XposedInterface.Hooker
import io.github.libxposed.api.XposedModule
import java.lang.ref.WeakReference
import java.lang.reflect.Executable
import java.lang.reflect.Field
import java.lang.reflect.Method
import java.util.Collections
import java.util.WeakHashMap
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CopyOnWriteArraySet

/**
 * SystemUI 通知监听 Hook：仅在全屏 Standby 活跃且通知提醒开启时提取通知并在 Standby 覆盖层展示。
 * 非全屏 Standby 态下入口在纳秒级快路径直接返回，零额外对象分配。
 */
internal object StandbyNotificationHooker {
    private const val TAG = "StandbyNotificationHooker"
    internal const val MIUI_NOTIFICATION_LISTENER_CLASS =
        "com.android.systemui.statusbar.notification.MiuiNotificationListener"
    internal const val NOTIFICATION_LISTENER_CLASS =
        "com.android.systemui.statusbar.NotificationListener"
    internal const val NOTIF_COLLECTION_CLASS =
        "com.android.systemui.statusbar.notification.collection.NotifCollection"
    private const val METHOD_ON_NOTIFICATION_POSTED = "onNotificationPosted"
    private const val METHOD_ON_NOTIFICATION_REMOVED = "onNotificationRemoved"
    private const val METHOD_ON_NOTIFICATION_RANKING_UPDATE = "onNotificationRankingUpdate"
    private const val METHOD_ON_LISTENER_CONNECTED = "onListenerConnected"
    private const val METHOD_POST_NOTIFICATION = "postNotification"
    private const val SETTING_LOCK_SCREEN_SHOW_NOTIFICATIONS = "lock_screen_show_notifications"
    private const val SETTING_LOCK_SCREEN_SHOW_SILENT_NOTIFICATIONS =
        "lock_screen_show_silent_notifications"

    private val mainHandler = Handler(Looper.getMainLooper())
    private val hookedClassLoaders = Collections.synchronizedSet(
        Collections.newSetFromMap(WeakHashMap<ClassLoader, Boolean>()),
    )
    private val activeIconsListeners = CopyOnWriteArraySet<() -> Unit>()
    @Volatile
    private var notificationListenerRef: WeakReference<NotificationListenerService>? = null
    private var notifCollectionField: Field? = null
    private var readOnlyNotifSetField: Field? = null
    private var notifPipelineField: Field? = null
    private var getAllNotifsMethod: Method? = null
    private var entrySbnField: Field? = null
    private var entryRankingField: Field? = null
    private var entryIconsField: Field? = null
    private var iconPackAodIconField: Field? = null
    private var iconPackStatusBarIconField: Field? = null
    private var iconPackSmallIconDescriptorField: Field? = null
    private var iconViewDrawableMethod: Method? = null
    private var expandedNotifCanShowOnKeyguardField: Field? = null
    private var forceShowOnKeyguardMethod: Method? = null
    private var forceHideOnKeyguardMethod: Method? = null
    private var filterControllerLookupAttempted = false
    private const val RENDER_LISTENER =
        "com.android.systemui.statusbar.notification.collection.coordinator.MiuiNotifCoordinator\$attach\$1"
    private var lastIconState = ""
    private var renderListener: WeakReference<Any>? = null
    private val lockSessionTracker = StandbyLockscreenNewNotificationsTracker()
    private val missingFieldSentinel = Any()
    private val cachedFieldsByClass = WeakHashMap<Class<*>, ConcurrentHashMap<String, Any>>()
    @Volatile
    internal var cachedFieldReflectionLookupsForTest: Int = 0
        private set
    private var notifyIconsScheduled = false
    private val notifyIconsRunnable = Runnable {
        notifyIconsScheduled = false
        activeIconsListeners.forEach { listener -> runCatching { listener() } }
    }

    internal data class LiveNotificationIcon(
        val key: String,
        val packageName: String,
        val postTimeMs: Long,
        val icon: Drawable?,
    )

    internal data class LiveNotificationIconsSnapshot(
        val icons: List<LiveNotificationIcon>,
        val overflowCount: Int,
        val sourceAvailable: Boolean,
    ) {
        companion object {
            val UNAVAILABLE = LiveNotificationIconsSnapshot(emptyList(), 0, sourceAvailable = false)
            val EMPTY = LiveNotificationIconsSnapshot(emptyList(), 0, sourceAvailable = true)
        }
    }

    fun registerActiveIconsListener(listener: () -> Unit) {
        activeIconsListeners.add(listener)
    }

    fun unregisterActiveIconsListener(listener: () -> Unit) {
        activeIconsListeners.remove(listener)
    }

    fun hasActiveIconsListener(): Boolean = activeIconsListeners.isNotEmpty()

    private fun scheduleIconsChanged() {
        if (activeIconsListeners.isEmpty()) return
        mainHandler.post {
            if (notifyIconsScheduled || activeIconsListeners.isEmpty()) return@post
            notifyIconsScheduled = true
            mainHandler.postDelayed(notifyIconsRunnable, 80L)
        }
    }

    fun hook(xposedModule: XposedModule, classLoader: ClassLoader) {
        if (!hookedClassLoaders.add(classLoader)) return
        val targetMethods = resolveTargetMethods(classLoader)
        if (targetMethods.isEmpty()) {
            hookedClassLoaders.remove(classLoader)
            val probeSummary = listOf(
                MIUI_NOTIFICATION_LISTENER_CLASS,
                NOTIFICATION_LISTENER_CLASS,
                NOTIF_COLLECTION_CLASS,
            ).joinToString(",") { name ->
                val loaded = runCatching { classLoader.loadClass(name) }.isSuccess
                "${name.substringAfterLast('.')}=$loaded"
            }
            HookLogger.w(TAG, "跳过 Standby 通知提醒 Hook: reason=target_not_found, probe=[$probeSummary]")
            return
        }
        var installedCount = 0
        targetMethods.forEach { targetMethod ->
            runCatching {
                xposedModule.deoptimize(targetMethod)
                val hooker = hookerFor(targetMethod) ?: return@runCatching
                xposedModule.hook(targetMethod).intercept(hooker)
                installedCount++
                val sig = targetMethod.parameterTypes.joinToString(",") { it.simpleName }
                HookLogger.i(
                    TAG,
                    "Standby 通知 Hook 已初始化: target=${targetMethod.declaringClass.name}.${targetMethod.name}($sig)",
                )
            }.onFailure { failure ->
                HookLogger.e(TAG, "安装 Standby 通知 Hook 失败: ${targetMethod.name}", failure)
            }
        }
        if (installedCount == 0) {
            hookedClassLoaders.remove(classLoader)
        }
    }

    fun releaseAll() {
        hookedClassLoaders.clear()
        activeIconsListeners.clear()
        mainHandler.removeCallbacks(notifyIconsRunnable)
        notifyIconsScheduled = false
        renderListener = null
        notificationListenerRef = null
        lockSessionTracker.onLockSessionEnded()
        filterControllerLookupAttempted = false
        forceShowOnKeyguardMethod = null
        forceHideOnKeyguardMethod = null
        expandedNotifCanShowOnKeyguardField = null
    }

    fun isTargetMethod(executable: Executable): Boolean {
        val method = executable as? Method ?: return false
        val owner = method.declaringClass.name
        if (owner == RENDER_LISTENER && method.name == "onAfterRenderList") {
            return method.parameterTypes.contentEquals(arrayOf(List::class.java))
        }
        val params = method.parameterTypes
        if (owner == MIUI_NOTIFICATION_LISTENER_CLASS || owner == NOTIFICATION_LISTENER_CLASS) {
            if (method.name == METHOD_ON_LISTENER_CONNECTED && params.isEmpty()) return true
            if (method.name == METHOD_ON_NOTIFICATION_RANKING_UPDATE &&
                params.size == 1 &&
                params[0] == NotificationListenerService.RankingMap::class.java
            ) return true
            if (method.name == METHOD_ON_NOTIFICATION_REMOVED &&
                params.size == 3 &&
                params[0] == StatusBarNotification::class.java &&
                params[1] == NotificationListenerService.RankingMap::class.java &&
                params[2] == Int::class.javaPrimitiveType
            ) return true
        }
        if (params.size != 2) return false
        if (method.name == METHOD_ON_NOTIFICATION_POSTED &&
            (owner == MIUI_NOTIFICATION_LISTENER_CLASS ||
                owner == NOTIFICATION_LISTENER_CLASS ||
                owner == NOTIF_COLLECTION_CLASS)
        ) {
            return params[0] == StatusBarNotification::class.java &&
                params[1] == NotificationListenerService.RankingMap::class.java
        }
        if (owner == NOTIF_COLLECTION_CLASS && method.name == METHOD_POST_NOTIFICATION) {
            return params[0] == NotificationListenerService.Ranking::class.java &&
                params[1] == StatusBarNotification::class.java
        }
        return false
    }

    fun hookerFor(executable: Executable): Hooker? {
        val method = executable as? Method ?: return null
        if (!isTargetMethod(method)) return null
        return when (method.name) {
            "onAfterRenderList" -> RenderedIconsHook()
            METHOD_ON_NOTIFICATION_POSTED, METHOD_POST_NOTIFICATION -> NotificationPostedHook()
            METHOD_ON_NOTIFICATION_REMOVED,
            METHOD_ON_NOTIFICATION_RANKING_UPDATE,
            METHOD_ON_LISTENER_CONNECTED,
            -> NotificationStateChangedHook()
            else -> null
        }
    }

    internal fun resolveTargetMethods(classLoader: ClassLoader): List<Method> {
        val methods = ArrayList<Method>(4)
        resolveOnNotificationPostedMethod(classLoader)?.let(methods::add)
        val listenerClassName = if (runCatching { classLoader.loadClass(MIUI_NOTIFICATION_LISTENER_CLASS) }.isSuccess) {
            MIUI_NOTIFICATION_LISTENER_CLASS
        } else {
            NOTIFICATION_LISTENER_CLASS
        }
        findMethod(classLoader, listenerClassName, METHOD_ON_LISTENER_CONNECTED)?.let(methods::add)
        findMethod(
            classLoader,
            listenerClassName,
            METHOD_ON_NOTIFICATION_REMOVED,
            StatusBarNotification::class.java,
            NotificationListenerService.RankingMap::class.java,
            Int::class.javaPrimitiveType!!,
        )?.let(methods::add)
        findMethod(
            classLoader,
            listenerClassName,
            METHOD_ON_NOTIFICATION_RANKING_UPDATE,
            NotificationListenerService.RankingMap::class.java,
        )?.let(methods::add)
        findMethod(classLoader, RENDER_LISTENER, "onAfterRenderList", List::class.java)?.let(methods::add)
        return methods
    }

    internal fun captureNotificationListenerForTest(service: NotificationListenerService?) {
        notificationListenerRef = service?.let(::WeakReference)
    }

    internal fun onLockSessionStarted(context: Context? = null) {
        val listener = notificationListenerRef?.get()
        val baselineKeys = listener?.let { readCurrentActiveKeys(it) }.orEmpty()
        val started = lockSessionTracker.onLockSessionStarted(baselineKeys)
        if (started && BuildConfig.DEBUG) {
            HookLogger.i(TAG, "锁屏通知会话开始: baselineCount=${baselineKeys.size}")
        }
        if (started && activeIconsListeners.isNotEmpty()) {
            scheduleIconsChanged()
        }
    }

    internal fun onLockSessionEnded() {
        val hadActive = lockSessionTracker.isSessionActive()
        lockSessionTracker.onLockSessionEnded()
        if (hadActive && BuildConfig.DEBUG) {
            HookLogger.i(TAG, "锁屏通知会话结束: 已清空本轮新通知")
        }
        if (hadActive && activeIconsListeners.isNotEmpty()) {
            scheduleIconsChanged()
        }
    }

    private fun readCurrentActiveKeys(listener: NotificationListenerService): Set<String> {
        val collectionKeys = runCatching {
            val clazz = listener.javaClass
            val collectionField = notifCollectionField ?: findField(clazz, "mNotifCollection").also {
                notifCollectionField = it
            }
            val collection = collectionField?.get(listener)
            val entries = collection?.let { coll ->
                val setField = readOnlyNotifSetField ?: findField(coll.javaClass, "mReadOnlyNotificationSet").also {
                    readOnlyNotifSetField = it
                }
                setField?.get(coll) as? Collection<*>
            } ?: run {
                val pipelineField = notifPipelineField ?: findField(clazz, "mNotifPipeline").also {
                    notifPipelineField = it
                }
                val pipeline = pipelineField?.get(listener) ?: return@runCatching null
                val getter = getAllNotifsMethod ?: pipeline.javaClass.getMethod("getAllNotifs").also {
                    getAllNotifsMethod = it
                }
                getter.invoke(pipeline) as? Collection<*>
            }
            entries?.mapNotNullTo(LinkedHashSet()) { entry ->
                entry ?: return@mapNotNullTo null
                val sbnField = entrySbnField ?: findField(entry.javaClass, "mSbn").also { entrySbnField = it }
                (sbnField?.get(entry) as? StatusBarNotification)?.key?.takeIf { it.isNotBlank() }
            }
        }.getOrNull()
        if (collectionKeys != null) return collectionKeys
        return runCatching {
            listener.activeNotifications?.mapNotNullTo(LinkedHashSet()) { it.key?.takeIf(String::isNotBlank) }.orEmpty()
        }.getOrDefault(emptySet())
    }

    /**
     * 读取「本轮锁屏开始后」新到达且当前系统锁屏可见的活动通知图标快照。
     * 锁屏前存量、已撤销、被系统隐私/勿扰/静音/forceHideOnKeyguard 隐藏的一律排除，
     * 且不读取通知标题/正文/发件人等文本内容。
     */
    internal fun snapshotLockscreenNotificationIcons(
        context: Context,
        maxVisible: Int = StandbyNoLyricPolicy.MAX_VISIBLE_NOTIFICATION_ICONS,
    ): LiveNotificationIconsSnapshot {
        val keyguardLocked = runCatching {
            context.getSystemService(KeyguardManager::class.java)?.isKeyguardLocked
        }.getOrNull()
        if (keyguardLocked == false) {
            onLockSessionEnded()
            return LiveNotificationIconsSnapshot.EMPTY
        }
        if (!lockSessionTracker.isSessionActive()) {
            // 模块在已锁屏态热重载或错过首条 SCREEN_OFF：将当前存量锁为基线，绝不回灌历史通知。
            onLockSessionStarted(context)
        }
        val rendered = renderListener?.get()
        val allowed = if (rendered != null) lockSessionTracker.postedKeysSnapshot() else emptySet()
        val sessionNewKeys = lockSessionTracker.sessionNewKeysSnapshot()
        if (sessionNewKeys.isEmpty() && allowed.isEmpty()) return LiveNotificationIconsSnapshot.EMPTY

        val cr = context.contentResolver
        val showLockscreen = runCatching {
            Settings.Secure.getInt(cr, SETTING_LOCK_SCREEN_SHOW_NOTIFICATIONS, 1) != 0
        }.getOrDefault(true)
        if (!showLockscreen) return LiveNotificationIconsSnapshot.EMPTY
        val showSilent = runCatching {
            Settings.Secure.getInt(cr, SETTING_LOCK_SCREEN_SHOW_SILENT_NOTIFICATIONS, 0) != 0
        }.getOrDefault(false)
        val currentUserId = runCatching {
            ActivityManager::class.java.getMethod("getCurrentUser").invoke(null) as? Int ?: -1
        }.getOrDefault(-1)

        if (rendered != null) {
            if (allowed.isEmpty()) return LiveNotificationIconsSnapshot.EMPTY
            val result = runCatching { readRenderedIcons(context, rendered, allowed, maxVisible) }
                .getOrNull() ?: LiveNotificationIconsSnapshot.UNAVAILABLE
            if (BuildConfig.DEBUG) {
                val state = "${allowed.size}/${result.icons.size}/${result.sourceAvailable}"
                if (state != lastIconState) {
                    lastIconState = state
                    HookLogger.d(TAG, "锁屏图标 候选/显示/可读=$state")
                }
            }
            return result
        }
        val listener = notificationListenerRef?.get() ?: return LiveNotificationIconsSnapshot.UNAVAILABLE
        val rawCandidates = readEntriesFromCollection(context, listener)
            ?: readEntriesFromActiveNotifications(context, listener)
            ?: return LiveNotificationIconsSnapshot.UNAVAILABLE

        val selected = StandbyNoLyricNotificationIconsPolicy.selectVisibleIcons(
            entries = rawCandidates.map { it.first },
            showLockscreenNotifications = showLockscreen,
            showSilentNotifications = showSilent,
            currentUserId = currentUserId,
            maxVisible = maxVisible,
            allowedSessionKeys = sessionNewKeys,
        )
        if (selected.items.isEmpty()) return LiveNotificationIconsSnapshot.EMPTY
        val resolverByKey = HashMap<String, () -> Drawable?>(rawCandidates.size)
        rawCandidates.forEach { (entry, iconResolver) ->
            resolverByKey[entry.key] = iconResolver
        }
        val icons = selected.items.map { entry ->
            LiveNotificationIcon(
                key = entry.key,
                packageName = entry.packageName,
                postTimeMs = entry.postTimeMs,
                icon = resolverByKey[entry.key]?.invoke()
                    ?: resolveAppIcon(context, entry.packageName, null),
            )
        }
        return LiveNotificationIconsSnapshot(
            icons = icons,
            overflowCount = selected.overflowCount,
            sourceAvailable = true,
        )
    }

    private class RenderedIconsHook : Hooker {
        override fun intercept(chain: Chain): Any? {
            val result = chain.proceed()
            if (!SystemUiHookLifetime.retired) {
                chain.thisObject?.let {
                    if (renderListener?.get() !== it) renderListener = WeakReference(it)
                    scheduleIconsChanged()
                }
            }
            return result
        }
    }

    // 只在主线程读取已渲染列表，不持有通知内容或借用系统 View 的 Drawable。
    internal fun readRenderedIcons(
        context: Context, listener: Any, allowed: Set<String>, limit: Int,
    ): LiveNotificationIconsSnapshot? {
        fun Any.field(name: String) = findFieldCached(javaClass, name)?.get(this)
        val coordinator = listener.field("\$tmp0") ?: return null
        val keys = coordinator.field("keyguardNotifController")?.field("mSortedKeys") as? List<*> ?: return null
        val wanted = keys.filterIsInstance<String>().filter { it in allowed }
        if (wanted.isEmpty()) return LiveNotificationIconsSnapshot.EMPTY
        val atomic = coordinator.field("notifLiveData")?.field("activeNotifList")?.field("atomicValue")
            as? java.util.concurrent.atomic.AtomicReference<*> ?: return null
        val entries = atomic.get() as? Collection<*> ?: return null
        val byKey = entries.filterNotNull().associateBy { it.field("key") as? String }
        val apps = LinkedHashMap<String, LiveNotificationIcon>()
        for (key in wanted) {
            val sbn = byKey[key]?.field("mSbn") as? StatusBarNotification ?: return null
            val pkg = sbn.packageName ?: continue
            if (pkg in apps || sbn.notification.visibility == Notification.VISIBILITY_SECRET) continue
            val icon = if (apps.size < limit) {
                (sbn.field("mAppIcon") as? Drawable)?.constantState?.newDrawable()?.mutate()
                    ?: resolveAppIcon(context, pkg, sbn.notification.smallIcon)
            } else null
            apps[pkg] = LiveNotificationIcon(key, pkg, sbn.postTime, icon)
        }
        return LiveNotificationIconsSnapshot(apps.values.take(limit), (apps.size - limit).coerceAtLeast(0), true)
    }

    private fun readEntriesFromCollection(
        context: Context,
        listener: NotificationListenerService,
    ): List<Pair<StandbyNoLyricNotificationEntry, () -> Drawable?>>? {
        val entries: Collection<*> = runCatching {
            val clazz = listener.javaClass
            val collectionField = notifCollectionField ?: findField(clazz, "mNotifCollection").also {
                notifCollectionField = it
            }
            val collection = collectionField?.get(listener)
            val fromCollection = collection?.let { coll ->
                val setField = readOnlyNotifSetField ?: findField(coll.javaClass, "mReadOnlyNotificationSet").also {
                    readOnlyNotifSetField = it
                }
                setField?.get(coll) as? Collection<*>
            }
            if (fromCollection != null) return@runCatching fromCollection

            val pipelineField = notifPipelineField ?: findField(clazz, "mNotifPipeline").also {
                notifPipelineField = it
            }
            val pipeline = pipelineField?.get(listener) ?: return@runCatching null
            val getter = getAllNotifsMethod ?: pipeline.javaClass.getMethod("getAllNotifs").also {
                getAllNotifsMethod = it
            }
            getter.invoke(pipeline) as? Collection<*>
        }.getOrNull() ?: return null

        val result = ArrayList<Pair<StandbyNoLyricNotificationEntry, () -> Drawable?>>(entries.size)
        entries.forEach { entry ->
            entry ?: return@forEach
            val sbnField = entrySbnField ?: findField(entry.javaClass, "mSbn").also { entrySbnField = it }
            val sbn = runCatching { sbnField?.get(entry) as? StatusBarNotification }.getOrNull()
                ?: return@forEach
            val rankingField = entryRankingField ?: findField(entry.javaClass, "mRanking").also {
                entryRankingField = it
            }
            val ranking = runCatching {
                rankingField?.get(entry) as? NotificationListenerService.Ranking
            }.getOrNull()
            val entryModel = toIconEntry(sbn, ranking, entry) ?: return@forEach
            val iconResolver: () -> Drawable? = {
                resolveEntryIconDrawable(context, entry, sbn)
            }
            result += entryModel to iconResolver
        }
        return result
    }

    private fun readEntriesFromActiveNotifications(
        context: Context,
        listener: NotificationListenerService,
    ): List<Pair<StandbyNoLyricNotificationEntry, () -> Drawable?>>? {
        val sbns = runCatching { listener.activeNotifications }.getOrNull() ?: return null
        val rankingMap = runCatching { listener.currentRanking }.getOrNull()
        val tempRanking = NotificationListenerService.Ranking()
        val result = ArrayList<Pair<StandbyNoLyricNotificationEntry, () -> Drawable?>>(sbns.size)
        sbns.forEach { sbn ->
            val key = sbn.key.orEmpty()
            val resolvedRanking = if (rankingMap != null && key.isNotEmpty() && rankingMap.getRanking(key, tempRanking)) {
                tempRanking
            } else {
                null
            }
            val entryModel = toIconEntry(sbn, resolvedRanking) ?: return@forEach
            result += entryModel to {
                runCatching {
                    sbn.notification?.smallIcon?.loadDrawable(context)?.mutate()?.apply {
                        setTint(Color.WHITE)
                    }
                }.getOrNull()
            }
        }
        return result
    }

    private fun toIconEntry(
        sbn: StatusBarNotification,
        ranking: NotificationListenerService.Ranking?,
        notifEntry: Any? = null,
    ): StandbyNoLyricNotificationEntry? {
        val notification = sbn.notification ?: return null
        val packageName = sbn.packageName?.trim().orEmpty()
        if (packageName.isEmpty()) return null
        val flags = notification.flags
        val extras = notification.extras
        val importance = ranking?.importance ?: NotificationManager.IMPORTANCE_DEFAULT
        val channelLockVis = ranking?.channel?.lockscreenVisibility ?: notification.visibility
        val isAmbient = ranking?.isAmbient ?: false
        val suppressed = ranking?.let { !it.matchesInterruptionFilter() } ?: false
        val canShowOnKeyguard = readCanShowOnKeyguard(notification)
        val (forceShow, forceHide) = if (notifEntry != null) {
            readKeyguardFilterFlags(notifEntry)
        } else {
            false to false
        }
        return StandbyNoLyricNotificationEntry(
            key = sbn.key.orEmpty(),
            packageName = packageName,
            postTimeMs = sbn.postTime,
            importance = importance,
            visibility = notification.visibility,
            channelLockscreenVisibility = channelLockVis,
            isAmbient = isAmbient,
            isSuppressedFromStatusBar = suppressed,
            isGroupSummary = (flags and Notification.FLAG_GROUP_SUMMARY) != 0,
            hasMediaSession = extras?.containsKey(Notification.EXTRA_MEDIA_SESSION) == true,
            userId = runCatching {
                sbn.user?.let { userHandle ->
                    userHandle.javaClass.getMethod("getIdentifier").invoke(userHandle) as? Int
                }
            }.getOrNull() ?: -1,
            canShowOnKeyguard = canShowOnKeyguard,
            forceShowOnKeyguard = forceShow,
            forceHideOnKeyguard = forceHide,
        )
    }

    private fun readCanShowOnKeyguard(notification: Notification): Boolean? = runCatching {
        val field = expandedNotifCanShowOnKeyguardField ?: findField(
            notification.javaClass,
            "mCanShowOnKeyguard",
        ).also { expandedNotifCanShowOnKeyguardField = it }
        field?.get(notification) as? Boolean
    }.getOrNull()

    private fun readKeyguardFilterFlags(notifEntry: Any): Pair<Boolean, Boolean> {
        if (!filterControllerLookupAttempted) {
            filterControllerLookupAttempted = true
            runCatching {
                val filterClass = notifEntry.javaClass.classLoader?.loadClass(
                    "com.android.systemui.statusbar.notification.NotificationFilterController",
                )
                if (filterClass != null) {
                    forceShowOnKeyguardMethod = filterClass.methods.firstOrNull {
                        it.name == "forceShowOnKeyguard" && it.parameterCount == 1
                    }
                    forceHideOnKeyguardMethod = filterClass.methods.firstOrNull {
                        it.name == "forceHideOnKeyguard" && it.parameterCount == 1
                    }
                }
            }
        }
        val forceShow = runCatching { forceShowOnKeyguardMethod?.invoke(null, notifEntry) == true }.getOrDefault(false)
        val forceHide = runCatching { forceHideOnKeyguardMethod?.invoke(null, notifEntry) == true }.getOrDefault(false)
        return forceShow to forceHide
    }

    private fun resolveEntryIconDrawable(context: Context, entry: Any, sbn: StatusBarNotification): Drawable? = runCatching {
        val iconsField = entryIconsField ?: findField(entry.javaClass, "mIcons").also { entryIconsField = it }
        val pack = iconsField?.get(entry) ?: return@runCatching null
        val aodField = iconPackAodIconField ?: findField(pack.javaClass, "mAodIcon").also { iconPackAodIconField = it }
        val sbField = iconPackStatusBarIconField ?: findField(pack.javaClass, "mStatusBarIcon").also {
            iconPackStatusBarIconField = it
        }
        val iconView = aodField?.get(pack) ?: sbField?.get(pack)
        if (iconView != null) {
            val getter = iconViewDrawableMethod ?: iconView.javaClass.getMethod("getDrawable").also {
                iconViewDrawableMethod = it
            }
            val drawable = getter.invoke(iconView) as? Drawable
            drawable?.constantState?.newDrawable()?.mutate() ?: drawable
        } else {
            val descField = iconPackSmallIconDescriptorField ?: findField(pack.javaClass, "mSmallIconDescriptor").also {
                iconPackSmallIconDescriptorField = it
            }
            val desc = descField?.get(pack)
            val icon = (desc?.javaClass?.getField("icon")?.get(desc) as? Icon)
                ?: sbn.notification?.smallIcon
            icon?.loadDrawable(context)?.mutate()?.apply {
                setTint(Color.WHITE)
            }
        }
    }.getOrNull()

    internal fun findFieldCached(clazz: Class<*>, name: String): Field? {
        val byName = synchronized(cachedFieldsByClass) {
            cachedFieldsByClass.getOrPut(clazz) { ConcurrentHashMap() }
        }
        val cached = byName[name]
        if (cached != null) {
            return if (cached === missingFieldSentinel) null else cached as Field
        }
        cachedFieldReflectionLookupsForTest++
        val resolved = findField(clazz, name)
        byName[name] = resolved ?: missingFieldSentinel
        return resolved
    }

    internal fun clearFieldCacheForTest() {
        synchronized(cachedFieldsByClass) {
            cachedFieldsByClass.clear()
        }
        cachedFieldReflectionLookupsForTest = 0
    }

    private fun findField(clazz: Class<*>, name: String): Field? {
        var current: Class<*>? = clazz
        while (current != null && current != Any::class.java) {
            val field = runCatching { current.getDeclaredField(name).apply { isAccessible = true } }.getOrNull()
            if (field != null) return field
            current = current.superclass
        }
        return null
    }

    /**
     * HyperOS OS4 上 R8 会将 `NotificationListener` 垂直合并入 `MiuiNotificationListener`，
     * 同时 `NotifCollection` 自身仅声明 `postNotification(Ranking, StatusBarNotification)`（`onNotificationPosted` 在匿名内部类）。
     * 因此优先 Hook 覆盖框架公共 API、永不被 R8 重命名的 `MiuiNotificationListener#onNotificationPosted`，
     * 再依次回退 AOSP `NotificationListener` 与 `NotifCollection`。
     */
    internal fun resolveOnNotificationPostedMethod(classLoader: ClassLoader): Method? {
        return findMethod(
            classLoader,
            MIUI_NOTIFICATION_LISTENER_CLASS,
            METHOD_ON_NOTIFICATION_POSTED,
            StatusBarNotification::class.java,
            NotificationListenerService.RankingMap::class.java,
        ) ?: findMethod(
            classLoader,
            NOTIFICATION_LISTENER_CLASS,
            METHOD_ON_NOTIFICATION_POSTED,
            StatusBarNotification::class.java,
            NotificationListenerService.RankingMap::class.java,
        ) ?: findMethod(
            classLoader,
            NOTIF_COLLECTION_CLASS,
            METHOD_ON_NOTIFICATION_POSTED,
            StatusBarNotification::class.java,
            NotificationListenerService.RankingMap::class.java,
        ) ?: findMethod(
            classLoader,
            NOTIF_COLLECTION_CLASS,
            METHOD_POST_NOTIFICATION,
            NotificationListenerService.Ranking::class.java,
            StatusBarNotification::class.java,
        )
    }

    private fun findMethod(
        classLoader: ClassLoader,
        className: String,
        methodName: String,
        vararg paramTypes: Class<*>,
    ): Method? {
        val clazz = runCatching { classLoader.loadClass(className) }.getOrNull() ?: return null
        return runCatching {
            clazz.getDeclaredMethod(methodName, *paramTypes).apply { isAccessible = true }
        }.getOrNull()
    }

    internal data class ExtractedNotification(
        val candidate: StandbyNotificationCandidate,
        val avatarIcon: Icon?,
        val largeIcon: Icon?,
        val smallIcon: Icon?,
    )

    internal fun extractNotification(
        sbn: StatusBarNotification,
        rankingMap: NotificationListenerService.RankingMap? = null,
        ranking: NotificationListenerService.Ranking? = null,
        appNameResolver: (String) -> String,
    ): ExtractedNotification? {
        val notification = sbn.notification ?: return null
        val packageName = sbn.packageName?.trim().orEmpty()
        if (packageName.isEmpty()) return null
        val extras = notification.extras
        val flags = notification.flags

        var importance = StandbyNotificationPolicy.IMPORTANCE_DEFAULT
        var isAmbient = false
        var matchesInterruptionFilter = true
        val key = sbn.key.orEmpty()
        if (ranking != null) {
            importance = ranking.importance
            isAmbient = ranking.isAmbient
            matchesInterruptionFilter = ranking.matchesInterruptionFilter()
        } else if (rankingMap != null && key.isNotEmpty()) {
            val resolved = NotificationListenerService.Ranking()
            if (rankingMap.getRanking(key, resolved)) {
                importance = resolved.importance
                isAmbient = resolved.isAmbient
                matchesInterruptionFilter = resolved.matchesInterruptionFilter()
            }
        }

        val template = extras?.getString(Notification.EXTRA_TEMPLATE)
        val isMessagingStyle = template == Notification.MessagingStyle::class.java.name
        var messagingSenderName = ""
        var messagingText = ""
        var avatarIcon: Icon? = null
        if (isMessagingStyle) {
            val rawMessages = runCatching {
                extras.getParcelableArray(Notification.EXTRA_MESSAGES, Parcelable::class.java)
            }.getOrNull()
            val lastMessage = rawMessages?.let {
                runCatching { Notification.MessagingStyle.Message.getMessagesFromBundleArray(it) }
                    .getOrNull()
                    ?.lastOrNull()
            }
            val senderPerson = lastMessage?.senderPerson
            avatarIcon = senderPerson?.icon
            messagingSenderName = senderPerson?.name?.toString()?.trim().orEmpty()
            messagingText = lastMessage?.text?.toString()?.trim().orEmpty()
        }

        val largeIcon = notification.getLargeIcon()
        val extraTitle = extras?.getCharSequence(Notification.EXTRA_TITLE)?.toString()?.trim().orEmpty()
        val extraConversationTitle =
            extras?.getCharSequence(Notification.EXTRA_CONVERSATION_TITLE)?.toString()?.trim().orEmpty()
        val title = extraTitle
            .ifEmpty { extraConversationTitle }
            .ifEmpty { messagingSenderName }

        val extraBigText = extras?.getCharSequence(Notification.EXTRA_BIG_TEXT)?.toString()?.trim().orEmpty()
        val extraText = extras?.getCharSequence(Notification.EXTRA_TEXT)?.toString()?.trim().orEmpty()
        val text = extraBigText
            .ifEmpty { extraText }
            .ifEmpty { messagingText }

        val appName = appNameResolver(packageName).trim().ifEmpty { packageName }
        val candidate = StandbyNotificationCandidate(
            key = key,
            packageName = packageName,
            appName = appName,
            title = title,
            text = text,
            isMessagingStyle = isMessagingStyle,
            hasAvatarIcon = avatarIcon != null || largeIcon != null,
            hasMediaSession = extras?.containsKey(Notification.EXTRA_MEDIA_SESSION) == true,
            isOngoing = (flags and Notification.FLAG_ONGOING_EVENT) != 0,
            isForegroundService = (flags and Notification.FLAG_FOREGROUND_SERVICE) != 0,
            isGroupSummary = (flags and Notification.FLAG_GROUP_SUMMARY) != 0,
            isOnlyAlertOnce = (flags and Notification.FLAG_ONLY_ALERT_ONCE) != 0,
            importance = importance,
            isAmbient = isAmbient,
            matchesInterruptionFilter = matchesInterruptionFilter,
            postTimeMs = sbn.postTime,
        )
        return ExtractedNotification(
            candidate = candidate,
            avatarIcon = avatarIcon,
            largeIcon = largeIcon,
            smallIcon = notification.smallIcon,
        )
    }

    internal fun resolveAppName(context: Context, packageName: String): String =
        runCatching {
            val pm = context.packageManager
            val appInfo = pm.getApplicationInfo(packageName, 0)
            pm.getApplicationLabel(appInfo).toString()
        }.getOrDefault(packageName)

    internal fun resolveAppIcon(context: Context, packageName: String, fallbackSmallIcon: Icon?): Drawable? =
        runCatching { context.packageManager.getApplicationIcon(packageName) }.getOrNull()
            ?: runCatching { fallbackSmallIcon?.loadDrawable(context) }.getOrNull()

    internal fun resolveAvatarDrawable(context: Context, extracted: ExtractedNotification): Drawable? =
        runCatching { extracted.avatarIcon?.loadDrawable(context) }.getOrNull()
            ?: runCatching { extracted.largeIcon?.loadDrawable(context) }.getOrNull()

    private class NotificationStateChangedHook : Hooker {
        override fun intercept(chain: Chain): Any? {
            val service = chain.thisObject as? NotificationListenerService
            if (service != null && notificationListenerRef?.get() !== service) {
                notificationListenerRef = WeakReference(service)
            }
            val methodName = chain.executable.name
            val removedKey = if (methodName == METHOD_ON_NOTIFICATION_REMOVED) {
                (chain.args.getOrNull(0) as? StatusBarNotification)?.key
            } else {
                null
            }
            val result = chain.proceed()
            if (removedKey != null) {
                lockSessionTracker.onNotificationRemoved(removedKey)
                if (BuildConfig.DEBUG) {
                    HookLogger.d(TAG, "锁屏通知移除: key=$removedKey")
                }
            }
            if (!SystemUiHookLifetime.retired && activeIconsListeners.isNotEmpty()) {
                scheduleIconsChanged()
            }
            return result
        }
    }

    internal fun resolveIconContext(service: NotificationListenerService?): Context? {
        // SystemUI 直接构造的监听器可能没有 attachBaseContext。
        return service?.baseContext?.applicationContext
            ?: NotificationMediaAodLyricHooker.standbyNotificationContext()
    }

    internal fun observeIconsSafely(observe: () -> Unit) {
        try {
            observe()
        } catch (failure: Exception) {
            if (BuildConfig.DEBUG) HookLogger.w(TAG, "锁屏图标采集失败: ${failure.javaClass.simpleName}")
        }
    }

    private fun observePostedIcons(
        service: NotificationListenerService?,
        sbn: StatusBarNotification,
        rankingMap: NotificationListenerService.RankingMap?,
        ranking: NotificationListenerService.Ranking?,
        sessionActive: Boolean,
        iconsReady: Boolean,
    ) {
        if (sessionActive) {
            val notification = sbn.notification ?: return
            lockSessionTracker.recordArrival(
                sbn.key.orEmpty(), notification.category, notification.flags, notification.`when`,
            )
            val resolvedRanking = ranking ?: rankingMap?.let { map ->
                val temp = NotificationListenerService.Ranking()
                val key = sbn.key.orEmpty()
                if (key.isNotEmpty() && map.getRanking(key, temp)) temp else null
            }
            val entryModel = toIconEntry(sbn, resolvedRanking, notifEntry = null)
            if (entryModel != null) {
                val ctx = resolveIconContext(service) ?: return
                val showLockscreen = ctx.let {
                    runCatching {
                        Settings.Secure.getInt(it.contentResolver, SETTING_LOCK_SCREEN_SHOW_NOTIFICATIONS, 1) != 0
                    }.getOrDefault(true)
                }
                val showSilent = ctx.let {
                    runCatching {
                        Settings.Secure.getInt(it.contentResolver, SETTING_LOCK_SCREEN_SHOW_SILENT_NOTIFICATIONS, 0) != 0
                    }.getOrDefault(false)
                }
                val currentUserId = runCatching {
                    ActivityManager::class.java.getMethod("getCurrentUser").invoke(null) as? Int ?: -1
                }.getOrDefault(-1)
                val visible = StandbyNoLyricNotificationIconsPolicy.isEntryEligibleForLockscreen(
                    entry = entryModel,
                    showLockscreenNotifications = showLockscreen,
                    showSilentNotifications = showSilent,
                    currentUserId = currentUserId,
                )
                val onlyAlertOnce = ((sbn.notification?.flags ?: 0) and Notification.FLAG_ONLY_ALERT_ONCE) != 0
                val accepted = lockSessionTracker.onNotificationPosted(
                    key = entryModel.key,
                    postTimeMs = entryModel.postTimeMs,
                    isOnlyAlertOnce = onlyAlertOnce,
                    isVisibleOnLockscreen = visible,
                )
                if (BuildConfig.DEBUG) {
                    HookLogger.d(
                        TAG,
                        "锁屏通知到达: visible=$visible, onlyAlertOnce=$onlyAlertOnce, accepted=$accepted, rendered=${renderListener?.get() != null}, candidates=${lockSessionTracker.postedKeysSnapshot().size}",
                    )
                }
            }
        }
        if (iconsReady) {
            scheduleIconsChanged()
        }
    }

    private class NotificationPostedHook : Hooker {
        override fun intercept(chain: Chain): Any? {
            val service = chain.thisObject as? NotificationListenerService
            if (service != null && notificationListenerRef?.get() !== service) {
                notificationListenerRef = WeakReference(service)
            }
            if (SystemUiHookLifetime.retired) {
                return chain.proceed()
            }
            val alertReady = NotificationMediaAodLyricHooker.isStandbyNotificationReady()
            val iconsReady = activeIconsListeners.isNotEmpty()
            val sessionActive = lockSessionTracker.isSessionActive()
            if (!alertReady && !iconsReady && !sessionActive) {
                return chain.proceed()
            }
            val result = chain.proceed()
            val arg0 = chain.args.getOrNull(0)
            val arg1 = chain.args.getOrNull(1)
            val sbn: StatusBarNotification
            val rankingMap: NotificationListenerService.RankingMap?
            val ranking: NotificationListenerService.Ranking?
            when {
                arg0 is StatusBarNotification -> {
                    sbn = arg0
                    rankingMap = arg1 as? NotificationListenerService.RankingMap
                    ranking = null
                }
                arg1 is StatusBarNotification -> {
                    sbn = arg1
                    rankingMap = null
                    ranking = arg0 as? NotificationListenerService.Ranking
                }
                else -> return result
            }
            handlePostedNotification(service, sbn, rankingMap, ranking, alertReady, sessionActive, iconsReady)
            return result
        }
    }

    internal fun handlePostedNotification(
        service: NotificationListenerService?,
        sbn: StatusBarNotification,
        rankingMap: NotificationListenerService.RankingMap?,
        ranking: NotificationListenerService.Ranking?,
        alertReady: Boolean,
        sessionActive: Boolean,
        iconsReady: Boolean,
    ) {
        // 图标采集是可选路径，任何异常都不能吞掉白名单提醒。
        observeIconsSafely {
            observePostedIcons(service, sbn, rankingMap, ranking, sessionActive, iconsReady)
        }
        if (!alertReady) {
            return
        }
        val pkg = sbn.packageName?.trim().orEmpty()
        val prefs = NotificationMediaAodLyricHooker.prefs
        val whitelist = prefs.readStandbyNotificationWhitelist()
        if (!StandbyNotificationPolicy.isPackageWhitelisted(pkg, whitelist)) {
            return
        }
        NotificationMediaAodLyricHooker.dispatchStandbyNotification(
            sbn = sbn,
            rankingMap = rankingMap,
            ranking = ranking,
        )
        if (BuildConfig.DEBUG) {
            HookLogger.d(TAG, "捕获 Standby 白名单通知: pkg=$pkg, key=${sbn.key}")
        }
    }
}
