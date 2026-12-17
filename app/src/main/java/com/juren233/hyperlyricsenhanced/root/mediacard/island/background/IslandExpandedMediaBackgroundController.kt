package com.juren233.hyperlyricsenhanced.root.mediacard.island.background

import android.content.Context
import android.content.SharedPreferences
import android.content.res.ColorStateList
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.ColorFilter
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.Rect
import android.graphics.drawable.Drawable
import android.graphics.drawable.TransitionDrawable
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import com.juren233.hyperlyricsenhanced.BuildConfig
import com.juren233.hyperlyricsenhanced.common.RootConstants
import com.juren233.hyperlyricsenhanced.common.coroutines.ModuleThreads
import com.juren233.hyperlyricsenhanced.root.HookEntry
import com.juren233.hyperlyricsenhanced.root.SystemUiEnhancementGate
import com.juren233.hyperlyricsenhanced.root.mediacard.background.MediaBackgroundTransition
import com.juren233.hyperlyricsenhanced.root.mediacard.notification.background.MediaBackgroundRendererPool
import com.juren233.hyperlyricsenhanced.root.mediacard.notification.background.NotificationMediaColorConfig
import com.juren233.hyperlyricsenhanced.root.mediacard.notification.background.RenderedNotificationMediaBackground
import com.juren233.hyperlyricsenhanced.root.utils.HookLogger
import com.juren233.hyperlyricsenhanced.root.utils.shutdownNowAndRelease
import io.github.libxposed.api.XposedModule
import java.util.Collections
import java.util.WeakHashMap
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicInteger

internal data class IslandExpandedBackgroundTarget(
    val player: ViewGroup,
    val anchor: View,
    val customBackground: ImageView,
    val isDummy: Boolean = false,
    val viewportWidth: Int? = null,
    val viewportHeight: Int? = null
)

internal data class IslandExpandedMediaBackgroundHost(
    val target: IslandExpandedBackgroundTarget,
    val holder: Any,
    val miniBar: View?
)

internal interface IslandExpandedMediaBackgroundApi {
    fun getContext(binder: Any): Context
    fun getPackageName(binder: Any): String?
    fun getArtwork(binder: Any): Drawable?
    fun getBackgroundHosts(binder: Any): List<IslandExpandedMediaBackgroundHost>
    fun prepareCustomBackground(target: IslandExpandedBackgroundTarget)
    fun restoreNativeBackground(target: IslandExpandedBackgroundTarget)
    fun applyCustomForeground(holder: Any, colors: NotificationMediaColorConfig)
}

internal object IslandExpandedMediaBackgroundController {
    private const val TAG = "IslandExpandedMediaBackgroundController"
    internal const val PULL_DOWN_TYPE_START = "pull_down_type_start"
    internal const val PULL_DOWN_TYPE_UPDATE = "pull_down_type_update"
    internal const val PULL_DOWN_TYPE_FINISH = "pull_down_type_finish"
    internal const val PULL_DOWN_OFFSET_KEY = "pull_down_action_offset_y"

    private val states = Collections.synchronizedMap(WeakHashMap<Any, BinderState>())
    private val foregroundColors = Collections.synchronizedMap(
        WeakHashMap<Any, NotificationMediaColorConfig>()
    )
    private val mainHandler by lazy { Handler(Looper.getMainLooper()) }

    @Volatile
    private var module: XposedModule? = null

    @Volatile
    private var executor: ExecutorService = newExecutor()

    @Volatile
    internal var testPrefsOverride: SharedPreferences? = null

    @Volatile
    internal var testEnhancementEnabledOverride: Boolean? = null

    @Volatile
    internal var testRenderBackgroundOverride: (
        (
            context: Context,
            artwork: Drawable?,
            packageName: String,
            style: Int,
            blurAmount: Int,
            autoInvert: Boolean,
            softCoverTone: Int,
            width: Int,
            height: Int
        ) -> RenderedNotificationMediaBackground?
    )? = null

    private val prefs: SharedPreferences?
        get() = testPrefsOverride ?: (module as? HookEntry)?.prefs

