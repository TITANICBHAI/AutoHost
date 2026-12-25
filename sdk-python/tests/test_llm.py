"""INT-L1 (ADR-113): autohost.llm against the simulator (what a script sees when it asks the AI model it was given)."""
import json
import unittest

import support
from autohost import ctx, errors, llm
from autohost_sim import FakeDevice, SimError


class ChatAnswers(unittest.TestCase):
    def setUp(self):
        self.device = support.device()
        self.device.add_grants("ai.llm")
        support.runtime_for(self.device)

    def test_the_answer_is_the_text_with_a_few_facts(self):
        self.device.llm_replies.append({"text": "A cat on a skateboard", "truncated": False,
                                        "prompt_tokens": 12, "completion_tokens": 5})
        reply = llm.chat("Give me a video idea")
        self.assertEqual("A cat on a skateboard", reply)
        self.assertIsInstance(reply, str)
        self.assertIs(type(reply.text), str)
        self.assertEqual("A cat on a skateboard", reply.text)
        self.assertFalse(reply.truncated)
        self.assertEqual(12, reply.prompt_tokens)
        self.assertEqual(5, reply.completion_tokens)

    def test_it_works_anywhere_a_str_does(self):
        self.device.llm_replies.append("Cats")
        reply = llm.chat("topic?")
        self.assertEqual("Title: Cats", "Title: " + reply)
        self.assertEqual("CATS", reply.upper())
        self.assertEqual('"Cats"', json.dumps(reply))
        self.assertEqual("Cats!", f"{reply}!")

    def test_a_plain_text_answer_has_no_counts(self):
        self.device.llm_replies.append("hello")
        reply = llm.chat("hi")
        self.assertIsNone(reply.prompt_tokens)
        self.assertIsNone(reply.completion_tokens)
        self.assertFalse(reply.truncated)

    def test_an_answer_cut_off_at_the_limit_says_so(self):
        self.device.llm_replies.append({"text": "half an ans", "truncated": True})
        self.assertTrue(llm.chat("long one", max_tokens=5).truncated)

    def test_an_empty_answer_is_an_empty_text(self):
        self.device.llm_replies.append({"text": ""})
        self.assertEqual("", llm.chat("say nothing"))


