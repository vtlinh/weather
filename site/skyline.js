// Draws Manhattan from across the river, for a weather and a height of the sun.

/** The same numbers every time, so the city doesn't change when the window is resized. */
export function randomFrom(seed) {
  return () => {
    seed = (seed + 0x6d2b79f5) | 0;
    let t = Math.imul(seed ^ (seed >>> 15), 1 | seed);
    t = (t + Math.imul(t ^ (t >>> 7), 61 | t)) ^ t;
    return ((t ^ (t >>> 14)) >>> 0) / 4294967296;
  };
}

const mix = (a, b, share) => a.map((value, i) => value + (b[i] - value) * share);
const css = (color, alpha = 1) => `rgba(${color.map(Math.round).join(",")},${alpha})`;
const clamp = (value, low = 0, high = 1) => Math.min(high, Math.max(low, value));

/** Top, middle and horizon of a clear sky, by the sun's height in degrees. */
const SKIES = [
  [-14, [6, 11, 28], [18, 30, 64], [66, 68, 104]],
  [-6, [16, 27, 62], [54, 58, 108], [150, 92, 104]],
  [0, [38, 66, 120], [140, 112, 140], [240, 150, 96]],
  [8, [52, 108, 172], [118, 160, 200], [236, 204, 168]],
  [25, [38, 104, 182], [92, 156, 214], [172, 206, 230]],
];

/** How far each weather greys the sky, and how much haze it puts between the buildings. */
const AIR = {
  "clear": { grey: 0, haze: 0.1, clouds: 0 },
  "partly-cloudy": { grey: 0.12, haze: 0.14, clouds: 9 },
  "cloudy": { grey: 0.72, haze: 0.26, clouds: 24 },
  "fog": { grey: 0.92, haze: 0.62, clouds: 0 },
  "light-rain": { grey: 0.8, haze: 0.22, clouds: 22 },
  "rain": { grey: 0.88, haze: 0.28, clouds: 26 },
  "snow": { grey: 0.88, haze: 0.3, clouds: 16 },
  "thunderstorm": { grey: 0.94, haze: 0.2, clouds: 30 },
};

function skyColors(condition, sun) {
  let upper = SKIES.findIndex(([height]) => sun < height);
  if (upper === -1) upper = SKIES.length - 1;
  const [above, below] = [SKIES[upper], SKIES[Math.max(0, upper - 1)]];
  const share = above === below ? 0 : clamp((sun - below[0]) / (above[0] - below[0]));
  const light = clamp((sun + 10) / 25);
  const stormy = condition === "thunderstorm" ? 0.55 : 1;
  const overcast = [
    mix([20, 25, 36], [112, 126, 142], light * stormy),
    mix([30, 36, 48], [142, 154, 168], light * stormy),
    mix([52, 56, 68], [176, 185, 195], light * stormy),
  ];
  return [1, 2, 3].map((i) => mix(mix(below[i], above[i], share), overcast[i - 1], AIR[condition].grey));
}

// Each landmark in a box from 0 to 1 across and from 0 (street) to 1 (tip) up. `at` is where along the skyline its
// middle stands, `width` and `height` are shares of the skyline's height.
const LANDMARKS = [
  { name: "One World Trade Center", at: 0.1, width: 0.16, height: 0.94,
    shape: [[0, 0], [0.04, 0.1], [0.2, 0.76], [0.46, 0.76], [0.48, 1], [0.52, 1], [0.54, 0.76], [0.8, 0.76], [0.96, 0.1], [1, 0]] },
  { name: "Woolworth Building", at: 0.225, width: 0.1, height: 0.5,
    shape: [[0, 0], [0, 0.6], [0.25, 0.6], [0.25, 0.84], [0.5, 1], [0.75, 0.84], [0.75, 0.6], [1, 0.6], [1, 0]] },
  { name: "Edge at Hudson Yards", at: 0.35, width: 0.13, height: 0.68,
    shape: [[0, 0], [0.05, 0.86], [0.75, 1], [0.8, 0.78], [1, 0.76], [0.84, 0.72], [0.95, 0]] },
  { name: "Empire State Building", at: 0.5, width: 0.22, height: 1,
    shape: [[0, 0], [0, 0.2], [0.1, 0.2], [0.1, 0.32], [0.2, 0.32], [0.2, 0.68], [0.28, 0.68], [0.28, 0.74], [0.36, 0.74],
      [0.36, 0.78], [0.43, 0.8], [0.45, 0.87], [0.485, 0.89], [0.49, 1], [0.51, 1], [0.515, 0.89], [0.55, 0.87], [0.57, 0.8],
      [0.64, 0.78], [0.64, 0.74], [0.72, 0.74], [0.72, 0.68], [0.8, 0.68], [0.8, 0.32], [0.9, 0.32], [0.9, 0.2], [1, 0.2], [1, 0]] },
  { name: "Chrysler Building", at: 0.66, width: 0.14, height: 0.86,
    shape: [[0, 0], [0, 0.3], [0.14, 0.3], [0.14, 0.66], [0.2, 0.72], [0.3, 0.78], [0.38, 0.82], [0.44, 0.86], [0.485, 0.9],
      [0.5, 1], [0.515, 0.9], [0.56, 0.86], [0.62, 0.82], [0.7, 0.78], [0.8, 0.72], [0.86, 0.66], [0.86, 0.3], [1, 0.3], [1, 0]] },
  { name: "Citigroup Center", at: 0.78, width: 0.12, height: 0.62, shape: [[0, 0], [0, 0.84], [1, 1], [1, 0]] },
  { name: "432 Park Avenue", at: 0.865, width: 0.06, height: 0.92, shape: [[0, 0], [0, 1], [1, 1], [1, 0]] },
  { name: "Central Park Tower", at: 0.95, width: 0.08, height: 0.96,
    shape: [[0, 0], [0, 0.72], [0.12, 0.72], [0.12, 1], [0.85, 1], [0.85, 0.62], [1, 0.62], [1, 0]] },
];

