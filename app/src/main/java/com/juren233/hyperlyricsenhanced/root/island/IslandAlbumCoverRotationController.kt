package com.juren233.hyperlyricsenhanced.root.island

import android.animation.ValueAnimator
import android.os.Handler
import android.os.Looper
import android.view.View
import android.view.ViewTreeObserver
import android.view.animation.LinearInterpolator
import android.widget.ImageView
import com.juren233.hyperlyricsenhanced.BuildConfig
import com.juren233.hyperlyricsenhanced.root.utils.HookLogger
import java.lang.ref.WeakReference
import java.util.WeakHashMap

internal data class IslandCoverPivot(
    val x: Float,
    val y: Float,
)

internal object IslandAlbumCoverRotationGeometry {
    fun centeredPivot(width: Int, height: Int): IslandCoverPivot? {
        if (width <= 0 || height <= 0) return null
        return IslandCoverPivot(width / 2f, height / 2f)
    }
}

internal object IslandAlbumCoverRotationController {
    private const val TAG = "IslandAlbumCoverRotation"
    private const val ROTATION_DURATION_MS = 20_000L

    private val mainHandler = Handler(Looper.getMainLooper())
    private val views = WeakHashMap<ImageView, ViewState>()
    private var sharedAnimator: ValueAnimator? = null
    private var sharedAngleDeg = 0f
    private var phaseBaseAngleDeg = 0f
    private var hiddenFrames = 0L

    @Volatile
    private var playbackActive = true

    @Volatile
    private var screenInteractive = true

    internal val isScreenInteractiveForTest: Boolean
        get() = screenInteractive

    internal val sharedAngleDegForTest: Float
        get() = sharedAngleDeg

    internal val sharedAnimatorForTest: ValueAnimator?
        get() = sharedAnimator

    internal fun shouldRunAnimator(
        playbackActive: Boolean,
        screenInteractive: Boolean,
        attachedToWindow: Boolean,
        shown: Boolean,
    ): Boolean = playbackActive && screenInteractive && attachedToWindow && shown

    private val attachStateListener = object : View.OnAttachStateChangeListener {
        override fun onViewAttachedToWindow(view: View) {
            val imageView = view as? ImageView ?: return
            if (!views.containsKey(imageView)) return
            syncViewAngle(imageView)
            syncSharedAnimatorState()
        }

        override fun onViewDetachedFromWindow(view: View) {
            val imageView = view as? ImageView ?: return
            val state = views[imageView] ?: return
            unwatchForVisible(imageView, state)
            imageView.rotation = 0f
            syncSharedAnimatorState(detachingView = imageView)
        }
    }

    private val layoutChangeListener = View.OnLayoutChangeListener { view, _, _, _, _, _, _, _, _ ->
        val imageView = view as? ImageView ?: return@OnLayoutChangeListener
        if (!views.containsKey(imageView)) return@OnLayoutChangeListener
        syncViewAngle(imageView)
        syncSharedAnimatorState()
    }

    fun attach(view: ImageView) {
        runOnMain {
            if (!views.containsKey(view)) {
                view.addOnAttachStateChangeListener(attachStateListener)
                view.addOnLayoutChangeListener(layoutChangeListener)
                views[view] = ViewState()
            }
            syncViewAngle(view)
            syncSharedAnimatorState()
        }
    }

    fun detach(view: ImageView) {
        runOnMain {
            val state = views.remove(view) ?: return@runOnMain
            view.removeOnAttachStateChangeListener(attachStateListener)
            view.removeOnLayoutChangeListener(layoutChangeListener)
            unwatchForVisible(view, state)
            view.rotation = 0f
            if (views.isEmpty()) {
                cancelSharedAnimator(resetAngle = true)
            } else {
                syncSharedAnimatorState()
            }
        }
    }

    fun syncViewAngle(view: ImageView) {
        ensureCenteredPivot(view)
        if (view.rotation != sharedAngleDeg) {
            view.rotation = sharedAngleDeg
        }
    }

    fun setPlaybackActive(active: Boolean) {
        if (playbackActive == active) return
        playbackActive = active
        runOnMain { syncSharedAnimatorState() }
    }

    /** 接入屏幕亮灭状态：息屏自动暂停共享动画（保留相位），亮屏无缝续转。 */
    fun setScreenInteractive(interactive: Boolean) {
        if (screenInteractive == interactive) return
        screenInteractive = interactive
        runOnMain { syncSharedAnimatorState() }
    }

    fun cleanup() {
        runOnMain {
            views.toList().forEach { (view, state) ->
                view.removeOnAttachStateChangeListener(attachStateListener)
                view.removeOnLayoutChangeListener(layoutChangeListener)
                unwatchForVisible(view, state)
                view.rotation = 0f
            }
            views.clear()
            cancelSharedAnimator(resetAngle = true)
        }
    }

    private fun hasAnyRunnableView(): Boolean {
        if (!playbackActive || !screenInteractive) return false
        return views.keys.any { it.isAttachedToWindow && it.isShown }
    }

    private fun applySharedAngleToVisibleViews() {
        views.keys.forEach { view ->
            if (view.isAttachedToWindow && view.isShown) {
                syncViewAngle(view)
            }
        }
    }

