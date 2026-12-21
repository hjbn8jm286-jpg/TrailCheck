#!/bin/bash
set -eu
cd "$(dirname "$0")"
sdk="${ANDROID_HOME:-$HOME/Library/Android/sdk}"
bt="$sdk/build-tools/35.0.0"
jar="$sdk/platforms/android-35/android.jar"
export JAVA_HOME="${JAVA_HOME:-$(/usr/libexec/java_home -v 21)}"
export PATH="$JAVA_HOME/bin:$bt:$PATH"
out="${BUILD_DIR:-$PWD/build}"
mkdir -p "$out"
b=$(mktemp -d "$out/build.XXXXXXXX")
mkdir -p "$b/assets" "$b/classes" "$b/dex"
export CARGO_TARGET_DIR="$out/cargo"
cargo build --locked --lib --target wasm32-unknown-unknown --release
python3 - "$b" "$out" <<'PY'
from pathlib import Path
import base64,sys
p=Path('assets/template.html').read_text()
for key,file in [('WASM',Path(sys.argv[2])/'cargo/wasm32-unknown-unknown/release/offline_analysis.wasm'),('PLAIN',Path('samples/plain.gpx')),('CDATA',Path('samples/cdata.gpx'))]:
 p=p.replace('@@'+key+'@@',base64.b64encode(file.read_bytes()).decode())
(Path(sys.argv[1])/'assets/index.html').write_text(p)
PY
cp filter/rules.txt "$b/assets/"
cp filter/LICENSE "$b/assets/filter-license.txt"
python3 kotlin.py "$b" "$jar"
stdlib=$(cat "$b/stdlib")
aapt2 compile --dir res -o "$b/resources.zip"
aapt2 link -I "$jar" -o "$b/base.apk" --manifest AndroidManifest.xml -A "$b/assets" "$b/resources.zip"
javac --release 8 -classpath "$jar:$b/classes:$stdlib" -d "$b/classes" android/*.java
"$JAVA_HOME/bin/jar" cf "$b/classes.jar" -C "$b/classes" .
d8 --min-api 26 --lib "$jar" --output "$b/dex" "$b/classes.jar" "$stdlib"
(cd "$b/dex" && zip -q "$b/base.apk" classes.dex)
zipalign -f 4 "$b/base.apk" "$b/aligned.apk"
umask 077
if [ ! -e "$out/test.p12" ]; then
  openssl rand -hex 24 >"$out/test.pass"
  keytool -genkeypair -keystore "$out/test.p12" -storepass:file "$out/test.pass" -storetype PKCS12 -alias gpx -keyalg RSA -keysize 3072 -validity 3650 -dname "CN=GPX Local Test"
fi
apksigner sign --ks "$out/test.p12" --ks-pass "file:$out/test.pass" --out "$out/GPX-Demo.apk" "$b/aligned.apk"
apksigner verify --verbose "$out/GPX-Demo.apk"
chmod 644 "$out/GPX-Demo.apk"
