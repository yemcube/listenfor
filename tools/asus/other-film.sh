#!/usr/bin/env bash
# Install and start a stand-in streaming app on a worker's emulator: a fullscreen film that pauses on
# audio focus loss and logs touches (tag OtherFilm).
#   other-film.sh <worker> [--rotate]
set -euo pipefail
here=$(dirname "$(readlink -f "$0")")
. "$here/env.sh"
serial=$(lf_serial "${1:?usage: other-film.sh <worker> [--rotate]}")
cache="$HOME/.cache/listenfor/otherfilm"
tools="$ANDROID_SDK_ROOT/build-tools/37.0.0"
jar="$ANDROID_SDK_ROOT/platforms/android-37.0/android.jar"
src="$here/otherfilm"
still="$here/../../app/src/main/res/drawable-nodpi/film.jpg"
if [ ! -f "$cache/film.apk" ] || [ "$src/OtherFilm.java" -nt "$cache/film.apk" ] ||
   [ "$src/AndroidManifest.xml" -nt "$cache/film.apk" ]; then
  rm -rf "$cache"; mkdir -p "$cache/res/raw" "$cache/classes"
  # A slow push-in on the app's film still (Tears of Steel, CC BY 3.0), with a very quiet hum.
  ffmpeg -v error -y -i "$still" -f lavfi -i "anoisesrc=color=brown:amplitude=0.02:duration=40" -filter_complex \
    "[0:v]scale=2560:1440:force_original_aspect_ratio=increase,crop=2560:1440,zoompan=z='1+0.18*on/1200':x='(iw-iw/zoom)*on/1200':y='(ih-ih/zoom)/2':d=1200:s=1280x720:fps=30,format=yuv420p[v]" \
    -map "[v]" -map 1:a -c:v libx264 -profile:v baseline -crf 24 -c:a aac -shortest "$cache/res/raw/film.mp4"
  "$tools/aapt2" compile --dir "$cache/res" -o "$cache/res.zip"
  "$tools/aapt2" link -I "$jar" --manifest "$src/AndroidManifest.xml" -o "$cache/film.unsigned.apk" "$cache/res.zip"
  javac --release 11 -nowarn -cp "$jar" -d "$cache/classes" "$src/OtherFilm.java"
  "$tools/d8" --min-api 26 --lib "$jar" --output "$cache" "$cache"/classes/com/example/otherfilm/*.class
  (cd "$cache" && zip -q film.unsigned.apk classes.dex)
  "$tools/zipalign" -f 4 "$cache/film.unsigned.apk" "$cache/film.aligned.apk"
  "$tools/apksigner" sign --ks "$HOME/.android/debug.keystore" --ks-pass pass:android --out "$cache/film.apk" "$cache/film.aligned.apk"
fi
adb -s "$serial" install -r "$cache/film.apk" >/dev/null
rotate=false; [ "${2:-}" = --rotate ] && rotate=true
adb -s "$serial" shell am start -n com.example.otherfilm/.OtherFilm --ez orient "$rotate" >/dev/null
