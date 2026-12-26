# Forecast comparison

A temporary job that finds out whether another weather service forecasts rain better than Open-Meteo, before the
app switches to one. Nothing here is part of the app.

Every 3 hours, [`compare-forecasts.yml`](../.github/workflows/compare-forecasts.yml) runs `collect.py`, which asks
Open-Meteo, MET Norway, OpenWeather and Pirate Weather for the forecast at 80 airports around one place. The
airports' own weather reports then show whether it really rained. They aren't saved here, because
[aviationweather.gov](https://aviationweather.gov/data/api/) keeps those of the last 15 days.

This repository is public, so the place is in a secret and each answer is encrypted with `public-key.pem` before
it is saved on the `forecast-data` branch. The owner has the private key, and reads a file with:

```sh
openssl cms -decrypt -inform DER -inkey private-key.pem -in <file> | gunzip
```

The job needs these repository secrets:

| Secret | Value |
|---|---|
| `OPENWEATHER_API_KEY` | A key with OpenWeather's "One Call by Call" subscription |
| `PIRATE_WEATHER_API_KEY` | A key with Pirate Weather's free plan |
| `COMPARISON_STATIONS` | Airports by their four-letter ICAO codes, with commas between them. The first is the place, and the nearest others are added |

When the comparison is over, delete this directory, the workflow, the secrets and the `forecast-data` branch.
