import { drawSkyline } from "./skyline.js";
import { weatherTheGlass } from "./glass.js";
import { LABELS, newYorkWeather, ONLY_POSSIBLE, sunHeight } from "./weather.js";
import { SAMPLE } from "./sample.js";
import { showWidget } from "./widget.js";

const copy = document.querySelector(".brew button");
copy.addEventListener("click", async () => {
  await navigator.clipboard.writeText(document.querySelector(".brew code").textContent);
  copy.textContent = "Copied";
  setTimeout(() => (copy.textContent = "Copy"), 2000);
});

// Counts the download, in the log that vtlinh/linh.vu keeps (server/index.ts there).
for (const link of document.querySelectorAll(".download")) {
  link.addEventListener("click", () => navigator.sendBeacon("https://linh.vu/log?event=download&name=Weather"));
}

/** The sky follows the sun this often. New weather comes once an hour, from weather.js. */
const REFRESH_EVERY = 15 * 60 * 1000;

const [city, scene, glass, flash] = ["city", "scene", "glass", "flash"].map((id) => document.getElementById(id));
const prefersStill = matchMedia("(prefers-reduced-motion: reduce)");

// To see another weather than New York has now: ?sky=snow, and &sun=-20 for the sun's height in degrees.
const asked = new URLSearchParams(location.search);
const askedSky = Object.keys(LABELS).find((sky) => sky === asked.get("sky") && !ONLY_POSSIBLE.includes(sky));
const sunNow = () => (asked.has("sun") ? Number(asked.get("sun")) || 0 : sunHeight(new Date()));

// Until New York's weather is here, that of the sample.
let condition = askedSky ?? SAMPLE.now.condition;
let stop = () => {};

function draw() {
  stop();
  const scale = Math.min(devicePixelRatio, 2);
  for (const canvas of [scene, glass]) {
    canvas.width = Math.round(canvas.clientWidth * scale);
    canvas.height = Math.round(canvas.clientHeight * scale);
  }
  drawSkyline(scene, condition, sunNow());
  stop = weatherTheGlass(glass, scene, flash, condition, prefersStill.matches);
}

const widget = document.getElementById("widget");

/** The weather in the widget, as JSON. */
let shown = null;

/** Only new weather, because a widget drawn again starts again from today and its sky jumps. */
function show(weather, whose) {
  const json = JSON.stringify(weather);
  if (json === shown) return;
  shown = json;
  const days = weather.days.slice(0, 3).map((day) => `${day.weekday} ${LABELS[day.condition]}, high ${day.high}, low ${day.low}`);
  showWidget(widget, weather,
    `The widget with ${whose}: ${weather.now.temperature} degrees, ${LABELS[weather.now.condition]}. ${days.join(". ")}. ` +
    "Below them are the next hours, with sunrise, sunset and the chance of rain.");
}

async function refresh() {
  try {
    const weather = await newYorkWeather();
    show(weather, "New York's weather now");
    condition = askedSky ?? weather.now.condition;
  } catch (error) {
    console.warn("No weather for New York", error);
    // Otherwise the last weather stays.
    if (shown === null) show(SAMPLE, "sample weather");
  }
  draw();
}

let resized;
new ResizeObserver(() => {
  clearTimeout(resized);
  // A phone's browser changes the height a little while its address bar slides away: the canvases stretch for that.
  resized = setTimeout(() => {
    const isNewWidth = Math.abs(glass.clientWidth - lastSize[0]) > 1;
    if (!isNewWidth && Math.abs(glass.clientHeight - lastSize[1]) < 120) return;
    lastSize = [glass.clientWidth, glass.clientHeight];
    draw();
  }, 150);
}).observe(city);
let lastSize = [glass.clientWidth, glass.clientHeight];
prefersStill.addEventListener("change", draw);

draw();
refresh();
setInterval(refresh, REFRESH_EVERY);
// A phone that slept stops the clock.
document.addEventListener("visibilitychange", () => {
  if (!document.hidden) refresh();
});
