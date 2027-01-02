#!/usr/bin/env python3
"""Generate testing/golden/flow_vectors.json from the Python reference (autohost_ref.flows).

The committed file is the shared contract: the sdk-python replay test (test_flow_vectors.py) and
the Kotlin :runtime:flow FlowInterpreterGoldenTest both assert against it case by case — same
pattern as schedule_vectors.json (ADR-039). Regenerate only when the contract changes, and
record why in docs/DECISIONS.md.

Case model (data-only; the Kotlin test rebuilds the same harness from this file):

    {
      "kind": "run",                       # run | parse_error
      "name": "press_button_happy_path",
      "flow": { ...flow document... },
      "config": {}, "profile": {}, "env": {}, "secrets": {}, "run": {"attempt": 1},
      "api_level": 29,
      "subflows": {"child": { ...flow document... }},
      "device": {
        "screens": {"<name>": {"package": "...", "nodes": [...], "hidden_nodes": [...],
                               "reveal_after": 3, "on_click": {"<id>": "<screen>"}}},
        "start": "home" | null,            # foreground screen at t0 (null = launcher)
        "launch_map": {"<package>": "<screen>"},
        "installed": ["<package>"],        # defaults to the launch_map keys
        "screenshot": true,
        "prompt_answers": {"<title>": "<answer>"},   # missing title = nobody answers
        "system_notifications": [{"id": "n1", "package": "...", "title": "...", "text": "...",
                                  "posted_at_ms": 1000}],      # already in the shade (INT-N6b)
        "notification_arrivals": [{"after_ms": 30000, "id": "n2", "package": "...", "title": "...",
                                   "posted_at_ms": 40000}],    # posted while a wait polls (virtual time)
        "fail_first": {"device.ui.click": [{"code": "TIMEOUT", "message": "busy",
                                            "retryable": true}]}
      },
      "expected": {
        "outcome": { ...run_flow() result... },
        "calls": [["device.app", "launch", { ...exact args... }], ...],
        "events": [{ ...interpreter events, no ts... }, ...]
      }
    }

Node fields mirror the simulator model: id, text, desc, cls, clickable, editable, checked,
selected, focused, password, bounds [l,t,r,b] (bounds/cls/flags are auto-filled when omitted,
node i gets bounds [0, 120*i, 1080, 120*i+100]). The broker adapter records every call the
interpreter makes (including ones that fail via fail_first), raises the queued BrokerError
before dispatching, and forwards everything else to the same dispatch table the simulator uses.
"""
import json
import pathlib
import sys

ROOT = pathlib.Path(__file__).resolve().parents[1]
sys.path.insert(0, str(ROOT / "sdk-python"))

from autohost_ref import flows  # noqa: E402
from autohost_ref.flows import BrokerError, Exec  # noqa: E402
from autohost_sim import FakeDevice, SimError, VirtualClock  # noqa: E402

CASES = []


class SimBroker:
    """Broker adapter over the FakeDevice: records calls, can fail the first N of a kind."""

    def __init__(self, device: FakeDevice, fail_first: dict | None = None) -> None:
        self.device = device
        self.calls: list[tuple] = []
        self.fail_first = {tuple(k.rsplit(".", 1)): list(v) for k, v in (fail_first or {}).items()}

    def call(self, capability: str, method: str, args: dict) -> dict:
        self.calls.append((capability, method, dict(args)))
        queued = self.fail_first.get((capability, method))
        if queued:
            spec = queued.pop(0)
            raise BrokerError(spec["code"], spec.get("message", ""),
                              retryable=bool(spec.get("retryable")))
        try:
            out = self.device.dispatch(capability, method, dict(args))
        except SimError as exc:
            raise BrokerError(exc.code, exc.message, retryable=bool(exc.retryable)) from None
        return out if isinstance(out, dict) else {"value": out}


