#!/usr/bin/env python3
"""Writes app/src/main/res/raw/airports.txt: every airport with scheduled flights, from OurAirports (public domain).

A line is the airport's name, a tab, and the corners of its area as latitudes and longitudes. The area is what lies between
the ends of its runways, and REACH km around that. Measured at some 20 airports, no terminal is farther than 0.6 km from there.
Run it again to take in new airports."""

import csv
import io
import math
import re
import urllib.request
from pathlib import Path

SOURCE = "https://raw.githubusercontent.com/davidmegginson/ourairports-data/main/"
TARGET = Path(__file__).parent.parent / "app/src/main/res/raw/airports.txt"
# The largest first, which counts where two are side by side.
TYPES = ["large_airport", "medium_airport", "small_airport"]
REACH = 1.0
# Around the middle of an airport whose runways nobody has recorded.
REACH_WITHOUT_RUNWAYS = 1.5
# A runway farther from the middle is a mistake in the data.
FARTHEST_RUNWAY = 8
KM_PER_DEGREE = 111.2
LONGEST_NAME = 32


def rows(name):
    with urllib.request.urlopen(SOURCE + name) as answer:
        return list(csv.DictReader(io.TextIOWrapper(answer, "utf-8")))


def is_wanted(airport):
    """Every real airport with flights to book has a code. What has none is often a private strip or a test entry."""
    has_code = airport["iata_code"] or airport["icao_code"]
    is_on_pole = abs(float(airport["latitude_deg"])) > 89
    return airport["scheduled_service"] == "yes" and airport["type"] in TYPES and has_code and not is_on_pole


def short(name):
    """Without what makes it too long for a widget. The state or country follows a comma, so the name has none."""
    first, _, other = name.partition(" / ")
    # "Nagoya Airport / JASDF Komaki Air Base", but "Halifax / Stanfield International Airport"
    name = first if "Airport" in first or "Airport" not in other else f"{first} {other}"
    name = re.sub(r"\([^)]*\)", "", name).replace("International ", "")
    if "Airport," in name:
        name = name.split(",")[0]
    name = " ".join(name.replace(",", "").split())
    if len(name) > LONGEST_NAME:
        # "El Salvador Airport Saint Óscar Arnulfo Romero y Galdámez"
        name = re.sub(r"(?<= Airport)\b.*", "", name)
    if len(name) > LONGEST_NAME:
        # "São Paulo/Guarulhos–Governor André Franco Montoro Airport"
        name = re.sub(r"\s*(–| - ).*Airport$", " Airport", name)
    return name


def outline(points):
    """The corners of the smallest area without dents around all points."""

    def half(points):
        corners = []
        for x, y in points:
            while len(corners) > 1:
                (ax, ay), (bx, by) = corners[-2:]
                if (bx - ax) * (y - ay) - (by - ay) * (x - ax) > 0:
                    break
                corners.pop()
            corners.append((x, y))
        return corners[:-1]

    points = sorted(set(points))
    return half(points) + half(points[::-1])


def area(middle, runway_ends):
    """In degrees."""
    latitude, longitude = middle
    km_east = KM_PER_DEGREE * math.cos(math.radians(latitude))
    ends = [((lat - latitude) * KM_PER_DEGREE, (lon - longitude) * km_east) for lat, lon in runway_ends]
    ends = [end for end in ends if math.hypot(*end) < FARTHEST_RUNWAY]
    # An octagon around each point, whose sides are this far away.
    radius = (REACH if ends else REACH_WITHOUT_RUNWAYS) / math.cos(math.pi / 8)
    around = [(radius * math.cos(i * math.pi / 4), radius * math.sin(i * math.pi / 4)) for i in range(8)]
    corners = outline([(x + dx, y + dy) for x, y in [(0, 0), *ends] for dx, dy in around])
    return [(latitude + x / KM_PER_DEGREE, longitude + y / km_east) for x, y in corners]


def main():
    runway_ends = {}
    for runway in rows("runways.csv"):
        for end in ("le", "he"):
            position = runway[end + "_latitude_deg"], runway[end + "_longitude_deg"]
            if runway["closed"] == "0" and all(position):
                runway_ends.setdefault(runway["airport_ref"], []).append(tuple(map(float, position)))
    airports = [it for it in rows("airports.csv") if is_wanted(it)]
    airports.sort(key=lambda it: (TYPES.index(it["type"]), it["ident"]))
    lines = []
    for airport in airports:
        middle = float(airport["latitude_deg"]), float(airport["longitude_deg"])
        corners = area(middle, runway_ends.get(airport["id"], []))
        lines.append(short(airport["name"]) + "\t" + " ".join(f"{lat:.3f} {lon:.3f}" for lat, lon in corners) + "\n")
    TARGET.parent.mkdir(exist_ok=True)
    TARGET.write_text("".join(lines), "utf-8")


main()
