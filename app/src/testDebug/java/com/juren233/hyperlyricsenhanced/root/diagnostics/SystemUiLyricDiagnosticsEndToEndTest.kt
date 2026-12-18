/*
 * Copyright 2026 juren233
 * Licensed under the Apache License, Version 2.0
 * http://www.apache.org/licenses/LICENSE-2.0
 */

package com.juren233.hyperlyricsenhanced.root.diagnostics

import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ApplicationInfo
import android.content.pm.PackageInfo
import android.os.Binder
import android.os.Bundle
import android.os.Looper
import android.os.ResultReceiver
import com.juren233.hyperlyricsenhanced.common.diagnostics.SystemUiLyricDiagnosticsIpc
import com.juren233.hyperlyricsenhanced.root.LyriconDataBridge
import com.juren233.hyperlyricsenhanced.root.NowPlayingSnapshotCapture
import com.juren233.hyperlyricsenhanced.ui.page.hooksettings.nowplaying.ForwardingResultReceiverShadow
import com.juren233.hyperlyricsenhanced.utils.ExportAllLogsLabels
import com.juren233.hyperlyricsenhanced.utils.LOG_EXPORT_LEVEL_DEBUG
import com.juren233.hyperlyricsenhanced.utils.LogExportSettingLabels
import com.juren233.hyperlyricsenhanced.utils.LogExportStream
import com.juren233.hyperlyricsenhanced.utils.SystemUiDiagnosticsExportClient
import com.juren233.hyperlyricsenhanced.utils.exportAllLogsToWriter
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowBinder
import java.io.StringReader
import java.io.StringWriter
import java.nio.file.Files
import java.time.Duration
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [37], shadows = [ForwardingResultReceiverShadow::class])
class SystemUiLyricDiagnosticsEndToEndTest {

    private val app = RuntimeEnvironment.getApplication()
    private var publisher: SystemUiLyricDiagnosticsPublisher? = null

    @Before
    fun setUp() {
        SystemUiLyricDiagnostics.resetForTest()
        LyriconDataBridge.clearState()
        val pm = shadowOf(app.packageManager)
        pm.installPackage(
            PackageInfo().apply {
                packageName = SystemUiLyricDiagnosticsIpc.SYSTEM_UI_PACKAGE
                applicationInfo = ApplicationInfo().apply {
                    packageName = SystemUiLyricDiagnosticsIpc.SYSTEM_UI_PACKAGE
                    uid = 1000
                }
            }
        )
        pm.installPackage(
            PackageInfo().apply {
                packageName = SystemUiLyricDiagnosticsIpc.APP_PACKAGE
                applicationInfo = ApplicationInfo().apply {
                    packageName = SystemUiLyricDiagnosticsIpc.APP_PACKAGE
                    uid = 10123
                }
            }
        )
        shadowOf(app).grantPermissions(SystemUiLyricDiagnosticsIpc.PERMISSION)
    }

    @After
    fun tearDown() {
        publisher?.let {
            runCatching { app.unregisterReceiver(it.receiver) }
            it.release()
        }
        publisher = null
        SystemUiLyricDiagnostics.unregisterAndRelease(app)
        SystemUiLyricDiagnostics.resetForTest()
        LyriconDataBridge.clearState()
        ShadowBinder.setCallingUid(android.os.Process.myUid())
    }

