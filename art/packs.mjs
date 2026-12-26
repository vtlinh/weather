// The look of each pack. A vector pack is a list of shapes per part, a picture pack a piece of SVG.
import {
  around, arcOutside, BACK_CLOUD, circle, CLOUD, cloudOutside, cloudPath, drop, HIGH_CLOUD, isInCloud, line, rays,
  raysOutside, SMALL_SUN, streak, SUN,
} from "./shapes.mjs";

/** In the order of IconPart. */
export const PARTS = [
  "sun_rays", "sun", "small_rays", "small_sun", "cloud", "back_cloud", "front_cloud", "high_cloud", "fog", "more_fog",
  "light_rain", "rain", "snow", "storm_rain", "bolt", "possible_rays", "possible_sun", "possible_cloud",
  "possible_rain", "possible_snow", "moon",
];

/** What falls, each on its own, in the order in which they fall. */
const falling = (at, draw) => ({ each: at.map((place) => draw([place])) });

/** How far down lightning has come at each step, before all of it shows. */
const STEPS = [35, 39, 43];
/** The [bolt] on its way down along its zigzag. */
const striking = (bolt) => {
  const above = (y) => `M0,0H48V${y}H0Z`;
  const cut = (y) =>
    typeof bolt === "string"
      ? `<defs><clipPath id="above"><path d="${above(y)}"/></clipPath></defs><g clip-path="url(#above)">${bolt}</g>`
      : bolt.map((shape) => ({ ...shape, clip: above(y) }));
  return { each: [...STEPS.map(cut), bolt] };
};

// Where what falls is. Those next to each other don't fall one right after the other.
const LIGHT_RAIN = [[15.5, 35.5], [27.5, 35.5]];
const RAIN = [[9.5, 39.5], [27.5, 35.5], [15.5, 35.5], [33.5, 39.5], [21.5, 39.5]];
const STORM_RAIN = [[10.8, 36], [32.4, 36]];
// The lower flake follows the one above it, which would overtake it otherwise.
const SNOW = [[12.8, 35], [12.8, 43.6], [21.5, 39.3], [30.2, 35], [30.2, 43.6]];
const FOG = [[9, 34, 34], [9, 44, 30]];
const MORE_FOG = [[14, 39, 39]];
const BOLT = "M23.2,25.5L14.8,37.2H20.2L17.8,46.5L27.6,34H21.8L25.6,25.5Z";
const MOON = [24, 24, 23];
/** The moon's dark spots, which tell a full moon from a sun. */
const SEAS = [[16.6, 16.2, 6.9], [32.3, 24.5, 4.6], [19.4, 34.4, 3.9]];

const same = (paths) => paths.join("");
const drops = (at, r) => same(at.map(([x, y]) => drop(x, y + 3, r)));
const strokes = (at, long, lean = 1.6) => same(at.map(([x, y]) => line(x + lean, y - long / 2, x - lean, y + long / 2)));
const dots = (at, r) => same(at.map(([x, y]) => circle(x, y, r)));
const balls = (circles) => same(circles.map(([x, y, r]) => circle(x, y, r)));
const levels = (at) => same(at.map(([x1, y, x2]) => line(x1, y, x2, y)));
const star = (at, r) =>
  same(at.flatMap(([x, y]) => [0, 60, 120].map((angle) => {
    const [c, s] = [Math.cos((angle * Math.PI) / 180) * r, Math.sin((angle * Math.PI) / 180) * r];
    return line(x - c, y - s, x + c, y + s);
  })));

