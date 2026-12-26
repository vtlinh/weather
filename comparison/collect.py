"""Asks four weather services for the forecast at some airports, and the airports for the weather they saw.

Prints everything as one JSON object, answers unchanged. The repository and its logs are public, so nothing else
that is printed may say which airports these are, and an error may not show a URL, which holds a place or a key.
"""

import http.client
import json
import os
import sys
import time
import urllib.error
import urllib.request

# Longer than the time between two runs, so that a late or skipped run loses no report.
REPORT_HOURS = 24


def fetch_json(url):
    # MET Norway refuses clients that don't name themselves.
    request = urllib.request.Request(url, headers={"User-Agent": "forecast-comparison/1.0"})
    with urllib.request.urlopen(request, timeout=30) as response:
        return json.load(response)


def forecast_urls(latitude, longitude):
    openweather_key = os.environ["OPENWEATHER_API_KEY"]
    pirate_weather_key = os.environ["PIRATE_WEATHER_API_KEY"]
    return {
        "open-meteo": "https://api.open-meteo.com/v1/forecast"
        f"?latitude={latitude}&longitude={longitude}&forecast_days=3&timeformat=unixtime"
        "&current=temperature_2m,weather_code,precipitation,cloud_cover"
        "&hourly=temperature_2m,weather_code,precipitation,precipitation_probability,cloud_cover",
        "met-norway": "https://api.met.no/weatherapi/locationforecast/2.0/complete"
        f"?lat={latitude}&lon={longitude}",
        "openweather": "https://api.openweathermap.org/data/3.0/onecall"
        f"?lat={latitude}&lon={longitude}&units=metric&exclude=minutely,alerts&appid={openweather_key}",
        "pirate-weather": f"https://api.pirateweather.net/forecast/{pirate_weather_key}/{latitude},{longitude}"
        "?units=si&exclude=minutely,alerts",
    }


def fetch_forecasts(positions):
    """By service, then by airport. A service that fails is left out for that airport, and the others go on."""
    forecasts = {}
    for station, (latitude, longitude) in positions.items():
        for service, url in forecast_urls(latitude, longitude).items():
            answers = forecasts.setdefault(service, {})
            try:
                answers[station] = fetch_json(url)
            except urllib.error.HTTPError as error:
                print(f"::warning::{service} answered {error.code}", file=sys.stderr)
            except (OSError, http.client.HTTPException, ValueError) as error:
                print(f"::warning::{service} failed: {type(error).__name__}", file=sys.stderr)
    return forecasts


def main():
    stations = os.environ["COMPARISON_STATIONS"].replace(" ", "")
    fetched_at = int(time.time())
    reports = fetch_json(
        f"https://aviationweather.gov/api/data/metar?ids={stations}&format=json&hours={REPORT_HOURS}"
    )
    positions = {report["icaoId"]: (report["lat"], report["lon"]) for report in reports}
    forecasts = fetch_forecasts(positions)
    for service, answers in forecasts.items():
        print(f"{service}: {len(answers)} of {len(stations.split(','))} airports", file=sys.stderr)
    json.dump({"fetched_at": fetched_at, "reports": reports, "forecasts": forecasts}, sys.stdout)


main()
