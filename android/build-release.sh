#!/usr/bin/env bash
# Compila el APK firmado y lo deja en frontend/public/cragshade.apk (lo sirve la web en /cragshade.apk).
# Keystore: ~/.local/share/cragshade/release.jks (copia en gopass cragshade/apk-keystore-b64);
# contraseña: ~/.local/share/cragshade/keystore-password o 1.ª línea de gopass cragshade/apk-signing. Sin el mismo keystore, los móviles no aceptan la
# actualización encima de la versión instalada. Subir versionCode/versionName en app/build.gradle.kts.
set -euo pipefail
cd "$(dirname "$0")"
export ANDROID_HOME="${ANDROID_HOME:-$HOME/Android/Sdk}"
export CRAGSHADE_KEYSTORE="${CRAGSHADE_KEYSTORE:-$HOME/.local/share/cragshade/release.jks}"
PWFILE="$HOME/.local/share/cragshade/keystore-password"
if [[ -z "${CRAGSHADE_KEYSTORE_PASSWORD:-}" ]]; then
  if [[ -r "$PWFILE" ]]; then CRAGSHADE_KEYSTORE_PASSWORD="$(cat "$PWFILE")"
  else CRAGSHADE_KEYSTORE_PASSWORD="$(gopass show -o cragshade/apk-signing)"; fi
  export CRAGSHADE_KEYSTORE_PASSWORD
fi
./gradlew --no-daemon -q assembleRelease
"$ANDROID_HOME/build-tools/35.0.0/apksigner" verify app/build/outputs/apk/release/app-release.apk
cp app/build/outputs/apk/release/app-release.apk ../frontend/public/cragshade.apk
ls -l ../frontend/public/cragshade.apk
