// Turns shapes into a VectorDrawable or an SVG.

const fillXml = ({ from, to, colors }) => `
        <aapt:attr name="android:fillColor">
            <gradient
                android:endColor="${colors[1]}"
                android:endX="${to[0]}"
                android:endY="${to[1]}"
                android:startColor="${colors[0]}"
                android:startX="${from[0]}"
                android:startY="${from[1]}"
                android:type="linear" />
        </aapt:attr>`;

function pathXml({ d, fill, stroke, width, alpha }) {
  const isGradient = typeof fill === "object";
  const attributes = [
    fill && !isGradient && `android:fillColor="${fill}"`,
    alpha && `android:${fill ? "fill" : "stroke"}Alpha="${alpha}"`,
    `android:pathData="${d}"`,
    stroke && `android:strokeWidth="${width}"`,
    stroke && `android:strokeColor="${stroke}"`,
    stroke && 'android:strokeLineCap="round"',
    stroke && 'android:strokeLineJoin="round"',
  ].filter(Boolean);
  const open = `    <path\n        ${attributes.join("\n        ")}`;
  return isGradient ? `${open}>${fillXml(fill)}\n    </path>` : `${open} />`;
}

/** Those with a [clip] are only seen within it. */
export function vectorOf(shapes) {
  const paths = shapes.map((shape) =>
    shape.clip
      ? `    <group>\n    <clip-path android:pathData="${shape.clip}" />\n${pathXml(shape)}\n    </group>`
      : pathXml(shape),
  );
  const isGradient = shapes.some(({ fill }) => typeof fill === "object");
  return `<?xml version="1.0" encoding="utf-8"?>
<vector xmlns:android="http://schemas.android.com/apk/res/android"${isGradient ? '\n    xmlns:aapt="http://schemas.android.com/aapt"' : ""}
    android:width="64dp"
    android:height="64dp"
    android:viewportWidth="48"
    android:viewportHeight="48">
${paths.join("\n")}
</vector>
`;
}

export const svgOf = (content) => {
  const inside = typeof content === "string" ? content : content.map(shapeSvg).join("");
  return `<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 48 48" width="256" height="256">${inside}</svg>`;
};

let count = 0;
function shapeSvg({ d, fill, stroke, width, alpha, clip }) {
  const id = `s${count++}`;
  let defs = "";
  let paint = fill ?? "none";
  if (typeof fill === "object") {
    paint = `url(#${id})`;
    const [[x1, y1], [x2, y2]] = [fill.from, fill.to];
    defs += `<linearGradient id="${id}" gradientUnits="userSpaceOnUse" x1="${x1}" y1="${y1}" x2="${x2}" y2="${y2}"><stop stop-color="${fill.colors[0]}"/><stop offset="1" stop-color="${fill.colors[1]}"/></linearGradient>`;
  }
  if (clip) defs += `<clipPath id="c${id}"><path d="${clip}"/></clipPath>`;
  const line = stroke ? ` stroke="${stroke}" stroke-width="${width}" stroke-linecap="round" stroke-linejoin="round"` : "";
  return `<defs>${defs}</defs><path d="${d}" fill="${paint}"${line}${alpha ? ` opacity="${alpha}"` : ""}${clip ? ` clip-path="url(#c${id})"` : ""}/>`;
}
