/**
 * Fills the side-by-side check's own database (Multi#896) with made-up data and signs three people in:
 *
 * - `full`: Maya, whose demo workspace AI Multi keeps for its own pictures (demo-workspace.ts), with a
 *   little more on top for the pages that it leaves empty: labels, subtasks, goals, a voice note and the trash;
 * - `empty`: a new account with nothing in it;
 * - `signed-out`: what a phone's browser has without an account, a guest's workspace, also empty, as the
 *   app is without one.
 *
 * It runs inside the check's copy of AI Multi (ai-multi.mjs puts it in its scripts folder), with its
 * database client, so every column that isn't named here gets AI Multi's own default.
 *
 *   node --import tsx scripts/side-by-side-seed.ts fill <made-up.json> <the file to write the sessions to>
 *   node --import tsx scripts/side-by-side-seed.ts reset     puts back what opening the pages changed
 */
import { readFileSync, writeFileSync } from "node:fs";
import { PrismaPg } from "@prisma/adapter-pg";
import { PrismaClient } from "@prisma/client";
import { Pool } from "pg";
import { SESSION_COOKIE_NAME } from "../src/lib/auth-constants";
import { TIME_ZONE_COOKIE } from "../src/lib/user-time";
import { weekKeyOf } from "../src/lib/weekly-review";
import { DEMO_PEOPLE, DEMO_PROJECTS, newSessionToken, resetVisitState, seedDemoWorkspace } from "./screenshots/demo-workspace";
import { DEMO_NOW, DEMO_TIME_ZONE } from "./screenshots/screenshots-core.mjs";

const [what, madeUpFile, sessionsFile] = process.argv.slice(2);

const pool = new Pool({ connectionString: process.env.DATABASE_URL });
const prisma = new PrismaClient({ adapter: new PrismaPg(pool) });

const now = new Date(DEMO_NOW);
/** An instant some hours before the demo's now, so no time that a page shows depends on when this runs. */
const hoursAgo = (hours: number) => new Date(now.getTime() - hours * 3_600_000);

const { maya, jordan } = DEMO_PEOPLE;
const { website } = DEMO_PROJECTS;

type MadeUp = {
  goals: { title: string }[];
  voiceNote: { title: string; content: string; recordings: { id: string; name: string; type: string; seconds: number; madeAt: string }[] };
};

