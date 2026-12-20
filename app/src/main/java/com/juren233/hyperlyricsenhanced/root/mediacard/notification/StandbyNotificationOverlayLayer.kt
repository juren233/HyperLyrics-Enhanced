/* Copyright 2026 juren233 */
package com.juren233.hyperlyricsenhanced.root.mediacard.notification

import android.content.Context
import android.graphics.Color
import android.graphics.Outline
import android.graphics.RenderEffect
import android.graphics.Shader
import android.graphics.Typeface
import android.graphics.drawable.Drawable
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.ViewOutlineProvider
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import com.juren233.hyperlyricsenhanced.common.RootConstants
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/** Standby 通知图标圆角/圆形轮廓提供器：按 `StandbyNotificationPolicy.ICON_CORNER_FRACTION` 裁切。 */
internal class StandbyNotificationIconOutlineProvider(
    var circular: Boolean = false,
    var cornerFraction: Float = StandbyNotificationPolicy.ICON_CORNER_FRACTION,
) : ViewOutlineProvider() {
    override fun getOutline(view: View, outline: Outline) {
        val w = view.width
        val h = view.height
        if (w <= 0 || h <= 0) return
        if (circular) {
            val side = min(w, h)
            val left = (w - side) / 2
            val top = (h - side) / 2
            outline.setOval(left, top, left + side, top + side)
        } else {
            val radius = min(w, h) * cornerFraction.coerceAtLeast(0f)
            outline.setRoundRect(0, 0, w, h, radius)
        }
    }
}

/** 旋转对齐到横屏 Standby 画布坐标系内的通知前景层。 */
internal class StandbyNotificationCanvas(context: Context) : ViewGroup(context) {
    private val density = context.resources.displayMetrics.density
    private var cutoutInsets = StandbyLandscapeCutoutInsets(0, 0, 0, 0)
    private var hasSubtitle: Boolean = false
    private var boundPayloadMode: Int = RootConstants.STANDBY_NOTIFICATION_MODE_OFF
    private var boundSupportsStageTwo: Boolean = false
    private var portraitHint: Boolean? = null
    private var portraitSingleStageDetails: Boolean = false
    private var portraitSingleStageVerticalShiftPx: Float = 0f
    private var lastLayout: StandbyNotificationLayout? = null
    private var lastFrame: StandbyNotificationFrame? = null
    private var lastIconBlurPx: Float = 0f
    private var lastStageOneTextBlurPx: Float = 0f
    private var lastStageTwoContentBlurPx: Float = 0f

    internal var isIconBlurAppliedForTest: Boolean = false
        private set
    internal var isStageOneTextBlurAppliedForTest: Boolean = false
        private set
    internal var isStageTwoContentBlurAppliedForTest: Boolean = false
        private set
    internal val usesPortraitSingleStageDetailsForTest: Boolean
        get() = portraitSingleStageDetails
    internal val portraitSingleStageVerticalShiftPxForTest: Float
        get() = portraitSingleStageVerticalShiftPx

    private val mainIconOutline = StandbyNotificationIconOutlineProvider()
    private val badgeOutline = StandbyNotificationIconOutlineProvider(circular = false)