class ChatArguments(unittest.TestCase):
    def setUp(self):
        self.device = support.device()
        self.device.add_grants("ai.llm")
        support.runtime_for(self.device)
        self.device.llm_replies.extend(["ok"] * 5)

    def test_only_what_the_script_set_is_sent(self):
        llm.chat("hi")
        self.assertEqual(("ai.llm", "chat", {"prompt": "hi"}), self.device.calls[-1])
        self.assertEqual({"prompt": "hi", "system": None, "max_tokens": 512, "temperature": None}, self.device.llm_calls[-1])

    def test_system_limit_and_temperature_are_sent(self):
        llm.chat("q", system="be brief", max_tokens=40, temperature=0.2)
        self.assertEqual(("ai.llm", "chat", {"prompt": "q", "system": "be brief", "max_tokens": 40, "temperature": 0.2}),
                         self.device.calls[-1])
        self.assertEqual({"prompt": "q", "system": "be brief", "max_tokens": 40, "temperature": 0.2}, self.device.llm_calls[-1])

    def test_a_whole_temperature_goes_as_a_number_with_a_fraction(self):
        llm.chat("q", temperature=1)
        self.assertEqual(1.0, self.device.calls[-1][2]["temperature"])
        self.assertIsInstance(self.device.calls[-1][2]["temperature"], float)

    def test_the_host_clamps_the_answer_length(self):
        llm.chat("q", max_tokens=100000)
        llm.chat("q", max_tokens=0)
        self.assertEqual([2048, 1], [c["max_tokens"] for c in self.device.llm_calls])

    def test_a_blank_system_line_is_dropped_by_the_host(self):
        llm.chat("q", system="   ")
        self.assertIsNone(self.device.llm_calls[-1]["system"])

    def test_bad_arguments_are_refused_before_anything_is_sent(self):
        bad = [
            ("", {}), ("   ", {}), (5, {}), (None, {}), (["x"], {}),
            ("q", {"system": 5}),
            ("q", {"max_tokens": "10"}), ("q", {"max_tokens": True}), ("q", {"max_tokens": 1.5}),
            ("q", {"temperature": "hot"}), ("q", {"temperature": True}), ("q", {"temperature": float("nan")}),
            ("q", {"temperature": float("inf")}),
        ]
        for prompt, extra in bad:
            with self.subTest(prompt=prompt, extra=extra):
                with self.assertRaises(errors.InvalidArgs):
                    llm.chat(prompt, **extra)
        self.assertEqual([], self.device.calls)

    def test_the_host_refuses_what_the_sdk_leaves_to_it(self):
        with self.assertRaises(errors.InvalidArgs):
            llm.chat("q", temperature=2.5)
        with self.assertRaises(errors.InvalidArgs):
            llm.chat("q", temperature=-0.1)
        llm.chat("q", temperature=0)
        llm.chat("q", temperature=2)
        self.assertEqual([0.0, 2.0], [c["temperature"] for c in self.device.llm_calls])

    def test_the_length_limit_counts_the_prompt_and_the_system_line_together(self):
        llm.chat("x" * 20000)
        llm.chat("x" * 19990, system="y" * 10)
        with self.assertRaises(errors.InvalidArgs):
            llm.chat("x" * 20001)
        with self.assertRaises(errors.InvalidArgs):
            llm.chat("x" * 19991, system="y" * 10)

    def test_the_length_limit_counts_the_way_the_host_does(self):
        # one emoji is one character to Python but two to the host (UTF-16), so 10001 of them are over the limit
        with self.assertRaises(errors.InvalidArgs):
            llm.chat("\U0001F600" * 10001)
        llm.chat("\U0001F600" * 10000)


class ChatSecrets(unittest.TestCase):
    def setUp(self):
        self.device = support.device()
        self.device.add_grants("ai.llm")
        self.device.llm_replies.extend(["ok"] * 3)
        support.runtime_for(self.device, secrets={"password": "hunter2-canary"})

    def test_a_secret_is_never_sent_as_the_prompt_or_the_system_line(self):
        secret = ctx.secret("password")
        with self.assertRaises(errors.InvalidArgs):
            llm.chat(secret)
        with self.assertRaises(errors.InvalidArgs):
            llm.chat("q", system=secret)
        self.assertEqual([], self.device.calls)

    def test_a_secret_inside_a_longer_text_is_refused_too(self):
        ctx.secret("password")
        with self.assertRaises(errors.InvalidArgs) as caught:
            llm.chat("my password is hunter2-canary, is it strong?")
        self.assertEqual([], self.device.calls)
        self.assertNotIn("hunter2-canary", str(caught.exception), "the refusal must not repeat the secret")


