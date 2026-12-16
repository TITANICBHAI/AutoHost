"""P8 part 2 capabilities through the simulator: files.shared, net.ws, net.server, audio, power,
ui.overlay, device.settings, device.screen control, tasks.run, android.api.direct.

The sim returns broker envelopes exactly like the real bridge, so these tests pin the SDK surface
and the honest error shapes (plan §19 layer 5 — PC-runnable, no phone needed).
"""
import base64
import unittest

import support

from autohost import (android, audio, device, errors, events, files, net, power, tasks, ui)
from autohost_sim.device import FakeDevice

TREE = "content://com.android.externalstorage.documents/tree/primary%3ADownload"


def make_runtime(device: FakeDevice):
    return support.runtime_for(device)


SCREENS = {
    "main": {"package": "com.fixture", "activity": "com.fixture.MainActivity", "nodes": []},
}


class FilesSharedTests(unittest.TestCase):
    def setUp(self):
        self.device = FakeDevice(SCREENS, launch_map={"com.fixture": "main"})
        make_runtime(self.device)
        self.device.add_tree(TREE, {"notes/a.txt": "hello", "b.bin": b"\x00\x01"})

    def test_list_read_write_delete_round_trip(self):
        rows = files.shared.list(TREE, "notes")
        self.assertEqual(["a.txt"], [r["name"] for r in rows])
        self.assertEqual("hello", files.shared.read(TREE, "notes/a.txt"))
        raw = files.shared.read(TREE, "b.bin", binary=True)
        self.assertEqual(b"\x00\x01", raw)
        written = files.shared.write(TREE, "notes/c.txt", "world")
        self.assertEqual(5, written)
        self.assertEqual("world", files.shared.read(TREE, "notes/c.txt"))
        self.assertTrue(files.shared.delete(TREE, "notes/c.txt"))
        with self.assertRaises(errors.NotFound):
            files.shared.read(TREE, "notes/c.txt")

    def test_ungranted_tree_is_scope_violation(self):
        with self.assertRaises(errors.ScopeViolation):
            files.shared.list("content://other/tree/x")

    def test_traversal_is_rejected(self):
        with self.assertRaises(errors.ScopeViolation):
            files.shared.read(TREE, "../../etc/passwd")

    def test_media_round_trip_and_permission_gate(self):
        rows = files.shared.media_list("images")
        self.assertEqual([], rows)
        rid = files.shared.media_write("shot.png", b"png-bytes", media_type="images")
        rows = files.shared.media_list("images")
        self.assertEqual([rid], [r["id"] for r in rows])
        self.assertEqual(b"png-bytes", files.shared.media_read(rid, binary=True))
        self.assertTrue(files.shared.media_delete(rid))

        self.device.media_permission = False
        with self.assertRaises(errors.CapabilityUnavailable) as ctx:
            files.shared.media_list()
        self.assertIn("runtime permission", str(ctx.exception))


def archive_of(entries):
    """A zip file's bytes holding the given (name, text) entries; the names are written exactly as given."""
    import io
    import zipfile

    buffer = io.BytesIO()
    with zipfile.ZipFile(buffer, "w") as archive:
        for name, body in entries:
            archive.writestr(name, body)
    return buffer.getvalue()


