#!/usr/bin/env bash
set -euo pipefail

# 同一版本首次发布使用版本号。其余提交单独预发布，已有安装包和标签保持不变。
tag=$VERSION
flags=()
if git show-ref --verify --quiet "refs/tags/$VERSION" && [[ "$(git rev-list -1 "refs/tags/$VERSION")" != "$GITHUB_SHA" ]]; then
  tag="$VERSION-build.${GITHUB_SHA:0:12}"
  flags+=(--prerelease --latest=false)
fi
if git show-ref --verify --quiet "refs/tags/$tag"; then
  [[ "$(git rev-list -1 "refs/tags/$tag")" == "$GITHUB_SHA" ]] || exit 1
  if gh release view "$tag" >/dev/null; then
    echo "NeigeMobs $tag already published"
    exit 0
  fi
fi

files=(build/release/NeigeMobs-*-v"$VERSION".jar)
[[ ${#files[@]} == 5 ]] || { echo "Expected five NeigeMobs jars" >&2; exit 1; }
# 发布任务已检出同一提交，直接附上仓库中的后端前置，保留其原始文件名。
mysql_jar=libs/MySQLSaferModified-1.2.7.jar
unzip -tq "$mysql_jar"
files+=("$mysql_jar")

notes='按文件名中的 MC 版本选择安装包。升级时先移出旧 JAR，保留配置。

- `ServerPlugin` 放入对应后端的 `plugins/`。
- 两个游戏版本共用附件中的 `MySQLSaferModified`。每个后端的 `plugins/` 只放一份，另行安装 NeigeItems。
- 自定义模型和动画可另装 [NeigeEngine](https://github.com/Neige7/NeigeEngine/releases)。
- 可选的 `ClientMod` 放入对应加载器的游戏实例 `mods/`。
- `Velocity-ProxyPlugin` 放入 Velocity 的 `plugins/`。两个游戏版本共用，直连无需下载。'

gh release create "$tag" "${files[@]}" --target "$GITHUB_SHA" --title "NeigeMobs $tag" \
  --notes "$notes" --generate-notes "${flags[@]}"
