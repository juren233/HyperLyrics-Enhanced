/* Copyright 2026 juren233 */
@file:Suppress("PrivateApi")

package com.juren233.hyperlyricsenhanced.root.mediacard.notification

import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.animation.ValueAnimator
import android.annotation.SuppressLint
import android.content.Context
import android.content.SharedPreferences
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Outline
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.Rect
import android.graphics.RenderEffect
import android.graphics.Shader
import android.graphics.Typeface
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable
import android.graphics.drawable.Icon
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.ViewOutlineProvider
import android.view.WindowInsets
import android.view.animation.PathInterpolator
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import com.juren233.hyperlyricsenhanced.common.RootConstants
import com.juren233.hyperlyricsenhanced.common.coroutines.ModuleThreads
import com.juren233.hyperlyricsenhanced.common.lyric.AppleLyricsBlurPolicy
import com.juren233.hyperlyricsenhanced.common.lyric.LyricDisplayTextPolicy
import com.juren233.hyperlyricsenhanced.common.lyric.LyricMetadataKeys
import com.juren233.hyperlyricsenhanced.common.media.MediaMetadataHelper
import com.juren233.hyperlyricsenhanced.lyric.model.interfaces.IRichLyricLine
import com.juren233.hyperlyricsenhanced.lyric.view.SongPreprocessor
import com.juren233.hyperlyricsenhanced.online.utils.ChineseUtils
import com.juren233.hyperlyricsenhanced.root.LyriconDataBridge
import com.juren233.hyperlyricsenhanced.root.island.IslandRuntimePreferenceReader
import com.juren233.hyperlyricsenhanced.root.mediacard.background.MediaFlowArtwork
import com.juren233.hyperlyricsenhanced.root.mediacard.background.MediaFlowBackgroundView
import com.juren233.hyperlyricsenhanced.root.mediacard.background.MediaFlowTone
import com.juren233.hyperlyricsenhanced.root.utils.HookLogger
import java.lang.ref.WeakReference
import java.lang.reflect.Method
import java.util.IdentityHashMap
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import kotlin.math.abs
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sqrt

internal data class StandbyPreparedLine(
    val sourceLine: IRichLyricLine?,
    val content: AodLyricContent,
    val isInterlude: Boolean,
    val isNextSongPreview: Boolean,
)

