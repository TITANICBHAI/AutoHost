"""P6 tests: the flow reference interpreter (autohost_ref.flows) — semantics.

Hand-computed assertions pin the documented semantics (see the module docstring of
autohost_ref/flows.py); the committed golden file (testing/golden/flow_vectors.json) pins the
shared contract with the Kotlin :runtime:flow interpreter (see test_flow_vectors.py).
"""
from __future__ import annotations

import json
import pathlib
import sys
import unittest

sys.path.insert(0, str(pathlib.Path(__file__).resolve().parents[2]))

from autohost_ref import flows  # noqa: E402
from autohost_ref.flows import (  # noqa: E402
    BrokerError,
    Cancelled,
    Exec,
    ExprError,
    FlowError,
    Scope,
    StepFailure,
    eval_expr,
    parse_flow,
    run_flow,
    selector_from_flow,
)

PRESS_FLOW = {
    "schema": 1,
    "name": "Press button",
    "steps": [
        {"launchApp": {"package": "com.example.app"}},
        {"waitUntil": {"visible": {"text": ["Continue"]}, "timeout": 5}},
        {"tapOn": {"text": ["Continue"]}},
        {"setResult": {"code": "pressed"}},
    ],
}

WIRE_CONTINUE = {"op": "and", "terms": [
    {"text": {"labels": ["Continue"], "mode": "eq", "case_sensitive": False}},
]}


class StubBroker:
    """Minimal broker stub: routes (capability, method) to handlers and records every call."""

    def __init__(self, handlers: dict | None = None, fail_first: dict | None = None) -> None:
        self.calls: list[tuple] = []
        self.handlers = dict(handlers or {})
        self.fail_first = {k: list(v) for k, v in (fail_first or {}).items()}
        self.sleeps: list[float] = []

    def call(self, capability: str, method: str, args: dict) -> dict:
        self.calls.append((capability, method, args))
        queued = self.fail_first.get((capability, method))
        if queued:
            raise queued.pop(0)
        handler = self.handlers.get((capability, method))
        return handler(args) if handler else {}

    def sleep(self, seconds: float) -> None:
        self.sleeps.append(seconds)


class Runner:
    """Exec + broker + event recorder wired together for one test run."""

    def __init__(self, broker: StubBroker | None = None, *, api_level: int = 29,
                 subflows: dict | None = None, cancel_after: int | None = None) -> None:
        self.broker = broker or StubBroker()
        self.events: list[dict] = []
        self.checks = 0
        self.cancel_after = cancel_after
        self.ex = Exec(
            self.broker, emit=self.events.append, check=self._check,
            sleep=self.broker.sleep, api_level=api_level, subflows=subflows,
        )

    def _check(self) -> None:
        self.checks += 1
        if self.cancel_after is not None and self.checks > self.cancel_after:
            raise Cancelled("run was cancelled")

    def run(self, flow: dict, **kw) -> dict:
        return run_flow(flow, self.ex, **kw)

    def calls(self, capability: str, method: str) -> list[dict]:
        return [args for cap, method_, args in self.broker.calls
                if cap == capability and method_ == method]

    def by_type(self, event_type: str) -> list[dict]:
        return [e for e in self.events if e["type"] == event_type]


# ---------------------------------------------------------------------------
# parsing
# ---------------------------------------------------------------------------
class ParseTests(unittest.TestCase):
    def test_minimal_flow_parses_and_normalises(self):
        flow = parse_flow({"schema": 1, "name": "F", "tags": ["a"],
                           "env": {"x": 1},
                           "steps": [{"log": {"message": "hi"}}]})
        self.assertEqual(flow["schema"], 1)
        self.assertEqual(flow["name"], "F")
        self.assertEqual(flow["tags"], ["a"])
        self.assertEqual(flow["env"], {"x": 1})
        self.assertEqual(flow["steps"][0]["command"], "log")

    def test_missing_steps_fails(self):
        with self.assertRaisesRegex(FlowError, "steps"):
            parse_flow({"schema": 1})

    def test_empty_steps_fails(self):
        with self.assertRaisesRegex(FlowError, "non-empty"):
            parse_flow({"schema": 1, "steps": []})

    def test_two_commands_in_one_step_fails(self):
        with self.assertRaisesRegex(FlowError, "exactly one command key"):
            parse_flow({"schema": 1, "steps": [
                {"log": {"message": "a"}, "setResult": {"code": "b"}}]})

    def test_unknown_command_fails(self):
        with self.assertRaisesRegex(FlowError, "unknown command"):
            parse_flow({"schema": 1, "steps": [{"frobnicate": {}}]})

    def test_unknown_body_key_fails(self):
        with self.assertRaisesRegex(FlowError, "unknown key"):
            parse_flow({"schema": 1, "steps": [
                {"launchApp": {"package": "p", "nope": 1}}]})

    def test_selector_command_without_selector_fails(self):
        with self.assertRaisesRegex(FlowError, "at least one selector key"):
            parse_flow({"schema": 1, "steps": [{"tapOn": {"optional": True}}]})

    def test_wait_until_needs_exactly_one_side(self):
        base = {"schema": 1, "steps": [{"waitUntil": None}]}
        bad_both = dict(base, steps=[{"waitUntil": {
            "visible": {"text": "a"}, "notVisible": {"text": "b"}}}])
        bad_neither = dict(base, steps=[{"waitUntil": {"timeout": 1}}])
        for doc in (bad_both, bad_neither):
            with self.assertRaisesRegex(FlowError, "exactly one of visible / notVisible"):
                parse_flow(doc)

    def test_unknown_press_key_fails(self):
        with self.assertRaisesRegex(FlowError, "key must be one of"):
            parse_flow({"schema": 1, "steps": [{"pressKey": {"key": "channel_up"}}]})

    def test_bad_timeout_fails(self):
        with self.assertRaisesRegex(FlowError, "timeout"):
            parse_flow({"schema": 1, "steps": [{"waitFor": {"text": "a", "timeout": -1}}]})


# ---------------------------------------------------------------------------
# selector normalization (flow form -> broker wire form)
# ---------------------------------------------------------------------------
class SelectorTests(unittest.TestCase):
    def test_string_label_becomes_eq_match(self):
        wire = selector_from_flow({"text": "Continue"})
        self.assertEqual(wire, WIRE_CONTINUE)

    def test_list_labels_become_one_match(self):
        wire = selector_from_flow({"id": ["a", "b"]})
        self.assertEqual(wire["terms"], [
            {"id": {"labels": ["a", "b"], "mode": "eq", "case_sensitive": False}}])

    def test_object_form_overrides_mode(self):
        wire = selector_from_flow({"text": {"value": "^Done", "mode": "regex"}})
        self.assertEqual(wire["terms"], [
            {"text": {"labels": ["^Done"], "mode": "regex", "case_sensitive": False}}])

    def test_package_key_maps_to_pkg_term(self):
        wire = selector_from_flow({"package": "com.example"})
        self.assertEqual(list(wire["terms"][0].keys()), ["pkg"])

    def test_state_keys_fold_into_single_state_term(self):
        wire = selector_from_flow({"clickable": True, "enabled": False})
        self.assertEqual(wire["terms"], [{"state": {"clickable": True, "enabled": False}}])

    def test_relations_map_to_wire_kinds(self):
        wire = selector_from_flow({"text": "Save", "below": {"id": "title"},
                                   "containsDescendants": [{"text": "x"}]})
        kinds = [next(iter(t)) for t in wire["terms"]]
        self.assertEqual(kinds, ["text", "relation", "relation"])
        self.assertEqual(wire["terms"][1]["relation"]["kind"], "below")
        self.assertEqual(wire["terms"][2]["relation"]["kind"], "contains_descendants")

    def test_index_folds_remaining_criteria(self):
        wire = selector_from_flow({"class": "android.widget.Button", "index": 1})
        self.assertEqual(len(wire["terms"]), 1)
        relation = wire["terms"][0]["relation"]
        self.assertEqual(relation["kind"], "index")
        self.assertEqual(relation["n"], 1)
        self.assertEqual(relation["selector"], {"op": "and", "terms": [
            {"class": {"labels": ["android.widget.Button"], "mode": "eq", "case_sensitive": False}}]})

    def test_unknown_selector_key_fails(self):
        with self.assertRaisesRegex(FlowError, "unknown selector key"):
            selector_from_flow({"xpath": "//foo"})


