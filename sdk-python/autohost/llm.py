"""llm.*: ask the AI model you chose one question and read the answer (INT-L1, ADR-113).

    from autohost import llm
    title = llm.chat("Write a YouTube Shorts title for: " + idea, system="Answer with the title only.", max_tokens=40)

The task must hold the "Ask your AI model" permission (the `ai.llm` grant, Permission Review), and the person must have
turned on "Let scripts use this model" for ONE model in AI features. A script never chooses the model, the provider or
the address, and never sees the key.

One question, one answer: an optional system line and a prompt. No tools, no pictures, no earlier messages, nothing
remembered between calls: put what the model needs into the prompt. The prompt and the system line together are limited
to 20,000 characters; `max_tokens` is 512 unless set (1 to 2048); `temperature` is the provider's own unless set (0 to 2).

The answer is text written by a model, so treat it as untrusted input: check it before it reaches anything that matters
(a shell command, another task's inputs, a payment). Never put a secret into a prompt; a `ctx.secret()` value is refused.

Limits: 20 questions per run and 60 per task per hour (RateLimited). A question that never went out because AI features
are off, or no model is set up for scripts, does not use any of that.

Failures are the usual errors; `reason` and `fix_action` say what to do:
  CapabilityUnavailable  reason AI_DISABLED, AI_NOT_CONFIGURED or MODEL_AUTH (fix_action OPEN_AI_SETTINGS), or
                         MODEL_UNREACHABLE (the provider could not be reached)
  RateLimited            too many questions, or the provider asked to slow down (MODEL_RATE_LIMITED)
  InvalidArgs            a bad argument, or reason MODEL_CONTEXT_OVERFLOW (too long for the model) or MODEL_FILTERED
  Fatal                  reason MODEL_BAD_RESPONSE (the provider's answer could not be read)
  PermissionDenied       the task does not hold the ai.llm grant
"""
from __future__ import annotations

import math
from typing import Any

from .errors import InvalidArgs
from ._core import SecretValue, current


class Reply(str):
    """The model's answer. It is the text itself, usable anywhere a str goes, with a few facts about it.

    `truncated` is True when the answer was cut off at `max_tokens` (ask again with a bigger limit, or a shorter question).
    `prompt_tokens` and `completion_tokens` are the provider's own counts, or None when it gave none.
    """

    truncated: bool
    prompt_tokens: int | None
    completion_tokens: int | None

    def __new__(cls, text: str, truncated: bool = False, prompt_tokens: int | None = None,
                completion_tokens: int | None = None) -> "Reply":
        obj = super().__new__(cls, text)
        obj.truncated = bool(truncated)
        obj.prompt_tokens = prompt_tokens
        obj.completion_tokens = completion_tokens
        return obj

    @property
    def text(self) -> str:
        """The answer as a plain str."""
        return str(self)


def chat(prompt: str, system: str | None = None, max_tokens: int | None = None,
         temperature: float | None = None) -> Reply:
    """Ask the model the person chose for scripts one question and return its answer (a str with `.truncated` etc.).

    `system` is an optional line that sets the model's role or the shape of the answer. Anything left as None is not
    sent, so the host's defaults apply.
    """
    call_args: dict[str, Any] = {"prompt": _plain_text("prompt", prompt)}
    if not call_args["prompt"].strip():
        raise InvalidArgs("prompt is required")
    if system is not None:
        call_args["system"] = _plain_text("system", system)
    if max_tokens is not None:
        if isinstance(max_tokens, bool) or not isinstance(max_tokens, int):
            raise InvalidArgs("max_tokens must be a whole number")
        call_args["max_tokens"] = max_tokens
    if temperature is not None:
        if (isinstance(temperature, bool) or not isinstance(temperature, (int, float))
                or not math.isfinite(temperature)):
            raise InvalidArgs("temperature must be a number from 0 to 2")
        call_args["temperature"] = float(temperature)
    result = current().call("ai.llm", "chat", call_args)
    return Reply(
        str(result.get("text", "")),
        truncated=bool(result.get("truncated", False)),
        prompt_tokens=_count(result.get("prompt_tokens")),
        completion_tokens=_count(result.get("completion_tokens")),
    )


def _plain_text(name: str, value: Any) -> str:
    if not isinstance(value, str):
        raise InvalidArgs(f"{name} must be text")
    if isinstance(value, SecretValue):
        raise InvalidArgs(f"{name} must not be a secret: secrets are never sent to an AI model")
    return value


def _count(value: Any) -> int | None:
    return value if isinstance(value, int) and not isinstance(value, bool) else None
