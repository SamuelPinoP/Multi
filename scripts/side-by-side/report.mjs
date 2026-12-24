/** What a run of the side-by-side check (#896) leaves to look at: a picture for each page, a web page with all of them, and a table. */
import { mkdirSync, writeFileSync } from "node:fs";
import path from "node:path";
import { pathToFileURL } from "node:url";
import { isBad, limitOf } from "./limits.mjs";
import { HEIGHT, WIDTH } from "./size.mjs";
import { openChromium } from "./web.mjs";

const AT_ONCE = 6;

const STATE_NAMES = { full: "with made-up data", empty: "empty", "signed-out": "not signed in" };

const VERDICTS = {
  same: "As close as before",
  better: "Closer than before",
  worse: "Further apart than allowed",
  new: "Has no number yet",
  missing: "Missing",
  failed: "Couldn't be opened",
};

const percent = (share) => `${share.toFixed(1)} %`;
const html = (text) => String(text).replace(/[&<>"]/g, (c) => ({ "&": "&amp;", "<": "&lt;", ">": "&gt;", '"': "&quot;" })[c]);
/** "Multi#946" for an issue's address. */
const issueName = (address) => address.replace(/^https:\/\/github\.com\/[^/]+\/([^/]+)\/issues\/(\d+)$/, "$1#$2");

const where = ({ state, theme }) => `${STATE_NAMES[state]}, ${theme}`;

/** One column of a page's picture: the app's picture, or in its place why there is none. */
function column(title, folder, result, { missing, problem }, whose) {
  const picture = `<img src="${folder}/${result.file}.png">`;
  const words = missing ? `<p><b>Missing</b><br>${whose} doesn't have this page yet:<br>${html(issueName(missing))}</p>` : `<p><b>Couldn't be opened</b><br>${html(problem)}</p>`;
  return `<figure><figcaption>${title}</figcaption>${missing || problem ? `<div>${words}</div>` : picture}</figure>`;
}

const cardStyle = `
  * { box-sizing: border-box; margin: 0; }
  body { width: ${3 * WIDTH + 2 * 20 + 2 * 24}px; padding: 20px 24px 24px; background: #e6e8eb; color: #16181d; font: 15px/1.4 "Segoe UI", Roboto, "Noto Sans", sans-serif; }
  h1 { font-size: 20px; line-height: 28px; margin-bottom: 12px; }
  h1 span { font-weight: 400; color: #50565f; }
  main { display: flex; gap: 20px; }
  figure { width: ${WIDTH}px; }
  figcaption { font-weight: 600; height: 28px; }
  figcaption span { font-weight: 400; color: #50565f; }
  img, figure div { display: block; width: ${WIDTH}px; height: ${HEIGHT}px; }
  figure div { display: flex; align-items: center; justify-content: center; text-align: center; padding: 40px; border: 2px dashed #9aa1ab; color: #50565f; overflow-wrap: anywhere; }`;

/** The page that is photographed as a page's one picture: the web, the app, and what differs. */
function card(page, result, limits) {
  const isCompared = result.share !== undefined;
  const limit = limitOf(limits, result);
  const number = isCompared ? `${percent(result.share)} differ${limit === undefined ? "" : ` <span>(${percent(limit)} allowed)</span>`}` : "Nothing to compare";
  const columns = [
    column("AI Multi on the web", "web", result, { missing: page.web.missing, problem: result.problems?.web }, "The web"),
    column("The Android app", "app", result, { missing: page.app.missing, problem: result.problems?.app }, "The app"),
    isCompared ? `<figure><figcaption>${number}</figcaption><img src="differences/${result.file}.png"></figure>` : `<figure><figcaption>${number}</figcaption><div></div></figure>`,
  ];
  return `<!doctype html><meta charset="utf-8"><style>${cardStyle}</style><h1>${html(page.name)} <span>· ${where(result)}</span></h1><main>${columns.join("")}</main>`;
}

/** Makes the one picture of each page, in the folder `pictures` of the `report`. */
export async function drawPictures(report, pages, results, limits) {
  mkdirSync(path.join(report, "pictures"), { recursive: true });
  const waiting = [...results];
  const browser = await openChromium();
  try {
    await Promise.all(
      Array.from({ length: AT_ONCE }, async (_, index) => {
        const tab = await browser.newPage({ viewport: { width: 3 * WIDTH + 2 * 20 + 2 * 24, height: 900 } });
        // On disk, next to the pictures, because a page from nowhere may not show files.
        const file = path.join(report, `card-${index}.html`);
        for (let result = waiting.shift(); result; result = waiting.shift()) {
          writeFileSync(file, card(pages.find(({ id }) => id === result.id), result, limits));
          await tab.goto(pathToFileURL(file).href);
          await tab.screenshot({ path: path.join(report, "pictures", `${result.file}.png`), fullPage: true });
        }
      }),
    );
  } finally {
    await browser.close();
  }
}

/** The table of a run, for GitHub's summary of a CI run and for a pull request. */
export function table(pages, results, limits) {
  const cell = (result) => {
    if (!result) return "";
    if (result.verdict === "missing") return "missing";
    if (result.verdict === "failed") return "❌ couldn't be opened";
    const limit = limitOf(limits, result);
    const mark = { worse: "❌ ", new: "❌ ", better: "✅ ", same: "" }[result.verdict];
    return `${mark}${percent(result.share)}${limit === undefined ? ", no number yet" : result.verdict === "same" ? "" : `, was ${percent(limit)}`}`;
  };
  const rows = pages.flatMap((page) =>
    page.states.flatMap((state) => {
      const of = (theme) => results.find((result) => result.id === page.id && result.state === state && result.theme === theme);
      if (!of("light") && !of("dark")) return [];
      const missing = page.app.missing ?? page.web.missing;
      return [`| ${page.name}${missing ? ` ([${issueName(missing)}](${missing}))` : ""} | ${STATE_NAMES[state]} | ${cell(of("light"))} | ${cell(of("dark"))} |`];
    }),
  );
  return ["| Page | | Differs in light | in dark |", "| --- | --- | --- | --- |", ...rows].join("\n");
}

/** One line for each picture that needs a look, worst first. */
export function news(pages, results, limits) {
  const order = ["failed", "worse", "new", "better"];
  return results
    .filter(({ verdict }) => order.includes(verdict))
    .sort((a, b) => order.indexOf(a.verdict) - order.indexOf(b.verdict))
    .map((result) => {
      const { name } = pages.find(({ id }) => id === result.id);
      const limit = limitOf(limits, result);
      const why = Object.entries(result.problems ?? {}).map(([side, problem]) => `${side}: ${problem}`).join("; ");
      const numbers = result.share === undefined ? why : `${percent(result.share)} differ${limit === undefined ? "" : `, ${percent(limit)} allowed`}`;
      return `${VERDICTS[result.verdict]}: ${name} (${where(result)}): ${numbers}`;
    });
}

/** The page with every picture. It needs nothing but the folder it is in. */
export function writeIndex(report, pages, results, limits, about) {
  const count = (verdicts) => results.filter(({ verdict }) => verdicts.includes(verdict)).length;
  const sections = pages.flatMap((page) => {
    const own = results.filter(({ id }) => id === page.id);
    if (own.length === 0) return [];
    const figures = own.map((result) => {
      const limit = limitOf(limits, result);
      const number = result.share === undefined ? "" : `${percent(result.share)} differ${limit === undefined ? "" : `, ${percent(limit)} allowed`} · `;
      return `<figure class="${isBad(result) ? "bad" : result.verdict}" data-state="${result.state}" data-theme="${result.theme}" data-verdict="${result.verdict}">
<figcaption><b>${where(result)}</b> ${number}${VERDICTS[result.verdict]}</figcaption>
<a href="pictures/${result.file}.png"><img loading="lazy" src="pictures/${result.file}.png" alt="${html(page.name)}, ${where(result)}: the web, the app and what differs"></a></figure>`;
    });
    const missing = page.app.missing ?? page.web.missing;
    return [`<section><h2>${html(page.name)}${missing ? ` <a href="${missing}">${html(issueName(missing))}</a>` : ""}</h2>${figures.join("")}</section>`];
  });
  const choices = (name, values) => `<label>${name} <select data-by="${name.toLowerCase()}"><option value="">all</option>${values.map(([value, label]) => `<option value="${value}">${label}</option>`).join("")}</select></label>`;
  writeFileSync(
    path.join(report, "index.html"),
    `<!doctype html><html lang="en"><meta charset="utf-8"><meta name="viewport" content="width=device-width"><title>AI Multi on the web and on Android, side by side</title>
<style>
  :root { color-scheme: light dark; --page: light-dark(#f4f5f7, #15171b); --card: light-dark(#fff, #1e2126); --ink: light-dark(#16181d, #eceef1); --muted: light-dark(#5a616b, #a3abb6); --line: light-dark(#d9dce1, #343941); --bad: light-dark(#b3121d, #ff8a8f); --good: light-dark(#0a6b45, #6bd6a4); }
  body { margin: 0; background: var(--page); color: var(--ink); font: 16px/1.5 system-ui, sans-serif; }
  header { position: sticky; top: 0; z-index: 1; background: var(--card); border-bottom: 1px solid var(--line); padding: 12px 24px; display: flex; flex-wrap: wrap; gap: 4px 24px; align-items: baseline; }
  h1 { font-size: 18px; margin: 0; } h2 { font-size: 18px; margin: 32px 0 8px; } h2 a { font-size: 14px; font-weight: 400; color: var(--muted); }
  header p { margin: 0; color: var(--muted); } main { padding: 0 24px 48px; max-width: 1324px; margin: auto; }
  figure { margin: 0 0 20px; } figcaption { color: var(--muted); padding: 4px 0; } figcaption b { color: var(--ink); font-weight: 600; }
  .bad figcaption { color: var(--bad); } .better figcaption { color: var(--good); }
  img { display: block; width: 100%; height: auto; border-radius: 8px; } [hidden] { display: none; }
</style>
<header><h1>AI Multi on the web and on Android, side by side</h1>
<p>${html(about)} ${results.length} pictures: ${count(["worse", "new", "failed"])} to fix, ${count(["better"])} closer than before, ${count(["same"])} as before, ${count(["missing"])} missing.</p>
${choices("State", Object.entries(STATE_NAMES))} ${choices("Theme", [["light", "light"], ["dark", "dark"]])} ${choices("Verdict", Object.entries(VERDICTS))}</header>
<main>${sections.join("\n")}</main>
<script>
  const choices = [...document.querySelectorAll("select")];
  const show = () => {
    for (const figure of document.querySelectorAll("figure")) figure.hidden = choices.some((choice) => choice.value && figure.dataset[choice.dataset.by] !== choice.value);
    for (const section of document.querySelectorAll("section")) section.hidden = !section.querySelector("figure:not([hidden])");
  };
  choices.forEach((choice) => choice.addEventListener("change", show));
  show();
</script></html>`,
  );
}
