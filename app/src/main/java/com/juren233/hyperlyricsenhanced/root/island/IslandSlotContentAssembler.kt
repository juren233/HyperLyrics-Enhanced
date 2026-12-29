package com.juren233.hyperlyricsenhanced.root.island

import android.content.Context
import android.content.SharedPreferences
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.Typeface
import android.text.TextPaint
import android.util.TypedValue
import android.view.View
import android.view.ViewGroup
import com.juren233.hyperlyricsenhanced.BuildConfig
import com.juren233.hyperlyricsenhanced.root.utils.AppleMetadataFlowDiagnostics
import com.juren233.hyperlyricsenhanced.common.RootConstants
import com.juren233.hyperlyricsenhanced.common.IslandLyricPosition
import com.juren233.hyperlyricsenhanced.common.lyric.LyricDisplayTextPolicy
import com.juren233.hyperlyricsenhanced.common.lyric.LyricMetadataKeys
import com.juren233.hyperlyricsenhanced.common.lyric.RichLyricLineSplitter
import com.juren233.hyperlyricsenhanced.online.utils.ChineseUtils
import com.juren233.hyperlyricsenhanced.common.media.MediaMetadataHelper
import com.juren233.hyperlyricsenhanced.lyric.model.LyricWord
import com.juren233.hyperlyricsenhanced.lyric.model.RichLyricLine
import com.juren233.hyperlyricsenhanced.lyric.model.lyricMetadataOf
import com.juren233.hyperlyricsenhanced.lyric.model.interfaces.IRichLyricLine
import com.juren233.hyperlyricsenhanced.lyric.view.METADATA_NEXT_LINE_PREVIEW
import com.juren233.hyperlyricsenhanced.lyric.view.METADATA_NEXT_LINE_PREVIEW_ALIGNED_RIGHT
import com.juren233.hyperlyricsenhanced.lyric.view.METADATA_NEXT_LINE_PREVIEW_CENTERED
import com.juren233.hyperlyricsenhanced.lyric.view.METADATA_NEXT_LINE_RIGHT_TEXT
import com.juren233.hyperlyricsenhanced.lyric.view.METADATA_STATIC_CONTENT
import com.juren233.hyperlyricsenhanced.lyric.view.RichLyricLineView
import com.juren233.hyperlyricsenhanced.lyric.view.SpaceGateRichLyricLineView
import com.juren233.hyperlyricsenhanced.lyric.view.line.MixedTypefaceText
import com.juren233.hyperlyricsenhanced.root.island.view.MaxWidthFrameLayout
import com.juren233.hyperlyricsenhanced.lyric.view.LyricViewStyle
import com.juren233.hyperlyricsenhanced.lyric.view.isTitleLine
import com.juren233.hyperlyricsenhanced.lyric.view.yoyo.scaleDurations
import com.juren233.hyperlyricsenhanced.lyric.view.yoyo.YoYoPresets
import com.juren233.hyperlyricsenhanced.lyric.view.yoyo.animateEntrance
import com.juren233.hyperlyricsenhanced.lyric.view.yoyo.animateUpdate
import com.juren233.hyperlyricsenhanced.provider.OfficialProviderCatalog
import com.juren233.hyperlyricsenhanced.root.LyriconDataBridge
import com.juren233.hyperlyricsenhanced.root.SystemUiEnhancementGate
import com.juren233.hyperlyricsenhanced.root.utils.CoverColorHelper
import com.juren233.hyperlyricsenhanced.root.utils.CoverColorDiagnostics
import com.juren233.hyperlyricsenhanced.root.utils.FontHelper
import com.juren233.hyperlyricsenhanced.root.utils.IslandSystemFontWeight
import com.juren233.hyperlyricsenhanced.root.utils.HookLogger
import com.juren233.hyperlyricsenhanced.root.utils.LyricStyleHelper
import com.juren233.hyperlyricsenhanced.root.utils.TranslationHelper
import java.io.File
import java.util.Collections
import java.util.WeakHashMap

internal object IslandSlotContentAssembler {
    private data class SplitFontKey(
        val weight: Int,
        val weightMode: Int,
        val systemWeight: IslandSystemFontWeight.State?,
        val textSizeSp: Int,
        val italic: Boolean,
        val customPath: String,
        val customModified: Long,
        val customLength: Long,
        val narrowLatin: Boolean,
    )

    private data class SplitFonts(
        val key: SplitFontKey,
        val base: Typeface,
        val narrow: Typeface?,
    )

    private data class SplitMeasureKey(
        val fontKey: SplitFontKey,
        val textSizePx: Float,
    )

    /** 分离模式测宽环境：Paint 持有原生资源，Rect 供 getTextBounds 反复写入，按字体+字号复用。 */
    private class SplitMeasureEnv(val paint: TextPaint, val bounds: Rect)

    private var splitFontCache: SplitFonts? = null
    private var splitMeasureEnvCache: Pair<SplitMeasureKey, SplitMeasureEnv>? = null

    private val lastContentSignatures = WeakHashMap<View, String>()
    // 下首预览已写入内容的槽位。预览期间常规内容（含 force 刷新、形态提交、动画落地）
    // 一律不得覆盖它；按 View 记录，避免预览登记表按宿主 key 查找时因宿主身份不一致而漏拦。
    private val nextSongPreviewContentViews =
        Collections.newSetFromMap(WeakHashMap<View, Boolean>())
    private val lastStyleSignatures = WeakHashMap<View, String>()
    // Keep the applied value across global invalidations so equal refreshes do not rebind style.
    private val lastAppliedStyles = WeakHashMap<View, LyricViewStyle>()
    private val statusBarColorViews = WeakHashMap<View, Unit>()
    private val statusBarColorLayoutListener = View.OnLayoutChangeListener { view, _, _, _, _, _, _, _, _ ->
        refreshStatusBarColor(view)
    }
    private val statusBarColorAttachListener = object : View.OnAttachStateChangeListener {
        override fun onViewAttachedToWindow(view: View) {
            refreshStatusBarColor(view)
        }
        override fun onViewDetachedFromWindow(view: View) = Unit
    }
    // Keep this across global refreshes so delayed fallback lyrics can detect the prior placeholder state.
    internal val lastLyricAvailability = WeakHashMap<View, LyricAvailability>()

    internal data class LyricAvailability(
        val songVersion: Int,
        val hasLyrics: Boolean
    )

    internal data class LyricDisplayOptions(
        val displayMode: Int = RootConstants.DEFAULT_HOOK_TRANSLATION_PRONUNCIATION_DISPLAY,
        val fallback: Boolean = RootConstants.DEFAULT_HOOK_TRANSLATION_PRONUNCIATION_FALLBACK,
        val hideSecondaryContent: Boolean = false,
        val showTranslation: Boolean = false,
        val showRoma: Boolean = false
    )

    /** 结构比较替代每帧 joinToString：只分配一个短生命周期对象。 */
    private data class LyricTransitionKey(
        val continuous: Boolean,
        val version: Int,
        val lineSignature: Int,
        val styleSignature: String,
        val title: String,
        val artist: String,
        val album: String,
    )

    fun invalidate(view: View? = null) {
        if (view == null) {
            synchronized(lastContentSignatures) { lastContentSignatures.clear() }
            synchronized(lastStyleSignatures) { lastStyleSignatures.clear() }
            return
        }
        synchronized(lastContentSignatures) { lastContentSignatures.remove(view) }
        synchronized(lastStyleSignatures) { lastStyleSignatures.remove(view) }
        synchronized(lastAppliedStyles) { lastAppliedStyles.remove(view) }
        IslandSeparatedLyricTransition.forget(view)
        followStatusBarColor(view, false)
        synchronized(lastLyricAvailability) { lastLyricAvailability.remove(view) }
    }

    internal fun isNextSongPreviewContent(view: View): Boolean =
        synchronized(nextSongPreviewContentViews) { nextSongPreviewContentViews.contains(view) }

    internal fun hasAnyNextSongPreviewContent(): Boolean =
        synchronized(nextSongPreviewContentViews) { nextSongPreviewContentViews.isNotEmpty() }

    private fun markNextSongPreviewContent(view: View) {
        synchronized(nextSongPreviewContentViews) { nextSongPreviewContentViews.add(view) }
    }

    /** 预览结束/失败时释放标记；返回是否真的释放了内容归属。 */
    internal fun clearNextSongPreviewContent(views: Collection<View?>): Boolean {
        synchronized(nextSongPreviewContentViews) {
            var removed = false
            views.forEach { view ->
                if (view != null && nextSongPreviewContentViews.remove(view)) removed = true
            }
            return removed
        }
    }

    internal fun clearAllNextSongPreviewContent() {
        synchronized(nextSongPreviewContentViews) { nextSongPreviewContentViews.clear() }
    }

    /** 同一宿主另一槽是否仍持有预览内容；有成对形态提交时必须跳过，避免动画遮住预览。 */
    private fun hasNextSongPreviewContentInHost(view: View): Boolean {
        if (synchronized(nextSongPreviewContentViews) { nextSongPreviewContentViews.isEmpty() }) {
            return false
        }
        var parent = view.parent as? ViewGroup
        while (parent != null) {
            val left = parent.findViewWithTag<View>(IslandProbeUtils.LEFT_TEST_VIEW_TAG)
            val right = parent.findViewWithTag<View>(IslandProbeUtils.RIGHT_TEST_VIEW_TAG)
            if (left != null && right != null) {
                return isNextSongPreviewContent(left) || isNextSongPreviewContent(right)
            }
            parent = parent.parent as? ViewGroup
        }
        return false
    }

    private fun previewBlockCaller(): String =
        Throwable().stackTrace.drop(2).take(4).joinToString(" <- ") {
            "${it.className.substringAfterLast('.')}.${it.methodName}:${it.lineNumber}"
        }

