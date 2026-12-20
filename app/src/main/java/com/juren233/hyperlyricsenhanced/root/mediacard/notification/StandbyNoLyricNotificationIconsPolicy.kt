/* Copyright 2026 juren233 */
package com.juren233.hyperlyricsenhanced.root.mediacard.notification

import android.app.Notification
import android.app.NotificationManager

/**
 * 极简 Standby「通知图标」组件的纯数据项。
 * 只保留图标与排序/去重所需的元数据，不携带标题、正文、发件人等任何通知文本内容。
 */
internal data class StandbyNoLyricNotificationEntry(
    val key: String,
    val packageName: String,
    val postTimeMs: Long,
    val importance: Int = NotificationManager.IMPORTANCE_DEFAULT,
    val visibility: Int = Notification.VISIBILITY_PRIVATE,
    val channelLockscreenVisibility: Int = Notification.VISIBILITY_PRIVATE,
    val isAmbient: Boolean = false,
    val isSuppressedFromStatusBar: Boolean = false,
    val isGroupSummary: Boolean = false,
    val hasMediaSession: Boolean = false,
    val userId: Int = 0,
    /** 来自 SystemUI ExpandedNotification.mCanShowOnKeyguard；null 表示未知。 */
    val canShowOnKeyguard: Boolean? = null,
    val forceShowOnKeyguard: Boolean = false,
    val forceHideOnKeyguard: Boolean = false,
)

/**
 * 追踪「本轮锁屏期间」新到达的通知 key，严格以锁屏开始为界：
 * - 锁屏前存量记为基线，仅在收到本轮新消息时允许复用原键；
 * - 锁屏后、进入 Standby 之前新到的可见通知保留；
 * - 移除/被系统隐藏的通知即时剔除；
 * - 解锁即清空，绝不回灌到下一次锁屏。
 */
internal class StandbyLockscreenNewNotificationsTracker {
    @Volatile
    private var sessionActive: Boolean = false
    private var lockedAtMs = 0L
    private val preExistingKeys = LinkedHashSet<String>()
    // 到达时系统尚未完成分组和可见性计算。候选键仅供系统最终锁屏列表取交集。
    private val postedKeys = LinkedHashSet<String>()

    @Synchronized
    fun recordArrival(
        key: String,
        category: String? = null,
        flags: Int = 0,
        messageTimeMs: Long = 0L,
        nowMs: Long = System.currentTimeMillis(),
    ) {
        if (!sessionActive || key.isBlank()) return
        if (key in preExistingKeys) {
            // 微信等会话复用原通知。刷新 postTime 本身不能证明有新消息。
            val excluded = Notification.FLAG_ONLY_ALERT_ONCE or Notification.FLAG_GROUP_SUMMARY or
                Notification.FLAG_ONGOING_EVENT
            if (category != Notification.CATEGORY_MESSAGE || flags and excluded != 0 ||
                messageTimeMs <= lockedAtMs || messageTimeMs > nowMs
            ) return
            preExistingKeys.remove(key)
        }
        postedKeys.add(key)
    }

    @Synchronized
    fun postedKeysSnapshot(): Set<String> = postedKeys.toSet()

    private val sessionNewKeys = LinkedHashSet<String>()
    private val sessionFirstPostTimeMs = HashMap<String, Long>()

    fun isSessionActive(): Boolean = sessionActive

    @Synchronized
    fun onLockSessionStarted(existingActiveKeys: Set<String>, nowMs: Long = System.currentTimeMillis()): Boolean {
        if (sessionActive) return false
        lockedAtMs = nowMs
        sessionActive = true
        preExistingKeys.clear()
        preExistingKeys.addAll(existingActiveKeys)
        postedKeys.clear()
        sessionNewKeys.clear()
        sessionFirstPostTimeMs.clear()
        return true
    }

    /** 若锁屏会话尚未捕获基线（如模块热重载时已处于锁屏），补采当前活跃通知为基线。 */
    @Synchronized
    fun ensureSessionStarted(existingActiveKeys: Set<String>): Boolean =
        onLockSessionStarted(existingActiveKeys)

    @Synchronized
    fun onNotificationPosted(
        key: String,
        postTimeMs: Long,
        isOnlyAlertOnce: Boolean,
        isVisibleOnLockscreen: Boolean,
    ): Boolean {
        if (!sessionActive || key.isBlank()) return false
        if (key in preExistingKeys) return false
        if (!isVisibleOnLockscreen) {
            sessionNewKeys.remove(key)
            sessionFirstPostTimeMs.remove(key)
            return false
        }
        if (key in sessionNewKeys) {
            // 已在本轮锁屏记录过的通知：安静更新不重复触发提醒。
            return !isOnlyAlertOnce
        }
        sessionNewKeys.add(key)
        sessionFirstPostTimeMs[key] = postTimeMs
        return true
    }

