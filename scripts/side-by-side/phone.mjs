/**
 * The Android half of the side-by-side check (#896): an emulator with the same size, date, time and text size as
 * the web's pages, and the app on it. SideBySideTest.kt, one of the app's emulator tests, opens the pages there
 * and takes their pictures.
 */
import { existsSync, mkdirSync, readFileSync, writeFileSync } from "node:fs";
import os from "node:os";
import path from "node:path";
import { DENSITY, HEIGHT, WIDTH } from "./size.mjs";
import { silence } from "./sound.mjs";
import { freePort, isWindows, logFile, Problem, read, root, run, say, sleep, start, stopProgram, until, work } from "./tools.mjs";

const APP = "com.example.multi";
/** The keyboard that never shows, in the emulator tests' APK. */
const NO_KEYBOARD = `${APP}.test/${APP}.NoKeyboard`;
const PLAN = "/data/local/tmp/side-by-side.json";
const SOUNDS = "/data/local/tmp/side-by-side-sounds";
const PICTURES = `/sdcard/Android/data/${APP}/files/side-by-side`;

const exe = isWindows ? ".exe" : "";

/** Android's SDK, where Android Studio and CI put it. */
function sdk() {
  const folders = [
    process.env.ANDROID_HOME,
    process.env.ANDROID_SDK_ROOT,
    process.env.LOCALAPPDATA && path.join(process.env.LOCALAPPDATA, "Android", "Sdk"),
    path.join(os.homedir(), "Library", "Android", "sdk"),
    path.join(os.homedir(), "Android", "Sdk"),
  ];
  const found = folders.find((folder) => folder && existsSync(path.join(folder, "platform-tools", `adb${exe}`)));
  if (!found) throw new Problem("Android's SDK isn't on this computer. Install it, or name its folder in ANDROID_HOME.");
  return found;
}

const adb = (args, options) => read(path.join(sdk(), "platform-tools", `adb${exe}`), args, options);

/** Builds the app and its emulator tests, for the AI Multi at `port` of this computer, which the emulator calls 10.0.2.2. */
export async function buildApp(port) {
  const gradle = isWindows ? ".\\gradlew.bat" : "./gradlew";
  await run("gradle", gradle, ["--console=plain", "assembleDebug", "assembleDebugAndroidTest", `-PmultiAiMultiUrl=http://10.0.2.2:${port}`], { cwd: root, shell: isWindows });
}

/** The virtual phone to start: the one that's asked for, this project's own, or the first there is. */
async function chooseAvd(wanted) {
  const list = await read(path.join(sdk(), "emulator", `emulator${exe}`), ["-list-avds"]);
  const names = list.split(/\r?\n/).filter((line) => /^[\w.-]+$/.test(line));
  const name = wanted ?? (names.includes("Multi_Test") ? "Multi_Test" : names[0]);
  if (!names.includes(name)) throw new Problem(`There's no virtual phone ${name ?? "yet"}. Make one in Android Studio's Device Manager, or with avdmanager.`);
  return name;
}

/**
 * Starts a virtual phone of the check's own, whose changes are gone when it stops, or uses the emulator `device`.
 * Never a real phone: the check deletes the app's data. Gives back its serial number, how to stop it, and how to
 * wait until it's on.
 */
export async function startPhone({ device, avd }) {
  if (device) {
    const isEmulator = (await adb(["-s", device, "shell", "getprop", "ro.boot.qemu"], { mayFail: true })).trim() === "1";
    if (!isEmulator) throw new Problem(`${device} isn't a running emulator. The check deletes the app's data, so it never uses a phone.`);
    return { serial: device, stop: () => putBack(device), isOn: async () => {} };
  }
  const name = await chooseAvd(avd);
  const port = await freePort(5580, 2);
  const serial = `emulator-${port}`;
  const saved = path.join(process.env.ANDROID_AVD_HOME ?? path.join(os.homedir(), ".android", "avd"), `${name}.avd`, "snapshots", "ready");
  const args = ["-avd", name, "-port", String(port), "-read-only", "-no-snapshot-save", "-no-window", "-no-audio", "-no-boot-anim"];
  const emulator = start("emulator", path.join(sdk(), "emulator", `emulator${exe}`), [...args, ...(existsSync(saved) ? ["-snapshot", "ready"] : [])]);
  const stop = async () => {
    const answer = await adb(["-s", serial, "emu", "kill"], { mayFail: true, timeout: 20_000 });
    for (let i = 0; i < 100 && answer.includes("OK") && emulator.exitCode === null && emulator.signalCode === null; i++) await sleep(100);
    await stopProgram(emulator);
  };
  const isOn = () =>
    until("Starting the emulator", 300, async () => {
      if (emulator.exitCode !== null) throw new Problem(`The emulator stopped: see ${logFile("emulator")}`);
      return (await adb(["-s", serial, "shell", "getprop", "sys.boot_completed"], { mayFail: true, timeout: 10_000 })).trim() === "1";
    }, 1000);
  return { serial, stop, isOn };
}

