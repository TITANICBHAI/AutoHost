"""files.*: task-private storage (capability files.private). Paths are relative to the task's private folder."""
from __future__ import annotations

from typing import Any

from ._core import current


class _Private:
    def read(self, path: str, binary: bool = False) -> str | bytes:
        res = current().call("files.private", "read", {"path": path, "binary": bool(binary)})
        return res.get("content", "")

    def write(self, path: str, content: str | bytes) -> None:
        current().call("files.private", "write", {"path": path, "content": content})

    def list(self, path: str = "") -> list[str]:
        return list(current().call("files.private", "list", {"path": path}).get("entries", []))

    def delete(self, path: str) -> None:
        current().call("files.private", "delete", {"path": path})


private = _Private()


class _Shared:
    """files.shared: user-picked SAF trees + MediaStore (capability files.shared).

    Trees must be granted (Permission Review → pick folder); MediaStore ops additionally need
    "media": true in the grant scope plus the storage permission (lazily requested — P8-14).
    Reads over 5 MB truncate honestly (body_b64 + truncated=True).

    INT-G4: mkdir, copy, move, zip and unzip work inside ONE granted tree. Files are streamed inside the host (any
    size, nothing goes through the script), nothing is replaced unless overwrite=True, and an archive is treated as
    untrusted: unzip refuses, before it writes anything, an archive with an entry that points outside the target
    folder, with more than 1000 entries or with more than 256 MB unpacked.
    """

    def _b64(self, data: str | bytes) -> str:
        import base64
        raw = data.encode("utf-8") if isinstance(data, str) else data
        return base64.b64encode(raw).decode("ascii")

    def _unb64(self, body_b64: str) -> bytes:
        import base64
        return base64.b64decode(body_b64)

    def list(self, tree: str, path: str = "") -> list[dict]:
        res = current().call("files.shared", "list", {"tree": tree, "path": path})
        return list(res.get("entries", []))

    def read(self, tree: str, path: str, binary: bool = False) -> str | bytes:
        res = current().call("files.shared", "read", {"tree": tree, "path": path})
        raw = self._unb64(res.get("body_b64", ""))
        return raw if binary else raw.decode("utf-8", errors="replace")

    def write(self, tree: str, path: str, content: str | bytes) -> int:
        res = current().call("files.shared", "write", {
            "tree": tree, "path": path, "body_b64": self._b64(content),
        })
        return int(res.get("written", 0))

    def delete(self, tree: str, path: str) -> bool:
        return bool(current().call("files.shared", "delete", {"tree": tree, "path": path}).get("deleted"))

    def mkdir(self, tree: str, path: str) -> bool:
        """Make a folder, and any missing parents. True when something was made, False when it was already there."""
        return bool(current().call("files.shared", "mkdir", {"tree": tree, "path": path}).get("created"))

    def copy(self, tree: str, path: str, to: str, overwrite: bool = False) -> int:
        """Copy one file to another path in the same tree (missing folders are made); returns its size in bytes."""
        res = current().call("files.shared", "copy", {
            "tree": tree, "path": path, "to": to, "overwrite": bool(overwrite),
        })
        return int(res.get("copied", 0))

    def move(self, tree: str, path: str, to: str, overwrite: bool = False) -> bool:
        """Move or rename one file in the same tree: it is copied, then the original is removed."""
        res = current().call("files.shared", "move", {
            "tree": tree, "path": path, "to": to, "overwrite": bool(overwrite),
        })
        return bool(res.get("moved"))

    def zip(self, tree: str, paths: list[str], to: str, overwrite: bool = False) -> dict:
        """Zip files and folders of the tree into the archive `to`. Returns {"files": n, "bytes": n} (unpacked size)."""
        if isinstance(paths, str):
            paths = [paths]
        res = current().call("files.shared", "zip", {
            "tree": tree, "paths": [str(p) for p in paths], "to": to, "overwrite": bool(overwrite),
        })
        return {"files": int(res.get("files", 0)), "bytes": int(res.get("bytes", 0))}

    def unzip(self, tree: str, path: str, to: str, overwrite: bool = False) -> dict:
        """Unpack the archive `path` into the folder `to` (made if missing). Returns {"files": n, "bytes": n}."""
        res = current().call("files.shared", "unzip", {
            "tree": tree, "path": path, "to": to, "overwrite": bool(overwrite),
        })
        return {"files": int(res.get("files", 0)), "bytes": int(res.get("bytes", 0))}

    def media_list(self, media_type: str = "files", limit: int = 100) -> list[dict]:
        return list(current().call("files.shared", "media_list", {
            "media_type": media_type, "limit": limit,
        }).get("rows", []))

    def media_read(self, id: str, binary: bool = False) -> str | bytes:
        res = current().call("files.shared", "media_read", {"id": id})
        raw = self._unb64(res.get("body_b64", ""))
        return raw if binary else raw.decode("utf-8", errors="replace")

    def media_write(self, name: str, content: str | bytes, media_type: str = "files") -> str:
        return str(current().call("files.shared", "media_write", {
            "name": name, "body_b64": self._b64(content), "media_type": media_type,
        }).get("id", ""))

    def media_delete(self, id: str) -> bool:
        return bool(current().call("files.shared", "media_delete", {"id": id}).get("deleted"))


shared = _Shared()