    internal fun resetTestOverridesForTesting() {
        testPrefsOverride = null
        testEnhancementEnabledOverride = null
        testRenderBackgroundOverride = null
    }

    internal fun ensureExecutorForTesting() {
        if (executor.isShutdown) executor = newExecutor()
    }

    fun initialize(xposedModule: XposedModule) {
        module = xposedModule
        if (executor.isShutdown) executor = newExecutor()
    }

    fun isActive(): Boolean {
        return currentStyle() != RootConstants.ISLAND_EXPANDED_MEDIA_BACKGROUND_STYLE_DEFAULT
    }

    fun apply(binder: Any, api: IslandExpandedMediaBackgroundApi) {
        if (!isActive()) {
            restore(binder)
            return
        }
        val context = api.getContext(binder)
        val packageName = api.getPackageName(binder) ?: return
        val artwork = api.getArtwork(binder)
        val hosts = api.getBackgroundHosts(binder)
        if (hosts.isEmpty()) return

        val binderState = synchronized(states) {
            states.getOrPut(binder) { BinderState(api) }
        }
        binderState.api = api

        val activeViews = hosts.mapTo(HashSet()) { it.target.customBackground }
        val staleTargets = binderState.targets.entries
            .filter { (view, _) -> view !in activeViews }
            .map { it.key to it.value }
        staleTargets.forEach { (view, state) ->
            binderState.targets.remove(view)
            state.request.incrementAndGet()
            restoreTarget(state, api)
        }

        val fallbackSize = hosts.firstNotNullOfOrNull { resolveOwnSize(it.target) }
        val style = currentStyle()
        val blurAmount = currentBlurAmount()
        val autoInvert = currentAutoInvert()
        val softCoverTone = currentSoftCoverTone()
        val colorAnimation = currentColorAnimation()

        val renderGroups = LinkedHashMap<RenderGroupKey, MutableList<PendingTarget>>()

        hosts.forEach { host ->
            val view = host.target.customBackground
            val targetState = binderState.targets.getOrPut(view) {
                TargetState(
                    target = host.target,
                    holder = host.holder,
                    miniBar = host.miniBar,
                    originalMiniBarTint = host.miniBar?.backgroundTintList
                )
            }
            targetState.target = host.target
            if (targetState.holder !== host.holder) {
                foregroundColors.remove(targetState.holder)
                targetState.holder = host.holder
            }
            syncMiniBarBinding(targetState, host.miniBar)
            IslandExpandedMediaBackgroundSlotHost.setOnSizeChanged(view) {
                mainHandler.post {
                    if (states[binder] === binderState && isActive()) {
                        apply(binder, binderState.api)
                    }
                }
            }

            val size = resolveOwnSize(host.target) ?: fallbackSize
            if (size == null) {
                scheduleLayoutRetry(binder, binderState, targetState, api)
                return@forEach
            }
            cancelPendingLayout(targetState)

            val (width, height) = size
            val token = "$style:$blurAmount:$autoInvert:$softCoverTone:$packageName:$width:$height"
            if (
                targetState.renderPending &&
                targetState.token == token &&
                targetState.lastArtwork === artwork
            ) {
                return@forEach
            }
            if (
                targetState.customApplied &&
                targetState.token == token &&
                targetState.lastArtwork === artwork
            ) {
                ensureBackgroundAttached(targetState, api)
                targetState.colors?.let { colors ->
                    applyForeground(host.holder, colors, api)
                    applyMiniBarTint(targetState, colors.textPrimary.withAlpha(0x99))
                }
                return@forEach
            }

            val cached = binderState.cachedRender
            if (
                cached != null &&
                cached.token == token &&
                cached.artwork === artwork &&
                !cached.bitmap.isRecycled
            ) {
                targetState.token = token
                targetState.lastArtwork = artwork
                targetState.request.incrementAndGet()
                targetState.renderPending = false
                api.prepareCustomBackground(targetState.target)
                setBackground(
                    binder = binder,
                    binderState = binderState,
                    state = targetState,
                    bitmap = cached.bitmap,
                    animate = colorAnimation && targetState.appliedStyle == style
                )
                applyForeground(host.holder, cached.colors, api)
                applyMiniBarTint(targetState, cached.colors.textPrimary.withAlpha(0x99))
                targetState.customApplied = true
                targetState.appliedStyle = style
                targetState.appliedToken = token
                targetState.artworkFingerprint = cached.artworkFingerprint
                targetState.colors = cached.colors
                return@forEach
            }

            targetState.token = token
            targetState.lastArtwork = artwork
            targetState.renderPending = true
            val request = targetState.request.incrementAndGet()
            val groupKey = RenderGroupKey(token, width, height)
            renderGroups.getOrPut(groupKey) { mutableListOf() }
                .add(PendingTarget(targetState, request))
        }

        if (renderGroups.isEmpty()) return
        val classLoader = binder.javaClass.classLoader ?: return

        renderGroups.forEach { (groupKey, pendingTargets) ->
            scheduleRenderGroup(
                binder = binder,
                binderState = binderState,
                context = context,
                classLoader = classLoader,
                packageName = packageName,
                artwork = artwork,
                style = style,
                blurAmount = blurAmount,
                autoInvert = autoInvert,
                softCoverTone = softCoverTone,
                colorAnimation = colorAnimation,
                groupKey = groupKey,
                pendingTargets = pendingTargets,
                api = api
            )
        }
    }

