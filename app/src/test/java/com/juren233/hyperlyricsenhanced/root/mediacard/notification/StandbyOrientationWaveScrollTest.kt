/* Copyright 2026 juren233 */
package com.juren233.hyperlyricsenhanced.root.mediacard.notification

import android.app.Activity
import android.app.KeyguardManager
import android.content.Context
import android.content.SharedPreferences
import android.graphics.drawable.ColorDrawable
import android.graphics.Color
import android.os.Looper
import android.view.View
import android.widget.FrameLayout
import com.juren233.hyperlyricsenhanced.common.RootConstants
import com.juren233.hyperlyricsenhanced.root.mediacard.background.SharedAmbientFlowClock
import com.juren233.hyperlyricsenhanced.root.LyriconDataBridge
import com.juren233.hyperlyricsenhanced.lyric.model.RichLyricLine
import com.juren233.hyperlyricsenhanced.lyric.model.Song
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowChoreographer
import java.time.Duration

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w360dp-h800dp-xxhdpi")
class StandbyOrientationWaveScrollTest {
    private lateinit var activity: Activity
    private lateinit var prefs: SharedPreferences
    private lateinit var rootContainer: FrameLayout
    private val widthPx = 1080
    private val heightPx = 2400

    private val longLines = listOf(
        RichLyricLine(
            begin = 0L,
            end = 4_000L,
            text = "这是一句比较长的第一句歌词用来验证横竖屏不同宽度下的折行与高度变化",
            translation = "First long lyric line with translation to force wrapping across orientations",
        ),
        RichLyricLine(
            begin = 4_000L,
            end = 8_000L,
            text = "第二句歌词同样包含较长正文与双语翻译在竖屏下会换行占据更多垂直高度",
            translation = "Second long lyric line that wraps differently in portrait and landscape",
        ),
        RichLyricLine(
            begin = 8_000L,
            end = 12_000L,
            text = "第三句目标阅读歌词切换后必须精准落在顶部阅读锚点位置绝不能偏离",
            translation = "Third target line that must land accurately at the reading anchor",
        ),
        RichLyricLine(
            begin = 12_000L,
            end = 16_000L,
            text = "第四句再次切句歌词用于验证旋转动画进行中再次换句以最新句为准",
            translation = "Fourth line used to verify line change during orientation transition",
        ),
        RichLyricLine(
            begin = 16_000L,
            end = 20_000L,
            text = "第五句尾句歌词保持正常阅读间距",
            translation = "Fifth trailing lyric line",
        ),
    )

    @Before
    fun setUp() {
        ShadowChoreographer.setPaused(true)
        ShadowChoreographer.setFrameDelay(Duration.ofMillis(16))
        SharedAmbientFlowClock.resetForTest()
        activity = Robolectric.buildActivity(Activity::class.java).setup().get()
        shadowOf(activity.getSystemService(KeyguardManager::class.java)).setKeyguardLocked(true)
        prefs = activity.getSharedPreferences("standby_orient_wave_test", Context.MODE_PRIVATE)
        prefs.edit().clear().commit()
        rootContainer = FrameLayout(activity)
        activity.setContentView(rootContainer)
        layoutRoot()
    }

    @After
    fun tearDown() {
        NotificationMediaAodLyricHooker.releaseAll()
        LyriconDataBridge.clearState()
    }

    private fun layoutRoot() {
        rootContainer.measure(
            View.MeasureSpec.makeMeasureSpec(widthPx, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(heightPx, View.MeasureSpec.EXACTLY),
        )
        rootContainer.layout(0, 0, widthPx, heightPx)
    }

    private fun advanceFrames(totalMs: Long, stepMs: Long = 16L) {
        var elapsed = 0L
        while (elapsed < totalMs) {
            val step = minOf(stepMs, totalMs - elapsed)
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(step))
            elapsed += step
        }
        shadowOf(Looper.getMainLooper()).idle()
    }

