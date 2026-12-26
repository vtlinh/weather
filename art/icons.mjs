// Draws the icon packs of the widget into app/src/main/res. See README.md.
import { mkdirSync, readdirSync, rmSync, writeFileSync } from "node:fs";
import { createRequire } from "node:module";
import { dirname, join } from "node:path";
import { fileURLToPath } from "node:url";
import { PACKS, PARTS, partsOf } from "./packs.mjs";
import { writeMovements } from "./movements.mjs";
import { cloudPath, CLOUD, HIGH_CLOUD } from "./shapes.mjs";
import { svgOf, vectorOf } from "./write.mjs";

const here = dirname(fileURLToPath(import.meta.url));
const res = join(here, "../app/src/main/res");
/** In pixels, which are 64dp in the folder for the sharpest screens. */
const PICTURE_SIZE = 256;

const drawables = join(res, "drawable");
const pictures = join(res, "drawable-xxxhdpi");
mkdirSync(pictures, { recursive: true });
for (const folder of [drawables, pictures]) {
  for (const file of readdirSync(folder)) if (file.startsWith("icon_")) rmSync(join(folder, file));
}

const vector = (name, shapes) => writeFileSync(join(drawables, `${name}.xml`), vectorOf(shapes));
vector("icon_cut_cloud", [{ d: cloudPath(CLOUD, 2.4), fill: "#FFFFFF" }]);
vector("icon_cut_high_cloud", [{ d: cloudPath(HIGH_CLOUD, 2.4), fill: "#FFFFFF" }]);

writeMovements(res);

const paint = [];
const arrays = [];
for (const [pack, draw] of Object.entries(PACKS)) {
  const written = new Map();
  // What looks the same in both themes, or in two parts, is written once.
  const once = (content, write) => {
    const key = JSON.stringify(content);
    if (!written.has(key)) written.set(key, write());
    return written.get(key);
  };
  const packArrays = ["dark", "light"].map((theme) => {
    const suffix = theme === "light" ? "_on_light" : "";
    const picture = (name, content) =>
      once(content, () => {
        const file = `icon_${pack}_${name}${suffix}`;
        if (typeof content === "string") paint.push({ name: file, svg: svgOf(content) });
        else vector(file, content);
        return `@drawable/${file}`;
      });
    const parts = partsOf(draw, theme === "light");
    const items = PARTS.map((part) => {
      const content = parts[part];
      if (content === undefined) throw new Error(`${pack} lacks ${part}`);
      if (!content) return "@null";
      if (!content.each) return picture(part, content);
      return once(content, () => {
        const name = `icons_${pack}_${part}${suffix}`;
        arrays.push({ name, items: content.each.map((one, index) => picture(`${part}_${index + 1}`, one)) });
        return `@array/${name}`;
      });
    });
    return { name: `icons_${pack}${suffix}`, items };
  });
  // A pack of one color, which the app gives it, has the same pictures for both.
  const [dark, light] = packArrays;
  arrays.push(...(light.items.join() === dark.items.join() ? [dark] : packArrays));
}

writeFileSync(
  join(res, "values/icon_packs.xml"),
  `<?xml version="1.0" encoding="utf-8"?>
<!-- Written by art/icons.mjs. The parts of each pack's icons, in the order of IconPart. One that falls or
     strikes has an array of its own, in the order in which its pictures move. -->
<resources>
${arrays
  .map(
    ({ name, items }) =>
      `    <array name="${name}">\n${items.map((item) => `        <item>${item}</item>\n`).join("")}    </array>\n`,
  )
  .join("\n")}</resources>
`,
);

const { chromium } = createRequire(import.meta.url)("playwright");
const browser = await chromium.launch();
const page = await browser.newPage();
await page.setContent("<canvas></canvas>");
for (const { name, svg } of paint) {
  const data = await page.evaluate(
    async ([svg, size]) => {
      const image = new Image();
      image.src = `data:image/svg+xml;charset=utf-8,${encodeURIComponent(svg)}`;
      await image.decode();
      const canvas = document.querySelector("canvas");
      canvas.width = canvas.height = size;
      canvas.getContext("2d").drawImage(image, 0, 0, size, size);
      return canvas.toDataURL("image/webp", 0.9);
    },
    [svg, PICTURE_SIZE],
  );
  writeFileSync(join(pictures, `${name}.webp`), Buffer.from(data.split(",")[1], "base64"));
}
await browser.close();
