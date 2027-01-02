/**
 * AI Multi on this computer, for the side-by-side check (#896): a copy of its code, a database of its
 * own with made-up data, and its production build, whose clock stands at the demo's "now".
 *
 * Nothing here reaches AI Multi's real site, its database or its Vercel previews: the copy comes from
 * GitHub (or a folder), and the server has the same switches as AI Multi's own browser tests, so it
 * sends no email and asks no AI model.
 */
import crypto from "node:crypto";
import { copyFileSync, existsSync, mkdirSync, readFileSync, readdirSync, rmSync, writeFileSync } from "node:fs";
import path from "node:path";
import { pathToFileURL } from "node:url";
import { freePort, here, isWindows, Problem, read, run, say, sleep, start, until, work } from "./tools.mjs";

const GITHUB = "https://github.com/SamuelPinoP/AI-Multi-Task-Management.git";

/** The copy of AI Multi. It stays between runs, so only what changed is installed and built again. */
export const copy = path.join(work, "ai-multi");
const doneFile = path.join(work, "ai-multi.json");
const databaseFolder = path.join(work, "database");
/** What's in the database before any page is opened. */
const filled = path.join(work, "filled.sql");
const seed = path.join(copy, "scripts", "side-by-side-seed.ts");

const cli = {
  next: path.join(copy, "node_modules", "next", "dist", "bin", "next"),
  prisma: path.join(copy, "node_modules", "prisma", "build", "index.js"),
  playwright: path.join(copy, "node_modules", "playwright", "cli.js"),
};

const git = (...args) => read("git", ["-C", copy, ...args]);

/** What the copy has done already, for which files. */
const readDone = () => (existsSync(doneFile) ? JSON.parse(readFileSync(doneFile, "utf8")) : {});
const writeDone = (done) => writeFileSync(doneFile, JSON.stringify(done));

/**
 * Gets AI Multi's code: its newest `main`, or what `wanted` names, a branch or commit on GitHub, or a
 * folder with a checkout of it, whose last commit counts. Gives back the commit.
 */
async function getCode(wanted) {
  const isFolder = Boolean(wanted) && existsSync(wanted);
  if (!existsSync(path.join(copy, ".git"))) {
    mkdirSync(copy, { recursive: true });
    await git("init", "--quiet");
    // Its files as they are in the repository, whatever this computer does with line endings.
    await git("config", "core.autocrlf", "false");
  }
  await git("fetch", "--quiet", "--depth", "1", isFolder ? path.resolve(wanted) : GITHUB, isFolder ? "HEAD" : wanted || "main");
  await git("checkout", "--quiet", "--force", "--detach", "FETCH_HEAD");
  return { commit: (await git("rev-parse", "HEAD")).trim(), date: (await git("log", "-1", "--format=%cs")).trim() };
}

/** Installs AI Multi's packages and builds it, unless the last run did so for the same code. */
export async function prepareAiMulti(wanted) {
  const code = await getCode(wanted);
  const lock = crypto.createHash("sha256").update(readFileSync(path.join(copy, "package-lock.json"))).digest("hex");
  let done = readDone();
  // The build and Prisma want an address, and connect to nothing.
  const env = { ...process.env, DATABASE_URL: "postgresql://nobody@127.0.0.1:1/none", NEXT_TELEMETRY_DISABLED: "1" };

  if (done.lock !== lock) {
    say("Installing AI Multi's packages");
    writeDone({});
    await run("npm", "npm", ["ci", "--no-audit", "--no-fund"], { cwd: copy, env, shell: isWindows });
    done = { lock };
    writeDone(done);
  }
  if (done.built !== code.commit) {
    say(`Building AI Multi ${code.commit.slice(0, 7)}`);
    writeDone({ lock });
    await run("prisma", process.execPath, [cli.prisma, "generate"], { cwd: copy, env });
    await run("next-build", process.execPath, [cli.next, "build"], { cwd: copy, env });
    writeDone({ lock, built: code.commit });
  }
  // The browser without its windows, which is all that pictures need. Nothing to do when it's there already.
  await run("chromium", process.execPath, [cli.playwright, "install", "--only-shell", "chromium"], { cwd: copy });
  return code;
}

/** The folder with PostgreSQL's programs: `POSTGRES_BIN`, the PATH, or where Windows and Linux put them. */
function postgresPrograms() {
  const program = isWindows ? "initdb.exe" : "initdb";
  const newestIn = (folder) =>
    existsSync(folder) ? readdirSync(folder).sort((a, b) => Number(b) - Number(a)).map((version) => path.join(folder, version, "bin")) : [];
  const folders = [
    process.env.POSTGRES_BIN,
    ...(process.env.PATH ?? "").split(path.delimiter),
    ...newestIn("C:\\Program Files\\PostgreSQL"),
    ...newestIn("/usr/lib/postgresql"),
    "/opt/homebrew/opt/postgresql/bin",
  ];
  const found = folders.find((folder) => folder && existsSync(path.join(folder, program)));
  if (!found) throw new Problem("PostgreSQL isn't on this computer. Install it, or name the folder with its initdb in POSTGRES_BIN.");
  return found;
}

/**
 * Starts a PostgreSQL of the check's own, on a free port and with an empty database, and never one that is
 * on this computer already. Only programs on this computer reach it, and it's deleted by the next run.
 */
