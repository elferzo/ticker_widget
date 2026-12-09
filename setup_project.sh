#!/usr/bin/env bash
# Раскладывает проект из корня репозитория по структуре Gradle.
# Запускать из корня репозитория: ./setup_project.sh
set -euo pipefail

PKG="app/src/main/java/com/example/ticker"
RES="app/src/main/res"
LAYOUT="$RES/layout"
VALUES="$RES/values"
XMLDIR="$RES/xml"
MIPMAP="$RES/mipmap"

mkdir -p "$PKG" "$LAYOUT" "$VALUES" "$XMLDIR" "$MIPMAP"

MISSING=0
WARN=0
fail() { echo "MISS $*"; MISSING=1; }
warn() { echo "WARN $*"; WARN=1; }
ok()   { echo "ok   $*"; }

# ── 1. Исходники Kotlin ──────────────────────────────────────────────
SRC=(MainActivity.kt TickerWidget.kt BootReceiver.kt TickerStore.kt TickerClient.kt IconPainter.kt)
for f in "${SRC[@]}"; do
  if [ -f "$f" ]; then cp -f "$f" "$PKG/$f"; ok "$f"
  else fail "$f — нет в корне репозитория"; fi
done

# ── 2. Каркас Gradle: без него gradle не видит модуль :app ───────────
copy_txt() {  # copy_txt <файл-в-корне> <куда положить>
  local src="$1" dst="$2"
  mkdir -p "$(dirname "$dst")"
  if [ -f "$src" ]; then cp -f "$src" "$dst"; ok "$src -> $dst"
  elif [ -f "$dst" ]; then ok "$dst (уже в проекте)"
  else fail "$src — нет в корне репозитория (нужен $dst)"; fi
}

copy_txt root_build_gradle.txt    build.gradle
copy_txt app_build_gradle.txt     app/build.gradle
copy_txt AndroidManifest.xml      app/src/main/AndroidManifest.xml
copy_txt strings.xml              "$VALUES/strings.xml"
copy_txt ticker_widget_info.xml   "$XMLDIR/ticker_widget_info.xml"
copy_txt widget_ticker.xml        "$LAYOUT/widget_ticker.xml"

# ── 3. settings.gradle обязан подключать :app ────────────────────────
if [ -f settings.gradle ]; then
  if grep -Eq "include[[:space:]]*\(?['\"]:app['\"]" settings.gradle; then
    ok "settings.gradle -> include ':app'"
  else
    fail "settings.gradle не подключает :app (нет include ':app')"
  fi
else
  fail "settings.gradle — нет в корне репозитория"
fi

# ── 4. Корневой build.gradle должен объявлять AGP ────────────────────
if [ -f build.gradle ]; then
  if grep -q "com.android.application" build.gradle; then
    ok "build.gradle -> AGP объявлен"
  else
    warn "build.gradle не упоминает com.android.application — плагин не найдётся"
  fi
fi

# ── 5. Иконка приложения: манифест ссылается на @mipmap/ic_launcher ──
# Без неё AAPT падает: resource mipmap/ic_launcher not found.
if [ -f ic_launcher.png ]; then
  cp -f ic_launcher.png "$MIPMAP/ic_launcher.png"; ok "ic_launcher.png -> $MIPMAP"
elif [ -f "$MIPMAP/ic_launcher.png" ]; then
  ok "$MIPMAP/ic_launcher.png (уже в проекте)"
else
  fail "ic_launcher.png — нет ни в корне, ни в $MIPMAP. Положите файл в корень репозитория"
fi

# ── 6. HTTP (не HTTPS) к серверу ─────────────────────────────────────
# targetSdk 28+ запрещает cleartext по умолчанию, а сервер ticker отдаёт http://.
# Разрешаем открытый HTTP только для адреса сервера, для остальных — как есть.
# Порт в domain-config не указывается: правило действует на хост.
SERVER_HOST="${SERVER_HOST:-178.208.86.99}"
NSC="$XMLDIR/network_security_config.xml"
cat > "$NSC" <<XML
<?xml version="1.0" encoding="utf-8"?>
<network-security-config>
    <base-config cleartextTrafficPermitted="false">
        <trust-anchors>
            <certificates src="system" />
        </trust-anchors>
    </base-config>
    <domain-config cleartextTrafficPermitted="true">
        <domain includeSubdomains="false">$SERVER_HOST</domain>
    </domain-config>
</network-security-config>
XML
ok "network_security_config.xml -> http разрешён только к $SERVER_HOST"

MANIFEST="app/src/main/AndroidManifest.xml"
if [ -f "$MANIFEST" ]; then
  if grep -q 'networkSecurityConfig' "$MANIFEST"; then
    ok "AndroidManifest.xml -> networkSecurityConfig указан"
  else
    fail "AndroidManifest.xml — нет networkSecurityConfig (без него HTTP к серверу будет запрещён)"
  fi
else
  fail "AndroidManifest.xml — нет в проекте"
fi

if [ "$MISSING" -ne 0 ]; then
  echo "Сборка неполная: см. строки MISS выше."; exit 1
fi
if [ "$WARN" -ne 0 ]; then
  echo "Готово, но есть предупреждения (см. WARN)."
else
  echo "Готово."
fi
echo "Проверка: gradle -q projects | grep ':app'"
