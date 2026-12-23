import { drawSkyline } from "./skyline.js";
import { weatherTheGlass } from "./glass.js";
import { LABELS, iconOf, newYorkWeather, sunHeight } from "./weather.js";

/** The sky follows the sun this often. New weather comes once an hour, from weather.js. */
const REFRESH_EVERY = 15 * 60 * 1000;

const [city, scene, glass, flash] = ["city", "scene", "glass", "flash"].map((id) => document.getElementById(id));
const prefersStill = matchMedia("(prefers-reduced-motion: reduce)");

// To see another weather than New York has now: ?sky=snow, and &sun=-20 for the sun's height in degrees.
const asked = new URLSearchParams(location.search);
const askedSky = Object.hasOwn(LABELS, asked.get("sky")) ? asked.get("sky") : null;
const sunNow = () => (asked.has("sun") ? Number(asked.get("sun")) || 0 : sunHeight(new Date()));

// Until New York's weather is here, that of the widget's picture.
let condition = askedSky ?? "cloudy";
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

function text(name, content, parent) {
  const element = document.createElement("span");
  element.className = name;
  element.textContent = content;
  parent.append(element);
}

function icon(condition, isDay, parent) {
  const image = document.createElement("img");
  image.src = iconOf(condition, isDay);
  image.alt = "";
  parent.append(image);
}

/** The widget as the app draws it, in place of the picture of one. */
function showWidget(weather) {
  const widget = document.createElement("div");
  widget.id = "widget";
  widget.setAttribute("role", "img");
  const days = weather.days.map((day) => `${day.weekday} ${LABELS[day.condition]}, high ${day.high}, low ${day.low}`);
  widget.setAttribute("aria-label",
    `The widget with New York's weather now: ${weather.temperature} degrees, ${LABELS[weather.condition]}. ${days.join(". ")}.`);
  text("place", "New York, NY", widget);
  const now = document.createElement("div");
  now.className = "now";
  icon(weather.condition, weather.isDay, now);
  text("temperature", `${weather.temperature}°`, now);
  widget.append(now);
  for (const day of weather.days) {
    const column = document.createElement("div");
    column.className = "day";
    text("weekday", day.weekday, column);
    icon(day.condition, day.isDay, column);
    const temperatures = document.createElement("span");
    temperatures.className = "temperatures";
    temperatures.append(`${day.high}°`);
    text("low", `${day.low}°`, temperatures);
    column.append(temperatures);
    widget.append(column);
  }
  document.getElementById("widget").replaceWith(widget);
}

async function refresh() {
  try {
    const weather = await newYorkWeather();
    showWidget(weather);
    condition = askedSky ?? weather.condition;
  } catch (error) {
    // The page still has the picture of the widget, or the last weather it got.
    console.warn("No weather for New York", error);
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
