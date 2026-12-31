#!/usr/bin/env python3
"""Minimal zero-dependency Perfetto trace parser for atrace B/E/S/F slices.

Uses the wire field numbers observed in Android 15 Perfetto traces:
  Trace.packet = 1
  TracePacket.ftrace_events = 1, TracePacket.process_tree = 2
  ProcessTree.processes = 1 (pid=1, cmdline=3), threads = 2 (tid=1, tgid=2, name=3)
  FtraceEventBundle.event = 2
  FtraceEvent: timestamp=1, pid(tid)=2, print=3 (buf=2)
"""

from __future__ import annotations

import collections
import sys
from pathlib import Path


def read_varint(buf: bytes, i: int) -> tuple[int, int]:
    val = 0
    shift = 0
    while True:
        b = buf[i]
        i += 1
        val |= (b & 0x7F) << shift
        if not (b & 0x80):
            return val, i
        shift += 7


def iter_fields(buf: bytes, start: int = 0, end: int | None = None):
    if end is None:
        end = len(buf)
    i = start
    while i < end:
        tag, i = read_varint(buf, i)
        fn = tag >> 3
        wt = tag & 7
        if wt == 0:
            v, i = read_varint(buf, i)
            yield fn, wt, v
        elif wt == 2:
            ln, i = read_varint(buf, i)
            yield fn, wt, buf[i : i + ln]
            i += ln
        elif wt == 1:
            yield fn, wt, int.from_bytes(buf[i : i + 8], "little")
            i += 8
        elif wt == 5:
            yield fn, wt, int.from_bytes(buf[i : i + 4], "little")
            i += 4
        else:
            break