internal class StandbyOverlay(
    val root: StandbyRootView,
    val hostContainer: ViewGroup,
    val flowBackground: MediaFlowBackgroundView,
    val coverImageView: ImageView,
    val titleView: TextView,
    val artistView: TextView,
    val lyricsViewport: StandbyLyricsViewport,
    val lyricsColumn: StandbyLyricsColumn,
    val drawWakeLock: PowerManager.WakeLock,
    val lifetime: AodOverlayLifetime = AodOverlayLifetime(),
    private val mainHandler: Handler = Handler(Looper.getMainLooper()),
) {
    private val density = root.resources.displayMetrics.density
    private val blurController = StandbyBlurController()
    private val itemViews = ArrayList<StandbyLyricItemView>()

    private var appliedLinesSignature: List<StandbyLineIdentity> = emptyList()
    private var appliedStyle: AodTextStyleConfig? = null
    private var appliedSimplify: Boolean = false
    private var appliedRemoveSpaces: Boolean = false
    private var appliedTimelineVersion: Int = -1
    private var appliedCurrentIndex: Int = -1
    private var appliedPlaying: Boolean = false
    private var hasInitializedFocus: Boolean = false
    private var scrollAnimator: ValueAnimator? = null
    private var pendingScrollIndex: Int? = null
    private var lastArtworkToken: String? = null
    private var artworkRequestSeq: Int = 0
    private var ownedCoverBitmap: Bitmap? = null
    private var released: Boolean = false

    private val keepAliveRunnable = object : Runnable {
        override fun run() {
            if (released || !lifetime.allowsUpdates || !appliedPlaying || !root.isShown) {
                releaseWakeLockIfHeld()
                return
            }
            drawWakeLock.acquire(NotificationMediaAodLyricHooker.DRAW_WAKE_LOCK_TIMEOUT_MS)
            mainHandler.postDelayed(this, KEEP_ALIVE_INTERVAL_MS)
        }
    }

    init {
        lyricsViewport.addOnLayoutChangeListener { _, _, top, _, bottom, _, oldTop, _, oldBottom ->
            val height = bottom - top
            val oldHeight = oldBottom - oldTop
            if (height <= 0 || released || !lifetime.allowsUpdates) return@addOnLayoutChangeListener
            val pending = pendingScrollIndex
            if (pending != null) {
                consumePendingScroll(pending)
            } else if (height != oldHeight && scrollAnimator == null && hasInitializedFocus) {
                scrollToActiveLine(appliedCurrentIndex, animate = false)
            }
        }
        lyricsColumn.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ ->
            if (released || !lifetime.allowsUpdates) return@addOnLayoutChangeListener
            val pending = pendingScrollIndex ?: return@addOnLayoutChangeListener
            consumePendingScroll(pending)
        }
    }

    private fun consumePendingScroll(pending: Int) {
        if (lyricsViewport.height <= 0) return
        val targetItem = if (pending >= 0) {
            itemViews.getOrNull(pending)
        } else {
            itemViews.firstOrNull()
        }
        if (targetItem != null && targetItem.height <= 0) return
        pendingScrollIndex = null
        scrollToActiveLine(pending, animate = false)
    }

    fun bind(
        title: String,
        artist: String,
        packageName: String?,
        artworkIcon: Icon?,
        fallbackAlbumDrawable: Drawable?,
        timeline: LyriconDataBridge.LyricTimelineSnapshot,
        preparedLines: List<StandbyPreparedLine>,
        activeIndex: Int,
        style: AodTextStyleConfig,
        simplifyTraditional: Boolean,
        removeCjkSpaces: Boolean,
        playing: Boolean,
        aodActive: Boolean,
        mainTypeface: Typeface?,
        secondaryTypeface: Typeface?,
    ) {
        if (released || !lifetime.allowsUpdates) return
        val activePlayback = playing && aodActive
        appliedPlaying = activePlayback

        updateHeader(title, artist, mainTypeface, secondaryTypeface)
        val artworkChanged = updateArtwork(
            title = title,
            artist = artist,
            packageName = packageName,
            artworkIcon = artworkIcon,
            fallbackAlbumDrawable = fallbackAlbumDrawable,
            playing = activePlayback,
        )

        val newSignature = preparedLines.map(::identityOf)
        val styleChanged = appliedStyle != style ||
            appliedSimplify != simplifyTraditional ||
            appliedRemoveSpaces != removeCjkSpaces
        val songChanged = appliedTimelineVersion != timeline.version
        val structureChanged = newSignature != appliedLinesSignature || styleChanged || songChanged

        if (structureChanged) {
            scrollAnimator?.cancel()
            scrollAnimator = null
            if (songChanged) {
                pendingScrollIndex = null
                setLyricsTranslationY(0f)
                hasInitializedFocus = false
            }
            rebuildLyricItems(
                preparedLines = preparedLines,
                style = style,
                mainTypeface = mainTypeface,
                secondaryTypeface = secondaryTypeface,
            )
            appliedLinesSignature = newSignature
            appliedStyle = style
            appliedSimplify = simplifyTraditional
            appliedRemoveSpaces = removeCjkSpaces
            appliedTimelineVersion = timeline.version
        }

        val indexChanged = structureChanged || appliedCurrentIndex != activeIndex
        appliedCurrentIndex = activeIndex

        bindWordSyncForActiveLine(
            preparedLines = preparedLines,
            activeIndex = activeIndex,
            style = style,
            simplifyTraditional = simplifyTraditional,
            playing = activePlayback,
        )

        if (indexChanged) {
            val animate = hasInitializedFocus && !structureChanged
            updateItemVisuals(activeIndex = activeIndex, style = style, animate = animate)
            scrollToActiveLine(activeIndex = activeIndex, animate = animate)
            hasInitializedFocus = true
        }

        syncKeepAlive(
            playing = activePlayback,
            needsStaticFrame = structureChanged || indexChanged || artworkChanged,
        )
    }

    internal fun setHyperOsBlurBackendForTest(backend: StandbyHyperOsBlurBackend) {
        blurController.backend = backend
    }

    internal fun setNativeBlurObserverForTest(observer: ((View, Float?) -> Unit)?) {
        blurController.nativeBlurObserver = observer
    }

    fun release() {
        if (released) return
        released = true
        lifetime.dispose()
        mainHandler.removeCallbacks(keepAliveRunnable)
        scrollAnimator?.cancel()
        scrollAnimator = null
        blurController.clearAll(itemViews)
        itemViews.forEach { item ->
            item.animate().cancel()
            item.unbindWordSync()
        }
        itemViews.clear()
        releaseWakeLockIfHeld()
        flowBackground.release()
        coverImageView.setImageDrawable(null)
        ownedCoverBitmap?.let { bitmap ->
            if (!bitmap.isRecycled) bitmap.recycle()
        }
        ownedCoverBitmap = null
        (root.parent as? ViewGroup)?.removeView(root)
    }

    private fun updateHeader(
        title: String,
        artist: String,
        mainTypeface: Typeface?,
        secondaryTypeface: Typeface?,
    ) {
        val safeTitle = title.trim()
        val safeArtist = artist.trim()
        var titleVisualChanged = false
        if (titleView.text.toString() != safeTitle) {
            titleView.text = safeTitle
            titleVisualChanged = true
        }
        titleView.visibility = if (safeTitle.isNotEmpty()) View.VISIBLE else View.GONE
        val resolvedTitleTypeface = Typeface.create(mainTypeface ?: Typeface.DEFAULT, Typeface.BOLD)
        if (titleView.typeface != resolvedTitleTypeface) {
            titleView.typeface = resolvedTitleTypeface
            titleVisualChanged = true
        }
        if (safeTitle.isNotEmpty() && (titleVisualChanged || titleView.tag != HEADER_TOP_ALIGNED_TAG)) {
            syncTitleTopGlyphAlignment(safeTitle)
            titleView.tag = HEADER_TOP_ALIGNED_TAG
        }
        if (artistView.text.toString() != safeArtist) {
            artistView.text = safeArtist
        }
        artistView.visibility = if (safeArtist.isNotEmpty()) View.VISIBLE else View.GONE
        val resolvedArtistTypeface = secondaryTypeface ?: Typeface.DEFAULT
        if (artistView.typeface != resolvedArtistTypeface) {
            artistView.typeface = resolvedArtistTypeface
        }
    }

    private fun syncTitleTopGlyphAlignment(titleText: String) {
        val lp = titleView.layoutParams as? LinearLayout.LayoutParams ?: return
        val paint = titleView.paint
        val capBounds = Rect()
        paint.getTextBounds(TITLE_CAP_SAMPLE, 0, TITLE_CAP_SAMPLE.length, capBounds)
        val titleBounds = Rect()
        paint.getTextBounds(titleText, 0, titleText.length, titleBounds)
        val effectiveTop = when {
            titleBounds.top < 0 && capBounds.top < 0 -> minOf(capBounds.top, titleBounds.top)
            titleBounds.top < 0 -> titleBounds.top
            else -> capBounds.top
        }
        val topInset = StandbyAodPolicy.computeGlyphTopInset(
            ascent = paint.fontMetrics.ascent,
            glyphBoundsTop = effectiveTop,
            textSizePx = titleView.textSize,
        )
        val desiredTopMargin = -topInset
        if (lp.topMargin != desiredTopMargin) {
            lp.topMargin = desiredTopMargin
            titleView.layoutParams = lp
        }
    }

    private fun updateArtwork(
        title: String,
        artist: String,
        packageName: String?,
        artworkIcon: Icon?,
        fallbackAlbumDrawable: Drawable?,
        playing: Boolean,
    ): Boolean {
        val iconIdentity = artworkIcon?.let(System::identityHashCode) ?: 0
        val fallbackIdentity = fallbackAlbumDrawable?.let(System::identityHashCode) ?: 0
        val token = "${packageName.orEmpty()}:$title:$artist:$iconIdentity:$fallbackIdentity"
        if (token == lastArtworkToken) {
            flowBackground.update(tone = MediaFlowTone.DARK, playing = playing)
            return false
        }
        lastArtworkToken = token
        val requestId = ++artworkRequestSeq
        val context = root.context.applicationContext ?: root.context
        val fallbackSnapshot = fallbackAlbumDrawable?.let(::drawableToScaledBitmap)

        StandbyArtworkLoader.execute {
            val loaded = loadCoverBitmap(
                context = context,
                artworkIcon = artworkIcon,
                packageName = packageName,
                fallbackSnapshot = fallbackSnapshot,
            )
            val flowArtwork = loaded?.let { MediaFlowArtwork.prepare(it, blur = false) }
            mainHandler.post {
                if (released || !lifetime.allowsUpdates || artworkRequestSeq != requestId) {
                    if (loaded != null && !loaded.isRecycled) loaded.recycle()
                    return@post
                }
                if (loaded != null) {
                    val previous = ownedCoverBitmap
                    ownedCoverBitmap = loaded
                    coverImageView.setImageBitmap(loaded)
                    if (previous != null && previous !== loaded && !previous.isRecycled) {
                        previous.recycle()
                    }
                } else {
                    coverImageView.setImageDrawable(null)
                    ownedCoverBitmap?.let { previous ->
                        if (!previous.isRecycled) previous.recycle()
                    }
                    ownedCoverBitmap = null
                }
                flowBackground.update(
                    artwork = flowArtwork,
                    tone = MediaFlowTone.DARK,
                    playing = appliedPlaying,
                )
                if (!appliedPlaying && root.isShown) {
                    drawWakeLock.acquire(NotificationMediaAodLyricHooker.DRAW_WAKE_LOCK_TIMEOUT_MS)
                }
            }
        }
        return true
    }

    private fun rebuildLyricItems(
        preparedLines: List<StandbyPreparedLine>,
        style: AodTextStyleConfig,
        mainTypeface: Typeface?,
        secondaryTypeface: Typeface?,
    ) {
        blurController.clearAll(itemViews)
        itemViews.forEach { item ->
            item.animate().cancel()
            item.unbindWordSync()
        }
        itemViews.clear()
        lyricsColumn.removeAllViews()

        val itemGapPx = (StandbyAodPolicy.LYRIC_ITEM_GAP_DP * density).roundToInt()
        val blurBleedYPx = (StandbyAodPolicy.LYRIC_BLUR_BLEED_Y_DP * density).roundToInt()
        val adjustedGapPx = (itemGapPx - 2 * blurBleedYPx).coerceAtLeast(0)
        val mainSp = StandbyAodPolicy.standbyMainTextSizeSp(style.mainTextSize)
        val backingSp = StandbyAodPolicy.standbyBackingTextSizeSp(style.backingTextSize)
        val translationSp = StandbyAodPolicy.standbyTranslationTextSizeSp(style.translationTextSize)
        val boldMainTypeface = Typeface.create(mainTypeface ?: Typeface.DEFAULT, Typeface.BOLD)
        val regularSecondaryTypeface = secondaryTypeface ?: Typeface.DEFAULT

        preparedLines.forEachIndexed { index, prepared ->
            val itemView = StandbyLyricItemView(root.context, density).apply {
                bindContent(
                    prepared = prepared,
                    swapTranslation = style.swapTranslation,
                    mainSizeSp = mainSp,
                    backingSizeSp = backingSp,
                    translationSizeSp = translationSp,
                    mainTypeface = boldMainTypeface,
                    secondaryTypeface = regularSecondaryTypeface,
                )
            }
            val lp = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            ).apply {
                topMargin = if (index == 0) 0 else adjustedGapPx
            }
            lyricsColumn.addView(itemView, lp)
            itemViews += itemView
        }
    }

    private fun bindWordSyncForActiveLine(
        preparedLines: List<StandbyPreparedLine>,
        activeIndex: Int,
        style: AodTextStyleConfig,
        simplifyTraditional: Boolean,
        playing: Boolean,
    ) {
        val keepAlive = {
            if (!released && lifetime.allowsUpdates) {
                drawWakeLock.acquire(NotificationMediaAodLyricHooker.DRAW_WAKE_LOCK_TIMEOUT_MS)
            }
        }
        val standbyStyle = style.copy(wordSyncEffect = true, interludeDots = true)
        itemViews.forEachIndexed { index, itemView ->
            if (index != activeIndex) {
                itemView.unbindWordSync()
                return@forEachIndexed
            }
            val prepared = preparedLines.getOrNull(index)
            if (prepared == null || prepared.isNextSongPreview) {
                itemView.unbindWordSync()
                return@forEachIndexed
            }
            val words = AodLyricRowsApply.currentWords(
                style = standbyStyle,
                mainText = prepared.content.main,
                simplifyTraditional = simplifyTraditional,
                context = root.context,
            )
            itemView.bindWordSync(
                content = prepared.content,
                words = words,
                playing = playing,
                keepAlive = keepAlive,
            )
        }
    }

    private fun updateItemVisuals(activeIndex: Int, style: AodTextStyleConfig, animate: Boolean) {
        val wakeLockForBlur = {
            if (!released && lifetime.allowsUpdates && root.isShown) {
                drawWakeLock.acquire(NotificationMediaAodLyricHooker.DRAW_WAKE_LOCK_TIMEOUT_MS)
            }
        }
        val animateBlur = animate && style.standbyBlurAnimation
        itemViews.forEachIndexed { index, item ->
            val distance = StandbyAodPolicy.lineDistance(index = index, currentIndex = activeIndex)
            val targetAlpha = StandbyAodPolicy.alphaForDistance(distance)
            val targetRadiusPx = StandbyAodPolicy.blurRadiusPx(
                distance = distance,
                style = style,
                density = density,
            )
            blurController.apply(
                view = item,
                mode = style.standbyBlurEffect,
                targetRadiusPx = targetRadiusPx,
                animate = animateBlur,
                isShown = root.isShown,
                onAnimationStartWakeLock = wakeLockForBlur,
            )
            if (animate && root.isShown) {
                item.animate().cancel()
                item.animate()
                    .alpha(targetAlpha)
                    .setDuration(StandbyAodPolicy.VISUAL_TRANSITION_DURATION_MS)
                    .start()
            } else {
                item.animate().cancel()
                item.alpha = targetAlpha
            }
        }
    }

    private fun setLyricsTranslationY(translationY: Float) {
        lyricsColumn.translationY = translationY
        lyricsViewport.updateTopFadeForTranslation(translationY)
    }

    private fun scrollToActiveLine(activeIndex: Int, animate: Boolean) {
        val targetItem = if (activeIndex >= 0) {
            itemViews.getOrNull(activeIndex)
        } else {
            itemViews.firstOrNull()
        }
        if (targetItem == null) {
            scrollAnimator?.cancel()
            scrollAnimator = null
            setLyricsTranslationY(0f)
            return
        }
        val viewportHeight = lyricsViewport.height
        if (viewportHeight <= 0 || targetItem.height <= 0) {
            pendingScrollIndex = activeIndex
            lyricsColumn.requestLayout()
            return
        }
        val targetY = StandbyAodPolicy.computeScrollTranslationY(
            itemTop = targetItem.top,
            itemHeight = targetItem.height,
            viewportHeight = viewportHeight,
        )
        if (!animate || !root.isShown) {
            scrollAnimator?.cancel()
            scrollAnimator = null
            setLyricsTranslationY(targetY)
            return
        }
        val startY = lyricsColumn.translationY
        if (abs(startY - targetY) < 0.5f) {
            setLyricsTranslationY(targetY)
            return
        }
        scrollAnimator?.cancel()
        scrollAnimator = ValueAnimator.ofFloat(startY, targetY).apply {
            duration = StandbyAodPolicy.SCROLL_DURATION_MS
            interpolator = SCROLL_INTERPOLATOR
            addUpdateListener { animation ->
                if (!released && lifetime.allowsUpdates) {
                    setLyricsTranslationY(animation.animatedValue as Float)
                }
            }
            addListener(object : AnimatorListenerAdapter() {
                override fun onAnimationStart(animation: Animator) {
                    if (!released && lifetime.allowsUpdates && root.isShown) {
                        drawWakeLock.acquire(NotificationMediaAodLyricHooker.DRAW_WAKE_LOCK_TIMEOUT_MS)
                    }
                }

                override fun onAnimationEnd(animation: Animator) {
                    if (scrollAnimator === animation) {
                        scrollAnimator = null
                    }
                }
            })
            start()
        }
    }

    private fun syncKeepAlive(playing: Boolean, needsStaticFrame: Boolean) {
        mainHandler.removeCallbacks(keepAliveRunnable)
        if (released || !lifetime.allowsUpdates || !root.isShown) {
            releaseWakeLockIfHeld()
            return
        }
        if (playing) {
            drawWakeLock.acquire(NotificationMediaAodLyricHooker.DRAW_WAKE_LOCK_TIMEOUT_MS)
            mainHandler.postDelayed(keepAliveRunnable, KEEP_ALIVE_INTERVAL_MS)
        } else if (needsStaticFrame) {
            drawWakeLock.acquire(NotificationMediaAodLyricHooker.DRAW_WAKE_LOCK_TIMEOUT_MS)
        } else {
            releaseWakeLockIfHeld()
        }
    }

    private fun releaseWakeLockIfHeld() {
        runCatching {
            if (drawWakeLock.isHeld) drawWakeLock.release()
        }
    }

    private data class StandbyLineIdentity(
        val main: String,
        val translation: String,
        val backing: String,
        val backingTranslation: String,
        val overlappingMain: String,
        val overlappingTranslation: String,
        val overlappingBacking: String,
        val overlappingBackingTranslation: String,
        val isInterlude: Boolean,
        val isNextSongPreview: Boolean,
    )

    private fun identityOf(prepared: StandbyPreparedLine): StandbyLineIdentity =
        StandbyLineIdentity(
            main = prepared.content.main,
            translation = prepared.content.translation,
            backing = prepared.content.backing,
            backingTranslation = prepared.content.backingTranslation,
            overlappingMain = prepared.content.overlappingMain,
            overlappingTranslation = prepared.content.overlappingTranslation,
            overlappingBacking = prepared.content.overlappingBacking,
            overlappingBackingTranslation = prepared.content.overlappingBackingTranslation,
            isInterlude = prepared.isInterlude,
            isNextSongPreview = prepared.isNextSongPreview,
        )

    companion object {
        private const val KEEP_ALIVE_INTERVAL_MS = 500L
        private const val HEADER_TOP_ALIGNED_TAG = "standby_title_top_aligned"
        private const val TITLE_CAP_SAMPLE = "H国"
        private val SCROLL_INTERPOLATOR = PathInterpolator(0.22f, 1f, 0.36f, 1f)
    }
}

