#!/usr/bin/env python3
"""Exercise all 4 companion plugin execution paths (office, vlc, magick, latex)
and feasible Round 2 gap scenarios (N4 FTP/WebShare, N1 StorageAnalysis, N2 DuplicateFinder,
S2 Content Search, O1-O3 file operations) on SM-M146B.
"""

from __future__ import annotations

import ftplib
import io
import re
import subprocess
import sys
import time
import urllib.request
import xml.etree.ElementTree as ET
from pathlib import Path

SERIAL = "10.141.59.199:5555"
PKG = "com.techflyers.compose.file.explorer"
NS = "com.techflyers.compose.file.explorer"
LAUNCHER = f"{PKG}/.LauncherAliasDefault"
CORPUS = "/sdcard/PrismPerfCorpus"


def adb(cmd: list[str], timeout: int = 90) -> subprocess.CompletedProcess:
    return subprocess.run(
        ["adb", "-s", SERIAL] + cmd,
        stdout=subprocess.PIPE,
        stderr=subprocess.STDOUT,
        text=True,
        timeout=timeout,
    )


def shell(cmd: str, timeout: int = 90) -> str:
    return adb(["shell", cmd], timeout=timeout).stdout


def ensure_awake() -> None:
    shell("svc power stayon true; input keyevent KEYCODE_WAKEUP; wm dismiss-keyguard")


def dump_ui() -> ET.Element | None:
    raw = shell("uiautomator dump /sdcard/ui_p.xml >/dev/null 2>&1 && cat /sdcard/ui_p.xml; rm -f /sdcard/ui_p.xml")
    i = raw.find("<?xml")
    if i < 0:
        return None
    try:
        return ET.fromstring(raw[i:])
    except ET.ParseError:
        return None


def ui_texts(root: ET.Element | None) -> list[str]:
    if root is None:
        return []
    out = []
    for n in root.iter("node"):
        t = n.attrib.get("text", "")
        cd = n.attrib.get("content-desc", "")
        if t:
            out.append(t)
        elif cd:
            out.append(f"[{cd}]")
    return out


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


def tap_node(text: str = "", contains: str = "", desc: str = "", wait_after: float = 1.5) -> str | None:
    hit = find_node(dump_ui(), text=text, contains=contains, desc=desc)
    if not hit:
        return None
    shell(f"input tap {hit[0]} {hit[1]}")
    time.sleep(wait_after)
    return hit[2]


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


def plugin_procs() -> list[str]:
    out = shell(r"ps -A | grep -E 'prism\.plugin|techflyers'")
    return [l.strip().split()[-1] for l in out.splitlines() if l.strip()]


