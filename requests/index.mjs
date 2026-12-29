// Stores what people ask for in the app, and shows a request's screenshots to who knows its id. README.md says more.

const UUID = /^[0-9a-f]{8}(-[0-9a-f]{4}){3}-[0-9a-f]{12}$/;
const MAX_TEXT = 4000;
const MAX_NAME = 100;
const MAX_SCREENSHOTS = 3;
const MAX_SCREENSHOT_BYTES = 400_000;
/** Three of the largest screenshots in base64, and room for the rest. */
const MAX_BODY = 1_700_000;

// Anyone can send requests, so these keep the database from filling up.
const MAX_STORED = 300;
const MAX_A_DAY = 100;
const MAX_A_DAY_PER_USER = 20;

export default {
  async fetch(request) {
    const path = new URL(request.url).pathname;
    if (request.method === "POST" && path === "/") return store(request);
    const [, id, position] = path.match(/^\/([^/]+)\/([1-9])$/) ?? [];
    if (request.method === "GET" && UUID.test(id)) return showScreenshot(id, position);
    return new Response("Not found", { status: 404 });
  },
};

async function store(request) {
  const body = await read(request);
  if (body === null) return new Response("Too large", { status: 413 });
  const wish = parse(body);
  if (!wish) return new Response("Not a feature request", { status: 400 });

  const [{ is_stored: isStored }] = await query(
    `with request as (
      insert into feature_requests (id, user_id, text, phone, name)
      select $1, $2, $3, $4, $6
      where (select count(*) from feature_requests) < ${MAX_STORED}
        and (select count(*) from feature_requests where created_at > now() - interval '1 day') < ${MAX_A_DAY}
        and (select count(*) from feature_requests where created_at > now() - interval '1 day' and user_id = $2)
          < ${MAX_A_DAY_PER_USER}
      on conflict (id) do nothing
      returning id
    ), pictures as (
      insert into screenshots (request_id, position, image)
      select request.id, picture.position, decode(picture.image, 'base64')
      from request, jsonb_array_elements_text($5::jsonb) with ordinality as picture (image, position)
    )
    select exists (select from request) or exists (select from feature_requests where id = $1) as is_stored`,
    [wish.id, wish.user, wish.text, JSON.stringify(wish.phone), JSON.stringify(wish.screenshots), wish.name],
  );
  return isStored ? new Response("Stored") : new Response("Too many requests", { status: 429 });
}

/** What was sent, or null when that is more than the app ever sends. Counts it, because its length isn't always given. */
async function read(request) {
  const chunks = [];
  let size = 0;
  for await (const chunk of request.body ?? []) {
    size += chunk.length;
    if (size > MAX_BODY) return null;
    chunks.push(chunk);
  }
  return Buffer.concat(chunks).toString();
}

/** What the app sent, or null when it isn't something that the app sends. */
function parse(body) {
  let wish;
  try {
    wish = JSON.parse(body);
  } catch {
    return null;
  }
  // Postgres can't store the character 0.
  const isText = (value, max) =>
    typeof value === "string" && value.trim() !== "" && value.length <= max && !value.includes("\0");
  const { id, user, text, phone, screenshots, name = null } = wish ?? {};
  if (!UUID.test(id) || !UUID.test(user) || !isText(text, MAX_TEXT)) return null;
  if (name !== null && !isText(name, MAX_NAME)) return null;

  if (typeof phone !== "object" || phone === null) return null;
  const facts = Object.entries(phone);
  if (facts.length > 10 || !facts.every(([name, value]) => isText(name, 20) && isText(value, 100))) return null;

  if (!Array.isArray(screenshots) || screenshots.length > MAX_SCREENSHOTS) return null;
  if (!screenshots.every(isScreenshot)) return null;
  return { id, user, text, phone, screenshots, name };
}

function isScreenshot(base64) {
  if (typeof base64 !== "string" || base64.length % 4 !== 0 || !/^[A-Za-z0-9+/]+={0,2}$/.test(base64)) return false;
  const image = Buffer.from(base64, "base64");
  return image.length <= MAX_SCREENSHOT_BYTES && typeOf(image) !== null;
}

/** By its first bytes. The Android app sends WebP, and the Mac app JPEG. Null for anything else. */
function typeOf(image) {
  if (image.toString("latin1", 0, 4) === "RIFF" && image.toString("latin1", 8, 12) === "WEBP") return "image/webp";
  if (image.toString("hex", 0, 3) === "ffd8ff") return "image/jpeg";
  return null;
}

async function showScreenshot(id, position) {
  const [row] = await query(
    "select encode(image, 'base64') as image from screenshots where request_id = $1 and position = $2",
    [id, position],
  );
  if (!row) return new Response("Not found", { status: 404 });
  const image = Buffer.from(row.image, "base64");
  return new Response(image, {
    headers: { "content-type": typeOf(image), "cache-control": "private, no-store", "x-content-type-options": "nosniff" },
  });
}

/** Asks the database over HTTP, as Neon's own driver does, so that this file needs no packages. */
async function query(sql, params) {
  const url = process.env.DATABASE_URL;
  const answer = await fetch(`https://${new URL(url).hostname}/sql`, {
    method: "POST",
    headers: { "Neon-Connection-String": url },
    body: JSON.stringify({ query: sql, params }),
  });
  if (!answer.ok) {
    // Only for the log: who asked must not see it.
    console.error(answer.status, await answer.text());
    throw new Error("The database refused");
  }
  return (await answer.json()).rows;
}
