#!/usr/bin/env bash
# Reproducible screen-awake profiling runner for Prism File Explorer.
# Measures: startup (cold/warm/hot), Perfetto cold trace, viewer VIEW-intent matrix
# (LaunchState, TotalTime/WaitTime, peak PSS/Java/Native/Gfx/EGL/GL, actual elapsed
# duration & real FPS from gfxinfo, SurfaceView overlay warning, remote plugin/service
# processes, verified Back-to-MainActivity teardown with Activities/ViewRootImpl/WebViews/PSS,
# and 5x open/close cycle leak delta both pre-trim and post-trim), plus am send-trim-memory.
set -euo pipefail

SERIAL="${SERIAL:-10.141.59.199:5555}"
PKG="${PKG:-com.techflyers.compose.file.explorer}"
LAUNCHER="${PKG}/.LauncherAliasDefault"
APP_NS="com.techflyers.compose.file.explorer"
CORPUS="/sdcard/PrismPerfCorpus"
OUT_DIR="build/perf-reports/baseline_awake"
COLD_ITERS=7
WARM_ITERS=5
SKIP_PERFETTO=0
SKIP_STARTUP=0
SKIP_VIEWERS=0

while [[ $# -gt 0 ]]; do
  case "$1" in
    --serial) SERIAL="$2"; shift 2 ;;
    --pkg) PKG="$2"; LAUNCHER="${PKG}/.LauncherAliasDefault"; shift 2 ;;
    --out) OUT_DIR="$2"; shift 2 ;;
    --iters) COLD_ITERS="$2"; shift 2 ;;
    --skip-perfetto) SKIP_PERFETTO=1; shift ;;
    --skip-startup) SKIP_STARTUP=1; shift ;;
    --skip-viewers) SKIP_VIEWERS=1; shift ;;
    *) echo "Unknown arg: $1"; exit 1 ;;
  esac
done

ADB=(adb -s "$SERIAL")
mkdir -p "$OUT_DIR/meminfo" "$OUT_DIR/gfxinfo" "$OUT_DIR/traces" "$OUT_DIR/logs"

log() { echo "[$(date +%H:%M:%S)] $*"; }

ensure_awake() {
  "${ADB[@]}" shell 'svc power stayon true; input keyevent KEYCODE_WAKEUP; wm dismiss-keyguard' >/dev/null 2>&1 || true
  local focus
  focus=$("${ADB[@]}" shell dumpsys window | grep -m1 "mCurrentFocus=" || true)
  if [[ "$focus" == *"NotificationShade"* || "$focus" == *"Keyguard"* ]]; then
    "${ADB[@]}" shell 'input keyevent KEYCODE_WAKEUP; wm dismiss-keyguard; input keyevent KEYCODE_MENU; sleep 1' >/dev/null 2>&1 || true
  fi
}

wait_for_focus() {
  local pattern="$1" timeout_s="${2:-4}"
  local deadline=$((SECONDS + timeout_s))
  while [[ $SECONDS -lt $deadline ]]; do
    local focus
    focus=$("${ADB[@]}" shell dumpsys window | grep -m1 "mCurrentFocus=" || true)
    if [[ "$focus" == *"$pattern"* ]]; then
      echo "$focus"
      return 0
    fi
    sleep 0.5
  done
  "${ADB[@]}" shell dumpsys window | grep -m1 "mCurrentFocus=" || true
  return 1
}

close_to_main() {
  local max_backs="${1:-3}"
  local i focus
  for i in $(seq 1 "$max_backs"); do
    focus=$("${ADB[@]}" shell dumpsys window | grep -m1 "mCurrentFocus=" || true)
    if [[ "$focus" == *"MainActivity"* || "$focus" == *"LauncherAlias"* || "$focus" != *"$PKG"* ]]; then
      echo "$focus"
      return 0
    fi
    "${ADB[@]}" shell input keyevent KEYCODE_BACK
    sleep 1
  done
  "${ADB[@]}" shell dumpsys window | grep -m1 "mCurrentFocus=" || true
}