# ---------------------------------------------------------------------------
# templating
# ---------------------------------------------------------------------------
class TemplateTests(unittest.TestCase):
    def scope(self, **kw) -> Scope:
        return Scope(kw.get("config", {}), kw.get("profile", {}),
                     kw.get("env", {}), kw.get("run", {"attempt": 1}), kw.get("secrets", {}))

    def test_whole_string_placeholder_keeps_type(self):
        sc = self.scope(config={"n": 5, "flag": True})
        self.assertEqual(flows._resolve_string("${config.n}", sc, False), 5)
        self.assertEqual(flows._resolve_string("${config.flag}", sc, False), True)

    def test_mixed_string_interpolates_scalars(self):
        sc = self.scope(config={"n": 5}, env={"name": "x"})
        self.assertEqual(flows._resolve_string("n=${config.n} name=${env.name} none=${profile.m}", sc, False),
                         "n=5 name=x none=${profile.m}")

    def test_nested_config_path_resolves(self):
        sc = self.scope(config={"a": {"b": {"c": "deep"}}})
        self.assertEqual(flows._resolve_string("${config.a.b.c}", sc, False), "deep")

    def test_bare_name_prefers_env(self):
        sc = self.scope(config={"x": "config"}, env={"x": "env"})
        self.assertEqual(flows._resolve_string("${x}", sc, False), "env")

    def test_unresolved_placeholder_stays_literal(self):
        sc = self.scope(config={})
        self.assertEqual(flows._resolve_string("v=${config.missing}", sc, False),
                         "v=${config.missing}")

    def test_secret_stays_literal_outside_actions(self):
        sc = self.scope(secrets={"pw": "s3cr3t"})
        self.assertEqual(flows._resolve_string("pw=${secret.pw}", sc, False), "pw=${secret.pw}")
        self.assertEqual(flows._resolve_string("pw=${secret.pw}", sc, True), "pw=s3cr3t")

    def test_missing_secret_fails_typed(self):
        runner = Runner()
        outcome = runner.run({"schema": 1, "steps": [
            {"inputText": {"into": {"id": "field"}, "text": "${secret.nope}", "secret": True}}]},
            secrets={})
        self.assertEqual(outcome["status"], "FAILED")
        self.assertEqual(outcome["reason"], "NOT_FOUND")


# ---------------------------------------------------------------------------
# expression language
# ---------------------------------------------------------------------------
class ExprTests(unittest.TestCase):
    UP = Scope({}, {}, {"n": "3", "flag": True}, {"attempt": 2}, {"s": "x"})

    def test_comparisons_and_logic(self):
        self.assertTrue(eval_expr("1 < 2 && 'a' == 'a'", self.UP))
        self.assertTrue(eval_expr("!(1 > 2) || false", self.UP))
        self.assertTrue(eval_expr("2 >= 2", self.UP))
        self.assertTrue(eval_expr("1 != 2", self.UP))

    def test_precedence_and_parentheses(self):
        self.assertTrue(eval_expr("1 + 2 == 3", self.UP))
        self.assertTrue(eval_expr("(1 + 2) == 3", self.UP))
        self.assertFalse(eval_expr("1 + 1 == 3", self.UP))

    def test_string_concat_and_number_math(self):
        self.assertEqual(eval_expr("'a' + 'b' + 'c'", self.UP), "abc")
        self.assertEqual(eval_expr("4 - 1 + 0", self.UP), 3)
        self.assertEqual(eval_expr("env.n + 'x'", self.UP), "3x")

    def test_mixed_plus_is_evaluation_error(self):
        with self.assertRaises(ExprError):
            eval_expr("'a' + 1", self.UP)

    def test_unknown_identifier_is_evaluation_error(self):
        with self.assertRaisesRegex(ExprError, "unknown variable"):
            eval_expr("nope", self.UP)
        with self.assertRaisesRegex(ExprError, "unknown variable"):
            eval_expr("config.nope", self.UP)

    def test_cross_type_equality_is_false(self):
        self.assertFalse(eval_expr("1 == '1'", self.UP))
        self.assertFalse(eval_expr("true == 1", self.UP))
        self.assertTrue(eval_expr("1 != '1'", self.UP))

    def test_secrets_are_refused_in_expressions(self):
        with self.assertRaisesRegex(ExprError, "secrets"):
            eval_expr("secret.s == 'x'", self.UP)


