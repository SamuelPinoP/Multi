/** Small helpers that every part of the side-by-side check uses: programs, logs, waits and free ports. */
import { spawn } from "node:child_process";
import { createWriteStream, existsSync, mkdirSync, readFileSync } from "node:fs";
import net from "node:net";
import path from "node:path";
import { fileURLToPath } from "node:url";

export const isWindows = process.platform === "win32";

/** This folder, with the lists of pages and limits. */
export const here = path.dirname(fileURLToPath(import.meta.url));
/** This repository. */
export const root = path.resolve(here, "..", "..");
/** Where everything that a run makes goes. Git ignores it. */
export const work = path.join(root, "build", "side-by-side");

const startedAt = Date.now();

/** Says what's going on, with the minutes and seconds since the start. */
export function say(text) {
  const seconds = Math.round((Date.now() - startedAt) / 1000);
  console.log(`${String(Math.floor(seconds / 60)).padStart(2)}:${String(seconds % 60).padStart(2, "0")}  ${text}`);
}

/** What went wrong, in words for the person who runs the check. Anything else that's thrown is a mistake in the check. */
export class Problem extends Error {}

export const sleep = (ms) => new Promise((resolve) => setTimeout(resolve, ms));

/** Tries `attempt` until it gives something, or `seconds` have passed. */
export async function until(what, seconds, attempt, pause = 250) {
  const end = Date.now() + seconds * 1000;
  for (;;) {
    const result = await attempt();
    if (result) return result;
    if (Date.now() > end) throw new Problem(`${what} took more than ${seconds} seconds.`);
    await sleep(pause);
  }
}

/** The file that the program called `name` writes to. */
export function logFile(name) {
  mkdirSync(path.join(work, "logs"), { recursive: true });
  return path.join(work, "logs", `${name}.log`);
}

function lastLines(file, count = 25) {
  return existsSync(file) ? readFileSync(file, "utf8").trimEnd().split(/\r?\n/).slice(-count).join("\n") : "";
}

/** The programs that run now. */
const programs = new Set();

/** Stops a program and those that it started itself, which Windows would leave running. */
export async function stopProgram(program) {
  if (program.exitCode !== null || program.signalCode !== null) return;
  if (isWindows) await read("taskkill", ["/pid", String(program.pid), "/t", "/f"], { mayFail: true });
  else program.kill();
}

/** Stops what still runs, such as a build that a problem elsewhere made useless. */
export const stopPrograms = () => Promise.all([...programs].map(stopProgram));

/**
 * Starts a program that goes on beside the check, and writes what it says to the log `name`. Windows starts a
 * script, such as npm's or Gradle's, only through its `shell`.
 */
export function start(name, command, args, { cwd = root, env = process.env, shell = false } = {}) {
  const log = createWriteStream(logFile(name));
  const options = { cwd, env, shell, stdio: ["ignore", "pipe", "pipe"], windowsHide: true };
  const child = shell ? spawn([command, ...args].join(" "), options) : spawn(command, args, options);
  programs.add(child);
  child.stdout.pipe(log, { end: false });
  child.stderr.pipe(log, { end: false });
  child.on("error", (error) => log.write(`${error.message}\n`));
  child.on("close", () => {
    programs.delete(child);
    log.end();
  });
  return child;
}

/** Runs a program to its end. Its words go to the log `name`, and into the error when it fails. */
export function run(name, command, args, options = {}) {
  return new Promise((resolve, reject) => {
    const child = start(name, command, args, options);
    child.on("error", (error) => reject(new Problem(`Couldn't start ${command}: ${error.message}`)));
    child.on("close", (code) => {
      if (code === 0) return resolve();
      const file = logFile(name);
      reject(new Problem(`${path.basename(command)} ${args.join(" ")} failed (${code}).\n${lastLines(file)}\nAll of it: ${file}`));
    });
  });
}

/** Runs a program to its end and gives back what it says: text, or bytes with `binary`. */
export function read(command, args, { cwd = root, env = process.env, binary = false, input, timeout = 120_000, mayFail = false } = {}) {
  return new Promise((resolve, reject) => {
    const child = spawn(command, args, { cwd, env, stdio: [input === undefined ? "ignore" : "pipe", "pipe", "pipe"], windowsHide: true });
    const out = [];
    const errors = [];
    const timer = setTimeout(() => child.kill(), timeout);
    child.stdout.on("data", (chunk) => out.push(chunk));
    child.stderr.on("data", (chunk) => errors.push(chunk));
    if (input !== undefined) child.stdin.end(input);
    child.on("error", (error) => reject(new Problem(`Couldn't start ${command}: ${error.message}`)));
    child.on("close", (code) => {
      clearTimeout(timer);
      const bytes = Buffer.concat(out);
      if (code !== 0 && !mayFail) {
        const words = `${bytes.toString("utf8")}\n${Buffer.concat(errors).toString("utf8")}`.trim();
        return reject(new Problem(`${path.basename(command)} ${args.join(" ")} failed (${code}).\n${words}`));
      }
      resolve(binary ? bytes : bytes.toString("utf8"));
    });
  });
}

function isFree(port) {
  return new Promise((resolve) => {
    const server = net.createServer();
    server.once("error", () => resolve(false));
    server.listen({ port, host: "127.0.0.1", exclusive: true }, () => server.close(() => resolve(true)));
  });
}

/** Whether something answers at `port` on this computer, whichever of its addresses it uses. */
function answers(port, host) {
  return new Promise((resolve) => {
    const socket = net.connect({ port, host, timeout: 500 });
    const end = (result) => {
      socket.destroy();
      resolve(result);
    };
    socket.once("connect", () => end(true));
    socket.once("error", () => end(false));
    socket.once("timeout", () => end(false));
  });
}

/** `port`, or the first one after it that nothing uses. */
export async function freePort(port, step = 1) {
  for (let next = port; next < port + 100 * step; next += step) {
    if ((await isFree(next)) && !(await answers(next, "127.0.0.1")) && !(await answers(next, "::1"))) return next;
  }
  throw new Problem(`No free port from ${port} on.`);
}
