// Turns shapes into a VectorDrawable, and SVG elements into an SVG.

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

/** In pixels, which are 64dp in the folder for the sharpest screens. */
export const PICTURE_SIZE = 256;

export const svgOf = (inside) =>
  `<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 48 48" width="${PICTURE_SIZE}" height="${PICTURE_SIZE}">${inside}</svg>`;
