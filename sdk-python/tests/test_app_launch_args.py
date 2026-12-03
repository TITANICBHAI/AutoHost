"""INT-N5a: device.app.launch offers activity, uri and user in its signature and in the capability spec, but the phone only
ever opened the app's main screen and dropped the rest without a word (a script that passed a link got the app's home
screen). The phone now refuses them in plain words and points at the intents capability, and the simulator refuses them
the same way, so a script tested off the phone behaves the same on it."""
import unittest

import support
from autohost import errors
from autohost._core import uninstall


class LaunchArguments(unittest.TestCase):
    def setUp(self):
        self.device = support.press_device()
        support.runtime_for(self.device)

    def tearDown(self):
        uninstall()

    def test_a_plain_launch_still_opens_the_app(self):
        from autohost import device
        self.assertEqual(device.app.launch("com.example.app")["result"], "LAUNCHED_VERIFIED")
        self.assertEqual(self.device.current, "home")

    def test_a_link_is_refused_and_nothing_is_opened(self):
        from autohost import device
        before = self.device.current
        with self.assertRaises(errors.InvalidArgs) as caught:
            device.app.launch("com.example.app", uri="https://example.com/")
        self.assertIn("'uri'", caught.exception.message)
        self.assertIn("open_url", caught.exception.message)
        self.assertEqual(self.device.current, before)

    def test_a_screen_and_a_user_are_both_named_in_the_refusal(self):
        from autohost import device
        with self.assertRaises(errors.InvalidArgs) as caught:
            device.app.launch("com.example.app", activity="com.example.app.Main", user=10)
        self.assertIn("'activity', 'user'", caught.exception.message)


if __name__ == "__main__":
    unittest.main()