def run_case(name: str, flow: dict, device: dict, *, config=None, profile=None, env=None,
             secrets=None, run=None, api_level=29, subflows=None) -> None:
    screens = device.get("screens", {})
    dev = FakeDevice(
        screens,
        launch_map=device.get("launch_map", {}),
        start=device.get("start"),
        clock=VirtualClock(),
        prompt_answers=device.get("prompt_answers", {}),
        screenshot=device.get("screenshot", True),
        installed=device.get("installed"),
    )
    for seeded in device.get("system_notifications", []):
        dev.inject_notification(seeded["id"], seeded["package"], seeded.get("title", ""), seeded.get("text", ""),
                                posted_at_ms=seeded.get("posted_at_ms"))
    for arrival in device.get("notification_arrivals", []):
        dev.schedule_notification(arrival["after_ms"], arrival["id"], arrival["package"], arrival.get("title", ""),
                                  arrival.get("text", ""), posted_at_ms=arrival.get("posted_at_ms"))
    if "ocr_lines" in device:
        dev.grants.add("vision.read")
        dev.ocr_lines = device["ocr_lines"]
    if "picture_matches" in device:
        dev.grants.add("vision.read")
        dev.picture_matches = device["picture_matches"]
    broker = SimBroker(dev, device.get("fail_first"))
    events: list[dict] = []
    ex = Exec(broker, emit=events.append, check=lambda: None, sleep=broker_sleep(broker),
              api_level=api_level, subflows=subflows)
    outcome = flows.run_flow(flow, ex, config=config or {}, profile=profile or {},
                             env=env or {}, secrets=secrets or {}, run=run or {"attempt": 1})
    case = {
        "kind": "run", "name": name, "flow": flow,
        "expected": {
            "outcome": outcome,
            "calls": [[cap, method, args] for cap, method, args in broker.calls],
            "events": events,
        },
    }
    for key, value in (("config", config), ("profile", profile), ("env", env),
                       ("secrets", secrets), ("run", run), ("subflows", subflows)):
        if value:
            case[key] = value
    if api_level != 29:
        case["api_level"] = api_level
    if device:
        case["device"] = device
    CASES.append(case)


def broker_sleep(broker: SimBroker):
    def sleep(seconds: float) -> None:
        broker.device.clock.sleep(seconds)
    return sleep


def parse_error_case(name: str, flow: dict) -> None:
    try:
        flows.parse_flow(flow)
    except flows.FlowError as exc:
        CASES.append({"kind": "parse_error", "name": name, "flow": flow,
                      "expected": {"error": str(exc)}})
        return
    raise AssertionError(f"parse_error case {name} did not fail")


def node(node_id: str | None = None, text: str | None = None, **kw) -> dict:
    out = dict(kw)
    if node_id:
        out["id"] = node_id
    if text is not None:
        out["text"] = text
    return out


def screens(**named: dict) -> dict:
    return {"screens": named}


# Common screen sets ---------------------------------------------------------
PRESS = screens(
    home={"package": "com.example.app",
          "nodes": [node("fx_title", "Example app", cls="android.widget.TextView"),
                    node("fx_btn_continue", "Continue", cls="android.widget.Button", clickable=True)],
          "on_click": {"fx_btn_continue": "done"}},
    done={"package": "com.example.app",
          "nodes": [node("fx_done", "Done", cls="android.widget.TextView")]},
)
NAV = screens(
    home={"package": "com.example.nav",
          "nodes": [node("fx_home", "Home"), node("btn_open", "Open", clickable=True)],
          "on_click": {"btn_open": "detail"}},
    detail={"package": "com.example.nav", "nodes": [node("fx_detail", "Detail")]},
)
FORM = screens(
    form={"package": "com.example.form",
          "nodes": [node("fx_field", "", editable=True, cls="android.widget.EditText"),
                    node("fx_submit", "Submit", clickable=True)]},
)
LIST = screens(
    list={"package": "com.example.list",
          "nodes": [node("fx_header", "Items"), node(None, "Item"), node(None, "Item")]},
)
SCROLLER = screens(
    scroller={"package": "com.example.scroll",
              "nodes": [node("fx_top", "Top")],
              "hidden_nodes": [node("fx_target", "Target")],
              "reveal_after": 3},
)
STATE = screens(
    a={"package": "com.example.state",
       "nodes": [node("node_state", "A"), node("btn_next", "Next", clickable=True)],
       "on_click": {"btn_next": "b"}},
    b={"package": "com.example.state", "nodes": [node("node_state", "B")]},
)
PRESS_DEVICE = {"screens": PRESS["screens"], "launch_map": {"com.example.app": "home"}}

# ---------------------------------------------------------------------------
# A. happy paths and command mapping (10)
# ---------------------------------------------------------------------------
run_case("press_button_happy_path", {
    "schema": 1, "name": "Press button",
    "steps": [
        {"launchApp": {"package": "com.example.app"}},
        {"waitUntil": {"visible": {"text": ["Continue"]}, "timeout": 5}},
        {"tapOn": {"text": ["Continue"], "retryTapIfNoChange": True}},
        {"setResult": {"code": "pressed"}},
    ],
}, PRESS_DEVICE)

run_case("launch_clear_state_stops_first", {
    "schema": 1, "steps": [{"launchApp": {"package": "com.example.app", "clearState": True}}],
}, {**PRESS_DEVICE, "start": "home"})

run_case("stop_app", {
    "schema": 1, "steps": [{"stopApp": {"package": "com.example.app"}}],
}, {**PRESS_DEVICE, "start": "home"})

run_case("open_link_with_package", {
    "schema": 1, "steps": [{"openLink": {"url": "https://example.com/p", "package": "com.example.app"}}],
}, PRESS_DEVICE)