# ---------------------------------------------------------------------------
# run semantics
# ---------------------------------------------------------------------------
class RunTests(unittest.TestCase):
    def broker_for_press_flow(self) -> StubBroker:
        return StubBroker(handlers={
            ("device.app", "launch"): lambda a: {"result": "LAUNCHED_VERIFIED", "strategy": "sim"},
            ("device.ui", "wait_for"): lambda a: {"node": {"text": "Continue"}},
            ("device.ui", "click"): lambda a: {"method": "NODE_ACTION", "verified": True},
        })

    def test_happy_path_press_button_flow(self):
        runner = Runner(self.broker_for_press_flow())
        outcome = runner.run(PRESS_FLOW, config={"target_package": "com.example.app"})
        self.assertEqual(outcome, {"status": "SUCCEEDED",
                                   "result": {"code": "pressed", "data": {}}})
        self.assertEqual(runner.broker.calls, [
            ("device.app", "launch", {"package": "com.example.app"}),
            ("device.ui", "wait_for", {"selector": WIRE_CONTINUE, "timeout_ms": 5000}),
            ("device.ui", "click", {"target": {"selector": WIRE_CONTINUE}, "timeout_ms": 10000}),
        ])

    def test_failed_tap_is_typed_failure_with_evidence(self):
        broker = self.broker_for_press_flow()
        broker.handlers[("device.ui", "click")] = lambda a: {"method": "COORDINATE",
                                                             "verified": False}
        runner = Runner(broker)
        outcome = runner.run(PRESS_FLOW)
        self.assertEqual(outcome["status"], "FAILED")
        self.assertEqual(outcome["reason"], "TIMEOUT")
        evidence = runner.by_type("evidence")
        self.assertEqual(len(evidence), 1)
        data = evidence[0]["data"]
        self.assertEqual(data["code"], "TIMEOUT")
        self.assertTrue(data["retryable"])
        self.assertEqual(data["selector"], WIRE_CONTINUE)

    def test_optional_step_swallows_failure(self):
        broker = self.broker_for_press_flow()
        broker.handlers[("device.ui", "click")] = lambda a: {"method": "COORDINATE",
                                                             "verified": False}
        flow = {"schema": 1, "name": "Press button", "steps": [
            {"launchApp": {"package": "com.example.app"}},
            {"waitUntil": {"visible": {"text": ["Continue"]}, "timeout": 5}},
            {"tapOn": {"text": ["Continue"], "optional": True}},
            {"setResult": {"code": "pressed"}},
        ]}
        runner = Runner(broker)
        outcome = runner.run(flow)
        self.assertEqual(outcome["status"], "SUCCEEDED")
        self.assertEqual(len(runner.by_type("evidence")), 1)
        warns = [e for e in runner.events if e["type"] == "log" and e["level"] == "warn"]
        self.assertEqual(len(warns), 1)

    def test_optional_does_not_swallow_cancellation(self):
        runner = Runner(cancel_after=0)
        flow = {"schema": 1, "steps": [{"launchApp": {"package": "p", "optional": True}}]}
        outcome = runner.run(flow)
        self.assertEqual(outcome, {"status": "CANCELLED", "reason": "USER_CANCELLED"})

    def test_when_visible_gates_step(self):
        broker = StubBroker(handlers={("device.ui", "find"): lambda a: {"nodes": []}})
        runner = Runner(broker)
        flow = {"schema": 1, "steps": [
            {"tapOn": {"text": "Continue", "when": {"visible": {"id": "banner"}}}}]}
        outcome = runner.run(flow)
        self.assertEqual(outcome["status"], "SUCCEEDED")
        self.assertEqual(runner.calls("device.ui", "click"), [])

    def test_when_true_gates_step(self):
        broker = StubBroker()
        runner = Runner(broker)
        flow = {"schema": 1, "steps": [
            {"log": {"message": "ran", "when": {"true": "env.go == 'yes'"}}}]}
        runner.run(flow, env={"go": "no"})
        self.assertEqual([e for e in runner.events if e["type"] == "log"], [])
        runner.run(flow, env={"go": "yes"})
        self.assertEqual(runner.events[-1]["message"], "ran")

    def test_when_min_api_gates_step(self):
        runner = Runner(api_level=29)
        flow = {"schema": 1, "steps": [
            {"log": {"message": "new", "when": {"minApi": 30}}},
            {"log": {"message": "old", "when": {"minApi": 29}}}]}
        runner.run(flow)
        messages = [e["message"] for e in runner.events]
        self.assertEqual(messages, ["old"])

    def test_retry_retries_retryable_failure(self):
        broker = StubBroker(
            handlers={("device.app", "launch"): lambda a: {}},
            fail_first={("device.app", "launch"): [BrokerError("TIMEOUT", "slow", retryable=True)]},
        )
        runner = Runner(broker)
        flow = {"schema": 1, "steps": [
            {"retry": {"times": 2, "steps": [{"launchApp": {"package": "p"}}]}}]}
        outcome = runner.run(flow)
        self.assertEqual(outcome["status"], "SUCCEEDED")
        self.assertEqual(len(broker.calls), 2)
        self.assertEqual(runner.broker.sleeps, [0.5])

    def test_retry_never_retries_terminal_failure(self):
        broker = StubBroker(
            fail_first={("device.app", "launch"): [BrokerError("NOT_FOUND", "gone")]},
        )
        runner = Runner(broker)
        flow = {"schema": 1, "steps": [
            {"retry": {"times": 3, "steps": [{"launchApp": {"package": "p"}}]}}]}
        outcome = runner.run(flow)
        self.assertEqual(outcome["status"], "FAILED")
        self.assertEqual(outcome["reason"], "NOT_FOUND")
        self.assertEqual(len(broker.calls), 1)
        self.assertEqual(runner.broker.sleeps, [])

    def test_retry_any_failure_tries_a_terminal_failure_again(self):
        broker = StubBroker(
            handlers={("device.app", "launch"): lambda a: {}},
            fail_first={("device.app", "launch"): [BrokerError("NOT_FOUND", "not on screen yet")]},
        )
        runner = Runner(broker)
        flow = {"schema": 1, "steps": [
            {"retry": {"times": 2, "anyFailure": True, "steps": [{"launchApp": {"package": "p"}}]}}]}
        outcome = runner.run(flow)
        self.assertEqual(outcome["status"], "SUCCEEDED")
        self.assertEqual(len(broker.calls), 2)

    def test_retry_any_failure_leaves_alone_what_another_try_cannot_change(self):
        for code in ("CANCELLED", "PERMISSION_DENIED", "SCOPE_VIOLATION", "INVALID_ARGS", "NEEDS_SETUP",
                     "INSECURE_FEATURE_DISABLED"):
            broker = StubBroker(fail_first={("device.app", "launch"): [BrokerError(code, "no")]})
            runner = Runner(broker)
            flow = {"schema": 1, "steps": [
                {"retry": {"times": 3, "anyFailure": True, "steps": [{"launchApp": {"package": "p"}}]}}]}
            outcome = runner.run(flow)
            self.assertEqual(outcome["status"], "FAILED", code)
            self.assertEqual(len(broker.calls), 1, code)

    def test_retry_any_failure_must_be_a_boolean(self):
        with self.assertRaises(FlowError):
            parse_flow({"schema": 1, "steps": [
                {"retry": {"times": 1, "anyFailure": "yes", "steps": [{"wait": {"duration": 0}}]}}]})

    def test_wait_sleeps_between_steps_and_calls_nothing(self):
        runner = Runner()
        outcome = runner.run({"schema": 1, "steps": [{"wait": {"duration": 1500}}, {"wait": {"duration": 0}}]})
        self.assertEqual("SUCCEEDED", outcome["status"])
        self.assertEqual([1.5, 0.0], runner.broker.sleeps)
        self.assertEqual([], runner.broker.calls)

    def test_wait_takes_whole_milliseconds_up_to_an_hour(self):
        for body in ({}, {"duration": -1}, {"duration": 3600001}, {"duration": 1.5}, {"duration": True}, {"duration": "5"}):
            with self.assertRaises(FlowError, msg=body):
                parse_flow({"schema": 1, "steps": [{"wait": body}]})

    def test_retry_exhaustion_fails_with_last_code(self):
        broker = StubBroker(fail_first={("device.app", "launch"): [
            BrokerError("TIMEOUT", "slow", retryable=True),
            BrokerError("TIMEOUT", "slow again", retryable=True),
        ]})
        runner = Runner(broker)
        flow = {"schema": 1, "steps": [
            {"retry": {"times": 1, "steps": [{"launchApp": {"package": "p"}}]}}]}
        outcome = runner.run(flow)
        self.assertEqual(outcome["status"], "FAILED")
        self.assertEqual(outcome["reason"], "TIMEOUT")
        self.assertEqual(len(broker.calls), 2)

    def test_repeat_times_runs_exactly_n_times(self):
        runner = Runner()
        flow = {"schema": 1, "steps": [
            {"repeat": {"times": 3, "steps": [{"log": {"message": "tick"}}]}}]}
        outcome = runner.run(flow)
        self.assertEqual(outcome["status"], "SUCCEEDED")
        logs = [e for e in runner.events if e["type"] == "log"]
        self.assertEqual(len(logs), 3)

    def test_repeat_while_reevaluates_each_iteration(self):
        counter = {"finds": 0}

        def find(args: dict) -> dict:
            counter["finds"] += 1
            return {"nodes": [{"text": str(counter["finds"])}]}

        runner = Runner(StubBroker(handlers={("device.ui", "find"): find}))
        flow = {"schema": 1, "env": {"n": "0"}, "steps": [
            {"repeat": {"while": "env.n != '3'", "steps": [
                {"copyTextFrom": {"text": {"mode": "regex", "value": "."}, "into": "n"}}]}}]}
        outcome = runner.run(flow)
        self.assertEqual(outcome["status"], "SUCCEEDED")
        self.assertEqual(counter["finds"], 3)

    def test_run_flow_child_env_is_isolated(self):
        child = {"schema": 1, "steps": [
            {"defineVariables": {"z": "9"}},
            {"log": {"message": "${env.x}-${env.y}"}},
        ]}
        runner = Runner(subflows={"child": child})
        flow = {"schema": 1, "steps": [
            {"defineVariables": {"x": "1"}},
            {"runFlow": {"file": "child", "env": {"y": "2"}}},
            {"log": {"message": "${env.z}"}},
        ]}
        outcome = runner.run(flow)
        self.assertEqual(outcome["status"], "SUCCEEDED")
        logs = [e["message"] for e in runner.events if e["type"] == "log"]
        self.assertEqual(logs, ["1-2", "${env.z}"])

    def test_on_flow_start_failure_prevents_body(self):
        broker = self.broker_for_press_flow()
        broker.handlers[("device.ui", "find")] = lambda a: {"nodes": []}
        runner = Runner(broker)
        flow = dict(PRESS_FLOW, onFlowStart=[{"assertVisible": {"id": "gate"}}])
        outcome = runner.run(flow)
        self.assertEqual(outcome["status"], "FAILED")
        self.assertEqual(outcome["reason"], "NOT_FOUND")
        self.assertEqual(runner.calls("device.app", "launch"), [])

    def test_on_flow_complete_runs_only_on_success(self):
        hook = {"log": {"message": "bye"}}
        ok = Runner(self.broker_for_press_flow())
        self.assertEqual(ok.run(dict(PRESS_FLOW, onFlowComplete=[hook]))["status"], "SUCCEEDED")
        self.assertEqual([e["message"] for e in ok.events if e["type"] == "log"], ["bye"])

        broker = self.broker_for_press_flow()
        broker.handlers[("device.ui", "click")] = lambda a: {"verified": False}
        bad = Runner(broker)
        self.assertEqual(bad.run(dict(PRESS_FLOW, onFlowComplete=[hook]))["status"], "FAILED")
        self.assertEqual([e for e in bad.events if e["type"] == "log"], [])

    def test_ask_unanswered_ends_waiting_user(self):
        runner = Runner(StubBroker(handlers={
            ("ui.prompt", "ask"): lambda a: {"answered": False, "reason": "timeout"}}))
        flow = {"schema": 1, "steps": [{"ask": {"title": "Go on?", "message": "Ready?"}}]}
        outcome = runner.run(flow)
        self.assertEqual(outcome["status"], "WAITING_USER")
        self.assertEqual(outcome["reason"], "NEEDS_INPUT")

    def test_log_message_is_redacted(self):
        runner = Runner()
        runner.run({"schema": 1, "steps": [{"log": {"message": "token s3cr3t leaked"}}]},
                   secrets={"pw": "s3cr3t"})
        self.assertEqual(runner.events[-1]["message"], "token [REDACTED] leaked")

    def test_set_result_and_next_run_outcome(self):
        runner = Runner()
        flow = {"schema": 1, "steps": [
            {"nextRun": {"afterMinutes": 30}},
            {"setResult": {"code": "done", "data": {"n": 1}}}]}
        outcome = runner.run(flow)
        self.assertEqual(outcome["status"], "SUCCEEDED")
        self.assertEqual(outcome["result"], {"code": "done", "data": {"n": 1}})
        self.assertEqual(outcome["next_run"], {"afterMinutes": 30})
        self.assertEqual(runner.by_type("next_run"), [{"type": "next_run",
                                                       "data": {"afterMinutes": 30}}])

    def test_cancelled_run_outcome(self):
        runner = Runner(cancel_after=0)
        outcome = runner.run({"schema": 1, "steps": [{"log": {"message": "x"}}]})
        self.assertEqual(outcome, {"status": "CANCELLED", "reason": "USER_CANCELLED"})