    @Synchronized
    fun onNotificationRemoved(key: String) {
        if (key.isBlank()) return
        postedKeys.remove(key)
        preExistingKeys.remove(key)
        sessionNewKeys.remove(key)
        sessionFirstPostTimeMs.remove(key)
    }

    @Synchronized
    fun onLockSessionEnded() {
        sessionActive = false
        preExistingKeys.clear()
        postedKeys.clear()
        sessionNewKeys.clear()
        sessionFirstPostTimeMs.clear()
    }

    @Synchronized
    fun sessionNewKeysSnapshot(): Set<String> =
        if (!sessionActive || sessionNewKeys.isEmpty()) emptySet() else sessionNewKeys.toSet()

    @Synchronized
    fun preExistingCountForTest(): Int = preExistingKeys.size
}

/**
 * 极简 Standby「通知图标」筛选策略：
 * - 遵守系统锁屏通知总开关、静默通知开关与 SECRET 隐私等级；
 * - 过滤群组摘要、状态栏隐藏项与媒体会话控制通知；
 * - 按时间倒序按包名去重，最多保留 [maxVisible] 个图标与溢出数量 [overflowCount]。
 */
internal object StandbyNoLyricNotificationIconsPolicy {
    data class IconListSnapshot(
        val items: List<StandbyNoLyricNotificationEntry>,
        val overflowCount: Int,
        val totalDistinctApps: Int,
    ) {
        companion object {
            val EMPTY = IconListSnapshot(emptyList(), 0, 0)
        }
    }

    fun selectVisibleIcons(
        entries: List<StandbyNoLyricNotificationEntry>,
        showLockscreenNotifications: Boolean,
        showSilentNotifications: Boolean,
        currentUserId: Int = -1,
        maxVisible: Int = StandbyNoLyricPolicy.MAX_VISIBLE_NOTIFICATION_ICONS,
        allowedSessionKeys: Set<String>? = null,
    ): IconListSnapshot {
        if (!showLockscreenNotifications || entries.isEmpty() || maxVisible <= 0) {
            return IconListSnapshot.EMPTY
        }
        if (allowedSessionKeys != null && allowedSessionKeys.isEmpty()) {
            return IconListSnapshot.EMPTY
        }
        val filtered = entries.filter { entry ->
            if (allowedSessionKeys != null && entry.key !in allowedSessionKeys) return@filter false
            isEntryEligibleForLockscreen(entry, showLockscreenNotifications, showSilentNotifications, currentUserId)
        }
        if (filtered.isEmpty()) return IconListSnapshot.EMPTY
        val deduped = LinkedHashMap<String, StandbyNoLyricNotificationEntry>()
        filtered
            .sortedByDescending { it.postTimeMs }
            .forEach { entry ->
                deduped.putIfAbsent(entry.packageName, entry)
            }
        val all = deduped.values.toList()
        val visible = all.take(maxVisible)
        val overflow = (all.size - visible.size).coerceAtLeast(0)
        return IconListSnapshot(
            items = visible,
            overflowCount = overflow,
            totalDistinctApps = all.size,
        )
    }

    fun isEntryEligibleForLockscreen(
        entry: StandbyNoLyricNotificationEntry,
        showLockscreenNotifications: Boolean,
        showSilentNotifications: Boolean,
        currentUserId: Int = -1,
    ): Boolean {
        if (!showLockscreenNotifications) return false
        if (entry.packageName.isBlank()) return false
        if (entry.isGroupSummary) return false
        if (entry.hasMediaSession) return false
        if (entry.isAmbient || entry.isSuppressedFromStatusBar) return false
        if (entry.visibility == Notification.VISIBILITY_SECRET) return false
        if (entry.channelLockscreenVisibility == Notification.VISIBILITY_SECRET) return false
        if (entry.canShowOnKeyguard == false) return false
        if (!entry.forceShowOnKeyguard) {
            if (entry.forceHideOnKeyguard) return false
            if (!showSilentNotifications && entry.importance < NotificationManager.IMPORTANCE_DEFAULT) {
                return false
            }
        }
        if (currentUserId >= 0 && entry.userId >= 0 && entry.userId != currentUserId) {
            return false
        }
        return true
    }
}