    @Test
    fun `export all logs pulls SystemUI diagnostics without preview subscription and with zero module hits`() = runBlocking {
        val pub = SystemUiLyricDiagnosticsPublisher(
            isAlive = { true },
            snapshotProvider = SystemUiLyricDiagnostics.buffer::snapshot,
        )
        publisher = pub
        app.registerReceiver(
            pub.receiver,
            IntentFilter(SystemUiLyricDiagnosticsIpc.ACTION),
            SystemUiLyricDiagnosticsIpc.PERMISSION,
            null,
            Context.RECEIVER_EXPORTED,
        )

        // 模拟真机运行状态（完全不订阅 NowPlayingPreviewRepository）
        SystemUiLyricDiagnostics.setRuntimeEpoch(7L)
        SystemUiLyricDiagnostics.updateCentralState(
            prepared = true,
            active = true,
            mode = "embedded_active",
            subscriberConnected = true,
            activeProviderPackage = "com.salt.music",
            activePlayerPackage = "com.salt.music",
        )
        SystemUiLyricDiagnostics.record(
            stage = "central",
            event = "started",
            reason = "embedded",
        )
        SystemUiLyricDiagnostics.record(
            stage = "registration",
            event = "provider_registered",
            playerPkg = "com.salt.music",
            providerPkg = "com.salt.music",
        )
        val tRef = SystemUiLyricDiagnostics.resolveTrackRef(
            packageName = "com.salt.music",
            title = "SecretSongTitleNeverLogged",
            artist = "SecretArtistNeverLogged",
            songId = "raw-secret-song-id-999",
        )
        SystemUiLyricDiagnostics.noteSetSongReceived(tRef, lines = 0, durationMs = 215000L)
        SystemUiLyricDiagnostics.record(
            stage = "set_song",
            event = "received",
            reason = "provider_binder",
            playerPkg = "com.salt.music",
            providerPkg = "com.salt.music",
            trackRef = tRef,
            lines = 0,
            nonBlankLines = 0,
            durationMs = 215000L,
            extra = { mapOf("seq" to "1") },
        )
        SystemUiLyricDiagnostics.updateAudioState(
            conflict = false,
            reason = "single_active_stream",
            playerPkg = "com.salt.music",
            suppressed = false,
        )
        SystemUiLyricDiagnostics.updateAnchorState(
            pkg = "com.salt.music",
            trackRef = tRef,
            durationMs = 215000L,
            usable = true,
            playing = true,
        )
        SystemUiLyricDiagnostics.updateSaltFallbackState(
            state = "scheduled",
            reason = "empty_salt_lyrics",
            trackRef = tRef,
            lines = 0,
        )
        SystemUiLyricDiagnostics.record(
            stage = "timeline",
            event = "drop",
            reason = "empty_online_payload",
            playerPkg = "com.salt.music",
            trackRef = tRef,
            lines = 0,
        )
        SystemUiLyricDiagnostics.updateGateState(blocked = false, reason = "pass")
        LyriconDataBridge.updateLyricPackage("com.salt.music")
        LyriconDataBridge.updatePlaybackState(true)
        SystemUiLyricDiagnostics.record(
            stage = "island",
            event = "state",
            reason = "playing_empty_lyric",
            playerPkg = "com.salt.music",
            trackRef = tRef,
            playing = true,
        )
        // 触发播放中空词现场捕获（模拟 NowPlayingCapture 捕获到 playing=true lyric=""）
        NowPlayingSnapshotCapture.capture(app)

        val writer = StringWriter()
        val cacheDir = Files.createTempDirectory("e2e-export-test").toFile()
        try {
            exportAllLogsToWriter(
                context = app,
                writer = writer,
                labels = testLabels(),
                pullSystemUiDiagnostics = { ctx, w ->
                    // 在 Robolectric 同进程内模拟 App 侧与 SystemUI 侧 UID 校验
                    val fetch = SystemUiDiagnosticsExportClient.fetch(
                        context = ctx,
                        callingUidProvider = { 1000 },
                        sendBroadcast = { c, intent ->
                            val req = SystemUiLyricDiagnosticsIpc.parseRequest(intent)!!
                            ShadowBinder.setCallingUid(1000)
                            pub.handle(c, req, senderUid = 10123, senderPackage = SystemUiLyricDiagnosticsIpc.APP_PACKAGE)
                        },
                    )
                    val verifiedLines = when (fetch) {
                        is SystemUiDiagnosticsExportClient.FetchResult.Success ->
                            SystemUiLyricDiagnosticsIpc.formatReportLines(fetch.payload)
                        is SystemUiDiagnosticsExportClient.FetchResult.Failure ->
                            listOf("SystemUI 诊断拉取失败: reason=${fetch.reason}")
                    }
                    verifiedLines.forEach(w::appendLine)
                    true
                },
                exportAppLogs = { _, w ->
                    w.appendLine("12-19 01:00:00.001 I/App: app_still_exported")
                    1
                },
                exportModuleLogs = { _, w ->
                    val xposedRaw = "2026-12-19T01:00:00.001 1000 I/Xposed: unrelated\ncom.other.SecretMod payload\n"
                    val res = LogExportStream.copyXposedLogsWithStats(
                        StringReader(xposedRaw).buffered(),
                        LOG_EXPORT_LEVEL_DEBUG,
                        cacheDir,
                        w,
                    )
                    if (res.exportedEntries == 0) {
                        w.appendLine(LogExportStream.formatZeroMatchStats(res.stats, filesScanned = 1))
                    }
                    res.exportedEntries
                },
            )
        } finally {
            cacheDir.listFiles().orEmpty().forEach { it.delete() }
            cacheDir.delete()
        }

        val exported = writer.toString()
        println("=== SANITIZED_EXPORT_SAMPLE_BEGIN ===")
        println(exported)
        println("=== SANITIZED_EXPORT_SAMPLE_END ===")
        assertTrue(exported.contains("========== SystemUI 诊断 =========="))
        assertTrue(exported.contains("[State/Bridge]"))
        assertTrue(exported.contains("pkg=com.salt.music"))
        assertTrue(exported.contains("playing=true"))
        assertTrue(exported.contains("track=$tRef"))
        assertTrue(exported.contains("[RetainedEmptyIncident] trigger=new_track_still_empty"))
        assertTrue(exported.contains("preview/preview_empty_while_playing"))
        assertTrue(exported.contains("app_still_exported"))
        assertTrue(exported.contains("[ModuleLogFilterStats] filesScanned=1, totalLines=2, totalBlocks=1, unparsedLeadingLines=0, excludedVerbose=0, excludedLevel=0, unmatchedModule=1, matched=0"))
        assertTrue(exported.contains("暂无日志"))
        assertFalse(exported.contains("com.other.SecretMod"))
        assertFalse(exported.contains("SecretSongTitleNeverLogged"))
        assertFalse(exported.contains("SecretArtistNeverLogged"))
        assertFalse(exported.contains("raw-secret-song-id-999"))
    }

