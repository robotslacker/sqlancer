#!/usr/bin/env python3
"""Summarise fetched SQLancer runs into REPORT.md: run states, and bug logs grouped by kind and message.

Usage: report.py REPORT_DIR
"""
import collections
import pathlib
import re
import sys

KINDS = [
    # (kind, regex on the first exception line); the first match wins
    ("connection", re.compile(r"Connection|Socket|IOException|通信|网络|连接", re.I)),
    ("logic", re.compile(r"mismatch|result sets|counts|cardinalit|not equal", re.I)),
    ("unexpected-error", re.compile(r"SQLException|DmdbException|error", re.I)),
]


def first_exception_line(text):
    """The first exception line, plus the innermost 'Caused by' (which carries DM's own message)."""
    lines = [line.lstrip("-").strip() for line in text.splitlines()]
    first = next((s for s in lines if s and ("Exception" in s or "Error" in s or "错误" in s)), lines[0] if lines else "")
    causes = [s for s in lines if s.startswith("Caused by:")]
    return first + (" <- " + causes[-1][len("Caused by:"):].strip() if causes else "")


def classify(msg):
    for kind, rx in KINDS:
        if rx.search(msg):
            return kind
    return "other"


def normalise(msg):
    msg = re.sub(r"'[^']*'", "'?'", msg)
    msg = re.sub(r"-?\d+(\.\d+)?", "N", msg)
    return msg[:200]


def main():
    root = pathlib.Path(sys.argv[1])
    summary = (root / "summary.txt").read_text(errors="replace") if (root / "summary.txt").exists() else ""
    groups = collections.OrderedDict()
    for log in sorted(root.glob("runs/*/logs/**/*.log")):
        if log.name.endswith("-cur.log"):
            continue
        text = log.read_text(errors="replace")
        msg = first_exception_line(text)
        key = (classify(msg), normalise(msg))
        groups.setdefault(key, []).append(log.relative_to(root))

    out = ["# DM / SQLancer report", "", "## Runs", "", "```", summary.strip() or "(no summary fetched)", "```", ""]
    out += ["## Bug logs (%d, %d distinct)" % (sum(len(v) for v in groups.values()), len(groups)), ""]
    order = {"logic": 0, "connection": 1, "unexpected-error": 2, "other": 3}
    for (kind, msg), files in sorted(groups.items(), key=lambda kv: (order[kv[0][0]], -len(kv[1]))):
        out.append("- **%s** x%d: `%s`" % (kind, len(files), msg.replace("`", "'")))
        for f in files[:5]:
            out.append("  - %s" % f)
        if len(files) > 5:
            out.append("  - ... %d more" % (len(files) - 5))
    out += ["", "Kinds: *logic* = an oracle found differing results (candidate bug); *connection* = the server may have",
            "crashed or the link dropped; *unexpected-error* = an error not in DamengErrors (a gap in the expected",
            "errors, or a bug); check those three in this order.", ""]
    (root / "REPORT.md").write_text("\n".join(out), encoding="utf-8")
    print("\n".join(out))


if __name__ == "__main__":
    main()