/** The first look, whose cloud has a tail and three drops of different sizes. */
function classic(isLight) {
  const cloud = (size, left, top) => {
    const ball = (x, y, r, colors) => ({
      d: circle(left + x * size, top + y * size, r * size),
      fill: { from: [0, top + (y - r) * size], to: [0, top + (y + r) * size], colors },
    });
    const tail = [[12.2, 40.5], [48, 40.5], [38, 34.5], [22, 26]].map(([x, y]) => `${left + x * size},${top + y * size}`);
    const colors = isLight
      ? [["#A3BCDA", "#8AAACF"], ["#9BB7D6", "#82A4CC"], ["#97B4D4", "#7EA1CA"], ["#9EB8D7", "#7FA1CB"]]
      : [["#E3EDF9", "#C3D6EC"], ["#D9E6F5", "#B9CFE8"], ["#D3E2F3", "#B4CBE6"], ["#DCE8F6", "#B6CCE7"]];
    return [
      ball(14.7, 15, 10.5, colors[0]),
      ball(12.2, 28.5, 12, colors[1]),
      ball(35.6, 30.5, 8.7, colors[2]),
      { d: `M${tail.join("L")}Z`, fill: isLight ? "#82A4CC" : "#BACFE8" },
      ball(22.4, 26, 14.5, colors[3]),
    ];
  };
  const sun = "#F5B940";
  // The possible rain and snow are smaller, with room for the sun.
  const smaller = (at) => at.map(([x, y, size]) => [x * 0.86, y * 0.86 + 6.72, size * 0.86]);
  const drizzle = [[17, 28.5, 10], [37, 28.5, 11], [28, 29.5, 16]];
  const snowfall = [[14, 33, 2.4], [30, 43.5, 2.4], [24, 36, 2.4], [18.5, 43, 2.4], [34, 33, 2.4]];
  const flakes = (at) => falling(at, (flake) => [{ d: balls(flake), fill: snow }]);
  const streaks = (tips) => falling(tips, ([tip]) => [{ d: streak(...tip), fill: "#5B87BC" }]);
  const snow = isLight ? "#729ECA" : "#FFFFFF";
  const mist = isLight ? "#7796B9" : "#A9BDD3";
  return {
    sun_rays: [{ d: rays(SUN, 15.4, 20.35), stroke: sun, width: 2.42 }],
    sun: [{ d: circle(24, 24, 10.45), fill: sun }],
    ...behind([{ d: rays(SMALL_SUN, 8.68, 11.47), stroke: sun, width: 1.36 }], [{ d: circle(34.5, 13.5, 5.89), fill: sun }]),
    moon: [
      { d: circle(...MOON), fill: isLight ? "#E0B04A" : "#F3E3B0" },
      { d: balls(SEAS), fill: "#000000", alpha: 0.14 },
    ],
    back_cloud: null,
    front_cloud: cloud(1, 0, 0),
    cloud: cloud(0.86, 1, 8.36),
    high_cloud: cloud(0.66, 8, -1.84),
    light_rain: streaks(drizzle),
    possible_cloud: cloud(0.86 * 0.66, 0.86 * 8, 0.86 * -1.84 + 6.72),
    possible_rain: streaks(smaller(drizzle)),
    possible_snow: flakes(smaller(snowfall)),
    storm_rain: streaks([[14, 29, 11], [40, 29, 13]]),
    rain: streaks([[14, 28.5, 11], [31, 28.5, 14], [22, 29.5, 17], [40, 28.5, 17]]),
    snow: flakes(snowfall),
    bolt: [{ d: "M26,27L17,38H23L19,47L31,34.5H25L30,27Z", fill: sun }],
    fog: [{ d: levels([[9, 31.5, 37], [9, 43.5, 33]]), stroke: mist, width: 2.8 }],
    more_fog: [{ d: levels([[14, 37.5, 42]]), stroke: mist, width: 2.8 }],
  };
}

/** The same sun behind either cloud, which hides what is behind it. */
const behind = (small_rays, small_sun) => ({ small_rays, small_sun, possible_rays: small_rays, possible_sun: small_sun });

/** One flat color each, and a sun with a halo instead of rays. */
function simple(isLight) {
  const cloud = isLight ? "#8FA9C6" : "#E4ECF5";
  const sun = "#FFC531";
  const rain = isLight ? "#2F86E0" : "#4DA6FF";
  const wide = { base: 41, circles: [[11, 32, 9], [23, 26.5, 12], [32.5, 33.5, 7.5]] };
  const wideHigh = { base: 29, circles: [[11.5, 21.5, 7.5], [20.5, 17.5, 10], [30.5, 22.8, 6.2]] };
  return {
    sun_rays: [{ d: circle(24, 24, 20), fill: sun, alpha: 0.32 }],
    sun: [{ d: circle(24, 24, 14), fill: sun }],
    ...behind([{ d: circle(34.5, 13.5, 12.6), fill: sun, alpha: 0.32 }], [{ d: circle(34.5, 13.5, 9), fill: sun }]),
    moon: [
      { d: circle(...MOON), fill: isLight ? "#E5B544" : "#FFE9A8" },
      { d: balls(SEAS), fill: "#000000", alpha: 0.12 },
    ],
    back_cloud: [{ d: cloudPath(BACK_CLOUD), fill: isLight ? "#BCCBDC" : "#8FA3BA" }],
    cloud: [{ d: cloudPath(wide), fill: cloud }],
    high_cloud: [{ d: cloudPath(wideHigh), fill: cloud }],
    rainAt: (at) => [{ d: strokes(at, 6, 0), stroke: rain, width: 3.2 }],
    snowAt: (at) => [{ d: dots(at, 2.3), fill: isLight ? "#6FB1EA" : "#FFFFFF" }],
    bolt: [{ d: BOLT, fill: isLight ? "#F5A800" : sun }],
    fogAt: (at) => [{ d: levels(at), stroke: cloud, width: 3.2 }],
  };
}

/** Lines only. One doesn't see through a cloud, so what is behind it ends at it. */
const outlined = ({ width, sun, cloud, back, rain, snow, bolt }) => {
  const gap = 2.4;
  const stroke = (d, color) => [{ d, stroke: color, width }];
  const hidden = (front) => [
    stroke(raysOutside(SMALL_SUN, 9.8, 12.6, front, gap), sun),
    stroke(arcOutside([34.5, 13.5, 7.2], front, gap), sun),
  ];
  const [small_rays, small_sun] = hidden(CLOUD);
  const [possible_rays, possible_sun] = hidden(HIGH_CLOUD);
  return {
    sun_rays: stroke(rays(SUN, 15.5, 20.2), sun),
    sun: stroke(circle(24, 24, 10), sun),
    small_rays,
    small_sun,
    possible_rays,
    possible_sun,
    moon: null,
    back_cloud: stroke(cloudOutside(BACK_CLOUD, CLOUD, gap), back),
    cloud: stroke(cloudPath(CLOUD), cloud),
    high_cloud: stroke(cloudPath(HIGH_CLOUD), cloud),
    rainAt: (at) => stroke(strokes(at, 6.5), rain),
    snowAt: (at) => [{ d: star(at, 3), stroke: snow, width: Math.min(width, 1.5) }],
    bolt: stroke("M23,32L17.5,39H23.5L19,46", bolt),
    fogAt: (at) => stroke(levels(at), back),
  };
};

