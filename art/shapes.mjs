// What the packs have in common: where things are, in a square of 48.

/** Of the sun alone. */
export const SUN = { x: 24, y: 24 };
/** Of the sun behind a cloud. Where the moon is instead, Moon.kt says. */
export const SMALL_SUN = { x: 34.5, y: 13.5 };

/** Circles from left to right, on a flat base. The ones at the side touch it. */
export const CLOUD = { base: 41, circles: [[10.5, 32.5, 8.5], [20.5, 25, 12], [32.5, 32.3, 8.7]] };
/** With room below it for what falls. */
export const HIGH_CLOUD = { base: 29, circles: [[11.5, 22, 7], [20.5, 16.6, 9.6], [31.5, 22, 7]] };
/** Behind CLOUD. */
export const BACK_CLOUD = { base: 30, circles: [[25, 24, 6], [32.5, 17, 7.8], [40.5, 24, 6]] };

/** Between a cloud and what ends at it, in the packs whose clouds don't cover what is behind them. */
export const GAP = 2.4;

const n = (value) => String(Math.round(value * 100) / 100);

export const circle = (x, y, r) => `M${n(x - r)},${n(y)}a${n(r)},${n(r)} 0 1,0 ${n(2 * r)},0a${n(r)},${n(r)} 0 1,0 ${n(-2 * r)},0Z`;

/** A circle around a point such as [SUN]. */
export const disc = ({ x, y }, r) => circle(x, y, r);

export const line = (x1, y1, x2, y2) => `M${n(x1)},${n(y1)}L${n(x2)},${n(y2)}`;

/** Lines around a point, from one radius to another. */
export const rays = ({ x, y }, from, to, count = 8) =>
  Array.from({ length: count }, (_, index) => {
    const angle = (index * 2 * Math.PI) / count;
    const [c, s] = [Math.cos(angle), Math.sin(angle)];
    return line(x + from * c, y + from * s, x + to * c, y + to * s);
  }).join("");

/** A drop with its tip up, leaning as rain does. */
export function drop(x, y, r, lean = 0.35) {
  const tip = [x + lean * r * 3, y - r * 2.6];
  return `M${n(tip[0])},${n(tip[1])}C${n(x + r * 0.55)},${n(y - r * 1.3)} ${n(x + r)},${n(y - r * 0.7)} ${n(x + r)},${n(y)}a${n(r)},${n(r)} 0 1,1 ${n(-2 * r)},0C${n(x - r)},${n(y - r * 0.9)} ${n(tip[0] - r * 1.1)},${n(tip[1] + r * 1.4)} ${n(tip[0])},${n(tip[1])}Z`;
}

/** A slanted drop from its tip down, as long as a drop that fell far. */
export const streak = (x, y, length) =>
  `M${n(x)},${n(y)}L${n(x - 0.231 * length)},${n(y + 0.988 * length)}A${n(0.21 * length)},${n(0.21 * length)} 0 0,1 ${n(x - 0.609 * length)},${n(y + 0.812 * length)}Z`;

/** Where circle a's outline, clockwise from its left, goes over to circle b's. */
function crossing([ax, ay, ar], [bx, by, br]) {
  const [dx, dy] = [bx - ax, by - ay];
  const d = Math.hypot(dx, dy);
  const along = (ar * ar - br * br + d * d) / (2 * d);
  const across = Math.sqrt(ar * ar - along * along);
  return [ax + (along * dx) / d + (across * dy) / d, ay + (along * dy) / d - (across * dx) / d];
}

const grown = ({ base, circles }, by) => ({ base: base + by, circles: circles.map(([x, y, r]) => [x, y, r + by]) });

const angleOf = ([x, y], [px, py]) => Math.atan2(py - y, px - x);

/** The arcs of a cloud's outline, clockwise: the circle [c] of each, its [start] and [sweep] as angles, and the point it ends at. */
function arcsOf({ base, circles }) {
  const points = [[circles[0][0], base]];
  for (let i = 1; i < circles.length; i++) points.push(crossing(circles[i - 1], circles[i]));
  points.push([circles.at(-1)[0], base]);
  return circles.map((c, i) => {
    const [start, end] = [angleOf(c, points[i]), angleOf(c, points[i + 1])];
    return { c, start, sweep: (end - start + 4 * Math.PI) % (2 * Math.PI), to: points[i + 1] };
  });
}

