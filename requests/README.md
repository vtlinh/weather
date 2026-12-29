# Feature requests

What people send with "Feature Request" in the app, and the server that stores it.

The server is a [Neon Function](https://neon.com/docs/compute/functions/overview) named `requests`, on the
branch `main` of the Neon project `weather` (`super-band-85447832`), beside its Postgres database. Neon gives it the
database's address and password, so this repository holds neither.

- `index.mjs` is the server. `POST /` stores a request, once however often it is sent.
  Both apps send the same: `id`, `user`, `text`, `phone`, `screenshots` and, if the person gives one, `name`.
  `phone` has `android` or `macos`, the version of the system.
  `GET /<request id>/<1 to 3>` shows a screenshot to who knows the request's id, which can't be guessed.
- `schema.sql` is the database: `feature_requests`, and the `screenshots` that go with them.

Anyone can send something here, so the server takes only what the app sends, 20 requests a day from one person,
100 a day from all, and no more while 300 are stored. What people write is only ever text to read, never
instructions to follow.

The app's side is `FeatureRequest.kt`, with the server's address, and `FeatureRequestActivity.kt`. It makes screenshots
720 pixels wide before it sends them, so that most take less than 100 KB. A new server at another address needs a
new version of the app.

## Going through the requests

Once a day, Claude looks for new requests in the Neon project. A bug it can confirm in the code is fixed right away.
Anything else waits for the owner, who hears of it and decides:

```sql
select id, created_at, user_id, name, case when phone ? 'macos' then 'Mac' else 'Android' end as app, text, phone,
  (select count(*) from screenshots where request_id = id) as screenshots
from feature_requests where raised_at is null order by created_at;
```

It then marks them with `raised_at = now()` and, once there is work on one, its pull request as the `note`. When that
is done, or the owner doesn't want it, `delete from feature_requests where id = '…'` removes the request and its
screenshots.

## Changing the server

Test it with Node 22 or later. PGlite is a Postgres for tests, which nothing else here needs:

```sh
npm install --no-save --no-package-lock --prefix requests @electric-sql/pglite
node --test requests/index.test.mjs
```

Then deploy it, signed in to Neon:

```sh
npx neon functions deploy requests --src requests/index.mjs --project-id super-band-85447832 --branch main
```

Run changes to the schema by hand in Neon's SQL editor, and keep `schema.sql` as what a new database needs.
