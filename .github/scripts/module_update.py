#!/usr/bin/env python3
"""模块应用内增量更新的发布产物：瘦包、补丁与 update-manifest.json。

瘦包（slim）：从已签名的完整包派生，去掉内置 Apple Music 插件和 v1 签名文件，
classes*.dex 改为不压缩存放，其余条目原样拷贝压缩数据；之后由调用方按 CI 的
方式 zipalign -p 4 并用 apksigner 签名。派生结果与 AGP 在
dex.useLegacyPackaging = false 并忽略 applemusic.hlp 时的直接构建逐字节一致。

补丁底包：APK 原始字节，后接其中「压缩存放」的 classes*.dex 按条目名排序解压后的内容。
瘦包的 dex 本就不压缩，底包就是 APK 本身；完整包（dex 压缩）追加解压后的 dex，
手机端无需重新打包 APK 即可得到同样的底包。

补丁格式（.hlepatch）：
    8 字节魔数 b"HLEBSDF1"
    8 字节 控制块 xz 长度（小端有符号）
    8 字节 差异块 xz 长度
    8 字节 目标文件长度
    xz(控制块) xz(差异块) xz(额外块)
控制块与 BSDIFF40 相同：每组三个 8 字节符号-数值编码的整数 (x, y, z)。
"""

from __future__ import annotations

import argparse
import bz2
import hashlib
import json
import lzma
import os
import re
import struct
import sys
import zipfile
from concurrent.futures import ProcessPoolExecutor
from pathlib import Path

PLUGIN_ASSET = "assets/providers/applemusic.hlp"
DEX_PATTERN = re.compile(r"^classes\d*\.dex$")
V1_SIGNATURE_PATTERN = re.compile(r"^META-INF/(MANIFEST\.MF|[^/]+\.(SF|RSA|EC|DSA))$")
PATCH_MAGIC = b"HLEBSDF1"
MANIFEST_SCHEMA = 1
LOCAL_HEADER = struct.Struct("<IHHHHHIIIHH")
CENTRAL_HEADER = struct.Struct("<IHHHHHHIIIHHHHHII")
END_RECORD = struct.Struct("<IHHHHIIH")


def sha256_bytes(data: bytes) -> str:
    return hashlib.sha256(data).hexdigest()


def sha256_file(path: Path) -> str:
    digest = hashlib.sha256()
    with path.open("rb") as stream:
        for chunk in iter(lambda: stream.read(1 << 20), b""):
            digest.update(chunk)
    return digest.hexdigest()


def make_slim(full_apk: Path, out_apk: Path) -> None:
    """完整包 → 未对齐、未签名的瘦包。"""
    raw = full_apk.read_bytes()
    with zipfile.ZipFile(full_apk) as archive, out_apk.open("wb") as out:
        central = []
        for info in archive.infolist():
            name = info.filename
            if V1_SIGNATURE_PATTERN.match(name) or name == PLUGIN_ASSET:
                continue
            offset = info.header_offset
            (_, _, flag, method, mod_time, mod_date, _, _, _, name_len, extra_len) = \
                LOCAL_HEADER.unpack_from(raw, offset)
            data_offset = offset + LOCAL_HEADER.size + name_len + extra_len
            compressed_size = info.compress_size
            uncompressed_size = info.file_size
            if DEX_PATTERN.match(name) and method != 0:
                data = archive.read(name)
                method = 0
                compressed_size = uncompressed_size = len(data)
            else:
                data = raw[data_offset:data_offset + info.compress_size]
            flag &= ~0x8
            encoded_name = name.encode("utf-8")
            local_offset = out.tell()
            out.write(LOCAL_HEADER.pack(
                0x04034B50, info.extract_version, flag, method, mod_time, mod_date,
                info.CRC, compressed_size, uncompressed_size, len(encoded_name), 0,
            ))
            out.write(encoded_name)
            out.write(data)
            central.append((info, encoded_name, flag, method, mod_time, mod_date,
                            compressed_size, uncompressed_size, local_offset))
        central_offset = out.tell()
        for (info, encoded_name, flag, method, mod_time, mod_date,
             compressed_size, uncompressed_size, local_offset) in central:
            out.write(CENTRAL_HEADER.pack(
                0x02014B50, (info.create_system << 8) | info.create_version,
                info.extract_version, flag, method, mod_time, mod_date, info.CRC,
                compressed_size, uncompressed_size, len(encoded_name), 0, 0, 0, 0,
                info.external_attr, local_offset,
            ))
            out.write(encoded_name)
        central_end = out.tell()
        out.write(END_RECORD.pack(
            0x06054B50, 0, 0, len(central), len(central),
            central_end - central_offset, central_offset, 0,
        ))


def patch_base(apk: Path) -> bytes:
    """补丁底包：APK 原始字节 + 压缩存放的 dex 按名排序解压后的内容。"""
    data = apk.read_bytes()
    with zipfile.ZipFile(apk) as archive:
        entries = sorted(
            (info for info in archive.infolist()
             if DEX_PATTERN.match(info.filename) and info.compress_type != zipfile.ZIP_STORED),
            key=lambda info: info.filename,
        )
        appended = b"".join(archive.read(info.filename) for info in entries)
    return data + appended


