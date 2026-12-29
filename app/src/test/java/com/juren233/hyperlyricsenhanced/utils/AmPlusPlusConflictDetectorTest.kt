/*
 * Copyright 2026 juren233
 * Licensed under the Apache License, Version 2.0
 * http://www.apache.org/licenses/LICENSE-2.0
 */

package com.juren233.hyperlyricsenhanced.utils

import android.content.Context
import android.content.SharedPreferences
import android.content.pm.ApplicationInfo
import android.content.pm.PackageInfo
import android.database.sqlite.SQLiteDatabase
import androidx.test.core.app.ApplicationProvider
import com.juren233.hyperlyricsenhanced.common.UIConstants
import com.juren233.hyperlyricsenhanced.root.RootApplication
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.io.File
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [37])
class AmPlusPlusConflictDetectorTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @After
    fun tearDown() {
        AmPlusPlusConflictStore.resetForTest()
        RootApplication.setXposedServiceForTest(null)
    }

    private fun fakeRemoteProvider(
        remotePrefs: SharedPreferences,
        failReads: AtomicBoolean = AtomicBoolean(false),
    ): (String) -> SharedPreferences? = {
        if (failReads.get()) throw IllegalStateException("ipc failed")
        remotePrefs
    }

    @Test
    fun `parser matches loaded in line for release package`() {
        val raw =
            "[ 2026-12-29T21:43:50.161     10361: 11382: 11382 I/LSPosedFramework ] " +
                "(com.apple.android.music)[dev.amenhancer.module,AppleMusicEnhancer,2c76-1a2c20afe0e-2-2,0,1] " +
                "loaded in com.apple.android.music; framework=LSPosed API=102"
        val record = AmPlusPlusLogParser.parse(raw)
        assertNotNull(record)
        assertEquals("2026-12-29T21:43:50.161", record!!.time)
        assertEquals(11382, record.pid)
        assertEquals("com.apple.android.music", record.process)
        assertEquals("dev.amenhancer.module", record.modulePackage)
        assertEquals("loaded in com.apple.android.music; framework=LSPosed API=102", record.message)
        assertFalse(record.isStandalonePlayerActive)
    }

    @Test
    fun `parser matches debug package and subprocess`() {
        val raw =
            "[ 2026-12-29T21:43:51.002     10361: 22100: 22100 I/LSPosedFramework ] " +
                "(com.apple.android.music:playback)[dev.amenhancer.module.debug,AME,abc-1,0,1] " +
                "hook installed"
        val record = AmPlusPlusLogParser.parse(raw)
        assertNotNull(record)
        assertEquals("dev.amenhancer.module.debug", record!!.modulePackage)
        assertEquals("com.apple.android.music:playback", record.process)
        assertEquals(22100, record.pid)
        assertFalse(record.isStandalonePlayerActive)
    }

    @Test
    fun `parser detects standalone player active line`() {
        val raw =
            "[ 2026-12-29T21:43:54.830     10361: 11382: 11382 I/LSPosedFramework ] " +
                "(com.apple.android.music)[dev.amenhancer.module,AppleMusicEnhancer,2c76-1a2c20afe0e-2-30,0,1] " +
                "standalone_player: ACTIVE - 独立播放器已就绪 [7.1.0 (1635)]"
        val record = AmPlusPlusLogParser.parse(raw)
        assertNotNull(record)
        assertTrue(record!!.isStandalonePlayerActive)
        assertTrue(record.message.contains("standalone_player: ACTIVE"))
        assertEquals(raw, record.raw)
    }

    @Test
    fun `parser skips continuation chunks other processes and own module`() {
        val continuation =
            "[ 2026-12-29T21:43:54.831     10361: 11382: 11382 I/LSPosedFramework ] " +
                "(com.apple.android.music)[dev.amenhancer.module,AppleMusicEnhancer,2c76-1a2c20afe0e-2-30,1,1] " +
                "standalone_player: ACTIVE"
        val otherProcess =
            "[ 2026-12-29T21:43:54.832     1000: 1200: 1200 I/LSPosedFramework ] " +
                "(com.android.systemui)[dev.amenhancer.module,AppleMusicEnhancer,2c76-1a2c20afe0e-2-31,0,1] " +
                "loaded in com.android.systemui"
        val ownModule =
            "[ 2026-12-29T21:43:54.833     10361: 11382: 11382 I/LSPosedFramework ] " +
                "(com.apple.android.music)[com.juren233.hyperlyricsenhanced,null,2c76-1a2c20afe0e-2-32,0,1] " +
                "[HookEntry] 模块加载完成"

        assertNull(AmPlusPlusLogParser.parse(continuation))
        assertNull(AmPlusPlusLogParser.parse(otherProcess))
        assertNull(AmPlusPlusLogParser.parse(ownModule))
        assertNull(AmPlusPlusLogParser.parse("not a log line"))
    }

    @Test
    fun `queryEnabledInDatabase handles Vector schema enabled scoped and disabled cases`() {
        val dbFile = tempFolder.newFile("vector_modules_config.db")
        SQLiteDatabase.openOrCreateDatabase(dbFile, null).use { db ->
            db.execSQL(
                "CREATE TABLE modules (mid INTEGER PRIMARY KEY, module_pkg_name TEXT, enabled INTEGER, auto_include INTEGER DEFAULT 0)",
            )
            db.execSQL(
                "CREATE TABLE scope (mid INTEGER, app_pkg_name TEXT, user_id INTEGER)",
            )
            db.execSQL("INSERT INTO modules VALUES (1, 'dev.amenhancer.module', 1, 0)")
            db.execSQL("INSERT INTO modules VALUES (2, 'dev.amenhancer.module.debug', 1, 0)")
            db.execSQL("INSERT INTO scope VALUES (1, 'com.apple.android.music', 0)")
            db.execSQL("INSERT INTO scope VALUES (2, 'com.other.app', 0)")
        }

        val candidates = listOf("dev.amenhancer.module", "dev.amenhancer.module.debug")
        assertEquals(
            listOf("dev.amenhancer.module"),
            AmPlusPlusConflictDetector.queryEnabledInDatabase(dbFile, candidates, userId = 0),
        )

        SQLiteDatabase.openDatabase(dbFile.path, null, SQLiteDatabase.OPEN_READWRITE).use { db ->
            db.execSQL("UPDATE modules SET enabled = 0 WHERE mid = 1")
        }
        assertEquals(
            emptyList<String>(),
            AmPlusPlusConflictDetector.queryEnabledInDatabase(dbFile, candidates, userId = 0),
        )
    }

    @Test
    fun `queryEnabledInDatabase replays uncheckpointed WAL commit`() {
        val dir = tempFolder.newFolder("wal_probe")
        val dbFile = File(dir, "modules_config.db")
        val walFile = File(dir, "modules_config.db-wal")

        val writer = SQLiteDatabase.openOrCreateDatabase(dbFile, null)
        writer.enableWriteAheadLogging()
        writer.execSQL(
            "CREATE TABLE modules (mid INTEGER PRIMARY KEY, module_pkg_name TEXT, enabled INTEGER)",
        )
        writer.execSQL("CREATE TABLE scope (mid INTEGER, app_pkg_name TEXT, user_id INTEGER)")
        writer.execSQL("INSERT INTO modules VALUES (10, 'dev.amenhancer.module', 0)")
        writer.execSQL("INSERT INTO scope VALUES (10, 'com.apple.android.music', 0)")
        writer.rawQuery("PRAGMA wal_checkpoint(TRUNCATE)", null).use { it.moveToFirst() }

        // 提交一次未 checkpoint 的更新，然后直接把 db 和 -wal 拷贝到新目录模拟 root 读取。
        writer.execSQL("UPDATE modules SET enabled = 1 WHERE mid = 10")
        assertTrue(walFile.isFile && walFile.length() > 0L)

        val copyDir = tempFolder.newFolder("wal_probe_copy")
        val dbCopy = File(copyDir, "modules_config.db")
        val walCopy = File(copyDir, "modules_config.db-wal")
        dbFile.copyTo(dbCopy, overwrite = true)
        walFile.copyTo(walCopy, overwrite = true)
        writer.close()

        assertEquals(
            listOf("dev.amenhancer.module"),
            AmPlusPlusConflictDetector.queryEnabledInDatabase(
                dbFile = dbCopy,
                candidatePackages = listOf("dev.amenhancer.module"),
                userId = 0,
            ),
        )
    }

    @Test
    fun `queryEnabledInDatabase handles legacy LSPosed modules_state schema`() {
        val dbFile = tempFolder.newFile("legacy_modules_config.db")
        SQLiteDatabase.openOrCreateDatabase(dbFile, null).use { db ->
            db.execSQL("CREATE TABLE modules (mid INTEGER PRIMARY KEY, module_pkg_name TEXT)")
            db.execSQL("CREATE TABLE modules_state (module_pkg_name TEXT, enabled INTEGER)")
            db.execSQL("CREATE TABLE scope (mid INTEGER, app_pkg_name TEXT, user_id INTEGER)")
            db.execSQL("INSERT INTO modules VALUES (7, 'dev.amenhancer.module')")
            db.execSQL("INSERT INTO modules_state VALUES ('dev.amenhancer.module', 1)")
            db.execSQL("INSERT INTO scope VALUES (7, 'com.apple.android.music', 0)")
        }

        assertEquals(
            listOf("dev.amenhancer.module"),
            AmPlusPlusConflictDetector.queryEnabledInDatabase(
                dbFile = dbFile,
                candidatePackages = listOf("dev.amenhancer.module"),
                userId = 0,
            ),
        )

        SQLiteDatabase.openDatabase(dbFile.path, null, SQLiteDatabase.OPEN_READWRITE).use { db ->
            db.execSQL("UPDATE modules_state SET enabled = 0 WHERE module_pkg_name = 'dev.amenhancer.module'")
        }
        assertEquals(
            emptyList<String>(),
            AmPlusPlusConflictDetector.queryEnabledInDatabase(
                dbFile = dbFile,
                candidatePackages = listOf("dev.amenhancer.module"),
                userId = 0,
            ),
        )
    }

    @Test
    fun `queryEnabledInDatabase handles modern LSPosed 2x and Vector schema without mid column`() {
        val dbFile = tempFolder.newFile("modern_lsposed_v2_config.db")
        SQLiteDatabase.openOrCreateDatabase(dbFile, null).use { db ->
            db.execSQL(
                "CREATE TABLE modules (module_pkg_name TEXT PRIMARY KEY NOT NULL, apk_path TEXT)",
            )
            db.execSQL(
                "CREATE TABLE modules_state (" +
                    "module_pkg_name TEXT NOT NULL, " +
                    "user_id INTEGER NOT NULL, " +
                    "enabled BOOLEAN DEFAULT 0, " +
                    "scope_request_blocked BOOLEAN DEFAULT 0, " +
                    "PRIMARY KEY (module_pkg_name, user_id))",
            )
            db.execSQL(
                "CREATE TABLE scope (" +
                    "module_pkg_name TEXT NOT NULL, " +
                    "app_pkg_name TEXT NOT NULL, " +
                    "user_id INTEGER NOT NULL, " +
                    "PRIMARY KEY (module_pkg_name, app_pkg_name, user_id))",
            )
            db.execSQL("INSERT INTO modules VALUES ('dev.amenhancer.module', '/data/app/am/base.apk')")
            db.execSQL("INSERT INTO modules VALUES ('dev.amenhancer.module.debug', '/data/app/amdbg/base.apk')")
            db.execSQL("INSERT INTO modules_state VALUES ('dev.amenhancer.module', 0, 1, 0)")
            db.execSQL("INSERT INTO modules_state VALUES ('dev.amenhancer.module.debug', 999, 1, 0)")
            db.execSQL("INSERT INTO scope VALUES ('dev.amenhancer.module', 'com.apple.android.music', 0)")
            db.execSQL("INSERT INTO scope VALUES ('dev.amenhancer.module.debug', 'com.apple.android.music', 999)")
        }

        val candidates = listOf("dev.amenhancer.module", "dev.amenhancer.module.debug")
        assertEquals(
            listOf("dev.amenhancer.module"),
            AmPlusPlusConflictDetector.queryEnabledInDatabase(dbFile, candidates, userId = 0),
        )

        // 停用模块后即使 scope 行仍保留，也必须返回空列表（非 null）以阻止回退旧日志误报。
        SQLiteDatabase.openDatabase(dbFile.path, null, SQLiteDatabase.OPEN_READWRITE).use { db ->
            db.execSQL(
                "UPDATE modules_state SET enabled = 0 WHERE module_pkg_name = 'dev.amenhancer.module' AND user_id = 0",
            )
        }
        assertEquals(
            emptyList<String>(),
            AmPlusPlusConflictDetector.queryEnabledInDatabase(dbFile, candidates, userId = 0),
        )
    }

    @Test
    fun `queryEnabledInDatabase replays uncheckpointed WAL disable on modern schema`() {
        val dir = tempFolder.newFolder("modern_wal_src")
        val dbFile = File(dir, "modules_config.db")
        val walFile = File(dir, "modules_config.db-wal")

        val writer = SQLiteDatabase.openOrCreateDatabase(dbFile, null)
        writer.enableWriteAheadLogging()
        writer.execSQL("CREATE TABLE modules (module_pkg_name TEXT PRIMARY KEY NOT NULL, apk_path TEXT)")
        writer.execSQL("CREATE TABLE modules_state (module_pkg_name TEXT NOT NULL, user_id INTEGER NOT NULL, enabled BOOLEAN DEFAULT 0)")
        writer.execSQL("CREATE TABLE scope (module_pkg_name TEXT NOT NULL, app_pkg_name TEXT NOT NULL, user_id INTEGER NOT NULL)")
        writer.execSQL("INSERT INTO modules VALUES ('dev.amenhancer.module', '/data/app/am/base.apk')")
        writer.execSQL("INSERT INTO modules_state VALUES ('dev.amenhancer.module', 0, 1)")
        writer.execSQL("INSERT INTO scope VALUES ('dev.amenhancer.module', 'com.apple.android.music', 0)")
        writer.rawQuery("PRAGMA wal_checkpoint(TRUNCATE)", null).use { it.moveToFirst() }

        // 模拟用户在 LSPosed 管理器关闭 AM++，变更仍在 WAL 尚未 checkpoint。
        writer.execSQL("UPDATE modules_state SET enabled = 0 WHERE module_pkg_name = 'dev.amenhancer.module' AND user_id = 0")
        assertTrue(walFile.isFile && walFile.length() > 0L)

        val copyDir = tempFolder.newFolder("modern_wal_copy")
        val dbCopy = File(copyDir, "modules_config.db")
        val walCopy = File(copyDir, "modules_config.db-wal")
        dbFile.copyTo(dbCopy, overwrite = true)
        walFile.copyTo(walCopy, overwrite = true)
        writer.close()

        assertEquals(
            emptyList<String>(),
            AmPlusPlusConflictDetector.queryEnabledInDatabase(
                dbFile = dbCopy,
                candidatePackages = listOf("dev.amenhancer.module"),
                userId = 0,
            ),
        )
    }

    @Test
    fun `queryEnabledInDatabase returns null when modules table missing`() {
        val dbFile = tempFolder.newFile("empty_modules_config.db")
        SQLiteDatabase.openOrCreateDatabase(dbFile, null).use { db ->
            db.execSQL("CREATE TABLE unrelated (id INTEGER PRIMARY KEY)")
        }
        assertNull(
            AmPlusPlusConflictDetector.queryEnabledInDatabase(
                dbFile = dbFile,
                candidatePackages = listOf("dev.amenhancer.module"),
                userId = 0,
            ),
        )
    }

    @Test
    fun `effectiveRemotePreferenceValue suppresses apple music entry only when conflict active`() {
        assertEquals(
            false,
            RootApplication.effectiveRemotePreferenceValue(
                UIConstants.KEY_FEATURE_ENTRY_APPLE_MUSIC,
                true,
                amPlusPlusConflictActive = true,
            ),
        )
        assertEquals(
            true,
            RootApplication.effectiveRemotePreferenceValue(
                UIConstants.KEY_FEATURE_ENTRY_APPLE_MUSIC,
                true,
                amPlusPlusConflictActive = false,
            ),
        )
        assertEquals(
            false,
            RootApplication.effectiveRemotePreferenceValue(
                UIConstants.KEY_FEATURE_ENTRY_APPLE_MUSIC,
                false,
                amPlusPlusConflictActive = false,
            ),
        )
        assertEquals(
            true,
            RootApplication.effectiveRemotePreferenceValue(
                "other_boolean_key",
                true,
                amPlusPlusConflictActive = true,
            ),
        )

        AmPlusPlusConflictStore.setStateForTest(AmPlusPlusConflictState.enabled())
        assertEquals(
            false,
            RootApplication.effectiveRemotePreferenceValue(
                UIConstants.KEY_FEATURE_ENTRY_APPLE_MUSIC,
                true,
            ),
        )
    }

    @Test
    fun `parser extracts uid and userId and ps parser filters by userId and subprocesses`() {
        val user999 =
            "[ 2026-12-29T21:43:50.161   99910361: 11382: 11382 I/LSPosedFramework ] " +
                "(com.apple.android.music:playback)[dev.amenhancer.module,AME,1,0,1] loaded"
        val record = AmPlusPlusLogParser.parse(user999)
        assertNotNull(record)
        assertEquals(99910361, record!!.uid)
        assertEquals(999, record.userId)

        val psLines = listOf(
            "  UID   PID NAME",
            "10361 11382 com.apple.android.music",
            "10361 11400 com.apple.android.music:playback",
            "99910361 22000 com.apple.android.music",
            "10507 31901 com.juren233.hyperlyricsenhanced",
        )
        assertEquals(setOf(11382, 11400), AmPlusPlusConflictDetector.parseLiveAppleMusicPidsFromPs(psLines, userId = 0))
        assertEquals(setOf(22000), AmPlusPlusConflictDetector.parseLiveAppleMusicPidsFromPs(psLines, userId = 999))
    }

    @Test
    fun `queryEnabledInDatabase returns null when auto_include schema is unrecognized`() {
        val dbFile = tempFolder.newFile("unknown_auto_include.db")
        SQLiteDatabase.openOrCreateDatabase(dbFile, null).use { db ->
            db.execSQL("CREATE TABLE modules (module_pkg_name TEXT PRIMARY KEY)")
            db.execSQL("CREATE TABLE modules_state (module_pkg_name TEXT, user_id INTEGER, enabled INTEGER)")
            db.execSQL("CREATE TABLE scope (module_pkg_name TEXT, app_pkg_name TEXT, user_id INTEGER)")
            db.execSQL("CREATE TABLE auto_include (unknown_col INTEGER)")
            db.execSQL("INSERT INTO modules VALUES ('dev.amenhancer.module')")
            db.execSQL("INSERT INTO modules_state VALUES ('dev.amenhancer.module', 0, 1)")
        }
        assertNull(
            AmPlusPlusConflictDetector.queryEnabledInDatabase(
                dbFile = dbFile,
                candidatePackages = listOf("dev.amenhancer.module"),
                userId = 0,
            ),
        )
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    @Test
    fun `cold start bind defers Apple Music entry until detection and never flashes true`() = runTest {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val localPrefs = context.getSharedPreferences(UIConstants.PREF_NAME, Context.MODE_PRIVATE)
        localPrefs.edit().clear()
            .putBoolean(UIConstants.KEY_FEATURE_ENTRY_APPLE_MUSIC, true)
            .putString("other_key", "hello")
            .commit()

        val remotePrefs = context.getSharedPreferences("remote_cold_start_test", Context.MODE_PRIVATE)
        // 模拟上次已因冲突压成 false。
        remotePrefs.edit().clear()
            .putBoolean(UIConstants.KEY_FEATURE_ENTRY_APPLE_MUSIC, false)
            .commit()

        val gate = CompletableDeferred<AmPlusPlusConflictState>()
        val dispatcher = StandardTestDispatcher(testScheduler)
        AmPlusPlusConflictStore.configureForTest(
            dispatcher = dispatcher,
            detector = { gate.await() },
        )

        val gen = RootApplication.simulateServiceBoundForTest(fakeRemoteProvider(remotePrefs))
        RootApplication.syncAllPreferences(context, skipAppleMusicEntry = true)
        AmPlusPlusConflictStore.onServiceBound(context, gen)

        // 检测尚未完成时，其它键已同步，Apple Music 入口仍保持上次的 false，绝不抢先写 true。
        assertEquals("hello", remotePrefs.getString("other_key", null))
        assertFalse(remotePrefs.getBoolean(UIConstants.KEY_FEATURE_ENTRY_APPLE_MUSIC, true))

        gate.complete(AmPlusPlusConflictState.enabled(matchedPackages = listOf("dev.amenhancer.module")))
        advanceUntilIdle()

        assertTrue(AmPlusPlusConflictStore.isActive)
        assertFalse(remotePrefs.getBoolean(UIConstants.KEY_FEATURE_ENTRY_APPLE_MUSIC, true))
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    @Test
    fun `detect before bind failure retry rebind and missing key restoration work cleanly`() = runTest {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val shadowPm = shadowOf(context.packageManager)
        shadowPm.installPackage(
            PackageInfo().apply {
                packageName = AmPlusPlusLogParser.APPLE_MUSIC_PACKAGE
                applicationInfo = ApplicationInfo().apply { packageName = AmPlusPlusLogParser.APPLE_MUSIC_PACKAGE }
            },
        )
        // 本地缺 KEY_FEATURE_ENTRY_APPLE_MUSIC 键（依赖已安装 Apple Music 的默认值 true）。
        val localPrefs = context.getSharedPreferences(UIConstants.PREF_NAME, Context.MODE_PRIVATE)
        localPrefs.edit().clear().commit()

        val remotePrefs = context.getSharedPreferences("remote_rebind_test", Context.MODE_PRIVATE)
        remotePrefs.edit().clear().commit()

        var now = 10_000L
        var nextDetected = AmPlusPlusConflictState.enabled(matchedPackages = listOf("dev.amenhancer.module"))
        val dispatcher = StandardTestDispatcher(testScheduler)
        AmPlusPlusConflictStore.configureForTest(
            dispatcher = dispatcher,
            detector = { nextDetected },
            clockMs = { now },
        )

        // 1. 检测先于服务绑定完成：此时服务为空，不能误记已同步。
        AmPlusPlusConflictStore.refresh(context, force = true)
        advanceUntilIdle()
        assertTrue(AmPlusPlusConflictStore.isActive)
        assertFalse(remotePrefs.contains(UIConstants.KEY_FEATURE_ENTRY_APPLE_MUSIC))

        // 2. 首次绑定但单次 IPC 失败：不应记已同步，下一次刷新可重试成功。
        val failFlag = AtomicBoolean(true)
        val gen1 = RootApplication.simulateServiceBoundForTest(fakeRemoteProvider(remotePrefs, failFlag))
        AmPlusPlusConflictStore.onServiceBound(context, gen1)
        advanceUntilIdle()
        assertFalse(remotePrefs.contains(UIConstants.KEY_FEATURE_ENTRY_APPLE_MUSIC))

        failFlag.set(false)
        now += 5_000L
        AmPlusPlusConflictStore.refresh(context, force = true)
        advanceUntilIdle()
        assertTrue(remotePrefs.contains(UIConstants.KEY_FEATURE_ENTRY_APPLE_MUSIC))
        assertFalse(remotePrefs.getBoolean(UIConstants.KEY_FEATURE_ENTRY_APPLE_MUSIC, true))

        // 3. 服务换代（重绑）：旧代次写入被拒绝，新代次正常对账。
        val remotePrefs2 = context.getSharedPreferences("remote_rebind_test_2", Context.MODE_PRIVATE)
        remotePrefs2.edit().clear().commit()
        val gen2 = RootApplication.simulateServiceBoundForTest(fakeRemoteProvider(remotePrefs2))
        assertFalse(RootApplication.reconcileAppleMusicFeatureEntry(context, conflictActive = false, expectedGeneration = gen1))
        assertFalse(remotePrefs2.contains(UIConstants.KEY_FEATURE_ENTRY_APPLE_MUSIC))

        AmPlusPlusConflictStore.onServiceBound(context, gen2)
        advanceUntilIdle()
        assertFalse(remotePrefs2.getBoolean(UIConstants.KEY_FEATURE_ENTRY_APPLE_MUSIC, true))

        // 4. 解除冲突（本地缺键）：应恢复远端为默认 true。
        nextDetected = AmPlusPlusConflictState.disabled(AmPlusPlusConflictSource.LSPOSED_CONFIG_DB)
        now += 5_000L
        AmPlusPlusConflictStore.refresh(context, force = true)
        advanceUntilIdle()
        assertFalse(AmPlusPlusConflictStore.isActive)
        assertTrue(remotePrefs2.getBoolean(UIConstants.KEY_FEATURE_ENTRY_APPLE_MUSIC, false))
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    @Test
    fun `store preserves confirmed conflict on unknown drops stale log submit and coalesces concurrent refreshes`() = runTest {
        val context = ApplicationProvider.getApplicationContext<Context>()
        var now = 1_000L
        val calls = AtomicInteger(0)
        val firstGate = CompletableDeferred<AmPlusPlusConflictState>()
        val dispatcher = StandardTestDispatcher(testScheduler)
        AmPlusPlusConflictStore.configureForTest(
            dispatcher = dispatcher,
            detector = {
                val n = calls.incrementAndGet()
                if (n == 1) firstGate.await() else AmPlusPlusConflictState.unknown()
            },
            reconciler = { _, _, _ -> true },
            clockMs = { now },
        )

        // 同帧双 refresh（false + force=true，间隔 < 150ms）：复用同一在途任务，不发第二次检测。
        AmPlusPlusConflictStore.refresh(context, force = false)
        now += 20L
        AmPlusPlusConflictStore.refresh(context, force = true)
        firstGate.complete(AmPlusPlusConflictState.enabled(matchedPackages = listOf("dev.amenhancer.module")))
        advanceUntilIdle()
        assertEquals(1, calls.get())
        assertTrue(AmPlusPlusConflictStore.isActive)

        // 后续检测返回 UNKNOWN：绝不把已确认的 ENABLED 冲成 false。
        now += 5_000L
        AmPlusPlusConflictStore.refresh(context, force = true)
        advanceUntilIdle()
        assertEquals(2, calls.get())
        assertTrue(AmPlusPlusConflictStore.isActive)

        // 过时版本号的 submitObservedState（如旧日志扫描晚到）必须被丢弃。
        val staleVersion = AmPlusPlusConflictStore.currentStateVersion() - 1L
        AmPlusPlusConflictStore.submitObservedState(
            context = context,
            observed = AmPlusPlusConflictState.disabled(AmPlusPlusConflictSource.LSPOSED_MODULE_LOG),
            expectedVersion = staleVersion,
        )
        advanceUntilIdle()
        assertTrue(AmPlusPlusConflictStore.isActive)

        // 中途超过 150ms 到来的 force=true 排一次尾随刷新且不会卡死 inFlightJob。
        val slowGate = CompletableDeferred<AmPlusPlusConflictState>()
        val calls2 = AtomicInteger(0)
        AmPlusPlusConflictStore.configureForTest(
            dispatcher = dispatcher,
            detector = {
                val n = calls2.incrementAndGet()
                if (n == 1) slowGate.await() else AmPlusPlusConflictState.disabled()
            },
            reconciler = { _, _, _ -> true },
            clockMs = { now },
        )
        AmPlusPlusConflictStore.refresh(context, force = false)
        now += 500L
        AmPlusPlusConflictStore.refresh(context, force = true)
        slowGate.complete(AmPlusPlusConflictState.enabled())
        advanceUntilIdle()
        assertEquals(2, calls2.get())
        assertFalse(AmPlusPlusConflictStore.isActive)
    }
}
