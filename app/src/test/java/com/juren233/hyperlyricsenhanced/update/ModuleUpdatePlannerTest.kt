/*
 * Copyright 2026 juren233
 * Licensed under the Apache License, Version 2.0
 * http://www.apache.org/licenses/LICENSE-2.0
 */

package com.juren233.hyperlyricsenhanced.update

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class ModuleUpdatePlannerTest {

    private val shaA = "a".repeat(64)
    private val shaB = "b".repeat(64)
    private val shaC = "c".repeat(64)

    private fun manifest(
        channel: String,
        tag: String,
        code: Long,
        variants: Set<ModuleBuildVariant> = setOf(ModuleBuildVariant.RELEASE, ModuleBuildVariant.DEBUG),
        patchBase: String = shaA,
    ) = UpdateManifest(
        schema = 1,
        channel = channel,
        tag = tag,
        versionName = tag,
        versionCode = code,
        variants = variants.associate { v ->
            v.key to VariantManifest(
                full = ReleaseFile("HyperLyrics.Enhanced-${v.key}-$tag-$code.apk", 30_000_000, shaB),
                slim = SlimTarget(60_000_000, shaC),
                patches = listOf(PatchFile(code - 1, patchBase, "hle-${v.key}-${code - 1}-aaaa-to-$code.hlepatch", 2_000_000, shaB)),
            )
        },
    )

    private val stable = manifest("stable", "v8.5.0", 250120)
    private val beta = manifest("beta", "v8.6.0-beta.1", 250130)
    private val canary = manifest("canary", "canary", 250140, setOf(ModuleBuildVariant.DEBUG))
    private val all = mapOf(ReleaseSource.STABLE to stable, ReleaseSource.BETA to beta, ReleaseSource.CANARY to canary)

    @Test
    fun `each channel only sees its own and more stable sources`() {
        val r = ModuleBuildVariant.RELEASE
        val d = ModuleBuildVariant.DEBUG
        assertEquals(stable, ModuleUpdatePlanner.pickNewest(all, ModuleUpdateChannel.STABLE, r, 250000))
        assertEquals(beta, ModuleUpdatePlanner.pickNewest(all, ModuleUpdateChannel.BETA, r, 250000))
        assertEquals(canary, ModuleUpdatePlanner.pickNewest(all, ModuleUpdateChannel.CANARY, d, 250000))
        assertNull(ModuleUpdatePlanner.pickNewest(all, ModuleUpdateChannel.OFF, r, 0))
    }

    @Test
    fun `beta channel moves to a stable release once it is newer than the last beta`() {
        val newerStable = manifest("stable", "v8.6.0", 250135)
        val picked = ModuleUpdatePlanner.pickNewest(
            all + (ReleaseSource.STABLE to newerStable), ModuleUpdateChannel.BETA, ModuleBuildVariant.RELEASE, 250130,
        )
        assertEquals(newerStable, picked)
    }

    @Test
    fun `never downgrades or reinstalls the same build`() {
        val d = ModuleBuildVariant.DEBUG
        assertNull(ModuleUpdatePlanner.pickNewest(all, ModuleUpdateChannel.CANARY, d, 250140))
        assertNull(ModuleUpdatePlanner.pickNewest(all, ModuleUpdateChannel.CANARY, d, 250200))
        assertNull(ModuleUpdatePlanner.pickNewest(all, ModuleUpdateChannel.STABLE, ModuleBuildVariant.RELEASE, 250120))
    }

    @Test
    fun `canary channel ignores sources without a debug package`() {
        val releaseOnlyBeta = manifest("beta", "v8.6.0-beta.2", 250150, setOf(ModuleBuildVariant.RELEASE))
        val picked = ModuleUpdatePlanner.pickNewest(
            all + (ReleaseSource.BETA to releaseOnlyBeta), ModuleUpdateChannel.CANARY, ModuleBuildVariant.DEBUG, 250000,
        )
        assertEquals(canary, picked)
    }

    @Test
    fun `same build number prefers the more stable source`() {
        val sameCodeCanary = manifest("canary", "canary", 250130, setOf(ModuleBuildVariant.DEBUG))
        val picked = ModuleUpdatePlanner.pickNewest(
            all + (ReleaseSource.CANARY to sameCodeCanary), ModuleUpdateChannel.CANARY, ModuleBuildVariant.DEBUG, 250000,
        )
        assertEquals(beta, picked)
    }

    @Test
    fun `variant switch allows the same build number but not older`() {
        val r = ModuleBuildVariant.RELEASE
        assertEquals(beta, ModuleUpdatePlanner.pickForVariantSwitch(all, ModuleUpdateChannel.BETA, r, 250130))
        assertNull(ModuleUpdatePlanner.pickForVariantSwitch(all, ModuleUpdateChannel.BETA, r, 250131))
    }

    @Test
    fun `canary or the debug switch selects debug packages`() {
        assertEquals(ModuleBuildVariant.DEBUG, ModuleBuildVariant.wanted(ModuleUpdateChannel.CANARY, false))
        assertEquals(ModuleBuildVariant.DEBUG, ModuleBuildVariant.wanted(ModuleUpdateChannel.BETA, true))
        assertEquals(ModuleBuildVariant.RELEASE, ModuleBuildVariant.wanted(ModuleUpdateChannel.STABLE, false))
    }

    @Test
    fun `patch is used only when the installed apk is its base`() {
        val r = ModuleBuildVariant.RELEASE
        val patch = ModuleUpdatePlanner.plan(beta, r, shaA.uppercase())
        assertTrue(patch is ModuleUpdatePlan.Patch)
        assertEquals(shaC, (patch as ModuleUpdatePlan.Patch).target.sha256)
        assertTrue(ModuleUpdatePlanner.plan(beta, r, "d".repeat(64)) is ModuleUpdatePlan.Full)
        assertTrue(ModuleUpdatePlanner.plan(beta, r, null) is ModuleUpdatePlan.Full)
        assertNull(ModuleUpdatePlanner.plan(canary, r, shaA))
    }

    @Test
    fun `unsafe file names in a manifest are never used`() {
        val evil = beta.copy(
            variants = mapOf(
                "release" to beta.variants.getValue("release").copy(
                    patches = listOf(PatchFile(1, shaA, "../../evil", 1, shaB)),
                ),
            ),
        )
        assertTrue(ModuleUpdatePlanner.plan(evil, ModuleBuildVariant.RELEASE, shaA) is ModuleUpdatePlan.Full)
        val evilFull = beta.copy(
            variants = mapOf("release" to beta.variants.getValue("release").copy(full = ReleaseFile("a/b.apk", 1, shaB))),
        )
        assertNull(ModuleUpdatePlanner.plan(evilFull, ModuleBuildVariant.RELEASE, null))
        assertThrows(IllegalArgumentException::class.java) { ModuleUpdatePlanner.downloadUrl(beta, "x/y") }
        assertEquals(
            "https://github.com/juren233/HyperLyrics-Enhanced/releases/download/canary/a.apk",
            ModuleUpdatePlanner.downloadUrl(canary, "a.apk"),
        )
    }

    @Test
    fun `parses the manifest written by the CI script`() {
        val text = """
            {"schema":1,"channel":"beta","tag":"v8.6.0-beta.1","versionName":"8.6.0-beta.1","versionCode":250130,
             "extra":"ignored",
             "variants":{"release":{"full":{"file":"HyperLyrics.Enhanced-release-v8.6.0-beta.1-250130.apk","size":7000000,"sha256":"$shaB"},
             "slim":{"size":13000000,"sha256":"$shaC"},
             "patches":[{"fromVersionCode":250120,"baseApkSha256":"$shaA","file":"hle-release-250120-aaaaaaaaaaaa-to-250130.hlepatch","size":900000,"sha256":"$shaB"}]}}}
        """.trimIndent()
        val parsed = UpdateManifest.parse(text)
        assertEquals(250130L, parsed.versionCode)
        assertTrue(ModuleUpdatePlanner.plan(parsed, ModuleBuildVariant.RELEASE, shaA) is ModuleUpdatePlan.Patch)
    }

    // ---- 已装的包和所选通道不同：「立即切换至某通道版本」 ----

    @Test
    fun `switching channel to an older channel is blocked as a downgrade`() {
        // 装的是 Canary 250145，选了正式版：正式版最新只有 250120，切过去就是降级。
        val pick = ModuleUpdatePlanner.pickForChannelSwitch(all, ModuleUpdateChannel.STABLE, ModuleBuildVariant.RELEASE, 250145)
        assertEquals(ChannelSwitchPick.Downgrade(stable), pick)
    }

    @Test
    fun `switching channel installs the newest build of that channel when it is not older`() {
        val r = ModuleBuildVariant.RELEASE
        val d = ModuleBuildVariant.DEBUG
        assertEquals(ChannelSwitchPick.Install(canary), ModuleUpdatePlanner.pickForChannelSwitch(all, ModuleUpdateChannel.CANARY, d, 250120))
        assertEquals(ChannelSwitchPick.Install(beta), ModuleUpdatePlanner.pickForChannelSwitch(all, ModuleUpdateChannel.BETA, r, 250125))
    }

    @Test
    fun `switching channel to the same build number is allowed`() {
        val pick = ModuleUpdatePlanner.pickForChannelSwitch(all, ModuleUpdateChannel.STABLE, ModuleBuildVariant.RELEASE, 250120)
        assertEquals(ChannelSwitchPick.Install(stable), pick)
    }

    @Test
    fun `switching channel follows the debug package choice`() {
        // Beta 只有 Release 包时选了 Debug：没有可装的；选 Release 就装 Beta。
        val releaseOnlyBeta = manifest("beta", "v8.6.0-beta.2", 250150, setOf(ModuleBuildVariant.RELEASE))
        val manifests = mapOf(ReleaseSource.BETA to releaseOnlyBeta)
        assertEquals(
            ChannelSwitchPick.NoneAvailable,
            ModuleUpdatePlanner.pickForChannelSwitch(manifests, ModuleUpdateChannel.BETA, ModuleBuildVariant.DEBUG, 250100),
        )
        assertEquals(
            ChannelSwitchPick.Install(releaseOnlyBeta),
            ModuleUpdatePlanner.pickForChannelSwitch(manifests, ModuleUpdateChannel.BETA, ModuleBuildVariant.RELEASE, 250100),
        )
    }

    @Test
    fun `switching channel with the same build number in two sources prefers the chosen channel`() {
        val sameCodeCanary = manifest("canary", "canary", 250120, setOf(ModuleBuildVariant.DEBUG))
        val pick = ModuleUpdatePlanner.pickForChannelSwitch(
            all + (ReleaseSource.CANARY to sameCodeCanary) - ReleaseSource.BETA,
            ModuleUpdateChannel.CANARY,
            ModuleBuildVariant.DEBUG,
            250100,
        )
        assertEquals(ChannelSwitchPick.Install(sameCodeCanary), pick)
    }

    @Test
    fun `installed channel comes from the version name suffix`() {
        assertEquals(ModuleUpdateChannel.CANARY, ModuleUpdateChannel.ofVersionName("8.5.0-canary"))
        assertEquals(ModuleUpdateChannel.CANARY, ModuleUpdateChannel.ofVersionName("8.5.0-canary.36"))
        assertEquals(ModuleUpdateChannel.BETA, ModuleUpdateChannel.ofVersionName("8.6.0-beta.1"))
        assertEquals(ModuleUpdateChannel.BETA, ModuleUpdateChannel.ofVersionName("8.6.0-beta"))
        assertEquals(ModuleUpdateChannel.STABLE, ModuleUpdateChannel.ofVersionName("8.4.1"))
    }
}