const lines = (isLight) =>
  outlined({
    width: 2.3,
    sun: isLight ? "#E39A00" : "#FFC94D",
    cloud: isLight ? "#4A6785" : "#E8F0F8",
    back: isLight ? "#8AA0B8" : "#93A9C1",
    rain: isLight ? "#1F7ADB" : "#5DB3FF",
    snow: isLight ? "#4C9FE0" : "#BFE3FF",
    bolt: isLight ? "#E39A00" : "#FFC94D",
  });

/** Of one color, which the widget gives them: that of its texts. */
const ONE = "#FFFFFF";
const fine = () => outlined({ width: 1.6, sun: ONE, cloud: ONE, back: ONE, rain: ONE, snow: ONE, bolt: ONE });

/** Filled shapes, with a gap between one and what is behind it. */
function solid() {
  const gap = 2.4;
  const fill = (d, clip) => [{ d, fill: ONE, clip }];
  const hidden = (front) => [
    [{ d: raysOutside(SMALL_SUN, 10.1, 12.4, front, gap), stroke: ONE, width: 2.4 }],
    fill(circle(34.5, 13.5, 7.8), around(front, gap)),
  ];
  const [small_rays, small_sun] = hidden(CLOUD);
  const [possible_rays, possible_sun] = hidden(HIGH_CLOUD);
  return {
    sun_rays: [{ d: rays(SUN, 16, 20), stroke: ONE, width: 3.2 }],
    sun: fill(circle(24, 24, 11)),
    small_rays,
    small_sun,
    possible_rays,
    possible_sun,
    moon: fill(circle(...MOON)),
    back_cloud: fill(cloudPath(BACK_CLOUD), around(CLOUD, gap)),
    cloud: fill(cloudPath(CLOUD)),
    high_cloud: fill(cloudPath(HIGH_CLOUD)),
    rainAt: (at) => fill(drops(at, 2.5)),
    snowAt: (at) => [{ d: star(at, 2.6), stroke: ONE, width: 1.7 }],
    bolt: [{ d: "M22.8,31.5L15.8,39.6H20.4L18.6,46.8L26.6,37.4H21.9L24.6,31.5Z", fill: ONE }],
    fogAt: (at) => [{ d: levels(at), stroke: ONE, width: 3 }],
  };
}

