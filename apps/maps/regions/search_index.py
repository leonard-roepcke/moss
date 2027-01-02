import math
import re
import sqlite3
import unicodedata
from collections import defaultdict
from dataclasses import dataclass
from pathlib import Path

import osmium

UMLAUTS = str.maketrans({"ä": "ae", "ö": "oe", "ü": "ue", "ß": "ss", "æ": "ae", "ø": "o", "œ": "oe"})
PLACES = {"city": 0, "town": 1, "village": 2, "suburb": 3, "quarter": 4, "neighbourhood": 5, "hamlet": 5, "island": 4, "locality": 7}
PLACE_REACH = {"city": 3.0, "town": 2.0, "village": 1.0, "hamlet": 0.6}
STREET_RANK, POI_RANK, ADDRESS_RANK = 4, 5, 8
KINDS = {
    ("railway", "station"): (3, "Train station", "bahnhof"),
    ("railway", "halt"): (3, "Train station", "bahnhof haltepunkt"),
    ("aeroway", "aerodrome"): (3, "Airport", "flughafen flugplatz"),
    ("amenity", "university"): (3, "University", "universitaet hochschule"),
    ("amenity", "hospital"): (3, "Hospital", "krankenhaus klinikum spital"),
    ("amenity", "ferry_terminal"): (3, "Ferry", "faehre hafen"),
    ("amenity", "restaurant"): (POI_RANK, "Restaurant", "essen gasthaus"),
    ("amenity", "fast_food"): (POI_RANK, "Fast food", "imbiss doener essen"),
    ("amenity", "cafe"): (POI_RANK, "Cafe", "kaffee"),
    ("amenity", "ice_cream"): (POI_RANK, "Ice cream", "eis eisdiele"),
    ("amenity", "bar"): (POI_RANK, "Bar", "kneipe"),
    ("amenity", "pub"): (POI_RANK, "Pub", "kneipe"),
    ("amenity", "pharmacy"): (POI_RANK, "Pharmacy", "apotheke"),
    ("amenity", "doctors"): (POI_RANK, "Doctor", "arzt praxis"),
    ("amenity", "dentist"): (POI_RANK, "Dentist", "zahnarzt"),
    ("amenity", "bank"): (POI_RANK, "Bank", "sparkasse"),
    ("amenity", "atm"): (POI_RANK, "Cash machine", "geldautomat bankomat"),
    ("amenity", "fuel"): (POI_RANK, "Petrol station", "tankstelle benzin"),
    ("amenity", "charging_station"): (POI_RANK, "Charging station", "ladestation ladesaeule"),
    ("amenity", "parking"): (6, "Parking", "parkplatz parkhaus"),
    ("amenity", "bicycle_repair_station"): (POI_RANK, "Bike repair", "fahrrad reparatur"),
    ("amenity", "post_office"): (POI_RANK, "Post office", "post paket"),
    ("amenity", "library"): (POI_RANK, "Library", "bibliothek buecherei"),
    ("amenity", "school"): (POI_RANK, "School", "schule gymnasium"),
    ("amenity", "kindergarten"): (6, "Kindergarten", "kita"),
    ("amenity", "cinema"): (POI_RANK, "Cinema", "kino"),
    ("amenity", "theatre"): (POI_RANK, "Theatre", "theater"),
    ("amenity", "place_of_worship"): (POI_RANK, "Place of worship", "kirche"),
    ("amenity", "police"): (POI_RANK, "Police", "polizei"),
    ("amenity", "townhall"): (POI_RANK, "Town hall", "rathaus buergerbuero"),
    ("amenity", "toilets"): (6, "Toilets", "toilette wc"),
    ("amenity", "drinking_water"): (6, "Drinking water", "trinkwasser brunnen"),
    ("shop", "supermarket"): (POI_RANK, "Supermarket", "supermarkt einkaufen"),
    ("shop", "bakery"): (POI_RANK, "Bakery", "baeckerei baecker"),
    ("shop", "bicycle"): (POI_RANK, "Bike shop", "fahrradladen fahrrad"),
    ("shop", "chemist"): (POI_RANK, "Drugstore", "drogerie"),
    ("shop", "doityourself"): (POI_RANK, "Hardware store", "baumarkt"),
    ("shop", "mall"): (POI_RANK, "Shopping centre", "einkaufszentrum"),
    ("tourism", "hotel"): (POI_RANK, "Hotel", "unterkunft"),
    ("tourism", "hostel"): (POI_RANK, "Hostel", "jugendherberge unterkunft"),
    ("tourism", "guest_house"): (6, "Guest house", "pension unterkunft"),
    ("tourism", "camp_site"): (POI_RANK, "Campsite", "campingplatz camping"),
    ("tourism", "museum"): (POI_RANK, "Museum", ""),
    ("tourism", "viewpoint"): (6, "Viewpoint", "aussichtspunkt"),
    ("tourism", "attraction"): (POI_RANK, "Sight", "sehenswuerdigkeit"),
    ("leisure", "swimming_area"): (POI_RANK, "Swimming", "strandbad baden"),
    ("leisure", "sports_centre"): (POI_RANK, "Sports centre", "sporthalle"),
    ("leisure", "fitness_centre"): (POI_RANK, "Gym", "fitnessstudio"),
    ("leisure", "park"): (POI_RANK, "Park", ""),
    ("leisure", "playground"): (6, "Playground", "spielplatz"),
    ("leisure", "marina"): (6, "Marina", "yachthafen hafen"),
    ("natural", "peak"): (POI_RANK, "Peak", "berg gipfel"),
    ("natural", "beach"): (POI_RANK, "Beach", "strand baden"),
    ("historic", "castle"): (POI_RANK, "Castle", "schloss burg"),
    ("highway", "bus_stop"): (6, "Bus stop", "bushaltestelle"),
}
OTHER_KINDS = {"shop": "Shop", "office": "Office", "craft": "Craft", "tourism": "Sight", "leisure": "Leisure", "historic": "Historic"}