# INT-N4a: a link goes through device.intent (open_url, or start_activity when an app is named), not device.app launch.
run_case("open_link_without_package", {
    "schema": 1, "steps": [{"openLink": {"url": "https://example.com/p"}}],
}, PRESS_DEVICE)

# The phone only opens http and https addresses (IntentPolicy.checkUrl); anything else fails the step with its code.
run_case("open_link_refuses_a_non_web_address", {
    "schema": 1, "steps": [{"openLink": {"url": "file:///sdcard/x.html"}}],
}, PRESS_DEVICE)

run_case("press_key_back_pops_screen", {
    "schema": 1, "steps": [
        {"launchApp": {"package": "com.example.nav"}},
        {"tapOn": {"id": "btn_open"}},
        {"pressKey": {"key": "back"}},
        {"assertVisible": {"text": "Home"}},
    ],
}, {"screens": NAV["screens"], "launch_map": {"com.example.nav": "home"}})

run_case("scroll_down_synthesises_swipe", {
    "schema": 1, "steps": [{"scroll": {"direction": "down"}}],
}, {"screens": SCROLLER["screens"], "start": "scroller"})

run_case("scroll_left_synthesises_swipe", {
    "schema": 1, "steps": [{"scroll": {"direction": "left"}}],
}, {"screens": SCROLLER["screens"], "start": "scroller"})

run_case("swipe_passthrough_explicit", {
    "schema": 1, "steps": [{"swipe": {"x1": 100, "y1": 200, "x2": 300, "y2": 400, "duration": 250}}],
}, {"screens": SCROLLER["screens"], "start": "scroller"})

# INT-M1: a point may be a share of the screen (1080x2400 here), mixed with pixels; 100% stays on the last pixel.
run_case("swipe_shares_of_the_screen", {
    "schema": 1, "steps": [{"swipe": {"x1": "50%", "y1": 200, "x2": "100%", "y2": "12.5%"}}],
}, {"screens": SCROLLER["screens"], "start": "scroller"})

run_case("hide_keyboard_and_wait_animation", {
    "schema": 1, "steps": [{"hideKeyboard": {}}, {"waitForAnimationToEnd": {"timeout": 3}}],
}, {"screens": FORM["screens"], "start": "form"})

run_case("screenshot_into_env", {
    "schema": 1, "steps": [
        {"takeScreenshot": {"into": "p"}},
        {"log": {"message": "saved ${env.p}"}},
    ],
}, PRESS_DEVICE)

# ---------------------------------------------------------------------------
# B. selector normalization through the broker (6)
# ---------------------------------------------------------------------------
run_case("selector_id_eq_and_state", {
    "schema": 1, "steps": [{"assertVisible": {"id": "fx_btn_continue", "clickable": True}}],
}, {**PRESS_DEVICE, "start": "home"})

run_case("selector_relational_below", {
    "schema": 1, "steps": [{"assertVisible": {"text": "Item", "below": {"id": "fx_header"}}}],
}, {"screens": LIST["screens"], "start": "list"})

run_case("selector_index_second_match", {
    "schema": 1, "steps": [{"assertVisible": {"text": "Item", "index": 1}}],
}, {"screens": LIST["screens"], "start": "list"})

run_case("selector_index_out_of_range_fails", {
    "schema": 1, "steps": [{"assertVisible": {"text": "Item", "index": 5}}],
}, {"screens": LIST["screens"], "start": "list"})

run_case("selector_package_term", {
    "schema": 1, "steps": [{"assertVisible": {"package": "com.example.app", "text": "Done"}}],
}, {**PRESS_DEVICE, "start": "done"})

run_case("selector_contains_mode", {
    "schema": 1, "steps": [{"assertVisible": {"text": {"value": "xampl", "mode": "contains"}}}],
}, {**PRESS_DEVICE, "start": "home"})

# ---------------------------------------------------------------------------
# C. waits and assertions (4)
# ---------------------------------------------------------------------------
run_case("wait_for_times_out", {
    "schema": 1, "steps": [{"waitFor": {"text": "Missing", "timeout": 1}}],
}, PRESS_DEVICE)

run_case("wait_until_not_visible_passes", {
    "schema": 1, "steps": [{"waitUntil": {"notVisible": {"text": "Done"}, "timeout": 2}}],
}, {**PRESS_DEVICE, "start": "home"})

run_case("wait_until_still_visible_fails", {
    "schema": 1, "steps": [{"waitUntil": {"notVisible": {"text": "Continue"}, "timeout": 1}}],
}, {**PRESS_DEVICE, "start": "home"})

run_case("assert_not_visible_fails_when_present", {
    "schema": 1, "steps": [{"assertNotVisible": {"text": "Continue"}}],
}, {**PRESS_DEVICE, "start": "home"})