/** On a grid of 24 by 24, lit from the top left. */
function pixels(isLight) {
  const SIDE = 24;
  const cells = Array.from({ length: SIDE * SIDE }, (_, i) => [i % SIDE, Math.floor(i / SIDE)]);
  const path = (isOn) => {
    let d = "";
    for (let y = 0; y < SIDE; y++) {
      for (let x = 0; x < SIDE; x++) {
        if (!isOn(x, y)) continue;
        let end = x;
        while (end < SIDE && isOn(end, y)) end++;
        d += `M${x * 2},${y * 2}h${(end - x) * 2}v2h-${(end - x) * 2}z`;
        x = end;
      }
    }
    return d;
  };
  const shaded = (isOn, [light, middle, dark]) => {
    const isLit = (x, y) => isOn(x, y) && (!isOn(x, y - 1) || !isOn(x - 1, y));
    const isShady = (x, y) => isOn(x, y) && !isLit(x, y) && (!isOn(x, y + 1) || !isOn(x + 1, y));
    return [
      { d: path((x, y) => isOn(x, y) && !isLit(x, y) && !isShady(x, y)), fill: middle },
      { d: path(isLit), fill: light },
      { d: path(isShady), fill: dark },
    ];
  };
  const cloudOn = (cloud) => (x, y) => isInCloud(cloud, x * 2 + 1, y * 2 + 1);
  const discOn = (cx, cy, r) => (x, y) => Math.hypot(x * 2 + 1 - cx, y * 2 + 1 - cy) < r;
  const grid = (list) => {
    const on = new Set(list.map(([x, y]) => `${x},${y}`));
    return path((x, y) => on.has(`${x},${y}`));
  };
  const turned = (list, cx, cy) =>
    list.flatMap(([x, y]) => [[x, y], [-y, x], [-x, -y], [y, -x]].map(([dx, dy]) => [cx + dx, cy + dy]));
  // Half a cell off, because the sun's middle is where four cells meet.
  const bigRays = turned([[-0.5, -8.5], [0.5, -8.5], [-0.5, -9.5], [0.5, -9.5], [6.5, -6.5], [5.5, -5.5]], 11.5, 11.5);
  const smallRays = turned([[-0.5, -5.5], [0.5, -5.5], [4.5, -4.5]], 16.5, 6.5);
  const sun = ["#FFE27A", "#FFC02E", "#F29A1F"];
  const cloud = isLight ? ["#B9CCE2", "#93AECB", "#6F8DAF"] : ["#FFFFFF", "#DCE7F3", "#A9BED6"];
  const back = isLight ? ["#CBD8E6", "#B4C6D9", "#9DB3CA"] : ["#A7BAD0", "#8BA2BC", "#6F88A5"];
  const rain = isLight ? "#2F86E0" : "#53AEFF";
  const snow = isLight ? "#5FA6E3" : "#FFFFFF";
  const column = ([x, y]) => [[Math.floor(x / 2), Math.floor(y / 2) - 1], [Math.floor(x / 2), Math.floor(y / 2)], [Math.floor(x / 2) - 1, Math.floor(y / 2) + 1]];
  const plus = ([x, y]) => {
    const [cx, cy] = [Math.floor(x / 2), Math.min(22, Math.floor(y / 2))];
    return [[cx, cy], [cx - 1, cy], [cx + 1, cy], [cx, cy - 1], [cx, cy + 1]].filter(([, row]) => row < SIDE);
  };
  const rows = (picture, left, top) =>
    picture.flatMap((cellsOf, y) => [...cellsOf].flatMap((cell, x) => (cell === "#" ? [[left + x, top + y]] : [])));
  const row = ([x1, y, x2]) => cells.filter(([x, cy]) => cy === Math.floor(y / 2) && x * 2 >= x1 - 1 && x * 2 < x2);
  const bolt = rows(["....##", "...##.", "..##..", ".#####", "...##.", "..##..", ".##...", ".#...."], 8, 14);
  return {
    sun_rays: [{ d: grid(bigRays), fill: sun[1] }],
    sun: shaded(discOn(24, 24, 12), sun),
    ...behind([{ d: grid(smallRays), fill: sun[1] }], shaded(discOn(34, 14, 7.6), sun)),
    moon: [
      { d: circle(...MOON), fill: isLight ? "#E8BC55" : "#FFF0BD" },
      { d: balls(SEAS), fill: isLight ? "#CF9F38" : "#E0CB8B" },
    ],
    back_cloud: shaded(cloudOn(BACK_CLOUD), back),
    cloud: shaded(cloudOn(CLOUD), cloud),
    high_cloud: shaded(cloudOn(HIGH_CLOUD), cloud),
    rainAt: (at) => [{ d: grid(at.flatMap(column)), fill: rain }],
    snowAt: (at) => [{ d: grid(at.flatMap(plus)), fill: snow }],
    bolt: [{ d: grid(bolt), fill: "#FFC02E" }],
    fogAt: (at) => [{ d: grid(at.flatMap(row)), fill: cloud[1] }],
  };
}

