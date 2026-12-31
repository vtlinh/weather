// The weather in New York right now, for the page's widget and the scene behind it.
// Read as the app reads it, in OpenMeteo.kt and WeatherStations.kt. Only the station's report comes from another
// service, because the app's doesn't answer web pages.

const FORECAST =
  "https://api.open-meteo.com/v1/forecast?latitude=40.779&longitude=-73.969" +
  "&current=temperature_2m,weather_code,is_day,precipitation,cloud_cover" +
  "&daily=sunrise,sunset" +
  "&hourly=temperature_2m,apparent_temperature,weather_code,is_day,precipitation,precipitation_probability" +
  ",cloud_cover,wind_gusts_10m,uv_index" +
  "&timezone=America%2FNew_York&forecast_days=7";

/** In Los Angeles, the home that the example's traveler has. */
const HOME =
  "https://api.open-meteo.com/v1/forecast?latitude=34.054&longitude=-118.243" +
  "&current=temperature_2m,weather_code,is_day,precipitation,cloud_cover&timezone=America%2FLos_Angeles";

const DAYS = 6;
/** The widget shows every other hour of this many. */
const HOURS = 48;
const HOUR_STEP = 2;

/** The weather station in Central Park. */
const STATION = "https://api.weather.gov/stations/KNYC/observations/latest";
const STATION_REPORT_LASTS = 100 * 60 * 1000;

export const LABELS = {
  "clear": "clear",
  "partly-cloudy": "partly cloudy",
  "cloudy": "cloudy",
  "fog": "fog",
  "possible-rain": "rain possible",
  "possible-snow": "snow possible",
  "light-rain": "light rain",
  "rain": "rain",
  "snow": "snow",
  "thunderstorm": "thunderstorm",
};

/** What only a chance of rain or snow makes of dry weather, so never the weather now. */
export const ONLY_POSSIBLE = ["possible-rain", "possible-snow"];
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
  return conditionOfClouds(current.cloud_cover);
}

function conditionOfClouds(percent) {
  if (percent < 25) return "clear";
  return percent < 75 ? "partly-cloudy" : "cloudy";
}

/** What is forecast, but not rain that a chance this low makes unlikely. */
function likelyCondition(hour, chance) {
  const isRain = hour.condition === "light-rain" || hour.condition === "rain";
  return isRain && chance !== null && chance < 30 ? conditionOfClouds(hour.clouds) : hour.condition;
}

