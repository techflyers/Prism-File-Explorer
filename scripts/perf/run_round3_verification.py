#!/usr/bin/env python3
"""Round 3 targeted verification & gap-closure suite on SM-M146B:
  - Installs githubBenchmarkRelease + office/vlc/latex companion plugin APKs (caller restores release & cleans up).
  - Builds minimal deterministic corpus (incl. real valid OLE2+BIFF8 .xls, 50 MB zip, 500-entry zip,
    100-file folders for Compress/Compare, documents with 'Deterministic', 4:4:4 MP4 for LibVLC, sample.tex).
  - Exercises:
      1. office_xls: SpreadsheetViewerActivity -> OfficePluginClient -> LibreOffice .xls -> .xlsx conversion.
      2. vlc_sustained: isolated LibVLC fallback with logcat + playback clock progression + gfxinfo/PSS/CPU.
      3. latex_complete: polls tectonic package download & compile up to 90 s.
      4. s1_warm_timed: warm FTS4 search with wall-clock time-to-results.
      5. s2_content_timed: content search polling + hit verification.
      6. n1_active: StorageAnalysisScreen with active gfxinfo capture.
      7. o1_copy_delete_50mb: in-app Copy -> Conflict -> Duplicate (50 MB) + Delete throughput & verification.
      8. o2_compress_extract: in-app Compress (100 files -> zip) + Extract (500-entry zip).
      9. o3_dir_compare: probes Directory Compare UI path on two 100-file folders.
"""

from __future__ import annotations

import os
import re
import shutil
import struct
import subprocess
import sys
import time
import xml.etree.ElementTree as ET
import zipfile
from pathlib import Path

SERIAL = "10.141.59.199:5555"
PKG = "com.techflyers.compose.file.explorer"
NS = "com.techflyers.compose.file.explorer"
LAUNCHER = f"{PKG}/.LauncherAliasDefault"
CORPUS_LOCAL = Path("build/perf-corpus-r3")
CORPUS_DEV = "/sdcard/PrismPerfCorpus"
OUT_DIR = Path("build/perf-reports/round3")


def adb(cmd: list[str], timeout: int = 120) -> subprocess.CompletedProcess:
    return subprocess.run(
        ["adb", "-s", SERIAL] + cmd,
        stdout=subprocess.PIPE,
        stderr=subprocess.STDOUT,
        text=True,
        timeout=timeout,
    )


def shell(cmd: str, timeout: int = 120) -> str:
    return adb(["shell", cmd], timeout=timeout).stdout


def ensure_awake() -> None:
    shell("settings put global stay_on_while_plugged_in 7; input keyevent KEYCODE_WAKEUP; wm dismiss-keyguard; cmd statusbar collapse")
    state = shell("dumpsys window | grep -iE 'isKeyguardShowing|mDreamingLockscreen|mAwake'")
    if "isKeyguardShowing=true".lower() in state.lower() or "mDreamingLockscreen=true".lower() in state.lower():
        shell("input swipe 540 1900 540 600 250")
        time.sleep(0.8)


def stop_all() -> None:
    shell(f"am force-stop {PKG}")
    for p in ("office", "vlc", "magick", "latex"):
        shell(f"am force-stop com.techflyers.prism.plugin.{p}")
    time.sleep(1.5)


def procs_list() -> list[str]:
    out = shell(r"ps -A | grep -E 'prism\.plugin|techflyers'")
    return [line.strip().split()[-1] for line in out.splitlines() if line.strip()]


def parse_mem(proc: str) -> dict[str, str]:
    txt = shell(f"dumpsys meminfo {proc}")
    if "No process found" in txt or "TOTAL PSS:" not in txt:
        return {"found": "false"}

    def grab(pat: str) -> str:
        m = re.search(pat, txt)
        return f"{int(m.group(1))/1024:.1f}" if m else "—"

    return {
        "found": "true",
        "java_mb": grab(r"Java Heap:\s+(\d+)"),
        "native_mb": grab(r"Native Heap:\s+(\d+)"),
        "gfx_mb": grab(r"Graphics:\s+(\d+)"),
        "pss_mb": grab(r"TOTAL PSS:\s+(\d+)"),
    }


def parse_gfx_brief(gfx: str) -> dict[str, str]:
    out = {}
    for k, pat in [
        ("frames", r"Total frames rendered:\s*(\d+)"),
        ("jank", r"Janky frames:\s*([^\n]+)"),
        ("p50", r"50th percentile:\s*(\S+)"),
        ("p90", r"90th percentile:\s*(\S+)"),
        ("p95", r"95th percentile:\s*(\S+)"),
        ("p99", r"99th percentile:\s*(\S+)"),
    ]:
        m = re.search(pat, gfx)
        out[k] = m.group(1).strip() if m else "—"
    return out


