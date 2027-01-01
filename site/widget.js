// The widget as the app draws it with everything it can show, in the units of its widget.xml: 384 wide and 220 high.

const WIDTH = 384;
const HEIGHT = 220;
/** Left and right of everything. */
const SIDE = 18;
/** What an arrow takes from the line beside it. */
const ARROW_ROOM = 14;
const DAYS_START = SIDE + 0.42 * (WIDTH - 2 * SIDE);

/** How many a line shows, how many gaps there are between two, where a column is four gaps wide, and its arrows' height. */
const LINES = {
  days: { count: 3, gaps: 2, left: DAYS_START, middle: 73 },
  moments: { count: 6, gaps: 1, left: SIDE, middle: 166 },
};

const FLAKES = ["snow_1", "snow_2", "snow_3", "snow_4", "snow_5"];

/**
 * The parts of each icon from back to front, as in IconPack.kt. A "?" stands for the sun or, at night, the moon, and a list
 * for drops or flakes in the order in which they fall.
 */
const ICONS = {
  "clear": ["?"],
  "partly-cloudy": ["?", "cloud"],
  "cloudy": ["back_cloud", "cloud"],
  "fog": ["high_cloud", "fog", "more_fog"],
  "possible-rain": ["?", ["light_rain_1", "light_rain_2"], "high_cloud"],
  "possible-snow": ["?", FLAKES, "high_cloud"],
  "light-rain": [["light_rain_1", "light_rain_2"], "high_cloud"],
  "rain": [["rain_1", "light_rain_2", "light_rain_1", "rain_4", "rain_5"], "high_cloud"],
  "snow": [FLAKES, "high_cloud"],
  "thunderstorm": [["storm_rain_1", "storm_rain_2"], "high_cloud", "bolt_1", "bolt_2", "bolt_3", "bolt_4"],
};

/** How the parts that don't fall move, as in IconPack.kt. index.html has the movements. */
const MOVEMENTS = {
  sun_rays: "turning",
  sun: "pulsing",
  small_rays: "turning behind",
  cloud: "drifting",
  high_cloud: "drifting",
  fog: "drifting",
  back_cloud: "drifting back",
  more_fog: "drifting back",
  bolt_1: "striking-1",
  bolt_2: "striking-2",
  bolt_3: "striking-3",
  bolt_4: "striking-4",
};

/** The color by day and by night, and what is in the sky from back to front, as in Sky.kt. index.html moves it. */
const SKIES = {
  "clear": ["#14508f", "#070d24", []],
  "partly-cloudy": ["#14416d", "#0a1228", ["clouds-patches"]],
  "cloudy": ["#34414e", "#12171f", ["clouds-cover"]],
  "fog": ["#444d55", "#1b2026", ["fog"]],
  "light-rain": ["#263645", "#0d141c", ["clouds-cover", "rain-far"]],
  "rain": ["#1d2b39", "#0a1017", ["clouds-cover", "rain-far", "rain-near"]],
  "snow": ["#314154", "#172131", ["clouds-cover", "snow-far", "snow-near"]],
  "thunderstorm": ["#1b1d31", "#0d0e1b", ["clouds-cover", "lightning", "rain-far", "rain-near"]],
};

/** The line at an hour with this weather, as in LineColor.kt: its color, and an edge where a dark sky could hide that. */
const LINE_COLORS = {
  "clear": ["#ffd93b"],
  "hot": ["#ff4a2e", "#ff8a82"],
  "clear-night": ["#a0a4ee"],
  "partly-cloudy": ["#e3d6a2"],
  "cloudy": ["#a3afbc"],
  "fog": ["#a3afbc"],
  "possible-rain": ["#6db3ff"],
  "light-rain": ["#6db3ff"],
  "rain": ["#1b45d0", "#959cdf"],
  "possible-snow": ["#ffffff"],
  "snow": ["#ffffff"],
  "thunderstorm": ["#9b5cff", "#b490ff"],
};
/** A sunny hour begins to look hot this many degrees below the ones that are. */
const HOT = 90;
const WARMING = 20;
/** Of these, the higher the chance, the stronger the color. */
const FALLING = ["possible-rain", "light-rain", "rain", "possible-snow", "snow", "thunderstorm"];
const LEAST_STRENGTH = 0.4;
/** The line is this thick, and what its edges leave of it. */
const LINE_THICKNESS = 2;
const CORE_THICKNESS = 1.2;
/** How many straight parts make up the smooth change from one color to the next. */
const BLEND_STEPS = 8;

/** As light mixes, which keeps it bright on the way. */
const blend = (share, from, to) => `color-mix(in srgb-linear, ${from}, ${to} ${share * 100}%)`;