    fun configureView(
        view: View,
        prefs: SharedPreferences,
        config: IslandSlotRuntimeConfig,
        mode: Int,
        mediaInfo: MediaMetadataHelper.MediaInfo = currentMediaInfo(view.context),
        force: Boolean = false
    ) {
        followStatusBarColor(view, config.statusBarTextColorEnabled)
        val statusBarColor = if (config.statusBarTextColorEnabled) {
            IslandStatusBarColorMonitor.colorFor(view)
        } else null
        applyDynamicDisplayOptions(view, prefs, config)
        val lyricSong = LyriconDataBridge.currentSong
        val lyricTitle = lyricSong?.name?.takeIf { it.isNotBlank() }
            ?: LyriconDataBridge.currentSongName?.takeIf { it.isNotBlank() }
        val lyricArtist = lyricSong?.artist?.takeIf { it.isNotBlank() }
        val mediaColorKey = CoverColorHelper.updateMediaSession(
            packageName = LyriconDataBridge.currentLyricPackageName.orEmpty(),
            title = mediaInfo.title,
            artist = mediaInfo.artist,
            album = mediaInfo.album,
            stableTitle = lyricTitle,
            stableArtist = lyricArtist,
            diagnosticSource = "island_text"
        )
        val artworkRejectedForTitleMismatch = mediaInfo.albumArt != null &&
            shouldRejectArtworkForTitleMismatch(
                lyricTitle = lyricTitle,
                mediaTitle = mediaInfo.title,
                lyricArtist = lyricArtist,
                mediaArtist = mediaInfo.artist,
                mediaAlbum = mediaInfo.album
            )
        val albumBitmap = mediaInfo.albumArt.takeUnless {
            artworkRejectedForTitleMismatch
        }
        val artworkContentKey = albumBitmap?.let(CoverColorHelper::artworkContentKey) ?: 0
        val signature = buildStyleCacheSignature(
            styleSignature = config.styleSignature,
            mode = mode,
            mediaColorKey = mediaColorKey,
            artworkContentKey = artworkContentKey,
            statusBarTextColor = statusBarColor,
        )

        val previousSignature = lastStyleSignatures[view]
        val diagnosticInput = if (BuildConfig.DEBUG) {
            CoverColorDiagnostics.StyleInput(
                force = force,
                mode = mode,
                songVersion = LyriconDataBridge.versionCounter.get(),
                lyricSongId = lyricSong?.id,
                lyricTitle = lyricTitle,
                lyricArtist = lyricArtist,
                packageName = LyriconDataBridge.currentLyricPackageName.orEmpty(),
                mediaTitle = mediaInfo.title,
                mediaArtist = mediaInfo.artist,
                mediaAlbum = mediaInfo.album,
                mediaKey = mediaColorKey,
                artworkState = when {
                    mediaInfo.albumArt == null -> "missing"
                    artworkRejectedForTitleMismatch -> "rejected_title_mismatch"
                    else -> "accepted"
                },
                artworkDescription = mediaInfo.albumArt?.let { artwork ->
                    "size=${artwork.width}x${artwork.height},generation=${artwork.generationId}," +
                        "identity=${System.identityHashCode(artwork).toUInt().toString(16)}," +
                        "acceptedContent=${artworkContentKey.toUInt().toString(16)}," +
                        "recycled=${artwork.isRecycled},source=${mediaInfo.artworkSource}"
                } ?: "none",
                signature = signature,
                previousSignature = previousSignature
            )
        } else {
            null
        }

        if (!force && previousSignature == signature) {
            diagnosticInput?.let { CoverColorDiagnostics.logStyleUnchanged(view, it) }
            return
        }
        val buildResult = LyricStyleHelper.buildStyleWithDiagnostics(
            prefs = prefs,
            res = view.resources,
            mode = mode,
            albumBitmap = albumBitmap,
            mediaColorKey = mediaColorKey,
            statusBarTextColor = statusBarColor ?: android.graphics.Color.WHITE,
        )
        val style = buildResult.style
        val styleChanged = synchronized(lastAppliedStyles) {
            lastAppliedStyles[view] != style
        }
        if (styleChanged) {
            when (view) {
                is RichLyricLineView -> {
                    view.setStyle(style)
                }
                is SpaceGateRichLyricLineView -> {
                    view.setStyle(style)
                }
            }
            if (BuildConfig.DEBUG && config.systemFontWeight != null) {
                HookLogger.i("IslandFontWeight", "consumed state=${config.systemFontWeight} target=${view.tag} " +
                    "base=${style.primary.typeface.weight} narrow=${style.primary.narrowTypeface?.weight}")
            }
        }
        recordAppliedStyle(view, style)
        IslandCoverSourceLogo.onTintSettings(
            mode = config.appLogoTintMode,
            colors = IslandCoverSourceLogo.ownColorsFor(
                mode = config.appLogoTintMode,
                res = view.resources,
                albumBitmap = albumBitmap,
                mediaColorKey = mediaColorKey,
                customColor = config.appLogoCustomColor,
            ),
        )
        lastStyleSignatures[view] = signature
        diagnosticInput?.let { input ->
            if (styleChanged) {
                CoverColorDiagnostics.logStyleApplied(view, input, buildResult.colorResolution)
            } else {
                CoverColorDiagnostics.logStyleUnchanged(view, input)
            }
        }
    }

    /** Native tint animation updates colors only, preserving lyric progress and layout. */
    fun refreshStatusBarColors() {
        statusBarColorViews.keys.toList().forEach(::refreshStatusBarColor)
    }

    private fun followStatusBarColor(view: View, enabled: Boolean) {
        if (enabled) {
            if (statusBarColorViews.put(view, Unit) == null) {
                view.addOnLayoutChangeListener(statusBarColorLayoutListener)
                view.addOnAttachStateChangeListener(statusBarColorAttachListener)
            }
        } else if (statusBarColorViews.remove(view) != null) {
            view.removeOnLayoutChangeListener(statusBarColorLayoutListener)
            view.removeOnAttachStateChangeListener(statusBarColorAttachListener)
        }
    }

    private fun refreshStatusBarColor(view: View) {
        if (!view.isAttachedToWindow || !statusBarColorViews.containsKey(view)) return
        if (synchronized(lastAppliedStyles) { lastAppliedStyles[view] } == null) return
        applyStatusBarColor(view, IslandStatusBarColorMonitor.colorFor(view))
    }

    /** 状态栏反色时只换颜色：歌词进度和排版保持不动。 */
    internal fun applyStatusBarColor(view: View, color: Int) {
        val previous = synchronized(lastAppliedStyles) { lastAppliedStyles[view] } ?: return
        val style = LyricStyleHelper.withStatusBarTextColor(previous, color)
        if (style == previous) return
        when (view) {
            is RichLyricLineView -> {
                view.main.updateColor(style.primary.color, style.highlight.background, style.highlight.foreground)
                view.secondary.updateColor(style.secondary.color, style.highlight.background, style.highlight.foreground)
            }
            is SpaceGateRichLyricLineView -> {
                view.main.updateColor(style.primary.color, style.highlight.background, style.highlight.foreground)
                view.secondary.updateColor(style.secondary.color, style.highlight.background, style.highlight.foreground)
            }
        }
        recordAppliedStyle(view, style)
        lastStyleSignatures.remove(view)
    }

    /** 记下视图当前生效的歌词样式，封面位「应用 logo」的颜色跟着歌词主色走。 */
    internal fun recordAppliedStyle(view: View, style: LyricViewStyle) {
        synchronized(lastAppliedStyles) { lastAppliedStyles[view] = style }
        IslandCoverSourceLogo.onLyricPrimaryColors(style.primary.color)
    }

    internal fun buildStyleCacheSignature(
        styleSignature: String,
        mode: Int,
        mediaColorKey: String,
        artworkContentKey: Int,
        statusBarTextColor: Int? = null,
    ): String = listOf(
        styleSignature,
        mode,
        mediaColorKey,
        artworkContentKey,
        statusBarTextColor,
    ).joinToString("|")

    private fun normalizeMediaText(value: String): String {
        return value.trim().lowercase().filterNot(Char::isWhitespace)
    }

    internal fun shouldRejectArtworkForTitleMismatch(
        lyricTitle: String?,
        mediaTitle: String,
        lyricArtist: String? = null,
        mediaArtist: String = "",
        mediaAlbum: String = ""
    ): Boolean {
        if (lyricTitle.isNullOrBlank() || mediaTitle.isBlank()) return false
        val normalizedLyricTitle = normalizeMediaText(lyricTitle)
        val normalizedMediaTitle = normalizeMediaText(mediaTitle)
        if (normalizedLyricTitle.contains(normalizedMediaTitle) ||
            normalizedMediaTitle.contains(normalizedLyricTitle)
        ) {
            return false
        }

        // Some players publish the current lyric sentence as MediaSession.title. The
        // stable artist/album metadata still identifies the same track in that case.
        val normalizedLyricArtist = lyricArtist?.let(::normalizeMediaText).orEmpty()
        val normalizedMediaArtist = normalizeMediaText(mediaArtist)
        if (normalizedLyricArtist.isNotEmpty() && normalizedMediaArtist.isNotEmpty() &&
            (normalizedMediaArtist.contains(normalizedLyricArtist) ||
                normalizedLyricArtist.contains(normalizedMediaArtist))
        ) {
            return false
        }
        val normalizedMediaAlbum = normalizeMediaText(mediaAlbum)
        if (normalizedMediaAlbum.isNotEmpty() &&
            (normalizedMediaAlbum.contains(normalizedLyricTitle) ||
                normalizedLyricTitle.contains(normalizedMediaAlbum))
        ) {
            return false
        }
        return true
    }

