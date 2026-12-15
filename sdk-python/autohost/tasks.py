"""tasks.*: tasks.run — start another task/profile and await its result (chaining, P8-11).

Chains are depth-limited by the host (CHAIN_DEPTH) and count toward the normal locks; the target
task must be granted in this task's tasks.run scope (Permission Review).

INT-G3: the same grant lets a script look before it runs. `list()` gives the installed tasks the grant names and
`read(task)` gives one of them: its name, its description and, for a flow, the inputs it accepts with their defaults.
Both answer only for tasks the grant names, and neither ever shows a task's steps.
"""
from __future__ import annotations

from typing import Any

from .errors import InvalidArgs
from ._core import current


def run(task: str, profile: str | None = None, args: dict[str, Any] | None = None,
        timeout_ms: int | None = None) -> dict[str, Any]:
    """Run a task (optionally with a profile) and wait for its terminal status.

    The answer is {run_id, status, result?}. `result` is the child's final {code, data} as JSON text when it set
    one; autohost.macros.run decodes it for you. `args` reach a flow only through the names its `env` declares.
    """
    if not task:
        raise InvalidArgs("task is required")
    call_args: dict[str, Any] = {"task": task, "profile": profile}
    if args is not None:
        call_args["args"] = dict(args)
    if timeout_ms is not None:
        call_args["timeout_ms"] = int(timeout_ms)
    return current().call("tasks.run", "run", call_args)


def list() -> dict[str, Any]:
    """The installed tasks this task's tasks.run grant names: {tasks: [{id, name, description?}]}, at most 100.

    Tasks the grant names that are not installed are left out. Their steps and inputs are not part of the answer;
    ask for one task with read().
    """
    return current().call("tasks.run", "list", {})


def read(task: str) -> dict[str, Any]:
    """One task the grant names: {id, name, description?, inputs?}.

    `inputs` is the variables a flow declares in its `env` block, each with its default; it is left out for a task
    that is not a flow. A task the grant does not name raises ScopeViolation; one that is not installed, NotFound.
    """
    if not task:
        raise InvalidArgs("task is required")
    return current().call("tasks.run", "read", {"task": task})