# ---------------------------------------------------------------------------
# INT-A: runTask — run another task (a macro, a flow, a script) through tasks.run
# ---------------------------------------------------------------------------
def _task_done(code="OK", run_id="run-7", **data):
    """The host's answer for a child that finished with setResult(code, data)."""
    return {"run_id": run_id, "status": "SUCCEEDED", "result": json.dumps({"code": code, "data": data})}


def _run_task_flow(**body):
    return {"schema": 1, "steps": [{"runTask": dict({"task": "gemini-copy-idea"}, **body)}]}


class SettleBeforeTapTests(unittest.TestCase):
    """A screen with video or animation never settles; a tap that asked to wait for it must still happen."""

    def run_with(self, code: str, command: str) -> tuple:
        broker = StubBroker(
            handlers={("device.ui", "click"): lambda a: {"verified": True}},
            fail_first={("device.ui", "wait_for_settle"): [BrokerError(code, "never still", retryable=True)]},
        )
        flow = {"schema": 1, "steps": [{command: {"text": ["Skip"], "waitToSettle": True}}]}
        outcome = Runner(broker).run(flow)
        return outcome, [method for _, method, _ in broker.calls]

    def test_tap_still_happens(self):
        outcome, methods = self.run_with("TIMEOUT", "tapOn")
        self.assertEqual("SUCCEEDED", outcome["status"])
        self.assertEqual(["wait_for_settle", "click"], methods)

    def test_press_and_hold_still_happens(self):
        outcome, methods = self.run_with("TIMEOUT", "longPressOn")
        self.assertEqual("SUCCEEDED", outcome["status"])
        self.assertEqual(["wait_for_settle", "long_click"], methods)

    def test_another_failure_still_fails_the_step(self):
        outcome, methods = self.run_with("PERMISSION_DENIED", "tapOn")
        self.assertEqual("FAILED", outcome["status"])
        self.assertEqual(["wait_for_settle"], methods)