    /**
     * Applies content to a slot view.
     *
     * @param lineOverride Optional raw lyric line override (translation presentation and
     * display transforms have not yet been applied).
     * @param preparedLine Optional slot-ready line (already presented and split, or a synthetic
     * slot payload such as adjacent translation / minimal interlude); never re-runs translation
     * presentation.
     */
    fun applySlotContent(
        view: View,
        prefs: SharedPreferences,
        config: IslandSlotRuntimeConfig,
        mode: Int,
        lineOverride: IRichLyricLine? = null,
        force: Boolean = false,
        playbackActive: Boolean = true,
        suppressAnimation: Boolean = false,
        mediaInfo: MediaMetadataHelper.MediaInfo = currentMediaInfo(view.context),
        separatedMorphCommit: Boolean = false,
        preparedLine: IRichLyricLine? = null,
    ): Boolean {
        // Cancelling an older YoYo bind can synchronously request native layout. Its
        // reentrant refresh must not interrupt the pair that is being committed now.
        if (IslandContentUpdateCoordinator.deferContent(view)) return false
        if (isNextSongPreviewContent(view)) {
            // 预览内容必须保持到切歌；任何常规/强制刷新都不得改写这个槽。
            if (BuildConfig.DEBUG) {
                HookLogger.i(
                    "IslandSlotContentAssembler",
                    "[NextPreviewGuardDiag] blocked tag=${view.tag} force=$force mode=$mode " +
                        "cached=${lastContentSignatures[view]?.take(24)}, caller=${previewBlockCaller()}"
                )
            }
            return false
        }
        if (IslandSeparatedLyricTransition.isApplying(view) && !separatedMorphCommit) return false
        val isLeft = view.tag == IslandProbeUtils.LEFT_TEST_VIEW_TAG
        val independentSlots = usesIndependentLyricSlots(view, prefs, config)
        val effectiveMode = IslandFullIslandGapPolicy.contentMode(
            mode = mode,
            isLeft = isLeft,
            independentSlots = independentSlots
        )
        // 「歌曲信息」状态（无歌词音乐期间）：左槽与间奏极简一样清空；右槽显示歌名与歌手两行，与歌曲信息槽
        // （模式 5）同一份取值与排版，对齐按「歌曲信息位置」。不走成对形变，避免空白槽参与过渡。
        if (config.songInfoDisplay) {
            IslandSeparatedLyricTransition.cancel(view)
            IslandShortLyricTransition.cancel(view)
            if (isLeft) {
                return applyInterludeMinimalContent(
                    view, prefs, config, effectiveMode, playbackActive, mediaInfo, force
                )
            }
            configureView(view, prefs, config, SONG_INFO_SLOT_MODE, mediaInfo, force)
            applyPlaybackActive(view, playbackActive)
            return applyMetadataContent(
                view, prefs, config, SONG_INFO_SLOT_MODE, force, mediaInfo, suppressAnimation
            )
        }
        // 间奏极简隐藏非指示器槽位（联播时为左槽歌曲信息）；右槽倒计时圆点按「右侧显示」保留，
        // 选了只显示音频律动时一并清空。极简窗口内不走成对形变，避免空白槽参与过渡。
        if (isInterludeMinimalDisplayActive(config)) {
            IslandSeparatedLyricTransition.cancel(view)
            IslandShortLyricTransition.cancel(view)
            if (effectiveMode != 7 || isInterludeDotsHidden(config)) {
                return applyInterludeMinimalContent(
                    view, prefs, config, effectiveMode, playbackActive, mediaInfo, force
                )
            }
            configureView(view, prefs, config, effectiveMode, mediaInfo, force)
            return applyLyricContent(
                view = view,
                prefs = prefs,
                config = config,
                preparedLine = preparedLine,
                rawLineOverride = lineOverride,
                force = force,
                playbackActive = playbackActive,
                suppressAnimation = suppressAnimation
            )
        }
        // 同一宿主另一槽仍是预览内容时，成对形态提交会在落地时把当前歌词画回预览槽。
        val previewContentInHost = hasNextSongPreviewContentInHost(view)
        if (!IslandSeparatedLyricTransition.isApplying(view)) {
            val previewEnabled = isNextLinePreviewEnabled(config)
            if (config.shouldSplitSeparatedLyrics && mode == 7 && !suppressAnimation && !previewContentInHost &&
                (config.lyricAnimationEnabled || previewEnabled)
            ) {
                applyPlaybackActive(view, playbackActive)
                val wholeLine = displayLyricLine(
                    prefs,
                    preparedLine
                        ?: lineOverride?.let { applyTranslationPresentation(it, config) }
                        ?: processedRawLine(prefs, config)
                )
                val key = LyricTransitionKey(
                    continuous = !independentSlots,
                    version = LyriconDataBridge.versionCounter.get(),
                    lineSignature = lineContentSignature(wholeLine),
                    styleSignature = config.styleSignature,
                    title = mediaInfo.title,
                    artist = mediaInfo.artist,
                    album = mediaInfo.album,
                )
                val result = IslandSeparatedLyricTransition.update(
                    view, !independentSlots, key,
                    if (previewEnabled) 220L else (300L * config.switchAnimRateFactor).toLong().coerceAtLeast(1L),
                    wholeLine,
                    incoming = { slot, slotIsLeft ->
                        preparedLine
                            ?: lineOverride?.let { buildSlotLyricLineFromRaw(slot, prefs, config, slotIsLeft, it) }
                            ?: buildSlotLyricLine(slot, prefs, config, slotIsLeft)
                    },
                ) { slot, incoming ->
                    applySlotContent(
                        slot, prefs, config, mode,
                        force = true,
                        playbackActive = playbackActive,
                        suppressAnimation = true,
                        mediaInfo = mediaInfo,
                        separatedMorphCommit = true,
                        preparedLine = incoming,
                    )
                }
                if (result != IslandShortLyricTransition.UpdateResult.NOT_HANDLED) return result.contentChanged
            } else {
                IslandSeparatedLyricTransition.cancel(view)
            }
        }
        if (!IslandShortLyricTransition.isApplying(view)) {
            val previewEnabled = config.isFullIslandMode && isNextLinePreviewEnabled(config)
            val canTransitionRoles = config.isFullIslandMode && (config.shortLyricSongInfo || config.nextLineOnRight) &&
                mode == 7 && !suppressAnimation && !previewContentInHost &&
                (config.lyricAnimationEnabled || previewEnabled) &&
                hasVisibleLyricContent(LyriconDataBridge.currentLyricLine) &&
                !isInterludeIndicatorLine(LyriconDataBridge.currentLyricLine)
            if (canTransitionRoles) {
                applyPlaybackActive(view, playbackActive)
                val resolvedWholeLine = preparedLine
                    ?: lineOverride?.let { applyTranslationPresentation(it, config) }
                val resolvedSlotLine = preparedLine ?: lineOverride?.let {
                    buildSlotLyricLineFromRaw(view, prefs, config, isLeft = false, rawLine = it)
                }
                val key = LyricTransitionKey(
                    continuous = !independentSlots,
                    version = LyriconDataBridge.versionCounter.get(),
                    lineSignature = lineContentSignature(
                        displayLyricLine(prefs, resolvedWholeLine ?: processedRawLine(prefs, config))
                    ),
                    styleSignature = config.styleSignature,
                    title = mediaInfo.title,
                    artist = mediaInfo.artist,
                    album = mediaInfo.album,
                )
                val duration = if (previewEnabled || config.nextLineOnRight) 220L
                    else (300L * config.switchAnimRateFactor).toLong().coerceAtLeast(1L)
                val gapBeforeMorph = IslandGaplessSeam.isActiveSlot(view)
                val transitionResult = IslandShortLyricTransition.update(
                        view, !independentSlots, key, duration,
                        resolvedSlotLine ?: buildSlotLyricLine(view, prefs, config, isLeft = false),
                        allowRightPreviewHandoff = config.nextLineOnRight,
                    ) { slot, forceBind ->
                        applySlotContent(
                            slot, prefs, config, mode,
                            force = forceBind,
                            playbackActive = playbackActive,
                            suppressAnimation = true,
                            mediaInfo = mediaInfo,
                            preparedLine = resolvedSlotLine,
                        )
                        val gapChanged = IslandGaplessSeam.isActiveSlot(slot) != gapBeforeMorph
                        if (slot.main.isRightSide && (config.dynamicWidthEnabled || gapChanged)) {
                            // Native relayout can reenter slot binding; leave the atomic commit first.
                            slot.post { relayoutAfterDeferredContent(slot, config, forceForGapChange = gapChanged) }
                        }
                    }
                if (transitionResult != IslandShortLyricTransition.UpdateResult.NOT_HANDLED) {
                    return transitionResult.contentChanged
                }
            } else {
                IslandShortLyricTransition.cancel(view)
            }
        }
        configureView(view, prefs, config, effectiveMode, mediaInfo, force)
        return if (effectiveMode == 7) {
            applyLyricContent(
                view = view,
                prefs = prefs,
                config = config,
                preparedLine = preparedLine,
                rawLineOverride = lineOverride,
                force = force,
                playbackActive = playbackActive,
                suppressAnimation = suppressAnimation,
            )
        } else {
            applyPlaybackActive(view, playbackActive)
            applyMetadataContent(view, prefs, config, effectiveMode, force, mediaInfo, suppressAnimation)
        }
    }

    fun applyLyricLineContent(
        view: View,
        prefs: SharedPreferences,
        config: IslandSlotRuntimeConfig,
        lineOverride: IRichLyricLine? = null,
        playbackActive: Boolean = true,
        preparedLine: IRichLyricLine? = null,
    ): Boolean {
        if (IslandContentUpdateCoordinator.deferContent(view)) return false
        // 「歌曲信息」状态下两个槽都由 applySlotContent 的专用分支决定内容，换句不得直写歌词。
        if (config.songInfoDisplay) {
            return applySlotContent(
                view = view,
                prefs = prefs,
                config = config,
                mode = config.modeForTag(view.tag as? String ?: return false),
                lineOverride = lineOverride,
                playbackActive = playbackActive,
                preparedLine = preparedLine,
            )
        }
        // Line-only updates must also enter/leave the temporary metadata slot and
        // restore its lyric style; a full metadata refresh is not required at a gap boundary.
        if (config.usesBothLyricSlots) {
            return applySlotContent(
                view = view,
                prefs = prefs,
                config = config,
                mode = 7,
                lineOverride = lineOverride,
                playbackActive = playbackActive,
                preparedLine = preparedLine,
            )
        }
        applyDynamicDisplayOptions(view, prefs, config)
        return applyLyricContent(
            view = view,
            prefs = prefs,
            config = config,
            preparedLine = preparedLine,
            rawLineOverride = lineOverride,
            force = false,
            playbackActive = playbackActive,
            suppressAnimation = false
        )
    }

    private val staticContentMetadata = lyricMetadataOf(METADATA_STATIC_CONTENT to "true")

