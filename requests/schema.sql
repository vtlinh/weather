-- What people ask for in the app ("Feature Request"). README.md says how it is used.
create table feature_requests (
  -- Made up by the app, so that sending the same request twice stores it once. Who knows it can see the screenshots.
  id uuid primary key,
  created_at timestamptz not null default now(),
  -- Made up by the app when it first sends one. The same for all requests from one installation.
  user_id uuid not null,
  text text not null,
  -- Of who asks, if they said.
  name text,
  -- Such as {"model": "Google Pixel 9", "android": "16", "app": "1.170"}. A Mac has "macos" instead of "android".
  phone jsonb not null,
  -- When the owner was told of it. Null for a new one.
  raised_at timestamptz,
  -- Where the work on it is, such as a pull request.
  note text
);

create index on feature_requests (created_at);

create table screenshots (
  request_id uuid not null references feature_requests on delete cascade,
  -- From 1.
  position smallint not null,
  -- As WebP or JPEG.
  image bytea not null,
  primary key (request_id, position)
);
