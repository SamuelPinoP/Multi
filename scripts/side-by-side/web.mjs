/** The web's half of the side-by-side check (#896): opens AI Multi's pages in Chromium at phone size and takes their pictures. */
import { mkdirSync } from "node:fs";
import { createRequire } from "node:module";
import path from "node:path";
import { copy } from "./ai-multi.mjs";
import { DENSITY, HEIGHT, WIDTH } from "./size.mjs";
import { silence } from "./sound.mjs";
import { say } from "./tools.mjs";

/** How many pages load at once. */
const AT_ONCE = 6;
/** How long a page or a step may take, also on a busy PC. */
const TIMEOUT_MS = 30_000;
/** How long a page must ask the server for nothing to count as complete. Its own pauses are shorter, such as Search's after a letter. */
const QUIET_MS = 500;

/**
 * Opens Chromium with AI Multi's own Playwright, so this check has no packages of its own. On Linux it would round
 * the width of each letter to whole pixels, and lines would break at other words than on a phone or a PC.
 */
export const openChromium = () =>
  createRequire(path.join(copy, "package.json"))("playwright-core").chromium.launch({ args: ["--font-render-hinting=none"] });

/** What is called `name` exactly or, when nothing is, what has it in its name. */
async function named(page, name) {
  const called = (exact) =>
    ["button", "link", "menuitem", "tab", "textbox"].map((role) => page.getByRole(role, { name, exact })).reduce((all, role) => all.or(role));
  await called(false).first().waitFor();
  const exact = called(true);
  return ((await exact.count()) > 0 ? exact : called(false)).first();
}

/** Does one step on the page, such as {"tap": "New task"}. The app's side knows the same ones (SideBySideTest.kt). */
async function take(page, step) {
  const [[what, words]] = Object.entries(step);
  if (what === "tap") await (await named(page, words)).click();
  else if (what === "type") await page.keyboard.type(words);
  else if (what === "wait") await page.getByText(words).or(page.getByLabel(words)).first().waitFor();
  else if (what === "scroll") await page.evaluate(scrollLongest, words);
  // Its time stands still while the mouse is over it.
  else if (what === "message") await page.getByText(words, { exact: true }).hover();
  else throw new Error(`There's no step "${what}"`);
}

/** Scrolls what can scroll the furthest, the page itself or a part of it, by so many CSS pixels. */
function scrollLongest(distance) {
  const room = (part) => part.scrollHeight - part.clientHeight;
  const parts = [...document.querySelectorAll("*")].filter((part) => part === document.scrollingElement || /auto|scroll/.test(getComputedStyle(part).overflowY));
  parts.reduce((longest, part) => (room(part) > room(longest) ? part : longest), document.scrollingElement).scrollBy({ top: distance, behavior: "instant" });
}

/**
 * Follows what `page` asks the server for. Gives back a wait until all of it is there and drawn.
 *
 * Playwright's "networkidle" only tells that of a page that loads whole. A tap that opens another page of AI Multi asks
 * for what's new and puts it in the page that's there, which was idle long before: that wait is over at once, while the
 * page before still shows.
 */
function follow(page) {
  const underway = new Set();
  let changes = 0;
  page.on("request", (request) => {
    underway.add(request);
    changes++;
  });
  for (const ending of ["requestfinished", "requestfailed"]) {
    page.on(ending, (request) => {
      underway.delete(request);
      changes++;
    });
  }
  return async () => {
    const end = Date.now() + TIMEOUT_MS;
    for (;;) {
      const before = changes;
      await page.waitForTimeout(QUIET_MS);
      // On a busy PC the page may have an answer and still be drawing it. This is done once the page has nothing else to do, and fails when another page takes its place meanwhile.
      await page.evaluate(() => new Promise((resolve) => scheduler.postTask(resolve, { priority: "background" }))).catch(() => {});
      if (underway.size === 0 && changes === before) return;
      if (Date.now() > end) throw new Error(`Still loading after ${TIMEOUT_MS / 1000} seconds: ${[...underway].map((request) => request.url()).join(", ")}`);
    }
  };
}

