#!/usr/bin/env bash
# 把 build/release/<loader>/ 里的 jar 发到官网的下载页(numenai.cn/download),一个 loader 一个。
# 发版(publish.yml)与实时构建(build.yml)都走这里,差别只在参数:
#   MC              MC 版本,要和跑工作流的分支同名
#   VERSION         版本号,不带渠道
#   CHANNEL         alpha、beta、release,或者 dev(实时构建)
#   CHANGELOG_FILE  更新日志的文件
#
# 官网凭 GitHub 签发的 OIDC 凭证认出"这是本仓库的哪个工作流、在哪条分支的哪个提交上跑",仓库里不放官网的密钥;
# 所以调用它的 job 要有 id-token: write。
# jar 直传对象存储的加速地址,不经官网的服务器;大小与哈希由官网收到文件后自己算。
# 重跑是安全的:jar 与提交号都相同就当作已经发过,换了 jar 会被拒绝(409)。
set -euo pipefail

SITE="${SITE:-https://numenai.cn}"

# 从标准输入读 JSON 发给官网,打印官网的回答。凭证几分钟就过期,传 jar 可能比它久,所以每次调用现取一张。
# 官网前面的 CDN 从海外连回源站偶尔超时(522),请求没到官网,再问一次就好:curl 把它当临时错误重试,间隔 1、2、4、8、16 秒。
# 不加 --retry-all-errors:官网明确拒绝的(403、409)重试没有用,要当场交给调用处。
# 回答先落进文件:重试时 curl 会清掉文件重写,直接打印的话,失败那几次的回答会和最后一次的连在一起。
call() {
  local token reply status=0
  token="$(curl -fsS --retry 3 -H "Authorization: Bearer $ACTIONS_ID_TOKEN_REQUEST_TOKEN" \
    "$ACTIONS_ID_TOKEN_REQUEST_URL&audience=$(jq -rn --arg site "$SITE" '$site | @uri')" | jq -er .value)" || return 1
  echo "::add-mask::$token" >&2
  reply="$(mktemp)"
  curl -sS --fail-with-body --retry 5 -H "Authorization: Bearer $token" \
    -H "Content-Type: application/json" --data-binary @- -o "$reply" "$SITE$1" || status=$?
  cat "$reply"; echo
  return "$status"
}

loaders="$(ls build/release | jq -R . | jq -cs .)"
uploads="$(jq -n --arg mc "$MC" --argjson loaders "$loaders" '{$mc, $loaders}' | call /api/mod-releases/uploads)" \
  || { echo "::error::官网没有给出上传地址:$uploads"; exit 1; }

files='[]'
for loader in $(jq -r '.[]' <<< "$loaders"); do
  upload="$(jq -ec --arg loader "$loader" '.uploads[] | select(.loader == $loader)' <<< "$uploads")"
  url="$(jq -er .putUrl <<< "$upload")"
  echo "::add-mask::$url" # 带签名,有效期内谁拿到都能往里写
  # 末尾补换行:Actions 只认行首的 ::add-mask::,接在别的输出后面就遮不住
  curl -sS --fail-with-body --retry 3 --retry-all-errors -w '\n' -T build/release/"$loader"/*.jar "$url"
  files="$(jq -c --argjson upload "$upload" '. + [$upload | {loader, uploadId}]' <<< "$files")"
done

release="$(jq -n --arg mc "$MC" --arg version "$VERSION" --arg channel "$CHANNEL" --arg commit "$GITHUB_SHA" \
  --rawfile changelog "$CHANGELOG_FILE" --argjson files "$files" \
  '{$mc, $version, $channel, $commit, $changelog, $files}')"
# releases.concurrent:上一次请求还在登记(多半是超时后重发的),等它完再问一遍,已经登记好的会原样返回。
# 其余的拒绝重试也没用,直接失败。
for attempt in 1 2 3 4; do
  status=0
  reply="$(call /api/mod-releases <<< "$release")" || status=$?
  echo "$reply"
  [ "$status" != 0 ] || exit 0
  [ "$(jq -r '.error.code?' <<< "$reply")" = releases.concurrent ] || exit "$status"
  sleep 5
done
exit "$status"