KIND_KEYS = ("railway", "aeroway", "amenity", "shop", "tourism", "leisure", "natural", "historic", "highway")
USEFUL = {*KIND_KEYS, *OTHER_KINDS, "place", "addr:housenumber"}


@dataclass(frozen=True)
class Place:
    name: str
    detail: str
    kind: str
    lat: float
    lon: float
    rank: int
    words: str = ""


@dataclass(frozen=True)
class Town:
    name: str
    lat: float
    lon: float
    reach: float


def tidy(text: str) -> str:
    plain = "".join(char for char in unicodedata.normalize("NFKD", text) if not unicodedata.combining(char))
    tokens = re.sub(r"[^a-z0-9]+", " ", plain).split()
    return " ".join(token + "asse" if token.endswith("str") else token for token in tokens)


def fold(text: str) -> str:
    return tidy(unicodedata.normalize("NFC", text).lower().translate(UMLAUTS))


def index_words(text: str) -> str:
    primary, bare = fold(text), tidy(text.lower().replace("ß", "ss"))
    extra = [token for token in bare.split() if token not in primary.split()]
    return " ".join([primary, *extra])


def distance(lat: float, lon: float, other_lat: float, other_lon: float) -> float:
    return math.hypot(lat - other_lat, (lon - other_lon) * math.cos(math.radians(lat)))


class Towns:
    def __init__(self, towns: list[Town]) -> None:
        self.towns = towns
        self.known: dict[tuple[int, int], str] = {}

    def at(self, lat: float, lon: float) -> str:
        cell = (round(lat * 400), round(lon * 300))
        if cell not in self.known:
            near = (cell[0] / 400, cell[1] / 300)
            best = min(self.towns, key=lambda town: distance(*near, town.lat, town.lon) / town.reach, default=None)
            self.known[cell] = best.name if best else ""
        return self.known[cell]


def poi_kind(tags: dict[str, str]) -> tuple[int, str, str] | None:
    for key in KIND_KEYS:
        found = KINDS.get((key, tags.get(key, "")))
        if found:
            return found
    if not tags.get("name"):
        return None
    return next(((POI_RANK, label, tags[key].replace("_", " ")) for key, label in OTHER_KINDS.items() if tags.get(key, "information") != "information"), None)