    private fun createAndBind(
        orientationMode: Int,
        activePositionMs: Long,
        songLines: List<RichLyricLine> = longLines,
    ): StandbyOverlay {
        prefs.edit().putInt(
            RootConstants.KEY_HOOK_LOCK_SCREEN_AOD_STANDBY_ORIENTATION,
            orientationMode,
        ).commit()
        val style = lockScreenAodTextStyle(prefs).copy(
            lockScreenStyle = RootConstants.LOCK_SCREEN_AOD_STYLE_STANDBY,
            standbyOrientationMode = orientationMode,
        )
        LyriconDataBridge.updateSong(
            Song(
                id = "orient-wave-song",
                name = "Orientation Wave",
                artist = "Tester",
                lyrics = songLines,
            ),
        )
        LyriconDataBridge.updatePosition(activePositionMs)
        val timeline = LyriconDataBridge.timelineSnapshot()
        val (prepared, activeIndex) = NotificationMediaAodLyricHooker.buildStandbyPreparedLines(
            timeline = timeline,
            style = style,
            playerPackageName = "com.example.music",
            context = activity,
            prefsOverride = prefs,
        )
        val standby = NotificationMediaAodLyricHooker.createStandbyOverlay(rootContainer, activity)
        standby.bind(
            title = "Orientation Wave",
            artist = "Tester",
            packageName = "com.example.music",
            artworkIcon = null,
            fallbackAlbumDrawable = ColorDrawable(Color.BLUE),
            timeline = timeline,
            preparedLines = prepared,
            activeIndex = activeIndex,
            style = style,
            simplifyTraditional = false,
            removeCjkSpaces = false,
            playing = true,
            aodActive = true,
            mainTypeface = null,
            secondaryTypeface = null,
        )
        layoutRoot()
        standby.animateEnter(fromDesktop = true)
        advanceFrames(StandbyAodPolicy.ENTER_MORPH_DURATION_MS + 100L)
        layoutRoot()
        advanceFrames(32L)
        return standby
    }

    private fun updateLine(standby: StandbyOverlay, orientationMode: Int, positionMs: Long) {
        val style = lockScreenAodTextStyle(prefs).copy(
            lockScreenStyle = RootConstants.LOCK_SCREEN_AOD_STYLE_STANDBY,
            standbyOrientationMode = orientationMode,
        )
        LyriconDataBridge.updatePosition(positionMs)
        val timeline = LyriconDataBridge.timelineSnapshot()
        val (prepared, activeIndex) = NotificationMediaAodLyricHooker.buildStandbyPreparedLines(
            timeline = timeline,
            style = style,
            playerPackageName = "com.example.music",
            context = activity,
            prefsOverride = prefs,
        )
        standby.bind(
            title = "Orientation Wave",
            artist = "Tester",
            packageName = "com.example.music",
            artworkIcon = null,
            fallbackAlbumDrawable = ColorDrawable(Color.BLUE),
            timeline = timeline,
            preparedLines = prepared,
            activeIndex = activeIndex,
            style = style,
            simplifyTraditional = false,
            removeCjkSpaces = false,
            playing = true,
            aodActive = true,
            mainTypeface = null,
            secondaryTypeface = null,
        )
    }

    private data class ReadingCoords(
        val columnTranslationY: Float,
        val itemTop: Int,
        val itemHeight: Int,
        val itemTranslationY: Float,
        val viewportHeight: Int,
    ) {
        val visualTop: Float get() = columnTranslationY + itemTop + itemTranslationY
        override fun toString(): String =
            "colTY=${"%.2f".format(columnTranslationY)} itemTop=$itemTop itemH=$itemHeight " +
                "itemTY=${"%.2f".format(itemTranslationY)} vpH=$viewportHeight visualTop=${"%.2f".format(visualTop)}"
    }

    private fun captureCoords(standby: StandbyOverlay, index: Int): ReadingCoords {
        val item = standby.lyricsColumn.getChildAt(index)
        return ReadingCoords(
            columnTranslationY = standby.lyricsColumn.translationY,
            itemTop = item.top,
            itemHeight = item.height,
            itemTranslationY = item.translationY,
            viewportHeight = standby.lyricsViewport.height,
        )
    }