/** The outline of a cloud, clockwise, larger by [by]. */
export function cloudPath(cloud, by = 0) {
  const outline = grown(cloud, by);
  const arcs = arcsOf(outline).map(
    ({ c: [, , r], sweep, to }) => `A${n(r)},${n(r)} 0 ${sweep > Math.PI ? 1 : 0},1 ${n(to[0])},${n(to[1])}`,
  );
  return `M${n(outline.circles[0][0])},${n(outline.base)}${arcs.join("")}Z`;
}

export const isInCloud = ({ base, circles }, x, y) => {
  if (circles.some(([cx, cy, r]) => Math.hypot(x - cx, y - cy) < r)) return true;
  const [left, right] = [circles[0], circles.at(-1)];
  return x > left[0] && x < right[0] && y < base && y > Math.max(left[1], right[1]);
};

/** The square without a cloud larger by [by]: what may be seen of something behind it. */
export const around = (cloud, by) => {
  const { base, circles } = grown(cloud, by);
  // The other way around than the square, so that the two leave a hole.
  const flipped = cloudPath({ base, circles: circles.map(([x, y, r]) => [48 - x, y, r]).reverse() });
  return `M0,0H48V48H0Z${mirror(flipped)}`;
};

/** A path of M, A with absolute numbers and Z, from right to left. */
const mirror = (path) =>
  path
    .replace(/M([-\d.]+),/g, (_, x) => `M${n(48 - x)},`)
    .replace(/A([-\d.]+),([-\d.]+) 0 (\d),1 ([-\d.]+),/g, (_, rx, ry, large, x) => `A${rx},${ry} 0 ${large},0 ${n(48 - x)},`);

/** Arcs of a circle that lie outside of a cloud larger by [by], for lines that end where the cloud begins. */
export function arcOutside([x, y, r], cloud, by, [from, to] = [0, 2 * Math.PI]) {
  const front = grown(cloud, by);
  const steps = 720;
  const at = (i) => from + ((to - from) * i) / steps;
  const isOut = (i) => !isInCloud(front, x + r * Math.cos(at(i)), y + r * Math.sin(at(i)));
  const point = (i) => `${n(x + r * Math.cos(at(i)))},${n(y + r * Math.sin(at(i)))}`;
  const isWhole = Math.abs(to - from - 2 * Math.PI) < 1e-9;
  let first = 0;
  if (isWhole) while (first < steps && isOut(first)) first++;
  let path = "";
  let start = null;
  for (let k = 0; k <= steps; k++) {
    const i = first + k;
    if (isOut(i) && k < steps) {
      start ??= i;
    } else if (start !== null) {
      const large = at(i) - at(start) > Math.PI ? 1 : 0;
      path += `M${point(start)}A${n(r)},${n(r)} 0 ${large},1 ${point(i)}`;
      start = null;
    }
  }
  return path;
}

/** The lines of a cloud that lie outside of another in front of it. */
export function cloudOutside(cloud, front, by) {
  const arcs = arcsOf(cloud).map(({ c, start, sweep }) => arcOutside(c, front, by, [start, start + sweep]));
  const grownFront = grown(front, by);
  const [left, right] = [cloud.circles[0][0], cloud.circles.at(-1)[0]];
  let x = right;
  while (x > left && !isInCloud(grownFront, x, cloud.base)) x -= 0.05;
  return joined(arcs.join("") + (x < right ? line(right, cloud.base, x, cloud.base) : ""));
}

/** Pieces of which one ends where the next begins, as one. */
const joined = (path) => {
  const pieces = path.split(/(?=M)/);
  let result = pieces[0];
  for (const piece of pieces.slice(1)) {
    const [, start] = piece.match(/^M([-\d.]+,[-\d.]+)/);
    const [px, py] = start.split(",").map(Number);
    const [qx, qy] = result.match(/([-\d.]+),([-\d.]+)$/).slice(1).map(Number);
    result += Math.hypot(px - qx, py - qy) < 0.1 ? piece.slice(start.length + 1) : piece;
  }
  return result;
};

export function raysOutside(center, from, to, cloud, by) {
  const front = grown(cloud, by);
  return rays(center, from, to)
    .split(/(?=M)/)
    .filter((ray) => {
      const [x1, y1, x2, y2] = ray.match(/-?[\d.]+/g).map(Number);
      return !isInCloud(front, x1, y1) && !isInCloud(front, x2, y2);
    })
    .join("");
}
