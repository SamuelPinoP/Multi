#!/usr/bin/env sh
# Draws the design mockups (index.html?look=a, b, c) to docs/design/looks/ with
# headless Microsoft Edge, then shrinks each PNG to 256 colors with Pillow when
# it's installed. Free tools only.
#
# The fonts aren't kept in the repository. Put these in fonts/ first, all free
# under the SIL Open Font License:
#   Geist.woff2, GeistMono.woff2   Geist and Geist Mono (vercel/geist-font or Google Fonts)
#   Roboto.ttf                     Roboto, the variable font (Google Fonts)
#
# Usage, from Git Bash on Windows:  sh docs/design/mockups/render.sh
# Elsewhere, point EDGE at Edge or Chromium:  EDGE=chromium sh docs/design/mockups/render.sh
set -e
here=$(cd "$(dirname "$0")" && (pwd -W 2>/dev/null || pwd))
out="$here/../looks"
edge="${EDGE:-/c/Program Files (x86)/Microsoft/Edge/Application/msedge.exe}"
profile=$(mktemp -d)
for pair in a:a-twin b:b-elements c:c-android-native; do
  look=${pair%%:*}
  name=${pair#*:}
  "$edge" --headless=new --disable-gpu --hide-scrollbars --no-first-run --user-data-dir="$profile" \
    --force-device-scale-factor=2 --window-size=1888,2320 --virtual-time-budget=6000 \
    --screenshot="$out/$name.png" "file:///$here/index.html?look=$look" 2>/dev/null
  python -c "from PIL import Image; p = r'$out/$name.png'; Image.open(p).convert('RGB').quantize(256, dither=Image.Dither.FLOYDSTEINBERG).save(p, optimize=True)" 2>/dev/null || true
done
rm -rf "$profile"
echo "Wrote a-twin.png, b-elements.png and c-android-native.png in $out"