class ChatFailures(unittest.TestCase):
    def setUp(self):
        self.device = support.device()
        self.device.add_grants("ai.llm")
        support.runtime_for(self.device)

    def test_without_the_grant_it_is_refused(self):
        bare = support.device()
        support.runtime_for(bare)
        with self.assertRaises(errors.PermissionDenied) as caught:
            llm.chat("hi")
        self.assertEqual("OPEN_PERMISSION_REVIEW", caught.exception.fix_action)
        self.assertEqual([], bare.llm_calls)

    def test_each_way_the_model_can_fail_raises_the_matching_error_with_its_reason(self):
        expected = {
            "ai_off": (errors.CapabilityUnavailable, "AI_DISABLED", "OPEN_AI_SETTINGS"),
            "no_model": (errors.CapabilityUnavailable, "AI_NOT_CONFIGURED", "OPEN_AI_SETTINGS"),
            "auth": (errors.CapabilityUnavailable, "MODEL_AUTH", "OPEN_AI_SETTINGS"),
            "rate_limited": (errors.RateLimited, "MODEL_RATE_LIMITED", None),
            "unreachable": (errors.CapabilityUnavailable, "MODEL_UNREACHABLE", None),
            "context_overflow": (errors.InvalidArgs, "MODEL_CONTEXT_OVERFLOW", None),
            "filtered": (errors.InvalidArgs, "MODEL_FILTERED", None),
            "bad_response": (errors.Fatal, "MODEL_BAD_RESPONSE", None),
        }
        self.assertEqual(set(expected), {"ai_off", "no_model", "auth", "rate_limited", "unreachable",
                                         "context_overflow", "filtered", "bad_response"})
        for kind, (exc_type, reason, fix) in expected.items():
            with self.subTest(kind=kind):
                self.device.llm_replies.append(FakeDevice.llm_failure(kind))
                with self.assertRaises(exc_type) as caught:
                    llm.chat("hi")
                self.assertEqual(reason, caught.exception.reason)
                self.assertEqual(fix, caught.exception.fix_action)
                self.assertTrue(caught.exception.message)

    def test_a_reply_nobody_queued_is_a_clear_error_not_a_made_up_answer(self):
        with self.assertRaises(errors.Fatal) as caught:
            llm.chat("hi")
        self.assertIn("llm_replies", caught.exception.message)

    def test_the_reasons_are_ones_the_app_has_words_for(self):
        # every reason the simulator can raise must be in schemas/errors.json, or the app could not say what to do
        known = json.loads((support.SCHEMAS / "errors.json").read_text(encoding="utf-8"))
        text = json.dumps(known)
        for kind in ("ai_off", "no_model", "auth", "rate_limited", "unreachable", "context_overflow", "filtered",
                     "bad_response"):
            reason = FakeDevice.llm_failure(kind).reason
            self.assertIn(f'"{reason}"', text, reason)


class ChatAllowance(unittest.TestCase):
    def setUp(self):
        self.device = support.device()
        self.device.add_grants("ai.llm")
        support.runtime_for(self.device)

    def test_twenty_questions_a_run_and_the_next_one_waits(self):
        self.device.llm_replies.extend(["ok"] * 21)
        for _ in range(20):
            llm.chat("hi")
        with self.assertRaises(errors.RateLimited) as caught:
            llm.chat("hi")
        self.assertIsNone(caught.exception.reason)
        self.assertIn("20", caught.exception.message)
        self.assertEqual(20, len(self.device.llm_calls))

    def test_questions_that_never_went_out_do_not_use_the_allowance(self):
        for _ in range(25):
            self.device.llm_replies.append(FakeDevice.llm_failure("ai_off"))
        for _ in range(25):
            with self.assertRaises(errors.CapabilityUnavailable):
                llm.chat("hi")
        self.device.llm_replies.extend(["ok"] * 20)
        for _ in range(20):
            llm.chat("hi")

    def test_questions_that_reached_the_provider_do_use_it(self):
        for _ in range(20):
            self.device.llm_replies.append(FakeDevice.llm_failure("unreachable"))
        for _ in range(20):
            with self.assertRaises(errors.CapabilityUnavailable):
                llm.chat("hi")
        self.device.llm_replies.append("ok")
        with self.assertRaises(errors.RateLimited):
            llm.chat("hi")

    def test_refused_questions_use_none(self):
        self.device.llm_replies.extend(["ok"] * 20)
        for _ in range(30):
            with self.assertRaises(errors.InvalidArgs):
                llm.chat("x" * 20001)
        for _ in range(20):
            llm.chat("hi")


class SimulatorHelpers(unittest.TestCase):
    def test_a_failure_is_a_sim_error_with_the_hosts_wording(self):
        err = FakeDevice.llm_failure("ai_off")
        self.assertIsInstance(err, SimError)
        self.assertEqual("NEEDS_SETUP", err.code)
        self.assertIn("turned off", err.message)

    def test_an_unknown_kind_is_a_mistake_in_the_test(self):
        with self.assertRaises(KeyError):
            FakeDevice.llm_failure("nope")


if __name__ == "__main__":
    unittest.main()
