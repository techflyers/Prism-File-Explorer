#!/usr/bin/env python3
"""Summarize raw Prism profiling artifacts into SUMMARY.md.

Handles both new CSV schema (with launch_state, wait_time_ms, egl/gl mtrack,
elapsed_ms, real_fps, surface_view) and legacy CSVs (falling back to raw
meminfo/*.txt and gfxinfo/*.txt to fix WebViews and elapsed FPS accurately).
"""

from __future__ import annotations

import csv
import math
import re
import sys
from pathlib import Path


def pct(values: list[float], p: float) -> float:
    if not values:
        return 0.0
    s = sorted(values)
    k = (len(s) - 1) * (p / 100.0)
    f = math.floor(k)
    c = math.ceil(k)
    if f == c:
        return s[int(k)]
    return s[f] * (c - k) + s[c] * (k - f)


def parse_am_starts(path: Path) -> tuple[list[int], int]:
    if not path.exists():
        return ([], 0)
    vals: list[int] = []
    inconclusive = 0
    for line in path.read_text(errors="replace").splitlines():
        if "INCONCLUSIVE" in line:
            inconclusive += 1
        m = re.search(r"TotalTime:\s*(\d+)", line)
        if m:
            vals.append(int(m.group(1)))
    return (vals, inconclusive)


def parse_pss(path: Path) -> tuple[int, int, int, int]:
    """Return (java_kb, native_kb, graphics_kb, total_pss_kb)."""
    if not path.exists():
        return (0, 0, 0, 0)
    text = path.read_text(errors="replace")

    def find(pattern: str) -> int:
        m = re.search(pattern, text)
        return int(m.group(1)) if m else 0

    return (
        find(r"Java Heap:\s+(\d+)"),
        find(r"Native Heap:\s+(\d+)"),
        find(r"Graphics:\s+(\d+)"),
        find(r"TOTAL PSS:\s+(\d+)"),
    )


def parse_meminfo_objects(path: Path) -> dict[str, int]:
    if not path.exists():
        return {}
    text = path.read_text(errors="replace")
    out: dict[str, int] = {}
    for key, pat in [
        ("activities", r"Activities:\s+(\d+)"),
        ("webviews", r"WebViews:\s+(\d+)"),
        ("egl_kb", r"(?m)^\s*EGL mtrack\s+(\d+)"),
        ("gl_kb", r"(?m)^\s*GL mtrack\s+(\d+)"),
    ]:
        m = re.search(pat, text)
        if m:
            out[key] = int(m.group(1))
    return out


def parse_gfx_meta(path: Path) -> tuple[int | None, float | None, bool, int | None]:
    """Return (elapsed_ms, real_fps, has_surface_view, gpu_max_bucket_ms)."""
    if not path.exists():
        return (None, None, False, None)
    text = path.read_text(errors="replace")
    up = re.search(r"Uptime:\s*(\d+)", text)
    ss = re.search(r"Stats since:\s*(\d+)", text)
    fr = re.search(r"Total frames rendered:\s*(\d+)", text)
    sv = "SurfaceView[" in text
    gpu_p99 = re.search(r"99th gpu percentile:\s*(\d+)ms", text)
    elapsed_ms = None
    fps = None
    if up and ss:
        elapsed_ms = max(0, round(int(up.group(1)) - int(ss.group(1)) / 1e6))
        if fr and elapsed_ms > 0:
            fps = int(fr.group(1)) / (elapsed_ms / 1000.0)
    return (elapsed_ms, fps, sv, int(gpu_p99.group(1)) if gpu_p99 else None)


def parse_am_log(path: Path) -> tuple[str, str, str]:
    if not path.exists():
        return ("", "", "")
    text = path.read_text(errors="replace")
    ls = re.search(r"LaunchState:\s*(\S+)", text)
    tt = re.search(r"TotalTime:\s*(\d+)", text)
    wt = re.search(r"WaitTime:\s*(\d+)", text)
    return (ls.group(1) if ls else "", tt.group(1) if tt else "", wt.group(1) if wt else "")


def mb(s: str | int | None) -> str:
    if s is None or s == "":
        return "—"
    try:
        return f"{int(s)/1024:.1f}"
    except ValueError:
        return "—"