/** Cut out of colored paper, in layers that throw a shadow on the one below. */
function paper(isLight) {
  const defs = `<filter id="cut" filterUnits="userSpaceOnUse" x="0" y="0" width="48" height="48" color-interpolation-filters="sRGB">
    <feTurbulence type="fractalNoise" baseFrequency="1.1" numOctaves="3" seed="4" result="noise"/>
    <feColorMatrix in="noise" values="0 0 0 0 0  0 0 0 0 0  0 0 0 0 0  .26 0 0 0 -.1" result="fibers"/>
    <feComposite in="fibers" in2="SourceAlpha" operator="in" result="grain"/>
    <feMerge result="sheet"><feMergeNode in="SourceGraphic"/><feMergeNode in="grain"/></feMerge>
    <feOffset in="SourceAlpha" dx="-.25" dy="-.3" result="moved"/>
    <feComposite in="SourceAlpha" in2="moved" operator="out" result="edge"/>
    <feFlood flood-color="#000" flood-opacity=".22"/><feComposite in2="edge" operator="in" result="low"/>
    <feGaussianBlur in="SourceAlpha" stdDeviation=".9"/><feOffset dy=".7"/>
    <feComponentTransfer result="shadow"><feFuncA type="linear" slope=".5"/></feComponentTransfer>
    <feMerge><feMergeNode in="shadow"/><feMergeNode in="sheet"/><feMergeNode in="low"/></feMerge></filter>`;
  const sheet = (d, color) => `<path d="${d}" fill="${color}" filter="url(#cut)"/>`;
  const art = (...sheets) => `<defs>${defs}</defs>${sheets.join("")}`;
  const teeth = ({ x, y }, r, R, count = 16) =>
    `M${Array.from({ length: count * 2 }, (_, i) => {
      const a = (i * Math.PI) / count;
      const radius = i % 2 ? r : R;
      return `${x + radius * Math.cos(a)},${y + radius * Math.sin(a)}`;
    }).join("L")}Z`;
  /** Each sheet lower than the one behind it. */
  const layered = (shape, colors) => {
    const lower = (by) => ({ base: shape.base + by, circles: shape.circles.map(([x, y, r]) => [x, y + by, r]) });
    const cut = cloudPath(shape);
    return `${art(sheet(cut, colors[0]))}<clipPath id="in"><path d="${cut}"/></clipPath><g clip-path="url(#in)">${colors
      .slice(1)
      .map((color, i) => sheet(cloudPath(lower((i + 1) * 4.2)), color))
      .join("")}</g>`;
  };
  const cloud = isLight ? ["#D3E1F0", "#A9C3E0", "#7E9FC6"] : ["#FBF7EE", "#D2E0F0", "#A3BEDD"];
  const sun = ({ x, y }, r) => art(sheet(circle(x, y, r), "#FFB52E"), sheet(circle(x, y, r * 0.68), "#FFD766"));
  const rain = isLight ? "#3E7FC4" : "#5FA4E6";
  const snow = isLight ? "#8FBCE6" : "#F4F9FF";
  const strips = (at) => at.map(([x1, y, x2]) => `<rect x="${x1 - 1}" y="${y - 1.6}" width="${x2 - x1 + 2}" height="3.2" rx=".5" fill="${cloud[1]}" filter="url(#cut)"/>`);
  return {
    sun_rays: art(sheet(teeth(SUN, 15.5, 20.5), "#F0792B")),
    sun: sun(SUN, 13.5),
    ...behind(art(sheet(teeth(SMALL_SUN, 9.6, 13), "#F0792B")), sun(SMALL_SUN, 8.8)),
    moon: art(sheet(circle(24, 24, 22.4), "#F6E3A6"), sheet(circle(16.6, 16.2, 6), "#E9CF83"), sheet(circle(32.3, 25.5, 4.2), "#E9CF83"), sheet(circle(19.4, 34.4, 3.6), "#E9CF83")),
    back_cloud: layered(BACK_CLOUD, isLight ? ["#8EABCD", "#6F90B8"] : ["#8BA9CC", "#6D8DB4"]),
    cloud: layered(CLOUD, cloud),
    high_cloud: layered(HIGH_CLOUD, cloud),
    rainAt: (at) => art(sheet(drops(at, 2.7), rain)),
    snowAt: (at) => art(sheet(same(at.map(([x, y]) => teeth({ x, y }, 1.5, 3.2, 6))), snow)),
    bolt: art(sheet(BOLT, "#FFC23C")),
    fogAt: (at) => art(...strips(at)),
  };
}

/** Two pigments that run into each other, with darker edges where they dried. */
function watercolor(isLight) {
  const wash = (d, [thin, thick, edge], seed, { rough = 1.6, width } = {}) => {
    const id = `w${seed}`;
    const shape = width
      ? `<path d="${d}" fill="none" stroke="#000" stroke-width="${width}" stroke-linecap="round"/>`
      : `<path d="${d}"/>`;
    return `<defs><filter id="${id}" filterUnits="userSpaceOnUse" x="0" y="0" width="48" height="48" color-interpolation-filters="sRGB">
      <feTurbulence type="fractalNoise" baseFrequency=".13" numOctaves="2" seed="${seed}" result="noise"/>
      <feDisplacementMap in="SourceAlpha" in2="noise" scale="${rough * 2}" xChannelSelector="R" yChannelSelector="G" result="wobbly"/>
      <feTurbulence type="fractalNoise" baseFrequency=".055" numOctaves="4" seed="${seed + 20}"/>
      <feColorMatrix values="0 0 0 0 0  0 0 0 0 0  0 0 0 0 0  4.2 0 0 0 -1.55" result="blots"/>
      <feFlood flood-color="${thin}"/><feComposite in2="wobbly" operator="in" result="first"/>
      <feFlood flood-color="${thick}"/><feComposite in2="blots" operator="in"/><feComposite in2="wobbly" operator="in" result="second"/>
      <feGaussianBlur in="wobbly" stdDeviation=".75"/>
      <feComponentTransfer result="within"><feFuncA type="linear" slope="1.75" intercept="-.72"/></feComponentTransfer>
      <feFlood flood-color="${edge}" flood-opacity=".75"/><feComposite in2="wobbly" operator="in"/>
      <feComposite in2="within" operator="out" result="dried"/>
      <feMerge><feMergeNode in="first"/><feMergeNode in="second"/><feMergeNode in="dried"/></feMerge></filter></defs><g filter="url(#${id})">${shape}</g>`;
  };
  const sun = ["#FFD45C", "#FF9F3D", "#F07B2A"];
  const cloud = isLight ? ["#A9C6E6", "#7C93D0", "#5470AE"] : ["#EAF3FC", "#9DBDEB", "#7F9FD6"];
  const back = isLight ? ["#B9B6E2", "#8D93CB", "#6B73AE"] : ["#B0A9E0", "#7C8CCB", "#6472B4"];
  const water = isLight ? ["#4FA0E0", "#2C6FC4", "#1F59A8"] : ["#7CC6FA", "#4490E6", "#3579CF"];
  const ice = isLight ? ["#8FC6EE", "#5D9BDB", "#4683C6"] : ["#FFFFFF", "#C4E2FB", "#A6CDF1"];
  const mist = isLight ? ["#9DB3D2", "#7D92BD", "#6A7EA9"] : ["#D3DEEE", "#A5B7DA", "#8FA3CB"];
  return {
    sun_rays: wash(rays(SUN, 15.8, 20), sun, 3, { width: 2.6, rough: 0.5 }),
    sun: wash(circle(24, 24, 11.2), sun, 8),
    ...behind(wash(rays(SMALL_SUN, 9.9, 12.4), sun, 5, { width: 2, rough: 0.4 }), wash(circle(34.5, 13.5, 8), sun, 11, { rough: 1.2 })),
    moon: wash(circle(24, 24, 22), ["#FFF1C4", "#E7C98A", "#CFAE6C"], 6, { rough: 0.8 }) + wash(balls(SEAS), ["#D9B877", "#C9A562", "#B08C4C"], 10, { rough: 1.2 }),
    back_cloud: wash(cloudPath(BACK_CLOUD), back, 15),
    cloud: wash(cloudPath(CLOUD), cloud, 2),
    high_cloud: wash(cloudPath(HIGH_CLOUD), cloud, 9),
    rainAt: (at) => wash(drops(at, 2.7), water, 4, { rough: 0.7 }),
    snowAt: (at) => wash(dots(at, 2.7), ice, 12, { rough: 1 }),
    bolt: wash(BOLT, sun, 14, { rough: 0.7 }),
    fogAt: (at) => wash(levels(at), mist, 16, { width: 3.2, rough: 1 }),
  };
}