internal interface StandbyHyperOsBlurBackend {
    fun apply(view: View, radiusPx: Int): Boolean
    fun clear(view: View)
}

internal class ReflectionStandbyHyperOsBlurBackend : StandbyHyperOsBlurBackend {
    private class Methods(
        val setSelfBlur: Method?,
        val setSelfBlurType: Method?,
    )

    private val methodCache = ConcurrentHashMap<Class<*>, Methods>()

    private fun resolveMethods(view: View): Methods = methodCache.getOrPut(view.javaClass) {
        fun findPublicMethod(name: String, vararg parameterTypes: Class<*>): Method? =
            runCatching {
                view.javaClass.getMethod(name, *parameterTypes).apply {
                    isAccessible = true
                }
            }.getOrNull()
        Methods(
            setSelfBlur = findPublicMethod(
                "setMiSelfBlur",
                Int::class.javaPrimitiveType!!,
                ArrayList::class.java,
            ),
            setSelfBlurType = findPublicMethod(
                "setMiSelfBlurType",
                Int::class.javaPrimitiveType!!,
            ),
        )
    }

    override fun apply(view: View, radiusPx: Int): Boolean {
        val methods = resolveMethods(view)
        val setSelfBlur = methods.setSelfBlur ?: return false
        return runCatching {
            methods.setSelfBlurType?.invoke(view, StandbyAodPolicy.HYPER_OS_SELF_BLUR_TYPE)
            setSelfBlur.invoke(view, radiusPx.coerceAtLeast(0), ArrayList<Any>())
            true
        }.getOrDefault(false)
    }

    override fun clear(view: View) {
        val methods = resolveMethods(view)
        val setSelfBlur = methods.setSelfBlur ?: return
        runCatching {
            setSelfBlur.invoke(view, 0, ArrayList<Any>())
        }
    }
}

