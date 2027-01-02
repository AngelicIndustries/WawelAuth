"""Protocol 763 fixture framing before and after Set Compression."""
from io import BytesIO
import unittest
import zlib

from forge1201 import field, login_frame, login_packet, size_prefix


class LoginPacketTest(unittest.TestCase):
    def test_switch_to_compression_between_packets(self):
        query = b"\x04\x01\x02id"
        reason = b"\x00" + field(b"refused")
        stream = BytesIO(field(b"\x03\x08") + field(b"\x00" + query) + field(b"\x09" + zlib.compress(reason)))
        self.assertEqual(login_packet(stream, None).read(), b"\x03\x08")
        self.assertEqual(login_packet(stream, 8).read(), query)
        self.assertEqual(login_packet(stream, 8).read(), reason)
        self.assertEqual(stream.read(), b"")

    def test_reply_matches_negotiated_threshold(self):
        reply = b"\x02\x01\x00"
        self.assertEqual(login_frame(reply, None), field(reply))
        self.assertEqual(login_frame(reply, 256), field(b"\x00" + reply))
        self.assertEqual(login_frame(reply, 3), field(b"\x03" + zlib.compress(reply)))

    def test_compressed_length_must_match(self):
        for size in (127, 129):
            with self.subTest(size=size), self.assertRaisesRegex(RuntimeError, "invalid compressed"):
                login_packet(BytesIO(field(size_prefix(size) + zlib.compress(b"x" * 128))), 0)
