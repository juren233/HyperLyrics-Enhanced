"""CI：为本次发布生成模块应用内更新用的瘦包补丁和 update-manifest.json。

    python3 .github/scripts/prepare_update_assets.py \
        --channel beta --tag v8.6.0-beta.1 --version-name 8.6.0-beta.1 --version-code 250130 \
        --variant "release=HyperLyrics Enhanced-release-v8.6.0-beta.1-250130.apk" \
        --variant "debug=HyperLyrics Enhanced-debug-v8.6.0-beta.1-250130.apk" \
        --bases-from-releases --out-dir update-assets

环境变量：BTDIR（build-tools 目录）、KS（签名库路径）、STORE_PASS、KEY_PASS、KEY_ALIAS，
--bases-from-releases 还需要 GH_TOKEN 与 GITHUB_REPOSITORY。

手机上装着的可能是旧版完整包，也可能是旧版经应用内更新装上的瘦包。瘦包由完整包
确定性地派生并用同一把钥匙签名（apksigner 对同一输入输出相同字节），所以这里从旧版
完整包重新做出它的瘦包，两种底包各出一份补丁。
"""
import argparse
import json
import os
import re
import subprocess
import sys
import tempfile
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parent))
import module_update as mu  # noqa: E402

MAX_BASES = 3
CANARY_TAG = "canary"
ASSET_PATTERN = re.compile(r"-(release|debug)-v.+-(\d+)\.apk$")


def sign_slim(full_apk: Path, out_apk: Path, work: Path) -> Path:
    """完整包 → 对齐并签名的瘦包，签法与工作流里签完整包一致（只有 v2/v3）。"""
    bt = Path(os.environ["BTDIR"])
    unsigned = work / (out_apk.name + ".unsigned")
    aligned = work / (out_apk.name + ".aligned")
    mu.make_slim(full_apk, unsigned)
    subprocess.run([str(bt / "zipalign"), "-f", "-p", "4", str(unsigned), str(aligned)], check=True)
    subprocess.run([
        str(bt / "apksigner"), "sign",
        "--v1-signing-enabled", "false",
        "--ks", os.environ["KS"],
        "--ks-pass", "env:STORE_PASS",
        "--ks-key-alias", os.environ["KEY_ALIAS"],
        "--key-pass", "env:KEY_PASS",
        "--out", str(out_apk),
        str(aligned),
    ], check=True)
    unsigned.unlink()
    aligned.unlink()
    for leftover in out_apk.parent.glob(out_apk.name + ".idsig"):
        leftover.unlink()
    return out_apk


def run_gh(*args: str) -> str:
    return subprocess.run(["gh", *args], check=True, capture_output=True, text=True).stdout


CANARY_ARTIFACT = re.compile(r"^canary-debug-v.+-(\d+)$")


def canary_artifact_bases(current_code: int, work: Path, gh=run_gh) -> list[dict]:
    """以前的 Canary 构建各自上传的 artifact 里取旧完整包，取最近 3 个构建号低于本次的。

    artifact 保留 90 天：已过期的不列；列出来却下载失败的也只跳过它，不让构建失败。
    手机在 manifest 里找不到自己那个版本的补丁时会改下完整包。
    """
    repo = os.environ["GITHUB_REPOSITORY"]
    listing = json.loads(gh("api", f"repos/{repo}/actions/artifacts?per_page=100"))
    candidates: dict[int, dict] = {}
    for artifact in listing.get("artifacts", []):
        match = CANARY_ARTIFACT.match(artifact.get("name", ""))
        if not match or artifact.get("expired"):
            continue
        code = int(match.group(1))
        if code >= current_code:
            continue
        # 同一构建号出过多次时取最新的那次。
        if code not in candidates or artifact["created_at"] > candidates[code]["created_at"]:
            candidates[code] = artifact
    bases = []
    for code in sorted(candidates, reverse=True):
        if len(bases) >= MAX_BASES:
            break
        artifact = candidates[code]
        target = work / "canary-bases" / artifact["name"]
        target.mkdir(parents=True, exist_ok=True)
        try:
            gh("run", "download", str(artifact["workflow_run"]["id"]), "--repo", repo,
               "--name", artifact["name"], "--dir", str(target))
        except (subprocess.CalledProcessError, OSError, KeyError) as error:
            print(f"跳过取不到的旧 Canary {artifact['name']}: {error}", file=sys.stderr)
            continue
        apks = sorted(target.rglob("*.apk"))
        if not apks:
            print(f"跳过没有 APK 的旧 Canary {artifact['name']}", file=sys.stderr)
            continue
        bases.append({"versionCode": code, "apk": apks[0]})
    return bases


