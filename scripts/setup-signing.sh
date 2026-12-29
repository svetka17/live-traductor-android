#!/usr/bin/env bash
# Run once on your own machine after gh auth login. Never run in Actions.
set -euo pipefail
set +x
umask 077
export GH_HOST=github.com
repo=svetka17/live-traductor-android
dir="$HOME/.livetraductor-signing"
key="$dir/release.p12"
[[ -z "${CI:-}" ]] || exit 1
for tool in gh keytool openssl base64; do command -v "$tool" >/dev/null || { echo "Требуется $tool"; exit 1; }; done
[[ "$(gh api user --jq .login)" == svetka17 ]]
[[ "$(gh api "repos/$repo" --jq '[.full_name,.visibility]|join(" ")')" == "$repo private" ]]
names=$(gh secret list --repo "$repo" --json name --jq '.[].name')
if grep -qx LT_KEYSTORE_B64 <<<"$names"; then
    echo "Ключ уже установлен. Замена заблокирована."
    exit 1
fi
if [[ ! -e "$dir" ]]; then
    if grep -qx LT_KEYSTORE_PASSWORD <<<"$names"; then
        echo "Найдена незавершённая настройка. Используйте компьютер с исходным ключом."
        exit 1
    fi
    mkdir "$dir"
    openssl rand -hex 32 > "$dir/password"
    keytool -genkeypair -storetype PKCS12 -keystore "$key" -alias livetraductor \
        -storepass:file "$dir/password" -keyalg RSA -keysize 3072 -validity 15000 \
        -dname 'CN=LiveTraductor' -noprompt
fi
keytool -list -keystore "$key" -alias livetraductor -storepass:file "$dir/password"
echo "Сохраните защищённую резервную копию каталога $dir вместе с паролем."
tr -d '\r\n' < "$dir/password" | gh secret set LT_KEYSTORE_PASSWORD --repo "$repo"
base64 < "$key" | tr -d '\r\n' | gh secret set LT_KEYSTORE_B64 --repo "$repo"
echo "Оба секрета установлены в $repo."