class RunTaskParseTests(unittest.TestCase):
    def test_a_minimal_step_parses(self):
        self.assertEqual(parse_flow(_run_task_flow())["steps"][0]["command"], "runTask")

    def test_inputs_may_be_text_numbers_and_booleans(self):
        parse_flow(_run_task_flow(args={"s": "x", "n": 3, "f": 1.5, "b": True}, into="r", timeout=30))

    def test_the_task_must_be_a_fixed_id(self):
        with self.assertRaisesRegex(FlowError, "fixed task id"):
            parse_flow(_run_task_flow(task="gemini-${which}"))

    def test_the_task_is_required(self):
        with self.assertRaisesRegex(FlowError, "task must be a non-empty string"):
            parse_flow({"schema": 1, "steps": [{"runTask": {"into": "r"}}]})

    def test_inputs_must_be_an_object_of_plain_values(self):
        with self.assertRaisesRegex(FlowError, "args must be an object"):
            parse_flow(_run_task_flow(args=["x"]))
        for bad in ({"a": [1]}, {"a": {"b": 1}}, {"a": None}):
            with self.assertRaisesRegex(FlowError, "args.a must be text, a number or true/false"):
                parse_flow(_run_task_flow(args=bad))

    def test_an_unknown_key_is_refused(self):
        with self.assertRaisesRegex(FlowError, "unknown key"):
            parse_flow(_run_task_flow(profile="p"))


class RunTaskTests(unittest.TestCase):
    def runner(self, answer: dict) -> Runner:
        return Runner(StubBroker(handlers={("tasks.run", "run"): lambda args: answer}))

    def test_the_host_gets_the_task_the_resolved_inputs_and_a_one_minute_wait(self):
        runner = self.runner(_task_done())
        flow = {"schema": 1, "env": {"idea": "a cat"}, "steps": [
            {"runTask": {"task": "gemini-send", "args": {"prompt": "Make a video about ${idea}", "n": 2}}}]}
        self.assertEqual("SUCCEEDED", runner.run(flow)["status"])
        self.assertEqual(
            [{"task": "gemini-send", "args": {"prompt": "Make a video about a cat", "n": 2}, "timeout_ms": 60000}],
            runner.calls("tasks.run", "run"))

    def test_no_inputs_sends_none_and_the_timeout_is_in_seconds(self):
        runner = self.runner(_task_done())
        runner.run(_run_task_flow(timeout=5))
        self.assertEqual([{"task": "gemini-copy-idea", "timeout_ms": 5000}], runner.calls("tasks.run", "run"))

    def test_into_holds_the_status_run_id_code_and_data(self):
        runner = self.runner(_task_done("COPIED", idea="a cat on a skateboard"))
        flow = {"schema": 1, "steps": [
            {"runTask": {"task": "gemini-copy-idea", "into": "r"}},
            {"setResult": {"code": "${env.r.code}", "data": {
                "idea": "${env.r.data.idea}", "status": "${env.r.status}", "run": "${env.r.run_id}"}}}]}
        self.assertEqual(
            {"code": "COPIED", "data": {"idea": "a cat on a skateboard", "status": "SUCCEEDED", "run": "run-7"}},
            runner.run(flow)["result"])

    def test_a_plain_text_answer_lands_in_text_with_code_and_data_empty(self):
        runner = self.runner({"run_id": "r1", "status": "SUCCEEDED", "result": "just text"})
        flow = {"schema": 1, "steps": [
            {"runTask": {"task": "t", "into": "r"}},
            {"setResult": {"code": "ok", "data": {"text": "${env.r.text}", "code": "${env.r.code}",
                                                  "data": "${env.r.data}"}}}]}
        self.assertEqual({"text": "just text", "code": "", "data": {}}, runner.run(flow)["result"]["data"])

    def test_no_answer_at_all_still_succeeds_with_every_field_empty(self):
        runner = self.runner({"run_id": "r2", "status": "SUCCEEDED"})
        flow = {"schema": 1, "steps": [
            {"runTask": {"task": "t", "into": "r"}},
            {"setResult": {"code": "ok", "data": {"s": "${env.r.status}", "c": "${env.r.code}",
                                                  "t": "${env.r.text}", "d": "${env.r.data}"}}}]}
        outcome = runner.run(flow)
        self.assertEqual("SUCCEEDED", outcome["status"])
        self.assertEqual({"s": "SUCCEEDED", "c": "", "t": "", "d": {}}, outcome["result"]["data"])

    def test_a_task_still_running_at_the_deadline_is_a_retryable_timeout(self):
        runner = self.runner({"run_id": "r3", "status": "RUNNING", "await": "timeout"})
        outcome = runner.run(_run_task_flow())
        self.assertEqual("FAILED", outcome["status"])
        self.assertEqual("TIMEOUT", outcome["reason"])
        self.assertTrue(runner.by_type("evidence")[0]["data"]["retryable"])

    def test_a_cancelled_task_fails_the_step_as_cancelled(self):
        outcome = self.runner({"run_id": "r4", "status": "CANCELLED"}).run(_run_task_flow())
        self.assertEqual(("FAILED", "CANCELLED"), (outcome["status"], outcome["reason"]))

    def test_a_task_that_failed_fails_the_step_as_internal_and_names_the_status(self):
        outcome = self.runner({"run_id": "r5", "status": "FAILED"}).run(_run_task_flow())
        self.assertEqual(("FAILED", "INTERNAL"), (outcome["status"], outcome["reason"]))
        self.assertIn("ended FAILED", outcome["message"])

    def test_an_optional_step_that_fails_still_leaves_its_answer_to_inspect(self):
        runner = self.runner({"run_id": "r6", "status": "FAILED"})
        flow = {"schema": 1, "steps": [
            {"runTask": {"task": "t", "into": "r", "optional": True}},
            {"setResult": {"code": "${env.r.status}"}}]}
        outcome = runner.run(flow)
        self.assertEqual("SUCCEEDED", outcome["status"])
        self.assertEqual("FAILED", outcome["result"]["code"])

    def test_a_refusal_from_the_host_keeps_its_own_code(self):
        broker = StubBroker(fail_first={("tasks.run", "run"): [BrokerError("SCOPE_VIOLATION", "not in scope")]})
        outcome = Runner(broker).run(_run_task_flow())
        self.assertEqual(("FAILED", "SCOPE_VIOLATION"), (outcome["status"], outcome["reason"]))

    def test_an_input_that_resolves_to_an_object_is_refused_before_the_call(self):
        runner = self.runner(_task_done("A", k="v"))
        flow = {"schema": 1, "steps": [
            {"runTask": {"task": "first", "into": "r"}},
            {"runTask": {"task": "second", "args": {"x": "${env.r.data}"}}}]}
        outcome = runner.run(flow)
        self.assertEqual("INVALID_ARGS", outcome["reason"])
        self.assertEqual(["first"], [call["task"] for call in runner.calls("tasks.run", "run")])

    def test_a_secret_is_never_resolved_into_another_task_s_inputs(self):
        runner = self.runner(_task_done())
        flow = {"schema": 1, "steps": [{"runTask": {"task": "t", "args": {"pw": "${secret.pw}"}}}]}
        runner.run(flow, secrets={"pw": "s3cr3t"})
        self.assertEqual({"pw": "${secret.pw}"}, runner.calls("tasks.run", "run")[0]["args"])