function tower(context, left, ground, width, height, shape) {
  context.beginPath();
  for (const [x, y] of shape) context.lineTo(left + x * width, ground - y * height);
  context.closePath();
}

const BLOCK = [[0, 0], [0, 1], [1, 1], [1, 0]];
const STEPPED = [[0, 0], [0, 0.8], [0.18, 0.8], [0.18, 1], [0.82, 1], [0.82, 0.8], [1, 0.8], [1, 0]];

/** One building: its walls, lit from the left, its windows, and snow on what lies flat. */
function building(context, random, box, look) {
  const { left, ground, width, height, shape } = box;
  context.save();
  tower(context, left, ground, width, height, shape);
  const walls = context.createLinearGradient(left, 0, left + width, 0);
  walls.addColorStop(0, css(mix(look.color, look.glow, 0.28)));
  walls.addColorStop(0.45, css(look.color));
  walls.addColorStop(1, css(mix(look.color, [0, 0, 0], 0.22)));
  context.fillStyle = walls;
  context.fill();
  context.clip();
  const pane = look.pane;
  for (let y = ground - height; y < ground; y += pane * 2.3) {
    for (let x = left + pane; x < left + width; x += pane * 1.9) {
      const isLit = random() < look.lit;
      if (isLit) context.fillStyle = css(random() < 0.75 ? [255, 214, 140] : [220, 232, 255], 0.55 + random() * 0.45);
      else context.fillStyle = css(mix(look.color, look.glow, 0.5), 0.3);
      context.fillRect(x, y, pane, pane * 1.3);
    }
  }
  context.restore();
  if (!look.snow) return;
  context.strokeStyle = css(mix([150, 165, 190], [250, 252, 255], look.light));
  context.lineWidth = pane * 1.2;
  context.beginPath();
  for (let i = 1; i < shape.length; i++) {
    const [[x1, y1], [x2, y2]] = [shape[i - 1], shape[i]];
    if (x2 - x1 < 0.05 || Math.abs(y2 - y1) > 0.01) continue;
    context.moveTo(left + x1 * width, ground - y1 * height);
    context.lineTo(left + x2 * width, ground - y2 * height);
  }
  context.stroke();
}

function cloud(context, random, x, y, size, color, alpha) {
  for (let i = 0; i < 9; i++) {
    const radius = size * (0.28 + random() * 0.3);
    const cx = x + (random() - 0.5) * size * 2.2;
    const cy = y + (random() - 0.5) * size * 0.4;
    const puff = context.createRadialGradient(cx, cy - radius * 0.2, 0, cx, cy, radius);
    puff.addColorStop(0, css(color, alpha));
    puff.addColorStop(0.55, css(color, alpha * 0.6));
    puff.addColorStop(1, css(color, 0));
    context.fillStyle = puff;
    context.fillRect(cx - radius, cy - radius, radius * 2, radius * 2);
  }
}

/** The sun or the moon. */
function drawLight(context, width, height, sun) {
  const isDay = sun > -4;
  const x = width * (isDay ? 0.8 : 0.78);
  const y = height * (isDay ? clamp(0.5 - sun * 0.016, 0.1, 0.5) : 0.1);
  const size = Math.min(width, height) * (isDay ? 0.06 : 0.04);
  const glow = isDay ? mix([255, 150, 80], [255, 240, 205], clamp(sun / 20)) : [214, 226, 250];
  const halo = context.createRadialGradient(x, y, 0, x, y, size * (isDay ? 9 : 5));
  halo.addColorStop(0, css(glow, isDay ? 0.75 : 0.35));
  halo.addColorStop(0.25, css(glow, isDay ? 0.28 : 0.12));
  halo.addColorStop(1, css(glow, 0));
  context.fillStyle = halo;
  context.fillRect(0, 0, width, height);
  context.fillStyle = css(mix(glow, [255, 255, 255], 0.6));
  context.beginPath();
  context.arc(x, y, size, 0, Math.PI * 2);
  context.fill();
}