class FilesSharedOpsTests(unittest.TestCase):
    """INT-G4 (ADR-111): make a folder, copy, move, zip and unzip inside one granted tree."""

    def setUp(self):
        self.device = FakeDevice(SCREENS, launch_map={"com.fixture": "main"})
        make_runtime(self.device)
        self.device.add_tree(TREE, {"docs/a.txt": "A", "docs/sub/b.txt": "B", "c.txt": "C"})

    def names(self, path=""):
        return sorted(r["name"] for r in files.shared.list(TREE, path))

    def test_mkdir_makes_the_parents_too_and_says_so_only_once(self):
        self.assertTrue(files.shared.mkdir(TREE, "made/deep/er"))
        self.assertEqual(["deep"], self.names("made"))
        self.assertEqual([], self.names("made/deep/er"))
        self.assertFalse(files.shared.mkdir(TREE, "made/deep"))
        with self.assertRaises(errors.CapabilityUnavailable):
            files.shared.mkdir(TREE, "c.txt/inside")
        with self.assertRaises(errors.InvalidArgs):
            files.shared.mkdir(TREE, "")

    def test_copy_keeps_the_original_and_move_takes_it_away(self):
        self.assertEqual(1, files.shared.copy(TREE, "c.txt", "out/c2.txt"))
        self.assertEqual("C", files.shared.read(TREE, "out/c2.txt"))
        self.assertEqual("C", files.shared.read(TREE, "c.txt"))
        self.assertTrue(files.shared.move(TREE, "c.txt", "out/c3.txt"))
        self.assertEqual("C", files.shared.read(TREE, "out/c3.txt"))
        with self.assertRaises(errors.NotFound):
            files.shared.read(TREE, "c.txt")

    def test_a_move_leaves_the_folder_it_came_from(self):
        files.shared.move(TREE, "docs/a.txt", "elsewhere/a.txt")
        files.shared.move(TREE, "docs/sub/b.txt", "elsewhere/b.txt")
        self.assertEqual(["sub"], self.names("docs"))
        self.assertEqual([], self.names("docs/sub"))

    def test_nothing_is_replaced_unless_overwrite_is_true(self):
        files.shared.write(TREE, "x.txt", "old")
        with self.assertRaises(errors.InvalidArgs):
            files.shared.copy(TREE, "c.txt", "x.txt")
        self.assertEqual("old", files.shared.read(TREE, "x.txt"))
        files.shared.copy(TREE, "c.txt", "x.txt", overwrite=True)
        self.assertEqual("C", files.shared.read(TREE, "x.txt"))
        with self.assertRaises(errors.InvalidArgs):
            files.shared.move(TREE, "c.txt", "x.txt")
        with self.assertRaises(errors.InvalidArgs):
            files.shared.copy(TREE, "docs", "docs2")
        with self.assertRaises(errors.InvalidArgs):
            files.shared.copy(TREE, "c.txt", "c.txt")
        with self.assertRaises(errors.NotFound):
            files.shared.copy(TREE, "missing.txt", "z.txt")

    def test_zip_then_unzip_gives_everything_back_including_an_empty_folder(self):
        files.shared.mkdir(TREE, "docs/empty")
        packed = files.shared.zip(TREE, ["docs", "c.txt"], "out/pack.zip")
        self.assertEqual({"files": 3, "bytes": 3}, packed)
        self.assertEqual(["pack.zip"], self.names("out"))
        unpacked = files.shared.unzip(TREE, "out/pack.zip", "restored")
        self.assertEqual({"files": 3, "bytes": 3}, unpacked)
        self.assertEqual("A", files.shared.read(TREE, "restored/docs/a.txt"))
        self.assertEqual("B", files.shared.read(TREE, "restored/docs/sub/b.txt"))
        self.assertEqual("C", files.shared.read(TREE, "restored/c.txt"))
        self.assertEqual(["a.txt", "empty", "sub"], self.names("restored/docs"))
        with self.assertRaises(errors.InvalidArgs):
            files.shared.unzip(TREE, "out/pack.zip", "restored")
        again = files.shared.unzip(TREE, "out/pack.zip", "restored", overwrite=True)
        self.assertEqual({"files": 3, "bytes": 3}, again)

    def test_zip_refuses_what_it_cannot_do(self):
        files.shared.write(TREE, "other/a.txt", "O")
        with self.assertRaises(errors.NotFound):
            files.shared.zip(TREE, ["nothing"], "o.zip")
        with self.assertRaises(errors.InvalidArgs):
            files.shared.zip(TREE, ["docs"], "docs/inside.zip")
        with self.assertRaises(errors.InvalidArgs):
            files.shared.zip(TREE, ["docs/a.txt", "other/a.txt"], "o.zip")
        with self.assertRaises(errors.InvalidArgs):
            files.shared.zip(TREE, [], "o.zip")
        with self.assertRaises(errors.InvalidArgs):
            files.shared.zip(TREE, [str(n) for n in range(201)], "o.zip")
        files.shared.zip(TREE, ["c.txt"], "o.zip")
        with self.assertRaises(errors.InvalidArgs):
            files.shared.zip(TREE, ["docs"], "o.zip")
        self.assertEqual(["c.txt", "docs", "o.zip", "other"], self.names())

    def test_an_archive_that_points_outside_the_folder_writes_nothing(self):
        for name in ("../evil.txt", "/abs.txt", "a/../../b.txt", "C:/x.txt", "a\\b.txt", "./../c.txt"):
            self.device.add_tree(TREE, {"evil.zip": archive_of([("ok.txt", "fine"), (name, "bad")])})
            with self.assertRaises(errors.InvalidArgs, msg=name):
                files.shared.unzip(TREE, "evil.zip", "dest")
            self.assertEqual(["evil.zip"], self.names(), name)

    def test_an_archive_with_too_many_entries_is_refused_before_it_writes(self):
        entries = [("f%d.txt" % n, "x") for n in range(1001)]
        self.device.add_tree(TREE, {"many.zip": archive_of(entries)})
        with self.assertRaises(errors.InvalidArgs):
            files.shared.unzip(TREE, "many.zip", "dest")
        self.assertEqual(["many.zip"], self.names())
        self.device.add_tree(TREE, {"fits.zip": archive_of(entries[:1000])})
        self.assertEqual({"files": 1000, "bytes": 1000}, files.shared.unzip(TREE, "fits.zip", "dest"))

    def test_an_archive_that_unpacks_to_too_much_is_refused_by_what_it_really_holds(self):
        self.device.archive_max_bytes = 1_000
        self.device.add_tree(TREE, {"big.zip": archive_of([("zeros.bin", "0" * 5_000)])})
        with self.assertRaises(errors.InvalidArgs):
            files.shared.unzip(TREE, "big.zip", "dest")
        self.assertEqual(["big.zip"], self.names())

    def test_an_archive_cannot_unpack_over_a_file_where_a_folder_must_go(self):
        self.device.add_tree(TREE, {
            "pack.zip": archive_of([("docs/a.txt", "A")]), "dest": "a file", "other/docs": "a file too",
        })
        with self.assertRaises(errors.InvalidArgs):
            files.shared.unzip(TREE, "pack.zip", "dest")
        with self.assertRaises(errors.InvalidArgs):
            files.shared.unzip(TREE, "pack.zip", "other", overwrite=True)
        self.assertEqual("a file too", files.shared.read(TREE, "other/docs"))

    def test_not_a_zip_and_missing_and_folder_are_refused(self):
        self.device.add_tree(TREE, {"note.zip": "plain text, not a zip", "d/x.txt": "x"})
        with self.assertRaises(errors.InvalidArgs):
            files.shared.unzip(TREE, "note.zip", "dest")
        with self.assertRaises(errors.NotFound):
            files.shared.unzip(TREE, "gone.zip", "dest")
        with self.assertRaises(errors.InvalidArgs):
            files.shared.unzip(TREE, "d", "dest")

    def test_paths_that_leave_the_tree_and_ungranted_trees_are_scope_violations(self):
        attempts = (
            lambda: files.shared.copy(TREE, "c.txt", "../x.txt"),
            lambda: files.shared.move(TREE, "c.txt", "/x.txt"),
            lambda: files.shared.zip(TREE, ["../c.txt"], "o.zip"),
            lambda: files.shared.zip(TREE, ["c.txt"], "../o.zip"),
            lambda: files.shared.unzip(TREE, "a.zip", "../out"),
            lambda: files.shared.mkdir(TREE, "../x"),
            lambda: files.shared.mkdir("content://other/tree/x", "x"),
            lambda: files.shared.copy("content://other/tree/x", "c.txt", "d.txt"),
        )
        for attempt in attempts:
            with self.assertRaises(errors.ScopeViolation):
                attempt()
        self.assertEqual(["c.txt", "docs"], self.names())


