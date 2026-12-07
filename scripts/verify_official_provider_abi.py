#!/usr/bin/env python3
"""Verify that a minified APK preserves the public Provider Pack ABI names."""

from __future__ import annotations

import argparse
import os
from pathlib import Path
import re
import shutil
import subprocess
import sys
import zipfile


PROVIDER_PACKAGE = "com.juren233.hyperlyricsenhanced.provider"
REQUIRED_PROVIDER_CLASSES = (
    "OfficialProviderPlugin",
    "OfficialProviderHost",
    "OfficialProviderSystemMediaPlugin",
    "OfficialProviderSystemMediaHost",
    "OfficialProviderSystemMediaCallback",
    "OfficialProviderSystemMediaSubscription",
    "OfficialProviderApplicationCallback",
    "OfficialProviderPlaybackStateCallback",
    "OfficialProviderMetadataCallback",
    "OfficialProviderMethodCallback",
    "OfficialProviderMethodResultCallback",
    "OfficialProviderConstructorCallback",
    "OfficialProviderDexMethodsCallback",
    "OfficialProviderMethodTarget",
    "OfficialProviderConstructorTarget",
    "OfficialProviderDexTypeSource",
    "OfficialProviderDexTypeReference",
    "OfficialProviderDexMethodQuery",
    "OfficialProviderNextTrackFrame",
    "OfficialProviderControlProtocol",
)

# Union of external kotlin-stdlib class references in the currently published official
# Provider Packs. Packs declare kotlin-stdlib as compileOnly, so these names must resolve from
# the minified core APK at runtime. Keep this list in sync when the Pack runtime ABI expands.
REQUIRED_KOTLIN_RUNTIME_CLASSES = (
    "kotlin.DeprecationLevel",
    "kotlin.NoWhenBranchMatchedException",
    "kotlin.Pair",
    "kotlin.Result",
    "kotlin.ResultKt",
    "kotlin.TuplesKt",
    "kotlin.Unit",
    "kotlin.collections.ArraysKt",
    "kotlin.collections.CollectionsKt",
    "kotlin.collections.IntIterator",
    "kotlin.collections.MapsKt",
    "kotlin.collections.SetsKt",
    "kotlin.comparisons.ComparisonsKt",
    "kotlin.enums.EnumEntriesKt",
    "kotlin.internal.ProgressionUtilKt",
    "kotlin.io.ByteStreamsKt",
    "kotlin.io.CloseableKt",
    "kotlin.io.FilesKt",
    "kotlin.io.TextStreamsKt",
    "kotlin.jvm.functions.Function0",
    "kotlin.jvm.functions.Function1",
    "kotlin.jvm.functions.Function2",
    "kotlin.jvm.internal.FunctionReferenceImpl",
    "kotlin.jvm.internal.Intrinsics",
    "kotlin.jvm.internal.PropertyReference1Impl",
    "kotlin.jvm.internal.SpreadBuilder",
    "kotlin.jvm.internal.StringCompanionObject",
    "kotlin.math.MathKt",
    "kotlin.ranges.IntRange",
    "kotlin.ranges.RangesKt",
    "kotlin.sequences.Sequence",
    "kotlin.sequences.SequencesKt",
    "kotlin.text.CharsKt",
    "kotlin.text.Charsets",
    "kotlin.text.MatchResult",
    "kotlin.text.Regex",
    "kotlin.text.RegexOption",
    "kotlin.text.StringsKt",
)

