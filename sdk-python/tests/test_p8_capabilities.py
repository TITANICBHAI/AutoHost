"""P8 part 1 capabilities through the simulator: notifications, clipboard, intents, events.

The sim returns broker envelopes exactly like the real bridge, so these tests pin the SDK surface
and the honest error shapes (plan §19 layer 5 — PC-runnable, no phone needed).
"""
import unittest

import support

import support

from autohost import clipboard, errors, events, intents, notifications
from autohost_sim.device import FakeDevice


def make_runtime(device: FakeDevice):
    return support.runtime_for(device)


SCREENS = {
    "main": {"package": "com.fixture", "activity": "com.fixture.MainActivity", "nodes": []},
}


class NotificationsTests(unittest.TestCase):
    def setUp(self):
        self.device = FakeDevice(SCREENS, launch_map={"com.fixture": "main"})
        make_runtime(self.device)

    def test_list_and_read(self):
        self.device.inject_notification("n1", "com.mail", title="Invoice", text="due tomorrow")
        rows = notifications.list()
        self.assertEqual(1, len(rows))
        self.assertEqual("Invoice", rows[0]["title"])
        full = notifications.read("n1")
        self.assertEqual("com.mail", full["package"])

    def test_list_package_filter(self):
        self.device.inject_notification("n1", "com.mail", title="a")
        self.device.inject_notification("n2", "com.chat", title="b")
        rows = notifications.list(package="com.chat")
        self.assertEqual(["n2"], [r["id"] for r in rows])

    def test_press_by_label_and_index(self):
        self.device.inject_notification("n1", "com.mail", title="a", actions=["Open", "Archive"])
        result = notifications.press("n1", "Archive")
        self.assertEqual(1, result["action_index"])
        self.assertEqual(0, notifications.press("n1", 0)["action_index"])

    def test_press_without_actions_is_invalid(self):
        self.device.inject_notification("n1", "com.mail", title="a")
        with self.assertRaises(errors.InvalidArgs):
            notifications.press("n1")

    def test_dismiss_and_dismiss_all(self):
        self.device.inject_notification("n1", "com.mail", title="a")
        self.device.inject_notification("n2", "com.mail", title="b", ongoing=True)
        self.assertTrue(notifications.dismiss("n1")["dismissed"])
        result = notifications.dismiss_all()
        self.assertEqual(0, result["dismissed"])  # only the ongoing one is left
        self.assertEqual(1, len(notifications.list()))

    def test_wait_for_found_and_timeout(self):
        self.device.inject_notification("n1", "com.mail", title="Invoice due")
        found = notifications.wait_for(title_regex="Invoice", timeout_ms=100)
        self.assertTrue(found["found"])
        with self.assertRaises(errors.Timeout):
            notifications.wait_for(title_regex="nope", timeout_ms=50)

    # INT-N6a: plain words and "only what arrived after" (mirrors the phone's wait_for).
    def test_wait_for_plain_words_match_title_or_text_in_any_case(self):
        self.device.inject_notification("n1", "com.gem", title="Your VIDEO is ready", text="Tap to watch")
        self.assertTrue(notifications.wait_for(contains="video is ready", timeout_ms=100)["found"])
        self.assertTrue(notifications.wait_for(contains="TAP TO", timeout_ms=100)["found"])
        with self.assertRaises(errors.Timeout):
            notifications.wait_for(contains="Your.*ready", timeout_ms=50)  # words, not a pattern

    def test_wait_for_since_ignores_a_notification_that_was_already_there(self):
        self.device.inject_notification("old", "com.gem", title="Video ready", posted_at_ms=1_000)
        with self.assertRaises(errors.Timeout):
            notifications.wait_for(package="com.gem", contains="ready", since_ms=2_000, timeout_ms=50)
        self.device.inject_notification("new", "com.gem", title="Video ready", posted_at_ms=2_000)
        found = notifications.wait_for(package="com.gem", contains="ready", since_ms=2_000, timeout_ms=50)
        self.assertEqual("new", found["notification"]["id"])

    def test_wait_for_words_stay_inside_the_named_app(self):
        self.device.inject_notification("x", "com.other", title="Video ready")
        with self.assertRaises(errors.Timeout):
            notifications.wait_for(package="com.gem", contains="video", timeout_ms=50)

    # INT-N6b: the simulator's wait polls in virtual time, so a notification can arrive while it waits.
    def test_wait_for_sees_a_notification_that_arrives_while_it_waits(self):
        self.device.schedule_notification(30_000, "n1", "com.gem", title="Video ready")
        found = notifications.wait_for(package="com.gem", contains="ready", timeout_ms=60_000)
        self.assertEqual("n1", found["notification"]["id"])
        self.assertGreaterEqual(self.device.clock.slept, 30.0)

    def test_wait_for_gives_up_when_the_arrival_is_later_than_the_wait(self):
        self.device.schedule_notification(90_000, "n1", "com.gem", title="Video ready")
        with self.assertRaises(errors.Timeout):
            notifications.wait_for(package="com.gem", contains="ready", timeout_ms=60_000)

    def test_a_notification_injected_now_counts_as_posted_now(self):
        started_ms = int(self.device.clock.now().timestamp() * 1000)
        self.device.inject_notification("n1", "com.gem", title="Video ready")
        self.assertTrue(notifications.wait_for(contains="ready", since_ms=started_ms, timeout_ms=50)["found"])

    def test_sdk_validates_args(self):
        with self.assertRaises(errors.InvalidArgs):
            notifications.read("")
        with self.assertRaises(errors.InvalidArgs):
            notifications.wait_for(timeout_ms=-1)
        with self.assertRaises(errors.InvalidArgs):
            notifications.wait_for(since_ms=-5)
        with self.assertRaises(errors.InvalidArgs):
            notifications.wait_for(since_ms=True)
        with self.assertRaises(errors.InvalidArgs):
            notifications.wait_for(contains=5)