# ---------------------------------------------------------------------------
# D. text, clipboard, notifications, prompts (7)
# ---------------------------------------------------------------------------
run_case("input_text_secret_resolved", {
    "schema": 1, "steps": [
        {"inputText": {"into": {"id": "fx_field"}, "text": "${secret.pw}", "secret": True}},
        {"setResult": {"code": "typed"}},
    ],
}, {"screens": FORM["screens"], "start": "form"}, secrets={"pw": "s3cr3t"})

run_case("input_text_without_secret_stays_literal", {
    "schema": 1, "steps": [
        {"inputText": {"into": {"id": "fx_field"}, "text": "${secret.pw}"}},
    ],
}, {"screens": FORM["screens"], "start": "form"}, secrets={"pw": "s3cr3t"})

run_case("erase_text_clears_field", {
    "schema": 1, "steps": [
        {"inputText": {"into": {"id": "fx_field"}, "text": "hello"}},
        {"eraseText": {"into": {"id": "fx_field"}}},
        {"copyTextFrom": {"id": "fx_field", "into": "v"}},
        {"setResult": {"code": "cleared", "data": {"text": "${env.v}"}}},
    ],
}, {"screens": FORM["screens"], "start": "form"})

run_case("set_clipboard", {
    "schema": 1, "steps": [{"setClipboard": {"text": "hi"}}],
}, {"screens": FORM["screens"], "start": "form"})

run_case("notify_post", {
    "schema": 1, "steps": [{"notify": {"title": "Backup", "text": "done"}}],
}, PRESS_DEVICE)

run_case("ask_confirm_answered_stores_bool", {
    "schema": 1, "steps": [
        {"ask": {"title": "Go on?", "message": "Ready?", "into": "ok"}},
        {"log": {"message": "answer=${env.ok}"}},
    ],
}, {**PRESS_DEVICE, "prompt_answers": {"Go on?": "yes"}})

run_case("ask_unanswered_ends_waiting_user", {
    "schema": 1, "steps": [{"ask": {"title": "Go on?", "message": "Ready?"}}],
}, PRESS_DEVICE)

# ---------------------------------------------------------------------------
# E. variables and expressions (4)
# ---------------------------------------------------------------------------
run_case("config_profile_templating", {
    "schema": 1, "steps": [
        {"launchApp": {"package": "${config.target}"}},
        {"log": {"message": "user=${profile.user}"}},
    ],
}, PRESS_DEVICE, config={"target": "com.example.app"}, profile={"user": "amy"})

run_case("run_attempt_placeholder", {
    "schema": 1, "steps": [{"log": {"message": "attempt ${run.attempt}"}}],
}, PRESS_DEVICE, run={"attempt": 2})

run_case("define_variables_then_use", {
    "schema": 1, "env": {"name": "world"},
    "steps": [
        {"defineVariables": {"greeting": "hi ${env.name}"}},
        {"log": {"message": "${env.greeting}"}},
    ],
}, PRESS_DEVICE)

run_case("when_true_expression_or", {
    "schema": 1, "steps": [
        {"log": {"message": "go", "when": {"true": "env.n == '2' || config.force"}}},
        {"log": {"message": "no", "when": {"true": "env.n == '3' && config.force"}}},
    ],
}, PRESS_DEVICE, env={"n": "2"}, config={"force": True})

# ---------------------------------------------------------------------------
# F. control flow (9)
# ---------------------------------------------------------------------------
run_case("optional_swallowed_tap", {
    "schema": 1, "steps": [{"tapOn": {"text": "Missing", "optional": True}}],
}, {**PRESS_DEVICE, "start": "home"})

run_case("retry_recovers_from_timeout", {
    "schema": 1, "steps": [
        {"retry": {"times": 2, "steps": [{"tapOn": {"text": "Continue"}}]}},
    ],
}, {**PRESS_DEVICE, "start": "home",
    "fail_first": {"device.ui.click": [{"code": "TIMEOUT", "message": "busy", "retryable": True}]}})

run_case("retry_exhaustion_fails", {
    "schema": 1, "steps": [
        {"retry": {"times": 1, "steps": [{"tapOn": {"text": "Continue"}}]}},
    ],
}, {**PRESS_DEVICE, "start": "home",
    "fail_first": {"device.ui.click": [
        {"code": "TIMEOUT", "message": "busy", "retryable": True},
        {"code": "TIMEOUT", "message": "busy again", "retryable": True}]}})

run_case("retry_any_failure_tries_a_missing_element_again", {
    "schema": 1, "steps": [
        {"retry": {"times": 1, "anyFailure": True, "steps": [{"tapOn": {"text": "Continue"}}]}},
    ],
}, {**PRESS_DEVICE, "start": "home",
    "fail_first": {"device.ui.click": [{"code": "NOT_FOUND", "message": "not there yet"}]}})