def dump_ui() -> ET.Element | None:
    raw = shell("uiautomator dump /sdcard/ui_r3.xml >/dev/null 2>&1 && cat /sdcard/ui_r3.xml; rm -f /sdcard/ui_r3.xml")
    i = raw.find("<?xml")
    if i < 0:
        return None
    try:
        return ET.fromstring(raw[i:])
    except ET.ParseError:
        return None


def ui_items(root: ET.Element | None) -> list[tuple[str, str, str]]:
    if root is None:
        return []
    out = []
    for n in root.iter("node"):
        t = n.attrib.get("text", "")
        cd = n.attrib.get("content-desc", "")
        if t or cd:
            out.append((t, cd, n.attrib.get("bounds", "")))
    return out


def ui_texts(root: ET.Element | None) -> list[str]:
    return [t if t else f"[{cd}]" for t, cd, _ in ui_items(root)]


def find_node(
    root: ET.Element | None,
    text: str = "",
    contains: str = "",
    desc: str = "",
    desc_contains: str = "",
) -> tuple[int, int, str] | None:
    if root is None:
        return None
    for n in root.iter("node"):
        t = n.attrib.get("text", "")
        cd = n.attrib.get("content-desc", "")
        if text and t != text:
            continue
        if contains and contains.lower() not in t.lower():
            continue
        if desc and cd != desc:
            continue
        if desc_contains and desc_contains.lower() not in cd.lower():
            continue
        nums = list(map(int, re.findall(r"\d+", n.attrib.get("bounds", ""))))
        if len(nums) == 4 and nums[2] > nums[0] and nums[3] > nums[1]:
            return ((nums[0] + nums[2]) // 2, (nums[1] + nums[3]) // 2, t or cd)
    return None


def tap_node(wait_after: float = 1.2, **kwargs) -> tuple[int, int, str] | None:
    hit = find_node(dump_ui(), **kwargs)
    if not hit:
        return None
    shell(f"input tap {hit[0]} {hit[1]}")
    time.sleep(wait_after)
    return hit


def long_press_node(wait_after: float = 1.2, **kwargs) -> tuple[int, int, str] | None:
    hit = find_node(dump_ui(), **kwargs)
    if not hit:
        return None
    shell(f"input swipe {hit[0]} {hit[1]} {hit[0]} {hit[1]} 800")
    time.sleep(wait_after)
    return hit


def scroll_and_tap(target: str, max_steps: int = 12, wait_after: float = 1.4) -> bool:
    for _ in range(max_steps):
        if tap_node(text=target, wait_after=wait_after) or tap_node(contains=target, wait_after=wait_after):
            return True
        shell("input swipe 540 1650 540 950 300")
        time.sleep(0.6)
    for _ in range(max_steps):
        if tap_node(text=target, wait_after=wait_after) or tap_node(contains=target, wait_after=wait_after):
            return True
        shell("input swipe 540 950 540 1650 300")
        time.sleep(0.6)
    return False


def open_folder(parts: list[str]) -> bool:
    shell(f"am start -W -n {LAUNCHER} >/dev/null")
    time.sleep(2.0)
    if not tap_node(text="Internal Storage", wait_after=1.6):
        tap_node(text="Home", wait_after=1.2)
        if not tap_node(text="Internal Storage", wait_after=1.6):
            return False
    for part in parts:
        if not scroll_and_tap(part, max_steps=14):
            print(f"  [warn] folder not found: {part}")
            return False
    return True


def biff_rec(rec_id: int, payload: bytes) -> bytes:
    return struct.pack("<HH", rec_id, len(payload)) + payload


def build_minimal_xls(path: Path, rows: int = 200, cols: int = 5) -> None:
    """Write a spec-compliant OLE2 CFBF + BIFF8 (.xls) file with Workbook stream >= 4096 bytes."""
    # Workbook Globals substream
    bof_globals = biff_rec(0x0809, struct.pack("<HHHHII", 0x0600, 0x0005, 0x0DBB, 0x07CC, 0x00000000, 0x00000006))
    codepage = biff_rec(0x0042, struct.pack("<H", 1200))  # UTF-16LE
    date1904 = biff_rec(0x0022, struct.pack("<H", 0))
    # Sheet name bytes (short unicode string: cch=6, flags=0, "Sheet1")
    sname = b"Sheet1"
    # We'll patch boundsheet offset after building globals.
    bs_placeholder = biff_rec(0x0085, struct.pack("<IHBB", 0, 0, len(sname), 0) + sname)
    eof_globals = biff_rec(0x000A, b"")

    globals_stream = bof_globals + codepage + date1904 + bs_placeholder + eof_globals
    bs_pos = len(bof_globals) + len(codepage) + len(date1904)
    sheet_offset = len(globals_stream)
    globals_stream = (
        globals_stream[:bs_pos]
        + biff_rec(0x0085, struct.pack("<IHBB", sheet_offset, 0, len(sname), 0) + sname)
        + eof_globals
    )

    # Worksheet substream (200 rows x 5 cols -> well over 4096 bytes, avoids MiniFAT)
    ws = bytearray()
    ws += biff_rec(0x0809, struct.pack("<HHHHII", 0x0600, 0x0010, 0x0DBB, 0x07CC, 0x00000000, 0x00000006))
    ws += biff_rec(0x0200, struct.pack("<IIHHH", 0, rows + 1, 0, cols, 0))  # DIMENSIONS
    # Header row via LABEL (0x0204)
    for c, title in enumerate(["ID", "Metric", "Value", "Scaled", "Notes"]):
        b = title.encode("ascii")
        ws += biff_rec(0x0204, struct.pack("<HHHHB", 0, c, 0, len(b), 0) + b)
    for r in range(1, rows + 1):
        ws += biff_rec(0x0203, struct.pack("<HHHd", r, 0, 0, float(r)))  # NUMBER
        lbl = f"Row_{r:04d}".encode("ascii")
        ws += biff_rec(0x0204, struct.pack("<HHHHB", r, 1, 0, len(lbl), 0) + lbl)
        ws += biff_rec(0x0203, struct.pack("<HHHd", r, 2, 0, float(r) * 1.5))
        ws += biff_rec(0x0203, struct.pack("<HHHd", r, 3, 0, float(r) * 3.14159))
        note = "Deterministic XLS payload".encode("ascii")
        ws += biff_rec(0x0204, struct.pack("<HHHHB", r, 4, 0, len(note), 0) + note)
    ws += biff_rec(0x000A, b"")  # EOF

    workbook = globals_stream + bytes(ws)
    sec_sz = 512
    wb_secs = (len(workbook) + sec_sz - 1) // sec_sz
    workbook_padded = workbook.ljust(wb_secs * sec_sz, b"\x00")

    # Layout: sector 0 = Workbook ... wb_secs-1, sector wb_secs = Directory, sectors wb_secs+1.. = FAT
    dir_sec = wb_secs
    fat_secs_needed = 1
    while (dir_sec + 1 + fat_secs_needed) > fat_secs_needed * 128:
        fat_secs_needed += 1
    fat_start = dir_sec + 1
    total_secs = fat_start + fat_secs_needed

    ENDOFCHAIN = 0xFFFFFFFE
    FREESECT = 0xFFFFFFFF
    FATSECT = 0xFFFFFFFD

    fat = [FREESECT] * (fat_secs_needed * 128)
    for i in range(wb_secs):
        fat[i] = i + 1 if i + 1 < wb_secs else ENDOFCHAIN
    fat[dir_sec] = ENDOFCHAIN
    for i in range(fat_secs_needed):
        fat[fat_start + i] = FATSECT

    def dir_entry(name: str, obj_type: int, child: int, start_sec: int, size: int, left: int = 0xFFFFFFFF, right: int = 0xFFFFFFFF) -> bytes:
        nm_utf16 = (name + "\x00").encode("utf-16le")
        nm_len = len(nm_utf16)
        nm_field = nm_utf16.ljust(64, b"\x00")
        return (
            nm_field
            + struct.pack("<HBB", nm_len, obj_type, 1)  # color=black
            + struct.pack("<III", left, right, child)
            + b"\x00" * 16  # CLSID
            + struct.pack("<I", 0)  # state bits
            + struct.pack("<QQ", 0, 0)  # timestamps
            + struct.pack("<IQ", start_sec, size)
        )

    dir_bytes = (
        dir_entry("Root Entry", 5, 1, ENDOFCHAIN, 0)
        + dir_entry("Workbook", 2, 0xFFFFFFFF, 0, len(workbook))
        + dir_entry("", 0, 0xFFFFFFFF, 0, 0)
        + dir_entry("", 0, 0xFFFFFFFF, 0, 0)
    )
    assert len(dir_bytes) == 512

    difat = [fat_start + i for i in range(fat_secs_needed)] + [FREESECT] * (109 - fat_secs_needed)
    header = (
        b"\xD0\xCF\x11\xE0\xA1\xB1\x1A\xE1"  # signature
        + b"\x00" * 16  # CLSID
        + struct.pack("<HHHHHH", 0x003E, 0x0003, 0xFFFE, 9, 6, 0)
        + b"\x00" * 4
        + struct.pack("<II", 0, fat_secs_needed)  # csectDir=0 (v3), csectFat
        + struct.pack("<II", dir_sec, 0)  # sectDirStart, signature
        + struct.pack("<III", 4096, ENDOFCHAIN, 0)  # miniCutoff, miniFatStart, csectMiniFat
        + struct.pack("<II", ENDOFCHAIN, 0)  # difatStart, csectDifat
        + struct.pack("<109I", *difat)
    )
    assert len(header) == 512
    fat_bytes = struct.pack(f"<{len(fat)}I", *fat)
    path.write_bytes(header + workbook_padded + dir_bytes + fat_bytes)


def build_corpus() -> None:
    if CORPUS_LOCAL.exists():
        shutil.rmtree(CORPUS_LOCAL)
    for sub in ("archives", "dirs/small_100", "dirs/small_100_b", "dirs/warm_search", "documents", "media", "books"):
        (CORPUS_LOCAL / sub).mkdir(parents=True, exist_ok=True)

    # 50 MB deterministic zip (stored incompressible payload matching prior large_50mb.zip size)
    payload_50mb = os.urandom(50 * 1024 * 1024)
    with zipfile.ZipFile(CORPUS_LOCAL / "archives/large_50mb.zip", "w", compression=zipfile.ZIP_STORED) as zf:
        zf.writestr("blob_50mb.bin", payload_50mb)

    # 500-entry zip for O2 extract
    with zipfile.ZipFile(CORPUS_LOCAL / "archives/entries_500.zip", "w", compression=zipfile.ZIP_DEFLATED) as zf:
        for i in range(500):
            zf.writestr(f"entry_{i:04d}.txt", f"Prism extract benchmark entry {i}\n" * 20)

    # 100-file folders for O2 compress & O3 compare
    for i in range(100):
        content = f"Deterministic file {i:03d}\n" * 40
        (CORPUS_LOCAL / f"dirs/small_100/f_{i:03d}.txt").write_text(content)
        (CORPUS_LOCAL / f"dirs/small_100_b/f_{i:03d}.txt").write_text(
            content if i < 90 else f"Modified file {i:03d}\n" * 40
        )

    # Warm S1 target
    (CORPUS_LOCAL / "dirs/warm_search/item_00999.txt").write_text("Search warm index test file.\n")

    # S2 documents with exact content match
    for i in range(4):
        (CORPUS_LOCAL / f"documents/doc_{i+1}.txt").write_text(
            f"Sample doc {i+1}: Deterministic Office document payload for content search.\n"
        )
    (CORPUS_LOCAL / "documents/unrelated.txt").write_text("Unrelated text without target keyword.\n")

    # Legacy BIFF8 .xls for office plugin
    build_minimal_xls(CORPUS_LOCAL / "documents/sample.xls", rows=200, cols=5)

    # Minimal .tex for latex plugin
    (CORPUS_LOCAL / "books/sample.tex").write_text(
        "\\documentclass{article}\n\\begin{document}\nHello Prism LaTeX Benchmark: $E = mc^2$.\n\\end{document}\n"
    )

    # 20s 4:4:4 H.264 MP4 (forces Exynos hardware decoder fallback to LibVLC plugin)
    mp4 = CORPUS_LOCAL / "media/vlc_test_20s.mp4"
    res = subprocess.run(
        [
            "ffmpeg", "-y", "-hide_banner", "-loglevel", "error",
            "-f", "lavfi", "-i", "testsrc=duration=20:size=640x360:rate=30",
            "-c:v", "libx264", "-pix_fmt", "yuv444p", "-profile:v", "high444", "-preset", "ultrafast",
            str(mp4),
        ],
        stdout=subprocess.PIPE, stderr=subprocess.STDOUT, text=True,
    )
    if res.returncode != 0:
        raise RuntimeError(f"ffmpeg failed: {res.stdout}")
    print(f"Built corpus in {CORPUS_LOCAL} (xls={ (CORPUS_LOCAL / 'documents/sample.xls').stat().st_size }B, mp4={mp4.stat().st_size}B)")


def run_office_xls() -> None:
    print("[R3] office_xls (BIFF8 .xls -> LibreOffice -> .xlsx)...")
    ensure_awake()
    stop_all()
    shell("logcat -c")
    t0 = time.monotonic()
    am = shell(
        f"am start -W -a android.intent.action.VIEW -d file://{CORPUS_DEV}/documents/sample.xls "
        f"-t application/vnd.ms-excel -n {PKG}/{NS}.screen.viewer.spreadsheet.SpreadsheetViewerActivity"
    )
    saw_office = False
    office_mem = {"found": "false"}
    texts: list[str] = []
    for step in range(15):
        time.sleep(1.5)
        if any("plugin.office" in p for p in procs_list()):
            saw_office = True
            m = parse_mem("com.techflyers.prism.plugin.office")
            if m.get("found") == "true":
                office_mem = m
        texts = ui_texts(dump_ui())
        joined = " ".join(texts).lower()
        if step >= 1 and any(k in joined for k in ("row_0001", "deterministic", "sheet1", "failed", "error", "cannot", "unable", "unsupported", "metric")):
            break
    elapsed = time.monotonic() - t0
    host_mem = parse_mem(PKG)
    lc = shell("logcat -d -v time | grep -vE 'AndroidRuntime.*(START|default boot|lock profiling|addProduct|Calling main|Shutting down)' | grep -iE 'office|libreoffice|sal|PluginService|Trust|xls|Spreadsheet|FATAL EXCEPTION' | tail -n 50")
    out = (
        f"=== office_xls (sample.xls) ===\n"
        f"elapsed_s={elapsed:.2f}\n"
        f"saw_office_proc={saw_office}\n"
        f"procs={procs_list()}\n"
        f"office_mem={office_mem}\n"
        f"host_mem={host_mem}\n"
        f"ui_texts={texts[:30]}\n"
        f"am_start={am.strip()}\n"
        f"logcat:\n{lc}\n"
    )
    (OUT_DIR / "office_xls.txt").write_text(out, encoding="utf-8")
    print(f"  elapsed={elapsed:.2f}s saw_office={saw_office} office_mem={office_mem} ui={texts[:10]}")


def run_vlc_sustained() -> None:
    print("[R3] vlc_sustained (clean isolated LibVLC fallback + playback progression)...")
    ensure_awake()
    stop_all()
    shell("logcat -c")
    shell(f"dumpsys gfxinfo {PKG} reset >/dev/null")
    t0 = time.monotonic()
    am = shell(
        f"am start -W -a android.intent.action.VIEW -d file://{CORPUS_DEV}/media/vlc_test_20s.mp4 "
        f"-t video/mp4 -n {PKG}/{NS}.screen.viewer.video.VideoPlayerActivity"
    )
    fallback_seen = False
    t_fallback = None
    ui_mid: list[str] = []
    for _ in range(12):
        time.sleep(1.0)
        ui_mid = ui_texts(dump_ui())
        if any("libvlc" in t.lower() or "switched to" in t.lower() or "vlc" in t.lower() for t in ui_mid):
            fallback_seen = True
            t_fallback = time.monotonic() - t0
            break
    # Show controls, sample timestamp 1, wait 6s, sample timestamp 2 + cpu/mem/gfx
    shell("input tap 540 1200")
    time.sleep(0.8)
    ts1 = ui_texts(dump_ui())
    shell(f"dumpsys gfxinfo {PKG} reset >/dev/null")
    time.sleep(6.0)
    procs = procs_list()
    vlc_mem = parse_mem("com.techflyers.prism.plugin.vlc")
    host_mem = parse_mem(PKG)
    top_out = shell("top -b -n 1 -o PID,%CPU,ARGS | grep -E 'prism\\.plugin\\.vlc|techflyers\\.compose' | head -n 10")
    shell("input tap 540 1200")
    time.sleep(0.8)
    ts2 = ui_texts(dump_ui())
    gfx = parse_gfx_brief(shell(f"dumpsys gfxinfo {PKG}"))
    lc = shell("logcat -d -v time | grep -vE 'AndroidRuntime.*(START|default boot|lock profiling|addProduct|Calling main|Shutting down)|whatsapp|msys' | grep -iE 'vlc|libvlc|VlcEngine|VlcPlugin|PluginService|fallback|decoder|ExoPlayer|Media3|Codec|FATAL EXCEPTION' | tail -n 80")
    out = (
        f"=== vlc_sustained (vlc_test_20s.mp4) ===\n"
        f"fallback_seen={fallback_seen} t_fallback_s={t_fallback}\n"
        f"procs={procs}\n"
        f"vlc_mem={vlc_mem}\n"
        f"host_mem={host_mem}\n"
        f"gfx_6s={gfx}\n"
        f"top:\n{top_out.strip()}\n"
        f"ui_mid={ui_mid[:20]}\n"
        f"ui_t1={ts1[:20]}\n"
        f"ui_t2={ts2[:20]}\n"
        f"am_start={am.strip()}\n"
        f"logcat:\n{lc}\n"
    )
    (OUT_DIR / "vlc_sustained.txt").write_text(out, encoding="utf-8")
    print(f"  fallback={fallback_seen} t_fb={t_fallback} procs={procs} vlc_mem={vlc_mem} gfx={gfx}")
    print(f"  ts1={[t for t in ts1 if ':' in t][:4]} ts2={[t for t in ts2 if ':' in t][:4]}")


def run_latex_complete() -> None:
    print("[R3] latex_complete (wait up to 90 s for tectonic bundle download/compile)...")
    stop_all()
    shell("logcat -c")
    t0 = time.monotonic()
    shell(
        f"am start -W -a android.intent.action.VIEW -d file://{CORPUS_DEV}/books/sample.tex "
        f"-t text/x-tex -n {PKG}/{NS}.screen.viewer.latex.LatexViewerActivity >/dev/null"
    )
    history = []
    final_texts: list[str] = []
    latex_mem = {"found": "false"}
    for i in range(18):
        time.sleep(5.0)
        el = time.monotonic() - t0
        texts = ui_texts(dump_ui())
        final_texts = texts
        m = parse_mem("com.techflyers.prism.plugin.latex")
        if m.get("found") == "true":
            latex_mem = m
        joined = " ".join(texts).lower()
        history.append(f"t={el:.1f}s procs={len(procs_list())} pss={m.get('pss_mb','—')} ui={texts[:3]}")
        if "downloading" not in joined and "compiling" not in joined and len(texts) >= 2:
            break
    host_mem = parse_mem(PKG)
    lc = shell("logcat -d -v time | grep -iE 'latex|tectonic|PluginService|AndroidRuntime' | tail -n 50")
    out = (
        f"=== latex_complete (sample.tex) ===\n"
        f"total_elapsed_s={time.monotonic()-t0:.2f}\n"
        f"latex_mem_last={latex_mem}\n"
        f"host_mem={host_mem}\n"
        f"final_ui={final_texts[:20]}\n"
        f"history:\n" + "\n".join(history) + f"\n\nlogcat:\n{lc}\n"
    )
    (OUT_DIR / "latex_complete.txt").write_text(out, encoding="utf-8")
    print(f"  done in {time.monotonic()-t0:.1f}s latex_mem={latex_mem} final_ui={final_texts[:5]}")


def run_s1_s2_n1() -> None:
    print("[R3] s1_warm_timed...")
    stop_all()
    shell(f"am start -W -n {LAUNCHER} >/dev/null")
    time.sleep(3.5)
    # Wait briefly for FTS4 indexing if active
    for _ in range(10):
        txts = ui_texts(dump_ui())
        if any("Indexing" in t or "Updating" in t for t in txts):
            time.sleep(2.5)
        else:
            break
    shell(f"dumpsys gfxinfo {PKG} reset >/dev/null")
    tapped = tap_node(contains="Search Internal Storage", wait_after=0.9) or tap_node(desc="Search", wait_after=0.9)
    t_enter = time.monotonic()
    shell("input text item_00999")
    shell("input keyevent KEYCODE_ENTER")
    s1_elapsed = None
    s1_txts: list[str] = []
    for _ in range(30):
        s1_txts = ui_texts(dump_ui())
        if any(t.startswith("Results (") and t != "Results (0)" for t in s1_txts):
            s1_elapsed = time.monotonic() - t_enter
            break
        time.sleep(0.25)
    s1_gfx = parse_gfx_brief(shell(f"dumpsys gfxinfo {PKG}"))
    s1_mem = parse_mem(PKG)
    (OUT_DIR / "s1_warm_timed.txt").write_text(
        f"tapped={tapped}\ntime_to_results_s={s1_elapsed}\ngfx={s1_gfx}\nmem={s1_mem}\nui={s1_txts[:25]}\n",
        encoding="utf-8",
    )
    print(f"  S1: time={s1_elapsed} gfx={s1_gfx} mem={s1_mem}")

    print("[R3] s2_content_timed (in documents/)...")
    stop_all()
    if open_folder(["PrismPerfCorpus", "documents"]):
        tap_node(desc="Search", wait_after=0.9)
        # Advanced options icon (top-right inside SearchDialog if no content-desc: (980, 173))
        if not tap_node(desc_contains="Advanced", wait_after=0.8) and not tap_node(contains="Advanced", wait_after=0.8):
            shell("input tap 980 173")
            time.sleep(0.8)
        toggled = tap_node(contains="In Content", wait_after=0.7)
        shell("input tap 400 173")  # focus search input box
        time.sleep(0.4)
        shell(f"dumpsys gfxinfo {PKG} reset >/dev/null")
        t_enter = time.monotonic()
        shell("input text Deterministic")
        shell("input keyevent KEYCODE_ENTER")
        s2_elapsed = None
        s2_txts: list[str] = []
        for _ in range(40):
            s2_txts = ui_texts(dump_ui())
            if any(t.startswith("Results (") and t != "Results (0)" for t in s2_txts):
                s2_elapsed = time.monotonic() - t_enter
                break
            time.sleep(0.3)
        # Hide keyboard / scroll to inspect matched filenames
        shell("input keyevent KEYCODE_BACK")
        time.sleep(0.6)
        s2_hits_after = ui_texts(dump_ui())
        s2_gfx = parse_gfx_brief(shell(f"dumpsys gfxinfo {PKG}"))
        s2_mem = parse_mem(PKG)
        (OUT_DIR / "s2_content_timed.txt").write_text(
            f"toggled={toggled}\ntime_to_results_s={s2_elapsed}\ngfx={s2_gfx}\nmem={s2_mem}\n"
            f"ui_at_hit={s2_txts[:30]}\nui_after_hide_kb={s2_hits_after[:35]}\n",
            encoding="utf-8",
        )
        print(f"  S2: toggled={toggled} time={s2_elapsed} gfx={s2_gfx} hits={s2_hits_after[-10:]}")

    print("[R3] n1_active (StorageAnalysisScreen)...")
    stop_all()
    shell(f"am start -W -n {LAUNCHER} >/dev/null")
    time.sleep(2.0)
    if not tap_node(desc_contains="navigation", wait_after=1.0) and not tap_node(desc="Menu", wait_after=1.0):
        shell("input swipe 10 1200 750 1200 300")
        time.sleep(1.0)
    shell(f"dumpsys gfxinfo {PKG} reset >/dev/null")
    t0 = time.monotonic()
    opened = scroll_and_tap("Storage Analysis", max_steps=6, wait_after=0.5)
    n1_elapsed = None
    n1_txts: list[str] = []
    if opened:
        for _ in range(25):
            n1_txts = ui_texts(dump_ui())
            if any("Images" in t or "Videos" in t or "Audio" in t for t in n1_txts) and any("GB" in t or "MB" in t for t in n1_txts):
                n1_elapsed = time.monotonic() - t0
                break
            time.sleep(0.4)
        # Trigger one scroll so gfxinfo records real frame stats too
        shell("input swipe 540 1650 540 900 300")
        time.sleep(0.6)
    n1_gfx = parse_gfx_brief(shell(f"dumpsys gfxinfo {PKG}"))
    n1_mem = parse_mem(PKG)
    (OUT_DIR / "n1_active.txt").write_text(
        f"opened={opened}\ntime_to_categories_s={n1_elapsed}\ngfx={n1_gfx}\nmem={n1_mem}\nui={n1_txts[:25]}\n",
        encoding="utf-8",
    )
    print(f"  N1: opened={opened} time={n1_elapsed} gfx={n1_gfx} mem={n1_mem}")


def run_o1_o2_o3() -> None:
    print("[R3] o1_copy_delete_50mb...")
    stop_all()
    if not open_folder(["PrismPerfCorpus", "archives"]):
        (OUT_DIR / "o1_copy_delete_50mb.txt").write_text("BLOCKED: could not open archives\n")
        return
    # Verify initial listing
    before_ls = shell(f"ls -la {CORPUS_DEV}/archives/")
    lp = long_press_node(contains="large_50mb", wait_after=1.0)
    copied = tap_node(desc="Copy", wait_after=1.0)
    shell(f"dumpsys gfxinfo {PKG} reset >/dev/null")
    pasted = tap_node(desc="Paste", wait_after=1.0) or tap_node(contains="Paste", wait_after=1.0)
    # Conflict dialog -> tap Duplicate
    dup_btn = find_node(dump_ui(), text="Duplicate")
    t0 = time.monotonic()
    if dup_btn:
        shell(f"input tap {dup_btn[0]} {dup_btn[1]}")
    # Poll device filesystem until a second ~50 MB file appears and stabilizes
    dup_name = None
    copy_elapsed = None
    for _ in range(40):
        ls_now = shell(f"ls -l {CORPUS_DEV}/archives/")
        lines_50m = [l for l in ls_now.splitlines() if "5242" in l and "large_50mb" in l]
        if len(lines_50m) >= 2:
            copy_elapsed = time.monotonic() - t0
            for l in lines_50m:
                if l.split()[-1] != "large_50mb.zip":
                    dup_name = l.split()[-1]
            break
        time.sleep(0.25)
    after_copy_ls = shell(f"ls -la {CORPUS_DEV}/archives/")
    copy_gfx = parse_gfx_brief(shell(f"dumpsys gfxinfo {PKG}"))
    copy_mem = parse_mem(PKG)
    mb_s = (50.0 / copy_elapsed) if copy_elapsed and copy_elapsed > 0 else 0.0

    # Delete the duplicate copy in-app
    del_elapsed = None
    after_del_ls = ""
    del_ui: list[str] = []
    if dup_name:
        time.sleep(0.8)
        long_press_node(contains="large_50mb (", wait_after=1.0) or long_press_node(contains=dup_name.replace(".zip", ""), wait_after=1.0)
        tap_node(desc="Delete", wait_after=0.9)
        del_ui = ui_texts(dump_ui())
        t_del = time.monotonic()
        confirmed = tap_node(text="Delete", wait_after=0.4) or tap_node(contains="Move to Recycle", wait_after=0.4) or tap_node(text="Yes", wait_after=0.4) or tap_node(text="OK", wait_after=0.4)
        for _ in range(25):
            if dup_name not in shell(f"ls -1 {CORPUS_DEV}/archives/"):
                del_elapsed = time.monotonic() - t_del
                break
            time.sleep(0.25)
        after_del_ls = shell(f"ls -la {CORPUS_DEV}/archives/")
    o1_out = (
        f"=== O1 Copy/Delete 50 MB ===\n"
        f"long_press={lp} copied={copied} pasted={pasted} dup_btn={dup_btn}\n"
        f"dup_name={dup_name} copy_elapsed_s={copy_elapsed} copy_mb_s={mb_s:.2f}\n"
        f"copy_mem={copy_mem} copy_gfx={copy_gfx}\n"
        f"del_dialog_ui={del_ui[:15]} del_elapsed_s={del_elapsed}\n"
        f"before_ls:\n{before_ls}\nafter_copy_ls:\n{after_copy_ls}\nafter_del_ls:\n{after_del_ls}\n"
    )
    (OUT_DIR / "o1_copy_delete_50mb.txt").write_text(o1_out, encoding="utf-8")
    print(f"  O1 copy={copy_elapsed}s ({mb_s:.2f} MB/s) dup={dup_name} del={del_elapsed}s gfx={copy_gfx}")

    # O2 Extract entries_500.zip
    print("[R3] o2_extract_500...")
    if not open_folder(["PrismPerfCorpus", "archives"]):
        return
    long_press_node(contains="entries_500", wait_after=0.9)
    opt_tap = tap_node(desc="Options", wait_after=0.9)
    opts_ui = ui_texts(dump_ui())
    ext_tap = tap_node(contains="Extract here", wait_after=0.5) or tap_node(contains="Extract", wait_after=0.5)
    t_ext = time.monotonic()
    ext_elapsed = None
    ext_count = 0
    for _ in range(40):
        c_out = shell(f"find {CORPUS_DEV}/archives/ -mindepth 2 -type f 2>/dev/null | wc -l").strip()
        try:
            ext_count = int(c_out)
        except ValueError:
            ext_count = 0
        if ext_count >= 500:
            ext_elapsed = time.monotonic() - t_ext
            break
        time.sleep(0.5)
    ext_mem = parse_mem(PKG)
    ext_ls = shell(f"ls -la {CORPUS_DEV}/archives/")

    # O2 Compress small_100
    print("[R3] o2_compress_100...")
    comp_elapsed = None
    comp_ui: list[str] = []
    comp_ls = ""
    if open_folder(["PrismPerfCorpus", "dirs"]):
        long_press_node(text="small_100", wait_after=0.9)
        tap_node(desc="Options", wait_after=0.9)
        comp_ui = ui_texts(dump_ui())
        comp_tap = tap_node(contains="Compress", wait_after=1.0)
        comp_dlg = ui_texts(dump_ui())
        t_comp = time.monotonic()
        start_c = tap_node(text="Compress", wait_after=0.4) or tap_node(contains="Start", wait_after=0.4) or tap_node(text="Create", wait_after=0.4) or tap_node(text="OK", wait_after=0.4)
        for _ in range(40):
            ls_d = shell(f"ls -la {CORPUS_DEV}/dirs/")
            if ".zip" in ls_d or ".7z" in ls_d:
                comp_elapsed = time.monotonic() - t_comp
                comp_ls = ls_d
                break
            time.sleep(0.4)
        comp_ui = comp_dlg + [f"comp_tap={comp_tap}", f"start_c={start_c}"]
    comp_mem = parse_mem(PKG)

    # O3 Directory Compare probe (select small_100 + small_100_b -> Options / Properties)
    print("[R3] o3_dir_compare...")
    o3_ui: list[str] = []
    o3_res: list[str] = []
    o3_elapsed = None
    if open_folder(["PrismPerfCorpus", "dirs"]):
        long_press_node(text="small_100", wait_after=0.8)
        tap_node(text="small_100_b", wait_after=0.8)
        tap_node(desc="File Properties", wait_after=1.2) or tap_node(desc="Options", wait_after=1.0)
        o3_ui = ui_texts(dump_ui())
        t_cmp = time.monotonic()
        cmp_btn = tap_node(contains="Compare", wait_after=1.5)
        if cmp_btn:
            for _ in range(25):
                o3_res = ui_texts(dump_ui())
                if any("identical" in t.lower() or "modified" in t.lower() or "differ" in t.lower() for t in o3_res):
                    o3_elapsed = time.monotonic() - t_cmp
                    break
                time.sleep(0.5)
    o23_out = (
        f"=== O2 Extract entries_500.zip ===\n"
        f"opt_tap={opt_tap} ext_tap={ext_tap} ext_count={ext_count} ext_elapsed_s={ext_elapsed} mem={ext_mem}\n"
        f"opts_ui={opts_ui[:25]}\next_ls:\n{ext_ls}\n\n"
        f"=== O2 Compress small_100 ===\n"
        f"comp_elapsed_s={comp_elapsed} mem={comp_mem} comp_ui={comp_ui[:25]}\ncomp_ls:\n{comp_ls}\n\n"
        f"=== O3 Directory Compare ===\n"
        f"o3_elapsed_s={o3_elapsed} o3_ui={o3_ui[:30]}\no3_res={o3_res[:30]}\n"
    )
    (OUT_DIR / "o2_o3.txt").write_text(o23_out, encoding="utf-8")
    print(f"  O2 ext={ext_count}/500 in {ext_elapsed}s, comp={comp_elapsed}s; O3={o3_elapsed}s ui={o3_ui[:6]}")


def main() -> int:
    OUT_DIR.mkdir(parents=True, exist_ok=True)
    ensure_awake()
    args = set(sys.argv[1:])
    if "corpus" in args:
        build_corpus()
    if "office_xls" in args:
        run_office_xls()
    if "vlc" in args:
        run_vlc_sustained()
    if "latex" in args:
        run_latex_complete()
    if "s1s2n1" in args:
        run_s1_s2_n1()
    if "o123" in args:
        run_o1_o2_o3()
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
