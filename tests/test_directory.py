"""Small, synthetic import checks. No personal or business data needed."""
from pathlib import Path
import sys
import unittest

sys.path.insert(0, str(Path(__file__).resolve().parents[1] / "pipeline"))
from national import Directory, uid

def fixture(n, name="מאפיית השלושה", city="חיפה", street="העצמאות 8", lat=32.81, phone=None):
    return dict(name=name, alt=None, city=city, addr=street, lat=lat, lng=35.01,
                cat="מאפיות ולחם", origin="fixture", src_id=uid(str(n)),
                phones=[(phone, phone, 2)] if phone else [])

class DirectoryTest(unittest.TestCase):
    def setUp(self):
        self.d = Directory()
        self.assertIsNone(self.d.add(fixture(1, phone="040000000")))

    def test_address(self):
        self.assertEqual(self.d.add(fixture(2, "מאפיית-השלושה", lat=32.82)), "address")

    def test_shared_phone_for_separate_branches(self):
        self.assertIsNone(self.d.add(fixture(3, street="יפו 90", lat=32.83, phone="040000000")))

    def test_same_building_different_shop(self):
        self.assertIsNone(self.d.add(fixture(4, "לחם הכפר")))

    def test_nearby_in_different_labels(self):
        self.assertEqual(self.d.add(fixture(5, city="נשר", lat=32.8101)), "near_name")

    def test_duplicate_identifier(self):
        self.assertEqual(self.d.add(fixture(1, "שם חלופי")), "uid")

if __name__ == "__main__":
    unittest.main()