    fun restore(binder: Any) {
        val state = synchronized(states) { states.remove(binder) } ?: return
        state.cachedRender = null
        state.targets.values.toList().forEach { target ->
            target.request.incrementAndGet()
            restoreTarget(target, state.api)
        }
        state.targets.clear()
    }

    fun applyForeground(
        binder: Any,
        api: IslandExpandedMediaBackgroundApi,
        force: Boolean = false
    ) {
        val snapshot = synchronized(states) { states[binder]?.targets?.values?.toList() }.orEmpty()
        snapshot.forEach { target ->
            val colors = target.colors ?: return@forEach
            applyForeground(target.holder, colors, api, force)
        }
    }

    fun applyForeground(
        binder: Any,
        holder: Any,
        api: IslandExpandedMediaBackgroundApi,
        force: Boolean = false
    ): Boolean {
        val colors = synchronized(states) {
            val targets = states[binder]?.targets?.values ?: return@synchronized null
            targets.firstOrNull { it.holder === holder }?.colors
                ?: targets.firstNotNullOfOrNull(TargetState::colors)
        } ?: return false
        applyForeground(holder, colors, api, force)
        return true
    }

    fun reapplyMiniBarTint(binder: Any) {
        if (!isActive()) return
        val binderState = synchronized(states) { states[binder] } ?: return
        val api = binderState.api
        val hosts = api.getBackgroundHosts(binder)
        hosts.forEach { host ->
            val targetState = binderState.targets[host.target.customBackground] ?: return@forEach
            syncMiniBarBinding(targetState, host.miniBar)
            val colors = targetState.colors ?: return@forEach
            applyMiniBarTint(targetState, colors.textPrimary.withAlpha(0x99))
        }
    }

    fun findCustomBackgroundViewForHolder(holder: Any): ImageView? {
        return synchronized(states) {
            states.values.firstNotNullOfOrNull { binderState ->
                binderState.targets.values.firstOrNull { it.holder === holder }?.target?.customBackground
            }
        }
    }

    fun syncDummyBackgroundOffset(binder: Any, dummyHolder: Any, offsetY: Float) {
        if (!isActive()) return
        val targetState = synchronized(states) {
            states[binder]?.targets?.values?.firstOrNull { it.holder === dummyHolder }
        } ?: return
        val view = targetState.target.customBackground
        if (offsetY == 0f) {
            view.pivotY = 0f
            view.scaleY = 1f
            return
        }
        val height = view.height.takeIf { it > 0 }
            ?: targetState.target.player.height.takeIf { it > 0 }
            ?: targetState.target.player.measuredHeight
        if (height > 0) {
            view.pivotY = 0f
            view.scaleY = ((height + offsetY) / height).coerceAtLeast(0f)
        }
    }

