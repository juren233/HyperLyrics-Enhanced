/* Copyright 2026 juren233 */
package com.juren233.hyperlyricsenhanced.ui.search

import android.content.res.Configuration
import android.content.res.Resources
import com.juren233.hyperlyricsenhanced.R
import com.juren233.hyperlyricsenhanced.ui.navigation.Route
import com.juren233.hyperlyricsenhanced.ui.page.main.MainTab
import java.util.Locale
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/**
 * 全局设置搜索索引的完整性、双语文案命中（标题与副标题）、主页排版裁剪与跳转目标校验。
 * 中英文资源断言需在带 `-PhleTestResources` 时运行，未开启资源时自动跳过。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [37], qualifiers = "zh-rCN")
class SettingsSearchCatalogTest {

    private val app get() = RuntimeEnvironment.getApplication()

    private fun localizedResources(locale: Locale): Resources {
        val config = Configuration(app.resources.configuration)
        config.setLocale(locale)
        return app.createConfigurationContext(config).resources
    }

    @Test
    fun `every settings page has at least one catalog item or page entry`() {
        val entriesByPage = SettingsSearchCatalog.entries.groupBy { it.page }
        val missing = SettingsPage.entries.filter { entriesByPage[it].isNullOrEmpty() }
        assertTrue("存在未登记任何条目的设置页: $missing", missing.isEmpty())

        // 除名单、日志、说明和关于/主页结构性页面外，各设置页自身都要有设置项条目。
        val entryOnlyPages = setOf(
            SettingsPage.StandbyNotificationWhitelist,
            SettingsPage.CoverWhitelist,
            SettingsPage.MoreApps,
            SettingsPage.PureMusicKeywords,
            SettingsPage.PluginDownloads,
            SettingsPage.Logs,
            SettingsPage.LogAnalysis,
            SettingsPage.Help,
            SettingsPage.Changelog,
            SettingsPage.Contributors,
            SettingsPage.Licenses,
        )
        val missingSettings = SettingsPage.entries.filterNot { it in entryOnlyPages }.filter { page ->
            SettingsSearchCatalog.entries.none { it.page == page && !it.opensPage }
        }
        assertTrue("以下设置页缺少页面内设置项登记: $missingSettings", missingSettings.isEmpty())
    }

    @Test
    fun `route and main tab mappings resolve cleanly`() {
        assertNull(SettingsPage.ofRoute(Route.Main))
        assertEquals(SettingsPage.HyperIsland, SettingsPage.ofRoute(Route.HyperIslandSettings))
        SettingsPage.entries
            .filter { it.mainTab == null }
            .forEach { page ->
                assertEquals(page, SettingsPage.ofRoute(page.route))
            }
        assertEquals(SettingsPage.Home, SettingsPage.ofMainTab(MainTab.Home))
        assertEquals(SettingsPage.AppleMusic, SettingsPage.ofMainTab(MainTab.AppleMusic))
        assertEquals(SettingsPage.About, SettingsPage.ofMainTab(MainTab.About))
        assertNull(SettingsPage.ofMainTab(MainTab.Unsupported))
    }

    @Test
    fun `entriesFor filters hidden home tiles and remaps special features to app settings`() {
        val appleMusicOnly = MainPageLayout(
            tabs = listOf(MainTab.AppleMusic, MainTab.About),
            homeTiles = emptySet(),
        )
        val filtered = SettingsSearchCatalog.entriesFor(appleMusicOnly)
        assertTrue(filtered.none { it.mainTile != null })
        assertTrue(filtered.none { it.page == SettingsPage.Home })
        assertTrue("隐藏主页后所有条目的 path 均不应包含 R.string.home", filtered.none { R.string.home in it.path })
        val lyricSettingsEntry = filtered.firstOrNull { it.page == SettingsPage.LyricSettings && it.opensPage }
        assertNotNull(lyricSettingsEntry)
        assertEquals(listOf(SettingsPage.AppSettings.title), lyricSettingsEntry?.path)
        filtered
            .filter { it.opensPage && it.page.parent == null && it.page != SettingsPage.LyricSettings }
            .forEach { entry ->
                assertEquals(listOf(entry.page.title), entry.path)
            }
        val remappedSpecialFeature = filtered.firstOrNull { it.title == R.string.title_remove_focus_whitelist }
        assertNotNull(remappedSpecialFeature)
        assertEquals(SettingsPage.AppSettings, remappedSpecialFeature?.page)
        assertEquals(listOf(SettingsPage.AppSettings.title), remappedSpecialFeature?.path)

        val homeWithIslandOnly = MainPageLayout(
            tabs = listOf(MainTab.Home, MainTab.About),
            homeTiles = setOf(HomeTile.HyperIsland),
        )
        val homeFiltered = SettingsSearchCatalog.entriesFor(homeWithIslandOnly)
        assertTrue(homeFiltered.any { it.mainTile == HomeTile.HyperIsland })
        assertFalse(homeFiltered.any { it.mainTile == HomeTile.AodLyrics })
        assertFalse(homeFiltered.any { it.mainTile == HomeTile.NotificationIsland })
        val homeLyricSettingsEntry = homeFiltered.firstOrNull { it.page == SettingsPage.LyricSettings && it.opensPage }
        assertEquals(listOf(SettingsPage.Home.title), homeLyricSettingsEntry?.path)
    }

    @Test
    fun `entriesFor excludes disabled feature pages and their child pages`() {
        val hyperIslandPages = setOf(
            SettingsPage.HyperIsland,
            SettingsPage.HyperIslandTouch,
            SettingsPage.MediaCards,
            SettingsPage.CoverWhitelist,
            SettingsPage.RealRhythm,
            SettingsPage.LyricDisplay,
            SettingsPage.LyricTranslation,
            SettingsPage.VerbatimLyric,
            SettingsPage.LyricScroll,
            SettingsPage.LyricAnimation,
        )
        val aodPages = setOf(
            SettingsPage.LockScreenAod,
            SettingsPage.StandbyNotificationWhitelist,
            SettingsPage.ClassicAod,
        )
        val appleMusicPages = setOf(
            SettingsPage.AppleMusic,
            SettingsPage.LyricsImageBackgroundColor,
            SettingsPage.LyricsImageBackground,
        )
        val aboutPages = setOf(
            SettingsPage.About,
            SettingsPage.Help,
            SettingsPage.Changelog,
            SettingsPage.Contributors,
            SettingsPage.Licenses,
        )

        // 关闭「米系超级岛歌词」入口：超级岛工作台及其全部子页、触控与媒体卡片均不可搜到，应用设置里的入口磁贴保留。
        val noHyperIsland = SettingsSearchCatalog.entriesFor(
            MainPageLayout(
                tabs = listOf(MainTab.Home, MainTab.AppleMusic, MainTab.About),
                homeTiles = setOf(HomeTile.AodLyrics, HomeTile.NotificationIsland),
            ),
        )
        assertTrue(noHyperIsland.none { it.page in hyperIslandPages })
        assertTrue(noHyperIsland.none { it.mainTile == HomeTile.HyperIsland })
        assertTrue(noHyperIsland.any { it.page == SettingsPage.AppSettings && it.title == R.string.title_miui_systemui_enhancement })
        assertTrue(noHyperIsland.any { it.page == SettingsPage.LockScreenAod })
        assertTrue(noHyperIsland.any { it.page == SettingsPage.NotificationIsland })
        assertTrue(noHyperIsland.any { it.page == SettingsPage.AppleMusic })

        // 关闭「米系息屏歌词」入口：锁屏 AOD 与自定义 AOD 均不可搜到。
        val noAod = SettingsSearchCatalog.entriesFor(
            MainPageLayout(
                tabs = listOf(MainTab.Home, MainTab.AppleMusic, MainTab.About),
                homeTiles = setOf(HomeTile.HyperIsland, HomeTile.NotificationIsland),
            ),
        )
        assertTrue(noAod.none { it.page in aodPages })
        assertTrue(noAod.none { it.mainTile == HomeTile.AodLyrics })
        assertTrue(noAod.any { it.page == SettingsPage.HyperIsland })

        // 关闭「通知型灵动岛歌词」入口：通知型灵动岛配置页不可搜到。
        val noDynamicIsland = SettingsSearchCatalog.entriesFor(
            MainPageLayout(
                tabs = listOf(MainTab.Home, MainTab.AppleMusic, MainTab.About),
                homeTiles = setOf(HomeTile.HyperIsland, HomeTile.AodLyrics),
            ),
        )
        assertTrue(noDynamicIsland.none { it.page == SettingsPage.NotificationIsland })
        assertTrue(noDynamicIsland.none { it.mainTile == HomeTile.NotificationIsland })
        assertTrue(noDynamicIsland.any { it.page == SettingsPage.HyperIsland })

        // 关闭「Apple Music 体验优化」入口：Apple Music 页及其子页均不可搜到，应用设置里的入口磁贴保留。
        val noAppleMusic = SettingsSearchCatalog.entriesFor(
            MainPageLayout(
                tabs = listOf(MainTab.Home, MainTab.About),
                homeTiles = setOf(HomeTile.HyperIsland, HomeTile.AodLyrics, HomeTile.NotificationIsland),
            ),
        )
        assertTrue(noAppleMusic.none { it.page in appleMusicPages })
        assertTrue(noAppleMusic.any { it.page == SettingsPage.AppSettings && it.title == R.string.title_apple_music_optimization_page })

        // 仅 Apple Music 模式：三个主页功能入口全部关闭，对应所有页面均不应保留。
        val appleMusicOnly = SettingsSearchCatalog.entriesFor(
            MainPageLayout(
                tabs = listOf(MainTab.AppleMusic, MainTab.About),
                homeTiles = emptySet(),
            ),
        )
        assertTrue(appleMusicOnly.none { it.page in hyperIslandPages })
        assertTrue(appleMusicOnly.none { it.page in aodPages })
        assertTrue(appleMusicOnly.none { it.page == SettingsPage.NotificationIsland })
        assertTrue(appleMusicOnly.any { it.page == SettingsPage.AppleMusic })
        assertTrue(appleMusicOnly.any { it.page == SettingsPage.LyricsImageBackground })

        // 全部功能入口关闭（不支持设备页）：功能页与关于页均被排除，应用设置与歌词设置保留并重映射至应用设置。
        val unsupportedOnly = SettingsSearchCatalog.entriesFor(
            MainPageLayout(
                tabs = listOf(MainTab.Unsupported),
                homeTiles = emptySet(),
            ),
        )
        assertTrue(unsupportedOnly.none { it.page in hyperIslandPages + aodPages + appleMusicPages + aboutPages })
        assertTrue(unsupportedOnly.none { it.page == SettingsPage.NotificationIsland || it.page == SettingsPage.Home })
        assertTrue(unsupportedOnly.any { it.page == SettingsPage.AppSettings })
        assertTrue(unsupportedOnly.any { it.page == SettingsPage.LyricSettings })
    }

    @Test
    fun `appleMusicOnly layout resolves localized paths without home`() {
        assumeTrue(runCatching { app.getString(R.string.search_settings_placeholder) }.isSuccess)

        val appleMusicOnly = MainPageLayout(
            tabs = listOf(MainTab.AppleMusic, MainTab.About),
            homeTiles = emptySet(),
        )
        val entries = SettingsSearchCatalog.entriesFor(appleMusicOnly)

        val zhItems = SettingsSearchIndex.resolve(entries, localizedResources(Locale.SIMPLIFIED_CHINESE))
        val zhLyricSettings = zhItems.first { it.entry.page == SettingsPage.LyricSettings && it.entry.opensPage }
        assertEquals("应用设置", zhLyricSettings.locationPath)

        val enRes = localizedResources(Locale.ENGLISH)
        val enItems = SettingsSearchIndex.resolve(entries, enRes)
        val enLyricSettings = enItems.first { it.entry.page == SettingsPage.LyricSettings && it.entry.opensPage }
        assertEquals("App Settings", enLyricSettings.locationPath)
    }

    @Test
    fun `all entries resolve non-empty zh and en strings and match both title and summary`() {
        assumeTrue(runCatching { app.getString(R.string.search_settings_placeholder) }.isSuccess)

        val defaultLayout = MainPageLayout(
            tabs = listOf(MainTab.Home, MainTab.AppleMusic, MainTab.About),
            homeTiles = HomeTile.entries.toSet(),
        )
        val catalogEntries = SettingsSearchCatalog.entriesFor(defaultLayout)

        listOf(Locale.SIMPLIFIED_CHINESE, Locale.ENGLISH).forEach { locale ->
            val res = localizedResources(locale)
            val resolved = SettingsSearchIndex.resolve(catalogEntries, res)
            assertEquals(catalogEntries.size, resolved.size)
            resolved.forEach { item ->
                assertTrue("空白标题: ${item.entry}", item.title.isNotBlank())
                assertTrue("空白路径: ${item.entry}", item.locationPath.isNotBlank())
                if (!item.entry.opensPage) {
                    assertNotNull("非入口条目缺少 locateRequest: ${item.entry}", item.locateRequest)
                    assertTrue(item.locateRequest!!.keys.isNotEmpty())
                    assertEquals(item.title, item.locateRequest.keys.first().title)
                } else {
                    assertNull(item.locateRequest)
                }
            }

            assertTrue(SettingsSearchIndex.search(resolved, "").isEmpty())
            assertTrue(SettingsSearchIndex.search(resolved, "   ").isEmpty())
            assertTrue(SettingsSearchIndex.search(resolved, "__nonexistent_setting_xyz__").isEmpty())

            // 副标题命中 + 跳转定位链验证
            val bySummary = resolved.first { it.summaries.isNotEmpty() && !it.entry.opensPage }
            val summaryKeyword = bySummary.summaries.first()
            val summaryHits = SettingsSearchIndex.search(resolved, summaryKeyword)
            assertTrue(
                "locale=$locale 按副标题「$summaryKeyword」应命中 ${bySummary.title}",
                summaryHits.any { it.entry == bySummary.entry },
            )
        }

        // 中文特定路径、标题/副标题命中与父开关兜底链
        val zhRes = localizedResources(Locale.SIMPLIFIED_CHINESE)
        val zhItems = SettingsSearchIndex.resolve(catalogEntries, zhRes)
        val progressHits = SettingsSearchIndex.search(zhItems, "进度条颜色")
        val progress = progressHits.firstOrNull { it.entry.page == SettingsPage.HyperIsland }
        assertNotNull(progress)
        assertEquals("超级岛歌词 › 组件", progress!!.locationPath)
        assertEquals(SettingsPage.HyperIsland, progress.locateRequest!!.page)
        assertEquals(1, progress.locateRequest.tab)

        val customColorChild = zhItems.first {
            it.entry.page == SettingsPage.HyperIsland &&
                it.entry.section == R.string.title_app_logo_tint &&
                it.entry.title == R.string.title_custom_font_color
        }
        assertEquals(
            listOf(
                SettingsAnchorKey(zhRes.getString(R.string.title_custom_font_color), R.string.title_app_logo_tint),
                SettingsAnchorKey(zhRes.getString(R.string.title_app_logo_tint), null),
                SettingsAnchorKey(zhRes.getString(R.string.title_audio_cover_style), null),
            ),
            customColorChild.locateRequest!!.keys,
        )

        val sourceSummaryHit = SettingsSearchIndex.search(zhItems, "内置插件")
        assertTrue(sourceSummaryHit.any { it.entry.title == R.string.title_lyric_source })

        val dynamicWidthSummaryHit = SettingsSearchIndex.search(zhItems, zhRes.getString(R.string.summary_island_dynamic_width))
        assertTrue(dynamicWidthSummaryHit.any { it.entry.title == R.string.title_island_dynamic_width })

        // 英文特定标题与副标题命中
        val enRes = localizedResources(Locale.ENGLISH)
        val enItems = SettingsSearchIndex.resolve(catalogEntries, enRes)
        val enPinyin = SettingsSearchIndex.search(enItems, "Hide Pinyin for Mandarin Songs")
        assertTrue(enPinyin.any { it.entry.title == R.string.title_apple_music_hide_mandarin_pinyin })
        assertTrue(SettingsSearchIndex.search(enItems, "Word-Synced").any { it.entry.page == SettingsPage.VerbatimLyric })
        assertTrue(SettingsSearchIndex.search(enItems, "Word Lift").any { it.entry.page == SettingsPage.VerbatimLyric })
        assertTrue(SettingsSearchIndex.search(enItems, "built-in plugins").any { it.entry.title == R.string.title_lyric_source })
        val enProgress = SettingsSearchIndex.search(enItems, "Progress Bar Color").first { it.entry.page == SettingsPage.HyperIsland }
        assertEquals("HyperIsland Lyrics › Components", enProgress.locationPath)

        // 锁屏 AOD Standby 模糊条目迁入「歌词」标签页，自定义 AOD 不包含这些条目；「歌词模糊动画」在 Standby 下不带副标题。
        val zhBlurCustom = zhItems.firstOrNull {
            it.entry.page == SettingsPage.LockScreenAod &&
                it.entry.title == R.string.title_apple_music_lyrics_blur_custom_values
        }
        assertNotNull(zhBlurCustom)
        assertEquals(1, zhBlurCustom!!.entry.tab)
        assertEquals(
            listOf(
                SettingsAnchorKey(zhRes.getString(R.string.title_apple_music_lyrics_blur_custom_values), null),
                SettingsAnchorKey(zhRes.getString(R.string.title_apple_music_lyrics_blur_effect), null),
            ),
            zhBlurCustom.locateRequest!!.keys,
        )
        assertTrue(
            zhItems.none {
                it.entry.page == SettingsPage.ClassicAod &&
                    it.entry.title == R.string.title_apple_music_lyrics_blur_effect
            },
        )
        assertTrue(
            SettingsSearchIndex.search(enItems, "Lyrics Blur Effect")
                .any { it.entry.page == SettingsPage.LockScreenAod && it.entry.tab == 1 },
        )
        val enBlurAnimHits = SettingsSearchIndex.search(enItems, "Lyrics Blur Animation")
        assertTrue(enBlurAnimHits.any { it.entry.page == SettingsPage.LockScreenAod && it.entry.tab == 1 })
        assertTrue(enBlurAnimHits.any { it.entry.page == SettingsPage.AppleMusic })
        val enSmoothBlurHits = SettingsSearchIndex.search(enItems, "Smooth blur transition")
        assertTrue(enSmoothBlurHits.any { it.entry.page == SettingsPage.AppleMusic })
        assertTrue(enSmoothBlurHits.none { it.entry.page == SettingsPage.LockScreenAod })

        // 锁屏 AOD Standby 时钟设置注册在「动态效果」标签页（tab 0），自定义 AOD 不包含。
        val zhClockMode = zhItems.firstOrNull {
            it.entry.page == SettingsPage.LockScreenAod &&
                it.entry.title == R.string.title_aod_standby_clock_mode
        }
        assertNotNull(zhClockMode)
        assertEquals(0, zhClockMode!!.entry.tab)
        val zhClockExtra = zhItems.firstOrNull {
            it.entry.page == SettingsPage.LockScreenAod &&
                it.entry.title == R.string.title_aod_standby_clock_extra_display
        }
        assertNotNull(zhClockExtra)
        assertEquals(0, zhClockExtra!!.entry.tab)
        assertEquals(
            listOf(
                SettingsAnchorKey(zhRes.getString(R.string.title_aod_standby_clock_extra_display), null),
                SettingsAnchorKey(zhRes.getString(R.string.title_aod_standby_clock_mode), null),
            ),
            zhClockExtra.locateRequest!!.keys,
        )
        assertTrue(
            zhItems.none {
                it.entry.page == SettingsPage.ClassicAod &&
                    it.entry.title == R.string.title_aod_standby_clock_mode
            },
        )
        assertTrue(
            SettingsSearchIndex.search(enItems, "Time Display")
                .any { it.entry.page == SettingsPage.LockScreenAod && it.entry.tab == 0 },
        )
        assertTrue(
            SettingsSearchIndex.search(zhItems, "动态封面")
                .any { it.entry.page == SettingsPage.LockScreenAod && it.entry.tab == 0 },
        )
        assertTrue(
            SettingsSearchIndex.search(enItems, "Animated Cover")
                .any { it.entry.page == SettingsPage.LockScreenAod && it.entry.tab == 0 },
        )
        assertTrue(
            SettingsSearchIndex.search(enItems, "Show Seconds")
                .any { it.entry.page == SettingsPage.LockScreenAod && it.entry.tab == 0 },
        )
        assertTrue(
            SettingsSearchIndex.search(enItems, "Extra Display")
                .any { it.entry.page == SettingsPage.LockScreenAod && it.entry.tab == 0 },
        )

        // 锁屏 AOD Standby 通知提醒、应用白名单与预览通知效果搜索定位验证，且自定义 AOD 不包含。
        val zhStandbyNotif = zhItems.firstOrNull {
            it.entry.page == SettingsPage.LockScreenAod &&
                it.entry.title == R.string.title_aod_standby_notification_mode
        }
        assertNotNull(zhStandbyNotif)
        assertEquals(0, zhStandbyNotif!!.entry.tab)
        val zhStandbyNotifPreview = zhItems.firstOrNull {
            it.entry.page == SettingsPage.LockScreenAod &&
                it.entry.title == R.string.title_aod_standby_notification_preview
        }
        assertNotNull(zhStandbyNotifPreview)
        assertEquals(
            listOf(
                SettingsAnchorKey(zhRes.getString(R.string.title_aod_standby_notification_preview), null),
                SettingsAnchorKey(zhRes.getString(R.string.title_aod_standby_notification_mode), null),
            ),
            zhStandbyNotifPreview!!.locateRequest!!.keys,
        )
        assertTrue(
            SettingsSearchIndex.search(zhItems, "应用白名单")
                .any { it.entry.page == SettingsPage.StandbyNotificationWhitelist && it.entry.opensPage },
        )
        assertTrue(
            SettingsSearchIndex.search(enItems, "Notification Alerts")
                .any { it.entry.page == SettingsPage.LockScreenAod && it.entry.tab == 0 },
        )
        assertTrue(
            SettingsSearchIndex.search(enItems, "Preview Notification")
                .any { it.entry.page == SettingsPage.LockScreenAod && it.entry.tab == 0 },
        )
        assertTrue(
            SettingsSearchIndex.search(enItems, "App Whitelist")
                .any { it.entry.page == SettingsPage.StandbyNotificationWhitelist && it.entry.opensPage },
        )
        assertTrue(
            zhItems.none {
                it.entry.page == SettingsPage.ClassicAod &&
                    it.entry.title == R.string.title_aod_standby_notification_mode
            },
        )

        // 锁屏 AOD Standby 锁屏封面点击进入与子项搜索定位验证，且自定义 AOD 不包含。
        assertTrue(
            SettingsSearchIndex.search(zhItems, "锁屏封面点击进入Standby")
                .any { it.entry.page == SettingsPage.LockScreenAod && it.entry.tab == 0 },
        )
        assertTrue(
            SettingsSearchIndex.search(enItems, "Tap Lock Screen Cover to Enter Standby")
                .any { it.entry.page == SettingsPage.LockScreenAod && it.entry.tab == 0 },
        )
        assertTrue(
            SettingsSearchIndex.search(zhItems, "阻止锁屏状态下Standby息屏")
                .any { it.entry.page == SettingsPage.LockScreenAod && it.entry.tab == 0 },
        )
        assertTrue(
            SettingsSearchIndex.search(enItems, "Prevent Screen Timeout in Lock Screen Standby")
                .any { it.entry.page == SettingsPage.LockScreenAod && it.entry.tab == 0 },
        )
        assertTrue(
            SettingsSearchIndex.search(zhItems, "退出方式")
                .any { it.entry.page == SettingsPage.LockScreenAod && it.entry.tab == 0 },
        )
        assertTrue(
            SettingsSearchIndex.search(enItems, "Exit Action")
                .any { it.entry.page == SettingsPage.LockScreenAod && it.entry.tab == 0 },
        )
        assertTrue(
            zhItems.none {
                it.entry.page == SettingsPage.ClassicAod &&
                    it.entry.title == R.string.title_aod_standby_lock_screen_cover_tap
            },
        )
        assertTrue(
            SettingsSearchIndex.search(zhItems, "Standby方向")
                .any { it.entry.page == SettingsPage.LockScreenAod && it.entry.tab == 0 },
        )
        assertTrue(
            SettingsSearchIndex.search(enItems, "Standby Orientation")
                .any { it.entry.page == SettingsPage.LockScreenAod && it.entry.tab == 0 },
        )
        assertTrue(
            zhItems.none {
                it.entry.page == SettingsPage.ClassicAod &&
                    it.entry.title == R.string.title_aod_standby_orientation
            },
        )
    }
}