    val mainIconView = ImageView(context).apply {
        scaleType = ImageView.ScaleType.CENTER_CROP
        clipToOutline = true
        outlineProvider = mainIconOutline
        elevation = StandbyNotificationPolicy.ICON_ELEVATION_DP * density
    }
    val appBadgeView = ImageView(context).apply {
        scaleType = ImageView.ScaleType.CENTER_CROP
        clipToOutline = true
        outlineProvider = badgeOutline
        elevation = StandbyNotificationPolicy.APP_BADGE_ELEVATION_DP * density
        visibility = View.GONE
    }
    val iconContainer = FrameLayout(context).apply {
        clipChildren = false
        clipToPadding = false
        addView(
            mainIconView,
            FrameLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT),
        )
        addView(
            appBadgeView,
            FrameLayout.LayoutParams(0, 0, Gravity.BOTTOM or Gravity.END),
        )
    }

    val stageOneTitleView = TextView(context).apply {
        includeFontPadding = false
        maxLines = 1
        ellipsize = TextUtils.TruncateAt.END
        gravity = Gravity.CENTER_HORIZONTAL
        typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        setTextColor(StandbyNotificationPolicy.COLOR_TITLE_PRIMARY_ARGB)
    }
    val stageOneSubtitleView = TextView(context).apply {
        includeFontPadding = false
        maxLines = 1
        ellipsize = TextUtils.TruncateAt.END
        gravity = Gravity.CENTER_HORIZONTAL
        setTextColor(StandbyNotificationPolicy.COLOR_BODY_SOFT_ARGB)
        visibility = View.GONE
    }
    val stageOneTextGroup = LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
        gravity = Gravity.CENTER_HORIZONTAL
        clipChildren = false
        clipToPadding = false
        addView(
            stageOneTitleView,
            LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT),
        )
        addView(
            stageOneSubtitleView,
            LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply {
                topMargin = (StandbyNotificationPolicy.STAGE_ONE_SUBTITLE_TOP_GAP_DP * density).roundToInt()
            },
        )
    }

    val stageTwoMetaView = TextView(context).apply {
        includeFontPadding = false
        maxLines = 1
        ellipsize = TextUtils.TruncateAt.END
        gravity = Gravity.START
        setTextColor(StandbyNotificationPolicy.COLOR_META_SECONDARY_ARGB)
    }
    val stageTwoHeadlineView = TextView(context).apply {
        includeFontPadding = false
        maxLines = 1
        ellipsize = TextUtils.TruncateAt.END
        gravity = Gravity.START
        typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        setTextColor(StandbyNotificationPolicy.COLOR_TITLE_PRIMARY_ARGB)
    }
    val stageTwoBodyView = TextView(context).apply {
        includeFontPadding = false
        maxLines = StandbyNotificationPolicy.STAGE_TWO_BODY_MAX_LINES
        ellipsize = TextUtils.TruncateAt.END
        gravity = Gravity.START
        setLineSpacing(0f, StandbyNotificationPolicy.STAGE_TWO_BODY_LINE_MULTIPLIER)
        setTextColor(StandbyNotificationPolicy.COLOR_BODY_SOFT_ARGB)
    }
    val stageTwoContentGroup = LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
        gravity = Gravity.START or Gravity.CENTER_VERTICAL
        clipChildren = false
        clipToPadding = false
        addView(
            stageTwoMetaView,
            LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT),
        )
        addView(
            stageTwoHeadlineView,
            LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply {
                topMargin = (4f * density).roundToInt()
            },
        )
        addView(
            stageTwoBodyView,
            LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply {
                topMargin = (8f * density).roundToInt()
            },
        )
    }

    init {
        clipChildren = false
        clipToPadding = false
        isClickable = false
        isFocusable = false
        addView(iconContainer)
        addView(stageOneTextGroup)
        addView(stageTwoContentGroup)
    }

    fun updateCutoutInsets(
        insets: StandbyLandscapeCutoutInsets,
        requestRelayout: Boolean = true,
    ) {
        if (cutoutInsets == insets) return
        cutoutInsets = insets
        lastLayout = null
        if (requestRelayout) {
            requestLayout()
        }
    }

    fun setPortraitHint(isPortrait: Boolean?) {
        if (portraitHint == isPortrait) return
        portraitHint = isPortrait
        lastLayout = null
    }

    private fun resolveIsPortrait(canvasWidth: Int, canvasHeight: Int): Boolean =
        if (canvasWidth > 0 && canvasHeight > 0 && canvasWidth != canvasHeight) {
            canvasHeight > canvasWidth
        } else {
            portraitHint ?: false
        }

    private fun applyTextPresentation(usePortraitSingleStage: Boolean) {
        portraitSingleStageDetails = usePortraitSingleStage
        if (usePortraitSingleStage) {
            stageOneTitleView.maxLines = 1
            stageOneTitleView.ellipsize = TextUtils.TruncateAt.END
            stageOneTitleView.gravity = Gravity.CENTER_HORIZONTAL
            stageOneTitleView.typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            stageOneTitleView.setTextColor(StandbyNotificationPolicy.COLOR_TITLE_PRIMARY_ARGB)

            stageOneSubtitleView.maxLines = StandbyNotificationPolicy.STAGE_TWO_BODY_MAX_LINES
            stageOneSubtitleView.ellipsize = TextUtils.TruncateAt.END
            stageOneSubtitleView.gravity = Gravity.CENTER_HORIZONTAL
            stageOneSubtitleView.setLineSpacing(0f, StandbyNotificationPolicy.STAGE_TWO_BODY_LINE_MULTIPLIER)
            stageOneSubtitleView.setTextColor(StandbyNotificationPolicy.COLOR_BODY_SOFT_ARGB)
            val targetTopMargin = (StandbyNotificationPolicy.STAGE_TWO_BODY_TOP_GAP_DP * density).roundToInt()
            (stageOneSubtitleView.layoutParams as? LinearLayout.LayoutParams)?.let { lp ->
                if (lp.topMargin != targetTopMargin) {
                    lp.topMargin = targetTopMargin
                    stageOneSubtitleView.layoutParams = lp
                }
            }
            stageTwoContentGroup.visibility = View.GONE
        } else {
            stageOneTitleView.maxLines = 1
            stageOneTitleView.ellipsize = TextUtils.TruncateAt.END
            stageOneTitleView.gravity = Gravity.CENTER_HORIZONTAL
            stageOneTitleView.typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            stageOneTitleView.setTextColor(StandbyNotificationPolicy.COLOR_TITLE_PRIMARY_ARGB)

            stageOneSubtitleView.maxLines = 1
            stageOneSubtitleView.ellipsize = TextUtils.TruncateAt.END
            stageOneSubtitleView.gravity = Gravity.CENTER_HORIZONTAL
            stageOneSubtitleView.setLineSpacing(0f, 1f)
            stageOneSubtitleView.setTextColor(StandbyNotificationPolicy.COLOR_BODY_SOFT_ARGB)
            val targetTopMargin = (StandbyNotificationPolicy.STAGE_ONE_SUBTITLE_TOP_GAP_DP * density).roundToInt()
            (stageOneSubtitleView.layoutParams as? LinearLayout.LayoutParams)?.let { lp ->
                if (lp.topMargin != targetTopMargin) {
                    lp.topMargin = targetTopMargin
                    stageOneSubtitleView.layoutParams = lp
                }
            }
            stageTwoContentGroup.visibility = if (boundSupportsStageTwo) View.VISIBLE else View.GONE
        }
    }

    fun bindPayload(
        payload: StandbyNotificationPayload,
        mainIcon: Drawable?,
        badgeIcon: Drawable?,
    ) {
        hasSubtitle = payload.shortSubtitle.isNotEmpty()
        boundPayloadMode = StandbyNotificationPolicy.sanitizeMode(payload.mode)
        boundSupportsStageTwo = payload.supportsStageTwo
        portraitSingleStageVerticalShiftPx = 0f
        mainIconOutline.circular = payload.useCircularAvatar
        mainIconView.setImageDrawable(mainIcon)
        mainIconView.invalidateOutline()

        if (payload.hasAppBadge && badgeIcon != null) {
            appBadgeView.setImageDrawable(badgeIcon)
            appBadgeView.visibility = View.VISIBLE
            appBadgeView.invalidateOutline()
        } else {
            appBadgeView.setImageDrawable(null)
            appBadgeView.visibility = View.GONE
        }

        stageOneTitleView.text = payload.primaryTitle
        if (payload.shortSubtitle.isNotEmpty()) {
            stageOneSubtitleView.text = payload.shortSubtitle
            stageOneSubtitleView.visibility = View.VISIBLE
        } else {
            stageOneSubtitleView.text = ""
            stageOneSubtitleView.visibility = View.GONE
        }

        if (payload.supportsStageTwo) {
            stageTwoMetaView.text = payload.metaText
            stageTwoHeadlineView.text = payload.primaryTitle
            if (payload.bodyText.isNotEmpty()) {
                stageTwoBodyView.text = payload.bodyText
                stageTwoBodyView.visibility = View.VISIBLE
            } else {
                stageTwoBodyView.text = ""
                stageTwoBodyView.visibility = View.GONE
            }
        } else {
            stageTwoMetaView.text = ""
            stageTwoHeadlineView.text = ""
            stageTwoBodyView.text = ""
        }

        val usePortraitSingleStage = StandbyNotificationPolicy.usesPortraitSingleStageDetails(
            isPortrait = resolveIsPortrait(width, height),
            mode = boundPayloadMode,
        )
        applyTextPresentation(usePortraitSingleStage)

        lastLayout = null
        requestLayout()
    }

    fun resolveLayoutMetrics(canvasWidth: Int, canvasHeight: Int): StandbyNotificationLayout {
        val safeW = canvasWidth.coerceAtLeast(1)
        val safeH = canvasHeight.coerceAtLeast(1)
        val existing = lastLayout
        if (existing != null && measuredWidth == safeW && measuredHeight == safeH) {
            return existing
        }
        val usePortraitSingleStage = StandbyNotificationPolicy.usesPortraitSingleStageDetails(
            isPortrait = safeH > safeW,
            mode = boundPayloadMode,
        )
        return StandbyNotificationPolicy.resolveLayout(
            canvasWidth = safeW.toFloat(),
            canvasHeight = safeH.toFloat(),
            cutoutLeft = cutoutInsets.left.toFloat(),
            cutoutRight = cutoutInsets.right.toFloat(),
            density = density,
            hasSubtitle = hasSubtitle,
            cutoutTop = cutoutInsets.top.toFloat(),
            cutoutBottom = cutoutInsets.bottom.toFloat(),
            portraitSingleStageDetails = usePortraitSingleStage,
        )
    }

    private inline fun applyQuantizedBlur(
        view: View,
        blurDp: Float,
        lastPx: Float,
        onAppliedChanged: (Boolean) -> Unit,
    ): Float {
        val quantizedPx = StandbyNotificationPolicy.quantizeBlurRadiusPx(blurDp * density)
        if (quantizedPx != lastPx) {
            if (quantizedPx <= 0f) {
                runCatching { view.setRenderEffect(null) }
                onAppliedChanged(false)
            } else {
                runCatching {
                    view.setRenderEffect(
                        RenderEffect.createBlurEffect(quantizedPx, quantizedPx, Shader.TileMode.DECAL),
                    )
                }
                onAppliedChanged(true)
            }
        }
        return quantizedPx
    }

    fun applyFrame(frame: StandbyNotificationFrame) {
        lastFrame = frame
        val layout = lastLayout ?: resolveLayoutMetrics(width, height)
        val iconSide = layout.stageOneIconSide

        iconContainer.pivotX = iconSide / 2f
        iconContainer.pivotY = iconSide / 2f
        iconContainer.translationX = frame.iconCenterX - iconSide / 2f
        iconContainer.translationY = frame.iconCenterY - iconSide / 2f + portraitSingleStageVerticalShiftPx
        iconContainer.scaleX = frame.iconScale
        iconContainer.scaleY = frame.iconScale
        iconContainer.alpha = frame.iconAlpha
        lastIconBlurPx = applyQuantizedBlur(iconContainer, frame.iconBlurRadiusDp, lastIconBlurPx) {
            isIconBlurAppliedForTest = it
        }

        if (appBadgeView.visibility == View.VISIBLE) {
            appBadgeView.pivotX = appBadgeView.width / 2f
            appBadgeView.pivotY = appBadgeView.height / 2f
            appBadgeView.scaleX = frame.appBadgeScale
            appBadgeView.scaleY = frame.appBadgeScale
            appBadgeView.alpha = frame.appBadgeAlpha
        }

        val stageOneWidth = stageOneTextGroup.measuredWidth.takeIf { it > 0 }?.toFloat()
            ?: layout.stageOneTextWidth
        stageOneTextGroup.pivotX = stageOneWidth / 2f
        stageOneTextGroup.pivotY = 0f
        stageOneTextGroup.translationY = 0f
        stageOneTextGroup.scaleX = 1f
        stageOneTextGroup.scaleY = 1f
        stageOneTextGroup.alpha = 1f
        lastStageOneTextBlurPx = applyQuantizedBlur(
            stageOneTextGroup,
            frame.stageOneTextBlurRadiusDp,
            lastStageOneTextBlurPx,
        ) {
            isStageOneTextBlurAppliedForTest = it
        }

        stageOneTitleView.pivotX = stageOneTitleView.width / 2f
        stageOneTitleView.pivotY = stageOneTitleView.height / 2f
        stageOneTitleView.translationY = frame.stageOneTextTranslationY
        stageOneTitleView.scaleX = frame.stageOneTextScale
        stageOneTitleView.scaleY = frame.stageOneTextScale
        stageOneTitleView.alpha = frame.stageOneTextAlpha

        stageOneSubtitleView.pivotX = stageOneSubtitleView.width / 2f
        stageOneSubtitleView.pivotY = stageOneSubtitleView.height / 2f
        stageOneSubtitleView.translationY = frame.stageOneSubtitleTranslationY
        stageOneSubtitleView.scaleX = frame.stageOneSubtitleScale
        stageOneSubtitleView.scaleY = frame.stageOneSubtitleScale
        stageOneSubtitleView.alpha = frame.stageOneSubtitleAlpha

        stageTwoContentGroup.pivotX = 0f
        stageTwoContentGroup.pivotY = stageTwoContentGroup.measuredHeight / 2f
        stageTwoContentGroup.translationY = frame.stageTwoContentTranslationY
        stageTwoContentGroup.scaleX = frame.stageTwoContentScale
        stageTwoContentGroup.scaleY = frame.stageTwoContentScale
        stageTwoContentGroup.alpha = if (frame.phase == StandbyNotificationPhase.EXITING) {
            frame.stageTwoContentAlpha
        } else {
            1f
        }
        lastStageTwoContentBlurPx = applyQuantizedBlur(
            stageTwoContentGroup,
            frame.stageTwoContentBlurRadiusDp,
            lastStageTwoContentBlurPx,
        ) {
            isStageTwoContentBlurAppliedForTest = it
        }

        stageTwoMetaView.pivotX = 0f
        stageTwoMetaView.pivotY = stageTwoMetaView.height / 2f
        stageTwoMetaView.translationX = frame.stageTwoMetaTranslationX
        stageTwoMetaView.translationY = frame.stageTwoMetaTranslationY
        stageTwoMetaView.scaleX = frame.stageTwoMetaScale
        stageTwoMetaView.scaleY = frame.stageTwoMetaScale
        stageTwoMetaView.alpha = frame.stageTwoMetaAlpha

        stageTwoHeadlineView.pivotX = 0f
        stageTwoHeadlineView.pivotY = stageTwoHeadlineView.height / 2f
        stageTwoHeadlineView.translationX = frame.stageTwoHeadlineTranslationX
        stageTwoHeadlineView.translationY = frame.stageTwoHeadlineTranslationY
        stageTwoHeadlineView.scaleX = frame.stageTwoHeadlineScale
        stageTwoHeadlineView.scaleY = frame.stageTwoHeadlineScale
        stageTwoHeadlineView.alpha = frame.stageTwoHeadlineAlpha

        stageTwoBodyView.pivotX = 0f
        stageTwoBodyView.pivotY = stageTwoBodyView.height / 2f
        stageTwoBodyView.translationX = frame.stageTwoBodyTranslationX
        stageTwoBodyView.translationY = frame.stageTwoBodyTranslationY
        stageTwoBodyView.scaleX = frame.stageTwoBodyScale
        stageTwoBodyView.scaleY = frame.stageTwoBodyScale
        stageTwoBodyView.alpha = frame.stageTwoBodyAlpha
    }

    fun clearContent() {
        lastFrame = null
        hasSubtitle = false
        boundPayloadMode = RootConstants.STANDBY_NOTIFICATION_MODE_OFF
        boundSupportsStageTwo = false
        portraitSingleStageDetails = false
        portraitSingleStageVerticalShiftPx = 0f
        lastLayout = null
        lastIconBlurPx = 0f
        lastStageOneTextBlurPx = 0f
        lastStageTwoContentBlurPx = 0f
        isIconBlurAppliedForTest = false
        isStageOneTextBlurAppliedForTest = false
        isStageTwoContentBlurAppliedForTest = false
        runCatching { iconContainer.setRenderEffect(null) }
        runCatching { stageOneTextGroup.setRenderEffect(null) }
        runCatching { stageTwoContentGroup.setRenderEffect(null) }
        appBadgeView.scaleX = 1f
        appBadgeView.scaleY = 1f
        appBadgeView.alpha = 1f
        stageOneTitleView.translationY = 0f
        stageOneTitleView.scaleX = 1f
        stageOneTitleView.scaleY = 1f
        stageOneTitleView.alpha = 1f
        stageOneSubtitleView.translationY = 0f
        stageOneSubtitleView.scaleX = 1f
        stageOneSubtitleView.scaleY = 1f
        stageOneSubtitleView.alpha = 1f
        listOf(stageTwoMetaView, stageTwoHeadlineView, stageTwoBodyView).forEach { view ->
            view.translationX = 0f
            view.translationY = 0f
            view.scaleX = 1f
            view.scaleY = 1f
            view.alpha = 1f
        }
        mainIconView.setImageDrawable(null)
        appBadgeView.setImageDrawable(null)
        appBadgeView.visibility = View.GONE
        stageOneTitleView.text = ""
        stageOneSubtitleView.text = ""
        stageTwoMetaView.text = ""
        stageTwoHeadlineView.text = ""
        stageTwoBodyView.text = ""
        applyTextPresentation(false)
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val w = MeasureSpec.getSize(widthMeasureSpec).coerceAtLeast(1)
        val h = MeasureSpec.getSize(heightMeasureSpec).coerceAtLeast(1)
        val isPortrait = h > w
        portraitHint = isPortrait
        val usePortraitSingleStage = StandbyNotificationPolicy.usesPortraitSingleStageDetails(
            isPortrait = isPortrait,
            mode = boundPayloadMode,
        )
        applyTextPresentation(usePortraitSingleStage)
        val layout = StandbyNotificationPolicy.resolveLayout(
            canvasWidth = w.toFloat(),
            canvasHeight = h.toFloat(),
            cutoutLeft = cutoutInsets.left.toFloat(),
            cutoutRight = cutoutInsets.right.toFloat(),
            density = density,
            hasSubtitle = hasSubtitle,
            cutoutTop = cutoutInsets.top.toFloat(),
            cutoutBottom = cutoutInsets.bottom.toFloat(),
            portraitSingleStageDetails = usePortraitSingleStage,
        )
        lastLayout = layout

        stageOneTitleView.setTextSize(TypedValue.COMPLEX_UNIT_SP, layout.stageOneTitleSizeSp)
        stageOneSubtitleView.setTextSize(TypedValue.COMPLEX_UNIT_SP, layout.stageOneSubtitleSizeSp)
        stageTwoMetaView.setTextSize(TypedValue.COMPLEX_UNIT_SP, layout.stageTwoMetaSizeSp)
        stageTwoHeadlineView.setTextSize(TypedValue.COMPLEX_UNIT_SP, layout.stageTwoHeadlineSizeSp)
        stageTwoBodyView.setTextSize(TypedValue.COMPLEX_UNIT_SP, layout.stageTwoBodySizeSp)

        val iconSidePx = layout.stageOneIconSide.roundToInt().coerceAtLeast(1)
        val badgeSidePx = (layout.stageOneIconSide * StandbyNotificationPolicy.APP_BADGE_SIZE_FRACTION)
            .roundToInt()
            .coerceAtLeast(1)
        (appBadgeView.layoutParams as? FrameLayout.LayoutParams)?.let { lp ->
            if (lp.width != badgeSidePx || lp.height != badgeSidePx) {
                lp.width = badgeSidePx
                lp.height = badgeSidePx
                appBadgeView.layoutParams = lp
            }
        }
        iconContainer.measure(
            MeasureSpec.makeMeasureSpec(iconSidePx, MeasureSpec.EXACTLY),
            MeasureSpec.makeMeasureSpec(iconSidePx, MeasureSpec.EXACTLY),
        )

        val stageOneW = layout.stageOneTextWidth.roundToInt().coerceAtLeast(1)
        val maxStageOneH = if (usePortraitSingleStage) {
            val topClearance = max(
                StandbyNotificationPolicy.SAFE_VERTICAL_MARGIN_DP * density,
                cutoutInsets.top.coerceAtLeast(0).toFloat() +
                    StandbyNotificationPolicy.SAFE_VERTICAL_MARGIN_DP * density,
            )
            val bottomClearance = max(
                StandbyNotificationPolicy.SAFE_VERTICAL_MARGIN_DP * density,
                cutoutInsets.bottom.coerceAtLeast(0).toFloat() +
                    StandbyNotificationPolicy.SAFE_VERTICAL_MARGIN_DP * density,
            )
            val iconToTextGap = (layout.stageOneTextTop - (layout.stageOneIconCenterY + layout.stageOneIconSide / 2f))
                .coerceAtLeast(0f)
            (h - topClearance - bottomClearance - layout.stageOneIconSide - iconToTextGap)
                .roundToInt()
                .coerceAtLeast(1)
        } else {
            h
        }
        stageOneTextGroup.measure(
            MeasureSpec.makeMeasureSpec(stageOneW, MeasureSpec.EXACTLY),
            MeasureSpec.makeMeasureSpec(maxStageOneH, MeasureSpec.AT_MOST),
        )

        val stageTwoW = layout.stageTwoTextWidth.roundToInt().coerceAtLeast(1)
        val maxContentH = (h - (24f * density).roundToInt()).coerceAtLeast(1)
        stageTwoContentGroup.measure(
            MeasureSpec.makeMeasureSpec(stageTwoW, MeasureSpec.EXACTLY),
            MeasureSpec.makeMeasureSpec(maxContentH, MeasureSpec.AT_MOST),
        )

        setMeasuredDimension(w, h)
    }

    override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
        val w = (r - l).coerceAtLeast(1)
        val h = (b - t).coerceAtLeast(1)
        val layout = lastLayout ?: resolveLayoutMetrics(w, h)
        lastLayout = layout

        val iconSidePx = layout.stageOneIconSide.roundToInt().coerceAtLeast(1)
        iconContainer.layout(0, 0, iconSidePx, iconSidePx)

        val stageOneW = stageOneTextGroup.measuredWidth.coerceAtLeast(1)
        val stageOneH = stageOneTextGroup.measuredHeight.coerceAtLeast(0)
        portraitSingleStageVerticalShiftPx = if (portraitSingleStageDetails) {
            StandbyNotificationPolicy.resolvePortraitSingleStageVerticalShift(
                canvasHeight = h.toFloat(),
                stageOneIconCenterY = layout.stageOneIconCenterY,
                stageOneIconSide = layout.stageOneIconSide,
                stageOneTextTop = layout.stageOneTextTop,
                measuredTextHeight = stageOneH.toFloat(),
                cutoutTop = cutoutInsets.top.toFloat(),
                cutoutBottom = cutoutInsets.bottom.toFloat(),
                density = density,
            )
        } else {
            0f
        }
        val stageOneLeft = ((w - stageOneW) / 2f).roundToInt()
        val stageOneTop = (layout.stageOneTextTop + portraitSingleStageVerticalShiftPx).roundToInt()
        stageOneTextGroup.layout(stageOneLeft, stageOneTop, stageOneLeft + stageOneW, stageOneTop + stageOneH)

        val stageTwoW = stageTwoContentGroup.measuredWidth.coerceAtLeast(1)
        val stageTwoH = stageTwoContentGroup.measuredHeight.coerceAtLeast(0)
        val stageTwoLeft = layout.stageTwoTextLeft.roundToInt()
        val stageTwoTop = ((h - stageTwoH) / 2f).roundToInt()
        stageTwoContentGroup.layout(
            stageTwoLeft,
            stageTwoTop,
            stageTwoLeft + stageTwoW,
            stageTwoTop + stageTwoH,
        )

        lastFrame?.let(::applyFrame)
    }
}