# Narrow core surface used by the Apple Music Provider Pack. These names must survive R8
# exactly as written; the Pack is compiled independently and resolves them from the core APK.
REQUIRED_CONTRACT_CLASSES = (
    "com.juren233.hyperlyricsenhanced.contract.AppleMusicPreferenceKeys",
    "com.juren233.hyperlyricsenhanced.contract.AppleDirectBridgeContract",
    "com.juren233.hyperlyricsenhanced.contract.AppleSourceSwitchPerformanceDiagnostics",
    "com.juren233.hyperlyricsenhanced.contract.PlaybackStateActivityPolicy",
    "com.juren233.hyperlyricsenhanced.common.lyric.AppleOriginalMetadataPolicy",
    "com.juren233.hyperlyricsenhanced.common.lyric.RomanizationPolicy",
    "com.juren233.hyperlyricsenhanced.common.lyric.AppleSystemFontWeightPolicy",
    "com.juren233.hyperlyricsenhanced.common.lyric.AppleSystemFontWeightPolicy$FontMode",
    "com.juren233.hyperlyricsenhanced.common.lyric.ApplePronunciationVisibilityPolicy",
    "com.juren233.hyperlyricsenhanced.common.lyric.AppleLyricsBlurPolicy",
    "com.juren233.hyperlyricsenhanced.common.lyric.LyricMetadataKeys",
    "com.juren233.hyperlyricsenhanced.common.lyric.AppleMissingLyricsSourceInfo",
    "com.juren233.hyperlyricsenhanced.common.lyric.AppleMissingLyricsSourceStatus",
    "com.juren233.hyperlyricsenhanced.common.lyric.AppleMissingLyricsSourceMetadata",
    "com.juren233.hyperlyricsenhanced.common.lyric.ChineseLyricsPolicy",
    "com.juren233.hyperlyricsenhanced.common.lyric.AppleNativeCompanionCodec",
    "com.juren233.hyperlyricsenhanced.common.lyric.AppleNativeCompanionLine",
    "com.juren233.hyperlyricsenhanced.common.lyric.AppleNativeCompanionLine$Companion",
    "com.juren233.hyperlyricsenhanced.common.lyric.AppleNativeCompanionLine$$serializer",
    "com.juren233.hyperlyricsenhanced.common.lyric.OnlineTranslationMatchStat",
    "com.juren233.hyperlyricsenhanced.common.lyric.OnlineTranslationMatchStatsCodec",
    "com.juren233.hyperlyricsenhanced.common.lyric.OnlineSourceContentState",
    "com.juren233.hyperlyricsenhanced.common.lyric.OnlineSourceContentStatesCodec",
    "com.juren233.hyperlyricsenhanced.common.lyric.OnlineTranslationContentPolicy",
    "com.juren233.hyperlyricsenhanced.online.OnlineTranslationSourcePreferences",
    "com.juren233.hyperlyricsenhanced.online.model.Source",
    "com.juren233.hyperlyricsenhanced.common.bridge.AppleDirectBinderConnection",
    "com.juren233.hyperlyricsenhanced.common.bridge.AppleDirectBinderConnection$Entry",
    "com.juren233.hyperlyricsenhanced.common.bridge.AppleDirectReconnectPolicy",
    "com.juren233.hyperlyricsenhanced.common.bridge.AppleDirectBroadcastIdentityKt",
    "com.juren233.hyperlyricsenhanced.common.bridge.AppleDirectIdentityPolicy",
    "com.juren233.hyperlyricsenhanced.common.bridge.AppleDirectIdentityPolicy$Decision",
    "com.juren233.hyperlyricsenhanced.common.bridge.AppleDirectIdentityPolicy$Result",
    "com.juren233.hyperlyricsenhanced.common.bridge.AppleDirectIdentityPolicy$Sender",
    "com.juren233.hyperlyricsenhanced.IAppleMusicLyricBridge",
    "com.juren233.hyperlyricsenhanced.IAppleMusicLyricBridge$Stub",
    "com.juren233.hyperlyricsenhanced.IAppleMusicTranslationReceiver",
    "com.juren233.hyperlyricsenhanced.IAppleMusicTranslationReceiver$Stub",
    "com.juren233.hyperlyricsenhanced.lyric.model.Song",
    "com.juren233.hyperlyricsenhanced.lyric.model.Song$Companion",
    "com.juren233.hyperlyricsenhanced.lyric.model.RichLyricLine",
    "com.juren233.hyperlyricsenhanced.lyric.model.LyricMetadata",
    "com.juren233.hyperlyricsenhanced.lyric.model.LyricWord",
)

