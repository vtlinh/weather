// Writes the movements of the parts that come in several pictures, into app/src/main/res: how drops and snowflakes fall
// one after the other, and how lightning strikes.
import { readdirSync, rmSync, writeFileSync } from "node:fs";
import { join } from "node:path";

/** Drops or flakes that fall one after the other, as many as an icon has at most. */
const FALLING = 5;
/** In milliseconds and in percent of the icon's height. One fades in and out for [fade]. */
const FALLS = {
  falling: { round: 1000, from: -10, to: 11, fade: 120 },
  snowing: { round: 2400, from: -12, to: 10, fade: 360 },
};
/** In milliseconds. Each step shows more of the bolt than the one before, the last one all of it. */
const STRIKE = { round: 2000, steps: 4, step: 80, blend: 20, flicker: 100, flickering: 450, fades: 1400, fade: 300 };

const element = (name, attributes) => {
  const lines = Object.entries(attributes)
    .filter(([, value]) => value !== undefined)
    .sort(([a], [b]) => a.localeCompare(b))
    .map(([key, value]) => `        android:${key}="${value}"`);
  return `    <${name}\n${lines.join("\n")} />\n`;
};
const move = (from, to, rest) => element("translate", { fromYDelta: `${from}%`, toYDelta: `${to}%`, ...rest });
const fade = (from, to, rest) => element("alpha", { fromAlpha: from, toAlpha: to, ...rest });

const set = (comment, attributes, elements) => `<?xml version="1.0" encoding="utf-8"?>
<!-- Written by art/movements.mjs. ${comment} -->
<set xmlns:android="http://schemas.android.com/apk/res/android"
${attributes.map((attribute) => `    android:${attribute}`).join("\n")}>

${elements.join("\n")}</set>
`;

/** The one that falls as number [index]. No animation can begin in the middle, so the end of its last fall comes first. */
function fall({ round, from, to, fade: fading }, index) {
  const steady = 'interpolator="@android:anim/linear_interpolator"';
  const start = (round * index) / FALLING;
  const begins = [
    [from, to, { duration: round }],
    [0, 1, { duration: fading }],
  ];
  if (index === 0) {
    const ends = fade(1, 0, { duration: fading, startOffset: round - fading });
    return set("It stays unseen at the end, until the next fall.", ['fillAfter="true"', steady], [
      move(...begins[0]), fade(...begins[1]), ends,
    ]);
  }
  const middle = to - ((to - from) * index) / FALLING;
  // Neither half counts during the other one, which Android sees to only when told so.
  const first = { fillEnabled: true };
  const second = { fillEnabled: true, fillBefore: false, startOffset: start };
  return set("The end of a fall, then the beginning of the next.", [steady], [
    move(middle, to, { duration: start, ...first }),
    fade(1, 0, { duration: fading, startOffset: start - fading, ...first }),
    move(from, middle, { duration: round - start, ...second }),
    fade(0, 1, { duration: fading, ...second }),
  ]);
}

function strike({ steps, step, blend, flicker, flickering, fades, fade: fading }, index) {
  const start = index * step;
  const appears = fade(0, 1, { duration: blend, startOffset: start });
  const isWhole = index === steps - 1;
  return isWhole
    ? set("The whole bolt, which flickers and goes out.", ['fillAfter="true"', 'shareInterpolator="false"'], [
        appears,
        fade(1, 0, { duration: flickering, interpolator: "@interpolator/icon_flickering", startOffset: start + flicker }),
        fade(1, 0, { duration: fading, startOffset: fades }),
      ])
    : set("On its way down, until more of the bolt shows.", ['fillAfter="true"'], [
        appears,
        fade(1, 0, { duration: 1, startOffset: start + step + blend }),
      ]);
}

const layout = (name, round) => `<?xml version="1.0" encoding="utf-8"?>
<!-- Written by art/movements.mjs. -->
<ViewFlipper xmlns:android="http://schemas.android.com/apk/res/android"
    xmlns:tools="http://schemas.android.com/tools"
    android:id="@+id/icon_movement"
    style="@style/IconMovement"
    android:flipInterval="${round}"
    android:inAnimation="@anim/${name}">

    <ImageView
        android:id="@+id/icon_part"
        style="@style/IconPart"
        tools:ignore="ContentDescription" />
</ViewFlipper>
`;

export function writeMovements(res) {
  for (const folder of ["anim", "layout"]) {
    for (const file of readdirSync(join(res, folder))) if (/^icon_\w+_\d\.xml$/.test(file)) rmSync(join(res, folder, file));
  }
  const write = (name, round, animations) =>
    animations.forEach((animation, index) => {
      const file = `icon_${name}_${index + 1}`;
      writeFileSync(join(res, "anim", `${file}.xml`), animation);
      writeFileSync(join(res, "layout", `${file}.xml`), layout(file, round));
    });
  const each = (count, draw) => Array.from({ length: count }, (_, index) => draw(index));
  for (const [name, one] of Object.entries(FALLS)) write(name, one.round, each(FALLING, (index) => fall(one, index)));
  write("striking", STRIKE.round, each(STRIKE.steps, (index) => strike(STRIKE, index)));
}