class ClipboardTests(unittest.TestCase):
    def setUp(self):
        self.device = FakeDevice(SCREENS, launch_map={"com.fixture": "main"})
        make_runtime(self.device)

    def test_set_then_get_while_focused(self):
        clipboard.set("hello")
        result = clipboard.get()
        self.assertEqual("hello", result["text"])
        self.assertTrue(result["focused"])

    def test_background_read_is_honest(self):
        clipboard.set("secret")
        self.device.clipboard_focused = False
        with self.assertRaises(errors.CapabilityUnavailable) as ctx:
            clipboard.get()
        self.assertIn("device.ime.clipboard_get", str(ctx.exception))

    def test_set_validates(self):
        with self.assertRaises(errors.InvalidArgs):
            clipboard.set(123)


class IntentsTests(unittest.TestCase):
    def setUp(self):
        self.device = FakeDevice(SCREENS, launch_map={"com.fixture": "main"})
        make_runtime(self.device)

    def test_open_url_allows_http_https_only(self):
        self.assertTrue(intents.open_url("https://example.com")["dispatched"])
        with self.assertRaises(errors.ScopeViolation):
            intents.open_url("intent://evil")

    def test_open_settings_known_pages(self):
        self.assertTrue(intents.open_settings("wifi")["dispatched"])
        with self.assertRaises(errors.ScopeViolation):
            intents.open_settings("root")

    def test_start_activity_and_broadcast_dispatch(self):
        result = intents.start_activity(action="com.example.RUN", extras={"k": "1"})
        self.assertTrue(result["dispatched"])
        self.assertFalse(result["verified"])  # honest: unverified by design
        self.assertTrue(intents.broadcast("com.example.PING")["dispatched"])
        kinds = [(i["method"], i["action"]) for i in self.device.intents_dispatched]
        self.assertIn(("start_activity", "com.example.RUN"), kinds)
        self.assertIn(("broadcast", "com.example.PING"), kinds)


class EventsTests(unittest.TestCase):
    def setUp(self):
        self.device = FakeDevice(SCREENS, launch_map={"com.fixture": "main"})
        make_runtime(self.device)

    def test_recent_returns_injected_events(self):
        self.device.emit_event("screen.on")
        self.device.emit_event("battery.low", payload={"level": 14})
        rows = events.recent()
        self.assertEqual(2, len(rows))
        self.assertEqual("battery.low", rows[-1]["kind"])

    def test_recent_filters_by_kind(self):
        self.device.emit_event("screen.on")
        self.device.emit_event("battery.low")
        rows = events.recent(kinds=["battery.low"])
        self.assertEqual(["battery.low"], [r["kind"] for r in rows])

    def test_recent_limit(self):
        for i in range(5):
            self.device.emit_event("screen.on")
        self.assertEqual(2, len(events.recent(limit=2)))


if __name__ == "__main__":
    unittest.main()