# 手机还原时三段同时解压，每段要分配一个字典大小的缓冲区。字典不超过数据本身就够用，
# 再封顶 8 MiB，三段合计最多二十多 MiB。模块端按同样的上限拒收更大的字典。
MAX_DICT_SIZE = 8 << 20
# 每段解压允许的内存（字典加解码器自身开销），与 ModulePatch.kt 的 XZ_MEMORY_LIMIT_KIB 一致。
XZ_MEMORY_LIMIT = 9 << 20


def _xz(data: bytes) -> bytes:
    dict_size = max(4096, min(MAX_DICT_SIZE, len(data)))
    return lzma.compress(data, format=lzma.FORMAT_XZ, check=lzma.CHECK_CRC64, filters=[
        {"id": lzma.FILTER_LZMA2, "preset": 9 | lzma.PRESET_EXTREME, "dict_size": dict_size},
    ])


def make_patch(base: bytes, target: bytes) -> bytes:
    import bsdiff4  # CI 安装；只有生成补丁时需要

    standard = bsdiff4.diff(base, target)
    if standard[:8] != b"BSDIFF40":
        raise ValueError("bsdiff4 输出不是 BSDIFF40")
    control_len, diff_len, new_len = (
        _decode_int64(standard[8 + 8 * i:16 + 8 * i]) for i in range(3)
    )
    if new_len != len(target):
        raise ValueError("bsdiff4 目标长度不一致")
    body = standard[32:]
    control = bz2.decompress(body[:control_len])
    diff = bz2.decompress(body[control_len:control_len + diff_len])
    extra = bz2.decompress(body[control_len + diff_len:])
    packed_control, packed_diff, packed_extra = _xz(control), _xz(diff), _xz(extra)
    return (PATCH_MAGIC + struct.pack("<qqq", len(packed_control), len(packed_diff), len(target))
            + packed_control + packed_diff + packed_extra)


def _decode_int64(data: bytes) -> int:
    value = int.from_bytes(data, "little") & 0x7FFF_FFFF_FFFF_FFFF
    return -value if data[7] & 0x80 else value


def _unxz(data: bytes) -> bytes:
    """按手机端同样的内存上限解压；字典超限时抛 lzma.LZMAError。"""
    decoder = lzma.LZMADecompressor(format=lzma.FORMAT_XZ, memlimit=XZ_MEMORY_LIMIT)
    out = decoder.decompress(data)
    if not decoder.eof:
        raise ValueError("xz 数据不完整")
    return out


def apply_patch(base: bytes, patch: bytes) -> bytes:
    """参考实现，供自检：与手机端 Kotlin 实现同一算法。"""
    if patch[:8] != PATCH_MAGIC:
        raise ValueError("不是 HLEBSDF1 补丁")
    control_len, diff_len, new_len = struct.unpack("<qqq", patch[8:32])
    body = patch[32:]
    control = _unxz(body[:control_len])
    diff = _unxz(body[control_len:control_len + diff_len])
    extra = _unxz(body[control_len + diff_len:])
    out = bytearray(new_len)
    old_pos = new_pos = diff_pos = extra_pos = 0
    for i in range(0, len(control), 24):
        x = _decode_int64(control[i:i + 8])
        y = _decode_int64(control[i + 8:i + 16])
        z = _decode_int64(control[i + 16:i + 24])
        for k in range(x):
            old_byte = base[old_pos + k] if 0 <= old_pos + k < len(base) else 0
            out[new_pos + k] = (diff[diff_pos + k] + old_byte) & 0xFF
        diff_pos += x
        new_pos += x
        old_pos += x
        out[new_pos:new_pos + y] = extra[extra_pos:extra_pos + y]
        extra_pos += y
        new_pos += y
        old_pos += z
    if new_pos != new_len:
        raise ValueError("补丁长度不一致")
    return bytes(out)


def file_entry(path: Path, name: str | None = None) -> dict:
    return {
        "file": name or path.name,
        "size": path.stat().st_size,
        "sha256": sha256_file(path),
    }


def plan_patches(bases: list[dict], target_sha: str, variant: str, version_code: int) -> list[dict]:
    """选出一个构建类型要出的补丁，顺序就是 manifest 里的顺序。

    bases 每项：{"versionCode": int, "apk": Path}；apk 是手机上可能装着的那个文件
    （旧版完整包或由它派生并签名的瘦包）。同一底包只出一份补丁。
    """
    plans = []
    seen = set()
    for base in sorted(bases, key=lambda item: (-item["versionCode"], str(item["apk"]))):
        if base["versionCode"] >= version_code:
            continue
        apk_path = Path(base["apk"])
        apk_sha = sha256_file(apk_path)
        if apk_sha in seen or apk_sha == target_sha:
            continue
        seen.add(apk_sha)
        plans.append({
            "apk": apk_path,
            "fromVersionCode": base["versionCode"],
            "baseApkSha256": apk_sha,
            "file": f"hle-{variant}-{base['versionCode']}-{apk_sha[:12]}-to-{version_code}.hlepatch",
        })
    return plans


