/**
 * A sound of so many `seconds` without anything to hear, as a WAV file. AI Multi keeps no sounds itself, so the check puts
 * these in the browser and on the phone for the recordings of its made-up voice note (Multi#907): their players need them.
 */
export function silence(seconds) {
  const rate = 8000; // Samples of one byte each second.
  const size = seconds * rate;
  const head = Buffer.alloc(44);
  head.write("RIFF", 0);
  head.writeUInt32LE(36 + size, 4);
  head.write("WAVEfmt ", 8);
  head.writeUInt32LE(16, 16);
  head.writeUInt16LE(1, 20); // PCM
  head.writeUInt16LE(1, 22); // One channel
  head.writeUInt32LE(rate, 24);
  head.writeUInt32LE(rate, 28);
  head.writeUInt16LE(1, 32);
  head.writeUInt16LE(8, 34);
  head.write("data", 36);
  head.writeUInt32LE(size, 40);
  return Buffer.concat([head, Buffer.alloc(size, 128)]);
}
