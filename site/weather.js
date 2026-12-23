// The weather in New York right now, for the page's widget and the scene behind it.
// Read as the app reads it, in OpenMeteo.kt and WeatherStations.kt. Only the station's report comes from another
// service, because the app's doesn't answer web pages.

const FORECAST =
  "https://api.open-meteo.com/v1/forecast?latitude=40.779&longitude=-73.969" +
  "&current=temperature_2m,weather_code,is_day,precipitation,cloud_cover" +
  "&daily=weather_code,temperature_2m_max,temperature_2m_min" +
  "&hourly=temperature_2m,weather_code,precipitation,cloud_cover" +
  "&timezone=America%2FNew_York&forecast_days=4";

/** The weather station in Central Park. */
const STATION = "https://api.weather.gov/stations/KNYC/observations/latest";
const STATION_REPORT_LASTS = 100 * 60 * 1000;

export const LABELS = {
  "clear": "clear",
  "partly-cloudy": "partly cloudy",
  "cloudy": "cloudy",
  "fog": "fog",
  "light-rain": "light rain",
  "rain": "rain",
  "snow": "snow",
  "thunderstorm": "thunderstorm",
};

const WET = ["light-rain", "rain", "snow", "thunderstorm"];

/** From a WMO weather code, as listed at https://open-meteo.com/en/docs. */
function conditionOfCode(code) {
  if (code <= 1) return "clear";
  if (code === 2) return "partly-cloudy";
  if (code === 45 || code === 48) return "fog";
  if ((code >= 51 && code <= 57) || [61, 66, 80].includes(code)) return "light-rain";
  if ([63, 65, 67, 81, 82].includes(code)) return "rain";
  if ((code >= 71 && code <= 77) || code === 85 || code === 86) return "snow";
  if (code >= 95) return "thunderstorm";
  return "cloudy";
}

/** The model can say rain is likely while not a drop falls. Then only its clouds count. */
function modelledCondition(current) {
  const condition = conditionOfCode(current.weather_code);
  if (!WET.includes(condition) || current.precipitation > 0) return condition;
  if (current.cloud_cover < 25) return "clear";
  return current.cloud_cover < 75 ? "partly-cloudy" : "cloudy";
}

/** Null when the station's words name no weather this page draws. */
function conditionOfWords(words) {
  if (/vicinity/i.test(words)) return null;
  if (/thunder/i.test(words)) return "thunderstorm";
  if (/snow|sleet|ice pellets/i.test(words)) return "snow";
  if (/light rain|drizzle/i.test(words)) return "light-rain";
  if (/rain|showers/i.test(words)) return "rain";
  if (/fog/i.test(words) && !/mist/i.test(words)) return "fog";
  if (/few clouds/i.test(words)) return "clear";
  if (/partly/i.test(words)) return "partly-cloudy";
  if (/cloudy|overcast/i.test(words)) return "cloudy";
  if (/clear|fair|sunny/i.test(words)) return "clear";
  return null;
}

async function getJson(url) {
  const response = await fetch(url, { signal: AbortSignal.timeout(10000) });
  if (!response.ok) throw new Error(`${response.status} from ${url}`);
  return response.json();
}

/** Null without a recent report: the forecast is enough. */
async function observedCondition() {
  try {
    const report = (await getJson(STATION)).properties;
    const isRecent = Date.now() - Date.parse(report.timestamp) < STATION_REPORT_LASTS;
    return isRecent ? conditionOfWords(report.textDescription ?? "") : null;
  } catch {
    return null;
  }
}

/** What most of the hours from `start` until `end` are like, as in Weather.kt. */
function sumUp(hourly, start, end) {
  const within = hourly.time.map((_, index) => index).filter((i) => hourly.time[i] >= start && hourly.time[i] < end);
  const counts = {};
  for (const i of within) {
    const condition = modelledCondition(
      { weather_code: hourly.weather_code[i], precipitation: hourly.precipitation[i], cloud_cover: hourly.cloud_cover[i] });
    counts[condition] = (counts[condition] ?? 0) + 1;
  }
  const worst = Object.keys(LABELS);
  const [condition] = Object.keys(counts).sort((a, b) => counts[b] - counts[a] || worst.indexOf(b) - worst.indexOf(a));
  const temperatures = within.map((i) => hourly.temperature_2m[i]);
  return { condition, high: Math.round(Math.max(...temperatures)), low: Math.round(Math.min(...temperatures)) };
}