    fun applyFullNextSongPreviewContent(
        view: View,
        prefs: SharedPreferences,
        config: IslandSlotRuntimeConfig,
        isLeft: Boolean,
        nextSong: MediaMetadataHelper.MediaInfo,
        label: String,
        playbackActive: Boolean = true
    ): Boolean {
        val line = if (isLeft) {
            RichLyricLine(metadata = staticContentMetadata, text = label, words = emptyList())
        } else {
            RichLyricLine(
                metadata = staticContentMetadata,
                text = nextSong.title,
                words = emptyList(),
                secondary = nextSong.artist,
                secondaryWords = emptyList()
            )
        }
        return applyNextSongPreviewLine(
            view = view,
            prefs = prefs,
            config = config,
            line = line,
            signaturePrefix = "next-song-full",
            signatureParts = listOf(isLeft, nextSong.title, nextSong.artist),
            marquee = !isLeft,
            playbackActive = playbackActive
        )
    }

    fun applyHalfNextSongPreviewContent(
        view: View,
        prefs: SharedPreferences,
        config: IslandSlotRuntimeConfig,
        nextSong: MediaMetadataHelper.MediaInfo,
        label: String,
        playbackActive: Boolean = true
    ): Boolean {
        val line = buildHalfNextSongPreviewLine(
            title = nextSong.title,
            artist = nextSong.artist,
            label = label,
            weight = config.nextSongPreviewWeight
        )
        return applyNextSongPreviewLine(
            view = view,
            prefs = prefs,
            config = config,
            line = line,
            signaturePrefix = "next-song-half",
            signatureParts = listOf(
                nextSong.title,
                nextSong.artist,
                config.nextSongPreviewWeight
            ),
            marquee = true,
            playbackActive = playbackActive
        )
    }

    internal fun buildHalfNextSongPreviewLine(
        title: String,
        artist: String,
        label: String,
        weight: Int
    ): RichLyricLine {
        val songInfo = NextSongPreviewPolicy.formatSongInfo(title, artist)
        return if (weight == RootConstants.ISLAND_NEXT_SONG_PREVIEW_WEIGHT_BOTTOM) {
            RichLyricLine(
                metadata = staticContentMetadata,
                text = label,
                words = emptyList(),
                secondary = songInfo,
                secondaryWords = emptyList()
            )
        } else {
            RichLyricLine(
                metadata = staticContentMetadata,
                text = songInfo,
                words = emptyList(),
                secondary = label,
                secondaryWords = emptyList()
            )
        }
    }

    /**
     * A content animation writes the target signature before its fade-out
     * callback writes the target line. A second layout/width pass can therefore
     * observe the old View line while the target signature is already pending.
     * The signature is the authoritative queued-content marker in that window.
     */
    internal fun shouldSkipContentRefresh(
        force: Boolean,
        lastSignature: String?,
        targetSignature: String,
        viewContentLost: Boolean = false,
    ): Boolean = !force && !viewContentLost && lastSignature == targetSignature

    private fun applyNextSongPreviewLine(
        view: View,
        prefs: SharedPreferences,
        config: IslandSlotRuntimeConfig,
        line: RichLyricLine,
        signaturePrefix: String,
        signatureParts: List<Any>,
        marquee: Boolean,
        playbackActive: Boolean
    ): Boolean {
        if (IslandContentUpdateCoordinator.deferContent(view)) return false
        val signature = listOf(
            signaturePrefix,
            *signatureParts.toTypedArray(),
            config.styleSignature
        ).joinToString("|")
        val contentChanged = hasViewLineContentChanged(view, line)
        val viewContentLost = isLyricViewContentLost(view, line)
        // 预览内容没变时保持原样：不取消转场、不重配样式，避免每次进度回调都重建样式签名。
        if (isNextSongPreviewContent(view) &&
            lastContentSignatures[view] == signature &&
            !viewContentLost
        ) {
            return false
        }
        IslandShortLyricTransition.cancel(view)
        IslandSeparatedLyricTransition.cancel(view)
        IslandSeparatedLyricTransition.contentApplied(view, null)
        configureView(view, prefs, config, mode = 5)
        markNextSongPreviewContent(view)
        if (shouldSkipContentRefresh(false, lastContentSignatures[view], signature, viewContentLost)) return false

        applyContentUpdate(view, config, contentChanged = contentChanged) { target ->
            val isLeft = view.tag == IslandProbeUtils.LEFT_TEST_VIEW_TAG
            applyLineCentering(target, config.centerLyric(isLeft))
            applyLineRightAlignment(target, config.rightAlignLyric(isLeft))
            when (target) {
                is RichLyricLineView -> {
                    target.line = line
                    target.setPlaybackActive(playbackActive)
                    if (marquee) applyMetadataMarquee(target, config, force = true)
                    else clearMetadataMarqueeSync(target)
                }
                is SpaceGateRichLyricLineView -> {
                    target.continuousSpaceGate = false
                    target.line = line
                    target.setPlaybackActive(playbackActive)
                    if (marquee) applyMetadataMarquee(target, config, force = true)
                    else clearMetadataMarqueeSync(target)
                }
            }
        }
        lastContentSignatures[view] = signature
        return true
    }

    fun buildAdjacentTranslationLine(
        prefs: SharedPreferences,
        config: IslandSlotRuntimeConfig,
        isLeft: Boolean
    ): IRichLyricLine? {
        if (!config.adjacentBackgroundTranslation ||
            !config.supportsAdjacentBackgroundTranslation ||
            config.adjacentTranslationTargetIsLeft != isLeft
        ) {
            return null
        }
        if (config.translationDisplayMode == RootConstants.TRANSLATION_PRONUNCIATION_DISPLAY_OFF ||
            TranslationHelper.isTranslationOnly(prefs) ||
            TranslationHelper.isSwapTranslation(prefs)
        ) {
            return null
        }

        val source = LyriconDataBridge.currentLyricLine ?: return null
        val mainTranslation = source.translation?.takeIf { it.isNotBlank() } ?: return null
        val backgroundTranslation = source.metadata
            ?.getString(LyricMetadataKeys.BACKGROUND_VOCALS_TRANSLATION)
            ?.takeIf { it.isNotBlank() }
            ?: return null
        val hasBackgroundVocals = !source.secondary.isNullOrBlank() ||
            !source.secondaryWords.isNullOrEmpty()
        if (!hasBackgroundVocals) return null

        return RichLyricLine(
            begin = source.begin,
            end = source.end,
            duration = source.duration,
            isAlignedRight = source.isAlignedRight,
            metadata = source.metadata,
            text = mainTranslation,
            // Adjacent translation is rendered as a lyric line. Give its main
            // translation the same source-word time range as the backing
            // translation so both translation rows progress with the current
            // Apple Music word-timed lyric instead of leaving the first row
            // static.
            words = buildTranslationProgressWords(source.words, mainTranslation),
            secondary = backgroundTranslation,
            secondaryWords = buildTranslationProgressWords(
                source.secondaryWords,
                backgroundTranslation
            )
        )
    }

    internal fun buildBackgroundTranslationWords(
        source: IRichLyricLine,
        translation: String
    ): List<LyricWord> = buildTranslationProgressWords(source.secondaryWords, translation)

    internal fun buildTranslationProgressWords(
        sourceWords: List<LyricWord>?,
        translation: String
    ): List<LyricWord> {
        val timedWords = sourceWords.orEmpty().mapNotNull { word ->
            val end = when {
                word.end > word.begin -> word.end
                word.duration > 0L -> word.begin + word.duration
                else -> return@mapNotNull null
            }
            if (word.begin < 0L || end <= word.begin) return@mapNotNull null
            word.begin to end
        }
        if (timedWords.isEmpty()) return emptyList()
        val begin = timedWords.minOf { it.first }
        val end = timedWords.maxOf { it.second }
        return listOf(
            LyricWord(
                text = translation,
                begin = begin,
                end = end,
                duration = end - begin
            )
        )
    }

    fun buildSlotLyricLine(
        view: View,
        prefs: SharedPreferences,
        config: IslandSlotRuntimeConfig,
        isLeft: Boolean
    ): IRichLyricLine? = finalizeSlotLyricLine(
        view = view,
        prefs = prefs,
        config = config,
        isLeft = isLeft,
        presentedLine = processedRawLine(prefs, config, isLeft),
        sourceLineForGapPolicy = LyriconDataBridge.currentLyricLine,
    )

    private fun buildSlotLyricLineFromRaw(
        view: View,
        prefs: SharedPreferences,
        config: IslandSlotRuntimeConfig,
        isLeft: Boolean,
        rawLine: IRichLyricLine,
    ): IRichLyricLine? = finalizeSlotLyricLine(
        view = view,
        prefs = prefs,
        config = config,
        isLeft = isLeft,
        presentedLine = applyTranslationPresentation(rawLine, config),
        sourceLineForGapPolicy = rawLine,
    )

    private fun finalizeSlotLyricLine(
        view: View,
        prefs: SharedPreferences,
        config: IslandSlotRuntimeConfig,
        isLeft: Boolean,
        presentedLine: IRichLyricLine?,
        sourceLineForGapPolicy: IRichLyricLine?,
    ): IRichLyricLine? {
        val rawLine = displayLyricLine(prefs, presentedLine)
        if (!config.shouldSplitSeparatedLyrics || rawLine == null || rawLine.text.isNullOrEmpty()) {
            // 全岛歌词：左右两槽绑定同一整行，由 SpaceGate 主从视口裁出连续文本带。
            // 单侧歌词：按槽位原样绑定当前行。
            return rawLine
        }
        if (IslandFullIslandGapPolicy.usesIndependentSlots(
                config.activeMode, sourceLineForGapPolicy
            )) {
            // 前奏占位与间奏指示器沿用全岛的独立槽布局，不拆分正文或时间窗。
            // applySlotContent 将左槽替换为歌曲信息，右槽保留完整当前行。
            return rawLine
        }

        // 分离歌词：把当前行按视觉宽度均分为左右两段。词级 timing 由
        // RichLyricLineSplitter 保留，因此播放进度会先走完左段，再进入右段。
        // 左槽的文字上限：单侧长度预算扣掉封面当前被原生预留的宽度，与注入时的包装层上限一致。
        val leftContainer = IslandIconReservation.containerOf(view.rootView, IslandProbeUtils.LEFT_PARENT_NAME)
        val leftMaxPx = config.contentWidthPx(view, leftContainer, isLeft = true)?.toFloat() ?: return rawLine
        val fonts = splitFonts(prefs, config)
        val selector = MixedTypefaceText.typefaceSelector(fonts.base, fonts.narrow)
        val measureEnv = splitMeasureEnv(
            fonts,
            TypedValue.applyDimension(
                TypedValue.COMPLEX_UNIT_SP,
                config.textSizeSp.toFloat(),
                view.resources.displayMetrics,
            ),
        )
        val textPaint = measureEnv.paint
        val bounds = measureEnv.bounds
        val measureWidth: (Paint, String) -> Float = { paint, text ->
            if (text.isEmpty()) 0f
            else if (selector != null) MixedTypefaceText.measureText(paint, text, selector)
            else {
                val advance = paint.measureText(text)
                paint.getTextBounds(text, 0, text.length, bounds)
                maxOf(advance, bounds.right.toFloat())
            }
        }
        val secondaryPaint = Paint(textPaint).apply { textSize = textPaint.textSize * config.textSizeRatio }
        val splitResult = splitSeparatedLyricLine(rawLine) { line ->
            RichLyricLineSplitter.split(
                line,
                leftMaxWidthPx = leftMaxPx,
                measureMain = { measureWidth(textPaint, it) },
                measureSecondary = { measureWidth(secondaryPaint, it) },
            )
        }
        return if (isLeft) splitResult.left else splitResult.right
    }