/** Glowing tubes. */
function neon(isLight) {
  const colors = isLight
    ? { sun: "#F08A00", cloud: "#0088D8", back: "#7A4BE0", rain: "#0067E6", snow: "#00A3D6", bolt: "#E0249A" }
    : { sun: "#FFB02E", cloud: "#38D3FF", back: "#A06BFF", rain: "#4C8DFF", snow: "#9BEBFF", bolt: "#FF4FC3" };
  const parts = outlined({ width: 1.9, ...colors });
  const glow = ([{ d, stroke }]) => {
    const tube = (width, color, extra = "") =>
      `<path d="${d}" fill="none" stroke="${color}" stroke-width="${width}" stroke-linecap="round" stroke-linejoin="round" ${extra}/>`;
    const blur = (id, size) => `<filter id="${id}" filterUnits="userSpaceOnUse" x="-6" y="-6" width="60" height="60"><feGaussianBlur stdDeviation="${size}"/></filter>`;
    // Smaller, with room for the glow.
    return `<defs>${blur("far", 1.9)}${blur("near", 0.9)}</defs><g transform="translate(1.2 1.2) scale(.95)">${tube(3.4, stroke, `filter="url(#far)" opacity="${isLight ? 0.4 : 0.85}"`)}${tube(2.6, stroke, `filter="url(#near)" opacity="${isLight ? 0.45 : 0.8}"`)}${tube(1.9, stroke)}${tube(0.8, "#FFFFFF", `opacity="${isLight ? 0.75 : 0.85}"`)}</g>`;
  };
  const lit = (part) => (typeof part === "function" ? (at) => glow(part(at)) : part && glow(part));
  return Object.fromEntries(Object.entries(parts).map(([name, part]) => [name, lit(part)]));
}

