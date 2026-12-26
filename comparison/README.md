# Forecast comparison

A temporary job that finds out whether another weather service forecasts rain better than Open-Meteo, before the
app switches to one. Nothing here is part of the app.

Every 3 hours, [`compare-forecasts.yml`](../.github/workflows/compare-forecasts.yml) runs `collect.py`, which asks
Open-Meteo, MET Norway, OpenWeather and Pirate Weather for the forecast at a few airports. It also fetches the
airports' own weather reports, which show whether it really rained.

This repository is public, so the airports are in a secret and each answer is encrypted with `public-key.pem` before
it is saved on the `forecast-data` branch. The owner has the private key, and reads a file with:

```sh
openssl cms -decrypt -inform DER -inkey private-key.pem -in <file> | gunzip
```

The job needs these repository secrets:

| Secret | Value |
|---|---|
| `OPENWEATHER_API_KEY` | A key with OpenWeather's "One Call by Call" subscription |
| `PIRATE_WEATHER_API_KEY` | A key with Pirate Weather's free plan |
| `COMPARISON_STATIONS` | The airports' four-letter ICAO codes, with commas between them |

When the comparison is over, delete this directory, the workflow, the secrets and the `forecast-data` branch.
