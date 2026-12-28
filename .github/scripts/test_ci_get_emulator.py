"""Tests for ci_get_emulator.sh: a broken download is one more try, not a failed run.

    python3 -m unittest discover -s .github/scripts

A made-up sdkmanager stands in for Google's. It breaks as many downloads as a
test asks for, and says what Google's said when it broke one on CI (#906).
"""

import os
import shutil
import subprocess
import tempfile
import unittest
from pathlib import Path

SCRIPT = Path(__file__).with_name("ci_get_emulator.sh")
SYSTEM_IMAGE = "system-images;android-35;default;x86_64"

SDKMANAGER = """#!/usr/bin/env bash
echo "$*" >> "$ANDROID_HOME/asked"
folder=$ANDROID_HOME/${2//;//}
if [ -e "$ANDROID_HOME/.temp" ] || [ -e "$folder" ]; then echo "The broken download is still here" >&2; exit 2; fi
if [ "$(wc -l < "$ANDROID_HOME/asked")" -le "$BROKEN" ]; then
  mkdir -p "$ANDROID_HOME/.temp/PackageOperation01" "$folder/.installer"
  echo "Warning: An error occurred while preparing SDK package Android Emulator: Error reading Zip content from a SeekableByteChannel." >&2
  exit 1
fi
"""


class GetEmulatorTest(unittest.TestCase):
    def get(self, *packages, broken):
        """Runs the script with the first `broken` downloads broken. Gives its result and what it asked for."""
        with tempfile.TemporaryDirectory() as sdk:
            sdkmanager = Path(sdk, "cmdline-tools", "latest", "bin", "sdkmanager")
            sdkmanager.parent.mkdir(parents=True)
            sdkmanager.write_text(SDKMANAGER, encoding="utf-8", newline="\n")
            sdkmanager.chmod(0o755)
            result = subprocess.run(
                [shutil.which("bash"), "-c", SCRIPT.read_text(encoding="utf-8"), SCRIPT.name, *packages],
                env={**os.environ, "ANDROID_HOME": Path(sdk).as_posix(), "BROKEN": str(broken), "PAUSE": "0"},
                capture_output=True, text=True, timeout=60)
            return result, Path(sdk, "asked").read_text(encoding="utf-8").splitlines()

    def test_each_package_is_downloaded_once(self):
        result, asked = self.get("emulator", SYSTEM_IMAGE, broken=0)
        self.assertEqual(0, result.returncode, result.stderr)
        self.assertEqual(["--install emulator", f"--install {SYSTEM_IMAGE}"], asked)
        self.assertNotIn("::warning", result.stdout)

    def test_a_broken_download_is_tried_again_from_nothing(self):
        result, asked = self.get("emulator", SYSTEM_IMAGE, broken=1)
        self.assertEqual(0, result.returncode, result.stderr)
        self.assertEqual(["--install emulator"] * 2 + [f"--install {SYSTEM_IMAGE}"], asked)
        self.assertNotIn("still here", result.stderr)
        self.assertIn("::warning title=A download came broken::emulator, on try 1 of 4.", result.stdout)

    def test_a_download_that_never_works_fails_and_says_why(self):
        result, asked = self.get("emulator", SYSTEM_IMAGE, broken=99)
        self.assertEqual(1, result.returncode)
        self.assertEqual(["--install emulator"] * 4, asked)
        self.assertIn("::error title=The emulator can't be downloaded::emulator came broken 4 times", result.stdout)


if __name__ == "__main__":
    unittest.main()
