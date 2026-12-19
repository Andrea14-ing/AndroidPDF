#!/usr/bin/env bash
# Crea la chiave di firma della versione finale e compila l'APK release.
# La chiave va in ~/.android/keys/ (fuori dal progetto): conservane una copia,
# senza di lei non potrai pubblicare aggiornamenti dell'app.
set -euo pipefail
cd "$(dirname "$0")"
source <(sed -n '/--- Android development ---/,/--- end Android ---/p' ~/.bashrc)

KEYDIR="$HOME/.android/keys"
KEY="$KEYDIR/pdfreader-release.jks"
ALIAS=pdfreader

if [[ ! -f keystore.properties ]]; then
  if [[ -f "$KEY" ]]; then
    echo "Esiste già $KEY ma manca keystore.properties: non la sovrascrivo." >&2
    exit 1
  fi
  while true; do
    read -rsp "Scegli la password della chiave (almeno 6 caratteri): " P1; echo
    read -rsp "Ripetila: " P2; echo
    [[ "$P1" == "$P2" && ${#P1} -ge 6 ]] && break
    echo "Le password non coincidono o sono troppo corte, riprova."
  done
  mkdir -p "$KEYDIR" && chmod 700 "$KEYDIR"
  export KS_PASS="$P1"
  keytool -genkeypair -keystore "$KEY" -storetype PKCS12 -alias "$ALIAS" \
    -keyalg RSA -keysize 4096 -validity 10000 -dname "CN=PDF Reader" \
    -storepass:env KS_PASS -keypass:env KS_PASS
  chmod 600 "$KEY"
  umask 077
  cat > keystore.properties <<EOF
storeFile=$KEY
storePassword=$P1
keyAlias=$ALIAS
keyPassword=$P1
EOF
  unset P1 P2 KS_PASS
  echo "Chiave creata: $KEY"
fi

./gradlew -q assembleRelease
cp app/build/outputs/apk/release/app-release.apk PdfReader-1.0.apk
echo "Fatto: $(pwd)/PdfReader-1.0.apk"
