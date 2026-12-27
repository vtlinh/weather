// Weather in the form that weather.js has it, for the widget when New York's can't be fetched.

/** Of a moon a little past its first quarter. */
const moonAngle = 110;

const day = (weekday, condition, high, low, chance) => ({ weekday, condition, moonAngle: null, high, low, chance });
const hour = (weekday, time, condition, temperature, chance) => ({ weekday, time, condition, moonAngle: null, temperature, chance });
const nightHour = (...values) => ({ ...hour(...values), moonAngle });

export const SAMPLE = {
  now: { temperature: 77, condition: "partly-cloudy", moonAngle: null },
  isWindy: false,
  highlights: ["UV 7"],
  home: { temperature: 64, condition: "clear", moonAngle: null },
  days: [
    day("Wed", "partly-cloudy", 81, 72, 9),
    day("Thu", "light-rain", 75, 66, 62),
    day("Fri", "clear", 79, 64, 4),
    day("Sat", "cloudy", 77, 68, 24),
    day("Sun", "thunderstorm", 73, 64, 78),
    day("Mon", "clear", 75, 63, 2),
  ],
  moments: [
    hour("Wed", "4 PM", "partly-cloudy", 81, 5),
    hour("Wed", "6 PM", "clear", 79, 5),
    { weekday: "Wed", time: "7:12 PM", sun: "Sunset" },
    nightHour("Wed", "8 PM", "clear", 75, 8),
    nightHour("Wed", "10 PM", "partly-cloudy", 72, 15),
    nightHour("Thu", "12 AM", "possible-rain", 70, 55),
    nightHour("Thu", "2 AM", "light-rain", 68, 71),
    nightHour("Thu", "4 AM", "cloudy", 66, 35),
    { weekday: "Thu", time: "6:38 AM", sun: "Sunrise" },
    hour("Thu", "8 AM", "light-rain", 68, 64),
    hour("Thu", "10 AM", "rain", 70, 83),
    hour("Thu", "12 PM", "light-rain", 73, 58),
  ],
};