def parse_trace(path: Path, pkg_substr: str = "techflyers.compose.file.explorer") -> None:
    data = path.read_bytes()
    procs: dict[int, str] = {}
    tids: dict[int, tuple[int, str]] = {}
    events: list[tuple[int, int, str]] = []

    for fn, wt, val in iter_fields(data):
        if fn != 1 or wt != 2:
            continue
        for pfn, pwt, pval in iter_fields(val):
            if pfn == 2 and pwt == 2:
                for tf, tw, tv in iter_fields(pval):
                    if tf == 1 and tw == 2:
                        pid, cmd = None, ""
                        for f, w, v in iter_fields(tv):
                            if f == 1 and w == 0:
                                pid = v
                            elif f == 3 and w == 2 and not cmd:
                                cmd = v.decode("utf-8", "replace")
                        if pid is not None:
                            procs[pid] = cmd
                    elif tf == 2 and tw == 2:
                        tid, tgid, name = None, None, ""
                        for f, w, v in iter_fields(tv):
                            if f == 1 and w == 0:
                                tid = v
                            elif f == 2 and w == 0:
                                tgid = v
                            elif f == 3 and w == 2:
                                name = v.decode("utf-8", "replace")
                        if tid is not None:
                            tids[tid] = (tgid or -1, name)
            elif pfn == 1 and pwt == 2:
                for ef, ew, ev in iter_fields(pval):
                    if ef == 2 and ew == 2:
                        ts, pid, msg = 0, 0, None
                        for f, w, v in iter_fields(ev):
                            if f == 1 and w == 0:
                                ts = v
                            elif f == 2 and w == 0:
                                pid = v
                            elif f == 3 and w == 2:
                                for pf, pw, pv in iter_fields(v):
                                    if pf == 2 and pw == 2:
                                        msg = pv.decode("utf-8", "replace").strip()
                        if msg:
                            events.append((ts, pid, msg))

    target_pids = {pid for pid, cmd in procs.items() if pkg_substr in cmd}
    print(f"Trace: {path} ({len(data):,} bytes)")
    print(f"Processes matching '{pkg_substr}': { {p: procs[p] for p in sorted(target_pids)} }")
    print(f"Total ftrace print events: {len(events):,}")

    # Also keep system-side events referencing our package name (e.g., ActivityStart/procStart)
    events.sort(key=lambda x: x[0])
    stacks: dict[tuple[int, int], list[tuple[int, str]]] = collections.defaultdict(list)
    async_starts: dict[tuple[int, str, str], int] = {}
    async_durations: dict[str, list[float]] = collections.defaultdict(list)
    durations: dict[str, list[float]] = collections.defaultdict(list)
    by_thread: dict[tuple[int, str], dict[str, list[float]]] = collections.defaultdict(
        lambda: collections.defaultdict(list)
    )
    timeline: list[tuple[float, str, str, float]] = []
    t0 = None
    unmatched_e = 0

    for ts, tid, msg in events:
        if msg.startswith("tracing_mark_write: "):
            msg = msg[len("tracing_mark_write: ") :]
        parts = msg.split("|")
        if len(parts) < 2 or parts[0] not in ("B", "E", "S", "F"):
            continue
        try:
            tgid = int(parts[1])
        except ValueError:
            continue
        if tgid not in target_pids:
            continue
        if t0 is None:
            t0 = ts
        key = (tgid, tid)
        default_tname = "main" if tid == tgid else f"tid-{tid}"
        tname = tids.get(tid, (tgid, default_tname))[1] or default_tname
        if parts[0] == "B" and len(parts) >= 3:
            name = "|".join(parts[2:])
            stacks[key].append((ts, name))
        elif parts[0] == "E":
            if stacks[key]:
                st, name = stacks[key].pop()
                dur_ms = (ts - st) / 1e6
                if dur_ms >= 0:
                    durations[name].append(dur_ms)
                    by_thread[(tgid, tname)][name].append(dur_ms)
                    if (
                        name.startswith("prism.")
                        or name in (
                            "bindApplication",
                            "activityStart",
                            "activityResume",
                            "Choreographer#doFrame",
                            "traversal",
                            "draw",
                            "measure",
                            "layout",
                            "Record View#draw()",
                            "inflate",
                            "ResourcesManager#getResources",
                        )
                        or dur_ms >= 15.0
                    ):
                        timeline.append(((st - t0) / 1e6, tname, name, dur_ms))
            else:
                unmatched_e += 1
        elif parts[0] == "S" and len(parts) >= 4:
            name = "|".join(parts[2:-1])
            cookie = parts[-1]
            async_starts[(tgid, name, cookie)] = ts
        elif parts[0] == "F" and len(parts) >= 4:
            name = "|".join(parts[2:-1])
            cookie = parts[-1]
            st = async_starts.pop((tgid, name, cookie), None)
            if st is not None and ts >= st:
                async_durations[name].append((ts - st) / 1e6)

    print(f"Unique sync slices in target process(es): {len(durations)} (unmatched E: {unmatched_e})")
    if async_durations:
        print(f"Unique async S/F slices in target process(es): {len(async_durations)}")
        for name, vals in sorted(async_durations.items(), key=lambda kv: -sum(kv[1]))[:15]:
            print(f"  [ASYNC] {name:65s}  n={len(vals):2d}  sum={sum(vals):7.2f}ms  max={max(vals):7.2f}ms")
    print("\n=== All `prism.*` Slices ===")
    prism_rows = [(sum(v), len(v), min(v), sorted(v)[len(v)//2], max(v), k) for k, v in durations.items() if k.startswith("prism.")]
    if not prism_rows:
        print("  (none found)")
    for total, cnt, mn, med, mx, name in sorted(prism_rows, reverse=True):
        print(f"  {name:45s}  n={cnt:3d}  sum={total:8.2f}ms  min={mn:7.2f}  med={med:7.2f}  max={mx:8.2f}ms")

    print("\n=== Top 35 Slices (All Threads, by Total ms) ===")
    all_rows = sorted(((sum(v), len(v), max(v), k) for k, v in durations.items()), reverse=True)
    for total, cnt, mx, name in all_rows[:35]:
        print(f"  sum={total:8.2f}ms  n={cnt:4d}  max={mx:8.2f}ms  {name[:90]}")

    print("\n=== Key Main-Thread / Startup Slices (>= 1 ms) ===")
    main_slices = []
    for (tgid, tname), sdict in by_thread.items():
        if tname in (procs.get(tgid, ""), "main") or tname.endswith(".explorer") or tname.startswith("DefaultDispatch"):
            for name, vals in sdict.items():
                if sum(vals) >= 1.0 or name.startswith("prism.") or name in ("bindApplication", "activityStart", "activityResume"):
                    main_slices.append((tname, sum(vals), len(vals), max(vals), name))
    for tname, total, cnt, mx, name in sorted(main_slices, key=lambda x: (x[0], -x[1]))[:60]:
        print(f"  [{tname[:24]:24s}] sum={total:7.2f}ms  n={cnt:3d}  max={mx:7.2f}ms  {name[:70]}")

    print("\n=== Startup Timeline (first 40 notable slices, t relative to first app slice) ===")
    for t_rel, tname, name, dur in sorted(timeline)[:40]:
        print(f"  t={t_rel:8.2f}ms  [{tname[:20]:20s}]  {dur:7.2f}ms  {name[:75]}")


if __name__ == "__main__":
    if len(sys.argv) < 2:
        print("Usage: parse_perfetto_slices.py <trace.perfetto-trace> [pkg_substr]")
        sys.exit(1)
    pkg = sys.argv[2] if len(sys.argv) > 2 else "techflyers.compose.file.explorer"
    parse_trace(Path(sys.argv[1]), pkg)