    fun applyPullDownEvent(view: View, action: String, extras: Bundle?) {
        when (action) {
            PULL_DOWN_TYPE_START -> {
                view.pivotY = 0f
                view.scaleY = 1f
            }

            PULL_DOWN_TYPE_UPDATE -> {
                val offset = readPullDownOffset(extras) ?: return
                val height = view.height.takeIf { it > 0 }
                    ?: (view.parent as? View)?.height?.takeIf { it > 0 }
                    ?: 0
                if (height > 0) {
                    view.pivotY = 0f
                    view.scaleY = ((height + offset) / height).coerceAtLeast(0f)
                }
            }

            PULL_DOWN_TYPE_FINISH -> {
                view.scaleY = 1f
            }
        }
    }

    fun releaseAll() {
        executor.shutdownNowAndRelease()
        val snapshot = synchronized(states) {
            states.values.toList().also { states.clear() }
        }
        foregroundColors.clear()
        val cleanup = Runnable {
            snapshot.forEach { state ->
                state.cachedRender = null
                state.targets.values.toList().forEach { target ->
                    target.request.incrementAndGet()
                    restoreTarget(target, state.api)
                }
                state.targets.clear()
            }
            IslandExpandedMediaBackgroundSlotHost.releaseAll()
        }
        if (Looper.myLooper() == Looper.getMainLooper()) cleanup.run()
        else mainHandler.post(cleanup)
    }

    private fun scheduleRenderGroup(
        binder: Any,
        binderState: BinderState,
        context: Context,
        classLoader: ClassLoader,
        packageName: String,
        artwork: Drawable?,
        style: Int,
        blurAmount: Int,
        autoInvert: Boolean,
        softCoverTone: Int,
        colorAnimation: Boolean,
        groupKey: RenderGroupKey,
        pendingTargets: List<PendingTarget>,
        api: IslandExpandedMediaBackgroundApi
    ) {
        executor.execute {
            val renderHeight = IslandExpandedMediaBackgroundViewport.renderHeight(
                style,
                groupKey.width,
                groupKey.height
            )
            val customRenderer = testRenderBackgroundOverride
            val rendered = if (customRenderer != null) {
                runCatching {
                    customRenderer(
                        context,
                        artwork,
                        packageName,
                        style,
                        blurAmount,
                        autoInvert,
                        softCoverTone,
                        groupKey.width,
                        renderHeight
                    )
                }.onFailure { error ->
                    HookLogger.e(TAG, "渲染展开态媒体背景失败", error)
                }.getOrNull()
            } else {
                val renderer = runCatching { MediaBackgroundRendererPool.get(classLoader) }
                    .onFailure { error ->
                        HookLogger.e(TAG, "初始化展开态媒体背景渲染器失败", error)
                    }
                    .getOrNull()
                if (renderer == null) {
                    mainHandler.post {
                        if (states[binder] !== binderState) return@post
                        pendingTargets.forEach { pending ->
                            if (pending.targetState.request.get() == pending.request) {
                                pending.targetState.renderPending = false
                            }
                        }
                    }
                    return@execute
                }
                runCatching {
                    renderer.renderDrawable(
                        context,
                        artwork,
                        packageName,
                        style,
                        blurAmount,
                        autoInvert,
                        softCoverTone,
                        groupKey.width,
                        renderHeight
                    )
                }.onFailure { error ->
                    HookLogger.e(TAG, "渲染展开态媒体背景失败", error)
                }.getOrNull()
            }

            if (rendered == null) {
                mainHandler.post {
                    if (states[binder] !== binderState) return@post
                    pendingTargets.forEach { pending ->
                        if (pending.targetState.request.get() == pending.request) {
                            pending.targetState.renderPending = false
                        }
                    }
                }
                return@execute
            }

            mainHandler.post {
                val currentState = synchronized(states) { states[binder] }
                if (currentState !== binderState || currentStyle() != style || !isActive()) {
                    if (!rendered.bitmap.isRecycled) rendered.bitmap.recycle()
                    return@post
                }

                var bitmapAdopted = false
                pendingTargets.forEach { pending ->
                    val targetState = pending.targetState
                    if (targetState.request.get() != pending.request) return@forEach
                    if (binderState.targets[targetState.target.customBackground] !== targetState) {
                        targetState.renderPending = false
                        return@forEach
                    }
                    if (
                        targetState.customApplied &&
                        targetState.appliedToken == groupKey.token &&
                        targetState.artworkFingerprint == rendered.artworkFingerprint
                    ) {
                        ensureBackgroundAttached(targetState, api)
                        applyForeground(targetState.holder, rendered.colors, api)
                        applyMiniBarTint(targetState, rendered.colors.textPrimary.withAlpha(0x99))
                        targetState.colors = rendered.colors
                        targetState.renderPending = false
                        return@forEach
                    }

                    api.prepareCustomBackground(targetState.target)
                    setBackground(
                        binder = binder,
                        binderState = binderState,
                        state = targetState,
                        bitmap = rendered.bitmap,
                        animate = colorAnimation && targetState.appliedStyle == style
                    )
                    bitmapAdopted = true
                    applyForeground(targetState.holder, rendered.colors, api)
                    applyMiniBarTint(targetState, rendered.colors.textPrimary.withAlpha(0x99))
                    targetState.customApplied = true
                    targetState.appliedStyle = style
                    targetState.appliedToken = groupKey.token
                    targetState.artworkFingerprint = rendered.artworkFingerprint
                    targetState.colors = rendered.colors
                    targetState.renderPending = false
                }

                if (bitmapAdopted) {
                    binderState.cachedRender = CachedRender(
                        token = groupKey.token,
                        artwork = artwork,
                        bitmap = rendered.bitmap,
                        colors = rendered.colors,
                        artworkFingerprint = rendered.artworkFingerprint
                    )
                } else if (!rendered.bitmap.isRecycled) {
                    rendered.bitmap.recycle()
                }
            }
        }
    }

