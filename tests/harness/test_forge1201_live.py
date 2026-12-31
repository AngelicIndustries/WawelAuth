"""Synthetic log checks for the manual signed launcher replay."""
import unittest

from forge1201_live import MICROSOFT, verify


class LauncherChatTest(unittest.TestCase):
    owners = [{"name": "Launch", "issuer": MICROSOFT},
              {"name": "WaBeta", "issuer": "http://127.0.0.1:1234/second/sessionserver"}]
    client = "[CHAT] <Launch> wa-before\n[CHAT] <Launch> wa-after\n"
    events = ["<Launch> wa-before", "WaBeta joined the game", "Launch joined the game", "<Launch> wa-after"]

    @staticmethod
    def log(events):
        return "".join("[Server thread/INFO] [minecraft/MinecraftServer]: " + event + "\n" for event in events)

    def test_same_launcher_must_return(self):
        self.assertTrue(verify(self.log(self.events), self.owners, self.client))
        for index in range(len(self.events)):
            with self.subTest(index=index):
                self.assertFalse(verify(self.log(self.events[:index] + self.events[index + 1:]), self.owners, self.client))
        self.assertFalse(verify(self.log(self.events[:-1] + ["<Other> wa-after"]), self.owners, self.client))

    def test_relaunch_between_signed_messages_cannot_pass(self):
        self.assertFalse(verify(self.log(self.events), self.owners, "[CHAT] <Launch> wa-after"))
        self.assertFalse(verify(self.log(self.events), self.owners, "[CHAT] <Launch> wa-before"))

    def test_unsigned_chat_cannot_pass(self):
        for index in (0, 3):
            events = list(self.events)
            events[index] = "[Not Secure] " + events[index]
            self.assertFalse(verify(self.log(events), self.owners, self.client))

    def test_wrong_issuer_fails(self):
        with self.assertRaises(RuntimeError):
            verify(self.log(self.events), self.owners[1:], self.client)