internal class StandbyBlurController(
    var backend: StandbyHyperOsBlurBackend = ReflectionStandbyHyperOsBlurBackend(),
    var nativeBlurObserver: ((View, Float?) -> Unit)? = null,
) {
    private class ItemState(
        var mode: Int? = null,
        var currentRadius: Float = 0f,
        var targetRadius: Float = 0f,
        var animator: ValueAnimator? = null,
        var hyperOsBlurred: Boolean = false,
    )

    private val states = IdentityHashMap<View, ItemState>()

    fun apply(
        view: View,
        mode: Int,
        targetRadiusPx: Int,
        animate: Boolean,
        isShown: Boolean,
        onAnimationStartWakeLock: () -> Unit,
    ) {
        val normalizedMode = AppleLyricsBlurPolicy.normalizeMode(mode)
        if (normalizedMode == AppleLyricsBlurPolicy.OFF) {
            clear(view)
            return
        }
        val state = states.getOrPut(view) { ItemState() }
        if (state.mode != null && state.mode != normalizedMode) {
            cancelAnimator(state)
            clearEffects(view, state)
            state.currentRadius = 0f
            state.targetRadius = 0f
        }
        state.mode = normalizedMode
        val boundedTarget = targetRadiusPx.coerceAtLeast(0).toFloat()
        if (!animate || !isShown) {
            cancelAnimator(state)
            state.currentRadius = boundedTarget
            state.targetRadius = boundedTarget
            applyRadius(view, state, normalizedMode, boundedTarget)
            return
        }
        if (state.animator != null && state.targetRadius == boundedTarget) {
            return
        }
        cancelAnimator(state)
        val startRadius = state.currentRadius.coerceAtLeast(0f)
        state.targetRadius = boundedTarget
        if (startRadius == boundedTarget) {
            applyRadius(view, state, normalizedMode, boundedTarget)
            return
        }
        val viewRef = WeakReference(view)
        val animator = ValueAnimator.ofFloat(startRadius, boundedTarget).apply {
            duration = StandbyAodPolicy.BLUR_ANIMATION_DURATION_MS
            addUpdateListener { animation ->
                if (state.animator !== animation) return@addUpdateListener
                val targetView = viewRef.get() ?: return@addUpdateListener
                val animatedRadius = animation.animatedValue as? Float ?: return@addUpdateListener
                state.currentRadius = animatedRadius
                applyRadius(targetView, state, normalizedMode, animatedRadius)
            }
            addListener(object : AnimatorListenerAdapter() {
                override fun onAnimationStart(animation: Animator) {
                    if (state.animator === animation) {
                        onAnimationStartWakeLock()
                    }
                }

                override fun onAnimationEnd(animation: Animator) {
                    if (state.animator !== animation) return
                    state.animator = null
                    state.currentRadius = boundedTarget
                    state.targetRadius = boundedTarget
                    viewRef.get()?.let { targetView ->
                        applyRadius(targetView, state, normalizedMode, boundedTarget)
                    }
                }
            })
        }
        state.animator = animator
        animator.start()
    }

    fun clear(view: View) {
        val state = states.remove(view)
        if (state != null) {
            cancelAnimator(state)
            state.mode = null
            state.currentRadius = 0f
            state.targetRadius = 0f
            clearEffects(view, state)
        } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            runCatching { view.setRenderEffect(null) }
        }
    }

    fun clearAll(views: Iterable<View>) {
        views.forEach(::clear)
        if (states.isNotEmpty()) {
            states.keys.toList().forEach(::clear)
            states.clear()
        }
    }

    private fun cancelAnimator(state: ItemState) {
        val animator = state.animator ?: return
        state.animator = null
        animator.cancel()
    }

    private fun applyRadius(view: View, state: ItemState, mode: Int, radiusPx: Float) {
        val bounded = radiusPx.coerceAtLeast(0f)
        if (bounded <= 0f) {
            clearEffects(view, state)
            return
        }
        when (mode) {
            AppleLyricsBlurPolicy.NATIVE -> {
                if (state.hyperOsBlurred) {
                    backend.clear(view)
                    state.hyperOsBlurred = false
                }
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                    if (bounded <= 0.1f) {
                        runCatching { view.setRenderEffect(null) }
                        nativeBlurObserver?.invoke(view, null)
                    } else {
                        runCatching {
                            view.setRenderEffect(
                                RenderEffect.createBlurEffect(bounded, bounded, Shader.TileMode.DECAL)
                            )
                        }
                        nativeBlurObserver?.invoke(view, bounded)
                    }
                }
            }
            AppleLyricsBlurPolicy.ADVANCED_MATERIAL -> {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                    runCatching { view.setRenderEffect(null) }
                }
                val applied = backend.apply(view, bounded.roundToInt())
                if (applied) {
                    state.hyperOsBlurred = true
                } else {
                    clearEffects(view, state)
                }
            }
            else -> clearEffects(view, state)
        }
    }

    private fun clearEffects(view: View, state: ItemState) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            runCatching { view.setRenderEffect(null) }
        }
        nativeBlurObserver?.invoke(view, null)
        if (state.hyperOsBlurred) {
            backend.clear(view)
            state.hyperOsBlurred = false
        }
    }
}

internal class StandbyRootView(context: Context) : FrameLayout(context) {
    val landscapeCanvas = FrameLayout(context).apply {
        clipChildren = true
        clipToPadding = true
    }
    var landscapeCutoutInsets = StandbyLandscapeCutoutInsets(0, 0, 0, 0)
        private set
    var onLandscapeCutoutInsetsChanged: ((StandbyLandscapeCutoutInsets) -> Unit)? = null

    init {
        setBackgroundColor(Color.BLACK)
        clipChildren = false
        clipToPadding = false
        isClickable = false
        isFocusable = false
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
        addView(landscapeCanvas, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        rootWindowInsets?.let(::applyInsetsFromWindowInsets)
        requestApplyInsets()
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        rootWindowInsets?.let(::applyInsetsFromWindowInsets)
    }

    override fun onApplyWindowInsets(insets: WindowInsets): WindowInsets {
        applyInsetsFromWindowInsets(insets)
        return insets
    }

    private fun applyInsetsFromWindowInsets(insets: WindowInsets) {
        val containerW = width.takeIf { it > 0 } ?: resources.displayMetrics.widthPixels
        val containerH = height.takeIf { it > 0 } ?: resources.displayMetrics.heightPixels
        val cutout = insets.displayCutout
        val boundLeft = cutout?.boundingRectLeft
        val boundTop = cutout?.boundingRectTop
        val isPortrait = containerW < containerH
        val statusBarTop = insets.getInsetsIgnoringVisibility(WindowInsets.Type.statusBars()).top
        val cutoutCenterY = if (isPortrait) readSystemUiDimenFloat("cut_out_center_y") else 0f
        val statusBarPaddingTop = if (isPortrait) readSystemUiDimenPx("status_bar_padding_top") else 0
        val statusBarPaddingBottom = if (isPortrait) readSystemUiDimenPx("status_bar_padding_bottom") else 0
        val rawLeft = StandbyAodPolicy.resolveSymmetricCutoutZone(
            safeInset = cutout?.safeInsetLeft ?: 0,
            boundingOuterGap = boundLeft?.left ?: 0,
            boundingInnerEdge = boundLeft?.right ?: 0,
        )
        var rawTop = StandbyAodPolicy.resolveSymmetricCutoutZone(
            safeInset = cutout?.safeInsetTop ?: 0,
            boundingOuterGap = boundTop?.top ?: 0,
            boundingInnerEdge = boundTop?.bottom ?: 0,
            statusBarFallback = if (isPortrait) statusBarTop else 0,
            cutoutCenterPx = cutoutCenterY,
            statusBarPaddingTop = statusBarPaddingTop,
            statusBarPaddingBottom = statusBarPaddingBottom,
        )
        val rawRight = cutout?.safeInsetRight ?: 0
        val rawBottom = cutout?.safeInsetBottom ?: 0
        if (isPortrait && rawTop <= 0) {
            rawTop = StandbyAodPolicy.resolveSymmetricCutoutZone(
                safeInset = readStatusBarHeightFallback(),
                boundingOuterGap = 0,
                boundingInnerEdge = 0,
                cutoutCenterPx = cutoutCenterY,
                statusBarPaddingTop = statusBarPaddingTop,
                statusBarPaddingBottom = statusBarPaddingBottom,
            )
        }
        val resolved = StandbyAodPolicy.resolveLandscapeCutoutInsets(
            containerWidth = containerW,
            containerHeight = containerH,
            insetLeft = rawLeft,
            insetTop = rawTop,
            insetRight = rawRight,
            insetBottom = rawBottom,
        )
        if (resolved != landscapeCutoutInsets) {
            landscapeCutoutInsets = resolved
            onLandscapeCutoutInsetsChanged?.invoke(resolved)
        }
    }

    @SuppressLint("DiscouragedApi")
    private fun readStatusBarHeightFallback(): Int {
        val resId = resources.getIdentifier("status_bar_height", "dimen", "android")
        return if (resId > 0) resources.getDimensionPixelSize(resId) else 0
    }

    @SuppressLint("DiscouragedApi")
    private fun findSystemUiDimenId(name: String): Int {
        val pkg = context.packageName
        if (!pkg.isNullOrBlank()) {
            val id = resources.getIdentifier(name, "dimen", pkg)
            if (id > 0) return id
        }
        return if (pkg != SYSTEMUI_PACKAGE) {
            resources.getIdentifier(name, "dimen", SYSTEMUI_PACKAGE)
        } else {
            0
        }
    }

    private fun readSystemUiDimenPx(name: String): Int = runCatching {
        val id = findSystemUiDimenId(name)
        if (id > 0) resources.getDimensionPixelSize(id) else 0
    }.getOrDefault(0)

    private fun readSystemUiDimenFloat(name: String): Float = runCatching {
        val id = findSystemUiDimenId(name)
        if (id > 0) resources.getDimension(id) else 0f
    }.getOrDefault(0f)

    companion object {
        private const val SYSTEMUI_PACKAGE = "com.android.systemui"
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val width = MeasureSpec.getSize(widthMeasureSpec).coerceAtLeast(1)
        val height = MeasureSpec.getSize(heightMeasureSpec).coerceAtLeast(1)
        val geometry = StandbyAodPolicy.resolveCanvasGeometry(width, height)
        landscapeCanvas.measure(
            MeasureSpec.makeMeasureSpec(geometry.canvasWidth, MeasureSpec.EXACTLY),
            MeasureSpec.makeMeasureSpec(geometry.canvasHeight, MeasureSpec.EXACTLY),
        )
        setMeasuredDimension(width, height)
    }

    override fun onLayout(changed: Boolean, left: Int, top: Int, right: Int, bottom: Int) {
        val width = (right - left).coerceAtLeast(1)
        val height = (bottom - top).coerceAtLeast(1)
        val geometry = StandbyAodPolicy.resolveCanvasGeometry(width, height)
        val childLeft = (width - geometry.canvasWidth) / 2
        val childTop = (height - geometry.canvasHeight) / 2
        landscapeCanvas.layout(
            childLeft,
            childTop,
            childLeft + geometry.canvasWidth,
            childTop + geometry.canvasHeight,
        )
        landscapeCanvas.pivotX = geometry.pivotX
        landscapeCanvas.pivotY = geometry.pivotY
        landscapeCanvas.rotation = geometry.rotationDegrees
    }
}

internal class StandbyLyricsViewport(context: Context) : FrameLayout(context) {
    private val fadePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        xfermode = PorterDuffXfermode(PorterDuff.Mode.DST_IN)
    }
    private var fadeHeight = -1
    private var lastShaderTopFadeProgress = -1f
    private var lastTranslationY = 0f