    private fun resolveOwnSize(target: IslandExpandedBackgroundTarget): Pair<Int, Int>? {
        val player = target.player
        val width = target.viewportWidth?.takeIf { it > 0 }
            ?: player.width.takeIf { it > 0 }
            ?: player.measuredWidth.takeIf { it > 0 }
            ?: return null
        val height = target.viewportHeight?.takeIf { it > 0 }
            ?: player.height.takeIf { it > 0 }
            ?: player.measuredHeight.takeIf { it > 0 }
            ?: return null
        return width to height
    }

    private fun scheduleLayoutRetry(
        binder: Any,
        binderState: BinderState,
        targetState: TargetState,
        api: IslandExpandedMediaBackgroundApi
    ) {
        if (targetState.layoutPending) return
        val postView = targetState.target.player
        lateinit var task: Runnable
        task = Runnable {
            if (targetState.pendingLayoutTask !== task) return@Runnable
            targetState.pendingLayoutTask = null
            targetState.pendingLayoutView = null
            targetState.layoutPending = false
            if (states[binder] === binderState && isActive()) {
                apply(binder, api)
            }
        }
        targetState.layoutPending = true
        targetState.pendingLayoutTask = task
        targetState.pendingLayoutView = postView
        postView.post(task)
    }

    private fun cancelPendingLayout(state: TargetState) {
        state.pendingLayoutTask?.let { task ->
            state.pendingLayoutView?.removeCallbacks(task)
        }
        state.pendingLayoutTask = null
        state.pendingLayoutView = null
        state.layoutPending = false
    }

    private fun cancelPendingTransitionCommit(state: TargetState) {
        state.pendingTransitionCommitTask?.let { task ->
            mainHandler.removeCallbacks(task)
        }
        state.pendingTransitionCommitTask = null
    }

