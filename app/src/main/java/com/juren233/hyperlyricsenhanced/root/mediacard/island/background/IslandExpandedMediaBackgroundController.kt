package com.juren233.hyperlyricsenhanced.root.mediacard.island.background

import com.juren233.hyperlyricsenhanced.common.coroutines.ModuleThreads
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
import android.os.Handler
import android.os.Looper
import android.view.View
import com.juren233.hyperlyricsenhanced.BuildConfig
import com.juren233.hyperlyricsenhanced.common.RootConstants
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
    val owner: View,
    val expandedView: View,
    val customBackgroundView: View = expandedView,
    val extensionBackgroundView: View? = null,
    val viewportWidth: Int? = null,
    val viewportHeight: Int? = null,
    val transitionContentBounds: Rect? = null,
    val transitionOccludingViews: List<View> = emptyList(),
    val nativeBackgroundViews: List<View> = listOf(expandedView)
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
    private const val SETTLE_RECHECK_DELAY_MS = 120L
    private val states = Collections.synchronizedMap(WeakHashMap<Any, BinderState>())
    private val fakeStates = Collections.synchronizedMap(
        WeakHashMap<View, FakeState>()
    )
    private val foregroundColors = Collections.synchronizedMap(
        WeakHashMap<Any, NotificationMediaColorConfig>()
    )
    private val latestLock = Any()

    @Volatile
    private var module: XposedModule? = null

    @Volatile
    private var executor: ExecutorService = newExecutor()

    private var latestPresentation: LatestPresentation? = null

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

        val binderState = states.getOrPut(binder) { BinderState(api) }
        binderState.api = api
        val activeViews = hosts.mapTo(HashSet()) { it.target.expandedView }
        binderState.targets.entries.removeAll { (view, state) ->
            if (view in activeViews) return@removeAll false
            state.request.incrementAndGet()
            restoreTarget(state, api)
            true
        }

        hosts.groupBy { it.target.expandedView }.values.forEach { groupedHosts ->
            applyTarget(
                binder,
                binderState,
                groupedHosts,
                context,
                packageName,
                artwork,
                api
            )
        }
    }

    fun restore(binder: Any) {
        val state = states.remove(binder) ?: return
        state.targets.values.forEach { target ->
            target.request.incrementAndGet()
            restoreTarget(target, state.api)
        }
    }

    fun applyFakeTransition(
        target: IslandExpandedBackgroundTarget,
        miniBar: View?,
        api: IslandExpandedMediaBackgroundApi
    ): Boolean {
        if (!isActive()) return false
        api.prepareCustomBackground(target)
        val view = target.customBackgroundView
        val transitionRoot = target.extensionBackgroundView ?: return false
        val presentation = acquireLatestPresentation() ?: return false
        var retainedByState = false
        try {
            val state = fakeStates[view]
            if (state?.identity == presentation.identity) {
                cancelPendingReassert(state)
                state.originalOccludingBackgrounds.forEach { (occludingView, _) ->
                    occludingView.background = null
                }
                transitionRoot.background = state.transitionBackground
                view.background = null
            } else {
                val originalTransitionBackground = state?.originalTransitionBackground
                    ?: transitionRoot.background
                val originalOccludingBackgrounds = state?.originalOccludingBackgrounds
                    ?: target.transitionOccludingViews.map { it to it.background }
                originalOccludingBackgrounds.forEach { (occludingView, _) ->
                    occludingView.background = null
                }
                val transitionBackground = FakeTransitionBackgroundDrawable(
                    presentation.bitmap,
                    target.transitionContentBounds
                        ?: descendantBounds(transitionRoot, target.expandedView),
                    presentation.visibleSource,
                    presentation.colors.backgroundEnd
                )
                transitionRoot.background = transitionBackground
                view.background = null
                val previous = fakeStates.put(
                    view,
                    FakeState(
                        presentation.identity,
                        transitionBackground,
                        presentation,
                        target,
                        api,
                        originalTransitionBackground,
                        originalOccludingBackgrounds
                    )
                )
                retainedByState = true
                previous?.let(::releaseFakeState)
            }
            applyMiniBarTint(miniBar, presentation.colors.textPrimary.withAlpha(0x99))
            return true
        } finally {
            if (!retainedByState) releasePresentation(presentation)
        }
    }

    fun applyForeground(
        binder: Any,
        api: IslandExpandedMediaBackgroundApi,
        force: Boolean = false
    ) {
        states[binder]?.targets?.values?.forEach { target ->
            val colors = target.colors ?: return@forEach
            target.holders.forEach { holder -> applyForeground(holder, colors, api, force) }
        }
    }

    fun applyForeground(
        binder: Any,
        holder: Any,
        api: IslandExpandedMediaBackgroundApi,
        force: Boolean = false
    ): Boolean {
        val colors = states[binder]
            ?.targets
            ?.values
            ?.firstNotNullOfOrNull(TargetState::colors)
            ?: return false
        applyForeground(holder, colors, api, force)
        return true
    }

    fun onExpandedViewShown(view: View) {
        if (!isActive()) return
        val matches = synchronized(states) {
            states.entries.mapNotNull { (binder, binderState) ->
                binderState.targets.values.firstOrNull {
                    it.target.expandedView === view
                }?.let { targetState ->
                    ExpandedTargetBinding(binder, binderState, targetState)
                }
            }
        }
        if (matches.isEmpty()) return
        matches.forEach { binding ->
            val targetState = binding.targetState
            val branch = if (isCachedForReassert(binding)) {
                scheduleReassert(
                    binding.binder,
                    binding.binderState,
                    targetState,
                    targetState.target.customBackgroundView,
                    "shown_frame"
                )
                scheduleSettleRecheck(
                    binding.binder,
                    binding.binderState,
                    targetState,
                    view,
                    "shown_settle"
                )
                "cached_reassert"
            } else if (!targetState.renderPending || !matchesCurrentConfigAndArtwork(binding)) {
                scheduleApply(binding.binder, binding.binderState, targetState, view)
                "schedule_apply"
            } else {
                "render_pending_skip"
            }
            if (BuildConfig.DEBUG) {
                HookLogger.d(
                    TAG,
                    "展开态可见回调: view=@${System.identityHashCode(view)} vis=${view.visibility} " +
                        "isShown=${view.isShown} attached=${view.isAttachedToWindow} branch=$branch"
                )
            }
        }
    }

    fun onExpandedViewHidden(view: View) {
        val targetMatches = synchronized(states) {
            states.values.flatMap { binderState ->
                binderState.targets.values.filter { targetState ->
                    targetState.target.expandedView === view ||
                        targetState.target.customBackgroundView === view
                }
            }
        }
        targetMatches.forEach { targetState ->
            val canceled = if (BuildConfig.DEBUG) {
                buildList {
                    if (targetState.pendingReassertTask != null) add("reassert")
                    if (targetState.pendingSettleTask != null) add("settle")
                    if (targetState.pendingApplyTask != null) add("apply")
                }
            } else {
                emptyList()
            }
            cancelAllPending(targetState)
            if (BuildConfig.DEBUG) {
                HookLogger.d(
                    TAG,
                    "展开态隐藏回调: view=@${System.identityHashCode(view)} vis=${view.visibility} " +
                        "isShown=${view.isShown} attached=${view.isAttachedToWindow} " +
                        "canceled=${canceled.joinToString(",").ifEmpty { "none" }}"
                )
            }
        }
        val fakeMatches = synchronized(fakeStates) {
            fakeStates.values.filter { state ->
                state.target.expandedView === view ||
                    state.target.customBackgroundView === view
            }
        }
        fakeMatches.forEach { state ->
            val canceled = BuildConfig.DEBUG && state.pendingReassertTask != null
            cancelPendingReassert(state)
            if (BuildConfig.DEBUG) {
                HookLogger.d(
                    TAG,
                    "展开态隐藏回调: view=@${System.identityHashCode(view)} vis=${view.visibility} " +
                        "isShown=${view.isShown} attached=${view.isAttachedToWindow} " +
                        "canceled=${if (canceled) "fakeReassert" else "none"}"
                )
            }
        }
    }

    fun onNativeBackgroundUpdateSkipped(view: View) {
        if (!isActive()) return
        val targetMatches = synchronized(states) {
            states.entries.flatMap { (binder, binderState) ->
                binderState.targets.values.filter { targetState ->
                    targetState.customApplied &&
                        targetState.background != null &&
                        targetState.target.nativeBackgroundViews.any { it === view }
                }.map { targetState ->
                    ExpandedTargetBinding(binder, binderState, targetState)
                }
            }
        }
        var resetSettle = false
        targetMatches.forEach { binding ->
            if (BuildConfig.DEBUG && binding.targetState.pendingSettleTask != null) resetSettle = true
            scheduleReassert(
                binding.binder,
                binding.binderState,
                binding.targetState,
                binding.targetState.target.customBackgroundView,
                "skip_bg_frame"
            )
            scheduleSettleRecheck(
                binding.binder,
                binding.binderState,
                binding.targetState,
                binding.targetState.target.expandedView,
                "skip_bg_settle"
            )
        }
        val fakeMatches = synchronized(fakeStates) {
            fakeStates.values.filter { state ->
                state.target.nativeBackgroundViews.any { it === view }
            }
        }
        fakeMatches.forEach { fakeState ->
            scheduleFakeReassert(fakeState, fakeState.target.customBackgroundView)
        }
        if (BuildConfig.DEBUG && (targetMatches.isNotEmpty() || fakeMatches.isNotEmpty())) {
            HookLogger.d(
                TAG,
                "跳过原生背景更新: view=@${System.identityHashCode(view)} " +
                    "realMatches=${targetMatches.size} fakeMatches=${fakeMatches.size} " +
                    "resetSettle=$resetSettle settleDelayMs=$SETTLE_RECHECK_DELAY_MS"
            )
        }
    }

    fun shouldSkipNativeBackgroundUpdate(view: View): Boolean {
        if (!isActive()) return false
        val hasRealBackground = synchronized(states) {
            states.values.any { binderState ->
                binderState.targets.values.any { targetState ->
                    targetState.customApplied &&
                        targetState.background != null &&
                        targetState.target.nativeBackgroundViews.any { it === view }
                }
            }
        }
        if (hasRealBackground) return true
        return synchronized(fakeStates) {
            fakeStates.values.any { state ->
                state.target.nativeBackgroundViews.any { it === view }
            }
        }
    }

    fun restoreFakeTransition(
        target: IslandExpandedBackgroundTarget,
        api: IslandExpandedMediaBackgroundApi
    ) {
        val state = fakeStates.remove(target.customBackgroundView) ?: return
        state.target.extensionBackgroundView?.background = state.originalTransitionBackground
        state.originalOccludingBackgrounds.forEach { (view, background) ->
            view.background = background
        }
        api.restoreNativeBackground(target)
        releaseFakeState(state)
    }

    fun releaseAll() {
        executor.shutdownNowAndRelease()
        val snapshot = synchronized(states) { states.values.toList() }
        val fakeSnapshot = synchronized(fakeStates) { fakeStates.values.toList() }
        states.clear()
        fakeStates.clear()
        foregroundColors.clear()
        retireLatestPresentation()
        val cleanup = Runnable {
            snapshot.forEach { state ->
                state.targets.values.forEach { target ->
                    target.request.incrementAndGet()
                    restoreTarget(target, state.api)
                }
            }
            fakeSnapshot.forEach { state ->
                state.target.extensionBackgroundView?.background =
                    state.originalTransitionBackground
                state.originalOccludingBackgrounds.forEach { (view, background) ->
                    view.background = background
                }
                state.api.restoreNativeBackground(state.target)
                releaseFakeState(state)
            }
        }
        if (Looper.myLooper() == Looper.getMainLooper()) cleanup.run()
        else Handler(Looper.getMainLooper()).post(cleanup)
    }

    private fun applyTarget(
        binder: Any,
        binderState: BinderState,
        hosts: List<IslandExpandedMediaBackgroundHost>,
        context: Context,
        packageName: String,
        artwork: Drawable?,
        api: IslandExpandedMediaBackgroundApi
    ) {
        val host = hosts.first()
        val view = host.target.expandedView
        val targetState = binderState.targets.getOrPut(view) {
            TargetState(
                target = host.target,
                miniBar = host.miniBar,
                originalMiniBarTint = host.miniBar?.backgroundTintList,
                holders = hosts.map { it.holder }
            )
        }
        targetState.target = host.target
        if (targetState.miniBar !== host.miniBar) {
            targetState.miniBar?.backgroundTintList = targetState.originalMiniBarTint
            targetState.miniBar = host.miniBar
            targetState.originalMiniBarTint = host.miniBar?.backgroundTintList
            targetState.appliedMiniBarColor = null
        }
        val nextHolders = hosts.map { it.holder }
        targetState.holders
            .filter { previous -> nextHolders.none { current -> current === previous } }
            .forEach(foregroundColors::remove)
        targetState.holders = nextHolders
        val width = host.target.viewportWidth?.takeIf { it > 0 }
            ?: view.width.takeIf { it > 0 }
            ?: view.measuredWidth.takeIf { it > 0 }
        val height = host.target.viewportHeight?.takeIf { it > 0 }
            ?: view.height.takeIf { it > 0 }
            ?: view.measuredHeight.takeIf { it > 0 }
        if (width == null || height == null) {
            if (!targetState.layoutPending) {
                targetState.layoutPending = true
                view.post {
                    targetState.layoutPending = false
                    if (states[binder] === binderState && isActive()) apply(binder, api)
                }
            }
            return
        }

        val style = currentStyle()
        if (
            targetState.customApplied && targetState.appliedStyle != null &&
            targetState.appliedStyle != style && !view.isShown
        ) {
            targetState.request.incrementAndGet()
            targetState.token = null
            targetState.renderPending = false
            return
        }
        val blurAmount = currentBlurAmount()
        val autoInvert = currentAutoInvert()
        val softCoverTone = currentSoftCoverTone()
        val token = "$style:$blurAmount:$autoInvert:$softCoverTone:$packageName:$width:$height"
        if (
            targetState.customApplied && targetState.token == token &&
            targetState.lastArtwork === artwork
        ) {
            ensureBackgroundAttached(targetState, api)
            targetState.colors?.let { colors ->
                hosts.forEach { applyForeground(it.holder, colors, api) }
                applyMiniBarTint(targetState, colors.textPrimary.withAlpha(0x99))
            }
            return
        }

        targetState.token = token
        targetState.lastArtwork = artwork
        targetState.renderPending = true
        val request = targetState.request.incrementAndGet()
        val classLoader = binder.javaClass.classLoader ?: return

        executor.execute {
            val renderHeight = IslandExpandedMediaBackgroundViewport.renderHeight(style, width, height)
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
                        width,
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
                    view.post {
                        if (states[binder] === binderState && targetState.request.get() == request) {
                            targetState.renderPending = false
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
                        width,
                        renderHeight
                    )
                }.onFailure { error ->
                    HookLogger.e(TAG, "渲染展开态媒体背景失败", error)
                }.getOrNull()
            }
            if (rendered == null) {
                view.post {
                    if (states[binder] === binderState && targetState.request.get() == request) {
                        targetState.renderPending = false
                    }
                }
                return@execute
            }
            val presentationBitmap = rendered.bitmap.copy(Bitmap.Config.ARGB_8888, false)

            view.post {
                if (
                    states[binder] !== binderState || targetState.request.get() != request ||
                    currentStyle() != style || !isActive()
                ) {
                    rendered.bitmap.recycle()
                    presentationBitmap.recycle()
                    return@post
                }
                if (
                    targetState.customApplied && targetState.appliedToken == token &&
                    targetState.artworkFingerprint == rendered.artworkFingerprint
                ) {
                    rendered.bitmap.recycle()
                    ensureBackgroundAttached(targetState, api)
                    hosts.forEach { applyForeground(it.holder, rendered.colors, api) }
                    applyMiniBarTint(
                        targetState,
                        rendered.colors.textPrimary.withAlpha(0x99)
                    )
                    targetState.colors = rendered.colors
                    targetState.renderPending = false
                    updateLatest(
                        token,
                        rendered.artworkFingerprint,
                        presentationBitmap,
                        rendered.colors,
                        width,
                        height
                    )
                    return@post
                }

                api.prepareCustomBackground(targetState.target)
                setBackground(
                    targetState,
                    rendered.bitmap,
                    currentColorAnimation() && targetState.appliedStyle == style
                )
                hosts.forEach { applyForeground(it.holder, rendered.colors, api) }
                applyMiniBarTint(targetState, rendered.colors.textPrimary.withAlpha(0x99))
                targetState.customApplied = true
                targetState.appliedStyle = style
                targetState.appliedToken = token
                targetState.artworkFingerprint = rendered.artworkFingerprint
                targetState.colors = rendered.colors
                targetState.renderPending = false
                updateLatest(
                    token,
                    rendered.artworkFingerprint,
                    presentationBitmap,
                    rendered.colors,
                    width,
                    height
                )
            }
        }
    }

    private fun restoreTarget(
        state: TargetState,
        api: IslandExpandedMediaBackgroundApi
    ) {
        cancelAllPending(state)
        state.miniBar?.backgroundTintList = state.originalMiniBarTint
        state.appliedMiniBarColor = null
        state.holders.forEach(foregroundColors::remove)
        val customApplied = state.customApplied
        state.customApplied = false
        if (customApplied) api.restoreNativeBackground(state.target)
        state.appliedStyle = null
        state.renderPending = false
        state.appliedToken = null
        state.artworkFingerprint = null
        state.colors = null
        state.background = null
        state.transitionBackground = null
    }

    private fun ensureBackgroundAttached(
        state: TargetState,
        api: IslandExpandedMediaBackgroundApi,
        reassertMaterial: Boolean = false
    ) {
        val background = state.background ?: return
        val view = state.target.customBackgroundView
        val current = view.background
        val attached = current === background || (current != null && current === state.transitionBackground)
        if (attached && !reassertMaterial) return
        api.prepareCustomBackground(state.target)
        if (!attached) {
            view.background = background
            state.transitionBackground = null
            view.invalidate()
        } else if (current !== state.transitionBackground) {
            view.invalidate()
        }
    }

    private fun isCachedForReassert(binding: ExpandedTargetBinding): Boolean {
        val state = binding.targetState
        if (!state.customApplied || state.background == null || state.renderPending) return false
        return matchesCurrentConfigAndArtwork(binding) && state.appliedToken == state.token
    }

    private fun matchesCurrentConfigAndArtwork(binding: ExpandedTargetBinding): Boolean {
        val state = binding.targetState
        val style = currentStyle()
        if (state.appliedStyle != style) return false
        val token = state.token ?: return false
        val expectedPrefix = "$style:${currentBlurAmount()}:${currentAutoInvert()}:${currentSoftCoverTone()}:"
        if (!token.startsWith(expectedPrefix)) return false
        return state.lastArtwork === binding.binderState.api.getArtwork(binding.binder)
    }

    private fun reassertTarget(
        binder: Any,
        binderState: BinderState,
        targetState: TargetState,
        source: String
    ) {
        if (states[binder] !== binderState || !isActive()) return
        if (!targetState.customApplied || targetState.renderPending) return
        val debugSnapshot = if (BuildConfig.DEBUG) buildReassertDebugSnapshot(targetState) else null
        val api = binderState.api
        ensureBackgroundAttached(targetState, api, reassertMaterial = true)
        targetState.colors?.let { colors ->
            targetState.holders.forEach { holder -> applyForeground(holder, colors, api) }
            applyMiniBarTint(targetState, colors.textPrimary.withAlpha(0x99))
        }
        if (debugSnapshot != null) {
            HookLogger.d(
                TAG,
                "重申展开态自定义背景与材质: source=$source $debugSnapshot"
            )
        }
    }

    private fun buildReassertDebugSnapshot(targetState: TargetState): String {
        val view = targetState.target.customBackgroundView
        val previousBackground = view.background
        val attached = previousBackground === targetState.background ||
            (previousBackground != null && previousBackground === targetState.transitionBackground)
        val prevBg = previousBackground
            ?.let { "${it.javaClass.simpleName}@${System.identityHashCode(it)}" }
            ?: "null"
        val transitionActive = targetState.transitionBackground != null
        return "view=@${System.identityHashCode(view)} attached=$attached prevBg=$prevBg " +
            "transitionActive=$transitionActive vis=${view.visibility} isShown=${view.isShown}"
    }

    private fun scheduleReassert(
        binder: Any,
        binderState: BinderState,
        targetState: TargetState,
        postView: View,
        source: String
    ) {
        if (targetState.pendingReassertTask != null) return
        lateinit var task: Runnable
        task = Runnable {
            if (targetState.pendingReassertTask !== task) return@Runnable
            targetState.pendingReassertTask = null
            targetState.pendingReassertView = null
            reassertTarget(binder, binderState, targetState, source)
        }
        targetState.pendingReassertTask = task
        targetState.pendingReassertView = postView
        postView.postOnAnimation(task)
    }

    private fun scheduleSettleRecheck(
        binder: Any,
        binderState: BinderState,
        targetState: TargetState,
        view: View,
        source: String
    ) {
        cancelPendingSettle(targetState)
        lateinit var task: Runnable
        task = Runnable {
            if (targetState.pendingSettleTask !== task) return@Runnable
            targetState.pendingSettleTask = null
            targetState.pendingSettleView = null
            val skipReason = when {
                states[binder] !== binderState -> "statesMismatch"
                !isActive() -> "inactive"
                !targetState.customApplied -> "notCustomApplied"
                targetState.renderPending -> "renderPending"
                !view.isShown -> "notShown"
                !view.isAttachedToWindow -> "notAttached"
                else -> null
            }
            if (skipReason != null) {
                if (BuildConfig.DEBUG) {
                    HookLogger.d(
                        TAG,
                        "收尾复检跳过: reason=$skipReason source=$source " +
                            "view=@${System.identityHashCode(view)} vis=${view.visibility} " +
                            "isShown=${view.isShown} attached=${view.isAttachedToWindow}"
                    )
                }
                return@Runnable
            }
            reassertTarget(binder, binderState, targetState, source)
        }
        targetState.pendingSettleTask = task
        targetState.pendingSettleView = view
        view.postDelayed(task, SETTLE_RECHECK_DELAY_MS)
    }

    private fun scheduleApply(
        binder: Any,
        binderState: BinderState,
        targetState: TargetState,
        view: View
    ) {
        if (targetState.pendingApplyTask != null) return
        lateinit var task: Runnable
        task = Runnable {
            if (targetState.pendingApplyTask !== task) return@Runnable
            targetState.pendingApplyTask = null
            targetState.pendingApplyView = null
            if (states[binder] !== binderState || !isActive()) return@Runnable
            apply(binder, binderState.api)
        }
        targetState.pendingApplyTask = task
        targetState.pendingApplyView = view
        view.postOnAnimation(task)
    }

    private fun scheduleFakeReassert(state: FakeState, postView: View) {
        if (state.pendingReassertTask != null) return
        lateinit var task: Runnable
        task = Runnable {
            if (state.pendingReassertTask !== task) return@Runnable
            state.pendingReassertTask = null
            state.pendingReassertView = null
            if (fakeStates[state.target.customBackgroundView] !== state || !isActive()) {
                return@Runnable
            }
            state.api.prepareCustomBackground(state.target)
            state.originalOccludingBackgrounds.forEach { (occludingView, _) ->
                occludingView.background = null
            }
            state.target.extensionBackgroundView?.background = state.transitionBackground
            state.target.customBackgroundView.background = null
            state.target.customBackgroundView.invalidate()
            state.target.extensionBackgroundView?.invalidate()
        }
        state.pendingReassertTask = task
        state.pendingReassertView = postView
        postView.postOnAnimation(task)
    }

    private fun cancelPendingReassert(state: TargetState) {
        state.pendingReassertTask?.let { task ->
            state.pendingReassertView?.removeCallbacks(task)
        }
        state.pendingReassertTask = null
        state.pendingReassertView = null
    }

    private fun cancelPendingSettle(state: TargetState) {
        state.pendingSettleTask?.let { task ->
            state.pendingSettleView?.removeCallbacks(task)
        }
        state.pendingSettleTask = null
        state.pendingSettleView = null
    }

    private fun cancelPendingApply(state: TargetState) {
        state.pendingApplyTask?.let { task ->
            state.pendingApplyView?.removeCallbacks(task)
        }
        state.pendingApplyTask = null
        state.pendingApplyView = null
    }

    private fun cancelAllPending(state: TargetState) {
        cancelPendingReassert(state)
        cancelPendingSettle(state)
        cancelPendingApply(state)
    }

    private fun cancelPendingReassert(state: FakeState) {
        state.pendingReassertTask?.let { task ->
            state.pendingReassertView?.removeCallbacks(task)
        }
        state.pendingReassertTask = null
        state.pendingReassertView = null
    }

    private fun setBackground(state: TargetState, bitmap: Bitmap, animate: Boolean) {
        val view = state.target.customBackgroundView
        val width = view.width.coerceAtLeast(1)
        val height = view.height.coerceAtLeast(1)
        val next = FixedViewportBitmapDrawable(
            bitmap,
            state.target.viewportWidth?.takeIf { it > 0 } ?: width,
            state.target.viewportHeight?.takeIf { it > 0 } ?: height
        ).apply {
            setBounds(0, 0, width, height)
        }
        val previousBackground = state.background
        state.background = next
        if (!animate || !view.isShown || !view.isAttachedToWindow) {
            view.background = next
            state.transitionBackground = null
            view.invalidate()
            return
        }
        val previous = previousBackground ?: view.background
        if (previous == null) {
            view.background = next
            state.transitionBackground = null
            return
        }
        val transition = MediaBackgroundTransition.create(previous, next).apply {
            setBounds(0, 0, width, height)
        }
        state.transitionBackground = transition
        view.background = transition
        transition.startTransition(MediaBackgroundTransition.DURATION_MS)
        view.postDelayed({
            if (view.background === transition) {
                next.setBounds(0, 0, view.width.coerceAtLeast(1), view.height.coerceAtLeast(1))
                view.background = next
                view.invalidate()
            }
            if (state.transitionBackground === transition) state.transitionBackground = null
        }, MediaBackgroundTransition.COMMIT_DELAY_MS)
        view.postOnAnimation {
            view.background?.setBounds(
                0,
                0,
                view.width.coerceAtLeast(1),
                view.height.coerceAtLeast(1)
            )
            view.invalidate()
        }
    }

    private fun updateLatest(
        token: String,
        fingerprint: Long,
        presentationBitmap: Bitmap,
        colors: NotificationMediaColorConfig,
        viewportWidth: Int,
        viewportHeight: Int
    ) {
        val identity = "$token:$fingerprint"
        val visibleSource = IslandExpandedMediaBackgroundViewport.centerCropSourceRect(
            presentationBitmap.width,
            presentationBitmap.height,
            viewportWidth,
            viewportHeight
        )
        var recycleNew = false
        var retiredBitmap: Bitmap? = null
        synchronized(latestLock) {
            if (latestPresentation?.identity == identity) {
                recycleNew = true
            } else {
                latestPresentation?.let { previous ->
                    previous.retired = true
                    if (previous.referenceCount == 0) retiredBitmap = previous.bitmap
                }
                latestPresentation = LatestPresentation(
                    identity,
                    presentationBitmap,
                    colors,
                    visibleSource
                )
            }
        }
        if (recycleNew && !presentationBitmap.isRecycled) presentationBitmap.recycle()
        retiredBitmap?.takeUnless(Bitmap::isRecycled)?.recycle()
    }

    private fun acquireLatestPresentation(): LatestPresentation? {
        return synchronized(latestLock) {
            latestPresentation?.also { it.referenceCount++ }
        }
    }

    private fun releasePresentation(presentation: LatestPresentation) {
        val bitmap = synchronized(latestLock) {
            if (presentation.referenceCount > 0) presentation.referenceCount--
            if (presentation.retired && presentation.referenceCount == 0) {
                presentation.bitmap
            } else {
                null
            }
        }
        bitmap?.takeUnless(Bitmap::isRecycled)?.recycle()
    }

    private fun retireLatestPresentation() {
        val bitmap = synchronized(latestLock) {
            val latest = latestPresentation ?: return@synchronized null
            latestPresentation = null
            latest.retired = true
            latest.bitmap.takeIf { latest.referenceCount == 0 }
        }
        bitmap?.takeUnless(Bitmap::isRecycled)?.recycle()
    }

    private fun releaseFakeState(state: FakeState) {
        cancelPendingReassert(state)
        releasePresentation(state.presentation)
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

    private fun descendantBounds(root: View, descendant: View): Rect {
        val rootLocation = IntArray(2)
        val descendantLocation = IntArray(2)
        root.getLocationInWindow(rootLocation)
        descendant.getLocationInWindow(descendantLocation)
        val left = descendantLocation[0] - rootLocation[0]
        val top = descendantLocation[1] - rootLocation[1]
        return Rect(left, top, left + descendant.width, top + descendant.height)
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

    private data class BinderState(
        var api: IslandExpandedMediaBackgroundApi,
        val targets: MutableMap<View, TargetState> = WeakHashMap()
    )

    private data class ExpandedTargetBinding(
        val binder: Any,
        val binderState: BinderState,
        val targetState: TargetState
    )

    private data class TargetState(
        var target: IslandExpandedBackgroundTarget,
        var miniBar: View?,
        var originalMiniBarTint: ColorStateList?,
        var holders: List<Any>,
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
        var pendingReassertTask: Runnable? = null,
        var pendingReassertView: View? = null,
        var pendingSettleTask: Runnable? = null,
        var pendingSettleView: View? = null,
        var pendingApplyTask: Runnable? = null,
        var pendingApplyView: View? = null
    )

    private class LatestPresentation(
        val identity: String,
        val bitmap: Bitmap,
        val colors: NotificationMediaColorConfig,
        val visibleSource: Rect,
        var referenceCount: Int = 0,
        var retired: Boolean = false
    )

    private data class FakeState(
        val identity: String,
        val transitionBackground: Drawable,
        val presentation: LatestPresentation,
        val target: IslandExpandedBackgroundTarget,
        val api: IslandExpandedMediaBackgroundApi,
        val originalTransitionBackground: Drawable?,
        val originalOccludingBackgrounds: List<Pair<View, Drawable?>>,
        var pendingReassertTask: Runnable? = null,
        var pendingReassertView: View? = null
    )

    private class FixedViewportBitmapDrawable(
        private val bitmap: Bitmap,
        viewportWidth: Int,
        viewportHeight: Int
    ) : Drawable() {
        private val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
        private val viewportWidth = viewportWidth.coerceAtLeast(1)
        private val viewportHeight = viewportHeight.coerceAtLeast(1)
        private val source = IslandExpandedMediaBackgroundViewport.centerCropSourceRect(
            bitmap.width,
            bitmap.height,
            this.viewportWidth,
            this.viewportHeight
        )
        private val destination = Rect()

        override fun draw(canvas: Canvas) {
            if (bitmap.isRecycled || bounds.isEmpty) return
            val destinationHeight = (
                bounds.width().toLong() * viewportHeight / viewportWidth
                ).toInt().coerceIn(1, bounds.height())
            destination.set(
                bounds.left,
                bounds.top,
                bounds.right,
                bounds.top + destinationHeight
            )
            canvas.drawBitmap(bitmap, source, destination, paint)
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

        override fun getIntrinsicWidth(): Int = bitmap.width

        override fun getIntrinsicHeight(): Int = bitmap.height
    }

    private class FakeTransitionBackgroundDrawable(
        private val bitmap: Bitmap,
        private val contentBounds: Rect,
        initialSource: Rect,
        private val fallbackColor: Int
    ) : Drawable() {
        private val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
        private val fillPaint = Paint().apply { color = fallbackColor }
        private val visibleSource = Rect(initialSource)
        private val source = Rect()
        private val destination = Rect()
        private val bitmapDestination = Rect()

        override fun draw(canvas: Canvas) {
            if (bounds.isEmpty) return
            val left = contentBounds.left.coerceIn(bounds.left, bounds.right)
            val right = contentBounds.right.coerceIn(bounds.left, bounds.right)
            val top = contentBounds.top.coerceIn(bounds.top, bounds.bottom)
            if (left >= right || top >= bounds.bottom) return
            destination.set(left, top, right, bounds.bottom)
            canvas.drawRect(destination, fillPaint)
            if (bitmap.isRecycled || destination.width() <= 0 || destination.height() <= 0) return

            val availableSourceHeight = bitmap.height - visibleSource.top
            if (availableSourceHeight <= 0) return
            val sourceHeight = (
                destination.height().toLong() * visibleSource.width() / destination.width()
                ).toInt().coerceIn(1, availableSourceHeight)
            val destinationHeight = (
                sourceHeight.toLong() * destination.width() / visibleSource.width()
                ).toInt().coerceIn(1, destination.height())
            source.set(
                visibleSource.left,
                visibleSource.top,
                visibleSource.right,
                visibleSource.top + sourceHeight
            )
            bitmapDestination.set(
                destination.left,
                destination.top,
                destination.right,
                destination.top + destinationHeight
            )
            canvas.drawBitmap(bitmap, source, bitmapDestination, paint)
        }

        override fun setAlpha(alpha: Int) {
            paint.alpha = alpha
            fillPaint.alpha = alpha
            invalidateSelf()
        }

        override fun setColorFilter(colorFilter: ColorFilter?) {
            paint.colorFilter = colorFilter
            invalidateSelf()
        }

        @Deprecated("Deprecated in Android")
        override fun getOpacity(): Int = PixelFormat.TRANSLUCENT

    }
}