/** 位于 `StandbyRootView` 顶层的通知遮罩与横屏画布容器。 */
internal class StandbyNotificationLayer(context: Context) : FrameLayout(context) {
    val scrimView = View(context).apply {
        setBackgroundColor(Color.BLACK)
        alpha = 0f
        isClickable = false
        isFocusable = false
    }
    val notificationCanvas = StandbyNotificationCanvas(context)

    init {
        clipChildren = false
        clipToPadding = false
        isClickable = false
        isFocusable = false
        visibility = View.GONE
        addView(scrimView, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
        addView(notificationCanvas, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
    }

    fun updateCutoutInsets(
        insets: StandbyLandscapeCutoutInsets,
        requestRelayout: Boolean = true,
    ) {
        notificationCanvas.updateCutoutInsets(insets, requestRelayout = requestRelayout)
    }

    fun bindPayload(
        payload: StandbyNotificationPayload,
        mainIcon: Drawable?,
        badgeIcon: Drawable?,
    ) {
        val containerW = width.takeIf { it > 0 } ?: measuredWidth.takeIf { it > 0 } ?: resources.displayMetrics.widthPixels.coerceAtLeast(1)
        val containerH = height.takeIf { it > 0 } ?: measuredHeight.takeIf { it > 0 } ?: resources.displayMetrics.heightPixels.coerceAtLeast(1)
        val geometry = resolveCanvasGeometry?.invoke(containerW, containerH)
            ?: StandbyAodPolicy.resolveCanvasGeometry(containerW, containerH)
        notificationCanvas.setPortraitHint(geometry.displayOrientation == StandbyDisplayOrientation.PORTRAIT)
        notificationCanvas.bindPayload(payload, mainIcon, badgeIcon)
    }

    internal var resolveCanvasGeometry: ((Int, Int) -> StandbyCanvasGeometry)? = null

    fun resolveLayoutMetrics(containerW: Int, containerH: Int): StandbyNotificationLayout {
        val geometry = resolveCanvasGeometry?.invoke(containerW, containerH)
            ?: StandbyAodPolicy.resolveCanvasGeometry(containerW, containerH)
        return notificationCanvas.resolveLayoutMetrics(geometry.canvasWidth, geometry.canvasHeight)
    }

    fun applyFrame(frame: StandbyNotificationFrame) {
        scrimView.alpha = frame.scrimAlpha
        notificationCanvas.applyFrame(frame)
    }

    fun resetAndHide() {
        scrimView.alpha = 0f
        notificationCanvas.clearContent()
        visibility = View.GONE
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val width = MeasureSpec.getSize(widthMeasureSpec).coerceAtLeast(1)
        val height = MeasureSpec.getSize(heightMeasureSpec).coerceAtLeast(1)
        scrimView.measure(
            MeasureSpec.makeMeasureSpec(width, MeasureSpec.EXACTLY),
            MeasureSpec.makeMeasureSpec(height, MeasureSpec.EXACTLY),
        )
        val geometry = resolveCanvasGeometry?.invoke(width, height)
            ?: StandbyAodPolicy.resolveCanvasGeometry(width, height)
        notificationCanvas.measure(
            MeasureSpec.makeMeasureSpec(geometry.canvasWidth, MeasureSpec.EXACTLY),
            MeasureSpec.makeMeasureSpec(geometry.canvasHeight, MeasureSpec.EXACTLY),
        )
        setMeasuredDimension(width, height)
    }

    override fun onLayout(changed: Boolean, left: Int, top: Int, right: Int, bottom: Int) {
        val width = (right - left).coerceAtLeast(1)
        val height = (bottom - top).coerceAtLeast(1)
        scrimView.layout(0, 0, width, height)

        val geometry = resolveCanvasGeometry?.invoke(width, height)
            ?: StandbyAodPolicy.resolveCanvasGeometry(width, height)
        val childLeft = (width - geometry.canvasWidth) / 2
        val childTop = (height - geometry.canvasHeight) / 2
        notificationCanvas.layout(
            childLeft,
            childTop,
            childLeft + geometry.canvasWidth,
            childTop + geometry.canvasHeight,
        )
        notificationCanvas.pivotX = geometry.pivotX
        notificationCanvas.pivotY = geometry.pivotY
        notificationCanvas.rotation = geometry.rotationDegrees
        pivotX = width / 2f
        pivotY = height / 2f
    }
}