    private fun steadyStateCoords(orientationMode: Int, positionMs: Long, lineIndex: Int): ReadingCoords {
        val ref = createAndBind(orientationMode, positionMs)
        try {
            return captureCoords(ref, lineIndex)
        } finally {
            ref.release()
        }
    }

    private fun assertRotationFrames(standby: StandbyOverlay, index: Int, expected: ReadingCoords) {
        repeat(30) {
            advanceFrames(16L)
            val content = standby.root.contentMorphFrame
            if (content.alpha > 0.01f) {
                assertEquals("frame $it secondary rotation", 0f, content.rotation, 0.001f)
                assertEquals("frame $it secondary scale", 1f, content.scaleX, 0.001f)
                assertEquals("frame $it lyric anchor", expected.visualTop, captureCoords(standby, index).visualTop, 0.5f)
            }
        }
    }

    @Test
    fun `landscape to portrait rotation mid-wave lands active line at portrait steady anchor`() {
        val expected = steadyStateCoords(RootConstants.AOD_STANDBY_ORIENTATION_PORTRAIT, 9_000L, 2)
        val standby = createAndBind(RootConstants.AOD_STANDBY_ORIENTATION_LANDSCAPE, 1_000L)
        try {
            val beforeStart = captureCoords(standby, 2)
            updateLine(standby, RootConstants.AOD_STANDBY_ORIENTATION_LANDSCAPE, 9_000L)
            assertTrue("切句应启动波浪滚动动画", standby.isScrollAnimatorRunningForTest)
            advanceFrames(150L)
            val midWave = captureCoords(standby, 2)

            // 换句中途横转竖。
            standby.root.updateOrientationMode(RootConstants.AOD_STANDBY_ORIENTATION_PORTRAIT)
            layoutRoot()
            assertRotationFrames(standby, 2, expected)
            advanceFrames(1_200L) // 等旋转动画与原波浪均完成且过期回调清空
            val after = captureCoords(standby, 2)

            println("L->P beforeStart=$beforeStart | midWave=$midWave | after=$after | expected=$expected")
            assertEquals("colTY 必须等于竖屏稳态 (after=$after expected=$expected)", expected.columnTranslationY, after.columnTranslationY, 0.5f)
            assertEquals("itemTY 必须清零 (after=$after)", 0f, after.itemTranslationY, 0.1f)
            assertEquals("active visualTop 必须等于竖屏稳态 (after=$after expected=$expected)", expected.visualTop, after.visualTop, 0.5f)
            assertFalse(standby.isOrientationAnimatingForTest)
            assertFalse(standby.isScrollAnimatorRunningForTest)
        } finally {
            standby.release()
        }
    }

    @Test
    fun `portrait to landscape rotation mid-wave lands active line at landscape steady anchor`() {
        // 竖屏下 line 0->3 必然跨越阅读锚点触发波浪滚动（避免 line 2 尚在锚点上方导致无位移）。
        val expected = steadyStateCoords(RootConstants.AOD_STANDBY_ORIENTATION_LANDSCAPE, 13_000L, 3)
        val standby = createAndBind(RootConstants.AOD_STANDBY_ORIENTATION_PORTRAIT, 1_000L)
        try {
            updateLine(standby, RootConstants.AOD_STANDBY_ORIENTATION_PORTRAIT, 13_000L)
            assertTrue("竖屏切句应启动波浪滚动动画", standby.isScrollAnimatorRunningForTest)
            advanceFrames(150L)

            standby.root.updateOrientationMode(RootConstants.AOD_STANDBY_ORIENTATION_LANDSCAPE)
            layoutRoot()
            assertRotationFrames(standby, 3, expected)
            advanceFrames(1_200L)
            val after = captureCoords(standby, 3)

            println("P->L after=$after | expected=$expected")
            assertEquals("colTY 必须等于横屏稳态 (after=$after expected=$expected)", expected.columnTranslationY, after.columnTranslationY, 0.5f)
            assertEquals("itemTY 必须清零 (after=$after)", 0f, after.itemTranslationY, 0.1f)
            assertEquals("active visualTop 必须等于横屏稳态 (after=$after expected=$expected)", expected.visualTop, after.visualTop, 0.5f)
        } finally {
            standby.release()
        }
    }

