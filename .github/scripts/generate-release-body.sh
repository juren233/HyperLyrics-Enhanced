#!/usr/bin/env bash
# 生成正式版和 Beta 的发布说明。参数：提交 通道 版本名 构建号 [lsposed]
# 第五个参数为 lsposed 时用于 LSPosed 仓库：那边没有应用内更新文件，不写那一句。
set -euo pipefail

release_commit="${1:-HEAD}"
channel="${2:-stable}"
version_name="$3"
version_code="$4"
target="${5:-github}"

git rev-parse --verify "${release_commit}^{commit}" >/dev/null

repo_url="${GITHUB_SERVER_URL:-https://github.com}/${GITHUB_REPOSITORY:-juren233/HyperLyrics-Enhanced}"
download_base="${repo_url}/releases/download/v${version_name}"
# 与工作流上传的文件名一致；GitHub 会把文件名里的空格换成点。
release_apk="HyperLyrics Enhanced-release-v${version_name}-${version_code}.apk"
debug_apk="HyperLyrics Enhanced-debug-v${version_name}-${version_code}.apk"
release_url="${download_base}/${release_apk// /.}"
debug_url="${download_base}/${debug_apk// /.}"
anchor_suffix="$(printf '%s' "$version_name" | tr '[:upper:]' '[:lower:]' | sed -E 's/[^a-z0-9_-]+/-/g; s/^-+//; s/-+$//')"
download_anchor="download-v${anchor_suffix}"
english_anchor="english-v${anchor_suffix}"

commit_subject="$(git log -1 --pretty=format:'%s' "$release_commit")"
commit_body="$(git log -1 --pretty=format:'%b' "$release_commit")"

jump_line="> [直达下载说明 / Jump to Downloads](#${download_anchor})"
if printf '%s\n' "$commit_body" | grep -qE '^[[:space:]]*<!--[[:space:]]*english[[:space:]]*-->[[:space:]]*$'; then
  jump_line="${jump_line} · [English](#${english_anchor})"
  commit_body="$(printf '%s\n' "$commit_body" | sed -E "s|^[[:space:]]*<!--[[:space:]]*english[[:space:]]*-->[[:space:]]*$|<a id=\"${english_anchor}\"></a>|")"
fi

printf '%s\n' "$commit_subject"
printf '\n%s\n' "$jump_line"
if [[ -n "$commit_body" ]]; then
  printf '\n%s\n' "$commit_body"
fi

printf '\n## 下载说明 / Download Instructions\n'
printf '<a id="%s"></a>\n\n' "$download_anchor"
if [[ "$channel" == "beta" ]]; then
  printf '> [!WARNING]\n'
  printf '> 这是 Beta 测试版本，可能存在不稳定、性能缺陷以及尚未完成的问题。\n'
  printf '> 仅建议愿意在日常使用中提供调试日志的用户使用；普通用户请使用正式版 Release 包。\n'
  printf '>\n'
  printf '> This is a beta build and may be unstable, have performance defects, or contain unfinished work.\n'
  printf '> It is only recommended for users willing to provide debug logs in daily use; other users should use the stable Release build.\n\n'
fi
printf -- '- **[下载 Release 包 / Download Release](%s)**：日常使用选这个。For daily use.\n' "$release_url"
printf -- '- [下载 Debug 包 / Download Debug](%s)：仅用于调试和查找问题。Only for debugging and troubleshooting.\n' "$debug_url"
if [[ "$target" != "lsposed" ]]; then
  printf '\n其余文件（`update-manifest.json` 和 `*.hlepatch`）供模块应用内更新使用，无需手动下载。\n'
  printf 'The other files (`update-manifest.json` and `*.hlepatch`) are used by the in-app updater; you do not need to download them.\n'
fi