device_env() {
  log "Recording device environment..."
  ensure_awake
  {
    echo "date=$(date -u +%Y-%m-%dT%H:%M:%SZ)"
    echo "serial=$SERIAL"
    echo "pkg=$PKG"
    echo -n "model="; "${ADB[@]}" shell getprop ro.product.model
    echo -n "android="; "${ADB[@]}" shell getprop ro.build.version.release
    echo -n "sdk="; "${ADB[@]}" shell getprop ro.build.version.sdk
    echo -n "abi="; "${ADB[@]}" shell getprop ro.product.cpu.abi
    echo -n "wm_size="; "${ADB[@]}" shell wm size
    echo "--- battery ---"
    "${ADB[@]}" shell dumpsys battery | grep -E "level|temperature|powered|status" | head -n 8
    echo "--- mem ---"
    "${ADB[@]}" shell free -m
    echo "--- df ---"
    "${ADB[@]}" shell df -h /sdcard
  } > "$OUT_DIR/device_env.txt"
}

measure_startup() {
  log "Running startup suite ($COLD_ITERS cold, $WARM_ITERS warm, $WARM_ITERS hot)..."
  : > "$OUT_DIR/startup_cold.txt"
  : > "$OUT_DIR/startup_warm.txt"
  : > "$OUT_DIR/startup_hot.txt"
  : > "$OUT_DIR/logs/cold_breadcrumbs.log"

  for i in $(seq 1 "$COLD_ITERS"); do
    ensure_awake
    "${ADB[@]}" shell am force-stop "$PKG"
    "${ADB[@]}" logcat -c || true
    sleep 2
    echo "=== COLD $i ===" >> "$OUT_DIR/startup_cold.txt"
    "${ADB[@]}" shell am start -W -n "$LAUNCHER" >> "$OUT_DIR/startup_cold.txt" 2>&1
    sleep 3
    echo "=== COLD $i ===" >> "$OUT_DIR/logs/cold_breadcrumbs.log"
    "${ADB[@]}" logcat -d -v time -s PrismExplorer:I AndroidRuntime:E ActivityTaskManager:I | grep -E "PrismExplorer|Displayed|Fully drawn|AndroidRuntime" >> "$OUT_DIR/logs/cold_breadcrumbs.log" || true
    if [[ "$i" -eq 1 ]]; then
      "${ADB[@]}" shell dumpsys meminfo "$PKG" > "$OUT_DIR/meminfo/main_cold_idle.txt"
    fi
  done

  # Warm: attempt to finish MainActivity via double-back (confirmBeforeAppClose),
  # keeping process alive; record INCONCLUSIVE if Activity stays top-most.
  for i in $(seq 1 "$WARM_ITERS"); do
    ensure_awake
    "${ADB[@]}" shell input keyevent KEYCODE_BACK
    sleep 0.5
    "${ADB[@]}" shell input keyevent KEYCODE_BACK
    sleep 1
    echo "=== WARM $i ===" >> "$OUT_DIR/startup_warm.txt"
    local wfocus
    wfocus=$("${ADB[@]}" shell dumpsys window | grep -m1 "mCurrentFocus=" || true)
    if [[ "$wfocus" == *"$PKG"* ]]; then
      echo "INCONCLUSIVE: MainActivity did not exit on 2x BACK ($wfocus)" >> "$OUT_DIR/startup_warm.txt"
    else
      "${ADB[@]}" shell am start -W -n "$LAUNCHER" >> "$OUT_DIR/startup_warm.txt" 2>&1
    fi
    sleep 2
  done

  # Hot: press Home, bring back
  for i in $(seq 1 "$WARM_ITERS"); do
    ensure_awake
    "${ADB[@]}" shell input keyevent KEYCODE_HOME
    sleep 1
    echo "=== HOT $i ===" >> "$OUT_DIR/startup_hot.txt"
    "${ADB[@]}" shell am start -W -n "$LAUNCHER" >> "$OUT_DIR/startup_hot.txt" 2>&1
    sleep 2
  done
}