    @Test
    fun `rapid reversal mid-wave and line change during rotation converge to latest active line`() {
        val expectedLine3Portrait = steadyStateCoords(RootConstants.AOD_STANDBY_ORIENTATION_PORTRAIT, 13_000L, 3)
        val expectedLine2Landscape = steadyStateCoords(RootConstants.AOD_STANDBY_ORIENTATION_LANDSCAPE, 9_000L, 2)

        // 1. 快速反转：横 -> 竖 -> 横（波浪进行中连续反转）。
        val s1 = createAndBind(RootConstants.AOD_STANDBY_ORIENTATION_LANDSCAPE, 1_000L)
        try {
            updateLine(s1, RootConstants.AOD_STANDBY_ORIENTATION_LANDSCAPE, 9_000L)
            advanceFrames(100L)
            s1.root.updateOrientationMode(RootConstants.AOD_STANDBY_ORIENTATION_PORTRAIT)
            layoutRoot()
            advanceFrames(80L)
            s1.root.updateOrientationMode(RootConstants.AOD_STANDBY_ORIENTATION_LANDSCAPE)
            layoutRoot()
            advanceFrames(1_200L)
            val after = captureCoords(s1, 2)
            println("RAPID L->P->L after=$after | expected=$expectedLine2Landscape")
            assertEquals(expectedLine2Landscape.columnTranslationY, after.columnTranslationY, 0.5f)
            assertEquals(0f, after.itemTranslationY, 0.1f)
            assertEquals(expectedLine2Landscape.visualTop, after.visualTop, 0.5f)
        } finally {
            s1.release()
        }

        // 2. 旋转进行中再次换句（1 -> 3）：最终必须以最新句 line 3 为准。
        val s2 = createAndBind(RootConstants.AOD_STANDBY_ORIENTATION_LANDSCAPE, 1_000L)
        try {
            updateLine(s2, RootConstants.AOD_STANDBY_ORIENTATION_LANDSCAPE, 5_000L)
            advanceFrames(100L)
            s2.root.updateOrientationMode(RootConstants.AOD_STANDBY_ORIENTATION_PORTRAIT)
            layoutRoot()
            advanceFrames(120L)
            updateLine(s2, RootConstants.AOD_STANDBY_ORIENTATION_PORTRAIT, 13_000L)
            advanceFrames(1_200L)
            val after = captureCoords(s2, 3)
            println("LINE_CHANGE_DURING_ROT L->P(line3) after=$after | expected=$expectedLine3Portrait")
            assertEquals(expectedLine3Portrait.columnTranslationY, after.columnTranslationY, 0.5f)
            assertEquals(0f, after.itemTranslationY, 0.1f)
            assertEquals(expectedLine3Portrait.visualTop, after.visualTop, 0.5f)
        } finally {
            s2.release()
        }
    }

    @Test
    fun `empty song stays at zero translation during rotation`() {
        val standby = createAndBind(
            RootConstants.AOD_STANDBY_ORIENTATION_LANDSCAPE,
            0L,
            songLines = emptyList(),
        )
        try {
            standby.root.updateOrientationMode(RootConstants.AOD_STANDBY_ORIENTATION_PORTRAIT)
            layoutRoot()
            advanceFrames(800L)
            assertEquals(0f, standby.lyricsColumn.translationY, 0.01f)
        } finally {
            standby.release()
        }
    }