# ---------------------------------------------------------------------------
# INT-G1: the phone controls (clipboard, volume, ringer, flashlight, clearing an app's notifications)
# ---------------------------------------------------------------------------
class PhoneControlParseTests(unittest.TestCase):
    def _bad(self, command, body, message):
        with self.assertRaisesRegex(FlowError, message):
            parse_flow({"schema": 1, "steps": [{command: body}]})

    def test_each_control_parses_with_its_one_setting(self):
        flow = parse_flow({"schema": 1, "steps": [
            {"getClipboard": {"into": "pasted"}},
            {"setVolume": {"percent": 0}},
            {"setVolume": {"percent": 100, "stream": "alarm"}},
            {"setRinger": {"mode": "vibrate"}},
            {"flashlight": {"on": False}},
            {"clearNotifications": {"package": "com.example.gem", "optional": True}}]})
        self.assertEqual(
            ["getClipboard", "setVolume", "setVolume", "setRinger", "flashlight", "clearNotifications"],
            [step["command"] for step in flow["steps"]])

    def test_a_volume_is_a_whole_number_from_0_to_100(self):
        for bad in ({}, {"percent": -1}, {"percent": 101}, {"percent": 50.5}, {"percent": "50"}, {"percent": True}):
            self._bad("setVolume", bad, "percent must be a whole number from 0 to 100")

    def test_odd_settings_and_unknown_keys_are_refused(self):
        self._bad("setVolume", {"percent": 5, "stream": "voice"}, "stream must be one of")
        self._bad("setVolume", {"percent": 5, "level": 5}, "unknown key")
        self._bad("setRinger", {}, "mode must be a non-empty string")
        self._bad("setRinger", {"mode": "loud"}, "mode must be one of")
        self._bad("flashlight", {}, "on must be true or false")
        self._bad("flashlight", {"on": "yes"}, "on must be true or false")
        self._bad("getClipboard", {}, "into must be a non-empty string")
        self._bad("getClipboard", {"into": "x", "text": "y"}, "unknown key")
        self._bad("clearNotifications", {}, "package must be a non-empty string")
        self._bad("clearNotifications", {"package": "p", "all": True}, "unknown key")

    def test_a_media_key_is_one_of_six_buttons(self):
        keys = ("play_pause", "play", "pause", "next", "previous", "stop")
        flow = parse_flow({"schema": 1, "steps": [{"mediaKey": {"key": key}} for key in keys]})
        self.assertEqual(["mediaKey"] * 6, [step["command"] for step in flow["steps"]])
        self._bad("mediaKey", {}, "key must be a non-empty string")
        self._bad("mediaKey", {"key": "rewind"}, "key must be one of")
        self._bad("mediaKey", {"key": "next", "times": 2}, "unknown key")


class PhoneControlRunTests(unittest.TestCase):
    GEM = "com.example.gem"

    def _shade(self, count):
        return lambda args: {"count": count, "notifications": [{"id": f"n{i}"} for i in range(count)]}

    def test_copying_text_uses_the_system_clipboard_and_not_the_keyboard(self):
        runner = Runner()
        self.assertEqual("SUCCEEDED", runner.run({"schema": 1, "steps": [{"setClipboard": {"text": "hello"}}]})["status"])
        self.assertEqual([{"text": "hello"}], runner.calls("device.clipboard", "set"))
        self.assertEqual([], runner.calls("device.ime", "clipboard_set"))

    def test_reading_the_clipboard_keeps_the_text_and_nothing_copied_gives_an_empty_text(self):
        flow = {"schema": 1, "steps": [
            {"getClipboard": {"into": "pasted"}},
            {"setResult": {"code": "ok", "data": {"text": "[${pasted}]"}}}]}
        runner = Runner(StubBroker(handlers={("device.ime", "clipboard_get"): lambda args: {"text": "a cat"}}))
        self.assertEqual({"text": "[a cat]"}, runner.run(flow)["result"]["data"])
        for answer in ({"text": ""}, {"text": None}, {}):
            empty = Runner(StubBroker(handlers={("device.ime", "clipboard_get"): lambda args, a=answer: a}))
            self.assertEqual({"text": "[]"}, empty.run(flow)["result"]["data"])

    def test_reading_without_the_keyboard_fails_with_the_phones_own_code(self):
        broker = StubBroker(fail_first={("device.ime", "clipboard_get"): [BrokerError("NEEDS_SETUP", "keyboard not selected")]})
        outcome = Runner(broker).run({"schema": 1, "steps": [{"getClipboard": {"into": "pasted"}}]})
        self.assertEqual(("FAILED", "NEEDS_SETUP"), (outcome["status"], outcome["reason"]))

    def test_a_volume_goes_out_as_a_percentage_and_defaults_to_the_media_volume(self):
        runner = Runner()
        runner.run({"schema": 1, "steps": [
            {"setVolume": {"stream": "ring", "percent": 30}},
            {"setVolume": {"percent": 0}},
            {"setVolume": {"stream": "alarm", "percent": 100}}]})
        self.assertEqual(
            [{"stream": "ring", "level": 30}, {"stream": "music", "level": 0}, {"stream": "alarm", "level": 100}],
            runner.calls("device.audio", "volume"))

    def test_the_ringer_and_the_flashlight_send_what_was_asked(self):
        runner = Runner()
        runner.run({"schema": 1, "steps": [
            {"setRinger": {"mode": "silent"}}, {"flashlight": {"on": True}}, {"flashlight": {"on": False}}]})
        self.assertEqual([{"mode": "silent"}], runner.calls("device.audio", "ringer"))
        self.assertEqual([{"on": True}, {"on": False}], runner.calls("device.audio", "flashlight"))

    def test_a_ringer_change_that_needs_do_not_disturb_access_keeps_the_phones_code(self):
        broker = StubBroker(fail_first={("device.audio", "ringer"): [BrokerError("NEEDS_SETUP", "do not disturb access is off")]})
        outcome = Runner(broker).run({"schema": 1, "steps": [{"setRinger": {"mode": "silent"}}]})
        self.assertEqual(("FAILED", "NEEDS_SETUP"), (outcome["status"], outcome["reason"]))

    def test_a_media_key_goes_out_as_one_button_press_per_step(self):
        runner = Runner()
        outcome = runner.run({"schema": 1, "steps": [{"mediaKey": {"key": "pause"}}, {"mediaKey": {"key": "next"}}]})
        self.assertEqual("SUCCEEDED", outcome["status"])
        self.assertEqual([{"key": "pause"}, {"key": "next"}], runner.calls("device.audio", "media_key"))

    def test_a_media_key_the_phone_does_not_take_keeps_the_phones_code(self):
        broker = StubBroker(fail_first={("device.audio", "media_key"): [BrokerError("CAPABILITY_UNAVAILABLE", "not taken")]})
        outcome = Runner(broker).run({"schema": 1, "steps": [{"mediaKey": {"key": "stop"}}]})
        self.assertEqual(("FAILED", "CAPABILITY_UNAVAILABLE"), (outcome["status"], outcome["reason"]))

    def test_clearing_lists_the_apps_own_notifications_and_dismisses_each_by_the_phones_id(self):
        runner = Runner(StubBroker(handlers={("device.notifications", "list"): self._shade(3)}))
        outcome = runner.run({"schema": 1, "steps": [{"clearNotifications": {"package": self.GEM}}]})
        self.assertEqual("SUCCEEDED", outcome["status"])
        self.assertEqual([{"package": self.GEM, "include_ongoing": False}], runner.calls("device.notifications", "list"))
        self.assertEqual([{"id": "n0"}, {"id": "n1"}, {"id": "n2"}], runner.calls("device.notifications", "dismiss"))

    def test_clearing_nothing_only_asks_for_the_list_and_at_most_a_hundred_are_dismissed(self):
        runner = Runner(StubBroker(handlers={("device.notifications", "list"): self._shade(0)}))
        runner.run({"schema": 1, "steps": [{"clearNotifications": {"package": self.GEM}}]})
        self.assertEqual([], runner.calls("device.notifications", "dismiss"))
        bare = Runner()
        self.assertEqual("SUCCEEDED", bare.run({"schema": 1, "steps": [{"clearNotifications": {"package": self.GEM}}]})["status"])
        self.assertEqual([], bare.calls("device.notifications", "dismiss"))
        many = Runner(StubBroker(handlers={("device.notifications", "list"): self._shade(150)}))
        many.run({"schema": 1, "steps": [{"clearNotifications": {"package": self.GEM}}]})
        self.assertEqual(100, len(many.calls("device.notifications", "dismiss")))

    def test_clearing_stops_with_the_phones_code_when_notification_access_is_off(self):
        broker = StubBroker(fail_first={("device.notifications", "list"): [BrokerError("NEEDS_SETUP", "notification access is off")]})
        runner = Runner(broker)
        outcome = runner.run({"schema": 1, "steps": [{"clearNotifications": {"package": self.GEM}}]})
        self.assertEqual(("FAILED", "NEEDS_SETUP"), (outcome["status"], outcome["reason"]))
        self.assertEqual([], runner.calls("device.notifications", "dismiss"))

    def test_a_notification_already_gone_does_not_fail_the_clear_but_another_refusal_does(self):
        gone = BrokerError("NOT_FOUND", "no notification with that id in the visible scope")
        broker = StubBroker(handlers={("device.notifications", "list"): self._shade(2)},
                            fail_first={("device.notifications", "dismiss"): [gone, gone]})
        runner = Runner(broker)
        outcome = runner.run({"schema": 1, "steps": [{"clearNotifications": {"package": self.GEM}}]})
        self.assertEqual("SUCCEEDED", outcome["status"])
        self.assertEqual(2, len(runner.calls("device.notifications", "dismiss")))
        refused = BrokerError("CAPABILITY_UNAVAILABLE", "the system refused the dismissal")
        broker = StubBroker(handlers={("device.notifications", "list"): self._shade(2)},
                            fail_first={("device.notifications", "dismiss"): [refused]})
        stuck = Runner(broker)
        outcome = stuck.run({"schema": 1, "steps": [{"clearNotifications": {"package": self.GEM}}]})
        self.assertEqual(("FAILED", "CAPABILITY_UNAVAILABLE"), (outcome["status"], outcome["reason"]))
        self.assertEqual(1, len(stuck.calls("device.notifications", "dismiss")))

    def test_the_app_of_a_clear_step_can_come_from_a_value(self):
        runner = Runner()
        runner.run({"schema": 1, "env": {"app": self.GEM}, "steps": [{"clearNotifications": {"package": "${app}"}}]})
        self.assertEqual([{"package": self.GEM, "include_ongoing": False}], runner.calls("device.notifications", "list"))