    private fun syncMiniBarBinding(state: TargetState, miniBar: View?) {
        if (state.miniBar !== miniBar) {
            state.miniBar?.backgroundTintList = state.originalMiniBarTint
            state.miniBar = miniBar
            state.originalMiniBarTint = miniBar?.backgroundTintList
            state.appliedMiniBarColor = null
        }
    }

    private fun restoreTarget(
        state: TargetState,
        api: IslandExpandedMediaBackgroundApi
    ) {
        cancelPendingLayout(state)
        cancelPendingTransitionCommit(state)
        IslandExpandedMediaBackgroundSlotHost.setOnSizeChanged(state.target.customBackground, null)
        state.miniBar?.backgroundTintList = state.originalMiniBarTint
        state.appliedMiniBarColor = null
        foregroundColors.remove(state.holder)
        state.customApplied = false
        api.restoreNativeBackground(state.target)
        state.appliedStyle = null
        state.renderPending = false
        state.token = null
        state.appliedToken = null
        state.artworkFingerprint = null
        state.lastArtwork = null
        state.colors = null
        state.background = null
        state.transitionBackground = null
    }

    private fun ensureBackgroundAttached(
        state: TargetState,
        api: IslandExpandedMediaBackgroundApi
    ) {
        val background = state.background ?: return
        val imageView = state.target.customBackground
        val current = imageView.drawable
        val attached = current === background ||
            (current != null && current === state.transitionBackground)
        if (attached && imageView.visibility == View.VISIBLE) return
        api.prepareCustomBackground(state.target)
        if (!attached) {
            imageView.setImageDrawable(background)
            state.transitionBackground = null
        }
        imageView.visibility = View.VISIBLE
    }

    private fun setBackground(
        binder: Any,
        binderState: BinderState,
        state: TargetState,
        bitmap: Bitmap,
        animate: Boolean
    ) {
        val imageView = state.target.customBackground
        val width = imageView.width.takeIf { it > 0 }
            ?: state.target.player.width.takeIf { it > 0 }
            ?: state.target.viewportWidth?.takeIf { it > 0 }
            ?: 1
        val height = imageView.height.takeIf { it > 0 }
            ?: state.target.player.height.takeIf { it > 0 }
            ?: state.target.viewportHeight?.takeIf { it > 0 }
            ?: 1
        val next = FixedViewportBitmapDrawable(bitmap, width, height)
        cancelPendingTransitionCommit(state)
        val previousBackground = state.background
        state.background = next
        if (!animate || !imageView.isShown || !imageView.isAttachedToWindow) {
            state.transitionBackground = null
            imageView.setImageDrawable(next)
            imageView.visibility = View.VISIBLE
            return
        }
        val previous = previousBackground ?: imageView.drawable
        if (previous == null) {
            state.transitionBackground = null
            imageView.setImageDrawable(next)
            imageView.visibility = View.VISIBLE
            return
        }
        val transition = MediaBackgroundTransition.create(previous, next)
        state.transitionBackground = transition
        imageView.setImageDrawable(transition)
        imageView.visibility = View.VISIBLE
        transition.startTransition(MediaBackgroundTransition.DURATION_MS)
        lateinit var commitTask: Runnable
        commitTask = Runnable {
            if (state.pendingTransitionCommitTask !== commitTask) return@Runnable
            state.pendingTransitionCommitTask = null
            if (states[binder] !== binderState) return@Runnable
            if (imageView.drawable === transition && state.transitionBackground === transition) {
                imageView.setImageDrawable(next)
            }
            if (state.transitionBackground === transition) {
                state.transitionBackground = null
            }
        }
        state.pendingTransitionCommitTask = commitTask
        mainHandler.postDelayed(commitTask, MediaBackgroundTransition.COMMIT_DELAY_MS)
    }