run_case("repeat_times_three_logs", {
    "schema": 1, "steps": [
        {"repeat": {"times": 3, "steps": [{"log": {"message": "tick"}}]}},
    ],
}, PRESS_DEVICE)

run_case("repeat_while_exits_when_state_changes", {
    "schema": 1, "env": {"n": "A"},
    "steps": [
        {"launchApp": {"package": "com.example.state"}},
        {"repeat": {"while": "env.n == 'A'", "steps": [
            {"tapOn": {"id": "btn_next", "optional": True}},
            {"copyTextFrom": {"id": "node_state", "into": "n"}},
        ]}},
    ],
}, {"screens": STATE["screens"], "launch_map": {"com.example.state": "a"}})

run_case("run_flow_env_overlay_isolation", {
    "schema": 1, "steps": [
        {"defineVariables": {"x": "1"}},
        {"runFlow": {"file": "child", "env": {"y": "2"}}},
        {"log": {"message": "${env.z}"}},
    ],
}, PRESS_DEVICE, subflows={"child": {"schema": 1, "steps": [
    {"defineVariables": {"z": "9"}},
    {"log": {"message": "${env.x}-${env.y}"}},
]}})

run_case("run_flow_missing_subflow_fails", {
    "schema": 1, "steps": [{"runFlow": {"file": "nope"}}],
}, PRESS_DEVICE)

run_case("hooks_start_failure_blocks_body", {
    "schema": 1,
    "onFlowStart": [{"assertVisible": {"id": "gate"}}],
    "steps": [{"launchApp": {"package": "com.example.app"}}],
}, PRESS_DEVICE)

run_case("hooks_complete_runs_on_success", {
    "schema": 1,
    "onFlowComplete": [{"log": {"message": "bye"}}],
    "steps": [{"log": {"message": "body"}}],
}, PRESS_DEVICE)

# ---------------------------------------------------------------------------
# G. failure typing, redaction, parse errors (4)
# ---------------------------------------------------------------------------
run_case("launch_not_installed_fails", {
    "schema": 1, "steps": [{"launchApp": {"package": "com.missing"}}],
}, PRESS_DEVICE)

run_case("secret_redaction_in_events", {
    "schema": 1, "steps": [{"log": {"message": "pw = s3cr3t"}}],
}, PRESS_DEVICE, secrets={"pw": "s3cr3t"})

parse_error_case("parse_error_two_commands", {
    "schema": 1, "steps": [{"log": {"message": "a"}, "setResult": {"code": "b"}}],
})

parse_error_case("parse_error_swipe_share_over_100", {
    "schema": 1, "steps": [{"swipe": {"x1": "101%", "y1": 200, "x2": 300, "y2": 400}}],
})

parse_error_case("parse_error_unknown_selector_key", {
    "schema": 1, "steps": [{"tapOn": {"xpath": "//foo"}}],
})

# ---------------------------------------------------------------------------
# H. runTask (INT-A): the parse rules both interpreters must state in the same words (5). Running one needs a
#    `tasks.run` model the data-only device does not have, so execution is pinned by each side's own tests.
# ---------------------------------------------------------------------------
parse_error_case("parse_error_run_task_templated_id", {
    "schema": 1, "steps": [{"runTask": {"task": "gemini-${which}"}}],
})

parse_error_case("parse_error_run_task_missing_id", {
    "schema": 1, "steps": [{"runTask": {"into": "r"}}],
})

parse_error_case("parse_error_run_task_args_not_object", {
    "schema": 1, "steps": [{"runTask": {"task": "t", "args": ["x"]}}],
})

parse_error_case("parse_error_run_task_nested_input", {
    "schema": 1, "steps": [{"runTask": {"task": "t", "args": {"a": {"b": 1}}}}],
})

parse_error_case("parse_error_run_task_unknown_key", {
    "schema": 1, "steps": [{"runTask": {"task": "t", "profile": "p"}}],
})

# ---------------------------------------------------------------------------
# I. waitForNotification (INT-N6b): the step first lists the app's notifications to learn the newest arrival time,
#    then waits in slices of at most 60 s for one newer than that (optionally mentioning some words).
# ---------------------------------------------------------------------------
GEM = "com.example.gem"

# "Video ready" from yesterday is already there (posted at 1000); today's arrives 30 s into the wait (posted at 40000).
run_case("wait_for_notification_ignores_an_old_one_and_catches_a_new_one", {
    "schema": 1, "steps": [{"waitForNotification": {"package": GEM, "contains": "ready", "timeout": 120}}],
}, {**PRESS_DEVICE,
    "system_notifications": [{"id": "old", "package": GEM, "title": "Video ready", "posted_at_ms": 1000}],
    "notification_arrivals": [{"after_ms": 30000, "id": "new", "package": GEM, "title": "Video ready",
                               "posted_at_ms": 40000}]})