/** Panes of glass before a glowing sun. */
function glass(isLight) {
  const pane = (d, top, bottom, { tint = isLight ? "#3F7FCC" : "#EEF5FF", low = isLight ? "#3F7FCC" : "#86B6FF", strong = isLight ? 0.8 : 0.88, weak = isLight ? 0.42 : 0.72 } = {}) => `<defs>
      <linearGradient id="fill" gradientUnits="userSpaceOnUse" x1="14" y1="${top}" x2="26" y2="${bottom}"><stop stop-color="${tint}" stop-opacity="${strong}"/><stop offset="1" stop-color="${low}" stop-opacity="${weak}"/></linearGradient>
      <linearGradient id="edge" gradientUnits="userSpaceOnUse" x1="10" y1="${top}" x2="28" y2="${bottom}"><stop stop-color="#FFF"/><stop offset=".55" stop-color="#FFF" stop-opacity=".35"/><stop offset="1" stop-color="#FFF" stop-opacity=".75"/></linearGradient>
      <filter id="soft"><feGaussianBlur stdDeviation="1.6"/></filter><clipPath id="in"><path d="${d}"/></clipPath></defs>
      <path d="${d}" fill="url(#fill)"/>
      <g clip-path="url(#in)"><path d="${d}" fill="none" stroke="#FFF" stroke-width="3" opacity=".6" filter="url(#soft)"/></g>
      <path d="${d}" fill="none" stroke="url(#edge)" stroke-width=".9"/>${isLight ? `<path d="${d}" fill="none" stroke="#2D66AD" stroke-width=".35" opacity=".7"/>` : ""}`;
  const orb = ({ x, y }, r, [light, middle, deep], glow) => `<defs>
      <radialGradient id="orb" cx="${x - r * 0.35}" cy="${y - r * 0.4}" r="${r * 1.55}" gradientUnits="userSpaceOnUse"><stop stop-color="${light}"/><stop offset=".5" stop-color="${middle}"/><stop offset="1" stop-color="${deep}"/></radialGradient>
      <filter id="glow" x="-60%" y="-60%" width="220%" height="220%"><feGaussianBlur stdDeviation="${r * 0.22}"/></filter></defs>
      ${glow ? `<circle cx="${x}" cy="${y}" r="${r}" fill="${middle}" opacity=".55" filter="url(#glow)"/>` : ""}<circle cx="${x}" cy="${y}" r="${r}" fill="url(#orb)"/>
      <circle cx="${x}" cy="${y}" r="${r - 0.3}" fill="none" stroke="#FFF" stroke-opacity=".45" stroke-width=".6"/>`;
  const halo = ({ x, y }, r) => `<circle cx="${x}" cy="${y}" r="${r}" fill="#FFB13B" fill-opacity=".2" stroke="#FFD07A" stroke-opacity=".6" stroke-width=".7"/>`;
  const sun = ["#FFE58A", "#FFA62B", "#FF5C5C"];
  const beads = (d, colors, y) => `<defs><linearGradient id="b" gradientUnits="userSpaceOnUse" x1="0" y1="${y}" x2="0" y2="${y + 12}"><stop stop-color="${colors[0]}"/><stop offset="1" stop-color="${colors[1]}"/></linearGradient></defs><path d="${d}" fill="url(#b)" stroke="#FFF" stroke-opacity=".7" stroke-width=".5"/>`;
  const water = isLight ? ["#59B4FF", "#1F62E0"] : ["#A5E0FF", "#3D8BFF"];
  const ice = isLight ? ["#A8DAFF", "#4E9BEA"] : ["#FFFFFF", "#A8D8FF"];
  const bars = (at) => at.map(([x1, y, x2], i) => `<defs><linearGradient id="f${i}" gradientUnits="userSpaceOnUse" x1="${x1}" y1="0" x2="${x2}" y2="0"><stop stop-color="${isLight ? "#3F7FCC" : "#E3EFFF"}" stop-opacity=".85"/><stop offset="1" stop-color="${isLight ? "#3F7FCC" : "#E3EFFF"}" stop-opacity=".35"/></linearGradient></defs><rect x="${x1 - 1.5}" y="${y - 1.7}" width="${x2 - x1 + 3}" height="3.4" rx="1.7" fill="url(#f${i})" stroke="#FFF" stroke-opacity=".5" stroke-width=".4"/>`).join("");
  return {
    sun_rays: halo(SUN, 19),
    sun: orb(SUN, 13, sun, true),
    ...behind(halo(SMALL_SUN, 12.6), orb(SMALL_SUN, 9, sun, true)),
    moon: orb({ x: 24, y: 24 }, 22.6, ["#FFFFFF", "#E7DDF8", "#A99AE0"], false) + `<path d="${balls(SEAS)}" fill="#6B57B8" opacity=".22"/>`,
    back_cloud: pane(cloudPath(BACK_CLOUD), 11, 30, { tint: isLight ? "#6B6FD0" : "#8E9BE8", strong: 0.75, weak: 0.4 }),
    cloud: pane(cloudPath(CLOUD), 15, 41),
    high_cloud: pane(cloudPath(HIGH_CLOUD), 8, 29),
    rainAt: (at) => beads(drops(at, 2.6), water, 32),
    snowAt: (at) => beads(dots(at, 2.6), ice, 33),
    bolt: beads(BOLT, ["#FFF0A0", "#FF9A2B"], 30),
    fogAt: (at) => bars(at),
  };
}