def write_patch(base_apk: Path, target_apk: Path, out_patch: Path) -> dict:
    """生成一个补丁并写到 out_patch；在进程池的子进程里执行。"""
    out_patch.write_bytes(make_patch(patch_base(base_apk), target_apk.read_bytes()))
    return file_entry(out_patch)


def write_patches(jobs: list[tuple[Path, Path, Path]], workers: int | None = None) -> list[dict]:
    """多进程生成补丁，结果按 jobs 的顺序返回；任何一个失败就抛出。"""
    workers = min(workers or os.cpu_count() or 1, len(jobs))
    if workers <= 1:
        return [write_patch(*job) for job in jobs]
    with ProcessPoolExecutor(max_workers=workers) as pool:
        return list(pool.map(write_patch, *zip(*jobs)))


def build_variants(
    specs: dict[str, dict],
    out_dir: Path,
    version_code: int,
    workers: int | None = None,
) -> dict[str, dict]:
    """各构建类型（release/debug）的 manifest 条目，并把补丁写到 out_dir。

    所有构建类型的补丁放进同一个进程池，核心不会在两个类型之间空等。
    """
    plans = {}
    targets = {}
    jobs = []
    for variant, spec in specs.items():
        slim_apk = Path(spec["slimApk"])
        targets[variant] = {"size": slim_apk.stat().st_size, "sha256": sha256_file(slim_apk)}
        plans[variant] = plan_patches(
            [{"versionCode": int(b["versionCode"]), "apk": Path(b["apk"])} for b in spec.get("bases", [])],
            targets[variant]["sha256"], variant, version_code,
        )
        jobs += [(plan["apk"], slim_apk, out_dir / plan["file"]) for plan in plans[variant]]
    written = iter(write_patches(jobs, workers))
    entries = {}
    for variant, spec in specs.items():
        full_apk = Path(spec["fullApk"])
        entries[variant] = {
            "full": file_entry(full_apk, github_asset_name(full_apk.name)),
            "slim": targets[variant],
            "patches": [{
                "fromVersionCode": plan["fromVersionCode"],
                "baseApkSha256": plan["baseApkSha256"],
                **next(written),
            } for plan in plans[variant]],
        }
    return entries


def github_asset_name(name: str) -> str:
    """GitHub 上传发布文件时会把空格换成点。"""
    return name.replace(" ", ".")


def main(argv: list[str]) -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    sub = parser.add_subparsers(dest="command", required=True)

    slim = sub.add_parser("slim", help="完整包 → 未对齐未签名的瘦包")
    slim.add_argument("full_apk", type=Path)
    slim.add_argument("out_apk", type=Path)

    patch = sub.add_parser("patch", help="生成单个补丁")
    patch.add_argument("base_apk", type=Path)
    patch.add_argument("target_apk", type=Path)
    patch.add_argument("out_patch", type=Path)

    verify = sub.add_parser("verify", help="用参考实现应用补丁并核对目标")
    verify.add_argument("base_apk", type=Path)
    verify.add_argument("patch", type=Path)
    verify.add_argument("target_apk", type=Path)

    manifest = sub.add_parser("manifest", help="生成补丁与 update-manifest.json")
    manifest.add_argument("--config", type=Path, required=True,
                          help="JSON：channel/versionName/versionCode/tag/variants")
    manifest.add_argument("--out-dir", type=Path, required=True)

    args = parser.parse_args(argv)
    if args.command == "slim":
        make_slim(args.full_apk, args.out_apk)
    elif args.command == "patch":
        args.out_patch.write_bytes(make_patch(patch_base(args.base_apk), args.target_apk.read_bytes()))
    elif args.command == "verify":
        rebuilt = apply_patch(patch_base(args.base_apk), args.patch.read_bytes())
        if rebuilt != args.target_apk.read_bytes():
            print("补丁应用结果与目标不一致", file=sys.stderr)
            return 1
        print("ok")
    elif args.command == "manifest":
        config = json.loads(args.config.read_text(encoding="utf-8"))
        args.out_dir.mkdir(parents=True, exist_ok=True)
        variants = build_variants(config["variants"], args.out_dir, int(config["versionCode"]))
        document = {
            "schema": MANIFEST_SCHEMA,
            "channel": config["channel"],
            "tag": config["tag"],
            "versionName": config["versionName"],
            "versionCode": int(config["versionCode"]),
            "variants": variants,
        }
        (args.out_dir / "update-manifest.json").write_text(
            json.dumps(document, ensure_ascii=False, indent=2) + "\n", encoding="utf-8",
        )
    return 0


if __name__ == "__main__":
    sys.exit(main(sys.argv[1:]))