capture_perfetto_cold() {
  if [[ "$SKIP_PERFETTO" -eq 1 ]]; then
    log "Skipping Perfetto capture (--skip-perfetto)"
    return
  fi
  ensure_awake
  log "Capturing 12s Perfetto trace for cold launch..."
  "${ADB[@]}" shell am force-stop "$PKG"
  sleep 2
  sed 's/duration_ms: 15000/duration_ms: 12000/' scripts/perf/perfetto_config.pbtxt > "$OUT_DIR/traces/cold_config.pbtxt"
  "${ADB[@]}" push "$OUT_DIR/traces/cold_config.pbtxt" /data/local/tmp/prism_perf.pbtxt >/dev/null
  "${ADB[@]}" shell 'rm -f /data/misc/perfetto-traces/prism_cold.perfetto-trace'
  "${ADB[@]}" shell 'perfetto --txt -c /data/local/tmp/prism_perf.pbtxt -o /data/misc/perfetto-traces/prism_cold.perfetto-trace --detach=prismcold'
  sleep 1
  "${ADB[@]}" shell am start -W -n "$LAUNCHER" > "$OUT_DIR/traces/cold_am_start.txt" 2>&1
  sleep 12
  "${ADB[@]}" shell 'perfetto --attach=prismcold --stop' >/dev/null 2>&1 || true
  sleep 1
  "${ADB[@]}" pull /data/misc/perfetto-traces/prism_cold.perfetto-trace "$OUT_DIR/traces/prism_cold.perfetto-trace" || true
  "${ADB[@]}" shell 'rm -f /data/local/tmp/prism_perf.pbtxt /data/misc/perfetto-traces/prism_cold.perfetto-trace'
  log "Perfetto trace saved"
}

parse_pss_val() {
  local file="$1" pat="$2" idx="$3"
  awk -v p="$pat" -v i="$idx" '$0 ~ p {print $i; exit}' "$file" 2>/dev/null || echo ""
}

parse_webviews() {
  local file="$1"
  awk '{for (i=1;i<NF;i++) if ($i=="WebViews:") {print $(i+1); exit}}' "$file" 2>/dev/null || echo ""
}

parse_mtrack_val() {
  local file="$1" label="$2"
  awk -v lbl="$label" '$1==lbl && $2=="mtrack" {print $3; exit}' "$file" 2>/dev/null || echo ""
}

parse_gfx_elapsed_fps() {
  local file="$1" frames="$2"
  python3 - "$file" "$frames" <<'PY'
import re, sys
txt = open(sys.argv[1], errors="replace").read()
frames = int(sys.argv[2] or 0)
up = re.search(r"Uptime:\s*(\d+)", txt)
ss = re.search(r"Stats since:\s*(\d+)", txt)
sv = "true" if "SurfaceView[" in txt else "false"
if up and ss:
    elapsed_ms = max(0.0, int(up.group(1)) - int(ss.group(1)) / 1e6)
    fps = (frames / (elapsed_ms / 1000.0)) if elapsed_ms > 0 else 0.0
    print(f"{elapsed_ms:.0f},{fps:.1f},{sv}")
else:
    print(f",,{sv}")
PY
}