# Nothing from the app is there at the start, so there is no cutoff to send and no words to match.
run_case("wait_for_notification_with_nothing_there_sets_no_cutoff", {
    "schema": 1, "steps": [{"waitForNotification": {"package": GEM, "timeout": 20}}],
}, {**PRESS_DEVICE,
    "notification_arrivals": [{"after_ms": 5000, "id": "n", "package": GEM, "title": "Hello", "posted_at_ms": 5000}]})

# 150 s is three slices (60 + 60 + 30); each one that ends without a match is a TIMEOUT the step swallows until the last.
run_case("wait_for_notification_times_out_in_slices", {
    "schema": 1, "steps": [{"waitForNotification": {"package": GEM, "timeout": 150}}],
}, PRESS_DEVICE)

# Another app's notification never counts: the wait is scoped to the named app.
run_case("wait_for_notification_ignores_another_apps_notification", {
    "schema": 1, "steps": [{"waitForNotification": {"package": GEM, "timeout": 10}}],
}, {**PRESS_DEVICE,
    "notification_arrivals": [{"after_ms": 2000, "id": "x", "package": "com.example.other", "title": "Hi",
                               "posted_at_ms": 2000}]})

# Any other error than TIMEOUT ends the step at once (here: notification access is off, so even the first call fails).
run_case("wait_for_notification_stops_when_notification_access_is_off", {
    "schema": 1, "steps": [{"waitForNotification": {"package": GEM, "timeout": 30}}],
}, {**PRESS_DEVICE,
    "fail_first": {"device.notifications.list": [{"code": "NEEDS_SETUP", "message": "notification access is off"}]}})

parse_error_case("parse_error_wait_for_notification_missing_app", {
    "schema": 1, "steps": [{"waitForNotification": {"contains": "ready"}}],
})

# There is deliberately no `into`: the step is a signal, it does not copy what a notification says.
parse_error_case("parse_error_wait_for_notification_keeps_nothing", {
    "schema": 1, "steps": [{"waitForNotification": {"package": GEM, "into": "text"}}],
})

# ---------------------------------------------------------------------------
# J. the phone controls (INT-G1): the clipboard (written through the system clipboard, read through the AutoHost
#    keyboard), one volume, the ringer, the flashlight, and clearing one app's notifications.
# ---------------------------------------------------------------------------

# setClipboard writes through device.clipboard (it always works); getClipboard reads through device.ime (the keyboard).
run_case("clipboard_round_trip", {
    "schema": 1, "steps": [
        {"setClipboard": {"text": "video idea: ${topic}"}},
        {"getClipboard": {"into": "got"}},
        {"log": {"message": "clipboard says ${got}"}},
    ],
}, PRESS_DEVICE, config={"topic": "cats"})

# A clipboard nobody ever wrote to reads as an empty text, so a later ${got} never stays a literal placeholder.
run_case("clipboard_read_of_an_empty_clipboard_is_empty_text", {
    "schema": 1, "steps": [{"getClipboard": {"into": "got"}}, {"log": {"message": "[${got}]"}}],
}, PRESS_DEVICE)

# The volume is a percentage of the stream's range (the phone's audio capability reads `level` as 0 to 100); no stream
# means the media volume.
run_case("phone_volume_ringer_and_flashlight", {
    "schema": 1, "steps": [
        {"setVolume": {"percent": 30}},
        {"setVolume": {"stream": "ring", "percent": 0}},
        {"setRinger": {"mode": "vibrate"}},
        {"flashlight": {"on": True}},
        {"flashlight": {"on": False}},
    ],
}, PRESS_DEVICE)

# A phone without a torch (or with the camera in use) refuses, and the step fails with the phone's own code.
run_case("flashlight_refused_by_the_phone_fails_the_step", {
    "schema": 1, "steps": [{"flashlight": {"on": True}}],
}, {**PRESS_DEVICE,
    "fail_first": {"device.audio.flashlight": [{"code": "CAPABILITY_UNAVAILABLE",
                                                 "message": "the torch is unavailable (camera in use or no flash unit)"}]}})

# Only the named app's notifications are asked for and dismissed, one by one by the id the phone gave; ongoing ones are not asked for.
run_case("clear_notifications_dismisses_only_the_named_apps", {
    "schema": 1, "steps": [{"clearNotifications": {"package": GEM}}],
}, {**PRESS_DEVICE,
    "system_notifications": [
        {"id": "a", "package": GEM, "title": "One", "posted_at_ms": 1000},
        {"id": "b", "package": "com.example.other", "title": "Two", "posted_at_ms": 1100},
        {"id": "c", "package": GEM, "title": "Three", "posted_at_ms": 1200},
    ]})