    @Test
    fun `pending structural insert interrupted by rotation finalizes alpha and scale and lands at target anchor`() {
        val insertedLines = longLines.toMutableList().apply {
            add(1, RichLyricLine(begin = 2_000L, end = 4_000L, text = "•••"))
        }
        val ref = createAndBind(RootConstants.AOD_STANDBY_ORIENTATION_PORTRAIT, 9_000L, songLines = insertedLines)
        val expected = try {
            captureCoords(ref, 3)
        } finally {
            ref.release()
        }
        val standby = createAndBind(RootConstants.AOD_STANDBY_ORIENTATION_LANDSCAPE, 1_000L)
        try {
            // 触发增量插入间奏并同时切到 line 3，不等布局完成即触发横转竖。
            val style = lockScreenAodTextStyle(prefs).copy(
                lockScreenStyle = RootConstants.LOCK_SCREEN_AOD_STYLE_STANDBY,
                standbyOrientationMode = RootConstants.AOD_STANDBY_ORIENTATION_LANDSCAPE,
            )
            LyriconDataBridge.updateSong(
                Song(
                    id = "orient-wave-song",
                    name = "Orientation Wave",
                    artist = "Tester",
                    lyrics = insertedLines,
                ),
            )
            LyriconDataBridge.updatePosition(9_000L)
            val timeline = LyriconDataBridge.timelineSnapshot()
            val (prepared, activeIndex) = NotificationMediaAodLyricHooker.buildStandbyPreparedLines(
                timeline = timeline,
                style = style,
                playerPackageName = "com.example.music",
                context = activity,
                prefsOverride = prefs,
            )
            standby.bind(
                title = "Orientation Wave",
                artist = "Tester",
                packageName = "com.example.music",
                artworkIcon = null,
                fallbackAlbumDrawable = ColorDrawable(Color.BLUE),
                timeline = timeline,
                preparedLines = prepared,
                activeIndex = activeIndex,
                style = style,
                simplifyTraditional = false,
                removeCjkSpaces = false,
                playing = true,
                aodActive = true,
                mainTypeface = null,
                secondaryTypeface = null,
            )
            standby.root.updateOrientationMode(RootConstants.AOD_STANDBY_ORIENTATION_PORTRAIT)
            layoutRoot()
            advanceFrames(1_200L)

            val activeIdx = (0 until standby.lyricsColumn.childCount).firstOrNull {
                standby.lyricsColumn.getChildAt(it).alpha >= 0.99f
            } ?: error("未找到当前活跃歌词行")
            val after = captureCoords(standby, activeIdx)
            assertEquals("itemTY 必须清零", 0f, after.itemTranslationY, 0.1f)
            assertEquals("旋转打断结构插入后 active 必须精准落回阅读锚点", expected.visualTop, after.visualTop, 0.5f)
            for (i in 0 until standby.lyricsColumn.childCount) {
                val child = standby.lyricsColumn.getChildAt(i)
                assertTrue("行 $i 缩放不应停留在 INSERT_START_SCALE 残余", child.scaleX >= 0.9f)
            }
        } finally {
            standby.release()
        }
    }

    @Test
    fun `normal non-rotating line change keeps smooth wave animation`() {
        val expected = steadyStateCoords(RootConstants.AOD_STANDBY_ORIENTATION_LANDSCAPE, 9_000L, 2)
        val standby = createAndBind(RootConstants.AOD_STANDBY_ORIENTATION_LANDSCAPE, 1_000L)
        try {
            updateLine(standby, RootConstants.AOD_STANDBY_ORIENTATION_LANDSCAPE, 9_000L)
            assertTrue("正常切句必须继续播放波浪滚动动画", standby.isScrollAnimatorRunningForTest)
            advanceFrames(150L)
            val mid = captureCoords(standby, 2)
            assertTrue("正常切句动画中段应处于运动中", mid.columnTranslationY != 0f && mid.columnTranslationY != expected.columnTranslationY)
            advanceFrames(1_000L)
            val after = captureCoords(standby, 2)
            assertEquals(expected.columnTranslationY, after.columnTranslationY, 0.5f)
            assertEquals(0f, after.itemTranslationY, 0.1f)
        } finally {
            standby.release()
        }
    }
}
