/**
 * Compares two pictures of a page, one from each app, for the side-by-side check (#896).
 *
 * Two browsers never draw a letter with the same pixels, and neither do the web and Android: its edges are a
 * shade lighter or darker, or start one pixel further. So a pixel counts as the same when its color is between
 * the darkest and the lightest of the pixels around the same place in the other picture. What's in another
 * place, or has another size, color or shape, still counts.
 */
import { crc32, deflateSync, inflateSync } from "node:zlib";

/** How far apart a color's red, green or blue, from 0 to 255, may be. Less than an eye sees: it's rounding. */
const TOLERANCE = 3;

const SIGNATURE = Buffer.from([0x89, 0x50, 0x4e, 0x47, 0x0d, 0x0a, 0x1a, 0x0a]);

/** The samples of a pixel for PNG's color types: gray, RGB, gray and alpha, RGB and alpha. */
const SAMPLES = { 0: 1, 2: 3, 4: 2, 6: 4 };

/** Reads a PNG as Chromium and Android write them: 8 bits a sample, not interlaced. Gives back its pixels as RGB. */
export function readPng(file) {
  if (!file.subarray(0, 8).equals(SIGNATURE)) throw new Error("Not a PNG");
  let width, height, samples;
  const parts = [];
  for (let at = 8; at < file.length; ) {
    const length = file.readUInt32BE(at);
    const type = file.toString("latin1", at + 4, at + 8);
    const data = file.subarray(at + 8, at + 8 + length);
    if (type === "IHDR") {
      width = data.readUInt32BE(0);
      height = data.readUInt32BE(4);
      samples = SAMPLES[data[9]];
      if (data[8] !== 8 || !samples || data[12] !== 0) throw new Error(`A PNG of another kind: ${data[8]} bits, color type ${data[9]}`);
    } else if (type === "IDAT") parts.push(data);
    at += length + 12;
  }
  const bytes = inflateSync(Buffer.concat(parts));
  const line = width * samples;
  const pixels = Buffer.alloc(width * height * 3);
  let above = Buffer.alloc(line);
  for (let y = 0; y < height; y++) {
    const start = y * (line + 1);
    const row = bytes.subarray(start + 1, start + 1 + line);
    unfilter(bytes[start], row, above, samples);
    for (let x = 0; x < width; x++) {
      for (let c = 0; c < 3; c++) pixels[(y * width + x) * 3 + c] = row[x * samples + (samples < 3 ? 0 : c)];
    }
    above = row;
  }
  return { width, height, pixels };
}

/** PNG keeps each byte as its difference from its neighbors: this puts back what it was. */
function unfilter(filter, row, above, samples) {
  for (let i = 0; i < row.length; i++) {
    const left = i < samples ? 0 : row[i - samples];
    const up = above[i];
    if (filter === 1) row[i] += left;
    else if (filter === 2) row[i] += up;
    else if (filter === 3) row[i] += (left + up) >> 1;
    else if (filter === 4) {
      const corner = i < samples ? 0 : above[i - samples];
      const guess = left + up - corner;
      const [byLeft, byUp, byCorner] = [Math.abs(guess - left), Math.abs(guess - up), Math.abs(guess - corner)];
      row[i] += byLeft <= byUp && byLeft <= byCorner ? left : byUp <= byCorner ? up : corner;
    }
  }
}

/** Writes RGB `pixels` as a PNG. */
export function writePng({ width, height, pixels }) {
  const lines = Buffer.alloc(height * (width * 3 + 1));
  for (let y = 0; y < height; y++) pixels.copy(lines, y * (width * 3 + 1) + 1, y * width * 3, (y + 1) * width * 3);
  const header = Buffer.alloc(13);
  header.writeUInt32BE(width, 0);
  header.writeUInt32BE(height, 4);
  header.set([8, 2, 0, 0, 0], 8);
  const chunk = (type, data) => {
    const body = Buffer.concat([Buffer.from(type, "latin1"), data]);
    const frame = Buffer.alloc(body.length + 8);
    frame.writeUInt32BE(data.length, 0);
    body.copy(frame, 4);
    frame.writeUInt32BE(crc32(body), body.length + 4);
    return frame;
  };
  return Buffer.concat([SIGNATURE, chunk("IHDR", header), chunk("IDAT", deflateSync(lines, { level: 6 })), chunk("IEND", Buffer.alloc(0))]);
}

/** Whether the pixel at `x`, `y` of `one` is none of the shades around the same place in `other`. */
function isOnlyIn(one, other, x, y) {
  const { width, height } = one;
  const at = (y * width + x) * 3;
  for (let c = 0; c < 3; c++) {
    let low = 255;
    let high = 0;
    for (let ny = Math.max(0, y - 1); ny <= Math.min(height - 1, y + 1); ny++) {
      for (let nx = Math.max(0, x - 1); nx <= Math.min(width - 1, x + 1); nx++) {
        const value = other.pixels[(ny * width + nx) * 3 + c];
        if (value < low) low = value;
        if (value > high) high = value;
      }
    }
    const value = one.pixels[at + c];
    if (value < low - TOLERANCE || value > high + TOLERANCE) return true;
  }
  return false;
}

/** The red of a pixel that differs, where the web's page is black and where it's white, so that the page still shows in it. */
const DARK_RED = [140, 0, 20];
const LIGHT_RED = [246, 74, 96];

/**
 * Compares `web` with `app`, two pictures of the same size. Gives back the share of pixels that differ, in
 * percent, and a picture of the web's page, faded, with those pixels in red.
 */
export function compare(web, app) {
  if (web.width !== app.width || web.height !== app.height) {
    throw new Error(`The web's picture is ${web.width} by ${web.height} pixels, and the app's ${app.width} by ${app.height}`);
  }
  const { width, height } = web;
  const pixels = Buffer.alloc(width * height * 3);
  let different = 0;
  for (let y = 0; y < height; y++) {
    for (let x = 0; x < width; x++) {
      const at = (y * width + x) * 3;
      const [r, g, b] = [web.pixels[at], web.pixels[at + 1], web.pixels[at + 2]];
      const isClose =
        Math.abs(r - app.pixels[at]) <= TOLERANCE && Math.abs(g - app.pixels[at + 1]) <= TOLERANCE && Math.abs(b - app.pixels[at + 2]) <= TOLERANCE;
      const light = (r * 0.299 + g * 0.587 + b * 0.114) / 255;
      if (!isClose && (isOnlyIn(web, app, x, y) || isOnlyIn(app, web, x, y))) {
        different++;
        for (let c = 0; c < 3; c++) pixels[at + c] = DARK_RED[c] + (LIGHT_RED[c] - DARK_RED[c]) * light;
      } else pixels.fill(205 + 50 * light, at, at + 3);
    }
  }
  return { share: (100 * different) / (width * height), picture: { width, height, pixels } };
}
