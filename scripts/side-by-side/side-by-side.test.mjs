/** Checks the side-by-side check itself (#896), without an emulator or AI Multi's pages: node --test scripts/side-by-side/side-by-side.test.mjs */
import assert from "node:assert/strict";
import { existsSync, mkdtempSync, readFileSync, rmSync } from "node:fs";
import http from "node:http";
import os from "node:os";
import path from "node:path";
import { test } from "node:test";
import { crc32, deflateSync } from "node:zlib";
import { copy } from "./ai-multi.mjs";
import { compare, readPng, writePng } from "./compare.mjs";
import { accept, isBad, judge, limitOf, limitsText, picturesOf, readLimits, readPages, STATES } from "./limits.mjs";
import { news, table } from "./report.mjs";
import { takeWebPictures } from "./web.mjs";

const WHITE = [255, 255, 255];
const BLACK = [0, 0, 0];

/** A picture of 40 by 40 pixels, white but for the rectangles [x, y, width, height, color]. */
function picture(rectangles = [], background = WHITE) {
  const size = 40;
  const pixels = Buffer.alloc(size * size * 3);
  for (let i = 0; i < size * size; i++) pixels.set(background, i * 3);
  for (const [left, top, width, height, color] of rectangles) {
    for (let y = top; y < top + height; y++) for (let x = left; x < left + width; x++) pixels.set(color, (y * size + x) * 3);
  }
  return { width: size, height: size, pixels };
}

const share = (web, app) => compare(web, app).share;
/** Percent of the picture that so many pixels are. */
const percent = (count) => (100 * count) / 1600;

test("two pictures that are the same don't differ", () => {
  assert.equal(share(picture([[5, 5, 10, 10, BLACK]]), picture([[5, 5, 10, 10, BLACK]])), 0);
});

test("a letter's edge in another shade, or one pixel further, is the same letter", () => {
  const web = picture([[10, 10, 6, 20, BLACK]]);
  const softerEdge = picture([[10, 10, 6, 20, BLACK], [16, 10, 1, 20, [140, 140, 140]]]);
  assert.equal(share(web, softerEdge), 0);
  assert.equal(share(web, picture([[11, 10, 6, 20, BLACK]])), 0);
});

test("what only one of the two has counts, whichever it is", () => {
  const line = picture([[0, 20, 40, 2, [220, 220, 220]]]);
  assert.equal(share(line, picture()), percent(80));
  assert.equal(share(picture(), line), percent(80));
});

test("what's in another place counts in both places", () => {
  assert.equal(share(picture([[4, 4, 8, 8, BLACK]]), picture([[20, 20, 8, 8, BLACK]])), percent(128));
});

test("another color counts, however close it is, unless it's only rounding", () => {
  assert.equal(share(picture([], [246, 248, 247]), picture([], [254, 254, 254])), 100);
  assert.equal(share(picture([], [246, 248, 247]), picture([], [247, 249, 247])), 0);
});

test("the differences are red, and the rest is not", () => {
  const { picture: shown } = compare(picture([[0, 0, 10, 10, BLACK]]), picture());
  const at = (x, y) => [...shown.pixels.subarray((y * 40 + x) * 3, (y * 40 + x) * 3 + 3)];
  const [red, green, blue] = at(3, 3);
  assert.ok(red > green + 100 && red > blue + 100, `${[red, green, blue]}`);
  const [r, g, b] = at(30, 30);
  assert.ok(r === g && g === b, `${[r, g, b]}`);
});

