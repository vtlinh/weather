# Weather icons

These scripts draw the icon packs of the widget. Nothing in the pictures comes from elsewhere, so they need no credit.
The app's build doesn't run them. After a change, run them and commit what they write:

```sh
npm install --no-save playwright && npx playwright install chromium
node art/icons.mjs
```

- `shapes.mjs` has the outlines, `packs.mjs` the look of each pack, and `write.mjs` turns them into files.
- `movements.mjs` writes the animations of what consists of several pictures: drops and flakes, which fall one after the
  other, and the bolt, of which each picture shows more on its way down. The last one is the whole bolt.
- An icon is made of parts, such as the sun's rays, a cloud and the drops, so that the launcher can move each part in
  its own way. `IconPart` in `IconPack.kt` has the same parts in the same order as `PARTS` in `packs.mjs`.
- Every part is a drawing of 48 by 48, in which it is already where it belongs.
- Plain packs become vector drawables. Those with paper, watercolor, glow or gloss are written as SVG and
  become WebP pictures, because a vector drawable has no blur.
- The moon is the full one. `Moon.kt` cuts the phase of the day out of it.

To add a pack, add it to `PACKS` in `packs.mjs`, run the script, and add it to `IconPack` in `IconPack.kt` with its name in
`strings.xml`. The `IconPackTest` screenshots show it in `app/build/screenshots/icon-packs-dark.png` and `-light.png`.