/** What the demo workspace doesn't have. */
async function addToTheDemo({ goals, voiceNote }: MadeUp) {
  // AI Multi's notice about its assistant can be newer than the demo's answer to it, and the AI page would show it again.
  await prisma.user.update({ where: { id: maya.id }, data: { aiNoticeAcceptedAt: hoursAgo(1) } });

  const [writing, launch] = await Promise.all([
    prisma.label.create({ data: { id: "side-label-writing", name: "Writing", color: "#7c3aed", projectId: website.id, createdAt: hoursAgo(300), updatedAt: hoursAgo(300) } }),
    prisma.label.create({ data: { id: "side-label-launch", name: "Launch", color: "#d97706", projectId: website.id, createdAt: hoursAgo(299), updatedAt: hoursAgo(299) } }),
  ]);
  const announcement = await prisma.task.findFirstOrThrow({ where: { title: "Write the launch announcement" } });
  await prisma.task.update({
    where: { id: announcement.id },
    data: {
      description: "One page for the blog and a short version for the newsletter.\n\nLead with what changes for people who use the old site.",
      updatedAt: announcement.updatedAt,
      labels: { create: [writing, launch].map((label) => ({ labelId: label.id, createdAt: hoursAgo(190) })) },
    },
  });
  // The app takes when the task got its labels from this record, which the database dates today, for its last change.
  await prisma.syncRecord.updateMany({ where: { itemId: announcement.id }, data: { at: hoursAgo(190) } });
  // The same with who is in a project: from today, it would put the app's projects in another order than the web's.
  const projectIds = Object.values(DEMO_PROJECTS).map((project) => project.id);
  await prisma.syncRecord.updateMany({ where: { itemId: { in: projectIds } }, data: { at: hoursAgo(400) } });
  const subtask = { userId: maya.id, projectId: website.id, parentId: announcement.id };
  await prisma.task.createMany({
    data: [
      { ...subtask, id: "side-subtask-1", title: "Collect the numbers", status: "DONE", completedAt: hoursAgo(20), createdAt: hoursAgo(180), updatedAt: hoursAgo(20) },
      { ...subtask, id: "side-subtask-2", title: "Draft the blog post", createdAt: hoursAgo(179), updatedAt: hoursAgo(179) },
      { ...subtask, id: "side-subtask-3", title: "Ask Jordan to read it", createdAt: hoursAgo(178), updatedAt: hoursAgo(178) },
    ],
  });
  await prisma.weeklyGoal.createMany({
    data: goals.map(({ title }, index) => ({
      id: `side-goal-${index + 1}`,
      title,
      targetWeek: weekKeyOf(now),
      userId: maya.id,
      createdAt: hoursAgo(50 - index),
      updatedAt: hoursAgo(50 - index),
    })),
  });

  const { recordings, ...text } = voiceNote;
  await prisma.note.create({
    data: {
      ...text,
      id: "side-note-recordings",
      userId: maya.id,
      createdAt: hoursAgo(240),
      updatedAt: hoursAgo(230),
      // AI Multi has only what there is to know about a sound. web.mjs and phone.mjs put the sound itself in the browser and on the phone.
      attachments: {
        create: recordings.map(({ seconds, madeAt, ...recording }) => ({
          ...recording,
          userId: maya.id,
          size: 1,
          checksum: "0".repeat(64),
          createdAt: new Date(madeAt),
          recordingSeconds: seconds,
          recordingWords: "WRITTEN" as const,
        })),
      },
    },
  });

  const inTheTrash = (hours: number) => ({ userId: maya.id, deletedById: maya.id, deletedAt: hoursAgo(hours), createdAt: hoursAgo(400), updatedAt: hoursAgo(hours) });
  await prisma.note.create({ data: { ...inTheTrash(26), id: "side-trash-note", title: "Old packing list", content: "Chargers, adapters, the small tripod." } });
  await prisma.task.create({ data: { ...inTheTrash(50), id: "side-trash-task", title: "Order more stickers", priority: "LOW" } });
  await prisma.event.create({ data: { ...inTheTrash(75), id: "side-trash-event", title: "Coffee with Sam", startTime: new Date(Date.UTC(2026, 10, 20, 9)), hasStartTime: true } });

  await prisma.notification.create({
    data: {
      userId: maya.id,
      type: "TASK_COMMENT",
      title: `${jordan.name} commented on “Review the pricing page copy”`,
      body: "Two small notes in the doc.",
      url: "/tasks",
      createdAt: hoursAgo(1),
    },
  });
}

/** Another person with nothing in their workspace, signed in. Gives back the session's token. */
async function addPerson(person: { id: string; name: string | null; email: string; isGuest?: boolean }) {
  const session = newSessionToken();
  await prisma.user.create({
    data: {
      ...person,
      emailVerifiedAt: person.isGuest ? null : hoursAgo(1),
      aiNoticeAcceptedAt: person.isGuest ? null : hoursAgo(1),
      createdAt: hoursAgo(1),
      updatedAt: hoursAgo(1),
      lastActiveAt: now,
      timeZone: DEMO_TIME_ZONE,
    },
  });
  await prisma.session.create({ data: { token: session.stored, userId: person.id, createdAt: hoursAgo(1), expiresAt: hoursAgo(-24 * 30) } });
  return session.token;
}

async function fill() {
  const madeUp = JSON.parse(readFileSync(madeUpFile, "utf8")) as MadeUp;
  const full = await seedDemoWorkspace(prisma, DEMO_TIME_ZONE);
  await addToTheDemo(madeUp);
  const empty = await addPerson({ id: "side-user-robin", name: "Robin Vale", email: "robin@example.test" });
  const signedOut = await addPerson({ id: "side-user-guest", name: "Guest Workspace", email: "side-by-side@guest.ai-multi-task.local", isGuest: true });

  writeFileSync(
    sessionsFile,
    JSON.stringify({
      now: DEMO_NOW,
      timeZone: DEMO_TIME_ZONE,
      cookies: { session: SESSION_COOKIE_NAME, timeZone: TIME_ZONE_COOKIE },
      sessions: { full, empty, "signed-out": signedOut },
      sounds: { person: maya.id, recordings: madeUp.voiceNote.recordings.map(({ id, seconds }) => ({ id, seconds })) },
    }),
  );
}

(what === "reset" ? resetVisitState(prisma) : fill())
  .catch((error) => {
    console.error(error);
    process.exitCode = 1;
  })
  .finally(async () => {
    await prisma.$disconnect();
    await pool.end();
  });
