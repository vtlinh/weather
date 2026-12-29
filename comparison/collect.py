"""Asks four weather services for the forecast at the airports around one place.

Prints everything as one JSON object, answers unchanged. The repository and its logs are public, so nothing else
that is printed may say which airports these are, and an error may not show a URL, which holds a place or a key.
"""

import concurrent.futures
import csv
import gzip
import http.client
import itertools
import json
import math
import os
import sys
import time
import urllib.error
import urllib.request

# So many that some of them have rain on most days. Every 3 hours, this makes 640 calls a day to each service,
# of the 1,000 that OpenWeather gives for free.
AIRPORTS = 80

# OpenWeather allows 60 calls a minute.
SECONDS_BETWEEN_CALLS = 1.1


def fetch(url):
    # MET Norway refuses clients that don't name themselves.
    request = urllib.request.Request(url, headers={"User-Agent": "forecast-comparison/1.0"})
    # Short, so that one service that hangs doesn't use up the job's time.
    with urllib.request.urlopen(request, timeout=10) as response:
        return response.read()


def fetch_airports(url):
    """Tries again when it fails, because a run can save nothing without knowing the airports."""
    for seconds in (10, 30, 60):
        try:
            return fetch(url)
        except (OSError, http.client.HTTPException) as error:
            print(f"::warning::aviationweather.gov failed: {type(error).__name__}", file=sys.stderr)
            time.sleep(seconds)
    return fetch(url)


def fetch_chosen_airports():
    """The position of each airport in the secret, by its code. The first is the place that matters."""
    codes = os.environ["COMPARISON_STATIONS"].replace(" ", "")
    airports = json.loads(fetch_airports(f"https://aviationweather.gov/api/data/stationinfo?ids={codes}&format=json"))
    positions = {airport["icaoId"]: (airport["lat"], airport["lon"]) for airport in airports}
    stations = codes.split(",")
    # A KeyError would show the airport in the log.
    known = {station: positions[station] for station in stations if station in positions}
    print(f"Found {len(known)} of the {len(stations)} airports in the secret", file=sys.stderr)
    return known


def fetch_open_airports():
    """The position of each airport in the world that reported its weather in the last hour or so, by its code."""
    table = gzip.decompress(fetch_airports("https://aviationweather.gov/data/cache/metars.cache.csv.gz")).decode()
    header = table.index("raw_text,station_id,")
    return {
        row["station_id"]: (float(row["latitude"]), float(row["longitude"]))
        for row in csv.DictReader(table[header:].splitlines())
        if row["latitude"] and row["longitude"]
    }


def by_distance(positions, center):
    center_latitude, center_longitude = center
    width = math.cos(math.radians(center_latitude))

    def distance(station):
        latitude, longitude = positions[station]
        return math.hypot(latitude - center_latitude, (longitude - center_longitude) * width)

    return {station: positions[station] for station in sorted(positions, key=distance)}


def choose_airports():
    """The ones in the secret, even while they are closed, and then the nearest others."""
    chosen = fetch_chosen_airports()
    center = next(iter(chosen.values()))
    airports = chosen | by_distance(fetch_open_airports(), center)
    return dict(itertools.islice(airports.items(), AIRPORTS))


def open_meteo_url(latitude, longitude):
    return (
        f"https://api.open-meteo.com/v1/forecast?latitude={latitude}&longitude={longitude}"
        "&forecast_days=3&timeformat=unixtime&current=temperature_2m,weather_code,precipitation,cloud_cover"
        "&hourly=temperature_2m,weather_code,precipitation,precipitation_probability,cloud_cover"
    )


def met_norway_url(latitude, longitude):
    return f"https://api.met.no/weatherapi/locationforecast/2.0/complete?lat={latitude}&lon={longitude}"


def openweather_url(latitude, longitude):
    return (
        f"https://api.openweathermap.org/data/3.0/onecall?lat={latitude}&lon={longitude}"
        f"&units=metric&exclude=minutely,alerts&appid={os.environ['OPENWEATHER_API_KEY']}"
    )


def pirate_weather_url(latitude, longitude):
    return (
        f"https://api.pirateweather.net/forecast/{os.environ['PIRATE_WEATHER_API_KEY']}/{latitude},{longitude}"
        "?units=si&exclude=minutely,alerts"
    )


SERVICES = {
    "open-meteo": open_meteo_url,
    "met-norway": met_norway_url,
    "openweather": openweather_url,
    "pirate-weather": pirate_weather_url,
}


def fetch_forecasts(service, positions):
    """By airport. One whose forecast fails is left out, and the others go on."""
    forecasts = {}
    for station, position in positions.items():
        try:
            forecasts[station] = json.loads(fetch(SERVICES[service](*position)))
        except urllib.error.HTTPError as error:
            print(f"::warning::{service} answered {error.code}", file=sys.stderr)
        except (OSError, http.client.HTTPException, ValueError) as error:
            print(f"::warning::{service} failed: {type(error).__name__}", file=sys.stderr)
        time.sleep(SECONDS_BETWEEN_CALLS)
    print(f"{service}: {len(forecasts)} of {len(positions)} airports", file=sys.stderr)
    return forecasts


def main():
    fetched_at = int(time.time())
    positions = choose_airports()
    with concurrent.futures.ThreadPoolExecutor() as pool:
        answers = pool.map(lambda service: fetch_forecasts(service, positions), SERVICES)
        forecasts = dict(zip(SERVICES, answers))
    json.dump({"fetched_at": fetched_at, "positions": positions, "forecasts": forecasts}, sys.stdout)


main()