/** Three days of the hours people are awake, 6 AM to 10 PM. At night, that night comes first. */
function daysOf({ current, daily, hourly }) {
  const now = `${current.time.slice(0, 13)}:00`;
  const hour = Number(now.slice(11, 13));
  const today = daily.time.indexOf(now.slice(0, 10));
  const morning = (index) => `${daily.time[index]}T06:00`;
  const isNight = hour < 6 || hour >= 22;
  const next = hour >= 22 ? today + 1 : today;
  const days = daily.time.slice(next).map((date, offset) => ({
    // Noon, so that no time zone moves it to another day.
    weekday: new Date(`${date}T12:00:00Z`).toLocaleDateString("en-US", { weekday: "short", timeZone: "UTC" }),
    isDay: true,
    ...sumUp(hourly, [now, morning(next + offset)].sort()[1], `${date}T22:00`),
  }));
  const night = isNight ? [{ weekday: "Night", isDay: false, ...sumUp(hourly, now, morning(next)) }] : [];
  return [...night, ...days].slice(0, 3);
}

const KEPT = "new-york-weather";
const thisHour = () => Math.floor(Date.now() / (60 * 60 * 1000));

/** What this browser already fetched in this hour, if anything. */
function keptWeather() {
  try {
    const kept = JSON.parse(localStorage.getItem(KEPT));
    return kept?.hour === thisHour() ? kept.weather : null;
  } catch {
    return null; // The browser keeps nothing for this page.
  }
}

/** Fetched once an hour at most. */
export async function newYorkWeather() {
  const kept = keptWeather();
  if (kept) return kept;
  const hour = thisHour();
  const weather = await fetchWeather();
  try {
    localStorage.setItem(KEPT, JSON.stringify({ hour, weather }));
  } catch {
    // As above: then the next visit fetches it again.
  }
  return weather;
}

async function fetchWeather() {
  const [forecast, observed] = await Promise.all([getJson(FORECAST), observedCondition()]);
  const { current } = forecast;
  const condition = observed ?? modelledCondition(current);
  const isDay = current.is_day === 1;
  return {
    temperature: Math.round(current.temperature_2m),
    condition,
    isDay,
    days: daysOf(forecast),
  };
}

/** The app's icons, from app/src/main/res/drawable/weather_*.xml. */
export function iconOf(condition, isDay) {
  const hasNight = condition === "clear" || condition === "partly-cloudy";
  return `icons/${condition}${hasNight ? (isDay ? "-day" : "-night") : ""}.svg`;
}

/** In degrees above the horizon in New York, to within about a degree. */
export function sunHeight(date) {
  const radians = Math.PI / 180;
  const days = date.getTime() / 86400000 - 10957.5; // Since noon UTC on 1 January 2000.
  const anomaly = (357.529 + 0.98560028 * days) * radians;
  const meanLongitude = 280.459 + 0.98564736 * days;
  const longitude = (meanLongitude + 1.915 * Math.sin(anomaly) + 0.02 * Math.sin(2 * anomaly)) * radians;
  const tilt = 23.439 * radians;
  const ascension = Math.atan2(Math.cos(tilt) * Math.sin(longitude), Math.cos(longitude));
  const declination = Math.asin(Math.sin(tilt) * Math.sin(longitude));
  const siderealTime = (280.46062 + 360.98564737 * days - 73.969) * radians;
  const latitude = 40.779 * radians;
  const sine =
    Math.sin(latitude) * Math.sin(declination) +
    Math.cos(latitude) * Math.cos(declination) * Math.cos(siderealTime - ascension);
  return Math.asin(sine) / radians;
}