    var topFadeProgress: Float = 0f
        private set

    init {
        clipChildren = false
        clipToPadding = false
    }

    fun updateTopFadeForTranslation(translationY: Float) {
        lastTranslationY = translationY
        val newProgress = computeTopFadeProgress(translationY, height)
        if (abs(newProgress - topFadeProgress) > 0.005f) {
            topFadeProgress = newProgress
            invalidate()
        }
    }

    private fun computeTopFadeProgress(translationY: Float, viewportHeight: Int): Float {
        if (translationY >= -1f || viewportHeight <= 0) return 0f
        val topFadePx = (viewportHeight * StandbyAodPolicy.LYRIC_TOP_FADE_FRACTION).coerceAtLeast(1f)
        return (-translationY / topFadePx).coerceIn(0f, 1f)
    }

    override fun measureChild(
        child: View,
        parentWidthMeasureSpec: Int,
        parentHeightMeasureSpec: Int,
    ) {
        if (child is StandbyLyricsColumn) {
            val viewportH = MeasureSpec.getSize(parentHeightMeasureSpec).coerceAtLeast(0)
            child.viewportTrailingPaddingPx =
                (viewportH * (1f - StandbyAodPolicy.GOLDEN_READING_Y_FRACTION)).roundToInt().coerceAtLeast(0)
        }
        val lp = child.layoutParams
        val childWidthMeasureSpec = getChildMeasureSpec(
            parentWidthMeasureSpec,
            paddingLeft + paddingRight,
            lp.width,
        )
        val childHeightMeasureSpec = MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED)
        child.measure(childWidthMeasureSpec, childHeightMeasureSpec)
    }

    override fun measureChildWithMargins(
        child: View,
        parentWidthMeasureSpec: Int,
        widthUsed: Int,
        parentHeightMeasureSpec: Int,
        heightUsed: Int,
    ) {
        if (child is StandbyLyricsColumn) {
            val viewportH = (MeasureSpec.getSize(parentHeightMeasureSpec) - paddingTop - paddingBottom)
                .coerceAtLeast(0)
            child.viewportTrailingPaddingPx =
                (viewportH * (1f - StandbyAodPolicy.GOLDEN_READING_Y_FRACTION)).roundToInt().coerceAtLeast(0)
        }
        val lp = child.layoutParams as MarginLayoutParams
        val childWidthMeasureSpec = getChildMeasureSpec(
            parentWidthMeasureSpec,
            paddingLeft + paddingRight + lp.leftMargin + lp.rightMargin + widthUsed,
            lp.width,
        )
        val childHeightMeasureSpec = MeasureSpec.makeMeasureSpec(
            (lp.topMargin + lp.bottomMargin).coerceAtLeast(0),
            MeasureSpec.UNSPECIFIED,
        )
        child.measure(childWidthMeasureSpec, childHeightMeasureSpec)
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        topFadeProgress = computeTopFadeProgress(lastTranslationY, h)
    }

    override fun dispatchDraw(canvas: Canvas) {
        val w = width
        val h = height
        if (w <= 0 || h <= 0) {
            super.dispatchDraw(canvas)
            return
        }
        topFadeProgress = computeTopFadeProgress(lastTranslationY, h)
        if (fadeHeight != h || abs(lastShaderTopFadeProgress - topFadeProgress) > 0.005f) {
            fadeHeight = h
            lastShaderTopFadeProgress = topFadeProgress
            val topFade = StandbyAodPolicy.LYRIC_TOP_FADE_FRACTION
            val bottomStart = (1f - StandbyAodPolicy.LYRIC_BOTTOM_FADE_FRACTION).coerceAtLeast(topFade)
            val topEdgeAlpha = ((1f - topFadeProgress) * 255f).roundToInt().coerceIn(0, 255) shl 24
            fadePaint.shader = LinearGradient(
                0f,
                0f,
                0f,
                h.toFloat(),
                intArrayOf(
                    topEdgeAlpha,
                    0xFF000000.toInt(),
                    0xFF000000.toInt(),
                    0x00000000,
                ),
                floatArrayOf(0f, topFade, bottomStart, 1f),
                Shader.TileMode.CLAMP,
            )
        }
        val save = canvas.saveLayer(0f, 0f, w.toFloat(), h.toFloat(), null)
        canvas.clipRect(0f, 0f, w.toFloat(), h.toFloat())
        super.dispatchDraw(canvas)
        canvas.drawRect(0f, 0f, w.toFloat(), h.toFloat(), fadePaint)
        canvas.restoreToCount(save)
    }
}

internal class StandbyLyricsColumn(
    context: Context,
) : LinearLayout(context) {
    internal var viewportTrailingPaddingPx: Int = 0

    init {
        orientation = VERTICAL
        clipChildren = false
        clipToPadding = false
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        super.onMeasure(widthMeasureSpec, heightMeasureSpec)
        if (viewportTrailingPaddingPx > 0) {
            setMeasuredDimension(measuredWidth, measuredHeight + viewportTrailingPaddingPx)
        }
    }
}

private class StandbyContentRow(
    context: Context,
    private val coverCard: FrameLayout,
    private val rightPanel: LinearLayout,
    private val density: Float,
) : ViewGroup(context) {
    private var cutoutInsets = StandbyLandscapeCutoutInsets(0, 0, 0, 0)
    private var lastMetrics: StandbyLayoutMetrics? = null

    init {
        clipChildren = false
        clipToPadding = false
        addView(coverCard, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT))
        addView(rightPanel, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT))
    }

    fun updateCutoutInsets(insets: StandbyLandscapeCutoutInsets) {
        if (cutoutInsets == insets) return
        cutoutInsets = insets
        requestLayout()
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val width = MeasureSpec.getSize(widthMeasureSpec).coerceAtLeast(1)
        val height = MeasureSpec.getSize(heightMeasureSpec).coerceAtLeast(1)
        val metrics = StandbyAodPolicy.resolveLayoutMetrics(
            canvasWidth = width.toFloat(),
            canvasHeight = height.toFloat(),
            cutoutLeft = cutoutInsets.left.toFloat(),
            cutoutRight = cutoutInsets.right.toFloat(),
            density = density,
        )
        lastMetrics = metrics
        val coverSidePx = metrics.coverSide.roundToInt().coerceAtLeast(1)
        coverCard.measure(
            MeasureSpec.makeMeasureSpec(coverSidePx, MeasureSpec.EXACTLY),
            MeasureSpec.makeMeasureSpec(coverSidePx, MeasureSpec.EXACTLY),
        )
        val rightLeft = metrics.rightPanelLeft.roundToInt()
        val rightTop = metrics.rightPanelTop.roundToInt()
        val rightRight = metrics.rightPanelRight.roundToInt().coerceAtLeast(rightLeft + 1)
        val rightBottom = metrics.rightPanelBottom.roundToInt().coerceAtLeast(rightTop + 1)
        rightPanel.measure(
            MeasureSpec.makeMeasureSpec(rightRight - rightLeft, MeasureSpec.EXACTLY),
            MeasureSpec.makeMeasureSpec(rightBottom - rightTop, MeasureSpec.EXACTLY),
        )
        setMeasuredDimension(width, height)
    }

    override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
        val width = (r - l).coerceAtLeast(1)
        val height = (b - t).coerceAtLeast(1)
        val metrics = lastMetrics ?: StandbyAodPolicy.resolveLayoutMetrics(
            canvasWidth = width.toFloat(),
            canvasHeight = height.toFloat(),
            cutoutLeft = cutoutInsets.left.toFloat(),
            cutoutRight = cutoutInsets.right.toFloat(),
            density = density,
        )
        val coverLeft = metrics.coverLeft.roundToInt()
        val coverTop = metrics.coverTop.roundToInt()
        val coverSidePx = metrics.coverSide.roundToInt().coerceAtLeast(1)
        coverCard.layout(coverLeft, coverTop, coverLeft + coverSidePx, coverTop + coverSidePx)

        val rightLeft = metrics.rightPanelLeft.roundToInt()
        val rightTop = metrics.rightPanelTop.roundToInt()
        val rightRight = metrics.rightPanelRight.roundToInt().coerceAtLeast(rightLeft + 1)
        val rightBottom = metrics.rightPanelBottom.roundToInt().coerceAtLeast(rightTop + 1)
        rightPanel.layout(rightLeft, rightTop, rightRight, rightBottom)
    }
}