def middle(item) -> tuple[float, float] | None:
    if item.is_node():
        return item.lat, item.lon
    points = [node for node in (next(iter(item.outer_rings())) if item.is_area() else item.nodes) if node.location.valid()]
    if not points:
        return None
    if item.is_way():
        return points[len(points) // 2].lat, points[len(points) // 2].lon
    return sum(node.lat for node in points) / len(points), sum(node.lon for node in points) / len(points)


class Collector:
    def __init__(self, box: tuple[float, float, float, float]) -> None:
        self.box = box
        self.towns: list[Town] = []
        self.places: list[Place] = []
        self.pois: list[tuple] = []
        self.addresses: dict[tuple, tuple[float, float]] = {}
        self.streets: dict[str, list[tuple[float, float]]] = defaultdict(list)

    def take(self, item) -> None:
        if item.is_relation() or (item.is_way() and item.is_closed() and "highway" not in item.tags):
            return
        tags = {tag.k: tag.v for tag in item.tags}
        if USEFUL.isdisjoint(tags):
            return
        spot = middle(item)
        if spot and self.box[1] <= spot[0] <= self.box[3] and self.box[0] <= spot[1] <= self.box[2]:
            self.take_tags(item.is_node(), item.is_way(), tags, spot)

    def take_tags(self, node: bool, way: bool, tags: dict[str, str], spot: tuple[float, float]) -> None:
        name, place = tags.get("name", ""), tags.get("place", "")
        if node and name and place in PLACES:
            self.places.append(Place(name, "", place.capitalize(), *spot, PLACES[place]))
            if place in PLACE_REACH:
                self.towns.append(Town(name, *spot, PLACE_REACH[place]))
        if way and "highway" in tags:
            if name:
                self.streets[name].append(spot)
            return
        kind = poi_kind(tags)
        street, number = tags.get("addr:street") or tags.get("addr:place", ""), tags.get("addr:housenumber", "")
        address = f"{street} {number}".strip()
        city = " ".join(filter(None, (tags.get("addr:postcode", ""), tags.get("addr:city", ""))))
        if kind:
            self.pois.append((name or tags.get("brand") or kind[1], address, tags.get("addr:city", ""), kind, spot))
        if street and number:
            self.addresses.setdefault((address, city), spot)

    def result(self) -> list[Place]:
        towns = Towns(self.towns)
        streets = [place for name, spots in self.streets.items() for place in street_places(name, spots, towns)]
        pois = [
            Place(name, ", ".join(filter(None, (address, city or towns.at(*spot)))), kind[1], *spot, kind[0], f"{kind[1]} {kind[2]}")
            for name, address, city, kind, spot in self.pois
        ]
        addresses = [
            Place(address, city if city.strip("0123456789 ") else f"{city} {towns.at(*spot)}".strip(), "Address", *spot, ADDRESS_RANK)
            for (address, city), spot in self.addresses.items()
        ]
        return sorted([*self.places, *streets, *unique(pois), *addresses], key=lambda place: (place.rank, place.name))


def street_places(name: str, spots: list[tuple[float, float]], towns: Towns) -> list[Place]:
    by_town: dict[str, list[tuple[float, float]]] = defaultdict(list)
    for spot in spots:
        by_town[towns.at(*spot)].append(spot)
    return [Place(name, town, "Street", *central(group), STREET_RANK) for town, group in by_town.items()]


def central(spots: list[tuple[float, float]]) -> tuple[float, float]:
    lat, lon = (sum(values) / len(spots) for values in zip(*spots, strict=True))
    return min(spots, key=lambda spot: distance(lat, lon, *spot))


def unique(pois: list[Place]) -> list[Place]:
    return list({(poi.name, poi.kind, round(poi.lat, 3), round(poi.lon, 3)): poi for poi in pois}.values())


def write(places: list[Place], target: Path) -> None:
    target.unlink(missing_ok=True)
    with sqlite3.connect(target) as database:
        database.executescript(
            """
            PRAGMA page_size = 4096;
            CREATE TABLE places(id INTEGER PRIMARY KEY, name TEXT, detail TEXT, kind TEXT, lat INTEGER, lon INTEGER, rank INTEGER);
            CREATE VIRTUAL TABLE words USING fts4(content="", text, prefix="2,3");
            PRAGMA user_version = 1;
            """
        )
        for i, place in enumerate(places, 1):
            position = (round(place.lat * 1e6), round(place.lon * 1e6))
            database.execute("INSERT INTO places VALUES(?,?,?,?,?,?,?)", (i, place.name, place.detail, place.kind, *position, place.rank))
            words = index_words(f"{place.name} {place.detail} {place.words}")
            database.execute("INSERT INTO words(docid, text) VALUES(?,?)", (i, words))
        database.execute("CREATE INDEX places_lat ON places(lat)")
        database.execute("INSERT INTO words(words) VALUES('optimize')")
    connection = sqlite3.connect(target)
    connection.execute("VACUUM")
    connection.close()


def build(source: Path, box: tuple[float, float, float, float], target: Path) -> int:
    collector = Collector(box)
    for item in osmium.FileProcessor(str(source)).with_areas().with_filter(osmium.filter.EmptyTagFilter()):
        collector.take(item)
    places = collector.result()
    write(places, target)
    return len(places)
