"""Host-side format tests. Run python -m unittest discover -s tools -p test_roomcheck.py."""
import importlib.util
import json
import shutil
import tempfile
import unittest
from pathlib import Path

import jsonschema


TOOLS = Path(__file__).resolve().parent
SPEC = importlib.util.spec_from_file_location("roomcheck_validator", TOOLS / "validate-roomcheck.py")
validator = importlib.util.module_from_spec(SPEC)
SPEC.loader.exec_module(validator)


class RoomFormatTest(unittest.TestCase):
    def setUp(self):
        temporary = tempfile.TemporaryDirectory()
        self.addCleanup(temporary.cleanup)
        self.room = Path(temporary.name) / "room"
        shutil.copytree(TOOLS.parent / "review/M5a/sample-roomcheck", self.room)

    def test_reader_accepts_synthetic_writer_fixture(self):
        self.assertIn("400 sensor rows", validator.validate(self.room))

    def test_rejects_unlabelled_route_and_misaligned_prompt(self):
        path = self.room / "manifest.json"
        original = path.read_bytes()
        manifest = json.loads(original)
        manifest["headphones"]["kind"] = "unknown"
        path.write_text(json.dumps(manifest))
        with self.assertRaises(jsonschema.ValidationError):
            validator.validate(self.room)
        path.write_bytes(original)
        path = self.room / "prompts.json"
        prompts = json.loads(path.read_text())
        prompts[0]["window_start_s"] += .1
        path.write_text(json.dumps(prompts))
        with self.assertRaisesRegex(ValueError, "prompt clock"):
            validator.validate(self.room)

    def test_rejects_short_raw_and_missing_sensor_row(self):
        path = self.room / "audio_raw.wav"
        raw = path.read_bytes()
        path.write_bytes(raw[:-4])
        with self.assertRaisesRegex(ValueError, "truncated"):
            validator.validate(self.room)
        path.write_bytes(raw)
        path = self.room / "sensors.csv"
        path.write_text("\n".join(path.read_text().splitlines()[:-1]) + "\n")
        with self.assertRaisesRegex(ValueError, "sensor coverage"):
            validator.validate(self.room)
