#!/usr/bin/env python3
"""Run Round 2 profiling experiments on SM-M146B (githubBenchmarkRelease, profileable):
  1. simpleperf CPU call-graph profiling for V14_glb_heavy, V4_xlsx_50k, V7_json_5mb,
     unknown_magika, large_5000, and T2_Apps (deobfuscated with mapping.txt).
  2. V14_glb_heavy SurfaceFlinger --latency BLAST layer (raw dump + parsed summary).
  3. Isolated sample.heic vs images/sample.heic redraw comparison (confirms/refutes GIF hypothesis).
  4. Warm-index S1 search hit rendering ("item_00999").
"""

from __future__ import annotations

import re
import subprocess
import sys
import time
import xml.etree.ElementTree as ET
from pathlib import Path

SERIAL = "10.141.59.199:5555"
PKG = "com.techflyers.compose.file.explorer"
NS = "com.techflyers.compose.file.explorer"
LAUNCHER = f"{PKG}/.LauncherAliasDefault"
CORPUS = "/sdcard/PrismPerfCorpus"
MAPPING = Path("app/build/outputs/mapping/githubBenchmarkRelease/mapping.txt")


def adb(cmd: list[str], timeout: int = 90, check: bool = False) -> subprocess.CompletedProcess:
    return subprocess.run(
        ["adb", "-s", SERIAL] + cmd,
        stdout=subprocess.PIPE,
        stderr=subprocess.STDOUT,
        text=True,
        timeout=timeout,
        check=check,
    )


def shell(cmd: str, timeout: int = 90) -> str:
    return adb(["shell", cmd], timeout=timeout).stdout


def ensure_awake() -> None:
    shell("svc power stayon true; input keyevent KEYCODE_WAKEUP; wm dismiss-keyguard")


def dump_ui() -> ET.Element | None:
    raw = shell("uiautomator dump /sdcard/ui_tmp.xml >/dev/null 2>&1 && cat /sdcard/ui_tmp.xml; rm -f /sdcard/ui_tmp.xml")
    idx = raw.find("<?xml")
    if idx < 0:
        return None
    try:
        return ET.fromstring(raw[idx:])
    except ET.ParseError:
        return None


