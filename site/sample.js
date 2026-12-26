// Weather in the form that weather.js has it, for the widget when New York's can't be fetched.

/** Of a moon a little past its first quarter. */
const moonAngle = 110;

const day = (weekday, condition, high, low, chance) => ({ weekday, condition, moonAngle: null, high, low, chance });
const hour = (weekday, time, condition, temperature, chance) => ({ weekday, time, condition, moonAngle: null, temperature, chance });
const nightHour = (...values) => ({ ...hour(...values), moonAngle });

export const SAMPLE = {
  now: { temperature: 25, condition: "partly-cloudy", moonAngle: null },
  isWindy: false,
  highlights: ["UV 7"],
  home: { temperature: 18, condition: "clear", moonAngle: null },
  days: [
    day("Wed", "partly-cloudy", 27, 22, 9),
    day("Thu", "light-rain", 24, 19, 62),
    day("Fri", "clear", 26, 18, 4),
    day("Sat", "cloudy", 25, 20, 24),
    day("Sun", "thunderstorm", 23, 18, 78),
    day("Mon", "clear", 24, 17, 2),
  ],
  moments: [
    hour("Wed", "4 PM", "partly-cloudy", 27, 5),
    hour("Wed", "6 PM", "clear", 26, 5),
    { weekday: "Wed", time: "7:12 PM", sun: "Sunset" },
    nightHour("Wed", "8 PM", "clear", 24, 8),
    nightHour("Wed", "10 PM", "partly-cloudy", 22, 15),
    nightHour("Thu", "12 AM", "possible-rain", 21, 55),
    nightHour("Thu", "2 AM", "light-rain", 20, 71),
    nightHour("Thu", "4 AM", "cloudy", 19, 35),
    { weekday: "Thu", time: "6:38 AM", sun: "Sunrise" },
    hour("Thu", "8 AM", "light-rain", 20, 64),
    hour("Thu", "10 AM", "rain", 21, 83),
    hour("Thu", "12 PM", "light-rain", 23, 58),
  ],
};
