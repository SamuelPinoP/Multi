/** Which pages the side-by-side check opens (pages.json), and how much of each may differ (limits.json). */
import { readFileSync, writeFileSync } from "node:fs";
import path from "node:path";
import { here, Problem } from "./tools.mjs";

export const STATES = ["full", "empty", "signed-out"];
export const THEMES = ["light", "dark"];

/** How far a page may be from its number, in percentage points: two computers don't draw the same letters. */
export const SLACK = 0.5;

const limitsFile = path.join(here, "limits.json");

export const readPages = () => JSON.parse(readFileSync(path.join(here, "pages.json"), "utf8"));
export const readLimits = () => JSON.parse(readFileSync(limitsFile, "utf8"));

/** Every picture that the `pages` ask for: each page in its states and in both themes, or only those that are asked for. */
export function picturesOf(pages, { only, state, theme } = {}) {
  const check = (asked, known, what) => {
    const unknown = asked?.filter((name) => !known.includes(name));
    if (unknown?.length) throw new Problem(`There's no ${what} "${unknown.join(", ")}". There are: ${known.join(", ")}`);
  };
  check(only, pages.map(({ id }) => id), "page");
  check(state, STATES, "state");
  check(theme, THEMES, "theme");
  return pages
    .filter(({ id }) => !only || only.includes(id))
    .flatMap((page) =>
      page.states
        .filter((name) => !state || state.includes(name))
        .flatMap((name) => THEMES.filter((which) => !theme || theme.includes(which)).map((which) => ({ ...page, state: name, theme: which, file: `${page.id}-${name}-${which}` }))),
    );
}

/** The number of a page in one state and theme, or undefined when it has none yet. */
export const limitOf = (limits, { id, state, theme }) => limits[id]?.[state]?.[theme];

/** What a page's `share` says next to its `limit`. */
export function judge(share, limit) {
  if (limit === undefined) return "new";
  if (share > limit + SLACK) return "worse";
  return share < limit - SLACK ? "better" : "same";
}

/** What makes the check fail. */
export const isBad = ({ verdict }) => ["worse", "new", "failed"].includes(verdict);

/**
 * The limits with the numbers that `results` measured in place of the old ones, in the order of `pages`, each
 * page with the commit of AI Multi that it was measured with. What this run didn't measure keeps its number,
 * unless the page, or that state of it, is gone.
 */
export function accept(limits, pages, results, aiMulti) {
  const measured = new Map(results.filter(({ share }) => share !== undefined).map(({ file, share }) => [file, Math.round(share * 10) / 10]));
  const accepted = {};
  for (const picture of picturesOf(pages)) {
    if (picture.web.missing || picture.app.missing) continue;
    const { id, state, theme, file } = picture;
    const number = measured.get(file) ?? limitOf(limits, picture);
    if (number === undefined) continue;
    accepted[id] ??= { aiMulti: limits[id]?.aiMulti };
    (accepted[id][state] ??= {})[theme] = number;
    if (measured.has(file)) accepted[id].aiMulti = aiMulti;
  }
  return accepted;
}

/** limits.json with each page on a line of its own, so that two pull requests about two pages don't meet. */
export function limitsText(limits) {
  const spaced = (value) => JSON.stringify(value).replace(/([:,{])/g, "$1 ").replace(/}/g, " }");
  return `{\n${Object.entries(limits).map(([id, page]) => `  ${JSON.stringify(id)}: ${spaced(page)}`).join(",\n")}\n}\n`;
}

export const writeLimits = (limits) => writeFileSync(limitsFile, limitsText(limits));