class NetWsTests(unittest.TestCase):
    def setUp(self):
        self.device = FakeDevice(SCREENS, launch_map={"com.fixture": "main"})
        make_runtime(self.device)
        self.device.ws_endpoints["ws://sim.local/feed"] = ["one", "two"]

    def test_connect_send_recv_close(self):
        handle = net.ws.connect("ws://sim.local/feed")
        self.assertTrue(handle)
        self.assertTrue(net.ws.send(handle, "hi"))
        self.device.ws_endpoints["ws://sim.local/feed"].insert(0, "ack")
        frame = net.ws.recv(handle, timeout_ms=100)
        self.assertEqual("text", frame["kind"])
        self.assertEqual("ack", frame["text"])
        self.assertTrue(net.ws.close(handle))

    def test_scope_enforced(self):
        self.device.ws_scope_domains = ["other.local"]
        with self.assertRaises(errors.ScopeViolation):
            net.ws.connect("ws://sim.local/feed")

    def test_sdk_validates_url(self):
        with self.assertRaises(errors.InvalidArgs):
            net.ws.connect("http://sim.local/feed")


class NetServerTests(unittest.TestCase):
    def setUp(self):
        self.device = FakeDevice(SCREENS, launch_map={"com.fixture": "main"})
        make_runtime(self.device)

    def test_status_and_hook_names(self):
        status = net.webhook_status()
        self.assertTrue(status["running"])
        self.assertEqual(8082, status["port"])
        self.assertFalse(status["lan"])
        self.device.hook_names = ["inbox"]
        self.assertEqual(["inbox"], net.webhook_names())