REQUIRED_LYRICON_RUNTIME_CLASSES = (
    "io.github.proify.lyricon.lyric.model.LyricWord",
    "io.github.proify.lyricon.lyric.model.RichLyricLine",
    "io.github.proify.lyricon.lyric.model.Song",
    "io.github.proify.lyricon.provider.LyriconFactory",
    "io.github.proify.lyricon.provider.LyriconProvider",
    "io.github.proify.lyricon.provider.RemotePlayer",
    "io.github.proify.lyricon.provider.service.RemoteService",
)

REQUIRED_LYRICON_SUBSCRIBER_CLASSES = (
    "io.github.proify.lyricon.subscriber.ActivePlayerListener",
    "io.github.proify.lyricon.subscriber.ActivePlayerListenerDispatcher",
    "io.github.proify.lyricon.subscriber.ActivePlayerListenerDispatcher$Companion",
    "io.github.proify.lyricon.subscriber.ActivePlayerListenerDispatcher$launchPositionObserver$1$1",
    "io.github.proify.lyricon.subscriber.BuildConfig",
    "io.github.proify.lyricon.subscriber.CentralServiceReceiver",
    "io.github.proify.lyricon.subscriber.CentralServiceReceiver$ServiceListener",
    "io.github.proify.lyricon.subscriber.CentralServiceReceiver$innerReceiver$1",
    "io.github.proify.lyricon.subscriber.ConnectionListener",
    "io.github.proify.lyricon.subscriber.EmptyLyriconSubscriber",
    "io.github.proify.lyricon.subscriber.ExtensionsKt",
    "io.github.proify.lyricon.subscriber.IActivePlayerListener",
    "io.github.proify.lyricon.subscriber.IActivePlayerListener$Default",
    "io.github.proify.lyricon.subscriber.IActivePlayerListener$Stub",
    "io.github.proify.lyricon.subscriber.IActivePlayerListener$Stub$Proxy",
    "io.github.proify.lyricon.subscriber.IRemoteService",
    "io.github.proify.lyricon.subscriber.IRemoteService$Default",
    "io.github.proify.lyricon.subscriber.IRemoteService$Stub",
    "io.github.proify.lyricon.subscriber.IRemoteService$Stub$Proxy",
    "io.github.proify.lyricon.subscriber.IRemoteService$_Parcel",
    "io.github.proify.lyricon.subscriber.ISubscriberBinder",
    "io.github.proify.lyricon.subscriber.ISubscriberBinder$Default",
    "io.github.proify.lyricon.subscriber.ISubscriberBinder$Stub",
    "io.github.proify.lyricon.subscriber.ISubscriberBinder$Stub$Proxy",
    "io.github.proify.lyricon.subscriber.LyriconFactory",
    "io.github.proify.lyricon.subscriber.LyriconSubscriber",
    "io.github.proify.lyricon.subscriber.LyriconSubscriberImpl",
    "io.github.proify.lyricon.subscriber.LyriconSubscriberImpl$Companion",
    "io.github.proify.lyricon.subscriber.LyriconSubscriberImpl$binder$1$1",
    "io.github.proify.lyricon.subscriber.LyriconSubscriberImpl$launchConnectTimeoutTask$1",
    "io.github.proify.lyricon.subscriber.LyriconSubscriberImpl$serviceListener$1",
    "io.github.proify.lyricon.subscriber.ProviderInfo",
    "io.github.proify.lyricon.subscriber.ProviderInfo$$serializer",
    "io.github.proify.lyricon.subscriber.ProviderInfo$Companion",
    "io.github.proify.lyricon.subscriber.ProviderLogo",
    "io.github.proify.lyricon.subscriber.ProviderLogo$$serializer",
    "io.github.proify.lyricon.subscriber.ProviderLogo$Companion",
    "io.github.proify.lyricon.subscriber.ProviderMetadata",
    "io.github.proify.lyricon.subscriber.ProviderMetadata$$serializer",
    "io.github.proify.lyricon.subscriber.ProviderMetadata$Companion",
    "io.github.proify.lyricon.subscriber.ProviderMetadataKt",
    "io.github.proify.lyricon.subscriber.RemoteSubscriberService",
    "io.github.proify.lyricon.subscriber.RemoteSubscriberService$Companion",
    "io.github.proify.lyricon.subscriber.SubscriberBinder",
    "io.github.proify.lyricon.subscriber.SubscriberBinder$RegistrationCallback",
    "io.github.proify.lyricon.subscriber.SubscriberConstants",
    "io.github.proify.lyricon.subscriber.SubscriberInfo",
    "io.github.proify.lyricon.subscriber.SubscriberInfo$$serializer",
    "io.github.proify.lyricon.subscriber.SubscriberInfo$Companion",
    "io.github.proify.lyricon.subscriber.SubscriberInfo$Creator",
    "io.github.proify.lyricon.subscriber.SubscriberStatus",
)