    @Test
    fun `unresponsive systemui writes timeout reason and continues exporting app and module logs`() = runBlocking {
        val writer = StringWriter()
        exportAllLogsToWriter(
            context = app,
            writer = writer,
            labels = testLabels(),
            pullSystemUiDiagnostics = { ctx, w ->
                val result = SystemUiDiagnosticsExportClient.fetch(
                    context = ctx,
                    timeoutMs = 80L,
                    callingUidProvider = { 1000 },
                )
                val msg = when (result) {
                    is SystemUiDiagnosticsExportClient.FetchResult.Success -> "unexpected"
                    is SystemUiDiagnosticsExportClient.FetchResult.Failure ->
                        "SystemUI 诊断拉取失败: reason=${result.reason}"
                }
                w.appendLine(msg)
                true
            },
            exportAppLogs = { _, w ->
                w.appendLine("12-19 01:00:00.001 I/App: app_log_ok")
                1
            },
            exportModuleLogs = { _, w ->
                w.appendLine("2026-12-19T01:00:00.001 1000 I/VectorContext: [com.juren233.hyperlyricsenhanced] ok")
                1
            },
        )
        val exported = writer.toString()
        assertTrue(exported.contains("SystemUI 诊断拉取失败: reason=timeout_no_response(80ms)"))
        assertTrue(exported.contains("app_log_ok"))
        assertTrue(exported.contains("[com.juren233.hyperlyricsenhanced] ok"))
    }

    @Test
    fun `publisher rejects unknown uid and non app uid on api 34 plus`() {
        val pub = SystemUiLyricDiagnosticsPublisher(
            isAlive = { true },
            snapshotProvider = SystemUiLyricDiagnostics.buffer::snapshot,
            sdkInt = 34,
        )
        publisher = pub

        var callbackCount = 0
        val receiver = object : ResultReceiver(null) {
            override fun onReceiveResult(resultCode: Int, resultData: Bundle?) {
                callbackCount++
            }
        }
        val req = SystemUiLyricDiagnosticsIpc.Request("0123456789abcdef0123456789abcdef", receiver)

        // 未知 UID (-1) 必须拒绝
        pub.handle(app, req, senderUid = -1, senderPackage = SystemUiLyricDiagnosticsIpc.APP_PACKAGE)
        // 非模块 App UID (10999) 必须拒绝
        pub.handle(app, req, senderUid = 10999, senderPackage = "com.evil.app")
        // 错包名必须拒绝
        pub.handle(app, req, senderUid = 10123, senderPackage = "com.evil.app")
        assertEquals(0, callbackCount)

        // 合法 UID 与包名才允许应答
        pub.handle(app, req, senderUid = 10123, senderPackage = SystemUiLyricDiagnosticsIpc.APP_PACKAGE)
        assertEquals(1, callbackCount)
    }