# Nothing from the app is there: the step asks for the list and has nothing to dismiss.
run_case("clear_notifications_with_nothing_there_only_asks_for_the_list", {
    "schema": 1, "steps": [{"clearNotifications": {"package": GEM}}],
}, PRESS_DEVICE)

# Notification access is off: the very first call fails and the step ends with the phone's own code.
run_case("clear_notifications_stops_when_notification_access_is_off", {
    "schema": 1, "steps": [{"clearNotifications": {"package": GEM}}],
}, {**PRESS_DEVICE,
    "fail_first": {"device.notifications.list": [{"code": "NEEDS_SETUP", "message": "notification access is off"}]}})

# One notification went away between the list and its dismissal (the phone answers NOT_FOUND): it is already gone, which
# is what clearing wants, so the step carries on with the next one and succeeds.
run_case("clear_notifications_skips_one_that_is_already_gone", {
    "schema": 1, "steps": [{"clearNotifications": {"package": GEM}}],
}, {**PRESS_DEVICE,
    "system_notifications": [
        {"id": "a", "package": GEM, "title": "One", "posted_at_ms": 1000},
        {"id": "c", "package": GEM, "title": "Three", "posted_at_ms": 1200},
    ],
    "fail_first": {"device.notifications.dismiss": [{"code": "NOT_FOUND",
                                                      "message": "no notification with that id in the visible scope"}]}})

# Any other refusal of a dismissal (the system saying no) ends the step with the phone's own code.
run_case("clear_notifications_stops_when_the_phone_refuses_a_dismissal", {
    "schema": 1, "steps": [{"clearNotifications": {"package": GEM}}],
}, {**PRESS_DEVICE,
    "system_notifications": [
        {"id": "a", "package": GEM, "title": "One", "posted_at_ms": 1000},
        {"id": "c", "package": GEM, "title": "Three", "posted_at_ms": 1200},
    ],
    "fail_first": {"device.notifications.dismiss": [{"code": "CAPABILITY_UNAVAILABLE",
                                                      "message": "the system refused the dismissal"}]}})

parse_error_case("parse_error_set_volume_over_100", {
    "schema": 1, "steps": [{"setVolume": {"percent": 101}}],
})

parse_error_case("parse_error_set_volume_unknown_stream", {
    "schema": 1, "steps": [{"setVolume": {"percent": 5, "stream": "voice"}}],
})

parse_error_case("parse_error_set_ringer_unknown_mode", {
    "schema": 1, "steps": [{"setRinger": {"mode": "loud"}}],
})

parse_error_case("parse_error_flashlight_needs_on_or_off", {
    "schema": 1, "steps": [{"flashlight": {"on": "yes"}}],
})

parse_error_case("parse_error_get_clipboard_needs_a_name", {
    "schema": 1, "steps": [{"getClipboard": {}}],
})

parse_error_case("parse_error_clear_notifications_needs_an_app", {
    "schema": 1, "steps": [{"clearNotifications": {}}],
})

# S06-02: the screen itself. unlockScreen never carries a PIN: the app holds it, and locks again unless told not to.
run_case("screen_wake_unlock_and_lock", {
    "schema": 1, "steps": [
        {"wakeScreen": {}},
        {"unlockScreen": {}},
        {"unlockScreen": {"lockAgain": False}},
        {"lockScreen": {}},
    ],
}, PRESS_DEVICE)

run_case("unlock_without_a_saved_pin_fails_the_step", {
    "schema": 1, "steps": [{"unlockScreen": {}}],
}, {**PRESS_DEVICE,
    "fail_first": {"device.unlock.open": [{"code": "NEEDS_SETUP", "message": "the phone has a lock and no PIN is saved"}]}})

parse_error_case("parse_error_unlock_lock_again_is_not_a_boolean", {
    "schema": 1, "steps": [{"unlockScreen": {"lockAgain": "no"}}],
})

parse_error_case("parse_error_wake_takes_nothing", {
    "schema": 1, "steps": [{"wakeScreen": {"text": "x"}}],
})

# S06-06: the phone says something or buzzes.
run_case("speak_and_vibrate", {
    "schema": 1, "steps": [
        {"speak": {"text": "Done"}},
        {"vibrate": {}},
        {"vibrate": {"ms": 1500}},
    ],
}, PRESS_DEVICE)

run_case("speak_without_a_voice_engine_fails_the_step", {
    "schema": 1, "steps": [{"speak": {"text": "Done"}}],
}, {**PRESS_DEVICE,
    "fail_first": {"device.audio.speak": [{"code": "CAPABILITY_UNAVAILABLE", "message": "no TTS engine available"}]}})

parse_error_case("parse_error_speak_needs_text", {
    "schema": 1, "steps": [{"speak": {}}],
})