export async function startDatabase() {
  const programs = postgresPrograms();
  const stop = () => read(path.join(programs, "pg_ctl"), ["stop", "-D", databaseFolder, "-m", "immediate"], { mayFail: true, timeout: 20_000 });
  if (existsSync(databaseFolder)) {
    // Left by a run that was cut off.
    if (existsSync(path.join(databaseFolder, "postmaster.pid"))) await stop();
    rmSync(databaseFolder, { recursive: true, force: true, maxRetries: 10, retryDelay: 200 });
  }
  await run("initdb", path.join(programs, "initdb"), ["-D", databaseFolder, "-U", "side", "-A", "trust", "-E", "UTF8", "--no-locale", "--no-sync"]);
  const port = await freePort(55896);
  const settings = ["listen_addresses=127.0.0.1", "unix_socket_directories=", "fsync=off", "synchronous_commit=off", "full_page_writes=off"];
  const server = start("database", path.join(programs, "postgres"), ["-D", databaseFolder, "-p", String(port), ...settings.flatMap((setting) => ["-c", setting])]);
  await until("Starting PostgreSQL", 30, async () => {
    if (server.exitCode !== null) throw new Problem(`PostgreSQL stopped: see ${path.join(work, "logs", "database.log")}`);
    return (await read(path.join(programs, "pg_isready"), ["-h", "127.0.0.1", "-p", String(port)], { mayFail: true })).includes("accepting");
  });
  return { url: `postgresql://side@127.0.0.1:${port}/postgres?schema=public`, stop };
}

/** The same switches as AI Multi's own screenshots, plus the Android app's sign-in and API. */
function serverEnv(databaseUrl) {
  return {
    ...process.env,
    DATABASE_URL: databaseUrl,
    DATABASE_URL_UNPOOLED: "",
    PREVIEW_DATABASE_URL: "",
    VERCEL_ENV: "",
    TZ: "UTC",
    NEXT_TELEMETRY_DISABLED: "1",
    APP_BASE_URL: "",
    ADMIN_EMAILS: "",
    EMAIL_PROVIDER: "disabled",
    AI_PROVIDER: "fake",
    GEMINI_API_KEY: "",
    GITHUB_TOKEN: "",
    GOOGLE_CLIENT_ID: "",
    GOOGLE_CLIENT_SECRET: "",
    GUEST_LOGIN_ENABLED: "true",
    SIGNUP_ENABLED: "true",
    MCP_ENABLED: "true",
    MOBILE_APP_ENABLED: "true",
    // Signs the tokens of this run only.
    MCP_TOKEN_SECRET: crypto.randomBytes(32).toString("hex"),
    PROJECT_CHAT_DEFAULT_STORAGE_PROVIDER: "local",
    PROJECT_CHAT_STORAGE_PROVIDER: "",
    PROJECT_CHAT_VIDEO_STORAGE_PROVIDER: "local",
  };
}

/** Runs one of PostgreSQL's own programs on the database. Only Prisma knows the `schema` in its address. */
const postgres = (program, databaseUrl, args) => run(program, path.join(postgresPrograms(), program), ["--dbname", databaseUrl.split("?")[0], ...args]);

/** Puts AI Multi's tables and the made-up data in the empty database. Gives back what seed.ts says about them. */
export async function fillDatabase(databaseUrl) {
  const env = serverEnv(databaseUrl);
  await run("migrate", process.execPath, [cli.prisma, "migrate", "deploy"], { cwd: copy, env });
  copyFileSync(path.join(here, "seed.ts"), seed);
  const sessions = path.join(work, "sessions.json");
  await run("seed", process.execPath, ["--import", "tsx", seed, path.join(here, "made-up.json"), sessions], { cwd: copy, env });
  await postgres("pg_dump", databaseUrl, ["--data-only", "--disable-triggers", "--file", filled]);
  return JSON.parse(readFileSync(sessions, "utf8"));
}

/** Puts back all that the pages changed since then, such as which messages are read and which tasks are done. */
export function resetDatabase(databaseUrl) {
  const tables = "SELECT string_agg(format('%I', tablename), ', ') FROM pg_tables WHERE schemaname = 'public'";
  const empty = `DO $$ BEGIN EXECUTE 'TRUNCATE ' || (${tables}); END $$`;
  return postgres("psql", databaseUrl, ["--quiet", "--set", "ON_ERROR_STOP=1", "--single-transaction", "--command", empty, "--file", filled]);
}

/** Serves AI Multi's production build at `port` of this computer, always at the demo's "now". */
export async function startServer(databaseUrl, port) {
  const clock = pathToFileURL(path.join(copy, "scripts", "screenshots", "fixed-clock.mjs")).href;
  const env = { ...serverEnv(databaseUrl), NODE_OPTIONS: `--import ${clock}` };
  const server = start("server", process.execPath, [cli.next, "start", "--hostname", "127.0.0.1", "--port", String(port)], { cwd: copy, env });
  const address = `http://127.0.0.1:${port}`;
  await until("Starting AI Multi", 60, async () => {
    if (server.exitCode !== null) throw new Problem(`AI Multi's server stopped: see ${path.join(work, "logs", "server.log")}`);
    try {
      return (await fetch(`${address}/login`, { redirect: "manual" })).status < 500;
    } catch {
      return false;
    }
  });
  return {
    address,
    async stop() {
      server.kill();
      for (let i = 0; i < 40 && server.exitCode === null && server.signalCode === null; i++) await sleep(50);
    },
  };
}
