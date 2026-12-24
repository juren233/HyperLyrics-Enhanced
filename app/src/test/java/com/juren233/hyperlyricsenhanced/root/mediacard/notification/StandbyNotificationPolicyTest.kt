/* Copyright 2026 juren233 */
package com.juren233.hyperlyricsenhanced.root.mediacard.notification

import com.juren233.hyperlyricsenhanced.common.RootConstants
import java.util.Locale
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class StandbyNotificationPolicyTest {

    private fun baseCandidate(
        key: String = "0|com.tencent.mm|1|null|10001",
        packageName: String = "com.tencent.mm",
        appName: String = "微信",
        title: String = "林间微风",
        text: String = "今晚八点半音乐会见",
        isMessagingStyle: Boolean = true,
        hasAvatarIcon: Boolean = true,
        hasMediaSession: Boolean = false,
        isOngoing: Boolean = false,
        isForegroundService: Boolean = false,
        isGroupSummary: Boolean = false,
        isOnlyAlertOnce: Boolean = false,
        importance: Int = StandbyNotificationPolicy.IMPORTANCE_DEFAULT,
        isAmbient: Boolean = false,
        matchesInterruptionFilter: Boolean = true,
    ) = StandbyNotificationCandidate(
        key = key,
        packageName = packageName,
        appName = appName,
        title = title,
        text = text,
        isMessagingStyle = isMessagingStyle,
        hasAvatarIcon = hasAvatarIcon,
        hasMediaSession = hasMediaSession,
        isOngoing = isOngoing,
        isForegroundService = isForegroundService,
        isGroupSummary = isGroupSummary,
        isOnlyAlertOnce = isOnlyAlertOnce,
        importance = importance,
        isAmbient = isAmbient,
        matchesInterruptionFilter = matchesInterruptionFilter,
    )

    @Test
    fun `sanitizeMode accepts valid modes and falls back to off`() {
        assertEquals(
            RootConstants.STANDBY_NOTIFICATION_MODE_OFF,
            StandbyNotificationPolicy.sanitizeMode(RootConstants.STANDBY_NOTIFICATION_MODE_OFF),
        )
        assertEquals(
            RootConstants.STANDBY_NOTIFICATION_MODE_ICON_AND_APP,
            StandbyNotificationPolicy.sanitizeMode(RootConstants.STANDBY_NOTIFICATION_MODE_ICON_AND_APP),
        )
        assertEquals(
            RootConstants.STANDBY_NOTIFICATION_MODE_CONTENT,
            StandbyNotificationPolicy.sanitizeMode(RootConstants.STANDBY_NOTIFICATION_MODE_CONTENT),
        )
        assertEquals(
            RootConstants.STANDBY_NOTIFICATION_MODE_OFF,
            StandbyNotificationPolicy.sanitizeMode(-1),
        )
        assertEquals(
            RootConstants.STANDBY_NOTIFICATION_MODE_OFF,
            StandbyNotificationPolicy.sanitizeMode(99),
        )
        assertFalse(StandbyNotificationPolicy.isEnabled(RootConstants.STANDBY_NOTIFICATION_MODE_OFF))
        assertTrue(StandbyNotificationPolicy.isEnabled(RootConstants.STANDBY_NOTIFICATION_MODE_ICON_AND_APP))
        assertTrue(StandbyNotificationPolicy.isEnabled(RootConstants.STANDBY_NOTIFICATION_MODE_CONTENT))
    }

    @Test
    fun `strict whitelist rejects everything when empty and only allows checked packages`() {
        val emptyWhitelist = StandbyNotificationPolicy.normalizeWhitelist(emptySet())
        assertTrue(emptyWhitelist.isEmpty())
        assertFalse(StandbyNotificationPolicy.isPackageWhitelisted("com.tencent.mm", emptyWhitelist))
        assertFalse(
            StandbyNotificationPolicy.shouldDisplay(
                mode = RootConstants.STANDBY_NOTIFICATION_MODE_CONTENT,
                whitelist = emptyWhitelist,
                candidate = baseCandidate(),
            ),
        )

        val whitelist = StandbyNotificationPolicy.normalizeWhitelist(listOf(" com.tencent.mm ", "", "  "))
        assertEquals(setOf("com.tencent.mm"), whitelist)
        assertTrue(StandbyNotificationPolicy.isPackageWhitelisted("com.tencent.mm", whitelist))
        assertFalse(StandbyNotificationPolicy.isPackageWhitelisted("com.eg.android.AlipayGphone", whitelist))
    }

    @Test
    fun `shouldDisplay filters noise notifications and enforces dedupe`() {
        val whitelist = setOf("com.tencent.mm", StandbyNotificationPolicy.MODULE_PACKAGE_NAME)
        val mode = RootConstants.STANDBY_NOTIFICATION_MODE_CONTENT

        assertEquals(
            "mode_off",
            StandbyNotificationPolicy.evaluateSuppressionReason(
                mode = RootConstants.STANDBY_NOTIFICATION_MODE_OFF,
                whitelist = whitelist,
                candidate = baseCandidate(),
            ),
        )
        assertEquals(
            "group_summary",
            StandbyNotificationPolicy.evaluateSuppressionReason(
                mode = mode,
                whitelist = whitelist,
                candidate = baseCandidate(isGroupSummary = true),
            ),
        )
        assertEquals(
            null,
            StandbyNotificationPolicy.evaluateSuppressionReason(
                mode = mode,
                whitelist = whitelist,
                candidate = baseCandidate(),
            ),
        )
        assertTrue(StandbyNotificationPolicy.shouldDisplay(mode, whitelist, baseCandidate()))
        assertFalse(
            StandbyNotificationPolicy.shouldDisplay(
                mode = RootConstants.STANDBY_NOTIFICATION_MODE_OFF,
                whitelist = whitelist,
                candidate = baseCandidate(),
            ),
        )
        assertFalse(
            StandbyNotificationPolicy.shouldDisplay(
                mode = mode,
                whitelist = whitelist,
                candidate = baseCandidate(packageName = StandbyNotificationPolicy.MODULE_PACKAGE_NAME),
            ),
        )
        assertFalse(
            StandbyNotificationPolicy.shouldDisplay(
                mode = mode,
                whitelist = whitelist,
                candidate = baseCandidate(hasMediaSession = true),
            ),
        )
        assertFalse(
            StandbyNotificationPolicy.shouldDisplay(
                mode = mode,
                whitelist = whitelist,
                candidate = baseCandidate(isOngoing = true),
            ),
        )
        assertFalse(
            StandbyNotificationPolicy.shouldDisplay(
                mode = mode,
                whitelist = whitelist,
                candidate = baseCandidate(isForegroundService = true),
            ),
        )
        assertFalse(
            StandbyNotificationPolicy.shouldDisplay(
                mode = mode,
                whitelist = whitelist,
                candidate = baseCandidate(isGroupSummary = true),
            ),
        )
        assertFalse(
            StandbyNotificationPolicy.shouldDisplay(
                mode = mode,
                whitelist = whitelist,
                candidate = baseCandidate(importance = StandbyNotificationPolicy.IMPORTANCE_DEFAULT - 1),
            ),
        )
        assertFalse(
            StandbyNotificationPolicy.shouldDisplay(
                mode = mode,
                whitelist = whitelist,
                candidate = baseCandidate(isAmbient = true),
            ),
        )
        assertFalse(
            StandbyNotificationPolicy.shouldDisplay(
                mode = mode,
                whitelist = whitelist,
                candidate = baseCandidate(matchesInterruptionFilter = false),
            ),
        )

        val tracker = StandbyNotificationDedupeTracker(dedupeWindowMs = 10_000L)
        val first = baseCandidate(key = "msg-1", title = "Alice", text = "Hello")
        assertTrue(StandbyNotificationPolicy.shouldDisplay(mode, whitelist, first, tracker, nowUptimeMs = 1_000L))
        tracker.recordShown(first, nowUptimeMs = 1_000L)

        // 同 key 且同内容在去重窗口内被拦截。
        assertFalse(StandbyNotificationPolicy.shouldDisplay(mode, whitelist, first, tracker, nowUptimeMs = 5_000L))
        // 超过去重窗口且非 ONLY_ALERT_ONCE 可再次提醒。
        assertTrue(StandbyNotificationPolicy.shouldDisplay(mode, whitelist, first, tracker, nowUptimeMs = 12_000L))

        // ONLY_ALERT_ONCE 静默刷新即使超时也不重复弹窗，直到正文变化。
        val onlyOnce = first.copy(isOnlyAlertOnce = true)
        assertFalse(StandbyNotificationPolicy.shouldDisplay(mode, whitelist, onlyOnce, tracker, nowUptimeMs = 20_000L))
        val updatedContent = onlyOnce.copy(text = "New message!")
        assertTrue(StandbyNotificationPolicy.shouldDisplay(mode, whitelist, updatedContent, tracker, nowUptimeMs = 20_000L))
    }

    @Test
    fun `privacy mode strips title, body, and avatar and disables stage two`() {
        val payload = StandbyNotificationPolicy.buildPayload(
            mode = RootConstants.STANDBY_NOTIFICATION_MODE_ICON_AND_APP,
            candidate = baseCandidate(
                appName = "微信",
                title = "绝密联系人",
                text = "绝密验证码 123456",
                hasAvatarIcon = true,
            ),
            locale = Locale.SIMPLIFIED_CHINESE,
        )
        assertEquals("微信", payload.primaryTitle)
        assertEquals("", payload.shortSubtitle)
        assertEquals("", payload.metaText)
        assertEquals("", payload.bodyText)
        assertFalse(payload.useCircularAvatar)
        assertFalse(payload.hasAppBadge)
        assertFalse(payload.supportsStageTwo)
    }

    @Test
    fun `content mode builds circular avatar with app badge and localized meta line`() {
        val zhPayload = StandbyNotificationPolicy.buildPayload(
            mode = RootConstants.STANDBY_NOTIFICATION_MODE_CONTENT,
            candidate = baseCandidate(
                appName = "微信",
                title = "林间微风",
                text = "演出八点半开始",
                hasAvatarIcon = true,
            ),
            locale = Locale.SIMPLIFIED_CHINESE,
        )
        assertEquals("林间微风", zhPayload.primaryTitle)
        assertEquals("演出八点半开始", zhPayload.shortSubtitle)
        assertEquals("微信 · 刚刚", zhPayload.metaText)
        assertEquals("演出八点半开始", zhPayload.bodyText)
        assertTrue(zhPayload.useCircularAvatar)
        assertTrue(zhPayload.hasAppBadge)
        assertTrue(zhPayload.supportsStageTwo)

        val enPayload = StandbyNotificationPolicy.buildPayload(
            mode = RootConstants.STANDBY_NOTIFICATION_MODE_CONTENT,
            candidate = baseCandidate(
                appName = "Messages",
                title = "Alex Lin",
                text = "See you tonight",
                hasAvatarIcon = false,
            ),
            locale = Locale.ENGLISH,
        )
        assertEquals("Messages · now", enPayload.metaText)
        assertFalse(enPayload.useCircularAvatar)
        assertFalse(enPayload.hasAppBadge)
        assertTrue(enPayload.supportsStageTwo)

        // 若无正文且标题等于应用名，跳过阶段二避免左右空白。
        val redundantPayload = StandbyNotificationPolicy.buildPayload(
            mode = RootConstants.STANDBY_NOTIFICATION_MODE_CONTENT,
            candidate = baseCandidate(appName = "提醒", title = "提醒", text = ""),
            locale = Locale.SIMPLIFIED_CHINESE,
        )
        assertFalse(redundantPayload.supportsStageTwo)
    }

    @Test
    fun `timeline and frame math verify physical springs, rack focus, cascade, breathing, staggered exit, and chained transition`() {
        val layout = StandbyNotificationPolicy.resolveLayout(
            canvasWidth = 860f,
            canvasHeight = 393f,
            cutoutLeft = 40f,
            cutoutRight = 0f,
            density = 1f,
            hasSubtitle = true,
        )
        assertTrue(layout.stageTwoIconCenterX > 40f)
        assertTrue(layout.stageTwoTextLeft > layout.stageTwoIconCenterX + layout.stageTwoIconSide / 2f)
        assertTrue(layout.stageTwoIconSide < layout.stageOneIconSide)
        assertEquals(StandbyNotificationPolicy.STAGE_TWO_META_SIZE_SP, layout.stageTwoMetaSizeSp, 0.01f)
        assertEquals(StandbyNotificationPolicy.STAGE_TWO_HEADLINE_SIZE_SP, layout.stageTwoHeadlineSizeSp, 0.01f)
        assertEquals(StandbyNotificationPolicy.STAGE_TWO_BODY_SIZE_SP, layout.stageTwoBodySizeSp, 0.01f)
        assertEquals(layout.stageTwoHeadlineSizeSp, layout.stageTwoBodySizeSp, 0.01f)
        assertTrue(layout.stageTwoHeadlineSizeSp > layout.stageTwoMetaSizeSp)

        // 1. 灵动且不急促的物理弹簧曲线：起点 0、终点 1，明显柔弹（~10%~13%）带极柔微缓冲落定，Y 与缩放解耦。
        assertEquals(0f, StandbyNotificationPolicy.springBounceEase(0f), 0.0001f)
        assertEquals(1f, StandbyNotificationPolicy.springBounceEase(1f), 0.0001f)
        val scaleSpringPeak = (1..80).maxOf { StandbyNotificationPolicy.springBounceEase(it / 80f) }
        val ySpringPeak = (1..80).maxOf {
            StandbyNotificationPolicy.dampedSpring(
                it / 80f,
                StandbyNotificationPolicy.ICON_Y_SPRING_DAMPING,
                StandbyNotificationPolicy.ICON_Y_SPRING_OMEGA,
            )
        }
        assertTrue("主图标缩放弹簧应具备更明显灵动的回弹感: peak=$scaleSpringPeak", scaleSpringPeak in 1.10f..1.14f)
        assertTrue("主图标 Y 弹簧应具备更明显灵动的回弹感: peak=$ySpringPeak", ySpringPeak in 1.09f..1.13f)

        // 模糊半径量化避免逐帧重建过多 RenderEffect。
        assertEquals(0f, StandbyNotificationPolicy.quantizeBlurRadiusPx(0.05f), 0.001f)
        assertEquals(12f, StandbyNotificationPolicy.quantizeBlurRadiusPx(12.3f, stepPx = 1f), 0.001f)

        // 2. 单段模式（ICON_AND_APP）：验证角标延迟微弹簧、移焦对焦、呼吸首尾连续、错峰退场。
        val singleTimeline = StandbyNotificationPolicy.buildTimeline(supportsStageTwo = false)
        assertFalse(singleTimeline.supportsStageTwo)

        // 50ms 时缩放已启动（40ms 起），Y 尚未启动（65ms 起），角标尚未启动（165ms 起），且图标带初始柔焦。
        val earlyEnter = StandbyNotificationPolicy.evaluateFrame(50f, singleTimeline, layout, density = 1f)
        assertEquals(StandbyNotificationPhase.STAGE_ONE_ENTER, earlyEnter.phase)
        assertTrue(earlyEnter.iconAlpha > 0f)
        assertTrue(earlyEnter.iconScale > StandbyNotificationPolicy.STAGE_ONE_START_SCALE)
        assertEquals(
            layout.stageOneIconCenterY + StandbyNotificationPolicy.STAGE_ONE_START_OFFSET_Y_DP,
            earlyEnter.iconCenterY,
            0.01f,
        )
        assertEquals(0f, earlyEnter.appBadgeAlpha, 0.001f)
        assertTrue("入场初期主图标应带 Rack Focus 柔焦", earlyEnter.iconBlurRadiusDp > 3f)

        // 190ms 时：主标题已启动（170ms 起），副标题尚未启动（235ms 起），角标已启动（165ms 起）。
        val titleBeforeSubtitle = StandbyNotificationPolicy.evaluateFrame(190f, singleTimeline, layout, density = 1f)
        assertTrue(titleBeforeSubtitle.stageOneTextAlpha > 0f)
        assertEquals(0f, titleBeforeSubtitle.stageOneSubtitleAlpha, 0.001f)
        assertTrue(titleBeforeSubtitle.appBadgeAlpha > 0f)
        assertTrue(titleBeforeSubtitle.stageOneTextBlurRadiusDp > 0f)

        // 阶段一中后段检查明显灵动的回弹感（主图标缩放 ~1.06x、角标 ~1.09x）。
        val iconScalePeak = (50..880 step 10).maxOf {
            StandbyNotificationPolicy.evaluateFrame(it.toFloat(), singleTimeline, layout, density = 1f).iconScale
        }
        val badgeScalePeak = (170..880 step 10).maxOf {
            StandbyNotificationPolicy.evaluateFrame(it.toFloat(), singleTimeline, layout, density = 1f).appBadgeScale
        }
        assertTrue("入场主图标缩放应有明显灵动的回弹: $iconScalePeak", iconScalePeak in 1.05f..1.075f)
        assertTrue("角标微弹簧应有明显俏皮的回弹: $badgeScalePeak", badgeScalePeak in 1.075f..1.105f)

        // 阶段一停留期：sin² 包络起点与终点呼吸偏移严格为 0，中点轻柔缩放呼吸且 Y 不上下晃动。
        val stageOneHoldStart = StandbyNotificationPolicy.evaluateFrame(
            singleTimeline.enterDurationMs.toFloat(),
            singleTimeline,
            layout,
            density = 1f,
        )
        assertEquals(StandbyNotificationPhase.STAGE_ONE_HOLD, stageOneHoldStart.phase)
        assertEquals(1f, stageOneHoldStart.iconScale, 0.0001f)
        assertEquals(layout.stageOneIconCenterY, stageOneHoldStart.iconCenterY, 0.0001f)
        assertEquals(0f, stageOneHoldStart.iconBlurRadiusDp, 0.001f)
        assertEquals(0f, stageOneHoldStart.stageOneTextBlurRadiusDp, 0.001f)
        assertEquals(StandbyNotificationPolicy.STAGE_ONE_SCRIM_ALPHA, stageOneHoldStart.scrimAlpha, 0.001f)
        assertEquals(StandbyNotificationPolicy.UNDERLAY_MIN_SCALE, stageOneHoldStart.underlayScale, 0.001f)

        val stageOneHoldMid = StandbyNotificationPolicy.evaluateFrame(
            singleTimeline.enterDurationMs + singleTimeline.stageOneHoldDurationMs * 0.5f,
            singleTimeline,
            layout,
            density = 1f,
        )
        assertTrue(stageOneHoldMid.iconScale > 1.003f)
        assertEquals(layout.stageOneIconCenterY, stageOneHoldMid.iconCenterY, 0.001f)

        val stageOneHoldEnd = StandbyNotificationPolicy.evaluateFrame(
            singleTimeline.exitStartMs - 0.05f,
            singleTimeline,
            layout,
            density = 1f,
        )
        assertEquals(1f, stageOneHoldEnd.iconScale, 0.001f)
        assertEquals(layout.stageOneIconCenterY, stageOneHoldEnd.iconCenterY, 0.001f)

        // 错峰退场：exitP = 0.65 时前景已完全透明（= 0），背景仍在清糊唤醒中（blur > 0, scrim > 0）。
        val exitStaggerCheck = StandbyNotificationPolicy.evaluateFrame(
            singleTimeline.exitStartMs + singleTimeline.exitDurationMs * 0.65f,
            singleTimeline,
            layout,
            density = 1f,
        )
        assertEquals(StandbyNotificationPhase.EXITING, exitStaggerCheck.phase)
        assertEquals(0f, exitStaggerCheck.iconAlpha, 0.0001f)
        assertEquals(0f, exitStaggerCheck.stageOneTextAlpha, 0.0001f)
        assertTrue(exitStaggerCheck.blurRadiusDp > 1f)
        assertTrue(exitStaggerCheck.scrimAlpha > 0.05f)
        assertTrue(exitStaggerCheck.underlayScale < 0.995f)

        val singleExitEnd = StandbyNotificationPolicy.evaluateFrame(
            singleTimeline.totalDurationMs - 1f,
            singleTimeline,
            layout,
            density = 1f,
        )
        assertEquals(StandbyNotificationPhase.EXITING, singleExitEnd.phase)
        assertTrue(singleExitEnd.blurFraction < 0.05f)
        assertTrue(singleExitEnd.scrimAlpha < 0.05f)
        assertTrue(singleExitEnd.underlayScale > 0.99f)

        // 3. 两段模式（CONTENT）：验证“先图标左移落位，紧接渐显详情”两拍编排，零重叠且衔接利落。
        val twoStage = StandbyNotificationPolicy.buildTimeline(supportsStageTwo = true)
        assertTrue(twoStage.supportsStageTwo)

        // 第一拍中段（expandElapsed = 260ms，图标在途中并带轻柔弧线微抬）：阶段二三行文案必须全为 0，绝不抢显重叠！
        val expandIconMid = StandbyNotificationPolicy.evaluateFrame(
            twoStage.expandStartMs + StandbyNotificationPolicy.EXPAND_ICON_DURATION_MS * 0.5f,
            twoStage,
            layout,
            density = 1f,
        )
        assertEquals(StandbyNotificationPhase.EXPANDING, expandIconMid.phase)
        assertTrue(expandIconMid.iconCenterX < layout.stageOneIconCenterX)
        assertTrue(expandIconMid.iconCenterX > layout.stageTwoIconCenterX)
        assertTrue(expandIconMid.iconScale < 1f)
        assertEquals(0f, expandIconMid.stageTwoMetaAlpha, 0.0001f)
        assertEquals(0f, expandIconMid.stageTwoHeadlineAlpha, 0.0001f)
        assertEquals(0f, expandIconMid.stageTwoBodyAlpha, 0.0001f)
        val springAtMid = StandbyNotificationPolicy.dampedSpring(
            0.5f,
            StandbyNotificationPolicy.EXPAND_ICON_SPRING_DAMPING,
            StandbyNotificationPolicy.EXPAND_ICON_SPRING_OMEGA,
        )
        val linearYAtMid = StandbyAodPolicy.lerp(layout.stageOneIconCenterY, layout.stageTwoIconCenterY, springAtMid)
        assertTrue("图标移位中点应带有轻柔弧线微抬: y=${expandIconMid.iconCenterY} linear=$linearYAtMid", expandIconMid.iconCenterY < linearYAtMid - 3f)

        // 详情渐显启动瞬间（400ms）：图标必须已抵达左侧阅读位（误差 < 5px），此时 Meta 才开始淡入，Headline/Body 仍为 0。
        val expandBeforeMeta = StandbyNotificationPolicy.evaluateFrame(
            twoStage.expandStartMs + StandbyNotificationPolicy.STAGE_TWO_META_DELAY_MS - 1f,
            twoStage,
            layout,
            density = 1f,
        )
        assertEquals(0f, expandBeforeMeta.stageTwoMetaAlpha, 0.0001f)
        assertEquals(layout.stageTwoIconCenterX, expandBeforeMeta.iconCenterX, 5f)

        val expand425 = StandbyNotificationPolicy.evaluateFrame(
            twoStage.expandStartMs + 425f,
            twoStage,
            layout,
            density = 1f,
        )
        assertEquals(0f, expand425.stageOneTextAlpha, 0.001f)
        assertTrue(expand425.stageTwoMetaAlpha > 0f)
        assertEquals(0f, expand425.stageTwoHeadlineAlpha, 0.001f)
        assertEquals(0f, expand425.stageTwoBodyAlpha, 0.001f)

        // 475ms：Meta & Headline 已启动（450ms 起），Body 尚未启动（500ms 起）。
        val expand475 = StandbyNotificationPolicy.evaluateFrame(
            twoStage.expandStartMs + 475f,
            twoStage,
            layout,
            density = 1f,
        )
        assertTrue(expand475.stageTwoMetaAlpha > 0f)
        assertTrue(expand475.stageTwoHeadlineAlpha > 0f)
        assertEquals(0f, expand475.stageTwoBodyAlpha, 0.001f)

        // 560ms：三行全部浮现级联中，图标已彻底停稳。
        val expand560 = StandbyNotificationPolicy.evaluateFrame(
            twoStage.expandStartMs + 560f,
            twoStage,
            layout,
            density = 1f,
        )
        assertEquals(layout.stageTwoIconCenterX, expand560.iconCenterX, 0.01f)
        assertTrue(expand560.stageTwoBodyAlpha > 0f)

        // 阶段二停留期起点精确 C1 收齐（0 偏移、scale 1、alpha 1），中点有极克制缩放呼吸且无 Y 晃动。
        val stageTwoStart = StandbyNotificationPolicy.evaluateFrame(
            twoStage.stageTwoHoldStartMs.toFloat(),
            twoStage,
            layout,
            density = 1f,
        )
        assertEquals(StandbyNotificationPhase.STAGE_TWO_HOLD, stageTwoStart.phase)
        assertEquals(StandbyNotificationPolicy.STAGE_TWO_SCRIM_ALPHA, stageTwoStart.scrimAlpha, 0.001f)
        assertEquals(layout.stageTwoIconCenterX, stageTwoStart.iconCenterX, 0.01f)
        assertEquals(layout.stageTwoIconCenterY, stageTwoStart.iconCenterY, 0.01f)
        assertEquals(1f, stageTwoStart.stageTwoMetaAlpha, 0.001f)
        assertEquals(1f, stageTwoStart.stageTwoHeadlineAlpha, 0.001f)
        assertEquals(1f, stageTwoStart.stageTwoBodyAlpha, 0.001f)

        val stageTwoMid = StandbyNotificationPolicy.evaluateFrame(
            twoStage.stageTwoHoldStartMs + twoStage.stageTwoHoldDurationMs * 0.5f,
            twoStage,
            layout,
            density = 1f,
        )
        val stageTwoBaseScale = layout.stageTwoIconSide / layout.stageOneIconSide
        assertTrue(stageTwoMid.iconScale > stageTwoBaseScale * 1.003f)
        assertEquals(layout.stageTwoIconCenterY, stageTwoMid.iconCenterY, 0.001f)

        // 两段模式错峰退场检查（exitP = 0.65）。
        val twoStageExitStagger = StandbyNotificationPolicy.evaluateFrame(
            twoStage.exitStartMs + twoStage.exitDurationMs * 0.65f,
            twoStage,
            layout,
            density = 1f,
        )
        assertEquals(0f, twoStageExitStagger.iconAlpha, 0.0001f)
        assertEquals(0f, twoStageExitStagger.stageTwoContentAlpha, 0.0001f)
        assertTrue(twoStageExitStagger.blurRadiusDp > 1f)
        assertTrue(twoStageExitStagger.scrimAlpha > 0.05f)

        // 连发通知保留已模糊暗化的底层状态，不闪烁清糊。
        val chainedStart = StandbyNotificationPolicy.evaluateFrame(
            elapsedMs = 0f,
            timeline = twoStage,
            layout = layout,
            density = 1f,
            initialBlurFraction = 1f,
            initialScrimAlpha = StandbyNotificationPolicy.STAGE_TWO_SCRIM_ALPHA,
            initialUnderlayScale = StandbyNotificationPolicy.UNDERLAY_MIN_SCALE,
        )
        assertEquals(1f, chainedStart.blurFraction, 0.001f)
        assertEquals(StandbyNotificationPolicy.STAGE_TWO_SCRIM_ALPHA, chainedStart.scrimAlpha, 0.001f)
        assertEquals(StandbyNotificationPolicy.UNDERLAY_MIN_SCALE, chainedStart.underlayScale, 0.001f)

        // 越界时间返回 INACTIVE。
        assertFalse(StandbyNotificationPolicy.evaluateFrame(-1f, twoStage, layout, density = 1f).active)
        assertFalse(
            StandbyNotificationPolicy.evaluateFrame(
                twoStage.totalDurationMs.toFloat(),
                twoStage,
                layout,
                density = 1f,
            ).active,
        )
    }

    @Test
    fun `portrait notification layout clears top cutout and fits stage two horizontally`() {
        val layout = StandbyNotificationPolicy.resolveLayout(
            canvasWidth = 393f,
            canvasHeight = 852f,
            cutoutLeft = 0f,
            cutoutRight = 0f,
            density = 1f,
            hasSubtitle = true,
            cutoutTop = 40f,
            cutoutBottom = 12f,
        )
        assertEquals(393f / 2f, layout.stageOneIconCenterX, 0.01f)
        assertTrue(layout.stageOneIconCenterY - layout.stageOneIconSide / 2f >= 52f)
        assertTrue(layout.stageTwoIconCenterX - layout.stageTwoIconSide / 2f >= 28f)
        assertTrue(layout.stageTwoTextLeft + layout.stageTwoTextWidth <= 393f - 28f + 0.01f)
        assertTrue(layout.stageTwoTextWidth > 180f)
    }

    @Test
    fun `portrait single stage details predicate, timeline, typography, and safe area shift match spec`() {
        assertTrue(
            StandbyNotificationPolicy.usesPortraitSingleStageDetails(
                isPortrait = true,
                mode = RootConstants.STANDBY_NOTIFICATION_MODE_CONTENT,
            ),
        )
        assertFalse(
            StandbyNotificationPolicy.usesPortraitSingleStageDetails(
                isPortrait = true,
                mode = RootConstants.STANDBY_NOTIFICATION_MODE_ICON_AND_APP,
            ),
        )
        assertFalse(
            StandbyNotificationPolicy.usesPortraitSingleStageDetails(
                isPortrait = true,
                mode = RootConstants.STANDBY_NOTIFICATION_MODE_OFF,
            ),
        )
        assertFalse(
            StandbyNotificationPolicy.usesPortraitSingleStageDetails(
                isPortrait = false,
                mode = RootConstants.STANDBY_NOTIFICATION_MODE_CONTENT,
            ),
        )

        val landscapeTwoStage = StandbyNotificationPolicy.buildTimeline(supportsStageTwo = true)
        val portraitWithDetails = StandbyNotificationPolicy.buildTimeline(
            supportsStageTwo = true,
            portraitSingleStageDetails = true,
        )
        assertFalse(portraitWithDetails.supportsStageTwo)
        assertEquals(0L, portraitWithDetails.expandDurationMs)
        assertEquals(0L, portraitWithDetails.stageTwoHoldDurationMs)
        assertEquals(landscapeTwoStage.enterDurationMs, portraitWithDetails.enterDurationMs)
        assertEquals(landscapeTwoStage.exitStartMs, portraitWithDetails.exitStartMs)
        assertEquals(landscapeTwoStage.exitDurationMs, portraitWithDetails.exitDurationMs)
        assertEquals(landscapeTwoStage.totalDurationMs, portraitWithDetails.totalDurationMs)

        val portraitSingleOnly = StandbyNotificationPolicy.buildTimeline(
            supportsStageTwo = false,
            portraitSingleStageDetails = true,
        )
        val regularSingle = StandbyNotificationPolicy.buildTimeline(supportsStageTwo = false)
        assertFalse(portraitSingleOnly.supportsStageTwo)
        assertEquals(regularSingle.totalDurationMs, portraitSingleOnly.totalDurationMs)

        val landscapeLayout = StandbyNotificationPolicy.resolveLayout(
            canvasWidth = 852f,
            canvasHeight = 393f,
            cutoutLeft = 0f,
            cutoutRight = 0f,
            density = 1f,
            hasSubtitle = true,
        )
        val portraitRegularLayout = StandbyNotificationPolicy.resolveLayout(
            canvasWidth = 393f,
            canvasHeight = 852f,
            cutoutLeft = 0f,
            cutoutRight = 0f,
            density = 1f,
            hasSubtitle = true,
            cutoutTop = 40f,
            cutoutBottom = 16f,
            portraitSingleStageDetails = false,
        )
        val portraitSingleDetailsLayout = StandbyNotificationPolicy.resolveLayout(
            canvasWidth = 393f,
            canvasHeight = 852f,
            cutoutLeft = 0f,
            cutoutRight = 0f,
            density = 1f,
            hasSubtitle = true,
            cutoutTop = 40f,
            cutoutBottom = 16f,
            portraitSingleStageDetails = true,
        )

        // 头像大小与居中不变；字号严格对齐横屏二阶段；非详情模式字号不变。
        assertEquals(portraitRegularLayout.stageOneIconSide, portraitSingleDetailsLayout.stageOneIconSide, 0.01f)
        assertEquals(393f / 2f, portraitSingleDetailsLayout.stageOneIconCenterX, 0.01f)
        assertEquals(landscapeLayout.stageTwoHeadlineSizeSp, portraitSingleDetailsLayout.stageOneTitleSizeSp, 0.01f)
        assertEquals(landscapeLayout.stageTwoBodySizeSp, portraitSingleDetailsLayout.stageOneSubtitleSizeSp, 0.01f)
        assertEquals(StandbyNotificationPolicy.STAGE_ONE_TITLE_SIZE_SP, portraitRegularLayout.stageOneTitleSizeSp, 0.01f)
        assertEquals(StandbyNotificationPolicy.STAGE_ONE_SUBTITLE_SIZE_SP, portraitRegularLayout.stageOneSubtitleSizeSp, 0.01f)

        // 全时间轴采样：绝不进入 EXPANDING / STAGE_TWO_HOLD，且停留期标题正文全程满不透明。
        var sampleMs = 0L
        while (sampleMs < portraitWithDetails.totalDurationMs) {
            val frame = StandbyNotificationPolicy.evaluateFrame(
                elapsedMs = sampleMs.toFloat(),
                timeline = portraitWithDetails,
                layout = portraitSingleDetailsLayout,
                density = 1f,
            )
            assertTrue(frame.phase != StandbyNotificationPhase.EXPANDING)
            assertTrue(frame.phase != StandbyNotificationPhase.STAGE_TWO_HOLD)
            assertEquals(0f, frame.stageTwoContentAlpha, 0.001f)
            if (sampleMs in portraitWithDetails.enterDurationMs until portraitWithDetails.exitStartMs) {
                assertEquals(StandbyNotificationPhase.STAGE_ONE_HOLD, frame.phase)
                assertEquals(1f, frame.stageOneTextAlpha, 0.001f)
                assertEquals(1f, frame.stageOneSubtitleAlpha, 0.001f)
            }
            sampleMs += 200L
        }

        // 真实测量多行高度后在短屏 + 挖孔安全区内正确上移，避免裁切。
        val tallShift = StandbyNotificationPolicy.resolvePortraitSingleStageVerticalShift(
            canvasHeight = 852f,
            stageOneIconCenterY = portraitSingleDetailsLayout.stageOneIconCenterY,
            stageOneIconSide = portraitSingleDetailsLayout.stageOneIconSide,
            stageOneTextTop = portraitSingleDetailsLayout.stageOneTextTop,
            measuredTextHeight = 140f,
            cutoutTop = 40f,
            cutoutBottom = 16f,
            density = 1f,
        )
        assertTrue("多行文字比单行预估更高时应整体略微上移保持居中", tallShift < 0f)
        val shiftedTop = (portraitSingleDetailsLayout.stageOneIconCenterY - portraitSingleDetailsLayout.stageOneIconSide / 2f) + tallShift
        val shiftedBottom = (portraitSingleDetailsLayout.stageOneTextTop + 140f) + tallShift
        assertTrue(shiftedTop >= 52f - 0.01f)
        assertTrue(shiftedBottom <= 852f - 28f + 0.01f)

        val shortLayout = StandbyNotificationPolicy.resolveLayout(
            canvasWidth = 393f,
            canvasHeight = 360f,
            cutoutLeft = 0f,
            cutoutRight = 0f,
            density = 1f,
            hasSubtitle = true,
            cutoutTop = 40f,
            cutoutBottom = 16f,
            portraitSingleStageDetails = true,
        )
        val pinnedShift = StandbyNotificationPolicy.resolvePortraitSingleStageVerticalShift(
            canvasHeight = 360f,
            stageOneIconCenterY = shortLayout.stageOneIconCenterY,
            stageOneIconSide = shortLayout.stageOneIconSide,
            stageOneTextTop = shortLayout.stageOneTextTop,
            measuredTextHeight = 160f,
            cutoutTop = 40f,
            cutoutBottom = 16f,
            density = 1f,
        )
        val pinnedTop = (shortLayout.stageOneIconCenterY - shortLayout.stageOneIconSide / 2f) + pinnedShift
        assertEquals(52f, pinnedTop, 0.01f)
    }

    @Test
    fun `evaluateEarlyExitFrame transitions seamlessly from stage one and stage two without jump`() {
        val layout = StandbyNotificationPolicy.resolveLayout(
            canvasWidth = 2670f,
            canvasHeight = 1200f,
            cutoutLeft = 100f,
            cutoutRight = 0f,
            density = 3f,
            hasSubtitle = true,
        )
        val timeline = StandbyNotificationPolicy.buildTimeline(supportsStageTwo = true)
        val stageOneFrame = StandbyNotificationPolicy.evaluateFrame(
            elapsedMs = timeline.enterDurationMs + 200f,
            timeline = timeline,
            layout = layout,
            density = 3f,
        )
        val stageTwoFrame = StandbyNotificationPolicy.evaluateFrame(
            elapsedMs = timeline.stageTwoHoldStartMs + 200f,
            timeline = timeline,
            layout = layout,
            density = 3f,
        )

        for ((label, from) in listOf("stage1" to stageOneFrame, "stage2" to stageTwoFrame)) {
            val start = StandbyNotificationPolicy.evaluateEarlyExitFrame(from, exitProgress = 0f, density = 3f)
            assertEquals("$label phase", StandbyNotificationPhase.EXITING, start.phase)
            assertTrue("$label active", start.active)
            assertEquals("$label zero-jump blur", from.blurFraction, start.blurFraction, 0.0001f)
            assertEquals("$label zero-jump blurDp", from.blurRadiusDp, start.blurRadiusDp, 0.0001f)
            assertEquals("$label zero-jump scrim", from.scrimAlpha, start.scrimAlpha, 0.0001f)
            assertEquals("$label zero-jump underlay", from.underlayScale, start.underlayScale, 0.0001f)
            assertEquals("$label zero-jump iconAlpha", from.iconAlpha, start.iconAlpha, 0.0001f)
            assertEquals("$label zero-jump iconY", from.iconCenterY, start.iconCenterY, 0.0001f)
            assertEquals("$label zero-jump iconScale", from.iconScale, start.iconScale, 0.0001f)

            val mid = StandbyNotificationPolicy.evaluateEarlyExitFrame(from, exitProgress = 0.5f, density = 3f)
            assertTrue("$label mid fading", mid.iconAlpha < from.iconAlpha && mid.iconAlpha > 0f)
            assertTrue("$label mid blur receding", mid.blurFraction < from.blurFraction)

            val end = StandbyNotificationPolicy.evaluateEarlyExitFrame(from, exitProgress = 1f, density = 3f)
            assertEquals("$label end blur", 0f, end.blurFraction, 0.0001f)
            assertEquals("$label end blurDp", 0f, end.blurRadiusDp, 0.0001f)
            assertEquals("$label end scrim", 0f, end.scrimAlpha, 0.0001f)
            assertEquals("$label end underlay", 1f, end.underlayScale, 0.0001f)
            assertEquals("$label end iconAlpha", 0f, end.iconAlpha, 0.0001f)
            assertEquals("$label end s1Alpha", 0f, end.stageOneTextAlpha, 0.0001f)
            assertEquals("$label end s2Alpha", 0f, end.stageTwoContentAlpha, 0.0001f)
        }
    }
}
