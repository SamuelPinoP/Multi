#!/usr/bin/env node
/**
 * Puts every page of AI Multi's web app and of the Android app side by side, on the same made-up data, with
 * the differences in red (#896). CONTRIBUTING.md says what it needs, and how to add a page.
 *
 *   node scripts/side-by-side/run.mjs [options]
 */
import { mkdirSync, readFileSync, rmSync, writeFileSync } from "node:fs";
import path from "node:path";
import { parseArgs } from "node:util";
import { fillDatabase, prepareAiMulti, resetDatabase, startDatabase, startServer } from "./ai-multi.mjs";
import { compare, readPng, writePng } from "./compare.mjs";
import { accept, isBad, judge, limitOf, picturesOf, readLimits, readPages, writeLimits } from "./limits.mjs";
import { buildApp, installApp, startPhone, takeAppPictures } from "./phone.mjs";
import { drawPictures, news, table, writeIndex } from "./report.mjs";
import { freePort, here, Problem, root, say, stopPrograms, work } from "./tools.mjs";
import { takeWebPictures } from "./web.mjs";

const HELP = `Puts every page of AI Multi's web app and of the Android app side by side, with the differences in red.

  node scripts/side-by-side/run.mjs [options]

  --only home,tasks     only these pages (their id in pages.json)
  --state full          only in this state: full, empty or signed-out
  --theme dark          only in this theme: light or dark
  --accept              keep this run's numbers in limits.json as the new ones to stay within
  --ai-multi <which>    AI Multi's branch, whole commit id, or folder on this computer (default: main on GitHub)
  --device <serial>     an emulator that already runs, whose app data is deleted (default: starts its own)
  --avd <name>          the virtual phone to start (default: Multi_Test, or the first there is)
  --prepare             only install and build what a run needs
`;

const report = path.join(work, "report");
/** How to stop what this run started, last first. */
const stops = [];
let isStopping = false;

async function stopAll() {
  if (isStopping) return;
  isStopping = true;
  for (const stop of stops.reverse()) await stop().catch(() => {});
  await stopPrograms();
}

function readOptions() {
  const list = (text) => text?.split(",").map((part) => part.trim()).filter(Boolean);
  try {
    const { values } = parseArgs({
      options: {
        only: { type: "string" },
        state: { type: "string" },
        theme: { type: "string" },
        accept: { type: "boolean" },
        "ai-multi": { type: "string" },
        device: { type: "string" },
        avd: { type: "string" },
        prepare: { type: "boolean" },
        help: { type: "boolean", short: "h" },
      },
    });
    return { ...values, only: list(values.only), state: list(values.state), theme: list(values.theme) };
  } catch (error) {
    throw new Problem(`${error.message}\n\n${HELP}`);
  }
}

/** Takes both apps' pictures. Gives back AI Multi's commit, and what went wrong on each side, by picture. */
async function takePictures(options, pictures) {
  const port = await freePort(3000);
  const onTheWeb = pictures.filter(({ web }) => !web.missing);
  const inTheApp = pictures.filter(({ app }) => !app.missing);

  const web = async () => {
    const aiMulti = await prepareAiMulti(options["ai-multi"]);
    const database = await startDatabase();
    stops.push(database.stop);
    const sessions = await fillDatabase(database.url);
    const server = await startServer(database.url, port);
    stops.push(server.stop);
    say(`AI Multi ${aiMulti.commit.slice(0, 7)} runs at ${server.address}, on ${new Date(sessions.now).toUTCString()}`);
    const reset = () => resetDatabase(database.url);
    const problems = await takeWebPictures({ address: server.address, sessions }, onTheWeb, path.join(report, "web"), reset);
    return { aiMulti, sessions, reset, problems };
  };
  const app = async () => {
    if (inTheApp.length === 0) return undefined;
    const start = async () => {
      const phone = await startPhone(options);
      stops.push(phone.stop);
      await phone.isOn();
      say(`The emulator ${phone.serial} is on`);
      return phone.serial;
    };
    const [serial] = await Promise.all([start(), buildApp(port)]);
    await installApp(serial);
    say("The app is built and installed");
    return serial;
  };

  const [{ aiMulti, sessions, reset, problems }, serial] = await Promise.all([web(), app()]);
  const { goals } = JSON.parse(readFileSync(path.join(here, "made-up.json"), "utf8"));
  const appProblems = serial ? await takeAppPictures(serial, sessions, goals, inTheApp, path.join(report, "app"), reset) : {};
  return { aiMulti, problems: { web: problems, app: appProblems } };
}