/** Puts the sounds of the made-up recordings in the browser's own storage, where AI Multi's pages look for them (its device-files.ts). */
async function keepSounds(page, { person, recordings }) {
  const empty = "**/no-page";
  await page.route(empty, (route) => route.fulfill({ contentType: "text/html", body: "" }));
  await page.goto("/no-page");
  const sounds = recordings.map(({ id, seconds }) => ({ id, sound: silence(seconds).toString("base64") }));
  await page.evaluate(
    async ({ name, sounds }) => {
      const files = await Promise.all(sounds.map(async ({ id, sound }) => ({ id, blob: await (await fetch(`data:audio/wav;base64,${sound}`)).blob() })));
      await new Promise((resolve, reject) => {
        const request = indexedDB.open(name, 1);
        request.onerror = () => reject(request.error);
        request.onupgradeneeded = () => ["files", "removed"].forEach((store) => request.result.createObjectStore(store));
        request.onsuccess = () => {
          const saving = request.result.transaction("files", "readwrite");
          files.forEach(({ id, blob }) => saving.objectStore("files").put(blob, id));
          saving.onabort = () => reject(saving.error);
          saving.oncomplete = () => {
            request.result.close();
            resolve();
          };
        };
      });
    },
    { name: `ai-multi-files:${person}`, sounds },
  );
}

/** Opens the page of `picture` as its person, and takes its picture once nothing on it moves. */
async function takePicture(browser, { address, sessions }, picture, folder) {
  const context = await browser.newContext({
    baseURL: address,
    viewport: { width: WIDTH, height: HEIGHT },
    deviceScaleFactor: DENSITY,
    isMobile: true,
    hasTouch: true,
    locale: "en-US",
    timezoneId: sessions.timeZone,
    colorScheme: picture.theme,
    reducedMotion: "reduce",
    serviceWorkers: "block",
  });
  try {
    context.setDefaultTimeout(TIMEOUT_MS);
    const cookies = { [sessions.cookies.session]: sessions.sessions[picture.state], [sessions.cookies.timeZone]: encodeURIComponent(sessions.timeZone) };
    await context.addCookies(Object.entries(cookies).map(([name, value]) => ({ name, value, url: address, sameSite: "Lax" })));
    // Most pages only show what's there: nothing that they, or a wrong step, send may change the data for the others.
    if (!picture.last) await context.route("**/*", (route) => (["GET", "HEAD"].includes(route.request().method()) ? route.fallback() : route.abort()));
    const page = await context.newPage();
    await page.clock.setFixedTime(new Date(sessions.now));
    if (picture.sounds) await keepSounds(page, sessions.sounds);
    const complete = follow(page);

    await page.goto(picture.web.path);
    await complete();
    const steps = picture.web.steps ?? [];
    for (const [index, step] of steps.entries()) {
      await take(page, step);
      // A message would leave while the rest of the page still loads, unless the next step holds it.
      if (!steps[index + 1]?.message) await complete();
    }
    // Its contact address belongs to a real person.
    await page.locator('a[href^="mailto:"]').evaluateAll((links) => links.forEach((link) => (link.textContent = "someone@example.test")));
    await page.evaluate(() => document.fonts.ready);
    await stillPicture(page, path.join(folder, `${picture.file}.png`));
  } finally {
    await context.close();
  }
}

/** Takes the picture once two in a row are the same. */
async function stillPicture(page, file) {
  const options = { animations: "disabled", caret: "hide" };
  let last = await page.screenshot(options);
  for (let i = 0; i < 20; i++) {
    await page.waitForTimeout(150);
    const next = await page.screenshot({ ...options, path: file });
    if (next.equals(last)) return;
    last = next;
  }
}

/**
 * Takes the web's pictures into `folder`, several at once. Those of the pages that change what others show
 * come last, one by one, after `reset` has put that back. Gives back what went wrong, by picture.
 */
export async function takeWebPictures(server, pictures, folder, reset) {
  mkdirSync(folder, { recursive: true });
  const problems = {};
  const browser = await openChromium();
  const tryPicture = async (picture) => {
    try {
      await takePicture(browser, server, picture, folder);
    } catch (error) {
      problems[picture.file] = error.message.replace(/\x1b\[\d+m/g, "").split("\n").slice(0, 4).join(" ").trim();
    }
  };
  try {
    const first = pictures.filter((picture) => !picture.last);
    await Promise.all(
      Array.from({ length: AT_ONCE }, async () => {
        for (let picture = first.shift(); picture; picture = first.shift()) await tryPicture(picture);
      }),
    );
    for (const picture of pictures.filter(({ last }) => last)) {
      await reset();
      await tryPicture(picture);
    }
  } finally {
    await browser.close();
  }
  say(`The web's pages: ${pictures.length - Object.keys(problems).length} of ${pictures.length} pictures`);
  return problems;
}