measure_viewers() {
  if [[ "$SKIP_VIEWERS" -eq 1 ]]; then
    log "Skipping viewers (--skip-viewers)"
    return
  fi
  log "Running awake viewer VIEW-intent matrix..."
  local csv="$OUT_DIR/viewers_matrix.csv"
  echo "viewer_id,file,status,launch_state,total_time_ms,wait_time_ms,focus_ok,java_heap_kb,native_heap_kb,graphics_kb,egl_mtrack_kb,gl_mtrack_kb,total_pss_kb,after_close_pss_kb,activities_after,webviews_after,leak_5x_delta_kb,leak_5x_trim_delta_kb,leak_5x_acts,leak_5x_wvs,frames,elapsed_ms,real_fps,surface_view,jank_pct,p50_ms,p90_ms,p95_ms,p99_ms,remote_procs" > "$csv"

  "${ADB[@]}" shell am force-stop "$PKG"
  ensure_awake
  "${ADB[@]}" shell am start -W -n "$LAUNCHER" >/dev/null
  sleep 3

  local specs=(
    "V1_img_12mp|${PKG}/${APP_NS}.screen.viewer.image.ImageViewerActivity|image/jpeg|${CORPUS}/images/photo_12mp.jpg"
    "V1_img_50mp|${PKG}/${APP_NS}.screen.viewer.image.ImageViewerActivity|image/jpeg|${CORPUS}/images/photo_50mp.jpg"
    "V1_img_gif|${PKG}/${APP_NS}.screen.viewer.image.ImageViewerActivity|image/gif|${CORPUS}/images/sample.gif"
    "V1_img_svg|${PKG}/${APP_NS}.screen.viewer.image.ImageViewerActivity|image/svg+xml|${CORPUS}/images/sample.svg"
    "V1_img_avif|${PKG}/${APP_NS}.screen.viewer.image.ImageViewerActivity|image/avif|${CORPUS}/images/sample.avif"
    "V1_img_heic|${PKG}/${APP_NS}.screen.viewer.image.ImageViewerActivity|image/heic|${CORPUS}/images/sample.heic"
    "V1_img_jp2|${PKG}/${APP_NS}.screen.viewer.image.ImageViewerActivity|image/jp2|${CORPUS}/images/sample.jp2"
    "V1_img_psd|${PKG}/${APP_NS}.screen.viewer.image.ImageViewerActivity|image/vnd.adobe.photoshop|${CORPUS}/images/sample.psd"
    "V1_img_eps|${PKG}/${APP_NS}.screen.viewer.image.ImageViewerActivity|application/postscript|${CORPUS}/images/sample.eps"
    "V1_img_tiff|${PKG}/${APP_NS}.screen.viewer.image.ImageViewerActivity|image/tiff|${CORPUS}/images/sample.tiff"
    "V2_pdf_1p|${PKG}/${APP_NS}.screen.viewer.pdf.PdfViewerActivity|application/pdf|${CORPUS}/documents/small_1p.pdf"
    "V2_pdf_200p|${PKG}/${APP_NS}.screen.viewer.pdf.PdfViewerActivity|application/pdf|${CORPUS}/documents/large_200p.pdf"
    "V3_docx|${PKG}/${APP_NS}.screen.viewer.document.DocumentViewerActivity|application/vnd.openxmlformats-officedocument.wordprocessingml.document|${CORPUS}/documents/sample.docx"
    "V3_pptx_30|${PKG}/${APP_NS}.screen.viewer.document.DocumentViewerActivity|application/vnd.openxmlformats-officedocument.presentationml.presentation|${CORPUS}/documents/sample.pptx"
    "V4_csv_100|${PKG}/${APP_NS}.screen.viewer.spreadsheet.SpreadsheetViewerActivity|text/csv|${CORPUS}/spreadsheets/small_100.csv"
    "V4_csv_100k|${PKG}/${APP_NS}.screen.viewer.spreadsheet.SpreadsheetViewerActivity|text/csv|${CORPUS}/spreadsheets/large_100k.csv"
    "V4_xlsx_50k|${PKG}/${APP_NS}.screen.viewer.spreadsheet.SpreadsheetViewerActivity|application/vnd.openxmlformats-officedocument.spreadsheetml.sheet|${CORPUS}/spreadsheets/styled_50k.xlsx"
    "V5_vid_1080p|${PKG}/${APP_NS}.screen.viewer.video.VideoPlayerActivity|video/mp4|${CORPUS}/media/sample_1080p.mp4"
    "V5_vid_4k_hevc|${PKG}/${APP_NS}.screen.viewer.video.VideoPlayerActivity|video/x-matroska|${CORPUS}/media/sample_4k_hevc.mkv"
    "V6_aud_mp3|${PKG}/${APP_NS}.screen.viewer.audio.AudioPlayerActivity|audio/mpeg|${CORPUS}/media/sample.mp3"
    "V6_aud_flac|${PKG}/${APP_NS}.screen.viewer.audio.AudioPlayerActivity|audio/flac|${CORPUS}/media/sample.flac"
    "V7_txt_5kb|${PKG}/${APP_NS}.screen.viewer.text.TextViewerActivity|text/plain|${CORPUS}/books/code_5kb.kt"
    "V7_json_5mb|${PKG}/${APP_NS}.screen.viewer.text.TextViewerActivity|application/json|${CORPUS}/books/data_5mb.json"
    "V7_log_20mb|${PKG}/${APP_NS}.screen.viewer.text.TextViewerActivity|text/plain|${CORPUS}/books/log_20mb.log"
    "V8_md_heavy|${PKG}/${APP_NS}.screen.viewer.markdown.MarkdownViewerActivity|text/markdown|${CORPUS}/books/sample_heavy.md"
    "V9_html|${PKG}/${APP_NS}.screen.viewer.html.HtmlViewerActivity|text/html|${CORPUS}/books/html_site/index.html"
    "V10_epub|${PKG}/${APP_NS}.screen.viewer.epub.EpubViewerActivity|application/epub+zip|${CORPUS}/books/sample.epub"
    "V10_fb2|${PKG}/${APP_NS}.screen.viewer.epub.EpubViewerActivity|application/x-fictionbook+xml|${CORPUS}/books/sample.fb2"
    "V10_odt|${PKG}/${APP_NS}.screen.viewer.epub.EpubViewerActivity|application/vnd.oasis.opendocument.text|${CORPUS}/documents/sample.odt"
    "V10_rtf|${PKG}/${APP_NS}.screen.viewer.epub.EpubViewerActivity|application/rtf|${CORPUS}/documents/sample.rtf"
    "V11_cbz|${PKG}/${APP_NS}.screen.viewer.comic.ComicViewerActivity|application/x-cbz|${CORPUS}/comics/sample.cbz"
    "V11_cb7|${PKG}/${APP_NS}.screen.viewer.comic.ComicViewerActivity|application/x-cb7|${CORPUS}/comics/sample.cb7"
    "V11_cbt|${PKG}/${APP_NS}.screen.viewer.comic.ComicViewerActivity|application/x-cbt|${CORPUS}/comics/sample.cbt"
    "V13_zip_50mb|${PKG}/${APP_NS}.screen.viewer.archive.ArchiveViewerActivity|application/zip|${CORPUS}/archives/large_50mb.zip"
    "V13_zip_10k|${PKG}/${APP_NS}.screen.viewer.archive.ArchiveViewerActivity|application/zip|${CORPUS}/archives/entries_10k.zip"
    "V13_7z|${PKG}/${APP_NS}.screen.viewer.archive.ArchiveViewerActivity|application/x-7z-compressed|${CORPUS}/archives/sample.7z"
    "V13_tzst|${PKG}/${APP_NS}.screen.viewer.archive.ArchiveViewerActivity|application/zstd|${CORPUS}/archives/sample.tar.zst"
    "V14_glb_small|${PKG}/${APP_NS}.screen.viewer.model3d.ModelViewerActivity|model/gltf-binary|${CORPUS}/models/small_mesh.glb"
    "V14_glb_heavy|${PKG}/${APP_NS}.screen.viewer.model3d.ModelViewerActivity|model/gltf-binary|${CORPUS}/models/heavy_mesh.glb"
    "V14_obj|${PKG}/${APP_NS}.screen.viewer.model3d.ModelViewerActivity|model/obj|${CORPUS}/models/sample.obj"
    "V14_stl|${PKG}/${APP_NS}.screen.viewer.model3d.ModelViewerActivity|application/sla|${CORPUS}/models/sample.stl"
    "V14_ply|${PKG}/${APP_NS}.screen.viewer.model3d.ModelViewerActivity|application/octet-stream|${CORPUS}/models/sample.ply"
    "V14_3mf|${PKG}/${APP_NS}.screen.viewer.model3d.ModelViewerActivity|application/vnd.ms-package.3dmanufacturing-3dmodel+xml|${CORPUS}/models/sample.3mf"
    "V15_tex|${PKG}/${APP_NS}.screen.viewer.latex.LatexViewerActivity|text/x-tex|${CORPUS}/books/sample.tex"
  )

  for spec in "${specs[@]}"; do
    IFS='|' read -r vid comp mime fpath <<< "$spec"
    ensure_awake
    log "  Viewer $vid -> $(basename "$fpath")"

    "${ADB[@]}" shell dumpsys gfxinfo "$PKG" reset >/dev/null 2>&1 || true
    "${ADB[@]}" shell dumpsys meminfo "$PKG" > "$OUT_DIR/meminfo/${vid}_before.txt" 2>&1 || true

    local am_out focus_line focus_ok="false"
    am_out=$("${ADB[@]}" shell am start -W -a android.intent.action.VIEW -d "file://${fpath}" -t "$mime" -n "$comp" 2>&1 || true)
    echo "$am_out" > "$OUT_DIR/logs/${vid}_am_start.txt"

    local status launch_state total_ms wait_ms
    status=$(echo "$am_out" | awk '/^Status:/{print $2; exit}')
    launch_state=$(echo "$am_out" | awk '/^LaunchState:/{print $2; exit}')
    total_ms=$(echo "$am_out" | awk '/^TotalTime:/{print $2; exit}')
    wait_ms=$(echo "$am_out" | awk '/^WaitTime:/{print $2; exit}')

    focus_line=$(wait_for_focus "$PKG" 3 || true)
    if [[ "$focus_line" == *"$PKG"* ]]; then
      focus_ok="true"
    fi
    sleep 1.5

    # Swipe interaction
    "${ADB[@]}" shell input swipe 540 1600 540 700 400 || true
    sleep 1
    "${ADB[@]}" shell input swipe 540 700 540 1400 400 || true
    sleep 1

    "${ADB[@]}" shell dumpsys meminfo "$PKG" > "$OUT_DIR/meminfo/${vid}_peak.txt" 2>&1 || true
    "${ADB[@]}" shell dumpsys gfxinfo "$PKG" > "$OUT_DIR/gfxinfo/${vid}.txt" 2>&1 || true
    local rprocs
    rprocs=$("${ADB[@]}" shell ps -A | grep -E "techflyers|pdf\.service" | awk '{print $NF}' | tr '\n' ';' || true)

    local jheap nheap gfx egl_kb gl_kb pss frames jank p50 p90 p95 p99 elapsed_fps elapsed_ms real_fps sv_flag
    jheap=$(parse_pss_val "$OUT_DIR/meminfo/${vid}_peak.txt" "Java Heap:" 3)
    nheap=$(parse_pss_val "$OUT_DIR/meminfo/${vid}_peak.txt" "Native Heap:" 3)
    gfx=$(parse_pss_val "$OUT_DIR/meminfo/${vid}_peak.txt" "Graphics:" 2)
    egl_kb=$(parse_mtrack_val "$OUT_DIR/meminfo/${vid}_peak.txt" "EGL")
    gl_kb=$(parse_mtrack_val "$OUT_DIR/meminfo/${vid}_peak.txt" "GL")
    pss=$(parse_pss_val "$OUT_DIR/meminfo/${vid}_peak.txt" "TOTAL PSS:" 3)

    frames=$(awk '/Total frames rendered:/{print $4; exit}' "$OUT_DIR/gfxinfo/${vid}.txt" 2>/dev/null || echo "0")
    jank=$(awk '/Janky frames:/{gsub(/[()%]/,"",$4); print $4; exit}' "$OUT_DIR/gfxinfo/${vid}.txt" 2>/dev/null || echo "")
    p50=$(awk '/50th percentile:/{gsub(/ms/,"",$3); print $3; exit}' "$OUT_DIR/gfxinfo/${vid}.txt" 2>/dev/null || echo "")
    p90=$(awk '/90th percentile:/{gsub(/ms/,"",$3); print $3; exit}' "$OUT_DIR/gfxinfo/${vid}.txt" 2>/dev/null || echo "")
    p95=$(awk '/95th percentile:/{gsub(/ms/,"",$3); print $3; exit}' "$OUT_DIR/gfxinfo/${vid}.txt" 2>/dev/null || echo "")
    p99=$(awk '/99th percentile:/{gsub(/ms/,"",$3); print $3; exit}' "$OUT_DIR/gfxinfo/${vid}.txt" 2>/dev/null || echo "")
    if [[ "${frames:-0}" -eq 0 ]]; then
      jank=""; p50=""; p90=""; p95=""; p99=""
    fi
    elapsed_fps=$(parse_gfx_elapsed_fps "$OUT_DIR/gfxinfo/${vid}.txt" "${frames:-0}")
    IFS=',' read -r elapsed_ms real_fps sv_flag <<< "$elapsed_fps"

    # Close viewer cleanly back to MainActivity (up to 3 Back presses)
    close_to_main 3 >/dev/null || true
    sleep 3
    "${ADB[@]}" shell dumpsys meminfo "$PKG" > "$OUT_DIR/meminfo/${vid}_after.txt" 2>&1 || true
    local after_pss acts_after wv_after
    after_pss=$(parse_pss_val "$OUT_DIR/meminfo/${vid}_after.txt" "TOTAL PSS:" 3)
    acts_after=$(parse_pss_val "$OUT_DIR/meminfo/${vid}_after.txt" "Activities:" 4)
    wv_after=$(parse_webviews "$OUT_DIR/meminfo/${vid}_after.txt")

    # 5x open/close cycle leak check (1 + 4 more cycles), waiting for focus and closing cleanly to MainActivity
    local leak_delta="" leak_trim_delta="" leak_acts="" leak_wvs=""
    case "$vid" in
      V1_img_50mp|V2_pdf_200p|V3_docx|V4_xlsx_50k|V5_vid_1080p|V6_aud_mp3|V7_json_5mb|V8_md_heavy|V10_epub|V11_cbz|V13_zip_10k|V14_glb_heavy)
        local base_pss="$after_pss"
        local viewer_simple="${comp##*.}"
        for c in 1 2 3 4; do
          ensure_awake
          "${ADB[@]}" shell am start -W -a android.intent.action.VIEW -d "file://${fpath}" -t "$mime" -n "$comp" >/dev/null 2>&1 || true
          wait_for_focus "$viewer_simple" 3 >/dev/null || true
          sleep 1
          close_to_main 3 >/dev/null || true
          sleep 1
        done
        sleep 3
        "${ADB[@]}" shell dumpsys meminfo "$PKG" > "$OUT_DIR/meminfo/${vid}_after5x.txt" 2>&1 || true
        "${ADB[@]}" shell input keyevent KEYCODE_HOME >/dev/null 2>&1 || true
        sleep 4
        "${ADB[@]}" shell am send-trim-memory "$PKG" HIDDEN >> "$OUT_DIR/logs/trim_memory.log" 2>&1 || echo "[warn] trim HIDDEN failed for $vid" >> "$OUT_DIR/logs/trim_memory.log"
        "${ADB[@]}" shell am send-trim-memory "$PKG" BACKGROUND >> "$OUT_DIR/logs/trim_memory.log" 2>&1 || echo "[warn] trim BACKGROUND failed for $vid" >> "$OUT_DIR/logs/trim_memory.log"
        "${ADB[@]}" shell am send-trim-memory "$PKG" MODERATE >> "$OUT_DIR/logs/trim_memory.log" 2>&1 || echo "[warn] trim MODERATE failed for $vid" >> "$OUT_DIR/logs/trim_memory.log"
        "${ADB[@]}" shell am send-trim-memory "$PKG" COMPLETE >> "$OUT_DIR/logs/trim_memory.log" 2>&1 || echo "[warn] trim COMPLETE failed for $vid" >> "$OUT_DIR/logs/trim_memory.log"
        sleep 2
        "${ADB[@]}" shell dumpsys meminfo "$PKG" > "$OUT_DIR/meminfo/${vid}_after5x_trim.txt" 2>&1 || true
        "${ADB[@]}" shell am start -W -n "$LAUNCHER" >/dev/null 2>&1 || true
        sleep 1
        local after5_pss after5_trim_pss
        after5_pss=$(parse_pss_val "$OUT_DIR/meminfo/${vid}_after5x.txt" "TOTAL PSS:" 3)
        after5_trim_pss=$(parse_pss_val "$OUT_DIR/meminfo/${vid}_after5x_trim.txt" "TOTAL PSS:" 3)
        leak_acts=$(parse_pss_val "$OUT_DIR/meminfo/${vid}_after5x_trim.txt" "Activities:" 4)
        leak_wvs=$(parse_webviews "$OUT_DIR/meminfo/${vid}_after5x_trim.txt")
        if [[ -n "$base_pss" && -n "$after5_pss" ]]; then
          leak_delta=$((after5_pss - base_pss))
        fi
        if [[ -n "$base_pss" && -n "$after5_trim_pss" ]]; then
          leak_trim_delta=$((after5_trim_pss - base_pss))
        fi
        ;;
    esac

    echo "$vid,$(basename "$fpath"),${status:-ERR},${launch_state:-},${total_ms:-},${wait_ms:-},$focus_ok,${jheap:-},${nheap:-},${gfx:-},${egl_kb:-},${gl_kb:-},${pss:-},${after_pss:-},${acts_after:-},${wv_after:-},${leak_delta:-},${leak_trim_delta:-},${leak_acts:-},${leak_wvs:-},${frames:-0},${elapsed_ms:-},${real_fps:-},${sv_flag:-false},${jank:-},${p50:-},${p90:-},${p95:-},${p99:-},\"${rprocs}\"" >> "$csv"
  done
}