/** Puffy and smooth, lit from the top left. */
function round(isLight) {
  const puff = (d, [light, middle, dark], size, width) => {
    const paint = width
      ? `<path d="${d}" fill="none" stroke="${middle}" stroke-width="${width}" stroke-linecap="round"/>`
      : `<path d="${d}" fill="${middle}"/>`;
    return `<defs><filter id="p" filterUnits="userSpaceOnUse" x="-2" y="-2" width="52" height="52" color-interpolation-filters="sRGB">
      <feGaussianBlur in="SourceAlpha" stdDeviation="${size}" result="b1"/><feOffset in="b1" dx="${-size * 0.9}" dy="${-size * 1.1}" result="up"/>
      <feFlood flood-color="${dark}"/><feComposite in2="up" operator="out"/><feComposite in2="SourceAlpha" operator="in" result="shade"/>
      <feOffset in="b1" dx="${size * 0.8}" dy="${size}" result="down"/>
      <feFlood flood-color="${light}"/><feComposite in2="down" operator="out"/><feComposite in2="SourceAlpha" operator="in" result="shine"/>
      <feGaussianBlur in="SourceAlpha" stdDeviation="${size * 0.55}" result="b2"/>
      <feSpecularLighting in="b2" surfaceScale="${size * 2.2}" specularConstant=".7" specularExponent="26" lighting-color="#FFF" result="spot"><feDistantLight azimuth="235" elevation="52"/></feSpecularLighting>
      <feComposite in="spot" in2="SourceAlpha" operator="in" result="gloss"/>
      <feMerge><feMergeNode in="SourceGraphic"/><feMergeNode in="shade"/><feMergeNode in="shine"/><feMergeNode in="gloss"/></feMerge></filter></defs><g filter="url(#p)">${paint}</g>`;
  };
  /** Each ball of the cloud by itself, so that they bulge. */
  const cloud = (shape, colors) => {
    const [light, middle, dark] = colors;
    const balls = shape.circles
      .map(([x, y, r], i) => [`<radialGradient id="g${i}" gradientUnits="userSpaceOnUse" cx="${x - r * 0.35}" cy="${y - r * 0.45}" r="${r * 1.5}"><stop stop-color="${light}"/><stop offset=".55" stop-color="${middle}"/><stop offset="1" stop-color="${dark}"/></radialGradient>`, `<circle cx="${x}" cy="${y}" r="${r}" fill="url(#g${i})"/>`]);
    const [left, big, right] = balls;
    const id = "c";
    return `<defs>${balls.map(([gradient]) => gradient).join("")}
      <clipPath id="${id}"><path d="${cloudPath(shape)}"/></clipPath>
      <linearGradient id="low" x1="0" y1="0" x2="0" y2="1"><stop offset=".55" stop-color="${dark}" stop-opacity="0"/><stop offset="1" stop-color="${dark}"/></linearGradient>
      <filter id="s" x="-40%" y="-40%" width="180%" height="180%"><feGaussianBlur stdDeviation="1.3"/></filter></defs>
      <g clip-path="url(#${id})"><path d="${cloudPath(shape)}" fill="${middle}"/>${big[1]}
      <circle cx="${shape.circles[0][0]}" cy="${shape.circles[0][1]}" r="${shape.circles[0][2]}" fill="${dark}" opacity=".55" filter="url(#s)"/>${left[1]}
      <circle cx="${shape.circles[2][0]}" cy="${shape.circles[2][1]}" r="${shape.circles[2][2]}" fill="${dark}" opacity=".55" filter="url(#s)"/>${right[1]}
      <path d="${cloudPath(shape)}" fill="url(#low)" opacity=".8"/></g>`;
  };
  const sun = ["#FFF2A6", "#FFC22E", "#F08A12"];
  const colors = isLight ? ["#EAF3FD", "#A9C4E4", "#6D93C4"] : ["#FFFFFF", "#DCE8F7", "#93B2DA"];
  const back = isLight ? ["#A9BEDA", "#7F9CC2", "#5B7BA6"] : ["#C3D3EA", "#8FA9CC", "#627FA8"];
  const water = ["#BFE4FF", "#48A0F5", "#1F66CC"];
  const ice = isLight ? ["#FFFFFF", "#A5CDF2", "#5E97D2"] : ["#FFFFFF", "#E8F3FF", "#A4C4E8"];
  return {
    sun_rays: puff(rays(SUN, 16.3, 19.8), sun, 0.7, 3.4),
    sun: puff(circle(24, 24, 11.6), sun, 2.4),
    ...behind(puff(rays(SMALL_SUN, 10.3, 12.3), sun, 0.5, 2.5), puff(circle(34.5, 13.5, 8.2), sun, 1.8)),
    moon: puff(circle(24, 24, 22.6), ["#FFFBE6", "#F0DFAE", "#C9AC6A"], 4) + SEAS.map(([x, y, r]) => `<circle cx="${x}" cy="${y}" r="${r}" fill="#B99A58" opacity=".35"/><circle cx="${x + 0.5}" cy="${y + 0.6}" r="${r - 0.5}" fill="#E2CB92" opacity=".8"/>`).join(""),
    back_cloud: cloud(BACK_CLOUD, back),
    cloud: cloud(CLOUD, colors),
    high_cloud: cloud(HIGH_CLOUD, colors),
    rainAt: (at) => puff(drops(at, 2.8), water, 0.7),
    snowAt: (at) => puff(dots(at, 2.8), ice, 0.8),
    bolt: puff(BOLT, sun, 0.8),
    fogAt: (at) => puff(levels(at), colors, 0.8, 3.6),
  };
}

/** Most packs use the same parts in more than one icon, and draw what falls in the same places. */
export const partsOf = (draw, isLight) => {
  const { rainAt, snowAt, fogAt, ...own } = draw(isLight);
  const parts = {
    front_cloud: own.cloud,
    ...(rainAt && {
      light_rain: falling(LIGHT_RAIN, rainAt),
      rain: falling(RAIN, rainAt),
      storm_rain: falling(STORM_RAIN, rainAt),
    }),
    ...(snowAt && { snow: falling(SNOW, snowAt) }),
    ...(fogAt && { fog: fogAt(FOG), more_fog: fogAt(MORE_FOG) }),
    ...own,
  };
  return {
    possible_cloud: parts.high_cloud,
    possible_rain: parts.light_rain,
    possible_snow: parts.snow,
    ...parts,
    bolt: striking(parts.bolt),
  };
};

/** By the names of IconPack. */
export const PACKS = { classic, simple, lines, fine, solid, paper, watercolor, pixels, neon, glass, round };