private class StandbyLyricItemView(
    context: Context,
    private val density: Float,
) : LinearLayout(context) {

    val main = AodWordSyncTextView(context).apply { includeFontPadding = false }
    val translation = TextView(context).apply { includeFontPadding = false }
    val backing = AodWordSyncTextView(context).apply { includeFontPadding = false }
    val backingTranslation = TextView(context).apply { includeFontPadding = false }
    val overlappingMain = AodWordSyncTextView(context).apply { includeFontPadding = false }
    val overlappingTranslation = TextView(context).apply { includeFontPadding = false }
    val overlappingBacking = AodWordSyncTextView(context).apply { includeFontPadding = false }
    val overlappingBackingTranslation = TextView(context).apply { includeFontPadding = false }

    init {
        orientation = VERTICAL
        clipChildren = false
        clipToPadding = false
        val bleedX = (StandbyAodPolicy.LYRIC_BLUR_BLEED_X_DP * density).roundToInt()
        val bleedY = (StandbyAodPolicy.LYRIC_BLUR_BLEED_Y_DP * density).roundToInt()
        setPadding(bleedX, bleedY, bleedX, bleedY)
        listOf(
            main,
            translation,
            backing,
            backingTranslation,
            overlappingMain,
            overlappingTranslation,
            overlappingBacking,
            overlappingBackingTranslation,
        ).forEach { view ->
            view.visibility = GONE
            addView(
                view,
                LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT),
            )
        }
    }

    @SuppressLint("RtlHardcoded")
    fun bindContent(
        prepared: StandbyPreparedLine,
        swapTranslation: Boolean,
        mainSizeSp: Float,
        backingSizeSp: Float,
        translationSizeSp: Float,
        mainTypeface: Typeface,
        secondaryTypeface: Typeface,
    ) {
        val content = prepared.content
        setOptionalRow(main, content.main, content.mainAlignment, mainSizeSp, mainTypeface, 0xFFFFFFFF.toInt())
        setOptionalRow(
            translation,
            content.translation,
            content.mainAlignment,
            translationSizeSp,
            secondaryTypeface,
            0xCCFFFFFF.toInt(),
        )
        setOptionalRow(
            backing,
            content.backing,
            content.backingAlignment,
            backingSizeSp,
            mainTypeface,
            0xE6FFFFFF.toInt(),
        )
        setOptionalRow(
            backingTranslation,
            content.backingTranslation,
            content.backingAlignment,
            translationSizeSp,
            secondaryTypeface,
            0xCCFFFFFF.toInt(),
        )
        setOptionalRow(
            overlappingMain,
            content.overlappingMain,
            content.overlappingAlignment,
            mainSizeSp,
            mainTypeface,
            0xFFFFFFFF.toInt(),
        )
        setOptionalRow(
            overlappingTranslation,
            content.overlappingTranslation,
            content.overlappingAlignment,
            translationSizeSp,
            secondaryTypeface,
            0xCCFFFFFF.toInt(),
        )
        setOptionalRow(
            overlappingBacking,
            content.overlappingBacking,
            content.overlappingBackingAlignment,
            backingSizeSp,
            mainTypeface,
            0xE6FFFFFF.toInt(),
        )
        setOptionalRow(
            overlappingBackingTranslation,
            content.overlappingBackingTranslation,
            content.overlappingBackingAlignment,
            translationSizeSp,
            secondaryTypeface,
            0xCCFFFFFF.toInt(),
        )
        if (prepared.isNextSongPreview) {
            setOptionalRow(
                translation,
                content.next,
                content.nextAlignment,
                translationSizeSp,
                secondaryTypeface,
                0xCCFFFFFF.toInt(),
            )
        }

        val orderedRows = AodMediaLyricPolicy.orderedLyricRows(swapTranslation)
            .mapNotNull(::viewForRow)
        val currentOrder = (0 until childCount).map(::getChildAt)
        if (currentOrder != orderedRows) {
            removeAllViews()
            orderedRows.forEach { addView(it) }
        }
        val lineGap = (StandbyAodPolicy.LYRIC_INNER_LINE_GAP_DP * density).roundToInt()
        val groupGap = (StandbyAodPolicy.LYRIC_GROUP_GAP_DP * density).roundToInt()
        val firstVisible = orderedRows.firstOrNull { it.visibility == VISIBLE }
        val firstBacking = orderedRows
            .filter { it === backing || it === backingTranslation }
            .firstOrNull { it.visibility == VISIBLE }
        val primaryVisible = listOf(main, translation).count { it.visibility == VISIBLE }
        orderedRows.forEach { view ->
            val lp = view.layoutParams as? LayoutParams ?: return@forEach
            val margin = when {
                view === firstVisible -> 0
                view === firstBacking && primaryVisible > 1 -> groupGap
                else -> lineGap
            }
            if (lp.topMargin != margin) {
                lp.topMargin = margin
                view.layoutParams = lp
            }
        }
    }

    fun bindWordSync(
        content: AodLyricContent,
        words: AodRowWords,
        playing: Boolean,
        keepAlive: () -> Unit,
    ) {
        main.bindWordSync(
            row = "standby_main",
            text = content.main,
            words = words.main,
            interlude = words.interlude,
            playing = playing,
            keepAlive = keepAlive,
        )
        backing.bindWordSync(
            row = "standby_backing",
            text = content.backing,
            words = words.backing,
            playing = playing,
            keepAlive = keepAlive,
        )
        overlappingMain.bindWordSync(
            row = "standby_overlapping_main",
            text = content.overlappingMain,
            words = words.overlappingMain,
            playing = playing,
            keepAlive = keepAlive,
        )
        overlappingBacking.bindWordSync(
            row = "standby_overlapping_backing",
            text = content.overlappingBacking,
            words = words.overlappingBacking,
            playing = playing,
            keepAlive = keepAlive,
        )
    }

    fun unbindWordSync() {
        main.bindWordSync("standby_main", main.text.toString(), null, null, false) {}
        backing.bindWordSync("standby_backing", backing.text.toString(), null, null, false) {}
        overlappingMain.bindWordSync(
            "standby_overlapping_main",
            overlappingMain.text.toString(),
            null,
            null,
            false,
        ) {}
        overlappingBacking.bindWordSync(
            "standby_overlapping_backing",
            overlappingBacking.text.toString(),
            null,
            null,
            false,
        ) {}
    }

    private fun viewForRow(row: AodLyricRow): TextView? = when (row) {
        AodLyricRow.MAIN -> main
        AodLyricRow.TRANSLATION -> translation
        AodLyricRow.BACKING -> backing
        AodLyricRow.BACKING_TRANSLATION -> backingTranslation
        AodLyricRow.OVERLAPPING_MAIN -> overlappingMain
        AodLyricRow.OVERLAPPING_TRANSLATION -> overlappingTranslation
        AodLyricRow.OVERLAPPING_BACKING -> overlappingBacking
        AodLyricRow.OVERLAPPING_BACKING_TRANSLATION -> overlappingBackingTranslation
        AodLyricRow.NEXT -> null
    }

    @SuppressLint("RtlHardcoded")
    private fun setOptionalRow(
        view: TextView,
        text: String,
        alignment: AodLyricAlignment,
        sizeSp: Float,
        typeface: Typeface,
        color: Int,
    ) {
        if (text.isBlank()) {
            view.visibility = GONE
            if (view.text.isNotEmpty()) view.text = ""
            return
        }
        view.visibility = VISIBLE
        if (view.text.toString() != text) {
            view.text = text
        }
        val targetGravity = when (alignment) {
            AodLyricAlignment.LEFT -> Gravity.LEFT
            AodLyricAlignment.CENTER -> Gravity.CENTER_HORIZONTAL
            AodLyricAlignment.RIGHT -> Gravity.RIGHT
        }
        if (view.gravity != targetGravity) {
            view.gravity = targetGravity
        }
        view.setTextSize(TypedValue.COMPLEX_UNIT_SP, sizeSp)
        if (view.typeface != typeface) {
            view.typeface = typeface
        }
        if (view.currentTextColor != color) {
            view.setTextColor(color)
        }
    }
}