/** Fills `canvas` with the sky, the city and the river. */
export function drawSkyline(canvas, condition, sun) {
  const { width, height } = canvas;
  const context = canvas.getContext("2d");
  const random = randomFrom(1886);
  const air = AIR[condition];
  const light = clamp((sun + 8) / 20);
  const [top, middle, horizon] = skyColors(condition, sun);
  const water = height * 0.9;

  const sky = context.createLinearGradient(0, 0, 0, water);
  sky.addColorStop(0, css(top));
  sky.addColorStop(0.55, css(middle));
  sky.addColorStop(1, css(horizon));
  context.fillStyle = sky;
  context.fillRect(0, 0, width, height);

  if (air.grey < 0.5) {
    for (let i = 0; i < 140; i++) {
      context.fillStyle = `rgba(255,255,255,${random() * 0.9 * (1 - clamp((sun + 14) / 8))})`;
      const size = (0.6 + random()) * (height / 800);
      context.fillRect(random() * width, random() * height * 0.55, size, size);
    }
    drawLight(context, width, height, sun);
  }

  const cloudColor = mix(mix(top, middle, 0.5), air.grey < 0.5 ? [255, 255, 255] : horizon, air.grey < 0.5 ? 0.25 + light * 0.6 : 0.5);
  for (let i = 0; i < air.clouds; i++) {
    const size = Math.max(width, height) * (0.1 + random() * 0.12);
    const shade = mix(cloudColor, top, random() * 0.6);
    cloud(context, random, random() * width, random() * height * 0.42, size, shade, 0.5);
  }

  // Three rows, each nearer, darker and less hazy than the one behind it.
  const skylineHeight = Math.min(height * 0.72, width * 1.6);
  const dark = mix([26, 33, 58], [58, 74, 98], light);
  const lit = clamp(0.5 - (sun + 2) / 14, air.grey > 0.7 ? 0.16 : 0.03, 0.5);
  const lookOf = (haze) => ({
    color: mix(dark, horizon, clamp(haze + air.haze * 0.9)),
    glow: horizon,
    lit: lit * (1 - air.haze * 0.6),
    pane: Math.max(1.4, skylineHeight / 150),
    snow: condition === "snow",
    light,
  });
  const row = (look, low, high) => {
    for (let x = -skylineHeight * 0.05; x < width; ) {
      const size = skylineHeight * (0.05 + random() * 0.07);
      const box = { left: x, ground: water, width: size, height: skylineHeight * (low + random() * (high - low)) };
      building(context, random, { ...box, shape: random() < 0.4 ? STEPPED : BLOCK }, look);
      x += size * (0.86 + random() * 0.2);
    }
  };
  row(lookOf(0.52), 0.28, 0.6);
  row(lookOf(0.34), 0.18, 0.46);
  // On a narrow screen the towers would hide each other, so only the ones that fit stand there.
  const room = width / skylineHeight;
  const standing = room > 1.5 ? LANDMARKS : LANDMARKS.filter((_, i) => [0, 3, 4, 6].includes(i));
  const landmarks = lookOf(0.16);
  standing.forEach((landmark, i) => {
    const at = room > 1.5 ? landmark.at : [0.13, 0.42, 0.7, 0.92][i];
    const size = landmark.width * skylineHeight * (room > 1.5 ? 1 : 0.9);
    const box = { left: at * width - size / 2, ground: water, width: size, height: landmark.height * skylineHeight };
    building(context, random, { ...box, shape: landmark.shape }, landmarks);
  });
  row(lookOf(0.02), 0.08, 0.24);

  // The river mirrors the city, broken up by its waves.
  context.save();
  context.translate(0, water * 2);
  context.scale(1, -1);
  context.globalAlpha = 0.5;
  context.drawImage(canvas, 0, water - (height - water), width, height - water, 0, water - (height - water), width, height - water);
  context.restore();
  context.fillStyle = css(mix(dark, middle, 0.35), 0.55);
  context.fillRect(0, water, width, height - water);
  for (let i = 0; i < 120; i++) {
    context.fillStyle = css(horizon, random() * 0.25);
    context.fillRect(random() * width, water + random() * (height - water), width * 0.04 * random(), Math.max(1, height / 700));
  }

  const mist = context.createLinearGradient(0, height * 0.2, 0, water);
  mist.addColorStop(0, css(horizon, 0));
  mist.addColorStop(1, css(horizon, air.haze * 0.75));
  context.fillStyle = mist;
  context.fillRect(0, 0, width, height);
}