class AudioTests(unittest.TestCase):
    def setUp(self):
        self.device = FakeDevice(SCREENS, launch_map={"com.fixture": "main"})
        make_runtime(self.device)

    def test_volume_read_and_set(self):
        vol = audio.volume("music")
        self.assertEqual(8, vol["level"])
        changed = audio.volume("music", level=50)
        # max is 15 → 50% maps to level 8, which reads back as 53% (honest rounding, both ways)
        self.assertEqual(8, changed["level"])
        self.assertEqual(53, changed["percent"])
        self.assertEqual(8, audio.volume("music")["level"])

    def test_volume_validates(self):
        with self.assertRaises(errors.InvalidArgs):
            audio.volume("nonsense")
        with self.assertRaises(errors.InvalidArgs):
            audio.volume("music", level=150)

    def test_ringer_and_dnd(self):
        self.assertEqual("normal", audio.ringer()["mode"])
        self.assertEqual("vibrate", audio.ringer("vibrate")["mode"])
        self.assertFalse(audio.dnd()["on"])

    def test_speak_vibrate_play_sound_are_recorded(self):
        self.assertTrue(audio.speak("hello", queue=True)["spoken"])
        self.assertTrue(audio.vibrate(150)["vibrated"])
        self.assertTrue(audio.play_sound("confirm")["played"])
        self.assertEqual(1, len(self.device.tts_log))
        self.assertEqual([150], self.device.vibrate_log)
        self.assertEqual(["confirm"], self.device.played_tones)
        with self.assertRaises(errors.InvalidArgs):
            audio.speak("")

    def test_flashlight_honest_unavailable(self):
        self.assertTrue(audio.flashlight(True)["on"])
        self.device.torch_available = False
        with self.assertRaises(errors.CapabilityUnavailable):
            audio.flashlight(True)

    def test_media_keys_are_sent_one_at_a_time(self):
        for key in audio.MEDIA_KEYS:
            self.assertTrue(audio.media_key(key)["sent"])
        self.assertEqual(["play_pause", "play", "pause", "next", "previous", "stop"], self.device.media_key_log)

    def test_media_key_rejects_an_unknown_key(self):
        with self.assertRaises(errors.InvalidArgs):
            audio.media_key("rewind")
        self.assertEqual([], self.device.media_key_log)


class PowerTests(unittest.TestCase):
    def setUp(self):
        self.device = FakeDevice(SCREENS, launch_map={"com.fixture": "main"})
        make_runtime(self.device)

    def test_battery_state(self):
        state = power.battery()
        self.assertEqual(80, state["level"])
        self.assertFalse(state["charging"])
        self.device.battery_state = {"level": 15, "charging": True, "plugged": "ac", "health": "good"}
        self.assertTrue(power.battery()["charging"])

    def test_wake_lock_and_keep_awake(self):
        self.assertTrue(power.wake_lock(reason="long job")["held"])
        self.assertTrue(self.device.wake_lock_held)
        power.wake_lock(hold=False)
        self.assertFalse(self.device.wake_lock_held)
        self.assertTrue(power.keep_awake(True)["on"])


class UiOverlayTests(unittest.TestCase):
    def setUp(self):
        self.device = FakeDevice(SCREENS, launch_map={"com.fixture": "main"})
        make_runtime(self.device)

    def test_highlight_panel_clear(self):
        self.assertTrue(ui.highlight(10, 20, 30, 40, label="target")["shown"])
        self.assertTrue(ui.panel("step 2/5", corner="bottom")["shown"])
        kinds = [o["kind"] for o in self.device.overlays]
        self.assertEqual(["highlight", "panel"], kinds)
        self.assertTrue(ui.overlay_clear()["cleared"])
        self.assertEqual([], self.device.overlays)

    def test_a11y_off_is_honest(self):
        self.device.a11y_overlay_connected = False
        with self.assertRaises(errors.CapabilityUnavailable):
            ui.panel("nope")

    def test_sdk_validates(self):
        with self.assertRaises(errors.InvalidArgs):
            ui.highlight(-1, 0, 10, 10)
        with self.assertRaises(errors.InvalidArgs):
            ui.panel("")