private object StandbyArtworkLoader {
    @Volatile
    private var executor: ExecutorService = newExecutor()

    private fun newExecutor(): ExecutorService = Executors.newSingleThreadExecutor { task ->
        ModuleThreads.newThread("HyperLyrics-StandbyArt", task = task)
    }

    fun execute(task: () -> Unit) {
        var current = executor
        if (current.isShutdown) {
            current = newExecutor().also { executor = it }
        }
        current.execute(task)
    }
}

private const val MAX_COVER_BITMAP_SIDE = 512

private fun loadCoverBitmap(
    context: Context,
    artworkIcon: Icon?,
    packageName: String?,
    fallbackSnapshot: Bitmap?,
): Bitmap? {
    val iconBitmap = runCatching {
        artworkIcon?.loadDrawable(context)?.let(::drawableToScaledBitmap)
    }.getOrNull()
    if (iconBitmap != null) {
        if (fallbackSnapshot != null && !fallbackSnapshot.isRecycled) fallbackSnapshot.recycle()
        return iconBitmap
    }
    if (!packageName.isNullOrBlank()) {
        val mediaArt = runCatching {
            MediaMetadataHelper.getMediaInfo(context, packageName, HookLogger).albumArt
        }.getOrNull()
        if (mediaArt != null && !mediaArt.isRecycled) {
            val copied = scaleBitmapCopy(mediaArt)
            if (copied != null) {
                if (fallbackSnapshot != null && !fallbackSnapshot.isRecycled) fallbackSnapshot.recycle()
                return copied
            }
        }
    }
    if (fallbackSnapshot != null && !fallbackSnapshot.isRecycled) {
        return fallbackSnapshot
    }
    if (!packageName.isNullOrBlank()) {
        return runCatching {
            context.packageManager.getApplicationIcon(packageName).let(::drawableToScaledBitmap)
        }.getOrNull()
    }
    return null
}

private fun drawableToScaledBitmap(drawable: Drawable): Bitmap? {
    if (drawable is BitmapDrawable) {
        val bmp = drawable.bitmap
        if (bmp != null && !bmp.isRecycled) return scaleBitmapCopy(bmp)
    }
    val w = drawable.intrinsicWidth.takeIf { it > 0 } ?: MAX_COVER_BITMAP_SIDE
    val h = drawable.intrinsicHeight.takeIf { it > 0 } ?: MAX_COVER_BITMAP_SIDE
    val scale = min(1.0, MAX_COVER_BITMAP_SIDE.toDouble() / maxOf(w, h))
    val dstW = (w * scale).roundToInt().coerceAtLeast(1)
    val dstH = (h * scale).roundToInt().coerceAtLeast(1)
    val bitmap = Bitmap.createBitmap(dstW, dstH, Bitmap.Config.ARGB_8888)
    val oldBounds = Rect(drawable.bounds)
    return try {
        drawable.setBounds(0, 0, dstW, dstH)
        drawable.draw(Canvas(bitmap))
        bitmap
    } catch (_: Throwable) {
        bitmap.recycle()
        null
    } finally {
        drawable.bounds = oldBounds
    }
}

private fun scaleBitmapCopy(source: Bitmap): Bitmap? {
    if (source.isRecycled || source.width <= 0 || source.height <= 0) return null
    val maxSide = maxOf(source.width, source.height)
    if (maxSide <= MAX_COVER_BITMAP_SIDE) {
        return runCatching { source.copy(Bitmap.Config.ARGB_8888, false) }.getOrNull()
    }
    val scale = sqrt((MAX_COVER_BITMAP_SIDE.toDouble() * MAX_COVER_BITMAP_SIDE) / (source.width.toDouble() * source.height))
        .coerceAtMost(MAX_COVER_BITMAP_SIDE.toDouble() / maxSide)
    val dstW = (source.width * scale).roundToInt().coerceAtLeast(1)
    val dstH = (source.height * scale).roundToInt().coerceAtLeast(1)
    val scaled = runCatching { Bitmap.createScaledBitmap(source, dstW, dstH, true) }.getOrNull()
        ?: return null
    if (scaled.config == Bitmap.Config.ARGB_8888) return scaled
    return runCatching { scaled.copy(Bitmap.Config.ARGB_8888, false) }
        .also { if (scaled !== source) scaled.recycle() }
        .getOrNull()
}

internal fun NotificationMediaAodLyricHooker.createStandbyOverlay(
    hostContainer: ViewGroup,
    context: Context,
): StandbyOverlay {
    val density = context.resources.displayMetrics.density
    val root = StandbyRootView(context).apply {
        id = View.generateViewId()
        tag = STANDBY_OVERLAY_TAG
    }
    val flowBackground = MediaFlowBackgroundView(context, appleMusicStyle = true)
    root.landscapeCanvas.addView(
        flowBackground,
        FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.MATCH_PARENT,
        ),
    )

    val coverImageView = ImageView(context).apply {
        scaleType = ImageView.ScaleType.CENTER_CROP
    }
    val coverCard = FrameLayout(context).apply {
        setBackgroundColor(0xFF1C1C1E.toInt())
        clipToOutline = true
        elevation = StandbyAodPolicy.COVER_SHADOW_ELEVATION_DP * density
        outlineProvider = object : ViewOutlineProvider() {
            override fun getOutline(view: View, outline: Outline) {
                val radius = minOf(view.width, view.height) * StandbyAodPolicy.COVER_CORNER_FRACTION
                outline.setRoundRect(0, 0, view.width, view.height, radius)
            }
        }
        addView(
            coverImageView,
            FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT,
            ),
        )
    }

    val titleView = TextView(context).apply {
        includeFontPadding = false
        maxLines = 1
        ellipsize = TextUtils.TruncateAt.END
        setTextSize(TypedValue.COMPLEX_UNIT_SP, StandbyAodPolicy.TITLE_TEXT_SIZE_SP)
        setTextColor(StandbyAodPolicy.TITLE_COLOR_ARGB)
    }
    val artistView = TextView(context).apply {
        includeFontPadding = false
        maxLines = 1
        ellipsize = TextUtils.TruncateAt.END
        setTextSize(TypedValue.COMPLEX_UNIT_SP, StandbyAodPolicy.ARTIST_TEXT_SIZE_SP)
        setTextColor(StandbyAodPolicy.ARTIST_COLOR_ARGB)
    }
    val blurBleedXPx = (StandbyAodPolicy.LYRIC_BLUR_BLEED_X_DP * density).roundToInt()
    val blurBleedYPx = (StandbyAodPolicy.LYRIC_BLUR_BLEED_Y_DP * density).roundToInt()
    val columnTopPad = (StandbyAodPolicy.LYRIC_TOP_PADDING_DP * density - blurBleedYPx)
        .roundToInt()
        .coerceAtLeast(0)
    val lyricsColumn = StandbyLyricsColumn(context).apply {
        setPadding(0, columnTopPad, 0, columnTopPad)
    }
    val lyricsViewport = StandbyLyricsViewport(context).apply {
        addView(
            lyricsColumn,
            FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            ),
        )
    }

    val rightPanel = LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
        clipChildren = false
        clipToPadding = false
        addView(
            titleView,
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            ),
        )
        addView(
            artistView,
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            ).apply {
                topMargin = (StandbyAodPolicy.TITLE_TO_ARTIST_GAP_DP * density).roundToInt()
            },
        )
        addView(
            lyricsViewport,
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                0,
                1f,
            ).apply {
                topMargin = (StandbyAodPolicy.HEADER_TO_LYRICS_GAP_DP * density).roundToInt()
                leftMargin = -blurBleedXPx
                rightMargin = -blurBleedXPx
            },
        )
    }

    val contentRow = StandbyContentRow(context, coverCard, rightPanel, density)
    contentRow.updateCutoutInsets(root.landscapeCutoutInsets)
    root.onLandscapeCutoutInsetsChanged = contentRow::updateCutoutInsets
    root.landscapeCanvas.addView(
        contentRow,
        FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.MATCH_PARENT,
        ),
    )

    for (i in hostContainer.childCount - 1 downTo 0) {
        if (hostContainer.getChildAt(i).tag == STANDBY_OVERLAY_TAG) {
            hostContainer.removeViewAt(i)
        }
    }
    hostContainer.addView(
        root,
        ViewGroup.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.MATCH_PARENT,
        ),
    )
    root.bringToFront()

    val powerManager = context.getSystemService(PowerManager::class.java)
    val drawWakeLock = powerManager.newWakeLock(
        DRAW_WAKE_LOCK_LEVEL,
        "${context.packageName}:HyperLyricsStandbyDraw",
    ).apply {
        setReferenceCounted(false)
    }

    return StandbyOverlay(
        root = root,
        hostContainer = hostContainer,
        flowBackground = flowBackground,
        coverImageView = coverImageView,
        titleView = titleView,
        artistView = artistView,
        lyricsViewport = lyricsViewport,
        lyricsColumn = lyricsColumn,
        drawWakeLock = drawWakeLock,
        mainHandler = mainHandler,
    )
}