function colorsAt({ condition, moonAngle, temperature }) {
  const edged = ([core, edge = core]) => [core, edge];
  if (condition !== "clear") return edged(LINE_COLORS[condition]);
  if (moonAngle !== null) return edged(LINE_COLORS["clear-night"]);
  const heat = Math.min(1, Math.max(0, 1 - (HOT - temperature) / WARMING));
  const hot = edged(LINE_COLORS.hot);
  return edged(LINE_COLORS.clear).map((color, index) => blend(heat, color, hot[index]));
}

function lineAt(hour) {
  const { condition, chance } = hour;
  const [core, edge] = colorsAt(hour);
  const strength = FALLING.includes(condition) ? LEAST_STRENGTH + ((1 - LEAST_STRENGTH) * chance) / 100 : 1;
  return { core, edge, strength: `rgb(255 255 255 / ${strength})` };
}

/** Along the line from `from` to `to`, with each of the `colors` at its place in `xs`, and the same before the first and after the last. */
function lineGradient(id, { from, to, xs, colors }) {
  // Slow at both dots, so that each has its own color around it.
  const blends = xs.slice(1).flatMap((x, index) =>
    Array.from({ length: BLEND_STEPS + 1 }, (_, step) => {
      const way = step / BLEND_STEPS;
      return [xs[index] + (x - xs[index]) * way, blend(way * way * (3 - 2 * way), colors[index], colors[index + 1])];
    }));
  const stops = [[from, colors[0]], ...blends, [to, colors.at(-1)]];
  return `<linearGradient id="${id}" gradientUnits="userSpaceOnUse" x1="${from}" x2="${to}">
      ${stops.map(([x, color]) => `<stop offset="${(x - from) / (to - from)}" style="stop-color: ${color}"/>`).join("")}
    </linearGradient>`;
}

const FONT = "Roboto, system-ui, sans-serif";
/** How large a font is that fills its line, and how far below the line's middle its letters stand. */
const FILLING = 0.85;
const BELOW_MIDDLE = 0.34;
const measure = document.createElement("canvas").getContext("2d");

function widthOf(content, size, weight = 400) {
  measure.font = `${weight} ${size}px ${FONT}`;
  return measure.measureText(content).width;
}

/** A text as large as fits into a line from `top`, `height` high and at most `room` wide. */
function text(content, x, top, height, { room = Infinity, weight = 400, anchor = "middle", name = "" } = {}) {
  const full = height * FILLING;
  const size = full * Math.min(1, room / widthOf(content, full, weight));
  const y = top + height / 2 + size * BELOW_MIDDLE;
  return `<text class="${name}" x="${x}" y="${y}" font-size="${size}" font-weight="${weight}" text-anchor="${anchor}">${content}</text>`;
}

const picture = (part, { x = 0, y = 0, size = 48, movement = "", delay = 0 } = {}) =>
  `<image class="${movement}" style="animation-delay: ${delay}s" href="icons/${part}.webp" x="${x}" y="${y}" width="${size}" height="${size}"/>`;

/** Each drop or flake begins at its own fifth of the seconds that a fall takes. */
function falling(parts) {
  const isSnow = parts === FLAKES;
  const time = isSnow ? 2.4 : 1;
  return parts.map((part, index) => {
    const fifth = Math.floor((index * 5) / parts.length);
    return picture(part, { movement: isSnow ? "snowing" : "raining", delay: (fifth / 5 - 1) * time });
  }).join("");
}

let moons = 0;

/** What the sun lights of the moon `angle` degrees after new moon, and the rest of it faintly, as in Moon.kt. */
function moon(angle, isAlone) {
  const [x, y, radius] = isAlone ? [24, 24, 17] : [33.5, 13.5, 10];
  const shade = Math.cos((angle * Math.PI) / 180);
  const [top, bottom] = [`${x},${y - radius}`, `${x},${y + radius}`];
  // From full to new moon, the other side is lit.
  const isWaning = angle > 180;
  const outer = isWaning ? 0 : 1;
  const inner = shade > 0 ? 1 - outer : outer;
  const lit = `M${top}A${radius},${radius} 0 0,${outer} ${bottom}A${radius * Math.abs(shade)},${radius} 0 0,${inner} ${top}Z`;
  const size = (radius * 24) / 23;
  const full = picture("moon", { x: x - size, y: y - size, size: 2 * size });
  const id = `moon-${moons++}`;
  return `<g class="${isAlone ? "glowing" : "drifting back"}"><clipPath id="${id}"><path d="${lit}"/></clipPath>
    <g opacity=".31">${full}</g><g clip-path="url(#${id})">${full}</g></g>`;
}

const at = (x, top, size, inside) => `<svg x="${x - size / 2}" y="${top}" width="${size}" height="${size}" viewBox="0 0 48 48" overflow="visible">${inside}</svg>`;