    @Test
    fun `client rejects untrusted uid, cross request id, missing host token, and accepts later valid reply`() = runBlocking {
        val pub = SystemUiLyricDiagnosticsPublisher(
            isAlive = { true },
            snapshotProvider = SystemUiLyricDiagnostics.buffer::snapshot,
            sdkInt = 34,
        )
        publisher = pub

        // 1. 伪造未知 UID / 错误 UID 回调：必须被拒
        var simulatedCallerUid = -1
        val badUidResult = SystemUiDiagnosticsExportClient.fetch(
            context = app,
            timeoutMs = 120L,
            callingUidProvider = { simulatedCallerUid },
            requestIdGenerator = { "aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa" },
            sendBroadcast = { _, intent ->
                @Suppress("DEPRECATION")
                val rr = intent.getParcelableExtra<ResultReceiver>(SystemUiLyricDiagnosticsIpc.EXTRA_RECEIVER)!!
                val encoded = SystemUiLyricDiagnosticsIpc.encodeBoundedPayload(SystemUiLyricDiagnostics.buffer.snapshot())!!
                rr.send(
                    SystemUiLyricDiagnosticsIpc.RESULT_OK,
                    SystemUiLyricDiagnosticsIpc.encodeOkBundle("aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa", Binder(), encoded),
                )
            },
        )
        assertTrue(badUidResult is SystemUiDiagnosticsExportClient.FetchResult.Failure)
        assertTrue((badUidResult as SystemUiDiagnosticsExportClient.FetchResult.Failure).reason.contains("untrusted_callback_uid"))

        // 2. 跨请求混淆（requestId 不一致）被拒，但随后到达的正确请求仍能成功
        simulatedCallerUid = 1000
        val validResult = SystemUiDiagnosticsExportClient.fetch(
            context = app,
            timeoutMs = 300L,
            callingUidProvider = { 1000 },
            requestIdGenerator = { "bbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbb" },
            sendBroadcast = { _, intent ->
                @Suppress("DEPRECATION")
                val rr = intent.getParcelableExtra<ResultReceiver>(SystemUiLyricDiagnosticsIpc.EXTRA_RECEIVER)!!
                val encoded = SystemUiLyricDiagnosticsIpc.encodeBoundedPayload(SystemUiLyricDiagnostics.buffer.snapshot())!!
                // 先送来错的 requestId（模拟旧请求残留）
                rr.send(
                    SystemUiLyricDiagnosticsIpc.RESULT_OK,
                    SystemUiLyricDiagnosticsIpc.encodeOkBundle("cccccccccccccccccccccccccccccccc", Binder(), encoded),
                )
                // 再送来缺 hostToken 的响应
                rr.send(
                    SystemUiLyricDiagnosticsIpc.RESULT_OK,
                    Bundle().apply {
                        putString(SystemUiLyricDiagnosticsIpc.KEY_REQUEST_ID, "bbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbb")
                        putByteArray(SystemUiLyricDiagnosticsIpc.KEY_PAYLOAD_BYTES, encoded.wireBytes)
                    },
                )
                // 最后送来真实合法的响应
                rr.send(
                    SystemUiLyricDiagnosticsIpc.RESULT_OK,
                    SystemUiLyricDiagnosticsIpc.encodeOkBundle("bbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbb", Binder(), encoded),
                )
            },
        )
        assertTrue(validResult is SystemUiDiagnosticsExportClient.FetchResult.Success)
    }

