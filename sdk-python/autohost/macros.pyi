import builtins
from typing import Any

class MacroResult:
    run_id: str
    status: str
    code: str | None
    data: dict[str, Any]
    text: str | None
    @property
    def ok(self) -> bool: ...

class MacroInfo:
    id: str
    name: str
    description: str
    inputs: dict[str, Any]

def run(macro: str, inputs: dict[str, Any] | None = None, *, profile: str | None = None,
        timeout_ms: int | None = None, check: bool = True) -> MacroResult: ...
def list() -> builtins.list[MacroInfo]: ...
def read(macro: str) -> MacroInfo: ...
