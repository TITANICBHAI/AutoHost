class Reply(str):
    truncated: bool
    prompt_tokens: int | None
    completion_tokens: int | None
    def __new__(cls, text: str, truncated: bool = ..., prompt_tokens: int | None = ...,
                completion_tokens: int | None = ...) -> Reply: ...
    @property
    def text(self) -> str: ...

def chat(prompt: str, system: str | None = None, max_tokens: int | None = None,
         temperature: float | None = None) -> Reply: ...
