import sqlite3
import tempfile
import unittest
from pathlib import Path

import search_index
from search_index import Place, Town, Towns, fold, index_words, street_places, write


class SearchIndexTest(unittest.TestCase):
    def test_text_is_folded_like_in_the_app(self) -> None:
        same = {"Marktstätte": "marktstaette", "Reichenaustr. 37": "reichenaustrasse 37", "Café de l'Île": "cafe de l ile", "Straße": "strasse"}
        for text, folded in same.items():
            self.assertEqual(fold(text), folded)
        self.assertEqual(index_words("Münster"), "muenster munster")

    def test_streets_are_split_by_town(self) -> None:
        towns = Towns([Town("Konstanz", 47.66, 9.17, 3.0), Town("Singen", 47.76, 8.84, 2.0)])
        self.assertEqual(towns.at(47.67, 9.18), "Konstanz")
        streets = street_places("Hauptstraße", [(47.66, 9.17), (47.661, 9.171), (47.76, 8.84)], towns)
        self.assertEqual({street.detail for street in streets}, {"Konstanz", "Singen"})

    def test_no_towns_give_no_name(self) -> None:
        self.assertEqual(Towns([]).at(47.0, 9.0), "")

    def test_written_places_are_found(self) -> None:
        with tempfile.TemporaryDirectory() as folder:
            target = Path(folder) / "places.db"
            write([Place("Münster", "Konstanz", "Sight", 47.6634, 9.1759, 5, "kirche")], target)
            query = "SELECT name, lat FROM places WHERE id IN (SELECT docid FROM words WHERE words MATCH ?)"
            for text in ("munst*", "muenster konstanz", "kirche"):
                self.assertEqual(sqlite3.connect(target).execute(query, (text,)).fetchall(), [("Münster", 47663400)])

    def test_signs_are_left_out(self) -> None:
        self.assertIsNone(search_index.poi_kind({"tourism": "information", "name": "Seerundweg"}))
        self.assertEqual(search_index.poi_kind({"shop": "toys", "name": "Spiel"}), (5, "Shop", "toys"))

    def test_kinds_have_folded_words(self) -> None:
        for _, label, words in search_index.KINDS.values():
            self.assertEqual(words, fold(words), label)


unittest.main()