    private fun readPullDownOffset(extras: Bundle?): Float? {
        if (extras == null || !extras.containsKey(PULL_DOWN_OFFSET_KEY)) return null
        val asFloat = extras.getFloat(PULL_DOWN_OFFSET_KEY, Float.NaN)
        if (!asFloat.isNaN()) return asFloat
        val asInt = extras.getInt(PULL_DOWN_OFFSET_KEY, Int.MIN_VALUE)
        if (asInt != Int.MIN_VALUE) return asInt.toFloat()
        val asDouble = extras.getDouble(PULL_DOWN_OFFSET_KEY, Double.NaN)
        if (!asDouble.isNaN()) return asDouble.toFloat()
        return null
    }

    private fun applyForeground(
        holder: Any,
        colors: NotificationMediaColorConfig,
        api: IslandExpandedMediaBackgroundApi,
        force: Boolean = false
    ) {
        if (!force && foregroundColors[holder] == colors) return
        api.applyCustomForeground(holder, colors)
        foregroundColors[holder] = colors
    }

    private fun applyMiniBarTint(state: TargetState, color: Int) {
        if (state.appliedMiniBarColor == color) return
        applyMiniBarTint(state.miniBar, color)
        state.appliedMiniBarColor = color
    }

    private fun applyMiniBarTint(view: View?, color: Int) {
        view ?: return
        if (view.backgroundTintList?.defaultColor == color) return
        view.backgroundTintList = ColorStateList.valueOf(color)
    }

    private fun currentStyle(): Int {
        if (!(testEnhancementEnabledOverride ?: SystemUiEnhancementGate.isEnabled())) {
            return RootConstants.ISLAND_EXPANDED_MEDIA_BACKGROUND_STYLE_DEFAULT
        }
        return prefs?.getInt(
            RootConstants.KEY_HOOK_ISLAND_EXPANDED_MEDIA_BACKGROUND_STYLE,
            RootConstants.DEFAULT_HOOK_ISLAND_EXPANDED_MEDIA_BACKGROUND_STYLE
        )?.coerceIn(
            RootConstants.ISLAND_EXPANDED_MEDIA_BACKGROUND_STYLE_DEFAULT,
            RootConstants.ISLAND_EXPANDED_MEDIA_BACKGROUND_STYLE_SOFT_COVER
        ) ?: RootConstants.DEFAULT_HOOK_ISLAND_EXPANDED_MEDIA_BACKGROUND_STYLE
    }

    private fun currentSoftCoverTone(): Int = prefs?.getInt(
        RootConstants.KEY_HOOK_ISLAND_EXPANDED_MEDIA_SOFT_COVER_TONE,
        RootConstants.DEFAULT_HOOK_ISLAND_EXPANDED_MEDIA_SOFT_COVER_TONE
    )?.coerceIn(
        RootConstants.MEDIA_SOFT_COVER_TONE_LIGHT,
        RootConstants.MEDIA_SOFT_COVER_TONE_DARK
    ) ?: RootConstants.DEFAULT_HOOK_ISLAND_EXPANDED_MEDIA_SOFT_COVER_TONE

    private fun currentBlurAmount(): Int = prefs?.getInt(
        RootConstants.KEY_HOOK_ISLAND_EXPANDED_MEDIA_BACKGROUND_BLUR,
        RootConstants.DEFAULT_HOOK_ISLAND_EXPANDED_MEDIA_BACKGROUND_BLUR
    )?.coerceIn(1, 20) ?: RootConstants.DEFAULT_HOOK_ISLAND_EXPANDED_MEDIA_BACKGROUND_BLUR

    private fun currentAutoInvert(): Boolean = prefs?.getBoolean(
        RootConstants.KEY_HOOK_ISLAND_EXPANDED_MEDIA_BACKGROUND_AUTO_INVERT,
        RootConstants.DEFAULT_HOOK_ISLAND_EXPANDED_MEDIA_BACKGROUND_AUTO_INVERT
    ) ?: RootConstants.DEFAULT_HOOK_ISLAND_EXPANDED_MEDIA_BACKGROUND_AUTO_INVERT