parse_error_case("parse_error_vibrate_too_long", {
    "schema": 1, "steps": [{"vibrate": {"ms": 10001}}],
})

# ---------------------------------------------------------------------------
# K. media keys (INT-G2): one media button per step. The phone says the key was sent, not that a player reacted.
# ---------------------------------------------------------------------------
run_case("media_keys_press_one_button_per_step", {
    "schema": 1, "steps": [
        {"mediaKey": {"key": "pause"}},
        {"mediaKey": {"key": "next"}},
        {"mediaKey": {"key": "previous"}},
        {"mediaKey": {"key": "play_pause"}},
    ],
}, PRESS_DEVICE)

# A phone that does not take the press answers CAPABILITY_UNAVAILABLE and the step fails with that code.
run_case("media_key_refused_by_the_phone_fails_the_step", {
    "schema": 1, "steps": [{"mediaKey": {"key": "stop"}}],
}, {**PRESS_DEVICE,
    "fail_first": {"device.audio.media_key": [{"code": "CAPABILITY_UNAVAILABLE",
                                                "message": "this device did not accept the media button"}]}})

parse_error_case("parse_error_media_key_unknown_key", {
    "schema": 1, "steps": [{"mediaKey": {"key": "rewind"}}],
})

parse_error_case("parse_error_media_key_needs_a_key", {
    "schema": 1, "steps": [{"mediaKey": {}}],
})

# ---------------------------------------------------------------------------
# L. wait (INT-M1): a plain pause between steps. No broker call; only the clock moves.
# ---------------------------------------------------------------------------
run_case("wait_pauses_between_two_presses", {
    "schema": 1, "steps": [
        {"mediaKey": {"key": "pause"}},
        {"wait": {"duration": 1500}},
        {"mediaKey": {"key": "play"}},
    ],
}, PRESS_DEVICE)

SEEN_DEVICE = {"ocr_lines": [
    {"text": "Cancel Send now", "box": {"left": 100, "top": 500, "width": 700, "height": 40}, "words": [
        {"text": "Cancel", "box": {"left": 100, "top": 500, "width": 200, "height": 40}},
        {"text": "Send", "box": {"left": 500, "top": 500, "width": 100, "height": 40}},
        {"text": "now", "box": {"left": 620, "top": 500, "width": 180, "height": 40}},
    ]},
]}

run_case("tap_seen_taps_the_words_on_the_screen", {
    "schema": 1, "steps": [{"tapSeen": {"text": "send now"}}],
}, SEEN_DEVICE)

run_case("wait_seen_times_out_when_the_words_never_show", {
    "schema": 1, "steps": [{"waitSeen": {"text": "Sent", "timeout": 3}}],
}, SEEN_DEVICE)

parse_error_case("parse_error_tap_seen_needs_words", {
    "schema": 1, "steps": [{"tapSeen": {}}],
})

PICTURE_DEVICE = {"picture_matches": [
    {"score": 0.93, "box": {"left": 100, "top": 500, "width": 80, "height": 60}},
]}

run_case("tap_picture_taps_the_middle_of_the_picture", {
    "schema": 1, "steps": [{"tapPicture": {"image": "AAAA"}}],
}, PICTURE_DEVICE)

run_case("tap_picture_exact_does_not_accept_a_close_one", {
    "schema": 1, "steps": [{"tapPicture": {"image": "AAAA", "match": "exact", "timeout": 3}}],
}, PICTURE_DEVICE)

parse_error_case("parse_error_tap_picture_needs_a_picture", {
    "schema": 1, "steps": [{"tapPicture": {}}],
})

parse_error_case("parse_error_picture_match_must_be_known", {
    "schema": 1, "steps": [{"waitPicture": {"image": "AAAA", "match": "near"}}],
})

parse_error_case("parse_error_wait_needs_a_duration", {
    "schema": 1, "steps": [{"wait": {}}],
})

parse_error_case("parse_error_wait_longer_than_an_hour", {
    "schema": 1, "steps": [{"wait": {"duration": 3600001}}],
})


def main():
    doc = {
        "description": "Shared flow-interpreter vectors: the Python reference (autohost_ref/flows.py) "
                       "and the Kotlin :runtime:flow FlowInterpreter must agree on every case — outcome, "
                       "exact broker call log and event sequence. Generated by tools/gen_flow_vectors.py; "
                       "regenerate only with a recorded decision (see ADR-039 for the schedule precedent). "
                       "The device model is data-only: see the generator docstring for the harness spec.",
        "epoch": "2026-10-25",
        "cases": CASES,
    }
    out = ROOT / "testing" / "golden" / "flow_vectors.json"
    out.write_text(json.dumps(doc, indent=2) + "\n", encoding="utf-8")
    print(f"wrote {out} with {len(CASES)} cases")


if __name__ == "__main__":
    main()