/** Gives the phone the time zone and the text size of the web's pages, and nothing over the app: no keyboard and no messages. */
async function prepare(serial, timeZone) {
  const commands = [
    "input keyevent KEYCODE_WAKEUP",
    "wm dismiss-keyguard",
    "svc power stayon true",
    ...["window_animation_scale", "transition_animation_scale", "animator_duration_scale", "auto_time", "auto_time_zone", "heads_up_notifications_enabled"].map((name) => `settings put global ${name} 0`),
    // On CI the home screen is often too slow, and Android says so over the app (ci_emulator_tests.sh). This closes
    // such a message that's there already, and has Android close the slow app instead of asking.
    "settings put global hide_error_dialogs 1",
    "am broadcast -a android.intent.action.CLOSE_SYSTEM_DIALOGS",
    "settings put system font_scale 1.0",
    "settings put system accelerometer_rotation 0",
    "settings put system user_rotation 0",
    `cmd alarm set-timezone ${timeZone}`,
    "cmd overlay enable-exclusive --category com.android.internal.systemui.navbar.gestural",
    `ime enable ${NO_KEYBOARD}`,
    `ime set ${NO_KEYBOARD}`,
  ];
  await adb(["-s", serial, "shell", commands.join("; ")]);
}

/** Leaves an emulator that was there before with its own size, clock and keyboard, and light, as emulators start. */
async function putBack(serial) {
  const commands = [
    "wm size reset",
    "wm density reset",
    "ime reset",
    "cmd uimode night no",
    ...["auto_time", "auto_time_zone", "heads_up_notifications_enabled"].map((name) => `settings put global ${name} 1`),
    "settings delete global hide_error_dialogs",
  ];
  await adb(["-s", serial, "shell", commands.join("; ")], { mayFail: true });
}

/** Installs the app and its emulator tests. */
export async function installApp(serial) {
  const apk = (...parts) => path.join(root, "app", "build", "outputs", "apk", ...parts);
  for (const file of [apk("debug", "app-debug.apk"), apk("androidTest", "debug", "app-debug-androidTest.apk")]) {
    await adb(["-s", serial, "install", "-r", "-t", file], { timeout: 300_000 });
  }
}

/**
 * Takes the app's pictures into `folder`: each state in each theme in an app without any data, which signs in as
 * that state's person after `reset` has put back what the pictures before it changed. Gives back what went wrong,
 * by picture.
 */
export async function takeAppPictures(serial, sessions, goals, pictures, folder, reset) {
  mkdirSync(folder, { recursive: true });
  await prepare(serial, sessions.timeZone);
  const sounds = path.join(work, "sounds");
  mkdirSync(sounds, { recursive: true });
  for (const { id, seconds } of sessions.sounds.recordings) writeFileSync(path.join(sounds, id), silence(seconds));
  await adb(["-s", serial, "shell", `rm -rf ${SOUNDS}`]);
  await adb(["-s", serial, "push", sounds, SOUNDS]);
  const groups = Map.groupBy(pictures, ({ state, theme }) => `${state}, ${theme}`);
  const problems = {};
  for (const [group, all] of groups) {
    const { state, theme } = all[0];
    // The app follows the phone's theme, as the web's pages follow the browser's: a page that shows the choice has "System" on both.
    const night = `cmd uimode night ${theme === "dark" ? "yes" : "no"}`;
    await adb(["-s", serial, "shell", `${night}; pm clear ${APP} && pm grant ${APP} android.permission.POST_NOTIFICATIONS; pm grant ${APP} android.permission.RECORD_AUDIO`]);
    // Only now: until it was cleared, the app could still send what the pictures before changed.
    await reset();
    const plan = {
      now: Date.parse(sessions.now),
      width: WIDTH * DENSITY,
      height: HEIGHT * DENSITY,
      dpi: 160 * DENSITY,
      cookie: sessions.cookies.session,
      session: state === "signed-out" ? "" : sessions.sessions[state],
      hasData: state === "full",
      goals: state === "full" ? goals : [],
      sounds: state === "full" ? sessions.sounds.recordings.map(({ id }) => ({ id, file: `${SOUNDS}/${id}` })) : [],
      pictures: [...all].sort((a, b) => Boolean(a.last) - Boolean(b.last)).map(({ file, app }) => ({ name: file, screen: app.screen, steps: app.steps ?? [] })),
    };
    const planFile = path.join(work, "plan.json");
    writeFileSync(planFile, JSON.stringify(plan));
    await adb(["-s", serial, "push", planFile, PLAN]);
    const test = ["am", "instrument", "-w", "-e", "class", `${APP}.SideBySideTest`, "-e", "sideBySide", PLAN, `${APP}.test/androidx.test.runner.AndroidJUnitRunner`];
    const words = await adb(["-s", serial, "shell", ...test], { timeout: 600_000, mayFail: true });
    writeFileSync(logFile(`app-${state}-${theme}`), words);
    await adb(["-s", serial, "pull", `${PICTURES}/.`, folder], { mayFail: true });
    const found = path.join(folder, "problems.json");
    if (!words.includes("OK (1 test)") || !existsSync(found)) {
      throw new Problem(`The app's pictures stopped (${group}).\n${words.trim().split(/\r?\n/).slice(0, 25).join("\n")}\nAll of it: ${logFile(`app-${state}-${theme}`)}`);
    }
    const wrong = JSON.parse(readFileSync(found, "utf8"));
    Object.assign(problems, wrong);
    say(`The app's pages, ${group}: ${all.length - Object.keys(wrong).length} of ${all.length} pictures`);
  }
  return problems;
}
