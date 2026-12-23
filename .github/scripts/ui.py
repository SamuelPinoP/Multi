"""Drives the test emulator: ui.py dump | tap <text> [n] | wait <text> [seconds] | shot <file> | text <words>"""
import os, re, subprocess, sys, time
import xml.etree.ElementTree as ET
ADB = os.environ.get('ADB', 'adb')
SERIAL = os.environ.get('EMU', 'emulator-5554')
env = dict(os.environ, MSYS_NO_PATHCONV='1')

def adb(*args, binary=False):
    out = subprocess.run([ADB, '-s', SERIAL, *args], capture_output=True, env=env).stdout
    return out if binary else out.decode('utf-8', 'replace')

def nodes():
    for _ in range(6):
        out = adb('exec-out', 'uiautomator', 'dump', '/dev/tty')
        start, end = out.find('<?xml'), out.rfind('</hierarchy>')
        if start >= 0 and end > 0:
            found = []
            for n in ET.fromstring(out[start:end + 12]).iter('node'):
                label = n.get('text') or n.get('content-desc')
                if label:
                    x1, y1, x2, y2 = map(int, re.findall(r'\d+', n.get('bounds')))
                    found.append((label, (x1 + x2) // 2, (y1 + y2) // 2, n.get('clickable')))
            if found:
                return found
        time.sleep(1)
    return []

def find(text, n=0):
    hits = [x for x in nodes() if text.lower() in x[0].lower()]
    exact = [x for x in hits if x[0].lower() == text.lower()]
    hits = exact or hits
    return hits[n] if len(hits) > n else None

def wait(text, seconds=20):
    end = time.time() + seconds
    while time.time() < end:
        hit = find(text)
        if hit: return hit
        time.sleep(0.5)
    return None

if __name__ == '__main__':
    what, args = sys.argv[1], sys.argv[2:]
    if what == 'dump':
        for label, x, y, c in nodes(): print(f'{x},{y} {"*" if c == "true" else " "} {label[:160]!r}')
    elif what == 'tap':
        hit = wait(args[0], 15) if len(args) < 2 else find(args[0], int(args[1]))
        print('tapped' if hit else 'NOT FOUND', args[0], hit and hit[:3])
        if hit: adb('shell', 'input', 'tap', str(hit[1]), str(hit[2]))
        else: sys.exit(1)
    elif what == 'wait':
        hit = wait(args[0], float(args[1]) if len(args) > 1 else 20)
        print(hit[0] if hit else 'NOT FOUND ' + args[0])
        if not hit: sys.exit(1)
    elif what == 'shot':
        open(args[0], 'wb').write(adb('exec-out', 'screencap', '-p', binary=True)); print('saved', args[0])
    elif what == 'text':
        for word in re.findall(r'\S+|\s', ' '.join(args)):
            adb('shell', 'input', 'text', '%s' if word == ' ' else word); time.sleep(0.15)
