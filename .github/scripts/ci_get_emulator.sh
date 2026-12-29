#!/usr/bin/env bash
# Gets the emulator and its Android from Google before the emulator action does,
# and gets one again when it comes broken:
#
#   ci_get_emulator.sh <package> [<package>...]
#
# The action asks for each only once, so one broken download ("Error reading Zip
# content from a SeekableByteChannel") ends the job before its first test. What
# this script leaves here, the action doesn't download again.
set -euo pipefail

sdkmanager=${ANDROID_HOME:?}/cmdline-tools/latest/bin/sdkmanager
tries=4
# So many seconds before the second try, twice as many before the third, and so on.
pause=${PAUSE:-10}

for package in "$@"; do
  for ((try = 1; ; try++)); do
    # "yes" accepts the licenses. A download that stands still is a broken one too.
    if timeout 5m "$sdkmanager" --install "$package" < <(yes 2> /dev/null) > /dev/null; then
      echo "$package is here."
      break
    fi
    if ((try == tries)); then
      echo "::error title=The emulator can't be downloaded::$package came broken $tries times in a row. Google's server or GitHub's network has a problem: nothing in the app does."
      exit 1
    fi
    echo "::warning title=A download came broken::$package, on try $try of $tries. Trying again."
    # What the broken download left, where sdkmanager would go on from. The next one starts from nothing.
    folder=$ANDROID_HOME/${package//;//}
    rm -rf "$ANDROID_HOME/.temp" "$folder/.installer"
    rmdir "$folder" 2> /dev/null || true
    sleep $((try * pause))
  done
done
