#!/bin/bash
# Выкладывает эту папку на GitHub Pages. Повторный запуск просто обновляет версию.
# Репозиторий публичный: бесплатный GitHub Pages работает только с такими.
# Ваших данных здесь нет, только пустая программа.
set -euo pipefail

repo="finansy-phone"
cd "$(dirname "${BASH_SOURCE[0]}")"
files=(index.html sw.js manifest.webmanifest icon-180.png icon-192.png icon-512.png README.md zalit.sh apk.sh)
android=(android/AndroidManifest.xml android/VERSION android/finansy-unsigned.apk android/build.sh android/assets android/res android/src android/tools)

for c in git gh; do
  command -v "$c" >/dev/null || { echo "Нет программы $c. Установите: sudo pacman -S --needed git github-cli"; exit 1; }
done
gh auth status >/dev/null 2>&1 || { echo "Вы не вошли в GitHub. Выполните: gh auth login"; exit 1; }
for f in "${files[@]}" "${android[@]}"; do [[ -e "$f" ]] || { echo "Нет файла $f. Распакуйте архив заново."; exit 1; }; done

login="$(gh api user --jq .login)"
id="$(gh api user --jq .id)"

if [[ ! -d .git ]]; then
  echo "Будет создан публичный репозиторий github.com/$login/$repo."
  echo "Его увидит любой, но внутри только программа, без ваших денег и записей."
  read -r -p "Продолжить? Напишите да: " answer
  [[ "$answer" == "да" || "$answer" == "Да" || "$answer" == "y" ]] || { echo "Ничего не сделано."; exit 0; }
  git init -q -b main
fi
# в публичной истории будет служебная почта GitHub, а не ваша настоящая
git config user.name "$login"
git config user.email "$id+$login@users.noreply.github.com"

# новая система: репозиторий на сайте уже есть, а папка свежая
if ! git remote get-url origin >/dev/null 2>&1 && gh repo view "$login/$repo" >/dev/null 2>&1; then
  git remote add origin "https://github.com/$login/$repo.git"
  git fetch -q origin main
  git reset -q --soft origin/main
fi

# добавляем только файлы из списка: посторонние (например, копия JSON) не уйдут
touch .nojekyll
git add -- "${files[@]}" "${android[@]}" .nojekyll
if git diff --cached --quiet; then
  echo "Изменений нет, на сайте уже эта версия."
else
  git commit -q -m "Версия от $(date +%d.%m.%Y)"
fi

if git remote get-url origin >/dev/null 2>&1; then
  git push -q -u origin main
else
  gh repo create "$repo" --public --source=. --remote=origin --push >/dev/null
fi

if ! gh api "repos/$login/$repo/pages" >/dev/null 2>&1; then
  gh api -X POST "repos/$login/$repo/pages" -f "source[branch]=main" -f "source[path]=/" >/dev/null
fi

url="https://$(echo "$login" | tr '[:upper:]' '[:lower:]').github.io/$repo/"
want="$(grep -o "fin-[0-9a-f]\{12\}" sw.js | head -1)"
echo "Жду, пока GitHub выложит страницу (обычно 1–3 минуты)…"
for _ in $(seq 1 40); do
  if curl -fsS --max-time 8 "${url}sw.js?$RANDOM" 2>/dev/null | grep -q "$want"; then
    echo
    echo "Готово. Откройте на телефоне:"
    echo "  $url"
    exit 0
  fi
  sleep 6
done
echo
echo "GitHub ещё не закончил. Адрес будет таким, проверьте через несколько минут:"
echo "  $url"
