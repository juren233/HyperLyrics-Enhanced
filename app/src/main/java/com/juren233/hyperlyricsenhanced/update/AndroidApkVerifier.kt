/*
 * Copyright 2026 juren233
 * Licensed under the Apache License, Version 2.0
 * http://www.apache.org/licenses/LICENSE-2.0
 */

package com.juren233.hyperlyricsenhanced.update

import android.content.Context
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import java.io.File

/**
 * 用系统的安装包解析核对：包名一致、构建号就是 manifest 写的那个、签名证书和已装模块相同。
 * 签名不同 pm 本来也会拒装，这里提前拦下来，好回退到完整包而不是白白失败。
 */
class AndroidApkVerifier(context: Context) : ApkVerifier {
    private val appContext = context.applicationContext ?: context

    override fun verify(apk: File, expectedVersionCode: Long): Boolean {
        val pm = appContext.packageManager
        val flags = PackageManager.PackageInfoFlags.of(PackageManager.GET_SIGNING_CERTIFICATES.toLong())
        val archive = pm.getPackageArchiveInfo(apk.absolutePath, flags) ?: return false
        val installed = pm.getPackageInfo(appContext.packageName, flags)
        return archive.packageName == appContext.packageName &&
            archive.longVersionCode == expectedVersionCode &&
            signatures(archive) == signatures(installed) &&
            signatures(installed).isNotEmpty()
    }

    private fun signatures(info: PackageInfo): Set<String> =
        info.signingInfo?.apkContentsSigners.orEmpty().map { it.toCharsString() }.toSet()
}