    @Test
    fun `payload size bounding trims events cleanly and decoder rejects oversize wire payloads`() {
        repeat(150) { idx ->
            SystemUiLyricDiagnostics.record(
                stage = "timeline",
                event = "evt_$idx",
                reason = "r_$idx",
                playerPkg = "com.example.player",
            )
        }
        val payload = SystemUiLyricDiagnostics.buffer.snapshot()
        val full = SystemUiLyricDiagnosticsIpc.encodeBoundedPayload(payload)!!
        // 给定一个更小的上限，强制触发裁剪与 truncated=true
        val tight = SystemUiLyricDiagnosticsIpc.encodeBoundedPayload(
            payload = payload,
            maxWireBytes = (full.wireBytes.size * 2) / 3,
            maxRawBytes = full.rawSize,
        )
        assertNotNull(tight)
        assertTrue(tight!!.truncated)
        val decoded = SystemUiLyricDiagnosticsIpc.decodeBoundedPayload(tight.wireBytes)
        assertTrue(decoded is SystemUiLyricDiagnosticsIpc.DecodeResult.Ok)
        assertTrue((decoded as SystemUiLyricDiagnosticsIpc.DecodeResult.Ok).payload.truncated)

        // 超过解码上限时拒绝
        val tooLarge = SystemUiLyricDiagnosticsIpc.decodeBoundedPayload(
            wireBytes = full.wireBytes,
            maxWireBytes = 32,
            maxRawBytes = full.rawSize,
        )
        assertTrue(tooLarge is SystemUiLyricDiagnosticsIpc.DecodeResult.Error)
        assertTrue((tooLarge as SystemUiLyricDiagnosticsIpc.DecodeResult.Error).reason.startsWith("wire_payload_too_large"))

        val rawTooLarge = SystemUiLyricDiagnosticsIpc.decodeBoundedPayload(
            wireBytes = full.wireBytes,
            maxWireBytes = full.wireBytes.size + 64,
            maxRawBytes = 128,
        )
        assertTrue(rawTooLarge is SystemUiLyricDiagnosticsIpc.DecodeResult.Error)
        assertTrue((rawTooLarge as SystemUiLyricDiagnosticsIpc.DecodeResult.Error).reason.startsWith("raw_payload_too_large"))
    }

    @Test
    fun `release unregisters receiver and ignores subsequent broadcasts`() {
        val pub = SystemUiLyricDiagnosticsPublisher(
            isAlive = { true },
            snapshotProvider = SystemUiLyricDiagnostics.buffer::snapshot,
            sdkInt = 34,
        )
        publisher = pub
        app.registerReceiver(
            pub.receiver,
            IntentFilter(SystemUiLyricDiagnosticsIpc.ACTION),
            SystemUiLyricDiagnosticsIpc.PERMISSION,
            null,
            Context.RECEIVER_EXPORTED,
        )

        var replyCount = 0
        val latch = CountDownLatch(1)
        val rr = object : ResultReceiver(null) {
            override fun onReceiveResult(resultCode: Int, resultData: Bundle?) {
                replyCount++
                latch.countDown()
            }
        }
        val intent = SystemUiLyricDiagnosticsIpc.createRequestIntent("dddddddddddddddddddddddddddddddd", rr)
        val req = SystemUiLyricDiagnosticsIpc.parseRequest(intent)!!
        pub.handle(app, req, senderUid = 10123, senderPackage = SystemUiLyricDiagnosticsIpc.APP_PACKAGE)
        assertTrue(latch.await(2, TimeUnit.SECONDS))
        assertEquals(1, replyCount)

        // 释放后不再应答，也不会再派发任务
        pub.release()
        app.unregisterReceiver(pub.receiver)
        publisher = null
        pub.handle(app, req, senderUid = 10123, senderPackage = SystemUiLyricDiagnosticsIpc.APP_PACKAGE)
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(100))
        assertEquals(1, replyCount)
    }

    private fun testLabels() = ExportAllLogsLabels(
        exportHeader = "========== HyperLyrics Enhanced 调试日志 ==========",
        exportTimeFormat = "导出时间: %1\$s",
        exportEnvironmentTitle = "环境信息",
        exportModuleVersionFormat = "模块版本: %1\$s",
        exportEnabledPluginsTitle = "已启用插件",
        exportEnabledPluginFormat = "  - %1\$s (%2\$s): %3\$s",
        exportNone = "无",
        exportDeviceModelFormat = "手机型号: %1\$s",
        exportSystemVersionFormat = "系统版本号: %1\$s",
        exportAndroidVersionFormat = "Android 版本号: %1\$s",
        exportCurrentMusicAppFormat = "当前音乐 App: %1\$s",
        exportMusicAppVersionFormat = "音乐 App 版本号: %1\$s",
        exportMusicAppInstallSourceFormat = "安装来源: %1\$s",
        exportNotDetected = "未检测到",
        exportUnknown = "未知",
        exportSettingsTitle = "模块设置",
        exportSettingsNote = "未列出的设置项为默认值",
        settingLabels = LogExportSettingLabels("已填写", "未填写", "默认", "%1\$s", "%1\$d", "已自定义"),
        systemUiDiagnosticsTitle = "SystemUI 诊断",
        appLogsTitle = "应用日志",
        moduleLogsTitle = "模块日志",
        noLogsFoundMsg = "暂无日志",
    )
}