internal fun NotificationMediaAodLyricHooker.buildStandbyPreparedLines(
    timeline: LyriconDataBridge.LyricTimelineSnapshot,
    style: AodTextStyleConfig,
    playerPackageName: String?,
    context: Context,
    prefsOverride: SharedPreferences? = prefs,
): Pair<List<StandbyPreparedLine>, Int> {
    val removeCjkSpaces = prefsOverride?.let {
        IslandRuntimePreferenceReader.getBoolean(
            it,
            RootConstants.KEY_HOOK_REMOVE_CJK_LYRIC_SPACES,
            RootConstants.DEFAULT_HOOK_REMOVE_CJK_LYRIC_SPACES,
        )
    } == true
    val simplifyTraditional = isSimplifyTraditionalLyricsActive(playerPackageName, prefsOverride)
    fun displayText(text: String?, isTitleLine: Boolean): String? =
        LyricDisplayTextPolicy.transformText(
            text = text,
            simplifyTraditional = simplifyTraditional && !isTitleLine,
            removeCjkSpaces = removeCjkSpaces && !isTitleLine,
            simplify = { value -> ChineseUtils.toSimplified(context, value) },
        )

    val actualLyrics = currentActualLyrics()
    val suppressAllLyrics = AodMediaLyricPolicy.shouldSuppressNoLyricPlaceholder(
        isTextMode = timeline.isTextMode,
        hasActualLyrics = actualLyrics.isNotEmpty(),
    ) || hidesPureMusicPlaceholder(style)

    val result = ArrayList<StandbyPreparedLine>(timeline.lines.size + 1)
    var mappedCurrentIndex = -1

    if (!suppressAllLyrics) {
        timeline.lines.forEachIndexed { index, line ->
            val metadata = line.metadata
            val isTitle = metadata?.getBoolean(SongPreprocessor.KEY_TITLE_LINE) == true
            val isInterlude = metadata?.getBoolean(LyricMetadataKeys.INSTRUMENTAL) == true ||
                LyriconDataBridge.isInterludeIndicatorText(line.text)
            val isOverlapping = metadata?.getBoolean(LyricMetadataKeys.OVERLAPPING_LYRICS_GROUP) == true
            val mainText = line.text?.trim().orEmpty()
            val mainAlignedRight = line.isAlignedRight
            val backingAlignedRight = metadata?.getBoolean(
                LyricMetadataKeys.CONCURRENT_SECONDARY_ALIGNED_RIGHT,
                mainAlignedRight,
            ) ?: mainAlignedRight
            val primaryBacking = if (isOverlapping) {
                metadata.getString(LyricMetadataKeys.OVERLAPPING_PRIMARY_BACKING)
            } else {
                line.secondary
            }
            val primaryBackingTranslation = if (isOverlapping) {
                metadata.getString(LyricMetadataKeys.OVERLAPPING_PRIMARY_BACKING_TRANSLATION)
            } else {
                metadata?.getString(LyricMetadataKeys.BACKGROUND_VOCALS_TRANSLATION)
            }
            val overlappingMain = if (isOverlapping) line.secondary else null
            val overlappingTranslation = if (isOverlapping) {
                metadata.getString(LyricMetadataKeys.OVERLAPPING_SECONDARY_TRANSLATION)
            } else {
                null
            }
            val overlappingBacking = if (isOverlapping) {
                metadata.getString(LyricMetadataKeys.OVERLAPPING_SECONDARY_BACKING)
            } else {
                null
            }
            val overlappingBackingTranslation = if (isOverlapping) {
                metadata.getString(LyricMetadataKeys.OVERLAPPING_SECONDARY_BACKING_TRANSLATION)
            } else {
                null
            }
            val content = AodMediaLyricPolicy.assembleContent(
                main = displayText(mainText, isTitle),
                translation = displayText(line.translation, isTitle),
                backing = displayText(primaryBacking, isTitle),
                backingTranslation = displayText(primaryBackingTranslation, isTitle),
                roma = line.roma,
                overlappingMain = displayText(overlappingMain, isTitle),
                overlappingTranslation = displayText(overlappingTranslation, isTitle),
                overlappingBacking = displayText(overlappingBacking, isTitle),
                overlappingBackingTranslation = displayText(overlappingBackingTranslation, isTitle),
                next = null,
                showNext = false,
                mainAlignedRight = mainAlignedRight,
                backingAlignedRight = mainAlignedRight,
                overlappingAlignedRight = backingAlignedRight,
                overlappingBackingAlignedRight = backingAlignedRight,
                mainGroupVocals = metadata?.getBoolean(LyricMetadataKeys.GROUP_VOCALS) == true,
                duetLyrics = style.duetLyrics,
                centerNonDuetSong = false,
                centerGroupVocals = style.centerGroupVocals,
                translationDisplayMode = style.translationDisplayMode,
                translationFallback = style.translationFallback,
                defaultNonDuetAlignment = AodLyricAlignment.LEFT,
            )
            if (content.main.isNotBlank()) {
                if (index == timeline.currentIndex) {
                    mappedCurrentIndex = result.size
                }
                result += StandbyPreparedLine(
                    sourceLine = line,
                    content = content,
                    isInterlude = isInterlude,
                    isNextSongPreview = false,
                )
            }
        }
    }

    if (style.nextSongPreview && !playerPackageName.isNullOrBlank()) {
        val mediaInfo = MediaMetadataHelper.getMediaInfo(context, playerPackageName, HookLogger)
        val duration = LyriconDataBridge.currentSong?.duration?.takeIf { it > 0L }
            ?: mediaInfo.duration
        val position = LyriconDataBridge.estimatedPosition()
            ?: LyriconDataBridge.currentPosition
        val shouldPreview = AodMediaLyricPolicy.shouldShowNextSongPreview(
            enabled = true,
            positionMs = position,
            durationMs = duration,
            hasActualLyrics = actualLyrics.isNotEmpty() && !hidesPureMusicPlaceholder(style),
            lastLyricStartMs = actualLyrics.maxOfOrNull { it.begin } ?: -1L,
        )
        if (shouldPreview) {
            val nextSong = MediaMetadataHelper.getNextMediaInfo(
                context = context,
                packageName = playerPackageName,
                current = mediaInfo,
            )
            val preview = AodMediaLyricPolicy.formatNextSongPreview(
                title = nextSong.title,
                artist = nextSong.artist,
            )
            if (preview.isNotBlank()) {
                val previewContent = AodLyricContent(
                    main = "",
                    translation = "",
                    backing = "",
                    backingTranslation = "",
                    overlappingMain = "",
                    overlappingTranslation = "",
                    overlappingBacking = "",
                    overlappingBackingTranslation = "",
                    next = preview,
                    mainAlignment = AodLyricAlignment.LEFT,
                    backingAlignment = AodLyricAlignment.LEFT,
                    overlappingAlignment = AodLyricAlignment.LEFT,
                    overlappingBackingAlignment = AodLyricAlignment.LEFT,
                    nextAlignment = AodMediaLyricPolicy.nextSongPreviewAlignment(
                        style.nextSongPreviewPosition
                    ),
                )
                result += StandbyPreparedLine(
                    sourceLine = null,
                    content = previewContent,
                    isInterlude = false,
                    isNextSongPreview = true,
                )
            }
        }
    }

    return result to mappedCurrentIndex
}
