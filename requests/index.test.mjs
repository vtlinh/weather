// Run it as README.md says. It asks the real schema in a Postgres of its own, which stands in for Neon.
import assert from "node:assert/strict";
import { randomUUID } from "node:crypto";
import { readFile } from "node:fs/promises";
import { before, beforeEach, test } from "node:test";
import { PGlite } from "@electric-sql/pglite";
import server from "./index.mjs";

const WEBP = Buffer.concat([Buffer.from("RIFF\x1a\0\0\0WEBP", "latin1"), Buffer.alloc(100, 7)]).toString("base64");
const JPEG = Buffer.concat([Buffer.from("ffd8ffe0", "hex"), Buffer.alloc(101, 7)]).toString("base64");
const db = new PGlite();

before(async () => {
  await db.exec(await readFile(new URL("schema.sql", import.meta.url), "utf8"));
  process.env.DATABASE_URL = "postgres://owner:secret@db.example/neondb";
  globalThis.fetch = async (url, { headers, body }) => {
    assert.equal(url, "https://db.example/sql");
    assert.equal(headers["Neon-Connection-String"], process.env.DATABASE_URL);
    const { query, params } = JSON.parse(body);
    return Response.json({ rows: (await db.query(query, params)).rows });
  };
});

beforeEach(() => db.exec("delete from feature_requests"));

const wish = (changes) => ({
  id: randomUUID(),
  user: randomUUID(),
  text: "Show the tides",
  phone: { model: "Google Pixel 9", android: "16", app: "1.170" },
  screenshots: [],
  ...changes,
});
const send = (body) =>
  server.fetch(new Request("https://requests.example/", { method: "POST", body: typeof body === "string" ? body : JSON.stringify(body) }));
const see = (path) => server.fetch(new Request(`https://requests.example/${path}`));
const count = async (table) => (await db.query(`select count(*)::int as n from ${table}`)).rows[0].n;

test("stores a request with who sent it, from which phone, and its screenshots", async () => {
  const sent = wish({ screenshots: [WEBP, WEBP] });
  assert.equal((await send(sent)).status, 200);
  const [row] = (await db.query("select * from feature_requests")).rows;
  assert.equal(row.text, "Show the tides");
  assert.equal(row.user_id, sent.user);
  assert.deepEqual(row.phone, sent.phone);
  assert.equal(row.raised_at, null);

  const picture = await see(`${sent.id}/2`);
  assert.equal(picture.headers.get("content-type"), "image/webp");
  assert.equal(Buffer.from(await picture.arrayBuffer()).toString("base64"), WEBP);
  assert.equal((await see(`${sent.id}/3`)).status, 404);
  assert.equal((await see(`${randomUUID()}/1`)).status, 404);
});

test("takes a Mac's request, with JPEG screenshots", async () => {
  const phone = { model: "Mac15,6", macos: "26.1", app: "1.260", language: "en-US" };
  const sent = wish({ phone, screenshots: [WEBP, JPEG] });
  assert.equal((await send(sent)).status, 200);
  assert.deepEqual((await db.query("select phone from feature_requests")).rows[0].phone, phone);
  const picture = await see(`${sent.id}/2`);
  assert.equal(picture.headers.get("content-type"), "image/jpeg");
  assert.equal(Buffer.from(await picture.arrayBuffer()).toString("base64"), JPEG);
});

test("stores a request once, however often the app sends it", async () => {
  const sent = wish({ screenshots: [WEBP] });
  await send(sent);
  assert.equal((await send(sent)).status, 200);
  assert.equal(await count("feature_requests"), 1);
  assert.equal(await count("screenshots"), 1);
});

test("stores the name of who asks, if they gave one", async () => {
  await send(wish({ text: "Show the tides", name: "Ada" }));
  await send(wish({ text: "Show the moon", name: null }));
  await send(wish({ text: "Show the wind" }));
  const { rows } = await db.query("select name from feature_requests order by text");
  assert.deepEqual(rows.map((row) => row.name), [null, "Ada", null]);
});

test("a removed request takes its screenshots with it", async () => {
  await send(wish({ screenshots: [WEBP] }));
  await db.exec("delete from feature_requests");
  assert.equal(await count("screenshots"), 0);
});

test("refuses what the app doesn't send", async () => {
  const large = Buffer.concat([Buffer.from(WEBP, "base64"), Buffer.alloc(400_000)]).toString("base64");
  const refused = [
    "not JSON",
    "null",
    wish({ id: "1" }),
    wish({ user: undefined }),
    wish({ text: " " }),
    wish({ text: "x".repeat(4001) }),
    wish({ text: "Show\0the tides" }),
    wish({ name: "x".repeat(101) }),
    wish({ name: 1 }),
    wish({ phone: null }),
    wish({ phone: { model: { nested: true } } }),
    wish({ screenshots: [WEBP, WEBP, WEBP, WEBP] }),
    wish({ screenshots: [Buffer.from("<svg/>").toString("base64")] }),
    wish({ screenshots: [large] }),
    wish({ screenshots: [`${WEBP}A`] }),
  ];
  for (const body of refused) assert.equal((await send(body)).status, 400, JSON.stringify(body).slice(0, 100));
  assert.equal((await send("x".repeat(1_700_001))).status, 413);
  assert.equal(await count("feature_requests"), 0);
  assert.equal((await see("")).status, 404);
});

test("one person can't send without end, and others still can", async () => {
  const user = randomUUID();
  for (let i = 0; i < 20; i++) assert.equal((await send(wish({ user }))).status, 200);
  assert.equal((await send(wish({ user }))).status, 429);
  assert.equal((await send(wish())).status, 200);
});
