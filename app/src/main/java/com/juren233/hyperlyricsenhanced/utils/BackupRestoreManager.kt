package com.juren233.hyperlyricsenhanced.utils

import com.juren233.hyperlyricsenhanced.common.coroutines.ModuleDispatchers
import android.content.Context
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import top.yukonga.miuix.kmp.basic.SnackbarDuration
import top.yukonga.miuix.kmp.basic.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.core.content.edit
import com.juren233.hyperlyricsenhanced.R
import com.juren233.hyperlyricsenhanced.root.RootApplication
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import com.juren233.hyperlyricsenhanced.common.FloatPreferences
import com.juren233.hyperlyricsenhanced.common.IslandAlbumCoverWhitelist
import com.juren233.hyperlyricsenhanced.common.RootConstants
import com.juren233.hyperlyricsenhanced.common.SensitivePreferences
import com.juren233.hyperlyricsenhanced.common.StorageKeyMigrator
import com.juren233.hyperlyricsenhanced.common.StringSetPreferences
import com.juren233.hyperlyricsenhanced.common.UIConstants

object BackupRestoreManager {
    suspend fun buildBackupJson(context: Context): String = withContext(ModuleDispatchers.IO) {
        val prefs = context.getSharedPreferences(UIConstants.PREF_NAME, Context.MODE_PRIVATE)
        val config = JSONObject()
        prefs.all.forEach { (key, value) ->
            if (key in SensitivePreferences.SECRET_KEYS) return@forEach
            when (value) {
                is Boolean -> config.put(key, value)
                is Int -> config.put(key, value)
                is Float -> config.put(key, value.toDouble())
                is Long -> config.put(key, value)
                is String -> config.put(key, value)
                is Set<*> -> {
                    @Suppress("UNCHECKED_CAST")
                    config.put(key, (value as Set<String>).joinToString(","))
                }
            }
        }
        JSONObject().apply {
            put("version", 1)
            put("timestamp", LocalDateTime.now().format(DateTimeFormatter.ISO_LOCAL_DATE_TIME))
            put("config", config)
        }.toString(2)
    }

    suspend fun restoreFromJson(context: Context, json: String): Boolean = withContext(ModuleDispatchers.IO) {
        val prefs = context.getSharedPreferences(UIConstants.PREF_NAME, Context.MODE_PRIVATE)
        try {
            val root = JSONObject(json)
            if (root.optInt("version", -1) < 1) return@withContext false
            val config = root.getJSONObject("config")
            val restoredKeys = config.keys().asSequence().toSet()
            prefs.edit {
                // 旧版备份里的旧键要按迁移规则生效，不能被设备上现有的新键挡掉。
                StorageKeyMigrator.keysSupersededByRestoredLegacy(restoredKeys).forEach { remove(it) }
                val keys = config.keys()
                while (keys.hasNext()) {
                    val key = keys.next()
                    val value = config.get(key)
                    if (key == "key_send_normal_notification" || key == "key_send_focus_notification" || key == "key_persistent_foreground"
                        || key in SensitivePreferences.SECRET_KEYS) continue
                    if (key in StringSetPreferences.KEYS) {
                        putStringSet(key, StringSetPreferences.parse(value.toString()))
                        continue
                    }
                    if (key in FloatPreferences.KEYS && value is Number) {
                        putFloat(key, value.toFloat())
                        continue
                    }
                    when (value) {
                        is Boolean -> putBoolean(key, value)
                        is Int -> putInt(key, value)
                        is Double, is Float -> putFloat(key, (value as Number).toFloat())
                        is Long -> putLong(key, value)
                        is String -> putString(key, value)
                    }
                }
                IslandAlbumCoverWhitelist.seenCatalogBackfillForRestore(restoredKeys)?.let {
                    putStringSet(RootConstants.KEY_HOOK_ISLAND_ALBUM_COVER_STYLE_APP_WHITELIST_SEEN_CATALOG, it)
                }
            }
            // 旧版备份带的旧键立即换算成当前键（启动时的迁移要等进程重启），随后的全量同步推送的就是迁移后的值。
            StorageKeyMigrator.migrateLegacyKeys(context)
            true
        } catch (_: Exception) { false }
    }
}

class BackupRestoreHelper(
    private val backupLauncher: androidx.activity.result.ActivityResultLauncher<String>,
    private val restoreLauncher: androidx.activity.result.ActivityResultLauncher<Array<String>>
) {
    fun launchBackup() {
        val dateTime = LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyyMMdd_HHmm"))
        backupLauncher.launch("hyperlyricsenhanced_backup_$dateTime.json")
    }

    fun launchRestore() {
        restoreLauncher.launch(arrayOf("application/json"))
    }
}

@Composable
fun rememberBackupRestoreHelper(snackbarHostState: SnackbarHostState): BackupRestoreHelper {
    val context = LocalContext.current
    val coroutineScope = rememberCoroutineScope()

    val msgBackupSuccess = stringResource(R.string.toast_backup_success)
    val fmtBackupFailed = stringResource(R.string.toast_backup_failed)
    val msgRestoreEmpty = stringResource(R.string.toast_restore_empty)
    val msgRestoreSuccess = stringResource(R.string.toast_restore_success)
    val msgRestoreInvalid = stringResource(R.string.toast_restore_invalid)
    val msgRestoreFailed = stringResource(R.string.toast_restore_failed)

    val backupLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/json"),
        onResult = { uri ->
            if (uri == null) return@rememberLauncherForActivityResult
            coroutineScope.launch {
                try {
                    val jsonBytes = BackupRestoreManager.buildBackupJson(context).toByteArray(Charsets.UTF_8)
                    withContext(ModuleDispatchers.IO) {
                        context.contentResolver.openOutputStream(uri)?.use {
                            it.write(jsonBytes)
                            it.flush()
                        }
                    }
                    snackbarHostState.showSnackbar(
                        message = msgBackupSuccess,
                        duration = SnackbarDuration.Custom(2000L)
                    )
                } catch (e: Exception) {
                    snackbarHostState.showSnackbar(
                        message = fmtBackupFailed.format(e.message),
                        duration = SnackbarDuration.Custom(2000L)
                    )
                }
            }
        }
    )

    val restoreLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument(),
        onResult = { uri ->
            if (uri == null) return@rememberLauncherForActivityResult
            coroutineScope.launch {
                try {
                    val json = withContext(ModuleDispatchers.IO) {
                        context.contentResolver.openInputStream(uri)?.use {
                            it.bufferedReader(Charsets.UTF_8).readText()
                        } ?: ""
                    }
                    if (json.isBlank()) {
                        snackbarHostState.showSnackbar(
                            message = msgRestoreEmpty,
                            duration = SnackbarDuration.Custom(2000L)
                        )
                        return@launch
                    }
                    val success = BackupRestoreManager.restoreFromJson(context, json)
                    if (success) RootApplication.syncAllPreferences()
                    snackbarHostState.showSnackbar(
                        message = if (success) msgRestoreSuccess else msgRestoreInvalid,
                        duration = SnackbarDuration.Custom(2000L)
                    )
                } catch (_: Exception) {
                    snackbarHostState.showSnackbar(
                        message = msgRestoreFailed,
                        duration = SnackbarDuration.Custom(2000L)
                    )
                }
            }
        }
    )

    return remember(backupLauncher, restoreLauncher) {
        BackupRestoreHelper(backupLauncher, restoreLauncher)
    }
}