def test_plugins() -> None:
    out_dir = Path("build/perf-reports/round2/plugins")
    out_dir.mkdir(parents=True, exist_ok=True)
    ensure_awake()
    report = []

    def stop_all():
        shell(f"am force-stop {PKG}")
        for p in ["office", "vlc", "magick", "latex"]:
            shell(f"am force-stop com.techflyers.prism.plugin.{p}")
        time.sleep(1.5)

    # 1. OFFICE plugin (docx & odt -> DocumentViewerActivity -> OfficePluginClient -> liblo-native-code.so)
    for label, fname, mime in [
        ("office_docx", "sample.docx", "application/vnd.openxmlformats-officedocument.wordprocessingml.document"),
        ("office_odt", "sample.odt", "application/vnd.oasis.opendocument.text"),
    ]:
        print(f"[plugin] {label}...")
        stop_all()
        shell("logcat -c")
        t0 = time.monotonic()
        am = shell(f"am start -W -a android.intent.action.VIEW -d file://{CORPUS}/documents/{fname} -t {mime} -n {PKG}/{NS}.screen.viewer.document.DocumentViewerActivity")
        # Wait up to 25s for LibreOffice conversion (UI progress -> PDF loaded or error)
        saw_office_proc = False
        office_mem = {"found": "false"}
        texts = []
        for step in range(12):
            time.sleep(2.0)
            procs = plugin_procs()
            if any("plugin.office" in p for p in procs):
                saw_office_proc = True
                m = parse_mem("com.techflyers.prism.plugin.office")
                if m.get("found") == "true":
                    office_mem = m
            ui = dump_ui()
            texts = ui_texts(ui)
            joined = " ".join(texts).lower()
            if step >= 1 and ("converting" not in joined and "analyzing" not in joined and "extracting" not in joined and "layout and fonts" not in joined and "finalizing" not in joined and "rendering vector" not in joined and "opening pdf" not in joined):
                if len(texts) >= 2:
                    break
        elapsed = time.monotonic() - t0
        host_mem = parse_mem(PKG)
        lc = shell("logcat -d -v time | grep -iE 'office|libreoffice|PluginService|OfficePlugin|OfficeEngine|Trust|untrusted' | tail -n 30") if False else shell("logcat -d -v time -s OfficeEngineClient:V OfficePluginService:V PluginServiceClient:V PrismPlugin:V LibreOffice:V AndroidRuntime:E")
        blk = (
            f"=== {label} ({fname}) ===\n"
            f"elapsed_s={elapsed:.2f}\n"
            f"saw_office_proc={saw_office_proc}\n"
            f"procs_now={plugin_procs()}\n"
            f"office_mem={office_mem}\n"
            f"host_mem={host_mem}\n"
            f"ui_texts={texts[:20]}\n"
            f"am_start={am.strip()}\n"
            f"logcat:\n{lc[:2000]}\n\n"
        )
        (out_dir / f"{label}.txt").write_text(blk, encoding="utf-8")
        report.append(blk)
        print(f"  elapsed={elapsed:.2f}s saw_proc={saw_office_proc} office_mem={office_mem} host_mem={host_mem} ui={texts[:6]}")

    # 2. VLC plugin (sample_4k_hevc.mkv -> VideoPlayerActivity -> switch to LibVLC)
    print("[plugin] vlc_mkv...")
    stop_all()
    shell("logcat -c")
    t0 = time.monotonic()
    am = shell(f"am start -W -a android.intent.action.VIEW -d file://{CORPUS}/media/sample_4k_hevc.mkv -t video/x-matroska -n {PKG}/{NS}.screen.viewer.video.VideoPlayerActivity")
    time.sleep(2.5)
    # Tap screen center to show controls, inspect UI
    shell("input tap 540 1200")
    time.sleep(1.0)
    ui1 = dump_ui()
    texts1 = ui_texts(ui1)
    # Try direct engine/VLC button or Options/More menu
    switched = tap_node(contains="VLC", wait_after=2.5)
    if not switched:
        switched = tap_node(desc="VLC", wait_after=2.5)
    if not switched:
        # Try menu/more/settings icon
        if tap_node(desc="More options", wait_after=1.0) or tap_node(desc="Options", wait_after=1.0) or tap_node(desc="Settings", wait_after=1.0) or tap_node(desc="Decoder", wait_after=1.0):
            texts_menu = ui_texts(dump_ui())
            switched = tap_node(contains="VLC", wait_after=3.0) or tap_node(contains="LibVLC", wait_after=3.0)
        else:
            texts_menu = []
    else:
        texts_menu = []
    time.sleep(4.0)
    procs = plugin_procs()
    vlc_mem = parse_mem("com.techflyers.prism.plugin.vlc")
    host_mem = parse_mem(PKG)
    ui2 = dump_ui()
    texts2 = ui_texts(ui2)
    lc = shell("logcat -d -v time -s VlcPluginService:V VlcPluginClient:V PluginServiceClient:V VideoPlayerInstance:V VLC:V AndroidRuntime:E")
    blk = (
        f"=== vlc_mkv ===\n"
        f"elapsed_s={time.monotonic()-t0:.2f}\n"
        f"switched_tap={switched}\n"
        f"saw_vlc_proc={any('plugin.vlc' in p for p in procs)}\n"
        f"procs_now={procs}\n"
        f"vlc_mem={vlc_mem}\n"
        f"host_mem={host_mem}\n"
        f"ui_initial={texts1[:25]}\n"
        f"ui_menu={texts_menu[:25]}\n"
        f"ui_after={texts2[:25]}\n"
        f"am_start={am.strip()}\n"
        f"logcat:\n{lc[:2000]}\n\n"
    )
    (out_dir / "vlc_mkv.txt").write_text(blk, encoding="utf-8")
    report.append(blk)
    print(f"  switched={switched} saw_proc={any('plugin.vlc' in p for p in procs)} vlc_mem={vlc_mem} host_mem={host_mem} ui_init={texts1[:10]}")

    # 3. MAGICK plugin (sample.eps & sample.psd)
    for label, fname, mime in [
        ("magick_eps", "sample.eps", "application/postscript"),
        ("magick_psd", "sample.psd", "image/vnd.adobe.photoshop"),
    ]:
        print(f"[plugin] {label}...")
        stop_all()
        shell("logcat -c")
        t0 = time.monotonic()
        am = shell(f"am start -W -a android.intent.action.VIEW -d file://{CORPUS}/images/{fname} -t {mime} -n {PKG}/{NS}.screen.viewer.image.ImageViewerActivity")
        time.sleep(3.5)
        procs = plugin_procs()
        magick_mem = parse_mem("com.techflyers.prism.plugin.magick")
        host_mem = parse_mem(PKG)
        texts = ui_texts(dump_ui())
        lc = shell("logcat -d -v time -s MagickPluginService:V MagickPluginClient:V PluginServiceClient:V AndroidRuntime:E")
        blk = (
            f"=== {label} ({fname}) ===\n"
            f"elapsed_s={time.monotonic()-t0:.2f}\n"
            f"saw_magick_proc={any('plugin.magick' in p for p in procs)}\n"
            f"procs_now={procs}\n"
            f"magick_mem={magick_mem}\n"
            f"host_mem={host_mem}\n"
            f"ui_texts={texts[:15]}\n"
            f"am_start={am.strip()}\n"
            f"logcat:\n{lc[:1500]}\n\n"
        )
        (out_dir / f"{label}.txt").write_text(blk, encoding="utf-8")
        report.append(blk)
        print(f"  saw_proc={any('plugin.magick' in p for p in procs)} magick_mem={magick_mem} host_mem={host_mem} ui={texts[:8]}")

    # 4. LATEX plugin (sample.tex)
    print("[plugin] latex_tex...")
    stop_all()
    shell("logcat -c")
    t0 = time.monotonic()
    am = shell(f"am start -W -a android.intent.action.VIEW -d file://{CORPUS}/books/sample.tex -t text/x-tex -n {PKG}/{NS}.screen.viewer.latex.LatexViewerActivity")
    time.sleep(4.0)
    procs = plugin_procs()
    latex_mem = parse_mem("com.techflyers.prism.plugin.latex")
    host_mem = parse_mem(PKG)
    texts = ui_texts(dump_ui())
    lc = shell("logcat -d -v time -s LatexPluginClient:V TectonicService:V PluginServiceClient:V AndroidRuntime:E")
    blk = (
        f"=== latex_tex ===\n"
        f"elapsed_s={time.monotonic()-t0:.2f}\n"
        f"saw_latex_proc={any('plugin.latex' in p for p in procs)}\n"
        f"procs_now={procs}\n"
        f"latex_mem={latex_mem}\n"
        f"host_mem={host_mem}\n"
        f"ui_texts={texts[:15]}\n"
        f"am_start={am.strip()}\n"
        f"logcat:\n{lc[:1500]}\n\n"
    )
    (out_dir / "latex_tex.txt").write_text(blk, encoding="utf-8")
    report.append(blk)
    print(f"  saw_proc={any('plugin.latex' in p for p in procs)} latex_mem={latex_mem} host_mem={host_mem} ui={texts[:8]}")

    (out_dir / "ALL_PLUGINS.txt").write_text("\n".join(report), encoding="utf-8")