def find_node(root: ET.Element | None, text: str = "", contains: str = "", desc: str = "") -> tuple[int, int, str] | None:
    if root is None:
        return None
    for n in root.iter("node"):
        t = n.attrib.get("text", "")
        cd = n.attrib.get("content-desc", "")
        ok = True
        if text and t != text:
            ok = False
        if contains and contains.lower() not in t.lower():
            ok = False
        if desc and desc.lower() not in cd.lower():
            ok = False
        if ok:
            nums = list(map(int, re.findall(r"\d+", n.attrib.get("bounds", ""))))
            if len(nums) == 4:
                return ((nums[0] + nums[2]) // 2, (nums[1] + nums[3]) // 2, t or cd)
    return None


def tap_text(text: str = "", contains: str = "", desc: str = "", wait_after: float = 1.2) -> bool:
    root = dump_ui()
    hit = find_node(root, text=text, contains=contains, desc=desc)
    if not hit:
        return False
    shell(f"input tap {hit[0]} {hit[1]}")
    time.sleep(wait_after)
    return True


def scroll_to_and_tap(target: str, max_steps: int = 12) -> bool:
    for _ in range(max_steps):
        if tap_text(contains=target, wait_after=1.5):
            return True
        shell("input swipe 540 1620 540 1000 350")
        time.sleep(0.7)
    for _ in range(max_steps):
        if tap_text(contains=target, wait_after=1.5):
            return True
        shell("input swipe 540 1000 540 1620 350")
        time.sleep(0.7)
    return False


def open_corpus_folder(parts: list[str]) -> bool:
    shell(f"am start -W -n {LAUNCHER} >/dev/null")
    time.sleep(2.0)
    if not tap_text(text="Internal Storage", wait_after=1.8):
        tap_text(text="Home", wait_after=1.2)
        if not tap_text(text="Internal Storage", wait_after=1.8):
            return False
    for part in parts:
        if not scroll_to_and_tap(part, max_steps=14):
            print(f"  [warn] could not find folder '{part}'")
            return False
    return True


def run_simpleperf(name: str, out_dir: Path, duration_s: int, action_fn) -> None:
    print(f"[simpleperf] {name} ({duration_s}s)...")
    remote_data = f"/data/local/tmp/sp_{name}.data"
    shell(f"rm -f {remote_data}")
    # Start simpleperf in background
    sp_proc = subprocess.Popen(
        [
            "adb", "-s", SERIAL, "shell",
            f"/system/bin/simpleperf record --app {PKG} -f 1000 -e cpu-clock --call-graph dwarf,8192 --duration {duration_s} -o {remote_data}",
        ],
        stdout=subprocess.PIPE,
        stderr=subprocess.STDOUT,
        text=True,
    )
    time.sleep(0.4)
    action_fn()
    out, _ = sp_proc.communicate(timeout=duration_s + 45)
    # Generate flat top self+children report directly on device
    rep_self = shell(f"/system/bin/simpleperf report -i {remote_data} --sort dso,symbol --percent-limit 0.5 2>&1", timeout=60)
    rep_cg = shell(f"/system/bin/simpleperf report -i {remote_data} --children --sort dso,symbol --percent-limit 1.5 -n 2>&1", timeout=60)
    # Keep compact summary + full report
    raw_path = out_dir / f"{name}.txt"
    raw_path.write_text(
        f"=== simpleperf record output ({name}) ===\n{out}\n\n"
        f"=== self report (dso,symbol >= 0.5%) ===\n{rep_self[:30000]}\n\n"
        f"=== inclusive report (--children >= 1.5%) ===\n{rep_cg[:30000]}\n",
        encoding="utf-8",
    )
    shell(f"rm -f {remote_data}")
    first_lines = [l for l in rep_self.splitlines() if "%" in l][:8]
    print(f"  saved {raw_path} (top lines: {len(first_lines)})")
    for l in first_lines[:4]:
        print("   ", l[:110])


def exp_simpleperf() -> None:
    out_dir = Path("build/perf-reports/round2/simpleperf")
    out_dir.mkdir(parents=True, exist_ok=True)
    ensure_awake()

    # 1. V14_glb_heavy orbit
    shell(f"am force-stop {PKG}")
    time.sleep(1.5)
    shell(f"am start -W -a android.intent.action.VIEW -d file://{CORPUS}/models/heavy_mesh.glb -t model/gltf-binary -n {PKG}/{NS}.screen.viewer.model3d.ModelViewerActivity >/dev/null")
    time.sleep(3.0)
    run_simpleperf("V14_glb_heavy", out_dir, 6, lambda: [
        (shell("input swipe 220 1200 860 1200 500"), time.sleep(0.25), shell("input swipe 860 1200 220 1200 500"), time.sleep(0.25))
        for _ in range(3)
    ])

    # 2. V4_xlsx_50k open + scroll
    shell(f"am force-stop {PKG}")
    time.sleep(1.5)
    def act_xlsx():
        shell(f"am start -W -a android.intent.action.VIEW -d file://{CORPUS}/spreadsheets/styled_50k.xlsx -t application/vnd.openxmlformats-officedocument.spreadsheetml.sheet -n {PKG}/{NS}.screen.viewer.spreadsheet.SpreadsheetViewerActivity >/dev/null")
        time.sleep(2.5)
        for _ in range(3):
            shell("input swipe 540 1650 540 700 350")
            time.sleep(0.4)
    run_simpleperf("V4_xlsx_50k", out_dir, 7, act_xlsx)

    # 3. V7_json_5mb open + scroll
    shell(f"am force-stop {PKG}")
    time.sleep(1.5)
    def act_json():
        shell(f"am start -W -a android.intent.action.VIEW -d file://{CORPUS}/books/data_5mb.json -t application/json -n {PKG}/{NS}.screen.viewer.text.TextViewerActivity >/dev/null")
        time.sleep(3.0)
        for _ in range(2):
            shell("input swipe 540 1650 540 700 350")
            time.sleep(0.4)
    run_simpleperf("V7_json_5mb", out_dir, 7, act_json)

    # 4. unknown_magika scroll
    shell(f"am force-stop {PKG}")
    time.sleep(1.5)
    if open_corpus_folder(["PrismPerfCorpus", "unknown_magika"]):
        run_simpleperf("unknown_magika", out_dir, 6, lambda: [
            (shell("input swipe 540 1700 540 600 300"), time.sleep(0.4), shell("input swipe 540 600 540 1700 300"), time.sleep(0.4))
            for _ in range(3)
        ])
    else:
        print("  [error] failed to open unknown_magika")

    # 5. large_5000 scroll
    shell(f"am force-stop {PKG}")
    time.sleep(1.5)
    if open_corpus_folder(["PrismPerfCorpus", "dirs", "large_5000"]):
        run_simpleperf("large_5000", out_dir, 6, lambda: [
            (shell("input swipe 540 1750 540 500 250"), time.sleep(0.3))
            for _ in range(6)
        ])
    else:
        print("  [error] failed to open large_5000")

    # 6. T2_Apps cold load + scroll
    shell(f"am force-stop {PKG}")
    time.sleep(1.5)
    shell(f"am start -W -n {LAUNCHER} >/dev/null")
    time.sleep(2.5)
    def act_apps():
        tap_text(text="Apps", wait_after=2.0)
        for _ in range(4):
            shell("input swipe 540 1700 540 600 300")
            time.sleep(0.4)
    run_simpleperf("T2_Apps", out_dir, 7, act_apps)


def exp_sf_latency() -> None:
    print("[SurfaceFlinger] V14_glb_heavy BLAST layer capture...")
    ensure_awake()
    shell(f"am force-stop {PKG}")
    time.sleep(1.5)
    am = shell(f"am start -W -a android.intent.action.VIEW -d file://{CORPUS}/models/heavy_mesh.glb -t model/gltf-binary -n {PKG}/{NS}.screen.viewer.model3d.ModelViewerActivity")
    time.sleep(3.5)
    layers_raw = shell("dumpsys SurfaceFlinger --list")
    candidates = []
    for l in layers_raw.splitlines():
        m = re.search(r"(SurfaceView\[[^\n{}]+?\(BLAST\)#\d+)", l)
        if m and "ModelViewerActivity" in m.group(1) and "Background" not in m.group(1):
            candidates.append(m.group(1))
    if not candidates:
        for l in layers_raw.splitlines():
            s = l.strip()
            if "ModelViewerActivity" in s and "(BLAST)" in s and "Background" not in s:
                candidates.append(s)
    print("  BLAST candidates:", candidates)
    picked = candidates[0] if candidates else ""
    out_raw = Path("build/perf-reports/recheck/v14_sf_latency_raw.txt")
    out_sum = Path("build/perf-reports/recheck/v14_sf_latency_summary.txt")
    out_raw.parent.mkdir(parents=True, exist_ok=True)
    if not picked:
        out_raw.write_text(f"NO_BLAST_LAYER_FOUND\n{am}\n", encoding="utf-8")
        out_sum.write_text("NO_BLAST_LAYER_FOUND\n", encoding="utf-8")
        return
    shell(f"dumpsys SurfaceFlinger --latency-clear '{picked}'")
    for _ in range(4):
        shell("input swipe 220 1200 860 1200 450")
        shell("input swipe 860 1200 220 1200 450")
    raw_dump = shell(f"dumpsys SurfaceFlinger --latency '{picked}'")
    out_raw.write_text(f"# layer={picked}\n# am_start={am.strip()}\n{raw_dump}", encoding="utf-8")
    lines = [l.strip() for l in raw_dump.splitlines() if l.strip()]
    refresh_ns = int(lines[0]) if lines and lines[0].isdigit() else 0
    presents = []
    for l in lines[1:]:
        parts = l.split()
        if len(parts) == 3:
            try:
                v = int(parts[1])
                if 0 < v < 9223372036854775807:
                    presents.append(v)
            except ValueError:
                pass
    deltas = sorted((presents[i] - presents[i - 1]) / 1e6 for i in range(1, len(presents)) if presents[i] > presents[i - 1])
    def pct(vals, p):
        if not vals: return 0.0
        k = (len(vals) - 1) * p / 100.0
        lo, hi = int(k), min(int(k) + 1, len(vals) - 1)
        return vals[lo] * (hi - k) + vals[hi] * (k - lo) if hi != lo else vals[lo]
    gt20 = sum(1 for d in deltas if d > 20.0)
    gt34 = sum(1 for d in deltas if d > 34.0)
    summary = (
        f"layer={picked}\n"
        f"refresh_ns={refresh_ns} ({1e9/refresh_ns:.2f} Hz)\n" if refresh_ns else f"layer={picked}\n"
    )
    summary += (
        f"raw_rows={len(lines)-1}\n"
        f"valid_presents={len(presents)}\n"
        f"n_deltas={len(deltas)}\n"
        f"min_ms={min(deltas) if deltas else 0:.2f}\n"
        f"p50_ms={pct(deltas, 50):.2f}\n"
        f"p90_ms={pct(deltas, 90):.2f}\n"
        f"p95_ms={pct(deltas, 95):.2f}\n"
        f"p99_ms={pct(deltas, 99):.2f}\n"
        f"max_ms={max(deltas) if deltas else 0:.2f}\n"
        f"gt_20ms={gt20}/{len(deltas)} ({(gt20/len(deltas)*100 if deltas else 0):.1f}%)\n"
        f"gt_34ms={gt34}/{len(deltas)} ({(gt34/len(deltas)*100 if deltas else 0):.1f}%)\n"
    )
    out_sum.write_text(summary, encoding="utf-8")
    # Also write legacy fixed filename pointer so old refs resolve too
    Path("build/perf-reports/recheck/v14_sf_latency_fixed.txt").write_text(raw_dump, encoding="utf-8")
    print(summary)


def measure_heic_case(label: str, path: str, out_dir: Path) -> str:
    shell(f"am force-stop {PKG}")
    time.sleep(1.5)
    shell(f"am start -W -a android.intent.action.VIEW -d file://{path} -t image/heic -n {PKG}/{NS}.screen.viewer.image.ImageViewerActivity >/dev/null")
    time.sleep(2.5)
    ui = dump_ui()
    texts = [n.attrib.get("text", "") for n in ui.iter("node") if n.attrib.get("text", "")] if ui else []
    shell(f"dumpsys gfxinfo {PKG} reset >/dev/null")
    time.sleep(6.0)
    gfx = shell(f"dumpsys gfxinfo {PKG}")
    (out_dir / f"heic_{label}_gfxinfo.txt").write_text(gfx, encoding="utf-8")
    frames = int((re.search(r"Total frames rendered:\s*(\d+)", gfx) or [0, 0])[1])
    up = re.search(r"Uptime:\s*(\d+)", gfx)
    ss = re.search(r"Stats since:\s*(\d+)", gfx)
    elapsed_ms = (int(up.group(1)) - int(ss.group(1)) / 1e6) if (up and ss) else 0.0
    fps = frames / (elapsed_ms / 1000.0) if elapsed_ms > 0 else 0.0
    res = f"{label}: frames={frames}, elapsed_ms={elapsed_ms:.0f}, real_fps={fps:.2f}, ui_texts={texts[:8]}"
    print(" ", res)
    return res


def exp_heic_isolated() -> None:
    print("[HEIC] Isolated vs adjacent-to-GIF idle redraw comparison...")
    out_dir = Path("build/perf-reports/round2/gaps")
    out_dir.mkdir(parents=True, exist_ok=True)
    ensure_awake()
    r1 = measure_heic_case("isolated", f"{CORPUS}/heic_isolated/sample.heic", out_dir)
    r2 = measure_heic_case("adjacent_gif", f"{CORPUS}/images/sample.heic", out_dir)
    (out_dir / "heic_redraw_comparison.txt").write_text(r1 + "\n" + r2 + "\n", encoding="utf-8")


def exp_s1_warm() -> None:
    print("[S1] Warm-index search hit rendering ('item_00999')...")
    out_dir = Path("build/perf-reports/round2/gaps")
    out_dir.mkdir(parents=True, exist_ok=True)
    ensure_awake()
    shell(f"am start -W -n {LAUNCHER} >/dev/null")
    time.sleep(2.5)
    # Wait up to 30s if still indexing
    for _ in range(10):
        ui = dump_ui()
        txts = [n.attrib.get("text", "") for n in ui.iter("node")] if ui else []
        if any("Indexing" in t or "Updating" in t for t in txts):
            print("  still indexing, waiting 3s...")
            time.sleep(3.0)
        else:
            break
    t0 = time.monotonic()
    shell(f"dumpsys gfxinfo {PKG} reset >/dev/null")
    tapped = tap_text(contains="Search Internal Storage", wait_after=1.0) or tap_text(desc="Search", wait_after=1.0)
    if not tapped:
        print("  [warn] could not tap search bar")
        (out_dir / "s1_warm.txt").write_text("BLOCKED: could not find search bar\n", encoding="utf-8")
        return
    t_type = time.monotonic()
    shell("input text item_00999")
    shell("input keyevent KEYCODE_ENTER")
    hit_elapsed_s = None
    txts = []
    for _ in range(25):
        ui = dump_ui()
        txts = [n.attrib.get("text", "") for n in ui.iter("node") if n.attrib.get("text", "")] if ui else []
        if any(t.startswith("Results (") and t != "Results (0)" for t in txts):
            hit_elapsed_s = time.monotonic() - t_type
            break
        time.sleep(0.25)
    hits = [t for t in txts if "item_00999" in t]
    # Scroll hits briefly
    shell("input swipe 540 1600 540 700 300")
    time.sleep(0.5)
    gfx = shell(f"dumpsys gfxinfo {PKG}")
    mem = shell(f"dumpsys meminfo {PKG}")
    (out_dir / "s1_warm_gfxinfo.txt").write_text(gfx, encoding="utf-8")
    (out_dir / "s1_warm_meminfo.txt").write_text(mem, encoding="utf-8")
    summary = (
        f"tapped_search={tapped}\n"
        f"time_to_results_s={f'{hit_elapsed_s:.2f}' if hit_elapsed_s is not None else 'timeout'}\n"
        f"setup_to_type_s={t_type - t0:.2f}\n"
        f"hit_texts_count={len(hits)}\n"
        f"sample_hits={hits[:15]}\n"
        f"all_texts_head={txts[:25]}\n"
    )
    for pat in [r"Total frames rendered:\s*\d+", r"Janky frames:.*", r"50th percentile:.*", r"90th percentile:.*", r"95th percentile:.*", r"99th percentile:.*"]:
        m = re.search(pat, gfx)
        if m: summary += m.group(0) + "\n"
    m_pss = re.search(r"TOTAL PSS:\s+(\d+)", mem)
    if m_pss: summary += f"total_pss_mb={int(m_pss.group(1))/1024:.1f}\n"
    (out_dir / "s1_warm.txt").write_text(summary, encoding="utf-8")
    print(summary)


def main() -> int:
    which = set(sys.argv[1:]) or {"sf", "heic", "s1", "simpleperf"}
    if "sf" in which:
        exp_sf_latency()
    if "heic" in which:
        exp_heic_isolated()
    if "s1" in which:
        exp_s1_warm()
    if "simpleperf" in which:
        exp_simpleperf()
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
