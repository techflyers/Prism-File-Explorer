#!/usr/bin/env python3
"""Deobfuscate R8-minified class/method names in simpleperf text reports.

Detects R8-synthesized horizontally merged classes (# com.android.tools.r8.synthesized
with multiple distinct original methods mapped to the same obfuscated method) and
annotates them honestly instead of blaming one arbitrary source class.
"""

from __future__ import annotations

import re
import sys
from pathlib import Path


def load_mapping(
    mapping_path: Path,
) -> tuple[dict[str, str], dict[str, dict[str, list[str]]], set[str], dict[str, set[str]]]:
    cls_map: dict[str, str] = {}
    cls_collisions: dict[str, set[str]] = {}
    meth_map: dict[str, dict[str, list[str]]] = {}
    synthesized: set[str] = set()
    cur_orig = ""
    cur_obf = ""
    for line in mapping_path.open(encoding="utf-8", errors="replace"):
        if line.startswith("#"):
            if cur_obf and "com.android.tools.r8.synthesized" in line:
                synthesized.add(cur_obf)
            continue
        if not line.startswith(" "):
            m = re.match(r"^([^\s]+) -> ([^\s:]+):", line)
            if m:
                cur_orig, cur_obf = m.group(1), m.group(2)
                if cur_obf in cls_map and cls_map[cur_obf] != cur_orig:
                    cls_collisions.setdefault(cur_obf, {cls_map[cur_obf]}).add(cur_orig)
                else:
                    cls_map[cur_obf] = cur_orig
            else:
                cur_orig = cur_obf = ""
        elif cur_obf:
            s = line.strip()
            if s.startswith("#"):
                if "com.android.tools.r8.synthesized" in s:
                    synthesized.add(cur_obf)
                continue
            m = re.match(r"^(?:\d+:\d+:)?\S+\s+([^(]+)\([^)]*\)(?::\d+(?::\d+)?)?\s*->\s*(\S+)$", s)
            if m:
                orig_m, obf_m = m.group(1), m.group(2)
                d = meth_map.setdefault(cur_obf, {})
                lst = d.setdefault(obf_m, [])
                if orig_m not in lst:
                    lst.append(orig_m)
    return cls_map, meth_map, synthesized, cls_collisions


def deobf_line(
    line: str,
    cls_map: dict[str, str],
    meth_map: dict[str, dict[str, list[str]]],
    synthesized: set[str],
    cls_collisions: dict[str, set[str]],
) -> str:
    # Skip non-symbol metadata/DSO header lines to avoid rewriting filenames like .so / .txt.
    if line.startswith(("Cmdline:", "=== ", "Arch:", "Event:", "Samples:", "simpleperf ")):
        return line

    def repl(m: re.Match) -> str:
        c, fn = m.group(1), m.group(2)
        if c not in cls_map:
            return m.group(0)
        # Skip path-like matches where the "method" is a common file extension.
        if fn in ("so", "oat", "vdex", "dex", "apk", "jar", "txt", "data"):
            return m.group(0)
        oc = cls_map[c]
        ms = meth_map.get(c, {}).get(fn, [])
        if c in cls_collisions:
            return f"[R8-colliding:{len(cls_collisions[c])}:{oc}].{fn}"
        if c in synthesized and len(ms) > 2:
            # Horizontally merged synthetic lambda/class: extract distinct owner prefixes.
            owners = sorted({x.rsplit(".", 1)[0].split(".")[-1] for x in ms if "." in x})
            sample = ",".join(owners[:3]) + (f"+{len(owners)-3}" if len(owners) > 3 else "")
            return f"[R8-merged-synthetic:{len(ms)} targets ({sample})].{fn}"
        om = "/".join(ms[:3]) + (f"+{len(ms)-3}" if len(ms) > 3 else "") if ms else fn
        return f"{oc}.{om}"

    return re.sub(r"\b([a-zA-Z0-9_$]+(?:\.[a-zA-Z0-9_$]+)*)\.([a-zA-Z0-9_$]+)\b", repl, line)


def main() -> int:
    if len(sys.argv) < 3:
        print("Usage: deobf_mapping.py <mapping.txt> <report.txt> [report2.txt ...]")
        return 1
    mapping_path = Path(sys.argv[1])
    cls_map, meth_map, synthesized, cls_collisions = load_mapping(mapping_path)
    print(
        f"Loaded {len(cls_map):,} classes ({len(synthesized):,} synthesized, {len(cls_collisions):,} collisions) from {mapping_path.name}",
        file=sys.stderr,
    )
    for rp in sys.argv[2:]:
        p = Path(rp)
        text = p.read_text(encoding="utf-8", errors="replace")
        out = "\n".join(deobf_line(line, cls_map, meth_map, synthesized, cls_collisions) for line in text.splitlines()) + "\n"
        out_path = p.with_name(p.stem + "_deobf" + p.suffix)
        out_path.write_text(out, encoding="utf-8")
        print(f"Wrote {out_path}", file=sys.stderr)
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