/** `moonAngle` is null by day. */
function icon({ condition, moonAngle }, x, top, size) {
  const parts = ICONS[condition];
  const isAlone = parts.length === 1;
  const sun = isAlone ? ["sun_rays", "sun"] : ["small_rays", "small_sun"];
  const whole = (part) => picture(part, { movement: MOVEMENTS[part] });
  const draw = (part) => {
    if (Array.isArray(part)) return falling(part);
    if (part !== "?") return whole(part);
    return moonAngle === null ? sun.map(whole).join("") : moon(moonAngle, isAlone);
  };
  return at(x, top, size, parts.map(draw).join(""));
}

/** The sun behind the horizon, which cuts it off. */
const sunIcon = (isSunrise, x, top, size) =>
  at(x, top, size, `<svg width="48" height="34"><circle class="${isSunrise ? "rising" : "setting"}" cx="24" cy="24" r="15" fill="${isSunrise ? "#f5b940" : "#ee8578"}"/></svg>
    <path d="M4,37H17L24,${isSunrise ? 30 : 44}L31,37H44" fill="none" stroke="#8c99a8" stroke-width="3" stroke-linecap="round" stroke-linejoin="round"/>`);

/** What of `all` a line shows from `first` on, where its columns are, and where its arrows lead: null for none. */
function lineOf(name, all, first) {
  const { count, gaps, left } = LINES[name];
  const last = Math.max(0, all.length - count);
  const start = Math.min(first, last);
  const earlier = start === 0 ? null : Math.max(0, start - count);
  const later = start === last ? null : Math.min(last, start + count);
  const from = left + (earlier === null ? 0 : ARROW_ROOM);
  const to = WIDTH - SIDE - (later === null ? 0 : ARROW_ROOM);
  const shown = all.slice(start, start + count);
  // The days also have gaps before the first, which stands beside the current weather.
  const leading = name === "days" ? gaps : 0;
  const unit = (to - from) / (leading + shown.length * (4 + gaps) - gaps);
  const xs = shown.map((_, index) => from + unit * (leading + index * (4 + gaps) + 2));
  return { shown, xs, earlier, later, from, to, room: 4 * unit - 3 };
}

/** Nothing for 0%. */
const percent = (chance) => (chance ? `${chance}%` : "");

function current({ now, highlights }) {
  const degrees = `${now.temperature}°`;
  const width = widthOf(degrees, 48 * FILLING, 300);
  const middle = SIDE + (36 + 6 + width) / 2;
  const small = highlights.join(" · ");
  // A line longer than what it belongs to begins with it.
  const isShort = widthOf(small, 14 * FILLING) <= 42 + width;
  return icon(now, SIDE + 18, 55, 36) + text(degrees, SIDE + 42, 49, 48, { weight: 300, anchor: "start" }) +
    text(small, isShort ? middle : SIDE, 98, 14, { room: DAYS_START - SIDE, anchor: isShort ? "middle" : "start", name: "small" });
}

const home = ({ temperature, ...weather }) =>
  text(`Home ${temperature}°`, 335, 11, 17, { anchor: "end" }) + icon(weather, 351, 11, 17);

const days = ({ shown, xs, room }) =>
  shown.map((day, index) => {
    const x = xs[index];
    const high = `${day.high}°`;
    const low = `${day.low}°`;
    const full = 18.6 * FILLING;
    const size = full * Math.min(1, room / (widthOf(high, full) + widthOf(low, full * 0.8, 300)));
    return text(day.weekday, x, 37.7, 16.6, { room }) + icon(day, x, 54.4, 21.5) +
      text(percent(day.chance), x, 75.9, 13.7, { room, name: "chance" }) +
      `<text x="${x}" y="${98.9 + size * BELOW_MIDDLE}" font-size="${size}" text-anchor="middle">${high}<tspan font-size="${size * 0.8}" font-weight="300">${low}</tspan></text>`;
  }).join("");