def release_bases(current_code: int, work: Path, gh=run_gh) -> dict[str, list[dict]]:
    """正式版和 Beta 发布里，构建号低于本次的最近 3 个版本的完整包。

    Beta 发得勤时最近 3 个可能全是 Beta，所以最近一个更低的正式版总会另外带上，
    装着上一个正式版的手机也能走补丁。下载失败的只跳过它。
    """
    repo = os.environ["GITHUB_REPOSITORY"]
    releases = json.loads(gh("api", f"repos/{repo}/releases?per_page=30"))
    found: dict[str, list[dict]] = {"release": [], "debug": []}
    for release in releases:
        if release.get("draft") or release.get("tag_name") == CANARY_TAG:
            continue
        for asset in release.get("assets", []):
            match = ASSET_PATTERN.search(asset["name"])
            if not match:
                continue
            variant, code = match.group(1), int(match.group(2))
            if code < current_code:
                found[variant].append({"versionCode": code, "tag": release["tag_name"], "name": asset["name"],
                                       "stable": not release.get("prerelease")})
    bases: dict[str, list[dict]] = {}
    for variant, items in found.items():
        newest_first = sorted(items, key=lambda item: -item["versionCode"])
        picked = newest_first[:MAX_BASES]
        newest_stable = next((item for item in newest_first if item["stable"]), None)
        if newest_stable is not None and newest_stable not in picked:
            picked.append(newest_stable)
        bases[variant] = []
        for item in picked:
            target = work / "bases" / item["tag"]
            target.mkdir(parents=True, exist_ok=True)
            try:
                gh("release", "download", item["tag"], "--repo", repo,
                   "--pattern", item["name"], "--dir", str(target), "--clobber")
            except (subprocess.CalledProcessError, OSError) as error:
                print(f"跳过取不到的旧版 {item['name']}: {error}", file=sys.stderr)
                continue
            bases[variant].append({"versionCode": item["versionCode"], "apk": target / item["name"]})
    return bases


def main(argv: list[str]) -> int:
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    parser.add_argument("--channel", required=True, choices=["stable", "beta", "canary"])
    parser.add_argument("--tag", required=True)
    parser.add_argument("--version-name", required=True)
    parser.add_argument("--version-code", required=True, type=int)
    parser.add_argument("--variant", action="append", required=True, help="variant=完整包路径")
    parser.add_argument("--bases-from-releases", action="store_true")
    parser.add_argument("--bases-from-canary-artifacts", action="store_true")
    parser.add_argument("--out-dir", required=True, type=Path)
    args = parser.parse_args(argv)

    work = Path(tempfile.mkdtemp(prefix="hle-update-"))
    args.out_dir.mkdir(parents=True, exist_ok=True)
    bases: dict[str, list[dict]] = {"release": [], "debug": []}
    if args.bases_from_releases:
        for variant, items in release_bases(args.version_code, work).items():
            bases[variant] += items
    if args.bases_from_canary_artifacts:
        bases["debug"] += canary_artifact_bases(args.version_code, work)

    variants = {}
    for spec in args.variant:
        variant, _, full = spec.partition("=")
        full_apk = Path(full)
        slim_apk = sign_slim(full_apk, work / f"slim-{variant}.apk", work)
        all_bases = []
        for base in bases.get(variant, []):
            all_bases.append(base)
            try:
                old_slim = sign_slim(Path(base["apk"]), work / f"slim-{variant}-{base['versionCode']}.apk", work)
                all_bases.append({"versionCode": base["versionCode"], "apk": old_slim})
            except (subprocess.CalledProcessError, ValueError, OSError) as error:
                print(f"跳过旧版瘦包 {base['apk']}: {error}", file=sys.stderr)
        variants[variant] = {"fullApk": str(full_apk), "slimApk": str(slim_apk),
                             "bases": [{"versionCode": b["versionCode"], "apk": str(b["apk"])} for b in all_bases]}
        print(f"{variant}: {len(all_bases)} 个底包")

    config = work / "config.json"
    config.write_text(json.dumps({
        "channel": args.channel, "tag": args.tag, "versionName": args.version_name,
        "versionCode": args.version_code, "variants": variants,
    }, ensure_ascii=False))
    return mu.main(["manifest", "--config", str(config), "--out-dir", str(args.out_dir)])


if __name__ == "__main__":
    sys.exit(main(sys.argv[1:]))