# ---------------------------------------------------------------------------
# words seen on the screen (OCR)
# ---------------------------------------------------------------------------
def _word(text, left, top, width=100, height=40):
    return {"text": text, "box": {"left": left, "top": top, "width": width, "height": height}}


def _line(*words):
    left = min(w["box"]["left"] for w in words)
    right = max(w["box"]["left"] + w["box"]["width"] for w in words)
    return {"text": " ".join(w["text"] for w in words), "words": list(words),
            "box": {"left": left, "top": words[0]["box"]["top"], "width": right - left, "height": 40}}


def _screen(*lines, width=1080, height=2400):
    return {"width": width, "height": height, "duration_ms": 100, "lines": list(lines)}


class SeenWordsTests(unittest.TestCase):
    def _run(self, step, *screens):
        shots = list(screens)

        def ocr(args):
            return shots.pop(0) if len(shots) > 1 else shots[0]

        runner = Runner(StubBroker(handlers={("vision", "ocr"): ocr}))
        return runner, runner.run({"schema": 1, "steps": [step]})

    def test_tap_seen_taps_the_middle_of_the_words_not_of_the_line(self):
        screen = _screen(_line(_word("Cancel", 100, 500), _word("Send", 800, 500)))
        runner, outcome = self._run({"tapSeen": {"text": "send"}}, screen)
        self.assertEqual("SUCCEEDED", outcome["status"])
        self.assertEqual([{"x": 850, "y": 520}], runner.calls("device.ui", "tap"))

    def test_tap_seen_scales_a_smaller_picture_to_the_screen(self):
        screen = _screen(_line(_word("Send", 100, 200)), width=540, height=1200)
        runner, _ = self._run({"tapSeen": {"text": "Send"}}, screen)
        self.assertEqual([{"x": 300, "y": 440}], runner.calls("device.ui", "tap"))

    def test_several_words_are_tapped_in_the_middle_of_all_of_them(self):
        screen = _screen(_line(_word("Upload", 100, 500), _word("video", 220, 500), _word("now", 500, 500)))
        runner, _ = self._run({"tapSeen": {"text": "upload  VIDEO"}}, screen)
        self.assertEqual([{"x": 210, "y": 520}], runner.calls("device.ui", "tap"))

    def test_whole_words_only_unless_part_is_asked_for(self):
        screen = _screen(_line(_word("Sender", 100, 500)))
        _, outcome = self._run({"tapSeen": {"text": "Send", "timeout": 0}}, screen)
        self.assertEqual(("FAILED", "TIMEOUT"), (outcome["status"], outcome["reason"]))
        runner, outcome = self._run({"tapSeen": {"text": "Send", "part": True}}, screen)
        self.assertEqual("SUCCEEDED", outcome["status"])
        self.assertEqual([{"x": 150, "y": 520}], runner.calls("device.ui", "tap"))

    def test_punctuation_around_a_word_does_not_hide_it(self):
        screen = _screen(_line(_word("(Send)", 100, 500)))
        _, outcome = self._run({"tapSeen": {"text": "Send"}}, screen)
        self.assertEqual("SUCCEEDED", outcome["status"])

    def test_a_word_made_of_punctuation_can_still_be_found(self):
        screen = _screen(_line(_word("+", 100, 500)))
        _, outcome = self._run({"tapSeen": {"text": "+"}}, screen)
        self.assertEqual("SUCCEEDED", outcome["status"])

    def test_nth_counts_down_the_screen(self):
        screen = _screen(_line(_word("Add", 100, 300)), _line(_word("Add", 100, 900)))
        runner, _ = self._run({"tapSeen": {"text": "Add", "nth": 2}}, screen)
        self.assertEqual([{"x": 150, "y": 920}], runner.calls("device.ui", "tap"))

    def test_a_line_without_word_boxes_is_tapped_in_its_middle(self):
        screen = _screen({"text": "Send", "box": {"left": 100, "top": 500, "width": 200, "height": 40}})
        runner, _ = self._run({"tapSeen": {"text": "Send"}}, screen)
        self.assertEqual([{"x": 200, "y": 520}], runner.calls("device.ui", "tap"))

    def test_wait_seen_looks_again_until_the_words_show(self):
        runner, outcome = self._run({"waitSeen": {"text": "Done", "timeout": 10}},
                                    _screen(), _screen(), _screen(_line(_word("Done", 100, 500))))
        self.assertEqual("SUCCEEDED", outcome["status"])
        self.assertEqual(3, len(runner.calls("vision", "ocr")))
        self.assertEqual([1.1, 1.1], runner.broker.sleeps)
        self.assertEqual([], runner.calls("device.ui", "tap"))

    def test_looking_stops_when_the_time_is_up(self):
        runner, outcome = self._run({"waitSeen": {"text": "Done", "timeout": 3}}, _screen())
        self.assertEqual(("FAILED", "TIMEOUT"), (outcome["status"], outcome["reason"]))
        # 100 ms a look and 1100 ms between looks: at 0, 1.2 and 2.4 s
        self.assertEqual(3, len(runner.calls("vision", "ocr")))

    def test_an_optional_step_carries_on(self):
        runner, outcome = self._run({"tapSeen": {"text": "Skip", "timeout": 0, "optional": True}}, _screen())
        self.assertEqual("SUCCEEDED", outcome["status"])
        self.assertEqual(1, len(runner.calls("vision", "ocr")))

    def test_the_words_on_the_screen_are_never_in_the_events(self):
        screen = _screen(_line(_word("4321-secret", 100, 500)))
        runner, _ = self._run({"waitSeen": {"text": "Done", "timeout": 0}}, screen)
        self.assertNotIn("4321-secret", json.dumps(runner.events))

    def test_blank_words_fail_at_once_without_a_look(self):
        for part in (False, True):
            runner, outcome = self._run({"tapSeen": {"text": "  ", "part": part}}, _screen(_line(_word("a", 1, 1))))
            self.assertEqual(("FAILED", "INVALID_ARGS"), (outcome["status"], outcome["reason"]))
            self.assertEqual([], runner.broker.calls)

    def test_shapes_that_are_refused(self):
        for body in ({}, {"text": ""}, {"text": "a", "part": "yes"}, {"text": "a", "nth": 0},
                     {"text": "a", "selector": 1}):
            for command in ("tapSeen", "waitSeen"):
                with self.assertRaises(FlowError, msg=(command, body)):
                    parse_flow({"schema": 1, "steps": [{command: body}]})


