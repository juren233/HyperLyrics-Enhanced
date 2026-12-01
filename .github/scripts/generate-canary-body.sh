#!/usr/bin/env bash
# 生成滚动 canary 预发布的说明。参数：版本名 构建号 提交 SHA 构建记录链接
set -euo pipefail

VERSION_NAME="$1"
VERSION_CODE="$2"
COMMIT_SHA="$3"
RUN_URL="$4"
REPO_URL="${GITHUB_SERVER_URL:-https://github.com}/${GITHUB_REPOSITORY:-juren233/HyperLyrics-Enhanced}"
SHORT_SHA="${COMMIT_SHA:0:7}"
BUILT_AT="$(date -u '+%Y-%m-%d %H:%M UTC')"
# 与工作流上传的文件名一致；GitHub 会把文件名里的空格换成点。
APK_NAME="HyperLyrics Enhanced-debug-v${VERSION_NAME}-${VERSION_CODE}.apk"
APK_URL="${REPO_URL}/releases/download/canary/${APK_NAME// /.}"

cat <<BODY
> [!CAUTION]
> 这是 Canary 构建，随代码提交自动发布，可能随时更新，存在未知 Bug 和隐藏的使用风险，仅供调试使用。如果你不清楚它的作用，请不要安装，日常使用请选择正式版。
> Canary 只提供 Debug 包。
>
> This is a Canary build, published automatically on every commit. It may change at any time and may contain unknown bugs and hidden risks. It is for debugging only. If you are not sure what it is for, do not install it; use the stable release for daily use.
> Canary builds are Debug only.

## 本次构建 / This Build

- 版本 / Version：${VERSION_NAME}（${VERSION_CODE}）
- 提交 / Commit：[${SHORT_SHA}](${REPO_URL}/commit/${COMMIT_SHA})
- 构建时间 / Built at：${BUILT_AT}
- 构建记录 / Workflow run：${RUN_URL}

## 下载说明 / Download Instructions

- **[下载 Debug 包 / Download Debug](${APK_URL})**：手动安装选这个。To install manually.

其余文件（\`update-manifest.json\` 和 \`*.hlepatch\`）供模块应用内更新使用，无需手动下载。
The other files (\`update-manifest.json\` and \`*.hlepatch\`) are used by the in-app updater; you do not need to download them.
BODY