class DeviceSettingsTests(unittest.TestCase):
    def setUp(self):
        self.device = FakeDevice(SCREENS, launch_map={"com.fixture": "main"})
        make_runtime(self.device)
        self.device.settings_table = {("secure", "enabled_notification_listeners"): "app.autohost/x"}

    def test_read_and_read_many(self):
        row = device.settings_read("secure", "enabled_notification_listeners")
        self.assertEqual("app.autohost/x", row["value"])
        values = device.settings_read_many("secure", ["enabled_notification_listeners", "nope"])
        values = values.get("values", values)
        self.assertEqual("app.autohost/x", values["enabled_notification_listeners"])
        self.assertIsNone(values["nope"])

    def test_table_validated(self):
        with self.assertRaises(errors.InvalidArgs):
            device.settings_read("bogus", "x")


class ScreenControlTests(unittest.TestCase):
    def setUp(self):
        self.device = FakeDevice(SCREENS, launch_map={"com.fixture": "main"})
        make_runtime(self.device)

    def test_wake_and_lock(self):
        self.device.screen_on = False
        self.assertTrue(device.screen.wake()["on"])
        self.assertTrue(device.screen.lock()["locked"])
        self.assertFalse(self.device.screen_on)

    def test_keyguard_dismiss_honest_about_secure(self):
        self.device.keyguard_secured = False
        self.assertTrue(device.screen.dismiss_keyguard()["dismissed"])
        self.device.keyguard_secured = True
        result = device.screen.dismiss_keyguard()
        self.assertFalse(result["dismissed"])
        self.assertTrue(result["secure"])

    def test_brightness_gated(self):
        self.assertEqual(60, device.screen.brightness()["level"])
        self.device.write_settings_granted = True
        self.assertEqual(30, device.screen.brightness(30)["level"])
        self.device.write_settings_granted = False
        with self.assertRaises(errors.CapabilityUnavailable):
            device.screen.brightness(10)
        with self.assertRaises(errors.InvalidArgs):
            device.screen.brightness(120)


class TasksRunTests(unittest.TestCase):
    def setUp(self):
        self.device = FakeDevice(SCREENS, launch_map={"com.fixture": "main"})
        make_runtime(self.device)

    def test_chain_success(self):
        self.device.chain_results["app.autohost.sample.hello"] = {"status": "SUCCEEDED", "result": "ok"}
        outcome = tasks.run("app.autohost.sample.hello")
        self.assertEqual("SUCCEEDED", outcome["status"])

    def test_unknown_task_not_found(self):
        with self.assertRaises(errors.NotFound):
            tasks.run("app.autohost.missing")

    def test_sdk_validates(self):
        with self.assertRaises(errors.InvalidArgs):
            tasks.run("")


class AndroidDirectTests(unittest.TestCase):
    def setUp(self):
        android._AUTHORIZED = False  # module-global gate: reset per test
        self.device = FakeDevice(SCREENS, launch_map={"com.fixture": "main"})
        make_runtime(self.device)

    def test_gate_switch_off(self):
        self.assertFalse(android.is_authorized())
        with self.assertRaises(errors.PermissionDenied):
            android.authorize()
        with self.assertRaises(errors.CapabilityUnavailable):
            android.jclass("java.lang.String")

    def test_gate_without_grant(self):
        self.device.raw_api_switch = True
        with self.assertRaises(errors.PermissionDenied):
            android.authorize()

    def test_authorized_then_passthrough_needs_device(self):
        self.device.raw_api_switch = True
        self.device.raw_bridge_authorized = True
        marker = android.authorize()
        self.assertTrue(marker["authorized"])
        self.assertTrue(android.is_authorized())
        with self.assertRaises(errors.CapabilityUnavailable):
            android.jclass("java.lang.String")  # honest: no Chaquopy on the PC

    def test_system_service_before_gate(self):
        with self.assertRaises(errors.CapabilityUnavailable):
            android.system_service("window")


if __name__ == "__main__":
    unittest.main()