    private fun syncSharedAnimatorState(detachingView: ImageView? = null) {
        var anyRunnable = false
        views.toList().forEach { (view, state) ->
            val attached = view !== detachingView && view.isAttachedToWindow
            val shown = view.isShown
            val canRun = shouldRunAnimator(
                playbackActive = playbackActive,
                screenInteractive = screenInteractive,
                attachedToWindow = attached,
                shown = shown,
            )
            if (canRun) {
                anyRunnable = true
                unwatchForVisible(view, state)
                syncViewAngle(view)
            } else if (playbackActive && screenInteractive && attached && !shown) {
                watchForVisible(view, state)
            } else {
                unwatchForVisible(view, state)
            }
        }
        if (!anyRunnable) {
            sharedAnimator?.takeIf { it.isStarted && !it.isPaused }?.pause()
            return
        }
        startOrResumeSharedAnimator()
    }

    private fun watchForVisible(view: ImageView, state: ViewState) {
        if (state.preDrawListener != null) return
        val vto = view.viewTreeObserver
        if (!vto.isAlive) return
        val viewRef = WeakReference(view)
        val listener = object : ViewTreeObserver.OnPreDrawListener {
            override fun onPreDraw(): Boolean {
                val currentView = viewRef.get() ?: return true
                val currentState = views[currentView]
                if (currentState == null || currentState.preDrawListener !== this) {
                    val observer = currentView.viewTreeObserver
                    if (observer.isAlive) observer.removeOnPreDrawListener(this)
                    return true
                }
                if (!playbackActive || !screenInteractive || !currentView.isAttachedToWindow) {
                    unwatchForVisible(currentView, currentState)
                    return true
                }
                if (currentView.isShown) {
                    unwatchForVisible(currentView, currentState)
                    syncViewAngle(currentView)
                    syncSharedAnimatorState()
                }
                return true
            }
        }
        state.preDrawListener = listener
        vto.addOnPreDrawListener(listener)
    }

    private fun unwatchForVisible(view: ImageView, state: ViewState) {
        val listener = state.preDrawListener ?: return
        state.preDrawListener = null
        val vto = view.viewTreeObserver
        if (vto.isAlive) {
            vto.removeOnPreDrawListener(listener)
        }
    }

    private fun startOrResumeSharedAnimator() {
        if (!hasAnyRunnableView()) return
        val existing = sharedAnimator
        if (existing != null) {
            if (existing.isPaused) {
                applySharedAngleToVisibleViews()
                existing.resume()
            } else if (!existing.isStarted) {
                phaseBaseAngleDeg = sharedAngleDeg
                existing.start()
            }
            return
        }

        phaseBaseAngleDeg = sharedAngleDeg
        sharedAnimator = ValueAnimator.ofFloat(0f, 360f).apply {
            duration = ROTATION_DURATION_MS
            interpolator = LinearInterpolator()
            repeatCount = ValueAnimator.INFINITE
            repeatMode = ValueAnimator.RESTART
            // 仅在播放、亮屏且至少一个受管视图可见时运行单一共享动画；
            // 所有实岛与过渡假岛视图共享同一相位角，绝不回跳 0°。
            addUpdateListener { animation ->
                if (!hasAnyRunnableView()) {
                    hiddenFrames += 1
                    if (BuildConfig.DEBUG && hiddenFrames == 1L) {
                        HookLogger.d(
                            TAG,
                            "旋转封面不可见或息屏，暂停共享动画: angle=$sharedAngleDeg, " +
                                "views=${views.size}, interactive=$screenInteractive",
                        )
                    }
                    syncSharedAnimatorState()
                    return@addUpdateListener
                }
                val delta = animation.animatedValue as Float
                sharedAngleDeg = normalizeAngle(phaseBaseAngleDeg + delta)
                hiddenFrames = 0
                applySharedAngleToVisibleViews()
            }
            start()
        }
    }

    private fun cancelSharedAnimator(resetAngle: Boolean) {
        sharedAnimator?.cancel()
        sharedAnimator = null
        hiddenFrames = 0
        if (resetAngle) {
            sharedAngleDeg = 0f
            phaseBaseAngleDeg = 0f
        }
    }

    private fun normalizeAngle(angle: Float): Float {
        val modded = angle % 360f
        return if (modded < 0f) modded + 360f else modded
    }

    internal fun setSharedAngleForTest(angle: Float) {
        val normalized = normalizeAngle(angle)
        sharedAngleDeg = normalized
        val animator = sharedAnimator
        val currentDelta = (animator?.animatedValue as? Float) ?: 0f
        phaseBaseAngleDeg = normalizeAngle(normalized - currentDelta)
    }

    private fun ensureCenteredPivot(view: ImageView) {
        val width = view.width
        val height = view.height
        val pivot = IslandAlbumCoverRotationGeometry.centeredPivot(width, height) ?: return
        if (view.pivotX == pivot.x && view.pivotY == pivot.y) return
        view.pivotX = pivot.x
        view.pivotY = pivot.y
        if (BuildConfig.DEBUG) {
            HookLogger.d(
                TAG,
                "旋转封面锚点已校正: view=${System.identityHashCode(view)}, " +
                    "pivot=${pivot.x}x${pivot.y}, size=${width}x${height}",
            )
        }
    }

    private fun runOnMain(block: () -> Unit) {
        if (Looper.myLooper() == Looper.getMainLooper()) {
            block()
        } else {
            mainHandler.post(block)
        }
    }

    private data class ViewState(
        var preDrawListener: ViewTreeObserver.OnPreDrawListener? = null,
    )
}