/** Compares the two pictures of a page, and says how that is next to its number. */
function look(picture, problems, limits) {
  const { id, state, theme, file, web, app } = picture;
  const result = { id, state, theme, file };
  const own = Object.fromEntries(Object.entries(problems).flatMap(([side, all]) => (all[file] ? [[side, all[file]]] : [])));
  if (Object.keys(own).length > 0) return { ...result, verdict: "failed", problems: own };
  if (web.missing || app.missing) return { ...result, verdict: "missing" };
  const [webPicture, appPicture] = ["web", "app"].map((side) => readPng(readFileSync(path.join(report, side, `${file}.png`))));
  const { share, picture: differences } = compare(webPicture, appPicture);
  writeFileSync(path.join(report, "differences", `${file}.png`), writePng(differences));
  return { ...result, share, verdict: judge(share, limitOf(limits, picture)) };
}

async function main() {
  const options = readOptions();
  if (options.help) return console.log(HELP);
  if (options.prepare) {
    await Promise.all([prepareAiMulti(options["ai-multi"]), buildApp(await freePort(3000))]);
    return say("Ready for a run");
  }
  const pages = readPages();
  const limits = readLimits();
  const pictures = picturesOf(pages, options);
  rmSync(report, { recursive: true, force: true });
  mkdirSync(path.join(report, "differences"), { recursive: true });

  const { aiMulti, problems } = await takePictures(options, pictures);
  await stopAll();
  const results = pictures.map((picture) => look(picture, problems, limits));
  await drawPictures(report, pages, results, limits);
  const about = `AI Multi ${aiMulti.commit.slice(0, 7)} of ${aiMulti.date}.`;
  writeIndex(report, pages, results, limits, about);
  writeFileSync(path.join(report, "summary.md"), `${table(pages, results, limits)}\n\n${about}\n`);
  writeFileSync(path.join(report, "results.json"), JSON.stringify({ aiMulti, results }, null, 2));
  say(`${results.length} pictures side by side: ${path.join(report, "index.html")}`);

  const lines = news(pages, results, limits);
  if (lines.length > 0) console.log(`\n${lines.join("\n")}\n`);
  if (options.accept) {
    writeLimits(accept(limits, pages, results, aiMulti.commit));
    say(`The new numbers are in ${path.relative(root, path.join(here, "limits.json"))}`);
  }
  const bad = results.filter((result) => (options.accept ? result.verdict === "failed" : isBad(result)));
  if (bad.length === 0) return say("No page is further apart than its number allows.");
  const older = new Set(bad.filter(({ verdict }) => verdict === "worse").map(({ id }) => limits[id].aiMulti).filter((commit) => commit !== aiMulti.commit));
  if (older.size > 0) {
    console.log(`AI Multi changed since these numbers were measured. To see whether it was the web or the app that moved, run them again with --ai-multi ${[...older].join(" or ")}\n`);
  }
  say(`${bad.length} ${bad.length === 1 ? "picture needs" : "pictures need"} a look.`);
  process.exitCode = 1;
}

for (const signal of ["SIGINT", "SIGTERM"]) {
  process.on(signal, async () => {
    await stopAll();
    process.exit(130);
  });
}

try {
  await main();
} catch (error) {
  console.error(error instanceof Problem ? `\n${error.message}` : error);
  process.exitCode = 2;
}
await stopAll();
// At once, because after a problem on one side the other one would go on.
process.exit();
