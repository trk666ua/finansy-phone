#!/bin/bash
# Подписывает APK вашим ключом и выкладывает его в Releases на GitHub. Оттуда его ставит Obtainium.
# Ключ создаётся один раз, лежит только на этом компьютере и никуда не отправляется.
set -euo pipefail

repo="finansy-phone"
cd "$(dirname "${BASH_SOURCE[0]}")"
keys="${XDG_DATA_HOME:-$HOME/.local/share}/finansy-key"
key="$keys/finansy.p12"; pass="$keys/parol.txt"

command -v java >/dev/null || { echo "Нет Java, она нужна для подписи. Установите: sudo pacman -S --needed jre-openjdk-headless"; exit 1; }
keytool="$(command -v keytool || echo "$(dirname "$(readlink -f "$(command -v java)")")/keytool")"
[[ -x "$keytool" ]] || { echo "Нет программы keytool. Установите: sudo pacman -S --needed jre-openjdk-headless"; exit 1; }
for f in android/VERSION android/finansy-unsigned.apk android/tools/apksigner.jar android/tools/apksig.jar; do
  [[ -f "$f" ]] || { echo "Нет файла $f. Распакуйте архив заново."; exit 1; }
done

# сначала обычное обновление репозитория и страницы
bash ./zalit.sh
login="$(gh api user --jq .login)"
gh repo view "$login/$repo" >/dev/null 2>&1 || exit 0
echo

v="$(<android/VERSION)"
if gh release view "v$v" --repo "$login/$repo" >/dev/null 2>&1; then
  echo "APK версии $v уже выложен, делать ничего не нужно."
  exit 0
fi

if [[ ! -f "$key" || ! -f "$pass" ]]; then
  if [[ -n "$(gh release list --repo "$login/$repo" --limit 1)" ]]; then
    echo "Не нашёл ключ подписи в папке $keys,"
    echo "а прошлые версии уже подписаны им. С новым ключом телефон обновление не примет."
    echo "Верните папку finansy-key из своей копии и запустите ещё раз."
    exit 1
  fi
  echo "Создаю ключ подписи (один раз)…"
  (umask 077
   mkdir -p "$keys"
   head -c 24 /dev/urandom | base64 | tr -d '/+=\n' > "$pass"
   "$keytool" -genkeypair -keystore "$key" -storetype PKCS12 -storepass:file "$pass" -alias finansy \
     -keyalg RSA -keysize 4096 -validity 36500 -dname "CN=Finansy" >/dev/null 2>&1) || { rm -f "$key"; echo "Ключ создать не получилось."; exit 1; }
  new=1
fi

out="$(mktemp -d)/finansy-$v.apk"
sign() { java -cp android/tools/apksigner.jar:android/tools/apksig.jar com.android.apksigner.ApkSignerTool "$@"; }
sign sign --ks "$key" --ks-pass "file:$pass" --min-sdk-version 26 --v4-signing-enabled false --out "$out" android/finansy-unsigned.apk
sign verify --min-sdk-version 26 "$out" || { echo "Подпись не прошла проверку, ничего не выложено."; exit 1; }

gh release create "v$v" "$out" --repo "$login/$repo" --target main --title "Финансы $v" \
  --notes "Приложение для Android. Внутри только программа: записи хранятся на телефоне." >/dev/null

echo "Готово, версия $v выложена."
echo "Адрес для Obtainium:"
echo "  https://github.com/$login/$repo"
if [[ "${new:-}" ]]; then
  echo
  echo "ВАЖНО: скопируйте папку с ключом на флешку и никому её не отправляйте:"
  echo "  $keys"
  echo "Без неё обновлять приложение поверх старого не получится."
fi