def _looked(*corners, width=1080, height=2400, size=(80, 60)):
    return {"width": width, "height": height, "duration_ms": 100,
            "matches": [{"score": 0.99, "box": {"left": x, "top": y, "width": size[0], "height": size[1]}}
                        for x, y in corners]}


class PictureStepTests(unittest.TestCase):
    """S10-03: tapPicture and waitPicture look for a small picture until it shows."""

    def _run(self, step, *looks):
        shots = list(looks)

        def match(args):
            return shots.pop(0) if len(shots) > 1 else shots[0]

        runner = Runner(StubBroker(handlers={("vision", "template_match"): match}))
        return runner, runner.run({"schema": 1, "steps": [step]})

    def test_tap_picture_taps_the_middle_of_the_picture(self):
        runner, outcome = self._run({"tapPicture": {"image": "AAAA"}}, _looked((100, 500)))
        self.assertEqual("SUCCEEDED", outcome["status"])
        self.assertEqual([{"x": 140, "y": 530}], runner.calls("device.ui", "tap"))
        self.assertEqual([{"needle_png": "AAAA", "threshold": 0.9}], runner.calls("vision", "template_match"))

    def test_tap_picture_scales_a_smaller_screenshot_to_the_screen(self):
        runner, _ = self._run({"tapPicture": {"image": "AAAA"}}, _looked((100, 200), width=540, height=1200))
        self.assertEqual([{"x": 280, "y": 460}], runner.calls("device.ui", "tap"))

    def test_how_close_it_must_be_can_be_chosen(self):
        for name, threshold in (("exact", 0.95), ("close", 0.9), ("loose", 0.8)):
            runner, _ = self._run({"waitPicture": {"image": "AAAA", "match": name}}, _looked((1, 1)))
            self.assertEqual(threshold, runner.calls("vision", "template_match")[0]["threshold"], name)

    def test_the_second_place_is_tapped_when_asked_for(self):
        runner, _ = self._run({"tapPicture": {"image": "AAAA", "nth": 2}}, _looked((100, 300), (100, 900)))
        self.assertEqual([{"x": 140, "y": 930}], runner.calls("device.ui", "tap"))

    def test_wait_picture_looks_again_until_it_shows_and_taps_nothing(self):
        runner, outcome = self._run({"waitPicture": {"image": "AAAA"}}, _looked(), _looked(), _looked((1, 1)))
        self.assertEqual("SUCCEEDED", outcome["status"])
        self.assertEqual(3, len(runner.calls("vision", "template_match")))
        self.assertEqual([1.1, 1.1], runner.broker.sleeps)
        self.assertEqual([], runner.calls("device.ui", "tap"))

    def test_a_picture_that_never_shows_is_a_timeout(self):
        runner, outcome = self._run({"tapPicture": {"image": "AAAA", "timeout": 3}}, _looked())
        self.assertEqual(("FAILED", "TIMEOUT"), (outcome["status"], outcome["reason"]))
        self.assertEqual(3, len(runner.calls("vision", "template_match")))

    def test_the_picture_is_never_in_the_events(self):
        runner, _ = self._run({"tapPicture": {"image": "c2VjcmV0cGljdHVyZQ", "timeout": 0}}, _looked())
        self.assertNotIn("c2VjcmV0cGljdHVyZQ", json.dumps(runner.events))

    def test_shapes_that_are_refused(self):
        for body in ({}, {"image": ""}, {"image": 3}, {"image": "A", "match": "near"},
                     {"image": "A", "nth": 0}, {"image": "A", "text": "x"}):
            for command in ("tapPicture", "waitPicture"):
                with self.assertRaises(FlowError, msg=(command, body)):
                    parse_flow({"schema": 1, "steps": [{command: body}]})


class WakeScreenResultTests(unittest.TestCase):
    """S09-11: asking is not waking; a screen still off fails the step."""

    def run_wake(self, result: dict) -> dict:
        runner = Runner(StubBroker(handlers={("device.screen", "wake"): lambda args: result}))
        return runner.run({"schema": 1, "steps": [{"wakeScreen": {}}]})

    def test_a_screen_that_stayed_off_fails_the_step(self) -> None:
        outcome = self.run_wake({"on": False})
        self.assertEqual(outcome["status"], "FAILED")
        self.assertEqual(outcome["reason"], "SCREEN_STAYED_OFF")

    def test_a_screen_that_came_on_passes(self) -> None:
        self.assertEqual(self.run_wake({"on": True})["status"], "SUCCEEDED")


if __name__ == "__main__":
    unittest.main()