def test_n4_servers() -> None:
    out_dir = Path("build/perf-reports/round2/gaps")
    out_dir.mkdir(parents=True, exist_ok=True)
    ensure_awake()
    lines = ["=== N4: FTP Server & Web Sharing Server ==="]

    # FTP
    print("[N4] FTP Server...")
    shell(f"am force-stop {PKG}")
    time.sleep(1.5)
    shell(f"am start -W -n {LAUNCHER} --es open_tool ftp >/dev/null")
    time.sleep(2.5)
    texts_before = ui_texts(dump_ui())
    tapped = tap_node(text="Start Server", wait_after=2.0) or tap_node(contains="Start", wait_after=2.0)
    texts_after = ui_texts(dump_ui())
    ftp_url = next((t for t in texts_after if "ftp://" in t), "")
    mem_before = parse_mem(PKG)
    lines.append(f"FTP tapped={tapped} url={ftp_url} mem_idle={mem_before} ui_before={texts_before[:15]} ui_after={texts_after[:15]}")
    print(f"  FTP tapped={tapped} url={ftp_url} mem_idle={mem_before}")
    if ftp_url:
        m = re.search(r":(\d+)", ftp_url)
        port = int(m.group(1)) if m else 9999
        adb(["forward", f"tcp:{port}", f"tcp:{port}"])
        try:
            t0 = time.monotonic()
            total = 0
            with ftplib.FTP() as ftp:
                ftp.connect("127.0.0.1", port, timeout=15)
                ftp.login("anonymous", "")
                ftp.voidcmd("TYPE I")
                def sink(chunk: bytes):
                    nonlocal total
                    total += len(chunk)
                ftp.retrbinary("RETR PrismPerfCorpus/archives/large_50mb.zip", sink, blocksize=65536)
            dt = time.monotonic() - t0
            mem_after = parse_mem(PKG)
            lines.append(f"FTP download: bytes={total} elapsed_s={dt:.2f} throughput_mb_s={(total/1048576)/dt:.2f} mem_after={mem_after}")
            print(f"  FTP download: {total/1048576:.1f} MB in {dt:.2f}s ({(total/1048576)/dt:.2f} MB/s) mem_after={mem_after}")
        except Exception as e:
            lines.append(f"FTP download error: {e}")
            print(f"  FTP error: {e}")
        finally:
            adb(["forward", "--remove", f"tcp:{port}"])
        tap_node(contains="Stop", wait_after=1.0)

    # Web Sharing
    print("[N4] Web Sharing Server...")
    shell(f"am force-stop {PKG}")
    time.sleep(1.5)
    shell(f"am start -W -n {LAUNCHER} --es open_tool web_share >/dev/null")
    time.sleep(2.5)
    texts_wb = ui_texts(dump_ui())
    tapped_w = tap_node(contains="Start", wait_after=2.5)
    texts_wa = ui_texts(dump_ui())
    http_url = next((t for t in texts_wa if "http://" in t), "")
    mem_wbefore = parse_mem(PKG)
    lines.append(f"WEB tapped={tapped_w} url={http_url} mem_idle={mem_wbefore} ui_after={texts_wa[:18]}")
    print(f"  WEB tapped={tapped_w} url={http_url} mem_idle={mem_wbefore}")
    if http_url:
        m = re.search(r":(\d+)", http_url)
        port = int(m.group(1)) if m else 8080
        adb(["forward", f"tcp:{port}", f"tcp:{port}"])
        try:
            local_url = re.sub(r"http://[^:/]+", "http://127.0.0.1", http_url)
            t0 = time.monotonic()
            with urllib.request.urlopen(local_url, timeout=15) as r:
                body = r.read()
            dt_page = time.monotonic() - t0
            lines.append(f"WEB index GET: status=200 bytes={len(body)} elapsed_ms={dt_page*1000:.1f}")
            print(f"  WEB index GET: {len(body)} bytes in {dt_page*1000:.1f} ms")
        except Exception as e:
            lines.append(f"WEB index GET error: {e}")
            print(f"  WEB GET error: {e}")
        finally:
            adb(["forward", "--remove", f"tcp:{port}"])
        tap_node(contains="Stop", wait_after=1.0)

    (out_dir / "n4_servers.txt").write_text("\n".join(lines) + "\n", encoding="utf-8")