    private fun currentColorAnimation(): Boolean = prefs?.getBoolean(
        RootConstants.KEY_HOOK_ISLAND_EXPANDED_MEDIA_BACKGROUND_COLOR_ANIMATION,
        RootConstants.DEFAULT_HOOK_ISLAND_EXPANDED_MEDIA_BACKGROUND_COLOR_ANIMATION
    ) ?: RootConstants.DEFAULT_HOOK_ISLAND_EXPANDED_MEDIA_BACKGROUND_COLOR_ANIMATION

    private fun Int.withAlpha(alpha: Int): Int {
        return this and 0x00ffffff or (alpha.coerceIn(0, 255) shl 24)
    }

    private fun newExecutor(): ExecutorService = Executors.newSingleThreadExecutor { task ->
        ModuleThreads.newThread("HyperLyrics Enhanced-IslandMediaBackground", task = task)
    }

    private data class RenderGroupKey(
        val token: String,
        val width: Int,
        val height: Int
    )

    private data class PendingTarget(
        val targetState: TargetState,
        val request: Int
    )

    private class CachedRender(
        val token: String,
        val artwork: Drawable?,
        val bitmap: Bitmap,
        val colors: NotificationMediaColorConfig,
        val artworkFingerprint: Long
    )

    private data class BinderState(
        var api: IslandExpandedMediaBackgroundApi,
        val targets: MutableMap<View, TargetState> = WeakHashMap(),
        var cachedRender: CachedRender? = null
    )

    private data class TargetState(
        var target: IslandExpandedBackgroundTarget,
        var holder: Any,
        var miniBar: View?,
        var originalMiniBarTint: ColorStateList?,
        var token: String? = null,
        var appliedToken: String? = null,
        var artworkFingerprint: Long? = null,
        var lastArtwork: Drawable? = null,
        var colors: NotificationMediaColorConfig? = null,
        var background: Drawable? = null,
        var transitionBackground: Drawable? = null,
        var customApplied: Boolean = false,
        var appliedStyle: Int? = null,
        var appliedMiniBarColor: Int? = null,
        var renderPending: Boolean = false,
        var layoutPending: Boolean = false,
        val request: AtomicInteger = AtomicInteger(),
        var pendingLayoutTask: Runnable? = null,
        var pendingLayoutView: View? = null,
        var pendingTransitionCommitTask: Runnable? = null
    )

    private class FixedViewportBitmapDrawable(
        private val bitmap: Bitmap,
        viewportWidth: Int,
        viewportHeight: Int
    ) : Drawable() {
        private val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
        private val viewportWidth = viewportWidth.coerceAtLeast(1)
        private val viewportHeight = viewportHeight.coerceAtLeast(1)
        private var lastTargetWidth = -1
        private var lastTargetHeight = -1
        private var source = IslandExpandedMediaBackgroundViewport.centerCropSourceRect(
            bitmap.width,
            bitmap.height,
            this.viewportWidth,
            this.viewportHeight
        )

        override fun draw(canvas: Canvas) {
            if (bitmap.isRecycled || bounds.isEmpty) return
            val targetWidth = bounds.width()
            val targetHeight = bounds.height()
            if (targetWidth <= 0 || targetHeight <= 0) return
            if (targetWidth != lastTargetWidth || targetHeight != lastTargetHeight) {
                source = IslandExpandedMediaBackgroundViewport.centerCropSourceRect(
                    bitmap.width,
                    bitmap.height,
                    targetWidth,
                    targetHeight
                )
                lastTargetWidth = targetWidth
                lastTargetHeight = targetHeight
            }
            canvas.drawBitmap(bitmap, source, bounds, paint)
        }

        override fun setAlpha(alpha: Int) {
            if (paint.alpha == alpha) return
            paint.alpha = alpha
            invalidateSelf()
        }

        override fun setColorFilter(colorFilter: ColorFilter?) {
            paint.colorFilter = colorFilter
            invalidateSelf()
        }

        @Deprecated("Deprecated in Android")
        override fun getOpacity(): Int = PixelFormat.TRANSLUCENT

        override fun getIntrinsicWidth(): Int = viewportWidth

        override fun getIntrinsicHeight(): Int = viewportHeight
    }
}