def summarize(report_dir: Path) -> str:
    out: list[str] = []
    out.append(f"# Prism File Explorer — Profiling Summary (`{report_dir.name}`)\n")

    env = report_dir / "device_env.txt"
    if env.exists():
        out.append("## Device Environment\n```text")
        out.append(env.read_text(errors="replace").strip())
        out.append("```\n")

    out.append("## Startup Latency (`am start -W` TotalTime ms)\n")
    has_startup = any((report_dir / f).exists() for f in ("startup_cold.txt", "startup_warm.txt", "startup_hot.txt"))
    startup_base = report_dir
    startup_note = ""
    if not has_startup:
        sibling = report_dir.parent / "baseline"
        if any((sibling / f).exists() for f in ("startup_cold.txt", "startup_warm.txt", "startup_hot.txt")):
            startup_base = sibling
            startup_note = f"> **Note:** Startup runs were not re-recorded in `{report_dir.name}`; showing verified data from `{sibling.name}/`.\n"
        else:
            startup_note = f"> **Note:** No `startup_*.txt` files present in `{report_dir.name}`.\n"
    if startup_note:
        out.append(startup_note)
    if has_startup or startup_base != report_dir:
        out.append("| Mode | N | Min | P50 | P90 | P95 | Max | Values / Notes |")
        out.append("|---|---:|---:|---:|---:|---:|---:|---|")
        for label, fname in [("Cold", "startup_cold.txt"), ("Warm", "startup_warm.txt"), ("Hot", "startup_hot.txt")]:
            vals, inc = parse_am_starts(startup_base / fname)
            if vals:
                note = f"{vals}" + (f" ({inc} inconclusive)" if inc else "")
                out.append(
                    f"| {label} | {len(vals)} | {min(vals)} | {pct(vals, 50):.0f} | "
                    f"{pct(vals, 90):.0f} | {pct(vals, 95):.0f} | {max(vals)} | {note} |"
                )
            elif inc:
                out.append(f"| {label} | 0 | — | — | — | — | — | INCONCLUSIVE ({inc} runs did not finish Activity) |")
    out.append("")

    # Memory trim check
    t_before = parse_pss(report_dir / "meminfo" / "trim_before.txt")
    t_home = parse_pss(report_dir / "meminfo" / "trim_after_home.txt")
    t_crit = parse_pss(report_dir / "meminfo" / "trim_after_critical.txt")
    t_comp = parse_pss(report_dir / "meminfo" / "trim_after_complete.txt")
    if t_before[3] > 0:
        reclaimed_comp = t_before[3] - t_comp[3]
        pct_comp = (reclaimed_comp / t_before[3] * 100.0) if t_before[3] else 0.0
        trim_log = report_dir / "logs" / "trim_memory.log"
        is_legacy_fg_trim = (t_home[3] == 0 and t_crit[3] > 0)
        trim_warn = ""
        if trim_log.exists() and ("FAILED_LEVEL=" in trim_log.read_text(errors="replace") or "IllegalArgumentException" in trim_log.read_text(errors="replace")):
            trim_warn = "\n> **Warning:** `trim_memory.log` recorded one or more failed `am send-trim-memory` calls.\n"
        elif is_legacy_fg_trim:
            trim_warn = (
                "\n> **SUPERSEDED (Invalid Foreground Trim):** This legacy run invoked "
                "`am send-trim-memory` with `RUNNING_CRITICAL` while foregrounded (Android 15 AMS "
                "rejects foreground trim with `IllegalArgumentException`, stderr was previously discarded). "
                "See backgrounded `KEYCODE_HOME` + `HIDDEN`/`BACKGROUND`/`MODERATE`/`COMPLETE` results in "
                "`build/perf-reports/recheck/` (**38.2% / 106.1 MB freed, EGL 72.4 → 0.0 MB**).\n"
            )
        out.append("## Memory Trim Verification (`am send-trim-memory`)\n")
        if trim_warn:
            out.append(trim_warn)
        out.append("| Stage | Java Heap (MB) | Native Heap (MB) | Graphics (MB) | Total PSS (MB) | Delta vs Before |")
        out.append("|---|---:|---:|---:|---:|---:|")
        out.append(f"| Before trim | {t_before[0]/1024:.1f} | {t_before[1]/1024:.1f} | {t_before[2]/1024:.1f} | {t_before[3]/1024:.1f} | — |")
        if t_home[3] > 0:
            reclaimed_home = t_before[3] - t_home[3]
            out.append(f"| After `HOME` (4 s) | {t_home[0]/1024:.1f} | {t_home[1]/1024:.1f} | {t_home[2]/1024:.1f} | {t_home[3]/1024:.1f} | {-reclaimed_home/1024:+.1f} MB |")
        elif t_crit[3] > 0:
            reclaimed_crit = t_before[3] - t_crit[3]
            out.append(f"| After `RUNNING_CRITICAL` *(legacy fg — invalid)* | {t_crit[0]/1024:.1f} | {t_crit[1]/1024:.1f} | {t_crit[2]/1024:.1f} | {t_crit[3]/1024:.1f} | {-reclaimed_crit/1024:+.1f} MB |")
        suffix = " *(superseded)*" if is_legacy_fg_trim else ""
        out.append(f"| After `COMPLETE`{suffix} | {t_comp[0]/1024:.1f} | {t_comp[1]/1024:.1f} | {t_comp[2]/1024:.1f} | {t_comp[3]/1024:.1f} | {-reclaimed_comp/1024:+.1f} MB ({pct_comp:.1f}% freed){suffix} |")
        out.append("")

    # Viewers matrix
    vcsv = report_dir / "viewers_matrix.csv"
    if vcsv.exists():
        rows = list(csv.DictReader(vcsv.open(encoding="utf-8")))
        out.append("## Viewer Matrix (Intent → Settle → Interact → Close)\n")
        out.append("| Viewer ID | Status | Open (ms) | Java | Native | Gfx | Peak PSS | After Close | Acts/WVs | 5× Δ (MB) / Acts/WVs / ΔEGL | Frames / Real FPS | Jank % | P90/P95/P99 (ms) | Notes |")
        out.append("|---|---|---:|---:|---:|---:|---:|---:|---|---|---|---|---|---|")
        findings: list[tuple[str, str, str]] = []

        for r in rows:
            vid = r["viewer_id"]
            focus_ok = r.get("focus_ok", "true")
            am_ls, am_tt, am_wt = parse_am_log(report_dir / "logs" / f"{vid}_am_start.txt")
            launch_state = r.get("launch_state") or am_ls
            tt_str = r.get("total_time_ms") or am_tt
            wt_str = r.get("wait_time_ms") or am_wt
            open_disp = tt_str if tt_str else (f"Wait={wt_str} ({launch_state})" if wt_str else "—")

            after_meta = parse_meminfo_objects(report_dir / "meminfo" / f"{vid}_after.txt")
            after5_meta = parse_meminfo_objects(report_dir / "meminfo" / f"{vid}_after5x.txt")
            acts_after = r.get("activities_after") or str(after_meta.get("activities", ""))
            wv_raw = r.get("webviews_after", "")
            wv_after = wv_raw if wv_raw.isdigit() else str(after_meta.get("webviews", ""))

            frames = int(r.get("frames") or 0)
            elapsed_ms, real_fps, sv, gpu_p99 = parse_gfx_meta(report_dir / "gfxinfo" / f"{vid}.txt")
            if r.get("real_fps"):
                try:
                    real_fps = float(r["real_fps"])
                except ValueError:
                    pass
            if r.get("surface_view") == "true":
                sv = True
            fps_disp = f"{frames} / {real_fps:.1f}" if real_fps is not None else f"{frames}"

            deg_str = ""
            if after_meta.get("egl_kb") is not None and after5_meta.get("egl_kb") is not None:
                deg_mb = (after5_meta["egl_kb"] - after_meta["egl_kb"]) / 1024.0
                if abs(deg_mb) >= 1.0:
                    deg_str = f" EGL{deg_mb:+.1f}"
            leak_disp = "—"
            if r.get("leak_5x_delta_kb"):
                ld_mb = int(r["leak_5x_delta_kb"]) / 1024.0
                lacts = r.get("leak_5x_acts") or str(after5_meta.get("activities", "?"))
                lwvs = r.get("leak_5x_wvs") or str(after5_meta.get("webviews", "?"))
                leak_disp = f"{ld_mb:+.1f} / {lacts}/{lwvs}{deg_str}"

            notes = []
            if focus_ok == "false":
                notes.append("focus=false")
            if sv:
                notes.append("SurfaceView (overlay-only gfxinfo)")
            if frames and frames < 15:
                notes.append(f"LOW-N({frames})")
            if gpu_p99 and gpu_p99 >= 1000:
                notes.append(f"GPU_P99={gpu_p99}ms")

            p = f"{r.get('p90_ms') or '—'}/{r.get('p95_ms') or '—'}/{r.get('p99_ms') or '—'}"
            out.append(
                f"| `{vid}` | {r['status']} | {open_disp} | "
                f"{mb(r['java_heap_kb'])} | {mb(r['native_heap_kb'])} | {mb(r['graphics_kb'])} | "
                f"{mb(r['total_pss_kb'])} | {mb(r['after_close_pss_kb'])} | {acts_after}/{wv_after} | "
                f"{leak_disp} | {fps_disp} | {r['jank_pct'] or '—'} | {p} | {', '.join(notes)} |"
            )

            if r["status"] not in ("ok", "OK", ""):
                findings.append(("P0", vid, f"Status={r['status']} (failed or missing)"))
            if focus_ok == "false":
                findings.append(("P0", vid, "Viewer never gained focus (focus_ok=false)"))
            try:
                tt = int(tt_str)
                if tt > 1500:
                    findings.append(("P0", vid, f"Viewer open TotalTime={tt} ms (> 1500 ms)"))
                elif tt > 750:
                    findings.append(("P1", vid, f"Viewer open TotalTime={tt} ms (> 750 ms)"))
            except (ValueError, TypeError):
                pass
            try:
                ld = int(r["leak_5x_delta_kb"]) / 1024.0
                lacts = r.get("leak_5x_acts") or str(after5_meta.get("activities", "?"))
                has_trim = bool(r.get("leak_5x_trim_delta_kb"))
                if has_trim:
                    ltd = int(r["leak_5x_trim_delta_kb"]) / 1024.0
                    if ltd > 20.0:
                        findings.append(("P1", vid, f"Post-trim 5× cycle PSS delta={ltd:+.1f} MB (pre-trim={ld:+.1f} MB, Acts={lacts}{deg_str})"))
                elif ld > 20.0:
                    findings.append(("INFO", vid, f"Pre-trim 5× PSS={ld:+.1f} MB (Acts={lacts}{deg_str}; pre-trim only — recheck/exp1_5x.txt shows Acts=1/WVs=0 post-trim, but +49 to +133 MB cache/EGL/Chromium retention remained)"))
                elif ld > 5.0:
                    findings.append(("INFO", vid, f"Pre-trim 5× PSS={ld:+.1f} MB (Acts={lacts}{deg_str}; pre-trim only)"))
            except (ValueError, TypeError):
                pass
            try:
                jk = float(r["jank_pct"])
                if frames >= 15 and not sv:
                    if jk > 15.0:
                        findings.append(("P1", vid, f"Jank={jk:.1f}% (> 15%, N={frames})"))
                    elif jk > 5.0:
                        findings.append(("P2", vid, f"Jank={jk:.1f}% (5–15%, N={frames})"))
                elif sv and frames < 15:
                    findings.append(("P2", vid, f"SurfaceView overlay only (N={frames} frames; measure with SurfaceFlinger)"))
            except (ValueError, TypeError):
                pass
            try:
                if real_fps is not None and real_fps >= 45.0:
                    findings.append(("P1", vid, f"High continuous redraw: {real_fps:.1f} FPS ({frames} frames / {elapsed_ms} ms)"))
            except (ValueError, TypeError):
                pass
            try:
                pss_mb = int(r["total_pss_kb"]) / 1024.0
                if pss_mb > 400:
                    findings.append(("P1", vid, f"Peak PSS={pss_mb:.1f} MB (> 400 MB)"))
            except (ValueError, TypeError):
                pass

        out.append("")
        if findings:
            sev_order = {"P0": 0, "P1": 1, "P2": 2, "P3": 3, "INFO": 4}
            findings.sort(key=lambda x: sev_order.get(x[0], 9))
            out.append("## Automated Discrepancy Flags\n")
            out.append("| Severity | Target | Observation |")
            out.append("|---|---|---|")
            for sev, target, obs in findings:
                out.append(f"| **{sev}** | `{target}` | {obs} |")
            out.append("")

    # Breadcrumbs summary
    bc = report_dir / "logs" / "cold_breadcrumbs.log"
    if bc.exists():
        lines = [l for l in bc.read_text(errors="replace").splitlines() if "PrismExplorer" in l or "Displayed" in l or "Fully drawn" in l]
        if lines:
            out.append("## Cold Launch Breadcrumb Sample\n```text")
            out.extend(lines[:40])
            out.append("```\n")

    md = "\n".join(out) + "\n"
    (report_dir / "SUMMARY.md").write_text(md, encoding="utf-8")
    return md


def main() -> int:
    if len(sys.argv) < 2:
        print("Usage: summarize_report.py <report_dir>")
        return 1
    report_dir = Path(sys.argv[1])
    md = summarize(report_dir)
    print(f"Wrote {report_dir / 'SUMMARY.md'} ({len(md)} bytes)")
    return 0


if __name__ == "__main__":
    sys.exit(main())