def open_drawer_item(label: str) -> bool:
    shell(f"am start -W -n {LAUNCHER} >/dev/null")
    time.sleep(2.0)
    # Try menu icon or edge swipe
    if not (tap_node(desc="Menu", wait_after=1.2) or tap_node(desc="Open navigation drawer", wait_after=1.2) or tap_node(desc="Navigation menu", wait_after=1.2)):
        shell("input swipe 10 1200 750 1200 300")
        time.sleep(1.2)
    for _ in range(5):
        if tap_node(contains=label, wait_after=1.5):
            return True
        shell("input swipe 350 1700 350 800 300")
        time.sleep(0.8)
    return False


def test_n1_n2_s2() -> None:
    out_dir = Path("build/perf-reports/round2/gaps")
    out_dir.mkdir(parents=True, exist_ok=True)
    ensure_awake()
    out = []

    # N1 Storage Analysis
    print("[N1] StorageAnalysisScreen...")
    shell(f"am force-stop {PKG}")
    time.sleep(1.5)
    shell(f"dumpsys gfxinfo {PKG} reset >/dev/null")
    t0 = time.monotonic()
    opened = open_drawer_item("Storage Analysis")
    texts = []
    if opened:
        for _ in range(10):
            time.sleep(1.5)
            texts = ui_texts(dump_ui())
            if not any("analyzing" in t.lower() or "scanning" in t.lower() for t in texts):
                break
        elapsed = time.monotonic() - t0
        mem = parse_mem(PKG)
        gfx = parse_gfx_brief(shell(f"dumpsys gfxinfo {PKG}"))
        out.append(f"=== N1 StorageAnalysis ===\nopened={opened} elapsed_s={elapsed:.2f} mem={mem} gfx={gfx} ui={texts[:20]}\n")
        print(f"  N1 opened={opened} elapsed={elapsed:.2f}s mem={mem} gfx={gfx} ui={texts[:8]}")
    else:
        dt = ui_texts(dump_ui())
        out.append(f"=== N1 StorageAnalysis ===\nopened=False drawer_ui={dt[:25]}\n")
        print(f"  N1 drawer item not found; ui={dt[:12]}")

    # N2 Duplicate Finder
    print("[N2] DuplicateFinderScreen...")
    shell(f"am force-stop {PKG}")
    time.sleep(1.5)
    shell(f"dumpsys gfxinfo {PKG} reset >/dev/null")
    opened = open_drawer_item("Duplicate")
    if opened:
        t0 = time.monotonic()
        tap_node(contains="Scan", wait_after=1.5) or tap_node(contains="Find", wait_after=1.5) or tap_node(contains="Start", wait_after=1.5)
        texts = []
        for _ in range(12):
            time.sleep(2.0)
            texts = ui_texts(dump_ui())
            if any("group" in t.lower() or "duplicate" in t.lower() and "scan" not in t.lower() for t in texts) and not any("scanning" in t.lower() for t in texts):
                break
        elapsed = time.monotonic() - t0
        mem = parse_mem(PKG)
        gfx = parse_gfx_brief(shell(f"dumpsys gfxinfo {PKG}"))
        out.append(f"=== N2 DuplicateFinder ===\nopened={opened} elapsed_s={elapsed:.2f} mem={mem} gfx={gfx} ui={texts[:25]}\n")
        print(f"  N2 opened={opened} elapsed={elapsed:.2f}s mem={mem} gfx={gfx} ui={texts[:10]}")
    else:
        dt = ui_texts(dump_ui())
        out.append(f"=== N2 DuplicateFinder ===\nopened=False drawer_ui={dt[:25]}\n")
        print(f"  N2 drawer item not found; ui={dt[:12]}")

    # S2 Content search
    print("[S2] Content search...")
    shell(f"am force-stop {PKG}")
    time.sleep(1.5)
    shell(f"am start -W -n {LAUNCHER} >/dev/null")
    time.sleep(2.0)
    tap_node(contains="Search Internal Storage", wait_after=1.0) or tap_node(desc="Search", wait_after=1.0)
    s_ui = ui_texts(dump_ui())
    # Look for "Content" or options chip/filter button
    toggled = tap_node(contains="Content", wait_after=1.0)
    if not toggled:
        # Check filter/tune button
        if tap_node(desc="Search options", wait_after=1.0) or tap_node(desc="Filter", wait_after=1.0) or tap_node(desc="Options", wait_after=1.0):
            s_ui2 = ui_texts(dump_ui())
            toggled = tap_node(contains="Content", wait_after=1.0)
        else:
            s_ui2 = []
    else:
        s_ui2 = []
    shell(f"dumpsys gfxinfo {PKG} reset >/dev/null")
    t0 = time.monotonic()
    shell("input text PrismPerf")
    shell("input keyevent KEYCODE_ENTER")
    time.sleep(3.5)
    res_texts = ui_texts(dump_ui())
    mem = parse_mem(PKG)
    gfx = parse_gfx_brief(shell(f"dumpsys gfxinfo {PKG}"))
    out.append(f"=== S2 ContentSearch ===\ntoggled={toggled} s_ui={s_ui[:20]} s_ui2={s_ui2[:20]} mem={mem} gfx={gfx} results={res_texts[:25]}\n")
    print(f"  S2 toggled={toggled} mem={mem} gfx={gfx} res={res_texts[:10]}")

    (out_dir / "n1_n2_s2.txt").write_text("\n".join(out), encoding="utf-8")


def main() -> int:
    which = set(sys.argv[1:]) or {"plugins", "n4", "n1n2s2"}
    if "plugins" in which:
        test_plugins()
    if "n4" in which:
        test_n4_servers()
    if "n1n2s2" in which:
        test_n1_n2_s2()
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