    private fun splitFonts(prefs: SharedPreferences, config: IslandSlotRuntimeConfig): SplitFonts {
        val customPath = config.customFontPath
        val customFile = customPath.takeIf { it.isNotBlank() }?.let(::File)
        val key = SplitFontKey(
            weight = config.fontWeight,
            weightMode = config.fontWeightMode,
            systemWeight = config.systemFontWeight,
            textSizeSp = config.textSizeSp,
            italic = config.fontItalic,
            customPath = customPath,
            customModified = customFile?.lastModified() ?: 0L,
            customLength = customFile?.length() ?: 0L,
            narrowLatin = config.narrowLatinFont,
        )
        return synchronized(this) {
            splitFontCache?.takeIf { it.key == key }
                ?: SplitFonts(
                    key = key,
                    base = FontHelper.loadBaseTypeface(prefs),
                    narrow = FontHelper.loadNarrowTypeface(prefs),
                ).also { splitFontCache = it }
        }
    }

    /** 行绑定在主线程同步执行，测宽环境跨调用复用安全；仅字体或字号变化时重建。 */
    private fun splitMeasureEnv(fonts: SplitFonts, textSizePx: Float): SplitMeasureEnv {
        val key = SplitMeasureKey(fontKey = fonts.key, textSizePx = textSizePx)
        return synchronized(this) {
            splitMeasureEnvCache?.takeIf { it.first == key }?.second
                ?: SplitMeasureEnv(
                    paint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
                        textSize = textSizePx
                        typeface = fonts.base
                    },
                    bounds = Rect(),
                ).also { splitMeasureEnvCache = key to it }
        }
    }

    internal fun isInterludeIndicatorLine(line: IRichLyricLine?): Boolean =
        line?.metadata?.getBoolean(LyricMetadataKeys.INSTRUMENTAL) == true

    internal fun isInterludeMinimalDisplayActive(config: IslandSlotRuntimeConfig): Boolean =
        config.usesInterludeMinimalDisplay(LyriconDataBridge.currentInterludeType != null)

    /** 极简显示（间奏极简或「歌曲信息」状态）此刻是否生效：换句路径据此同时处理两个槽。 */
    internal fun isMinimalDisplayActive(config: IslandSlotRuntimeConfig): Boolean =
        config.usesMinimalDisplay(LyriconDataBridge.currentInterludeType != null)

    /** 音频律动此刻是否可见；岛端律动容器显隐、右侧内边距与图标锚点都以此为准。 */
    internal fun isRhythmVisible(config: IslandSlotRuntimeConfig): Boolean =
        config.rhythmVisible(LyriconDataBridge.currentInterludeType != null)

    /** 左侧封面此刻按设置与极简显示是否应可见（目标状态）。 */
    internal fun isAlbumVisible(config: IslandSlotRuntimeConfig): Boolean =
        config.albumVisible(LyriconDataBridge.currentInterludeType != null)

    /**
     * 左侧封面此刻是否占位：目标可见，且不在等左槽歌词淡出落定（极简显示开始时，见
     * [IslandMinimalCoverTransition.deferEntry]）。封面容器显隐、文字容器起始边距、封面图标锚点与
     * 渐变背景文字配色都以此为准。
     */
    internal fun isAlbumPlaced(config: IslandSlotRuntimeConfig): Boolean =
        isAlbumVisible(config) && !IslandMinimalCoverTransition.entryPending

    /**
     * 左侧封面样式此刻是否生效：目标可见（含等左槽歌词淡出、尚未放出占位的挂起期），或极简显示结束后
     * 封面仍在淡出（见 [IslandMinimalCoverTransition]，淡出期间渐变背景按进度淡出，结束后才撤回样式）。
     * 挂起期间也要套上：切歌时原生会在此间重绑封面，按默认样式套用后，放出占位时的样式刷新又可能被宿主
     * 形变延后，封面先以默认样式淡入（2026-11-15 真机日志，240154）。挂起期间占位未放出、渐变背景进度为 0，
     * 套上样式不可见。
     */
    internal fun isAlbumStyled(config: IslandSlotRuntimeConfig): Boolean =
        isAlbumVisible(config) || IslandMinimalCoverTransition.hiding

    private fun isInterludeDotsHidden(config: IslandSlotRuntimeConfig): Boolean =
        config.hidesInterludeDots(LyriconDataBridge.currentInterludeType != null)

    private fun minimalInterludeLine(): IRichLyricLine =
        RichLyricLine(text = "", words = emptyList())

    private fun applyInterludeMinimalContent(
        view: View,
        prefs: SharedPreferences,
        config: IslandSlotRuntimeConfig,
        mode: Int,
        playbackActive: Boolean,
        mediaInfo: MediaMetadataHelper.MediaInfo,
        force: Boolean,
    ): Boolean {
        configureView(view, prefs, config, mode, mediaInfo, force)
        // 清空走与其他槽换内容相同的切换动画（右槽换成倒计时圆点即如此），不硬切；内容不变时不会重复播放。
        return applyLyricContent(
            view = view,
            prefs = prefs,
            config = config,
            preparedLine = minimalInterludeLine(),
            force = true,
            playbackActive = playbackActive,
            suppressAnimation = false,
        )
    }

    private fun usesIndependentLyricSlots(
        view: View,
        prefs: SharedPreferences,
        config: IslandSlotRuntimeConfig,
    ): Boolean =
        // 「歌曲信息」状态两槽内容各自独立（左槽清空、右槽歌曲信息）。按当前歌词行判定会在纯音乐提示行
        // （如「纯音乐，请欣赏」）下把清空的左槽标成连续文本带，全岛动态长度随之放弃收缩，岛停在最大宽。
        config.songInfoDisplay ||
        IslandFullIslandGapPolicy.usesIndependentSlots(
            config.activeMode,
            LyriconDataBridge.currentLyricLine
        ) || IslandShortLyricLayout.usesSongInfo(view, prefs, config)

    fun processedRawLine(
        prefs: SharedPreferences,
        config: IslandSlotRuntimeConfig? = null,
        isLeft: Boolean? = null
    ): IRichLyricLine? {
        val songName = LyriconDataBridge.currentSongName?.takeIf { it.isNotEmpty() } ?: ""
        var rawLine = LyriconDataBridge.currentLyricLineForIsland(
            nextLyricLineEnabled = config?.nextLineEnabled != false
        )
            ?: RichLyricLine(text = songName, words = emptyList())

        if (config != null && isNextLinePreviewEnabled(config, rawLine)) {
            val nextLine = displayLyricLine(prefs, LyriconDataBridge.currentNextLyricLine)
            return rawLine.withNextLinePreview(
                nextLine = nextLine,
                centerNextLine = shouldCenterLine(config, nextLine, isLeft),
                onRight = config.nextLineOnRight,
            )
        }

        return if (config != null) {
            applyTranslationPresentation(rawLine, config)
        } else {
            val mode = TranslationHelper.getTranslationDisplayMode(prefs)
            val fallback = TranslationHelper.isTranslationFallback(prefs)
            when {
                mode == RootConstants.TRANSLATION_PRONUNCIATION_DISPLAY_OFF -> rawLine
                TranslationHelper.isTranslationOnly(prefs) ->
                    TranslationHelper.applyTranslationOnly(rawLine, mode, fallback)
                TranslationHelper.isSwapTranslation(prefs) ->
                    TranslationHelper.swapTranslation(rawLine, mode, fallback)
                else -> rawLine
            }
        }
    }

    /**
     * Applies the Island's non-idempotent lyric presentation preferences (such as
     * swapTranslation or translationOnly) to a raw line exactly once. Callers passing
     * already-presented or synthetic slot lines must use `preparedLine` instead of
     * `lineOverride` so presentation is never applied twice.
     */
    internal fun applyTranslationPresentation(
        line: IRichLyricLine,
        config: IslandSlotRuntimeConfig
    ): IRichLyricLine {
        // A next-line preview has its own secondary payload and must not be
        // interpreted as a normal current lyric during a later refresh.
        if (line.metadata?.getBoolean(METADATA_NEXT_LINE_PREVIEW) == true) return line
        if (!line.metadata?.get(METADATA_NEXT_LINE_RIGHT_TEXT).isNullOrBlank()) return line
        if (config.translationDisplayMode == RootConstants.TRANSLATION_PRONUNCIATION_DISPLAY_OFF) {
            return line
        }
        return when {
            config.translationOnly -> TranslationHelper.applyTranslationOnly(
                line,
                config.translationDisplayMode,
                config.translationFallback
            )
            config.swapTranslation -> TranslationHelper.swapTranslation(
                line,
                config.translationDisplayMode,
                config.translationFallback
            )
            else -> line
        }
    }

    private fun applyLyricContent(
        view: View,
        prefs: SharedPreferences,
        config: IslandSlotRuntimeConfig,
        preparedLine: IRichLyricLine? = null,
        rawLineOverride: IRichLyricLine? = null,
        force: Boolean,
        playbackActive: Boolean,
        suppressAnimation: Boolean
    ): Boolean {
        if (isNextSongPreviewContent(view)) return false
        val isLeft = view.tag == IslandProbeUtils.LEFT_TEST_VIEW_TAG
        val sourceLine = preparedLine ?: rawLineOverride?.let { raw ->
            buildSlotLyricLineFromRaw(
                view = view,
                prefs = prefs,
                config = config,
                isLeft = isLeft,
                rawLine = raw,
            )
        } ?: buildSlotLyricLine(
            view = view,
            prefs = prefs,
            config = config,
            isLeft = isLeft,
        )
        val targetLine = displayLyricLine(prefs, sourceLine)
        // 全岛歌词下两槽画的是同一条文本带，居中/靠右必须两侧一致，
        // 统一采用左槽的位置偏好（带的原点是岛左缘），否则两个视口错位。
        val continuousSpaceGate = config.isFullIslandMode &&
            !usesIndependentLyricSlots(view, prefs, config)
        val separatedRole = if (config.isSeparatedMode) !IslandFullIslandGapPolicy.usesIndependentSlots(
            config.activeMode, LyriconDataBridge.currentLyricLine,
        ) else null
        val alignmentIsLeft = if (continuousSpaceGate) true else isLeft
        val centerCurrentLine = if (config.nextLineOnRight && isNextLinePreviewEnabled(config)) false
            else shouldCenterLine(config, targetLine, alignmentIsLeft)
        val isNextLinePreview = targetLine?.metadata?.getBoolean(
            METADATA_NEXT_LINE_PREVIEW
        ) == true
        val centerSecondaryLine = if (isNextLinePreview) {
            targetLine.metadata?.getBoolean(
                METADATA_NEXT_LINE_PREVIEW_CENTERED,
                centerCurrentLine
            ) ?: centerCurrentLine
        } else {
            centerCurrentLine
        }
        val signature = "lyric|${lineContentSignature(targetLine)}|${config.styleSignature}|$continuousSpaceGate"
        val contentChanged = hasViewLineContentChanged(view, targetLine)
        val lyricsJustBecameAvailable = recordLyricAvailability(view, targetLine)
        val viewContentLost = isLyricViewContentLost(view, targetLine)
        if (BuildConfig.DEBUG &&
            lastContentSignatures[view]?.startsWith("next-song") == true
        ) {
            HookLogger.i(
                "IslandSlotContentAssembler",
                "[PreviewEndDiag] lyric view=${System.identityHashCode(view).toString(16)}, " +
                    "cached=${lastContentSignatures[view]}, contentChanged=$contentChanged, " +
                    "viewContentLost=$viewContentLost, viewLine=${when (view) {
                        is RichLyricLineView -> view.line?.let { "text=${it.text}, secondary=${it.secondary}" }
                        is SpaceGateRichLyricLineView -> view.line?.let { "text=${it.text}, secondary=${it.secondary}" }
                        else -> null
                    }}, attached=${view.isAttachedToWindow}"
            )
        }
        if (shouldSkipContentRefresh(force, lastContentSignatures[view], signature, viewContentLost)) {
            // The target signature is recorded when its exit animation starts, while the
            // View still draws the previous line until the animation callback. A position or
            // width refresh in that window must not put the target line's alignment on the
            // old text. The callback below applies alignment and content together at alpha 0.
            // 预览提升窗口例外：rawLine 在动画开始时即已写入，contentChanged 恒为
            // false，但旧句仍在淡出——对齐已暂存，落地前不得在此提前套用。
            val promotionRunning = when (view) {
                is RichLyricLineView -> view.isNextLinePromotionRunning
                is SpaceGateRichLyricLineView -> view.isNextLinePromotionRunning
                else -> false
            }
            if (!contentChanged && !promotionRunning) {
                applyLineCentering(view, centerCurrentLine, centerSecondaryLine)
                applyLineRightAlignment(
                    view,
                    alignMainRight = config.rightAlignLyric(alignmentIsLeft) && !centerCurrentLine,
                    alignSecondaryRight = config.rightAlignLyric(alignmentIsLeft) && !centerSecondaryLine
                )
            }
            applyPlaybackActive(view, playbackActive)
            return false
        }

        val willAnimateNextLinePromotion = when (view) {
            is RichLyricLineView -> view.willAnimateNextLinePromotion(targetLine)
            is SpaceGateRichLyricLineView -> view.willAnimateNextLinePromotion(targetLine)
            else -> false
        }
        // 预览提升窗口：line 写入即启动动画，旧句要完整淡出，行级对齐不能像
        // 普通换句那样等到落地回调才与内容同点套用——写入本身就是同步的，
        // 提前套用会让合唱居中旧句先按下一句方向重渲染再换字。暂存到提升
        // 落地（finishNextLinePromotion）再生效，与 160164 淡出窗口契约同源。
        val deferAlignmentToPromotionLanding = willAnimateNextLinePromotion &&
            !lyricsJustBecameAvailable &&
            view.parent != null &&
            view.isAttachedToWindow
        val applyLine: (View) -> Unit = { target ->
            if (deferAlignmentToPromotionLanding) {
                when (target) {
                    is RichLyricLineView -> target.stagePromotionLandingAlignment(
                        centerMain = centerCurrentLine,
                        centerSecondary = centerSecondaryLine,
                        alignMainRight = config.rightAlignLyric(alignmentIsLeft) && !centerCurrentLine,
                        alignSecondaryRight = config.rightAlignLyric(alignmentIsLeft) && !centerSecondaryLine
                    )
                    is SpaceGateRichLyricLineView -> target.stagePromotionLandingAlignment(
                        centerMain = centerCurrentLine,
                        centerSecondary = centerSecondaryLine,
                        alignMainRight = config.rightAlignLyric(alignmentIsLeft) && !centerCurrentLine,
                        alignSecondaryRight = config.rightAlignLyric(alignmentIsLeft) && !centerSecondaryLine
                    )
                }
            } else {
                applyLineCentering(target, centerCurrentLine, centerSecondaryLine)
                applyLineRightAlignment(
                    target,
                    alignMainRight = config.rightAlignLyric(alignmentIsLeft) && !centerCurrentLine,
                    alignSecondaryRight = config.rightAlignLyric(alignmentIsLeft) && !centerSecondaryLine
                )
            }
            when (target) {
                is RichLyricLineView -> {
                    target.clearMetadataMarqueeSync()
                    target.line = targetLine
                    IslandSeparatedLyricTransition.contentApplied(target, separatedRole)
                    target.setPlaybackActive(playbackActive)
                    if (config.lyricMarqueeEnabled) target.post { target.requestStartMarquee() }
                }
                is SpaceGateRichLyricLineView -> {
                    target.clearMetadataMarqueeSync()
                    target.continuousSpaceGate = continuousSpaceGate
                    IslandGaplessSeam.syncFromSlot(target, config)
                    target.line = targetLine
                    target.setPlaybackActive(playbackActive)
                    if (config.lyricMarqueeEnabled) target.post { target.requestStartMarquee() }
                }
            }
            IslandLyricTextInjector.syncDuetGravityAfterContentLanding(target, config)
            if (deferAlignmentToPromotionLanding) {
                // 视图侧未真正起跑提升（如首帧高度为 0）时当场消费暂存，避免标志滞留。
                when (target) {
                    is RichLyricLineView -> target.settlePromotionLandingAlignment()
                    is SpaceGateRichLyricLineView -> target.settlePromotionLandingAlignment()
                }
            }
        }
        val suppressContentAnimation = suppressAnimation ||
            (willAnimateNextLinePromotion && !lyricsJustBecameAvailable) ||
            view.parent == null ||
            !view.isAttachedToWindow
        // 动态长度：预览提升会延迟内容落地。提前提供目标宽度；长句上浮时
        // 视图只把它作为岛宽预算，子行仍以旧宽绘制。内容落地后实测兜底。
        if (config.dynamicWidthEnabled) {
            val deferredByPromotion = deferAlignmentToPromotionLanding
            when (view) {
                is RichLyricLineView -> view.beginDeferredContentWidth(targetLine.takeIf { deferredByPromotion })
                is SpaceGateRichLyricLineView -> view.beginDeferredContentWidth(targetLine.takeIf { deferredByPromotion })
            }
        }
        applyContentUpdate(
            view = view,
            config = config,
            suppressAnimation = suppressContentAnimation,
            contentChanged = contentChanged,
            entranceOnly = lyricsJustBecameAvailable,
            // 连续文本带换句：岛宽不必等淡出结束，按新句提前开始变化。
            earlyWidthLine = targetLine.takeIf {
                config.dynamicWidthEnabled && continuousSpaceGate &&
                    (view as? SpaceGateRichLyricLineView)?.continuousSpaceGate == true
            },
            update = applyLine
        )
        lastContentSignatures[view] = signature
        return true
    }

    private fun applyMetadataContent(
        view: View,
        prefs: SharedPreferences,
        config: IslandSlotRuntimeConfig,
        mode: Int,
        force: Boolean,
        mediaInfo: MediaMetadataHelper.MediaInfo,
        suppressAnimation: Boolean
    ): Boolean {
        val preferSessionMetadata = shouldPreferMediaSessionMetadata(
            packageName = LyriconDataBridge.currentLyricPackageName,
            prefs = prefs,
        )
        val songName = resolveMetadataSongName(
            lyricSongName = LyriconDataBridge.currentSong?.name,
            currentSongName = LyriconDataBridge.currentSongName,
            mediaTitle = mediaInfo.title,
            preferSessionMetadata = preferSessionMetadata,
        )
        val artistName = resolveMetadataArtistName(
            lyricArtist = LyriconDataBridge.currentSong?.artist,
            mediaArtist = mediaInfo.artist,
            preferSessionMetadata = preferSessionMetadata,
        )
        val albumName = mediaInfo.album
        if (BuildConfig.DEBUG) AppleMetadataFlowDiagnostics.record("island_choice", changedOnly = true) {
            "id=${AppleMetadataFlowDiagnostics.text(LyriconDataBridge.currentSong?.id)} " +
                "providerArtist=${AppleMetadataFlowDiagnostics.text(LyriconDataBridge.currentSong?.artist)} " +
                "mediaArtist=${AppleMetadataFlowDiagnostics.text(mediaInfo.artist)} " +
                "selectedArtist=${AppleMetadataFlowDiagnostics.text(artistName)} " +
                "selectedTitle=${AppleMetadataFlowDiagnostics.text(songName)} " +
                "preferSessionMetadata=$preferSessionMetadata"
        }

        val isLeftSlot = view.tag == IslandProbeUtils.LEFT_TEST_VIEW_TAG
        val signature = listOf(
            "metadata",
            mode,
            // 同一模式在「歌曲信息」状态进出时对齐会变（单侧右槽本就是歌曲信息时内容不变）。
            config.centerLyric(isLeftSlot),
            config.rightAlignLyric(isLeftSlot),
            songName,
            artistName,
            albumName,
            config.metadataMarqueeEnabled,
            config.metadataMarqueeSpeed,
            config.metadataMarqueeDelay,
            config.metadataMarqueeLoopDelay,
            config.metadataMarqueeInfinite
        ).joinToString("|")
        val newLine = buildMetadataLine(mode, songName, artistName, albumName)
        val contentChanged = hasViewLineContentChanged(view, newLine)
        val viewContentLost = isLyricViewContentLost(view, newLine)
        if (BuildConfig.DEBUG &&
            lastContentSignatures[view]?.startsWith("next-song") == true
        ) {
            HookLogger.i(
                "IslandSlotContentAssembler",
                "[PreviewEndDiag] metadata view=${System.identityHashCode(view).toString(16)}, " +
                    "mode=$mode, cached=${lastContentSignatures[view]}, target=$signature, " +
                    "contentChanged=$contentChanged, viewContentLost=$viewContentLost, " +
                    "viewLine=${when (view) {
                        is RichLyricLineView -> view.line?.let { "text=${it.text}, secondary=${it.secondary}" }
                        is SpaceGateRichLyricLineView -> view.line?.let { "text=${it.text}, secondary=${it.secondary}" }
                        else -> null
                    }}, attached=${view.isAttachedToWindow}"
            )
        }
        if (shouldSkipContentRefresh(force, lastContentSignatures[view], signature, viewContentLost)) return false

        applyContentUpdate(view, config, suppressAnimation, contentChanged) { target ->
            val isLeft = view.tag == IslandProbeUtils.LEFT_TEST_VIEW_TAG
            applyLineCentering(target, config.centerLyric(isLeft))
            applyLineRightAlignment(target, config.rightAlignLyric(isLeft))
            when (target) {
                is RichLyricLineView -> {
                    if (contentChanged || viewContentLost) target.line = newLine
                    IslandSeparatedLyricTransition.contentApplied(target, false.takeIf { config.isSeparatedMode })
                    if (config.metadataMarqueeEnabled) applyMetadataMarquee(target, config)
                    else clearMetadataMarqueeSync(target)
                }
                is SpaceGateRichLyricLineView -> {
                    target.continuousSpaceGate = false
                    if (contentChanged || viewContentLost) target.line = newLine
                    if (config.metadataMarqueeEnabled) applyMetadataMarquee(target, config)
                    else clearMetadataMarqueeSync(target)
                }
            }
        }
        lastContentSignatures[view] = signature
        return true
    }

    internal fun resolveMetadataSongName(
        lyricSongName: String?,
        currentSongName: String?,
        mediaTitle: String,
        preferSessionMetadata: Boolean = false,
    ): String {
        val anchorTitle = currentSongName?.takeIf {
            it.isNotBlank() && it != UNKNOWN_MEDIA_TITLE
        }
        val sessionTitle = anchorTitle ?: mediaTitle.takeIf { it.isNotBlank() }
        return if (preferSessionMetadata) {
            sessionTitle
                ?: lyricSongName?.takeIf { it.isNotBlank() }
                ?: currentSongName?.takeIf { it.isNotBlank() }
                ?: mediaTitle
        } else {
            lyricSongName?.takeIf { it.isNotBlank() }
                ?: currentSongName?.takeIf { it.isNotBlank() }
                ?: mediaTitle
        }
    }

    /**
     * 默认由 Provider 的干净歌手字段优先，避免国内音乐 App 的车载歌词把
     * 「歌名-歌手」组合串写进 MediaSession。仅 Apple 原地区原名模式反转该优先级，
     * 因为该模式已把最终原名写入 MediaSession，而 Provider 仍可能保留地区英文别名。
     */
    internal fun resolveMetadataArtistName(
        lyricArtist: String?,
        mediaArtist: String,
        preferSessionMetadata: Boolean = false,
    ): String = if (preferSessionMetadata) {
        mediaArtist.takeIf { it.isNotBlank() }
            ?: lyricArtist?.takeIf { it.isNotBlank() }
            ?: mediaArtist
    } else {
        lyricArtist?.takeIf { it.isNotBlank() }
            ?: mediaArtist
    }

    internal fun shouldPreferMediaSessionMetadata(
        packageName: String?,
        prefs: SharedPreferences,
    ): Boolean = shouldPreferMediaSessionMetadata(
        packageName = packageName,
        restoreOriginalMetadata = SystemUiEnhancementGate.isAppleMusicOptimizationEnabled(prefs) &&
            prefs.getBoolean(
                RootConstants.KEY_HOOK_APPLE_MUSIC_RESTORE_CJK_ORIGINAL_METADATA,
                RootConstants.DEFAULT_HOOK_APPLE_MUSIC_RESTORE_CJK_ORIGINAL_METADATA,
            ),
    )

    internal fun shouldPreferMediaSessionMetadata(
        packageName: String?,
        restoreOriginalMetadata: Boolean,
    ): Boolean = restoreOriginalMetadata &&
        packageName == OfficialProviderCatalog.APPLE_MUSIC_PACKAGE_NAME

    private const val UNKNOWN_MEDIA_TITLE = "Playing~"

    /** 「歌曲信息」状态右槽的内容：歌名与歌手两行（[buildMetadataLine] 模式 5）。 */
    private const val SONG_INFO_SLOT_MODE = 5

    internal fun buildMetadataLine(
        mode: Int,
        songName: String,
        artistName: String,
        albumName: String
    ): IRichLyricLine? {
        val singleModeText = when (mode) {
            1 -> songName
            2 -> artistName
            3 -> albumName
            4 -> "$songName - $artistName"
            else -> ""
        }
        return when (mode) {
            1, 2, 3, 4 -> RichLyricLine(
                metadata = staticContentMetadata,
                text = singleModeText,
                words = emptyList()
            )
            5 -> RichLyricLine(
                metadata = staticContentMetadata,
                text = songName,
                words = emptyList(),
                secondary = artistName,
                secondaryWords = emptyList()
            )
            6 -> {
                val secondary = if (albumName.isEmpty()) artistName else "$artistName - $albumName"
                RichLyricLine(
                    metadata = staticContentMetadata,
                    text = songName,
                    words = emptyList(),
                    secondary = secondary,
                    secondaryWords = emptyList()
                )
            }
            else -> null
        }
    }

    private fun applyContentUpdate(
        view: View,
        config: IslandSlotRuntimeConfig,
        suppressAnimation: Boolean = false,
        contentChanged: Boolean = true,
        entranceOnly: Boolean = false,
        earlyWidthLine: IRichLyricLine? = null,
        update: (View) -> Unit
    ) {
        val shouldAnimate = shouldAnimateContentUpdate(
            animationEnabled = config.lyricAnimationEnabled,
            suppressAnimation = suppressAnimation,
            contentChanged = contentChanged,
            attached = view.parent != null && view.isAttachedToWindow
        )
        if (!shouldAnimate) {
            update(view)
            return
        }
        val preset = YoYoPresets.getById(config.lyricAnimationId) ?: YoYoPresets.Default
        // 动态长度下换句/预览提升动画会把内容更新延迟 220~300ms 才落地，
        // 落地点必须补一次岛宽重算（relayoutAfterDeferredContent），
        // 否则岛宽恒定按上一行计算。动画本身原样保留。
        val animatedUpdate: (View) -> Unit = { target ->
            if (IslandContentUpdateCoordinator.deferContent(target)) {
                // The signature was stored when this animation started. Its old closure must
                // not overwrite a later song/line when the native morph ends.
                invalidate(target)
            } else {
                val gapBefore = IslandGaplessSeam.isActiveSlot(target)
                update(target)
                IslandMetadataMarqueeSync.onDeferredSlotContentApplied(target, config)
                val gapChanged = IslandGaplessSeam.isActiveSlot(target) != gapBefore
                relayoutAfterDeferredContent(target, config, forceForGapChange = gapChanged)
            }
        }
        // 动画速率只作用于歌词切换动画：以所选样式内置时长为 1x 缩放出/入段；
        // 优雅(1x)保持原样。间奏动画、第二行(下一句预览)上浮动画、入场揭示均不参与。
        val switchPreset = if (config.switchAnimRateFactor != RootConstants.SWITCH_ANIM_RATE_ELEGANT_FACTOR) {
            preset.scaleDurations(config.switchAnimRateFactor)
        } else {
            preset
        }
        when (view) {
            is RichLyricLineView -> if (entranceOnly) {
                view.animateEntrance(preset) {
                    if (IslandContentUpdateCoordinator.deferContent(this)) invalidate(this) else update(this)
                }
            } else {
                // 动态长度：淡出期间冻结组宽，旧句对唱位置保持到新内容落地，
                // 避免“旧句先移到另一侧再换字”。
                view.beginContentSwitchFreeze()
                view.animateUpdate(switchPreset) { animatedUpdate(this) }
            }
            is SpaceGateRichLyricLineView -> if (entranceOnly) {
                view.animateEntrance(preset) {
                    if (IslandContentUpdateCoordinator.deferContent(this)) invalidate(this) else update(this)
                }
            } else {
                view.beginContentSwitchFreeze()
                // 先登记即将落地的行（未挂载时动画会同步落地并清除它），再按它重算岛宽：
                // 岛在旧句淡出期间变到新句宽度，淡入时不再被截。落地后的重算照旧兜底。
                view.pendingSwitchLine = earlyWidthLine
                view.animateUpdate(switchPreset) { animatedUpdate(this) }
                if (earlyWidthLine != null && view.pendingSwitchLine != null &&
                    view.tag == IslandProbeUtils.RIGHT_TEST_VIEW_TAG
                ) {
                    IslandViewHelper.triggerSystemRelayoutForDescendant(view)
                }
            }
            else -> update(view)
        }
    }

    /**
     * 样式出/入两段时长等比缩放到速率倍率（各样式内置时长为 1x）；
     * 下限 1ms，防止极小倍率时零时长动画回调路径异常。
     */
    /**
     * 动态长度：延迟落地（换句动画回调、预览提升动画结束）后的第二次岛宽重算。
     * 同步内容路径不经过这里，由调用方在内容应用后自行重算一次。
     */
    private fun relayoutAfterDeferredContent(
        view: View,
        config: IslandSlotRuntimeConfig,
        forceForGapChange: Boolean = false,
    ) {
        if (!config.dynamicWidthEnabled && !forceForGapChange) return
        IslandViewHelper.triggerSystemRelayoutForDescendant(view, ignoreDynamicWidth = forceForGapChange)
    }

    internal fun shouldAnimateContentUpdate(
        animationEnabled: Boolean,
        suppressAnimation: Boolean,
        contentChanged: Boolean,
        attached: Boolean
    ): Boolean = animationEnabled && !suppressAnimation && contentChanged && attached

    private fun applyPlaybackActive(view: View, playbackActive: Boolean) {
        when (view) {
            is RichLyricLineView -> view.setPlaybackActive(playbackActive)
            is SpaceGateRichLyricLineView -> view.setPlaybackActive(playbackActive)
        }
    }

    private fun applyDynamicDisplayOptions(
        view: View,
        prefs: SharedPreferences,
        config: IslandSlotRuntimeConfig
    ) {
        val options = resolveLyricDisplayOptions(
            translationDisplayMode = config.translationDisplayMode,
            translationFallback = config.translationFallback,
            translationOnly = TranslationHelper.isTranslationOnly(prefs),
            nextLinePreview = isNextLinePreviewEnabled(config)
        )
        // 对唱固定长度：仅在动态长度开启时消费开关；歌曲含对唱行才抬宽到全曲最长行。
        val duetSongLyrics = if (config.dynamicWidthEnabled && config.duetFixedLengthEnabled) {
            LyriconDataBridge.currentSong?.lyrics
        } else {
            null
        }
        when (view) {
            is RichLyricLineView -> {
                view.setSecondaryTextUnitProgress(config.isSeparatedMode)
                // 对半分离的间奏也由左槽显示歌曲信息，右槽显示完整指示器。
                view.hideInterludeIndicator = false
                view.setDisplayOptions(
                    options.displayMode,
                    options.fallback,
                    options.hideSecondaryContent
                )
                view.hugContentWidth = config.dynamicWidthEnabled
                val widthLyrics = LyriconDataBridge.currentSong?.lyrics.takeIf { config.dynamicWidthEnabled }
                val widthGate = IslandContentUpdateCoordinator.widthPreparationGate(view, config.dynamicWidthEnabled)
                view.main.prepareIncomingWidths(widthLyrics, widthGate)
                view.secondary.prepareIncomingWidths(widthLyrics, widthGate)
                view.applyDuetFixedLength(duetSongLyrics, duetWidthCapOf(view))
                view.onDeferredContentApplied = {
                    IslandViewHelper.triggerSystemRelayoutForDescendant(view)
                }
            }
            is SpaceGateRichLyricLineView -> {
                view.setSecondaryTextUnitProgress(config.isFullIslandMode)
                view.setDisplayOptions(
                    options.displayMode,
                    options.fallback,
                    options.hideSecondaryContent
                )
                // 全岛歌词两槽共享同一整行，hug 收缩会让两侧都量出整行宽、
                // 把岛宽计算撑大一倍；整带几何要求每槽恒占满自己的槽宽。
                view.hugContentWidth = config.dynamicWidthEnabled && !config.isFullIslandMode
                val widthLyrics = LyriconDataBridge.currentSong?.lyrics.takeIf { config.dynamicWidthEnabled }
                val widthGate = IslandContentUpdateCoordinator.widthPreparationGate(view, config.dynamicWidthEnabled)
                view.main.prepareIncomingWidths(widthLyrics, widthGate)
                view.secondary.prepareIncomingWidths(widthLyrics, widthGate)
                view.applyDuetFixedLength(duetSongLyrics, duetWidthCapOf(view))
                view.onDeferredContentApplied = {
                    IslandViewHelper.triggerSystemRelayoutForDescendant(view)
                }
            }
        }
    }

    /**
     * 对唱固定长度的宽度上限：所在注入 wrapper 的内容最大宽度。
     * 视图尚未挂到 wrapper（首次注入）时为 null，此时不截断。
     */
    private fun duetWidthCapOf(view: View): Int? =
        (view.parent as? MaxWidthFrameLayout)?.maxWidthPx?.takeIf { it > 0 }

    internal fun resolveLyricDisplayOptions(
        translationDisplayMode: Int,
        translationFallback: Boolean,
        translationOnly: Boolean,
        nextLinePreview: Boolean
    ): LyricDisplayOptions {
        val hideSecondaryContent =
            translationDisplayMode == RootConstants.TRANSLATION_PRONUNCIATION_DISPLAY_OFF || nextLinePreview
        val showTranslation = !hideSecondaryContent &&
            (translationDisplayMode == RootConstants.TRANSLATION_PRONUNCIATION_DISPLAY_TRANSLATION ||
                (translationFallback && translationDisplayMode == RootConstants.TRANSLATION_PRONUNCIATION_DISPLAY_PRONUNCIATION))
        val showRoma = !hideSecondaryContent && !translationOnly &&
            (translationDisplayMode == RootConstants.TRANSLATION_PRONUNCIATION_DISPLAY_PRONUNCIATION ||
                (translationFallback && translationDisplayMode == RootConstants.TRANSLATION_PRONUNCIATION_DISPLAY_TRANSLATION))

        return LyricDisplayOptions(
            displayMode = translationDisplayMode,
            fallback = translationFallback,
            hideSecondaryContent = hideSecondaryContent,
            showTranslation = showTranslation,
            showRoma = showRoma
        )
    }

    internal fun resolveLyricDisplayOptions(
        translationDisplayed: Boolean,
        translationOnly: Boolean,
        nextLinePreview: Boolean
    ): LyricDisplayOptions {
        val mode = if (translationDisplayed) RootConstants.TRANSLATION_PRONUNCIATION_DISPLAY_TRANSLATION
        else RootConstants.TRANSLATION_PRONUNCIATION_DISPLAY_OFF
        return resolveLyricDisplayOptions(
            translationDisplayMode = mode,
            translationFallback = false,
            translationOnly = translationOnly,
            nextLinePreview = nextLinePreview
        )
    }

    private fun clearMetadataMarqueeSync(view: View) {
        when (view) {
            is RichLyricLineView -> view.clearMetadataMarqueeSync()
            is SpaceGateRichLyricLineView -> view.clearMetadataMarqueeSync()
        }
    }

    private fun applyMetadataMarquee(
        view: RichLyricLineView,
        config: IslandSlotRuntimeConfig,
        force: Boolean = false
    ) {
        if (!force && !config.metadataMarqueeEnabled) return
        view.setMetadataMarqueeConfig(
            config.metadataMarqueeSpeed.toFloat(),
            config.metadataMarqueeDelay,
            config.metadataMarqueeLoopDelay,
            if (config.metadataMarqueeInfinite) -1 else 1,
            true
        )
        view.post { view.requestStartMarquee() }
    }

    private fun applyMetadataMarquee(
        view: SpaceGateRichLyricLineView,
        config: IslandSlotRuntimeConfig,
        force: Boolean = false
    ) {
        if (!force && !config.metadataMarqueeEnabled) return
        view.setMetadataMarqueeConfig(
            config.metadataMarqueeSpeed.toFloat(),
            config.metadataMarqueeDelay,
            config.metadataMarqueeLoopDelay,
            if (config.metadataMarqueeInfinite) -1 else 1,
            true
        )
        view.post { view.requestStartMarquee() }
    }

    private fun currentMediaInfo(context: Context): MediaMetadataHelper.MediaInfo {
        val targetPkg = LyriconDataBridge.currentLyricPackageName ?: ""
        return MediaMetadataHelper.getMediaInfo(context, targetPkg, HookLogger)
    }

    /**
     * 按偏好生成超级岛/实时动态通知的最终歌词副本，不反写歌词源状态。
     */
    internal fun displayLyricLine(
        prefs: SharedPreferences,
        line: IRichLyricLine?,
        playerPackageName: String? = LyriconDataBridge.currentLyricPackageName
            ?: LyriconDataBridge.activePackageName,
        simplifyText: ((String) -> String)? = null,
    ): IRichLyricLine? {
        line ?: return null
        if (line.isTitleLine() || (
                LyriconDataBridge.currentLyricLine == null &&
                    line.text == LyriconDataBridge.currentSongName
                )) {
            return line
        }
        val removeSpaces = IslandRuntimePreferenceReader.getBoolean(
            prefs,
            RootConstants.KEY_HOOK_REMOVE_CJK_LYRIC_SPACES,
            RootConstants.DEFAULT_HOOK_REMOVE_CJK_LYRIC_SPACES,
        )
        val simplifyTraditionalRaw = IslandRuntimePreferenceReader.getBoolean(
            prefs,
            RootConstants.KEY_HOOK_SIMPLIFY_TRADITIONAL_LYRICS,
            RootConstants.DEFAULT_HOOK_SIMPLIFY_TRADITIONAL_LYRICS,
        )
        val converter = simplifyText ?: ChineseUtils::toSimplified
        val simplifyTraditional = LyricDisplayTextPolicy.shouldSimplifyTraditionalLyrics(
            enabled = simplifyTraditionalRaw,
            packageName = playerPackageName,
        )
        return LyricDisplayTextPolicy.transformLine(
            line = line,
            simplifyTraditional = simplifyTraditional,
            removeCjkSpaces = removeSpaces,
            simplify = converter,
        )
    }

}
