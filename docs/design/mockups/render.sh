#!/usr/bin/env sh
# Draws the design mockups (index.html?sheet=...) to docs/design/screens/ with headless
# Microsoft Edge, then shrinks each PNG to 256 colors with Pillow when it's installed.
# Free tools only.
#
# The fonts aren't kept in the repository. Put these in fonts/ first, all free under the
# SIL Open Font License:
#   Geist.woff2, GeistMono.woff2   Geist and Geist Mono (vercel/geist-font or Google Fonts)
#   Roboto.ttf                     Roboto, the variable font (Google Fonts), for the phone's
#                                  status bar and keyboard
#
# Usage, from Git Bash on Windows:  sh docs/design/mockups/render.sh
# Elsewhere, point EDGE at Edge or Chromium:  EDGE=chromium sh docs/design/mockups/render.sh
set -e
here=$(cd "$(dirname "$0")" && (pwd -W 2>/dev/null || pwd))
out="$here/../screens"
mkdir -p "$out"
edge="${EDGE:-/c/Program Files (x86)/Microsoft/Edge/Application/msedge.exe}"
profile=$(mktemp -d)
# sheet:file:width. A sheet of four phones is 1888 px wide, one of five 2340, one of six 2792.
for spec in tabs:1-tabs:1888 editors:2-editors:2340 menu:3-menu:1888 ai:4-ai-bar:2792; do
  sheet=${spec%%:*}
  rest=${spec#*:}
  name=${rest%%:*}
  width=${rest#*:}
  "$edge" --headless=new --disable-gpu --hide-scrollbars --no-first-run --user-data-dir="$profile" \
    --force-device-scale-factor=2 --window-size="$width,2320" --virtual-time-budget=6000 \
    --screenshot="$out/$name.png" "file:///$here/index.html?sheet=$sheet" 2>/dev/null
  python -c "from PIL import Image; p = r'$out/$name.png'; Image.open(p).convert('RGB').quantize(256, dither=Image.Dither.FLOYDSTEINBERG).save(p, optimize=True)" 2>/dev/null || true
done
# Edge can hold a file in its profile for a moment after it exits; a leftover temp folder is harmless.
rm -rf "$profile" 2>/dev/null || true
echo "Wrote 1-tabs.png, 2-editors.png, 3-menu.png and 4-ai-bar.png in $out"