/** The hours with the sunrises and sunsets between them, on a line through their temperatures, colored by their weather as in TemperatureCurve.kt. */
function moments({ shown, xs, room, from, to }) {
  const temperatures = shown.filter((moment) => !moment.sun).map((hour) => hour.temperature);
  const [high, low] = [Math.max(...temperatures), Math.min(...temperatures)];
  const heightOf = (degrees) => 179 + (0.5 + ((high + low) / 2 - degrees) / Math.max(high - low, 5)) * 12;
  const dots = [];
  const columns = shown.map((moment, index) => {
    const x = xs[index];
    const isNewDay = index === 0 || shown[index - 1].weekday !== moment.weekday;
    const top = (isNewDay ? text(moment.weekday, x, 118, 11, { room, name: "small" }) : "") + text(moment.time, x, 129, 15, { room });
    if (moment.sun) {
      return top + sunIcon(moment.sun === "Sunrise", x, 144, 22) + text(moment.sun, x, 166, 13, { room, name: "small" });
    }
    const y = heightOf(moment.temperature);
    dots.push([x, y + 3, lineAt(moment)]);
    const chance = moment.chance ? `☂\uFE0E ${percent(moment.chance)}` : "";
    return top + icon(moment, x, 144, 22) + text(chance, x, 166, 13, { room, name: "chance" }) +
      text(`${moment.temperature}°`, x, y + 6, 16, { room });
  });
  // Level at every dot, so that the line never goes above or below them.
  const curve = dots.slice(1).map(([x, y], index) => {
    const [lastX, lastY] = dots[index];
    const between = (lastX + x) / 2;
    return `C${between},${lastY} ${between},${y} ${x},${y}`;
  });
  const path = `M${from},${dots[0][1]}H${dots[0][0]}${curve.join("")}H${to}`;
  const dotXs = dots.map(([x]) => x);
  const along = (part) => dots.map(([, , line]) => line[part]);
  // The edge is what the wider line below leaves in view.
  const strokes = [["edge", LINE_THICKNESS], ["core", CORE_THICKNESS]].map(([part, thickness]) =>
    lineGradient(`line-${part}`, { from, to, xs: dotXs, colors: along(part) }) +
    `<path d="${path}" fill="none" stroke="url(#line-${part})" stroke-width="${thickness}"/>`).join("");
  // Both get weaker together, and fade out at both ends.
  const fade = xs[0] - from;
  const strengths = along("strength");
  const mask = lineGradient("line-strength", {
    from,
    to,
    xs: [from, from + fade, ...dotXs, to - fade, to],
    colors: ["rgb(255 255 255 / 0)", strengths[0], ...strengths, strengths.at(-1), "rgb(255 255 255 / 0)"],
  });
  const line = `${mask}<mask id="line-mask" maskUnits="userSpaceOnUse" x="${from}" y="0" width="${to - from}" height="${HEIGHT}">
      <rect x="${from}" width="${to - from}" height="${HEIGHT}" fill="url(#line-strength)"/>
    </mask>
    <g mask="url(#line-mask)">${strokes}</g>`;
  return `${line}
    ${dots.map(([x, y]) => `<circle cx="${x}" cy="${y}" r="3"/>`).join("")}${columns.join("")}`;
}

function arrows(name, { earlier, later, from }) {
  const { middle } = LINES[name];
  const arrow = (x, points) => `<path class="arrow" transform="translate(${x} ${middle - 7})" d="${points}"/>`;
  return (earlier === null ? "" : arrow(from - ARROW_ROOM, "M7,1.5L1.5,7L7,12.5")) +
    (later === null ? "" : arrow(WIDTH - SIDE - 8.5, "M1.5,1.5L7,7L1.5,12.5"));
}

function paintSky(sky, { condition, moonAngle }, isWindy) {
  const isDay = moonAngle === null;
  const [dayColor, nightColor, layers] = SKIES[condition];
  const isOpen = condition === "clear" || condition === "partly-cloudy";
  const behind = !isOpen ? [] : isDay ? ["sun", "rays"] : ["stars", "stars-twinkling"];
  sky.style.backgroundColor = isDay ? dayColor : nightColor;
  sky.classList.toggle("windy", isWindy);
  sky.innerHTML = [...behind, ...layers, ...(isWindy ? ["wind"] : [])].map((name) => `<div class="${name}"></div>`).join("");
}

/** Draws `weather`, as weather.js has it, into `widget`, whose arrows then lead to its other days and hours. */
export function showWidget(widget, weather, label) {
  const view = widget.querySelector("svg");
  const buttons = [...widget.querySelectorAll("button")];
  const first = { days: 0, moments: 0 };

  function draw() {
    const lines = Object.fromEntries(Object.keys(LINES).map((name) => [name, lineOf(name, weather[name], first[name])]));
    view.innerHTML = text("New York, NY", SIDE, 11, 17, { anchor: "start" }) + (weather.home ? home(weather.home) : "") +
      current(weather) + days(lines.days) + moments(lines.moments) +
      Object.entries(lines).map(([name, line]) => arrows(name, line)).join("");
    for (const button of buttons) {
      const { line, way } = button.dataset;
      const next = lines[line][way];
      button.hidden = next === null;
      button.onclick = () => {
        first[line] = next;
        draw();
        // At an end the arrow is gone, and the keyboard goes on with the other one.
        if (button.hidden) buttons.find((other) => other !== button && other.dataset.line === line).focus();
      };
    }
  }

  paintSky(widget.querySelector(".sky"), weather.now, weather.isWindy);
  view.style.fontFamily = FONT;
  view.setAttribute("viewBox", `0 0 ${WIDTH} ${HEIGHT}`);
  view.setAttribute("aria-label", label);
  draw();
}