/** Dry weather with a high chance of rain or snow shows it. */
function withChance(condition, chance, temperature) {
  if (chance === null || chance < 50) return condition;
  const isSnow = temperature <= 1;
  if (condition === "clear" || condition === "partly-cloudy") return isSnow ? "possible-snow" : "possible-rain";
  if (condition === "cloudy") return isSnow ? "snow" : "light-rain";
  return condition;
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

const inNewYork = new Intl.DateTimeFormat("sv", { timeZone: "America/New_York", dateStyle: "short", timeStyle: "short" });

/** Every time in the forecast is as far from UTC as New York is now, also those after its clocks change. */
const instantOf = (time, { utc_offset_seconds: offset }) => Date.parse(`${time}Z`) - offset * 1000;
const localTime = (time, forecast) => inNewYork.format(instantOf(time, forecast)).replace(" ", "T");

/** The forecast's hours that it knows. Their times are those in New York, such as 2026-12-23T09:00. */
const hoursOf = ({ hourly, ...forecast }) =>
  hourly.time
    .map((time, i) => {
      // What falls, its chance and the gusts are those of the hour before a time, and the rest is at that time.
      const end = hourly.weather_code[i + 1] == null ? i : i + 1;
      const modelled = (index, precipitation) =>
        modelledCondition({ weather_code: hourly.weather_code[index], precipitation, cloud_cover: hourly.cloud_cover[i] });
      const falling = modelled(end, hourly.precipitation[end]);
      return {
        time: localTime(time, forecast),
        instant: instantOf(time, forecast),
        condition: WET.includes(falling) ? falling : modelled(i, 0),
        clouds: hourly.cloud_cover[i],
        isDay: hourly.is_day[i] === 1,
        temperature: hourly.temperature_2m[i],
        felt: hourly.apparent_temperature[i],
        chance: hourly.precipitation_probability[end],
        gusts: hourly.wind_gusts_10m[end],
        uv: hourly.uv_index[i],
      };
    })
    .filter((hour) => hour.temperature !== null);

// The page shows imperial units, while the forecast and the app's limits are metric.
const fahrenheit = (celsius) => Math.round((celsius * 9) / 5 + 32);
const milesPerHour = (kmPerHour) => Math.round(kmPerHour / 1.609344);

const average = (numbers) => numbers.reduce((sum, number) => sum + number, 0) / numbers.length;

/** What most of the hours from `start` until `end` are like, as in Weather.kt. */
function sumUp(hours, start, end) {
  const within = hours.filter(({ time }) => time >= start && time < end);
  const chances = within.map((hour) => hour.chance).filter((chance) => chance !== null);
  const chance = chances.length ? Math.round(average(chances)) : null;
  const counts = {};
  for (const hour of within) {
    const condition = likelyCondition(hour, chance);
    counts[condition] = (counts[condition] ?? 0) + 1;
  }
  const worst = Object.keys(LABELS);
  const [condition] = Object.keys(counts).sort((a, b) => counts[b] - counts[a] || worst.indexOf(b) - worst.indexOf(a));
  const temperatures = within.map((hour) => hour.temperature);
  return {
    condition: withChance(condition, chance, average(temperatures)),
    high: fahrenheit(Math.max(...temperatures)),
    low: fahrenheit(Math.min(...temperatures)),
    chance,
  };
}

// Noon, so that no time zone moves it to another day.
const weekdayOf = (date) =>
  new Date(`${date}T12:00:00Z`).toLocaleDateString("en-US", { weekday: "short", timeZone: "UTC" });

/** The days with the hours people are awake, 7 AM to 9 PM. At night, that night comes first. */
function daysOf({ current, daily }, hours) {
  const now = `${current.time.slice(0, 13)}:00`;
  const hour = Number(now.slice(11, 13));
  const today = daily.time.indexOf(now.slice(0, 10));
  const morning = (index) => `${daily.time[index]}T07:00`;
  const isNight = hour < 7 || hour >= 21;
  const next = hour >= 21 ? today + 1 : today;
  // Without a last day that lacks hours.
  const dates = daily.time.slice(next).filter((date) => hours.some(({ time }) => time === `${date}T20:00`));
  const days = dates.map((date, offset) => ({
    weekday: weekdayOf(date),
    moonAngle: null,
    ...sumUp(hours, [now, morning(next + offset)].sort()[1], `${date}T21:00`),
  }));
  const night = { weekday: "Night", moonAngle: moonAngle(Date.now()), ...sumUp(hours, now, morning(next)) };
  return [...(isNight ? [night] : []), ...days].slice(0, DAYS);
}

/** "9 AM", or "4:33 PM" for what isn't on the hour. */
function timeText(time) {
  const [hour, minute] = time.slice(11).split(":");
  return `${hour % 12 || 12}${minute === "00" ? "" : `:${minute}`} ${hour < 12 ? "AM" : "PM"}`;
}

/** The hours ahead, with the sunrises and sunsets between them. */
function momentsOf({ current, daily, ...forecast }, hours) {
  const ahead = hours.filter(({ time }) => time > current.time).slice(0, HOURS).filter((_, i) => (i + 1) % HOUR_STEP === 0);
  const shown = ahead.map(({ time, condition, ...hour }) => ({
    time,
    condition: withChance(likelyCondition({ condition, ...hour }, hour.chance), hour.chance, hour.temperature),
    moonAngle: hour.isDay ? null : moonAngle(hour.instant),
    temperature: fahrenheit(hour.temperature),
    chance: hour.chance,
  }));
  const sun = [
    ...daily.sunrise.map((time) => ({ time: localTime(time, forecast), sun: "Sunrise" })),
    ...daily.sunset.map((time) => ({ time: localTime(time, forecast), sun: "Sunset" })),
  ].filter(({ time }) => time > current.time && time < ahead.at(-1).time);
  return [...shown, ...sun]
    .sort((a, b) => (a.time < b.time ? -1 : 1))
    .map(({ time, ...moment }) => ({ weekday: weekdayOf(time.slice(0, 10)), time: timeText(time), ...moment }));
}

/** In km/h. */
const STRONG_GUSTS = 50;

/** What is unusual about this hour, the most important first, as in Highlights.kt. */
function highlightsOf({ gusts, felt, temperature, uv }, currentTemperature) {
  const difference = felt - temperature;
  return [
    gusts >= STRONG_GUSTS && `Gusts ${milesPerHour(gusts)} mph`,
    Math.abs(difference) >= 4 && `Feels like ${fahrenheit(currentTemperature + difference)}°`,
    Math.round(uv) >= 6 && `UV ${Math.round(uv)}`,
  ].filter(Boolean).slice(0, 2);
}

const KEPT = "new-york-imperial";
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

const currentOf = (current, observed = null) => ({
  temperature: fahrenheit(current.temperature_2m),
  condition: observed ?? modelledCondition(current),
  moonAngle: current.is_day === 1 ? null : moonAngle(Date.now()),
});

/** Null when it can't be fetched: the widget does without. */
async function homeWeather() {
  try {
    return currentOf((await getJson(HOME)).current);
  } catch {
    return null;
  }
}

/** What widget.js draws. */
async function fetchWeather() {
  const [forecast, observed, home] = await Promise.all([getJson(FORECAST), observedCondition(), homeWeather()]);
  const { current } = forecast;
  const hours = hoursOf(forecast);
  const nowHour = hours.find(({ time }) => time.slice(0, 13) === current.time.slice(0, 13));
  return {
    now: currentOf(current, observed),
    isWindy: nowHour.gusts >= STRONG_GUSTS,
    highlights: highlightsOf(nowHour, current.temperature_2m),
    home,
    days: daysOf(forecast, hours),
    moments: momentsOf(forecast, hours),
  };
}

/** How far the moon is on its way from new moon to new moon, in degrees, as in Moon.kt. It is full at 180. */
function moonAngle(instant) {
  const sine = (degrees) => Math.sin((degrees * Math.PI) / 180);
  const days = instant / 86400000 - 10957.5; // Since noon UTC on 1 January 2000.
  const mean = 297.85 + 12.19074912 * days;
  const sun = 357.529 + 0.98560028 * days;
  const moon = 134.963 + 13.06499295 * days;
  const angle =
    mean + 6.289 * sine(moon) - 2.1 * sine(sun) + 1.274 * sine(2 * mean - moon) +
    0.658 * sine(2 * mean) + 0.214 * sine(2 * moon) + 0.11 * sine(mean);
  return ((angle % 360) + 360) % 360;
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