measure_trim() {
  log "Testing am send-trim-memory reclamation (backgrounded first per Android 15 AMS rules)..."
  : > "$OUT_DIR/logs/trim_memory.log"
  "${ADB[@]}" shell dumpsys meminfo "$PKG" > "$OUT_DIR/meminfo/trim_before.txt" 2>&1 || true
  "${ADB[@]}" shell input keyevent KEYCODE_HOME >/dev/null 2>&1 || true
  sleep 4
  "${ADB[@]}" shell dumpsys meminfo "$PKG" > "$OUT_DIR/meminfo/trim_after_home.txt" 2>&1 || true
  for lvl in HIDDEN BACKGROUND MODERATE COMPLETE; do
    echo "=== send-trim-memory $lvl ===" >> "$OUT_DIR/logs/trim_memory.log"
    if ! "${ADB[@]}" shell am send-trim-memory "$PKG" "$lvl" >> "$OUT_DIR/logs/trim_memory.log" 2>&1; then
      echo "FAILED_LEVEL=$lvl" >> "$OUT_DIR/logs/trim_memory.log"
    fi
    sleep 2
  done
  "${ADB[@]}" shell dumpsys meminfo "$PKG" > "$OUT_DIR/meminfo/trim_after_complete.txt" 2>&1 || true
}

device_env
if [[ "$SKIP_STARTUP" -eq 0 ]]; then
  measure_startup
fi
capture_perfetto_cold
measure_viewers
measure_trim
log "Done! Raw artifacts in $OUT_DIR"