REQUIRED_LYRICON_CENTRAL_CLASSES = (
    "io.github.proify.lyricon.central.BridgeCentral",
    "io.github.proify.lyricon.central.CentralReceiver",
    "io.github.proify.lyricon.central.CentralRuntime",
    "io.github.proify.lyricon.central.connection.ConnectionRegistry",
    "io.github.proify.lyricon.central.connection.RemoteConnection",
    "io.github.proify.lyricon.central.provider.ProviderConnection",
    "io.github.proify.lyricon.central.provider.ProviderServiceBinder",
    "io.github.proify.lyricon.central.provider.player.ActivePlayerCoordinator",
    "io.github.proify.lyricon.central.provider.player.PlayerBinder",
    "io.github.proify.lyricon.central.provider.player.PlayerListener",
    "io.github.proify.lyricon.central.provider.player.PlayerRecorder",
    "io.github.proify.lyricon.central.registration.RegistrationHandler",
    "io.github.proify.lyricon.central.subscriber.ActivePlayerSubscription",
    "io.github.proify.lyricon.central.subscriber.SubscriberConnection",
    "io.github.proify.lyricon.central.subscriber.SubscriberServiceBinder",
)

FORBIDDEN_UNUSED_BOUNCY_CASTLE_RESOURCES = (
    "org/bouncycastle/pqc/crypto/picnic/lowmcL1.bin.properties",
    "org/bouncycastle/pqc/crypto/picnic/lowmcL3.bin.properties",
    "org/bouncycastle/pqc/crypto/picnic/lowmcL5.bin.properties",
)


def find_apkanalyzer(explicit: str | None) -> str:
    candidates: list[Path] = []
    if explicit:
        candidates.append(Path(explicit))

    on_path = shutil.which("apkanalyzer")
    if on_path:
        candidates.append(Path(on_path))

    for env_name in ("ANDROID_HOME", "ANDROID_SDK_ROOT"):
        sdk_root = os.environ.get(env_name)
        if sdk_root:
            candidates.append(Path(sdk_root) / "cmdline-tools" / "latest" / "bin" / "apkanalyzer")

    candidates.append(Path.home() / "Android" / "Sdk" / "cmdline-tools" / "latest" / "bin" / "apkanalyzer")

    for candidate in candidates:
        if candidate.is_file():
            return str(candidate)
    raise FileNotFoundError("找不到 apkanalyzer；请通过 --apkanalyzer 或 ANDROID_HOME 指定 Android SDK")


CLASS_LINE_PATTERN = re.compile(r"^C\s+\S+\s+\d+\s+\d+\s+\d+\s+(\S+)$")
FIELD_LINE_PATTERN = re.compile(r"^F\s+\S+\s+\d+\s+\d+\s+\d+\s+(\S+)\s+(\S+)\s+(\S+)$")
METHOD_LINE_PATTERN = re.compile(
    r"^M\s+\S+\s+\d+\s+\d+\s+\d+\s+(\S+)\s+(?:(\S+)\s+)?(\S+)\((.*)\)$"
)
PRIMITIVE_TYPES = frozenset(
    {"int", "long", "boolean", "float", "double", "byte", "short", "char", "void"}
)


def is_obfuscated_type(type_name: str) -> bool:
    base_type = type_name.strip().rstrip("[]")
    return bool(base_type) and "." not in base_type and base_type not in PRIMITIVE_TYPES