test("pictures of two sizes can't be compared", () => {
  assert.throws(() => compare(picture(), { width: 20, height: 80, pixels: Buffer.alloc(4800) }), /40 by 40 pixels, and the app's 20 by 80/);
});

/** A PNG whose rows use the filters 0 to 4 in turn, as Chromium's and Android's do, from RGB or RGBA samples. */
function filteredPng({ width, height, pixels }, samples) {
  const line = width * samples;
  const row = (y) => {
    const bytes = Buffer.alloc(line, 255);
    for (let x = 0; x < width; x++) for (let c = 0; c < 3; c++) bytes[x * samples + c] = pixels[(y * width + x) * 3 + c];
    return bytes;
  };
  const rows = [];
  for (let y = 0; y < height; y++) {
    const [now, above] = [row(y), y > 0 ? row(y - 1) : Buffer.alloc(line)];
    const filter = y % 5;
    const guess = (i) => {
      const [left, up, corner] = [i < samples ? 0 : now[i - samples], above[i], i < samples ? 0 : above[i - samples]];
      if (filter < 4) return [0, left, up, (left + up) >> 1][filter];
      const away = [left, up, corner].map((value) => Math.abs(left + up - corner - value));
      return [left, up, corner][away.indexOf(Math.min(...away))];
    };
    rows.push(Buffer.from([filter]), now.map((value, i) => value - guess(i)));
  }
  const chunk = (type, data) => {
    const body = Buffer.concat([Buffer.from(type), data]);
    const [length, check] = [Buffer.alloc(4), Buffer.alloc(4)];
    length.writeUInt32BE(data.length);
    check.writeUInt32BE(crc32(body));
    return Buffer.concat([length, body, check]);
  };
  const header = Buffer.alloc(13);
  header.writeUInt32BE(width, 0);
  header.writeUInt32BE(height, 4);
  header.set([8, samples === 4 ? 6 : 2], 8);
  return Buffer.concat([Buffer.from("\x89PNG\r\n\x1a\n", "latin1"), chunk("IHDR", header), chunk("IDAT", deflateSync(Buffer.concat(rows))), chunk("IEND", Buffer.alloc(0))]);
}

test("a PNG's pixels are read whichever way its rows are kept", () => {
  const original = picture();
  original.pixels.forEach((_, i) => (original.pixels[i] = (i * 37 + (i >> 5) * 11) % 256));
  for (const samples of [3, 4]) assert.deepEqual(readPng(filteredPng(original, samples)), original);
  assert.deepEqual(readPng(writePng(original)), original);
  assert.throws(() => readPng(Buffer.from("GIF89a, not a PNG")), /Not a PNG/);
});

test("a page is judged by its number, with a little room for what another computer draws", () => {
  assert.equal(judge(20.4, 20), "same");
  assert.equal(judge(20.6, 20), "worse");
  assert.equal(judge(19.4, 20), "better");
  assert.equal(judge(0, undefined), "new");
  assert.deepEqual(["same", "better", "missing", "worse", "new", "failed"].filter((verdict) => isBad({ verdict })), ["worse", "new", "failed"]);
});

const page = (id, more = {}) => ({ id, name: id, states: ["full"], web: { path: "/" }, app: { screen: id }, ...more });

test("--accept keeps the numbers that weren't measured, and drops those of pages that are gone", () => {
  const pages = [page("home"), page("tasks"), page("notes"), page("boards", { app: { missing: "https://github.com/SamuelPinoP/Multi/issues/947" } })];
  const limits = {
    notes: { aiMulti: "old", full: { light: 5, dark: 5 } },
    tasks: { aiMulti: "old", full: { light: 9, dark: 8 } },
    boards: { aiMulti: "old", full: { light: 1 } },
    gone: { aiMulti: "old", full: { light: 2 } },
  };
  const accepted = accept(limits, pages, [{ file: "home-full-light", share: 12.345 }, { file: "tasks-full-dark", share: 7 }, { file: "home-full-dark" }], "new");
  assert.deepEqual(accepted, {
    home: { aiMulti: "new", full: { light: 12.3 } },
    tasks: { aiMulti: "new", full: { light: 9, dark: 7 } },
    notes: { aiMulti: "old", full: { light: 5, dark: 5 } },
  });
  assert.deepEqual(JSON.parse(limitsText(accepted)), accepted);
  assert.equal(limitsText(accepted).split("\n")[1], '  "home": { "aiMulti": "new", "full": { "light": 12.3 } },');
});

test("only the pages that are asked for, and a clear answer when one doesn't exist", () => {
  const pages = [page("home", { states: ["full", "empty"] }), page("tasks")];
  assert.deepEqual(picturesOf(pages).map(({ file }) => file), ["home-full-light", "home-full-dark", "home-empty-light", "home-empty-dark", "tasks-full-light", "tasks-full-dark"]);
  assert.deepEqual(picturesOf(pages, { only: ["home"], state: ["empty"], theme: ["dark"] }).map(({ file }) => file), ["home-empty-dark"]);
  assert.throws(() => picturesOf(pages, { only: ["hme"] }), /There's no page "hme"\. There are: home, tasks/);
});

test("the table and the news say what each page's numbers mean", () => {
  const pages = [page("home"), page("boards", { app: { missing: "https://github.com/SamuelPinoP/Multi/issues/947" } })];
  const limits = { home: { full: { light: 10, dark: 10 } } };
  const result = (id, theme, more) => ({ id, state: "full", theme, file: `${id}-full-${theme}`, ...more });
  const results = [
    result("home", "light", { share: 12, verdict: "worse" }),
    result("home", "dark", { verdict: "failed", problems: { app: "New task is not there" } }),
    result("boards", "light", { verdict: "missing" }),
    result("boards", "dark", { verdict: "missing" }),
  ];
  assert.equal(
    table(pages, results, limits),
    [
      "| Page | | Differs in light | in dark |",
      "| --- | --- | --- | --- |",
      "| home | with made-up data | ❌ 12.0 %, was 10.0 % | ❌ couldn't be opened |",
      "| boards ([Multi#947](https://github.com/SamuelPinoP/Multi/issues/947)) | with made-up data | missing | missing |",
    ].join("\n"),
  );
  assert.deepEqual(news(pages, results, limits), [
    "Couldn't be opened: home (with made-up data, dark): app: New task is not there",
    "Further apart than allowed: home (with made-up data, light): 12.0 % differ, 10.0 % allowed",
  ]);
});

test("pages.json: every page has a name of its own, and something to open or an issue", () => {
  const pages = readPages();
  assert.equal(new Set(pages.map(({ id }) => id)).size, pages.length);
  for (const { id, name, states, web, app } of pages) {
    assert.match(id, /^[a-z-]+$/);
    assert.ok(name && states.length > 0 && states.every((state) => STATES.includes(state)), id);
    assert.ok(web.missing || web.path?.startsWith("/"), `${id}: the web's path`);
    assert.ok(app.missing || app.screen, `${id}: the app's screen`);
    assert.ok(!(web.missing && app.missing), `${id} is in neither app`);
    for (const side of [web, app]) {
      if (side.missing) assert.match(side.missing, /^https:\/\/github\.com\/SamuelPinoP\/[\w-]+\/issues\/\d+$/, id);
      for (const step of side.steps ?? []) assert.ok(["tap", "type", "wait", "scroll", "message"].includes(Object.keys(step).join()), `${id}: ${JSON.stringify(step)}`);
    }
  }
});

test("limits.json: a number for each page that both apps have, and for no other", () => {
  const [pages, limits] = [readPages(), readLimits()];
  const wanted = picturesOf(pages).filter(({ web, app }) => !web.missing && !app.missing);
  assert.deepEqual(wanted.filter((picture) => limitOf(limits, picture) === undefined).map(({ file }) => file), [], "Pages without a number: run the check with --accept");
  assert.deepEqual(accept(limits, pages, [], "none"), limits, "limits.json has a number too many, or isn't in the order of pages.json");
});

/** Ways for a page to open another one when its button is tapped, as AI Multi's do. The page is white, and what it opens is green. */
const OPENS = {
  "with an answer that comes late": `button.onclick = async () => { await answer(); done(); }`,
  "that asks for more once it's there": `button.onclick = async () => { await answer(); await answer(); done(); }`,
  "a moment after the tap": `button.onclick = () => setTimeout(async () => { await answer(); done(); }, 200)`,
  // Bit by bit, as React does, so the page before stays there to be photographed.
  "that takes long to draw": `button.onclick = async () => {
    await answer();
    const until = performance.now() + 1500;
    const { port1, port2 } = new MessageChannel();
    port1.onmessage = () => {
      for (const pause = performance.now() + 5; performance.now() < pause; );
      if (performance.now() < until) port2.postMessage(0);
      else done();
    };
    port2.postMessage(0);
  }`,
  "that loads whole": `button.onclick = () => { location.href = "/whole"; }`,
};

/** The browser is AI Multi's, which comes with the first run of the check. On CI, side-by-side.yml has it. */
const noBrowser = !existsSync(path.join(copy, "node_modules", "playwright-core")) && "It needs a browser: node scripts/side-by-side/run.mjs --prepare";

/**
 * Takes a picture of a page for each of the `scripts`, which say what its button does, after its `steps`. Gives back
 * whether each one is green, and what the pages changed on the server.
 */
async function photograph(scripts, { steps = [{ tap: "Open" }], last = [] } = {}) {
  const page = (script) => `<!doctype html><meta charset="utf-8"><button>Open</button><script>
    const button = document.querySelector("button");
    const answer = () => fetch("/late");
    const done = () => { document.documentElement.style.background = "rgb(0, 128, 0)"; };
    ${script}
  </script>`;
  const changes = [];
  const server = http.createServer(({ url, method }, response) => {
    if (method !== "GET") changes.push(url);
    response.setHeader("Content-Type", "text/html");
    if (url === "/late") setTimeout(() => response.end(), 700);
    else if (url === "/whole") response.end(page("answer().then(done);"));
    else response.end(page(scripts[Number(url.slice(1))]));
  });
  await new Promise((resolve) => server.listen(0, "127.0.0.1", resolve));
  const folder = mkdtempSync(path.join(os.tmpdir(), "side-by-side-"));
  try {
    const sessions = { now: "2026-11-18T14:41:00Z", timeZone: "UTC", cookies: { session: "session", timeZone: "zone" }, sessions: { full: "nobody" } };
    const pictures = scripts.map((_, index) => ({ file: String(index), state: "full", theme: "light", last: last[index], web: { path: `/${index}`, steps } }));
    const problems = await takeWebPictures({ address: `http://127.0.0.1:${server.address().port}`, sessions }, pictures, folder, async () => {});
    assert.deepEqual(problems, {});
    const isGreen = scripts.map((_, index) => readPng(readFileSync(path.join(folder, `${index}.png`))).pixels.subarray(-3).join() === "0,128,0");
    return { isGreen, changes };
  } finally {
    server.closeAllConnections();
    server.close();
    rmSync(folder, { recursive: true, force: true });
  }
}

test("a picture shows the page that a step opens, never the one before it", { skip: noBrowser }, async () => {
  const { isGreen } = await photograph(Object.values(OPENS));
  assert.deepEqual(Object.keys(OPENS).filter((_, index) => !isGreen[index]), [], "Taken before the page was there");
});

test("a message is still there in its picture, though the page takes longer to load than it stays", { skip: noBrowser }, async () => {
  const message = `button.onclick = async () => {
    document.body.insertAdjacentHTML("beforeend", "<p>Saved</p>");
    done();
    const leaves = setTimeout(() => { document.documentElement.style.background = ""; }, 1500);
    document.querySelector("p").onmouseenter = () => clearTimeout(leaves);
    for (let i = 0; i < 3; i++) await answer();
  }`;
  assert.deepEqual((await photograph([message], { steps: [{ tap: "Open" }, { message: "Saved" }] })).isGreen, [true]);
});

test("only a page that comes last can change what the others show", { skip: noBrowser }, async () => {
  const change = `button.onclick = () => fetch("/change" + location.pathname, { method: "POST" })`;
  assert.deepEqual((await photograph([change, change], { last: [undefined, "It changes something."] })).changes, ["/change/1"]);
});