def read_dex_lines(apkanalyzer: str, apk: Path) -> list[str]:
    completed = subprocess.run(
        [apkanalyzer, "dex", "packages", "--defined-only", str(apk)],
        check=True,
        capture_output=True,
        text=True,
    )
    return completed.stdout.splitlines()


def extract_defined_classes(dex_lines: list[str]) -> set[str]:
    return {
        match.group(1)
        for line in dex_lines
        if (match := CLASS_LINE_PATTERN.match(line)) is not None
    }


def find_obfuscated_contract_members(
    dex_lines: list[str],
    contract_classes: set[str],
) -> list[str]:
    problems: list[str] = []
    for line in dex_lines:
        if (field_match := FIELD_LINE_PATTERN.match(line)) is not None:
            cls, field_type, field_name = field_match.groups()
            if cls in contract_classes and is_obfuscated_type(field_type):
                problems.append(f"{cls}.{field_name} (字段类型被混淆为 {field_type})")
        elif (method_match := METHOD_LINE_PATTERN.match(line)) is not None:
            cls, return_type, method_name, params = method_match.groups()
            if cls not in contract_classes:
                continue
            if return_type and is_obfuscated_type(return_type):
                problems.append(
                    f"{cls}.{method_name} (返回类型被混淆为 {return_type})"
                )
            for param in params.split(","):
                param_type = param.strip()
                if is_obfuscated_type(param_type):
                    problems.append(
                        f"{cls}.{method_name} (参数类型被混淆为 {param_type})"
                    )
    return sorted(set(problems))


def read_defined_classes(apkanalyzer: str, apk: Path) -> set[str]:
    return extract_defined_classes(read_dex_lines(apkanalyzer, apk))


def main() -> int:
    parser = argparse.ArgumentParser()
    parser.add_argument("apk", type=Path, help="待检查的 APK")
    parser.add_argument("--apkanalyzer", help="apkanalyzer 可执行文件路径")
    args = parser.parse_args()

    if not args.apk.is_file():
        parser.error(f"APK 不存在: {args.apk}")

    try:
        apkanalyzer = find_apkanalyzer(args.apkanalyzer)
        dex_lines = read_dex_lines(apkanalyzer, args.apk)
        defined_classes = extract_defined_classes(dex_lines)
    except (FileNotFoundError, subprocess.CalledProcessError) as error:
        print(f"Provider ABI 校验无法执行: {error}", file=sys.stderr)
        return 2

    core_contract = {
        *(f"{PROVIDER_PACKAGE}.{name}" for name in REQUIRED_PROVIDER_CLASSES),
        *REQUIRED_CONTRACT_CLASSES,
    }
    required = {
        *core_contract,
        *REQUIRED_KOTLIN_RUNTIME_CLASSES,
        *REQUIRED_LYRICON_RUNTIME_CLASSES,
        *REQUIRED_LYRICON_SUBSCRIBER_CLASSES,
        *REQUIRED_LYRICON_CENTRAL_CLASSES,
    }
    missing = sorted(required - defined_classes)
    if missing:
        print("Provider ABI 校验失败，以下宿主类在 APK 中缺少原始二进制名称：", file=sys.stderr)
        for class_name in missing:
            print(f"- {class_name}", file=sys.stderr)
        return 1

    obfuscated_members = find_obfuscated_contract_members(dex_lines, core_contract)
    if obfuscated_members:
        print("Provider ABI 校验失败，以下宿主契约成员包含被混淆类型签名：", file=sys.stderr)
        for member in obfuscated_members:
            print(f"- {member}", file=sys.stderr)
        return 1

    with zipfile.ZipFile(args.apk) as apk_zip:
        entries = set(apk_zip.namelist())
    unused_resources = sorted(
        set(FORBIDDEN_UNUSED_BOUNCY_CASTLE_RESOURCES).intersection(entries)
    )
    if unused_resources:
        print("Release 瘦身校验失败，APK 仍包含未使用的 Bouncy Castle 资源：", file=sys.stderr)
        for entry in unused_resources:
            print(f"- {entry}", file=sys.stderr)
        return 1

    print(
        f"Provider ABI 校验通过：{len(required)} 个宿主类均保留原始二进制名称，"
        "未打包无关 Picnic 资源"
    )
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
