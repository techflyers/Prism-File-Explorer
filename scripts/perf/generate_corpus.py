#!/usr/bin/env python3
"""Generate a deterministic, compact synthetic profiling corpus for Prism File Explorer.

Uses only Python stdlib plus macOS/Homebrew tools already installed (ffmpeg, sips,
bsdtar, zstd, xz, zip). Output stays compact (~120-200 MB) to respect mid-range
device storage while covering directory scaling, images, documents, spreadsheets,
media, archives, comics, ebooks, markup/source, 3D models, duplicates, and Magika
unknown-extension files.
"""

from __future__ import annotations

import argparse
import io
import json
import math
import os
import shutil
import struct
import subprocess
import sys
import tarfile
import zipfile
from pathlib import Path


def run(cmd: list[str], check: bool = True) -> subprocess.CompletedProcess:
    return subprocess.run(cmd, check=check, stdout=subprocess.PIPE, stderr=subprocess.PIPE, text=True)


def ensure_dir(p: Path) -> Path:
    p.mkdir(parents=True, exist_ok=True)
    return p


def write_png_source(path: Path, width: int = 1024, height: int = 768) -> None:
    """Create a rich, deterministic PNG via ffmpeg testsrc2."""
    run([
        "ffmpeg", "-y", "-hide_banner", "-loglevel", "error",
        "-f", "lavfi", "-i", f"testsrc2=size={width}x{height}:rate=1",
        "-frames:v", "1", str(path),
    ])


def generate_images(root: Path) -> dict[str, Path]:
    img = ensure_dir(root / "images")
    out: dict[str, Path] = {}

    base_png = img / "sample.png"
    write_png_source(base_png, 1280, 960)
    out["png"] = base_png

    # 12 MP & 50 MP JPEG via ffmpeg (fast, deterministic)
    jpg_12 = img / "photo_12mp.jpg"
    run([
        "ffmpeg", "-y", "-hide_banner", "-loglevel", "error",
        "-f", "lavfi", "-i", "testsrc=size=4000x3000:rate=1",
        "-frames:v", "1", "-q:v", "3", str(jpg_12),
    ])
    out["jpg_12mp"] = jpg_12

    jpg_50 = img / "photo_50mp.jpg"
    run([
        "ffmpeg", "-y", "-hide_banner", "-loglevel", "error",
        "-f", "lavfi", "-i", "testsrc=size=8160x6120:rate=1",
        "-frames:v", "1", "-q:v", "5", str(jpg_50),
    ])
    out["jpg_50mp"] = jpg_50

    # Animated GIF (simple fast encode, avoids heavy palettegen memory)
    gif = img / "sample.gif"
    run([
        "ffmpeg", "-y", "-hide_banner", "-loglevel", "error",
        "-f", "lavfi", "-i", "testsrc=size=320x240:rate=8",
        "-t", "2", "-f", "gif", str(gif),
    ])
    out["gif"] = gif

    # Multi-format conversions via macOS sips
    sips_targets = {
        "avif": "sample.avif",
        "heic": "sample.heic",
        "jp2": "sample.jp2",
        "tiff": "sample.tiff",
        "psd": "sample.psd",
        "bmp": "sample.bmp",
        "tga": "sample.tga",
        "exr": "sample.exr",
    }
    for fmt, filename in sips_targets.items():
        dst = img / filename
        res = run(["sips", "-s", "format", fmt, str(base_png), "--out", str(dst)], check=False)
        if res.returncode == 0 and dst.exists() and dst.stat().st_size > 0:
            out[fmt] = dst
        else:
            print(f"[warn] sips failed for {fmt}: {res.stderr.strip()[:120]}")

    # SVG (vector with gradients, filters, paths)
    svg = img / "sample.svg"
    shapes = []
    for i in range(60):
        cx = 50 + (i * 47) % 700
        cy = 50 + (i * 73) % 500
        r = 12 + (i * 11) % 45
        color = f"hsl({(i * 23) % 360}, 72%, 52%)"
        shapes.append(f'<circle cx="{cx}" cy="{cy}" r="{r}" fill="{color}" fill-opacity="0.72" />')
    svg.write_text(
        '<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 800 600" width="800" height="600">\n'
        '<defs><linearGradient id="bg" x1="0" y1="0" x2="1" y2="1">'
        '<stop offset="0%" stop-color="#102542"/><stop offset="100%" stop-color="#f87060"/>'
        '</linearGradient></defs>\n'
        '<rect width="800" height="600" fill="url(#bg)"/>\n'
        + "\n".join(shapes)
        + '\n<text x="40" y="560" font-size="36" fill="white">Prism Perf SVG</text>\n</svg>\n',
        encoding="utf-8",
    )
    out["svg"] = svg

    # EPS (PostScript vector)
    eps = img / "sample.eps"
    eps.write_text(
        "%!PS-Adobe-3.0 EPSF-3.0\n"
        "%%BoundingBox: 0 0 400 300\n"
        "%%Title: Prism Perf EPS\n"
        "newpath 20 20 moveto 380 20 lineto 380 280 lineto 20 280 lineto closepath\n"
        "0.15 0.35 0.72 setrgbcolor fill\n"
        "newpath 200 150 90 0 360 arc 0.95 0.65 0.2 setrgbcolor fill\n"
        "showpage\n%%EOF\n",
        encoding="utf-8",
    )
    out["eps"] = eps
    return out


def build_pdf(path: Path, num_pages: int, jpeg_bytes: bytes | None = None, img_w: int = 0, img_h: int = 0) -> None:
    """Write a valid PDF 1.4 file with optional embedded JPEG image on every page."""
    objs: list[bytes] = []

    def add_obj(body: bytes) -> int:
        objs.append(body)
        return len(objs)

    catalog_id = add_obj(b"")  # placeholder
    pages_id = add_obj(b"")    # placeholder
    font_id = add_obj(b"<< /Type /Font /Subtype /Type1 /BaseFont /Helvetica >>")
    img_id = 0
    if jpeg_bytes:
        img_header = (
            f"<< /Type /XObject /Subtype /Image /Width {img_w} /Height {img_h} "
            f"/ColorSpace /DeviceRGB /BitsPerComponent 8 /Filter /DCTDecode /Length {len(jpeg_bytes)} >>\nstream\n"
        ).encode("ascii")
        img_id = add_obj(img_header + jpeg_bytes + b"\nendstream")

    page_ids: list[int] = []
    for i in range(1, num_pages + 1):
        lines = [
            "BT /F1 18 Tf 48 740 Td (Prism File Explorer Performance PDF) Tj ET",
            f"BT /F1 12 Tf 48 710 Td (Page {i} of {num_pages} - deterministic profiling corpus) Tj ET",
        ]
        for j in range(18):
            y = 670 - j * 16
            lines.append(
                f"BT /F1 10 Tf 48 {y} Td (Line {j + 1}: The quick brown fox jumps over the lazy dog 0123456789.) Tj ET"
            )
        if img_id:
            lines.append("q 300 0 0 225 48 120 cm /Im0 Do Q")
        content = ("\n".join(lines) + "\n").encode("latin1")
        cid = add_obj(f"<< /Length {len(content)} >>\nstream\n".encode("ascii") + content + b"endstream")
        xobj = f" /XObject << /Im0 {img_id} 0 R >>" if img_id else ""
        pid = add_obj(
            (
                f"<< /Type /Page /Parent {pages_id} 0 R /MediaBox [0 0 612 792] "
                f"/Resources << /Font << /F1 {font_id} 0 R >>{xobj} >> /Contents {cid} 0 R >>"
            ).encode("ascii")
        )
        page_ids.append(pid)

    kids = " ".join(f"{pid} 0 R" for pid in page_ids)
    objs[catalog_id - 1] = f"<< /Type /Catalog /Pages {pages_id} 0 R >>".encode("ascii")
    objs[pages_id - 1] = f"<< /Type /Pages /Kids [{kids}] /Count {len(page_ids)} >>".encode("ascii")

    buf = io.BytesIO()
    buf.write(b"%PDF-1.4\n%\xe2\xe3\xcf\xd3\n")
    offsets = [0]
    for idx, body in enumerate(objs, start=1):
        offsets.append(buf.tell())
        buf.write(f"{idx} 0 obj\n".encode("ascii"))
        buf.write(body)
        buf.write(b"\nendobj\n")
    xref_pos = buf.tell()
    buf.write(f"xref\n0 {len(objs) + 1}\n".encode("ascii"))
    buf.write(b"0000000000 65535 f \n")
    for off in offsets[1:]:
        buf.write(f"{off:010d} 00000 n \n".encode("ascii"))
    buf.write(
        f"trailer\n<< /Size {len(objs) + 1} /Root {catalog_id} 0 R >>\nstartxref\n{xref_pos}\n%%EOF\n".encode("ascii")
    )
    path.write_bytes(buf.getvalue())


def build_docx(path: Path, png_bytes: bytes) -> None:
    paras = []
    for i in range(1, 61):
        if i % 10 == 1:
            paras.append(f'<w:p><w:r><w:rPr><w:b/><w:sz w:val="32"/></w:rPr><w:t>Section {i // 10 + 1}: Profiling Benchmarks</w:t></w:r></w:p>')
        paras.append(
            f'<w:p><w:r><w:t>Paragraph {i}: Deterministic Office document payload for DocumentViewer WebView and LibreOffice service profiling.</w:t></w:r></w:p>'
        )
    doc_xml = (
        '<?xml version="1.0" encoding="UTF-8" standalone="yes"?>'
        '<w:document xmlns:w="http://schemas.openxmlformats.org/wordprocessingml/2006/main" '
        'xmlns:r="http://schemas.openxmlformats.org/officeDocument/2006/relationships" '
        'xmlns:wp="http://schemas.openxmlformats.org/drawingml/2006/wordprocessingDrawing" '
        'xmlns:a="http://schemas.openxmlformats.org/drawingml/2006/main" '
        'xmlns:pic="http://schemas.openxmlformats.org/drawingml/2006/picture">'
        '<w:body>' + "".join(paras) +
        '<w:p><w:r><w:drawing><wp:inline><wp:extent cx="3657600" cy="2743200"/>'
        '<wp:docPr id="1" name="Sample"/><a:graphic><a:graphicData uri="http://schemas.openxmlformats.org/drawingml/2006/picture">'
        '<pic:pic><pic:nvPicPr><pic:cNvPr id="0" name="img.png"/><pic:cNvPicPr/></pic:nvPicPr>'
        '<pic:blipFill><a:blip r:embed="rIdImg"/><a:stretch><a:fillRect/></a:stretch></pic:blipFill>'
        '<pic:spPr><a:xfrm><a:off x="0" y="0"/><a:ext cx="3657600" cy="2743200"/></a:xfrm>'
        '<a:prstGeom prst="rect"><a:avLst/></a:prstGeom></pic:spPr></pic:pic>'
        '</a:graphicData></a:graphic></wp:inline></w:drawing></w:r></w:p>'
        '<w:sectPr/></w:body></w:document>'
    )
    with zipfile.ZipFile(path, "w", compression=zipfile.ZIP_DEFLATED) as zf:
        zf.writestr("[Content_Types].xml",
            '<?xml version="1.0" encoding="UTF-8" standalone="yes"?>'
            '<Types xmlns="http://schemas.openxmlformats.org/package/2006/content-types">'
            '<Default Extension="rels" ContentType="application/vnd.openxmlformats-package.relationships+xml"/>'
            '<Default Extension="xml" ContentType="application/xml"/>'
            '<Default Extension="png" ContentType="image/png"/>'
            '<Override PartName="/word/document.xml" ContentType="application/vnd.openxmlformats-officedocument.wordprocessingml.document.main+xml"/>'
            '<Override PartName="/word/styles.xml" ContentType="application/vnd.openxmlformats-officedocument.wordprocessingml.styles+xml"/>'
            '</Types>')
        zf.writestr("_rels/.rels",
            '<?xml version="1.0" encoding="UTF-8" standalone="yes"?>'
            '<Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">'
            '<Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/officeDocument" Target="word/document.xml"/>'
            '</Relationships>')
        zf.writestr("word/_rels/document.xml.rels",
            '<?xml version="1.0" encoding="UTF-8" standalone="yes"?>'
            '<Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">'
            '<Relationship Id="rIdStyles" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/styles" Target="styles.xml"/>'
            '<Relationship Id="rIdImg" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/image" Target="media/image1.png"/>'
            '</Relationships>')
        zf.writestr("word/styles.xml",
            '<?xml version="1.0" encoding="UTF-8" standalone="yes"?>'
            '<w:styles xmlns:w="http://schemas.openxmlformats.org/wordprocessingml/2006/main"/>')
        zf.writestr("word/document.xml", doc_xml)
        zf.writestr("word/media/image1.png", png_bytes)


def build_pptx(path: Path, slides: int = 30) -> None:
    slide_rels = []
    content_overrides = [
        '<Override PartName="/ppt/presentation.xml" ContentType="application/vnd.openxmlformats-officedocument.presentationml.presentation.main+xml"/>',
        '<Override PartName="/ppt/slideMasters/slideMaster1.xml" ContentType="application/vnd.openxmlformats-officedocument.presentationml.slideMaster+xml"/>',
        '<Override PartName="/ppt/slideLayouts/slideLayout1.xml" ContentType="application/vnd.openxmlformats-officedocument.presentationml.slideLayout+xml"/>',
    ]
    sld_ids = []
    with zipfile.ZipFile(path, "w", compression=zipfile.ZIP_DEFLATED) as zf:
        for i in range(1, slides + 1):
            rid = f"rIdS{i}"
            slide_rels.append(
                f'<Relationship Id="{rid}" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/slide" Target="slides/slide{i}.xml"/>'
            )
            sld_ids.append(f'<p:sldId id="{255 + i}" r:id="{rid}"/>')
            content_overrides.append(
                f'<Override PartName="/ppt/slides/slide{i}.xml" ContentType="application/vnd.openxmlformats-officedocument.presentationml.slide+xml"/>'
            )
            zf.writestr(f"ppt/slides/slide{i}.xml",
                '<?xml version="1.0" encoding="UTF-8" standalone="yes"?>'
                '<p:sld xmlns:p="http://schemas.openxmlformats.org/presentationml/2006/main" '
                'xmlns:a="http://schemas.openxmlformats.org/drawingml/2006/main">'
                '<p:cSld><p:spTree><p:nvGrpSpPr><p:cNvPr id="1" name=""/><p:cNvGrpSpPr/><p:nvPr/></p:nvGrpSpPr>'
                '<p:grpSpPr/><p:sp><p:nvSpPr><p:cNvPr id="2" name="Title"/><p:cNvSpPr/><p:nvPr/></p:nvSpPr>'
                '<p:spPr><a:xfrm><a:off x="457200" y="457200"/><a:ext cx="8229600" cy="1371600"/></a:xfrm>'
                '<a:prstGeom prst="rect"><a:avLst/></a:prstGeom></p:spPr>'
                f'<p:txBody><a:bodyPr/><a:lstStyle/><a:p><a:r><a:t>Prism Perf Slide {i} / {slides}</a:t></a:r></a:p>'
                f'<a:p><a:r><a:t>Deterministic benchmark body text for slide {i}.</a:t></a:r></a:p></p:txBody></p:sp>'
                '</p:spTree></p:cSld></p:sld>')
            zf.writestr(f"ppt/slides/_rels/slide{i}.xml.rels",
                '<?xml version="1.0" encoding="UTF-8" standalone="yes"?>'
                '<Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">'
                '<Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/slideLayout" Target="../slideLayouts/slideLayout1.xml"/>'
                '</Relationships>')

        zf.writestr("[Content_Types].xml",
            '<?xml version="1.0" encoding="UTF-8" standalone="yes"?>'
            '<Types xmlns="http://schemas.openxmlformats.org/package/2006/content-types">'
            '<Default Extension="rels" ContentType="application/vnd.openxmlformats-package.relationships+xml"/>'
            '<Default Extension="xml" ContentType="application/xml"/>'
            + "".join(content_overrides) + '</Types>')
        zf.writestr("_rels/.rels",
            '<?xml version="1.0" encoding="UTF-8" standalone="yes"?>'
            '<Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">'
            '<Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/officeDocument" Target="ppt/presentation.xml"/>'
            '</Relationships>')
        zf.writestr("ppt/presentation.xml",
            '<?xml version="1.0" encoding="UTF-8" standalone="yes"?>'
            '<p:presentation xmlns:p="http://schemas.openxmlformats.org/presentationml/2006/main" '
            'xmlns:r="http://schemas.openxmlformats.org/officeDocument/2006/relationships">'
            '<p:sldMasterIdLst><p:sldMasterId id="2147483648" r:id="rIdMaster"/></p:sldMasterIdLst>'
            f'<p:sldIdLst>{"".join(sld_ids)}</p:sldIdLst>'
            '<p:sldSz cx="9144000" cy="6858000" type="screen4x3"/>'
            '<p:notesSz cx="6858000" cy="9144000"/></p:presentation>')
        zf.writestr("ppt/_rels/presentation.xml.rels",
            '<?xml version="1.0" encoding="UTF-8" standalone="yes"?>'
            '<Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">'
            '<Relationship Id="rIdMaster" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/slideMaster" Target="slideMasters/slideMaster1.xml"/>'
            + "".join(slide_rels) + '</Relationships>')
        zf.writestr("ppt/slideMasters/slideMaster1.xml",
            '<?xml version="1.0" encoding="UTF-8" standalone="yes"?>'
            '<p:sldMaster xmlns:p="http://schemas.openxmlformats.org/presentationml/2006/main" '
            'xmlns:r="http://schemas.openxmlformats.org/officeDocument/2006/relationships">'
            '<p:cSld><p:spTree><p:nvGrpSpPr><p:cNvPr id="1" name=""/><p:cNvGrpSpPr/><p:nvPr/></p:nvGrpSpPr><p:grpSpPr/></p:spTree></p:cSld>'
            '<p:sldLayoutIdLst><p:sldLayoutId id="2147483649" r:id="rId1"/></p:sldLayoutIdLst></p:sldMaster>')
        zf.writestr("ppt/slideMasters/_rels/slideMaster1.xml.rels",
            '<?xml version="1.0" encoding="UTF-8" standalone="yes"?>'
            '<Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">'
            '<Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/slideLayout" Target="../slideLayouts/slideLayout1.xml"/>'
            '</Relationships>')
        zf.writestr("ppt/slideLayouts/slideLayout1.xml",
            '<?xml version="1.0" encoding="UTF-8" standalone="yes"?>'
            '<p:sldLayout xmlns:p="http://schemas.openxmlformats.org/presentationml/2006/main" type="blank">'
            '<p:cSld><p:spTree><p:nvGrpSpPr><p:cNvPr id="1" name=""/><p:cNvGrpSpPr/><p:nvPr/></p:nvGrpSpPr><p:grpSpPr/></p:spTree></p:cSld>'
            '</p:sldLayout>')
        zf.writestr("ppt/slideLayouts/_rels/slideLayout1.xml.rels",
            '<?xml version="1.0" encoding="UTF-8" standalone="yes"?>'
            '<Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">'
            '<Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/slideMaster" Target="../slideMasters/slideMaster1.xml"/>'
            '</Relationships>')


def build_xlsx(path: Path, rows: int = 5000, cols: int = 10) -> None:
    """50,000 cells (5,000 x 10) styled multi-sheet OOXML spreadsheet with formulas."""
    col_letters = [chr(ord("A") + c) for c in range(cols)]
    sheet_rows = ['<row r="1">' + "".join(
        f'<c r="{col_letters[c]}1" t="inlineStr" s="1"><is><t>Col_{c + 1}</t></is></c>' for c in range(cols)
    ) + '</row>']
    for r in range(2, rows + 1):
        cells = []
        for c in range(cols):
            ref = f"{col_letters[c]}{r}"
            if c == cols - 1:
                cells.append(f'<c r="{ref}" s="2"><f>SUM(A{r}:I{r})</f><v>{(r * 9) + 36}</v></c>')
            else:
                cells.append(f'<c r="{ref}"><v>{r + c}</v></c>')
        sheet_rows.append(f'<row r="{r}">{"".join(cells)}</row>')
    sheet1 = (
        '<?xml version="1.0" encoding="UTF-8" standalone="yes"?>'
        '<worksheet xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main">'
        f'<sheetData>{"".join(sheet_rows)}</sheetData></worksheet>'
    )
    sheet2 = (
        '<?xml version="1.0" encoding="UTF-8" standalone="yes"?>'
        '<worksheet xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main">'
        '<sheetData><row r="1"><c r="A1" t="inlineStr"><is><t>Summary</t></is></c>'
        f'<c r="B1"><f>SUM(Data!J2:J{rows})</f><v>0</v></c></row></sheetData></worksheet>'
    )
    styles = (
        '<?xml version="1.0" encoding="UTF-8" standalone="yes"?>'
        '<styleSheet xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main">'
        '<fonts count="2"><font><sz val="11"/><name val="Calibri"/></font>'
        '<font><b/><sz val="11"/><color rgb="FFFFFFFF"/><name val="Calibri"/></font></fonts>'
        '<fills count="3"><fill><patternFill patternType="none"/></fill>'
        '<fill><patternFill patternType="gray125"/></fill>'
        '<fill><patternFill patternType="solid"><fgColor rgb="FF1F4E79"/></patternFill></fill></fills>'
        '<borders count="1"><border><left/><right/><top/><bottom/><diagonal/></border></borders>'
        '<cellStyleXfs count="1"><xf numFmtId="0" fontId="0" fillId="0" borderId="0"/></cellStyleXfs>'
        '<cellXfs count="3">'
        '<xf numFmtId="0" fontId="0" fillId="0" borderId="0" xfId="0"/>'
        '<xf numFmtId="0" fontId="1" fillId="2" borderId="0" xfId="0" applyFont="1" applyFill="1"/>'
        '<xf numFmtId="2" fontId="0" fillId="0" borderId="0" xfId="0" applyNumberFormat="1"/>'
        '</cellXfs></styleSheet>'
    )
    with zipfile.ZipFile(path, "w", compression=zipfile.ZIP_DEFLATED) as zf:
        zf.writestr("[Content_Types].xml",
            '<?xml version="1.0" encoding="UTF-8" standalone="yes"?>'
            '<Types xmlns="http://schemas.openxmlformats.org/package/2006/content-types">'
            '<Default Extension="rels" ContentType="application/vnd.openxmlformats-package.relationships+xml"/>'
            '<Default Extension="xml" ContentType="application/xml"/>'
            '<Override PartName="/xl/workbook.xml" ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.sheet.main+xml"/>'
            '<Override PartName="/xl/styles.xml" ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.styles+xml"/>'
            '<Override PartName="/xl/worksheets/sheet1.xml" ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.worksheet+xml"/>'
            '<Override PartName="/xl/worksheets/sheet2.xml" ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.worksheet+xml"/>'
            '</Types>')
        zf.writestr("_rels/.rels",
            '<?xml version="1.0" encoding="UTF-8" standalone="yes"?>'
            '<Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">'
            '<Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/officeDocument" Target="xl/workbook.xml"/>'
            '</Relationships>')
        zf.writestr("xl/workbook.xml",
            '<?xml version="1.0" encoding="UTF-8" standalone="yes"?>'
            '<workbook xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main" '
            'xmlns:r="http://schemas.openxmlformats.org/officeDocument/2006/relationships">'
            '<sheets><sheet name="Data" sheetId="1" r:id="rId1"/>'
            '<sheet name="Summary" sheetId="2" r:id="rId2"/></sheets></workbook>')
        zf.writestr("xl/_rels/workbook.xml.rels",
            '<?xml version="1.0" encoding="UTF-8" standalone="yes"?>'
            '<Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">'
            '<Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/worksheet" Target="worksheets/sheet1.xml"/>'
            '<Relationship Id="rId2" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/worksheet" Target="worksheets/sheet2.xml"/>'
            '<Relationship Id="rId3" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/styles" Target="styles.xml"/>'
            '</Relationships>')
        zf.writestr("xl/styles.xml", styles)
        zf.writestr("xl/worksheets/sheet1.xml", sheet1)
        zf.writestr("xl/worksheets/sheet2.xml", sheet2)


def build_odt(path: Path) -> None:
    paras = "".join(f"<text:p>ODT Paragraph {i}: Prism ebook/document parser benchmark payload.</text:p>" for i in range(1, 51))
    with zipfile.ZipFile(path, "w") as zf:
        zf.writestr("mimetype", "application/vnd.oasis.opendocument.text", compress_type=zipfile.ZIP_STORED)
        zf.writestr("META-INF/manifest.xml",
            '<?xml version="1.0" encoding="UTF-8"?>'
            '<manifest:manifest xmlns:manifest="urn:oasis:names:tc:opendocument:xmlns:manifest:1.0">'
            '<manifest:file-entry manifest:full-path="/" manifest:media-type="application/vnd.oasis.opendocument.text"/>'
            '<manifest:file-entry manifest:full-path="content.xml" manifest:media-type="text/xml"/>'
            '</manifest:manifest>')
        zf.writestr("content.xml",
            '<?xml version="1.0" encoding="UTF-8"?>'
            '<office:document-content xmlns:office="urn:oasis:names:tc:opendocument:xmlns:office:1.0" '
            'xmlns:text="urn:oasis:names:tc:opendocument:xmlns:text:1.0">'
            f'<office:body><office:text>{paras}</office:text></office:body></office:document-content>')


def generate_documents_and_spreadsheets(root: Path, images: dict[str, Path]) -> dict[str, Path]:
    docs = ensure_dir(root / "documents")
    sheets = ensure_dir(root / "spreadsheets")
    out: dict[str, Path] = {}

    small_jpg = docs / "_embed.jpg"
    run([
        "ffmpeg", "-y", "-hide_banner", "-loglevel", "error",
        "-i", str(images["png"]), "-vf", "scale=480:360", "-q:v", "6", str(small_jpg),
    ])
    jpeg_bytes = small_jpg.read_bytes()
    small_jpg.unlink()

    p1 = docs / "small_1p.pdf"
    build_pdf(p1, 1)
    out["pdf_1p"] = p1

    p200 = docs / "large_200p.pdf"
    build_pdf(p200, 200, jpeg_bytes=jpeg_bytes, img_w=480, img_h=360)
    out["pdf_200p"] = p200

    docx = docs / "sample.docx"
    build_docx(docx, images["png"].read_bytes())
    out["docx"] = docx

    pptx = docs / "sample.pptx"
    build_pptx(pptx, slides=30)
    out["pptx"] = pptx

    odt = docs / "sample.odt"
    build_odt(odt)
    out["odt"] = odt

    rtf = docs / "sample.rtf"
    rtf_lines = [r"{\rtf1\ansi\deff0 {\fonttbl{\f0 Helvetica;}}\fs24 "]
    for i in range(1, 101):
        rtf_lines.append(rf"\b Heading {i}\b0\line Prism RTF parser profiling paragraph {i}.\par ")
    rtf_lines.append("}")
    rtf.write_text("".join(rtf_lines), encoding="ascii")
    out["rtf"] = rtf

    csv_small = sheets / "small_100.csv"
    with csv_small.open("w", encoding="utf-8") as f:
        f.write("id,name,category,value,score\n")
        for i in range(1, 101):
            f.write(f"{i},item_{i},cat_{i % 5},{i * 3.14:.2f},{(i * 17) % 100}\n")
    out["csv_100"] = csv_small

    csv_big = sheets / "large_100k.csv"
    with csv_big.open("w", encoding="utf-8") as f:
        f.write("id,name,category,value,score,status\n")
        for i in range(1, 100001):
            f.write(f"{i},row_{i},cat_{i % 8},{i * 1.25:.2f},{(i * 31) % 100},ok\n")
    out["csv_100k"] = csv_big

    xlsx = sheets / "styled_50k.xlsx"
    build_xlsx(xlsx, rows=5000, cols=10)
    out["xlsx_50k"] = xlsx
    return out


def generate_media(root: Path, images: dict[str, Path]) -> dict[str, Path]:
    media = ensure_dir(root / "media")
    out: dict[str, Path] = {}

    cover = media / "_cover.jpg"
    run(["ffmpeg", "-y", "-hide_banner", "-loglevel", "error", "-i", str(images["png"]), "-vf", "scale=512:512", "-q:v", "4", str(cover)])

    mp3 = media / "sample.mp3"
    run([
        "ffmpeg", "-y", "-hide_banner", "-loglevel", "error",
        "-f", "lavfi", "-i", "sine=frequency=440:duration=12",
        "-i", str(cover),
        "-map", "0:a", "-map", "1:v",
        "-c:a", "libmp3lame", "-b:a", "192k", "-c:v", "mjpeg",
        "-id3v2_version", "3", "-metadata", "title=Prism Perf Track",
        "-metadata", "artist=Prism Benchmark", "-metadata:s:v", "comment=Cover (front)",
        str(mp3),
    ])
    out["mp3"] = mp3

    flac = media / "sample.flac"
    run([
        "ffmpeg", "-y", "-hide_banner", "-loglevel", "error",
        "-f", "lavfi", "-i", "sine=frequency=523.25:duration=10",
        "-c:a", "flac", "-metadata", "title=Prism FLAC Test",
        str(flac),
    ])
    out["flac"] = flac
    cover.unlink()

    mp4 = media / "sample_1080p.mp4"
    run([
        "ffmpeg", "-y", "-hide_banner", "-loglevel", "error",
        "-f", "lavfi", "-i", "testsrc=size=1920x1080:rate=30",
        "-f", "lavfi", "-i", "sine=frequency=440:duration=4",
        "-t", "4", "-c:v", "libx264", "-preset", "ultrafast", "-pix_fmt", "yuv420p",
        "-c:a", "aac", "-shortest", str(mp4),
    ])
    out["mp4_1080p"] = mp4

    mkv = media / "sample_4k_hevc.mkv"
    run([
        "ffmpeg", "-y", "-hide_banner", "-loglevel", "error",
        "-f", "lavfi", "-i", "testsrc=size=3840x2160:rate=24",
        "-f", "lavfi", "-i", "sine=frequency=330:duration=2",
        "-t", "2", "-c:v", "libx265", "-preset", "ultrafast", "-pix_fmt", "yuv420p",
        "-c:a", "aac", "-shortest", str(mkv),
    ])
    out["mkv_4k_hevc"] = mkv
    return out


def generate_archives_and_comics(root: Path, images: dict[str, Path]) -> dict[str, Path]:
    arc = ensure_dir(root / "archives")
    comics = ensure_dir(root / "comics")
    out: dict[str, Path] = {}

    # 50 MB zip (stored pseudo-random pattern? keep compressible mixed payload for realistic speed)
    zip_50 = arc / "large_50mb.zip"
    chunk = (b"PRISM_PERF_ARCHIVE_BLOCK_" * 4096)[:65536]
    with zipfile.ZipFile(zip_50, "w", compression=zipfile.ZIP_STORED) as zf:
        for i in range(800):
            zf.writestr(f"blob_{i:04d}.bin", chunk)
    out["zip_50mb"] = zip_50

    # 10k-entry zip
    zip_10k = arc / "entries_10k.zip"
    with zipfile.ZipFile(zip_10k, "w", compression=zipfile.ZIP_DEFLATED) as zf:
        for i in range(10000):
            zf.writestr(f"dir_{i % 50:02d}/file_{i:05d}.txt", f"entry {i}\n")
    out["zip_10k"] = zip_10k

    # Passworded zip
    tmp_pw = arc / "_pw_payload.txt"
    tmp_pw.write_text("Prism passworded archive test payload.\n" * 50, encoding="utf-8")
    pw_zip = arc / "passworded.zip"
    if pw_zip.exists():
        pw_zip.unlink()
    run(["zip", "-q", "-j", "-P", "test123", str(pw_zip), str(tmp_pw)])
    tmp_pw.unlink()
    out["zip_pw"] = pw_zip

    # 7z, tar.zst, tar.xz
    stage = ensure_dir(arc / "_stage")
    for i in range(10):
        (stage / f"data_{i}.txt").write_text(f"Archive benchmark content {i}\n" * 500, encoding="utf-8")
    s7z = arc / "sample.7z"
    run(["tar", "--format", "7zip", "-cf", str(s7z), "-C", str(stage), "."])
    out["7z"] = s7z

    raw_tar = arc / "_sample.tar"
    run(["tar", "-cf", str(raw_tar), "-C", str(stage), "."])
    tzst = arc / "sample.tar.zst"
    run(["zstd", "-f", "-q", str(raw_tar), "-o", str(tzst)])
    out["tar_zst"] = tzst
    txz = arc / "sample.tar.xz"
    run(["xz", "-f", "-k", "-q", str(raw_tar)])
    Path(str(raw_tar) + ".xz").rename(txz)
    raw_tar.unlink()
    out["tar_xz"] = txz
    shutil.rmtree(stage)

    # Comic pages (20 distinct small JPEGs)
    pages_dir = ensure_dir(comics / "_pages")
    page_files: list[Path] = []
    base_jpg = pages_dir / "_base.jpg"
    run(["ffmpeg", "-y", "-hide_banner", "-loglevel", "error", "-i", str(images["png"]), "-vf", "scale=720:1080", "-q:v", "5", str(base_jpg)])
    base_bytes = base_jpg.read_bytes()
    base_jpg.unlink()
    for i in range(1, 21):
        pf = pages_dir / f"page_{i:03d}.jpg"
        pf.write_bytes(base_bytes)
        page_files.append(pf)

    cbz = comics / "sample.cbz"
    with zipfile.ZipFile(cbz, "w", compression=zipfile.ZIP_STORED) as zf:
        for pf in page_files:
            zf.write(pf, arcname=pf.name)
    out["cbz"] = cbz

    cbt = comics / "sample.cbt"
    with tarfile.open(cbt, "w") as tf:
        for pf in page_files:
            tf.add(pf, arcname=pf.name)
    out["cbt"] = cbt

    cb7 = comics / "sample.cb7"
    run(["tar", "--format", "7zip", "-cf", str(cb7), "-C", str(pages_dir), "."])
    out["cb7"] = cb7
    shutil.rmtree(pages_dir)
    return out


def generate_books_and_markup(root: Path, images: dict[str, Path]) -> dict[str, Path]:
    books = ensure_dir(root / "books")
    out: dict[str, Path] = {}

    # EPUB
    epub = books / "sample.epub"
    img_bytes = images["png"].read_bytes()
    with zipfile.ZipFile(epub, "w") as zf:
        zf.writestr("mimetype", "application/epub+zip", compress_type=zipfile.ZIP_STORED)
        zf.writestr("META-INF/container.xml",
            '<?xml version="1.0"?><container version="1.0" xmlns="urn:oasis:names:tc:opendocument:xmlns:container">'
            '<rootfiles><rootfile full-path="OEBPS/content.opf" media-type="application/oebps-package+xml"/></rootfiles></container>')
        manifest = ['<item id="img1" href="cover.png" media-type="image/png"/>']
        spine = []
        for i in range(1, 6):
            manifest.append(f'<item id="ch{i}" href="ch{i}.xhtml" media-type="application/xhtml+xml"/>')
            spine.append(f'<itemref idref="ch{i}"/>')
            body = "".join(f"<p>Chapter {i}, paragraph {p}: Prism EPUB streaming benchmark text.</p>" for p in range(1, 40))
            img_tag = '<p><img src="cover.png" alt="cover"/></p>' if i == 1 else ""
            zf.writestr(f"OEBPS/ch{i}.xhtml",
                f'<?xml version="1.0" encoding="utf-8"?><html xmlns="http://www.w3.org/1999/xhtml">'
                f'<head><title>Chapter {i}</title></head><body><h1>Chapter {i}</h1>{img_tag}{body}</body></html>')
        zf.writestr("OEBPS/cover.png", img_bytes)
        zf.writestr("OEBPS/content.opf",
            '<?xml version="1.0" encoding="utf-8"?>'
            '<package xmlns="http://www.idpf.org/2007/opf" version="2.0" unique-identifier="uid">'
            '<metadata xmlns:dc="http://purl.org/dc/elements/1.1/">'
            '<dc:title>Prism Perf EPUB</dc:title><dc:creator>Benchmark</dc:creator>'
            '<dc:language>en</dc:language><dc:identifier id="uid">prism-perf-1</dc:identifier></metadata>'
            f'<manifest>{"".join(manifest)}</manifest><spine>{"".join(spine)}</spine></package>')
    out["epub"] = epub

    # FB2
    fb2 = books / "sample.fb2"
    fb2_paras = "".join(f"<p>FB2 paragraph {i}: deterministic parser payload.</p>" for i in range(1, 150))
    fb2.write_text(
        '<?xml version="1.0" encoding="utf-8"?>'
        '<FictionBook xmlns="http://www.gribuser.ru/xml/fictionbook/2.0">'
        '<description><title-info><book-title>Prism Perf FB2</book-title><author><first-name>Prism</first-name></author></title-info></description>'
        f'<body><section><title><p>Chapter 1</p></title>{fb2_paras}</section></body></FictionBook>',
        encoding="utf-8",
    )
    out["fb2"] = fb2

    # Markdown with 50 KaTeX blocks + 30 code blocks
    md = books / "sample_heavy.md"
    parts = ["# Prism Performance Markdown\n\n"]
    for i in range(1, 51):
        parts.append(f"## Math Block {i}\n\n$$\\int_0^\\infty e^{{-x^{{{i % 5 + 1}}}}} \\, dx = \\frac{{1}}{{{i}}} \\sum_{{k=1}}^{{n}} k^2$$\n\n")
    for i in range(1, 31):
        parts.append(f"### Code Block {i}\n\n```kotlin\nfun compute_{i}(items: List<Int>): Int = items.map {{ it * {i} }}.sum()\n```\n\n")
    md.write_text("".join(parts), encoding="utf-8")
    out["md"] = md

    # HTML local site
    html_dir = ensure_dir(books / "html_site")
    (html_dir / "style.css").write_text("body{font-family:sans-serif;background:#101820;color:#f2f4f8;padding:24px}.card{padding:12px;margin:8px 0;background:#1e2a38;border-radius:8px}\n", encoding="utf-8")
    (html_dir / "app.js").write_text("document.addEventListener('DOMContentLoaded',()=>{const el=document.getElementById('items');for(let i=0;i<200;i++){const d=document.createElement('div');d.className='card';d.textContent='Item '+i;el.appendChild(d);}});\n", encoding="utf-8")
    html = html_dir / "index.html"
    html.write_text('<!doctype html><html><head><meta charset="utf-8"><title>Prism HTML Perf</title><link rel="stylesheet" href="style.css"></head><body><h1>HTML Benchmark</h1><div id="items"></div><script src="app.js"></script></body></html>\n', encoding="utf-8")
    out["html"] = html

    # LaTeX
    tex = books / "sample.tex"
    tex.write_text(
        r"\documentclass{article}" "\n"
        r"\title{Prism LaTeX Benchmark}" "\n"
        r"\author{Perf Suite}" "\n"
        r"\begin{document}" "\n"
        r"\maketitle" "\n"
        r"\section{Introduction}" "\n"
        r"Deterministic document compiled via Tectonic plugin: $E = mc^2$." "\n"
        r"\end{document}" "\n",
        encoding="utf-8",
    )
    out["tex"] = tex

    # Source / JSON / Log scaling
    code_5k = books / "code_5kb.kt"
    code_5k.write_text("package perf\n\n" + "\n".join(f"fun helper{i}(x: Int): Int = x + {i}" for i in range(120)) + "\n", encoding="utf-8")
    out["code_5kb"] = code_5k

    json_5m = books / "data_5mb.json"
    with json_5m.open("w", encoding="utf-8") as f:
        f.write("[\n")
        target = 5 * 1024 * 1024
        i = 0
        while f.tell() < target:
            sep = "," if i > 0 else ""
            f.write(f'{sep}{{"id":{i},"name":"node_{i}","value":{i * 0.5:.2f},"tags":["perf","bench","prism"]}}\n')
            i += 1
        f.write("]\n")
    out["json_5mb"] = json_5m

    log_20m = books / "log_20mb.log"
    line = "2026-12-30 12:00:00.123 I/PrismPerf: frame=16.2ms heap=128MB path=/sdcard/PrismPerfCorpus/sample.txt\n"
    repeats = (20 * 1024 * 1024) // len(line)
    with log_20m.open("w", encoding="utf-8") as f:
        f.write(line * repeats)
    out["log_20mb"] = log_20m
    return out


def make_grid_mesh(nx: int, ny: int) -> tuple[list[tuple[float, float, float]], list[tuple[int, int, int]]]:
    verts = []
    for y in range(ny):
        for x in range(nx):
            u = (x / (nx - 1)) * 2.0 - 1.0
            v = (y / (ny - 1)) * 2.0 - 1.0
            z = 0.25 * math.sin(u * math.pi * 2.0) * math.cos(v * math.pi * 2.0)
            verts.append((u, v, z))
    faces = []
    for y in range(ny - 1):
        for x in range(nx - 1):
            a = y * nx + x
            b = a + 1
            c = a + nx
            d = c + 1
            faces.append((a, b, d))
            faces.append((a, d, c))
    return verts, faces


def write_glb(path: Path, verts: list[tuple[float, float, float]], faces: list[tuple[int, int, int]]) -> None:
    pos_bytes = b"".join(struct.pack("<fff", *v) for v in verts)
    idx_bytes = b"".join(struct.pack("<III", *f) for f in faces)
    # Pad BIN to 4-byte boundary
    bin_blob = pos_bytes + idx_bytes
    while len(bin_blob) % 4 != 0:
        bin_blob += b"\x00"
    xs = [v[0] for v in verts]; ys = [v[1] for v in verts]; zs = [v[2] for v in verts]
    gltf = {
        "asset": {"version": "2.0", "generator": "prism-perf"},
        "scene": 0,
        "scenes": [{"nodes": [0]}],
        "nodes": [{"mesh": 0}],
        "meshes": [{"primitives": [{"attributes": {"POSITION": 0}, "indices": 1}]}],
        "buffers": [{"byteLength": len(bin_blob)}],
        "bufferViews": [
            {"buffer": 0, "byteOffset": 0, "byteLength": len(pos_bytes), "target": 34962},
            {"buffer": 0, "byteOffset": len(pos_bytes), "byteLength": len(idx_bytes), "target": 34963},
        ],
        "accessors": [
            {
                "bufferView": 0, "componentType": 5126, "count": len(verts), "type": "VEC3",
                "min": [min(xs), min(ys), min(zs)], "max": [max(xs), max(ys), max(zs)],
            },
            {
                "bufferView": 1, "componentType": 5125, "count": len(faces) * 3, "type": "SCALAR",
            },
        ],
    }
    json_bytes = json.dumps(gltf, separators=(",", ":")).encode("utf-8")
    while len(json_bytes) % 4 != 0:
        json_bytes += b" "
    total_len = 12 + 8 + len(json_bytes) + 8 + len(bin_blob)
    with path.open("wb") as f:
        f.write(struct.pack("<III", 0x46546C67, 2, total_len))
        f.write(struct.pack("<II", len(json_bytes), 0x4E4F534A))
        f.write(json_bytes)
        f.write(struct.pack("<II", len(bin_blob), 0x004E4942))
        f.write(bin_blob)


def generate_models(root: Path) -> dict[str, Path]:
    models = ensure_dir(root / "models")
    out: dict[str, Path] = {}

    v_s, f_s = make_grid_mesh(16, 16)
    small_glb = models / "small_mesh.glb"
    write_glb(small_glb, v_s, f_s)
    out["glb_small"] = small_glb

    # ~10 MB GLB (200x200 = 40k verts, 79,202 tris -> ~1.4 MB mesh; use 400x400 -> 160k verts, 318k tris -> ~5.7 MB)
    v_h, f_h = make_grid_mesh(400, 400)
    heavy_glb = models / "heavy_mesh.glb"
    write_glb(heavy_glb, v_h, f_h)
    out["glb_heavy"] = heavy_glb

    # OBJ
    v_m, f_m = make_grid_mesh(80, 80)
    obj = models / "sample.obj"
    with obj.open("w", encoding="ascii") as f:
        for v in v_m:
            f.write(f"v {v[0]:.4f} {v[1]:.4f} {v[2]:.4f}\n")
        for a, b, c in f_m:
            f.write(f"f {a + 1} {b + 1} {c + 1}\n")
    out["obj"] = obj

    # Binary STL
    stl = models / "sample.stl"
    with stl.open("wb") as f:
        f.write(b"Prism Perf Binary STL".ljust(80, b"\x00"))
        f.write(struct.pack("<I", len(f_m)))
        for a, b, c in f_m:
            f.write(struct.pack("<12fH", 0.0, 0.0, 1.0, *v_m[a], *v_m[b], *v_m[c], 0))
    out["stl"] = stl

    # ASCII PLY
    ply = models / "sample.ply"
    with ply.open("w", encoding="ascii") as f:
        f.write(f"ply\nformat ascii 1.0\nelement vertex {len(v_s)}\nproperty float x\nproperty float y\nproperty float z\n"
                f"element face {len(f_s)}\nproperty list uchar int vertex_indices\nend_header\n")
        for v in v_s:
            f.write(f"{v[0]:.4f} {v[1]:.4f} {v[2]:.4f}\n")
        for a, b, c in f_s:
            f.write(f"3 {a} {b} {c}\n")
    out["ply"] = ply

    # 3MF
    tmf = models / "sample.3mf"
    v_xml = "".join(f'<vertex x="{v[0]:.4f}" y="{v[1]:.4f}" z="{v[2]:.4f}"/>' for v in v_s)
    t_xml = "".join(f'<triangle v1="{a}" v2="{b}" v3="{c}"/>' for a, b, c in f_s)
    with zipfile.ZipFile(tmf, "w", compression=zipfile.ZIP_DEFLATED) as zf:
        zf.writestr("[Content_Types].xml",
            '<?xml version="1.0" encoding="UTF-8"?>'
            '<Types xmlns="http://schemas.openxmlformats.org/package/2006/content-types">'
            '<Default Extension="rels" ContentType="application/vnd.openxmlformats-package.relationships+xml"/>'
            '<Default Extension="model" ContentType="application/vnd.ms-package.3dmanufacturing-3dmodel+xml"/></Types>')
        zf.writestr("_rels/.rels",
            '<?xml version="1.0" encoding="UTF-8"?>'
            '<Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">'
            '<Relationship Target="/3D/3dmodel.model" Id="rel0" Type="http://schemas.microsoft.com/3dmanufacturing/2013/01/3dmodel"/></Relationships>')
        zf.writestr("3D/3dmodel.model",
            '<?xml version="1.0" encoding="UTF-8"?>'
            '<model unit="millimeter" xmlns="http://schemas.microsoft.com/3dmanufacturing/core/2015/02">'
            f'<resources><object id="1" type="model"><mesh><vertices>{v_xml}</vertices><triangles>{t_xml}</triangles></mesh></object></resources>'
            '<build><item objectid="1"/></build></model>')
    out["3mf"] = tmf
    return out


def generate_dirs(root: Path, assets: dict[str, Path]) -> None:
    dirs = ensure_dir(root / "dirs")
    ensure_dir(dirs / "empty")

    exts = [".txt", ".kt", ".json", ".md", ".xml", ".csv", ".log", ".bin", ""]
    for label, count in [("tiny_20", 20), ("medium_500", 500), ("large_5000", 5000), ("huge_20000", 20000)]:
        d = ensure_dir(dirs / label)
        for i in range(count):
            ext = exts[i % len(exts)]
            (d / f"item_{i:05d}{ext}").write_bytes(f"item {i}\n".encode("ascii"))

    # Magika unknown-extension stress folder
    unk = ensure_dir(root / "unknown_magika")
    samples = [
        ("blob_01_png", assets["png"].read_bytes()),
        ("blob_02_jpg", assets["jpg_12mp"].read_bytes()[:65536]),
        ("blob_03_pdf", assets["pdf_1p"].read_bytes()),
        ("blob_04_zip", assets["zip_pw"].read_bytes()),
        ("blob_05_svg", assets["svg"].read_bytes()),
        ("blob_06_json", b'{"hello":"world","perf":[1,2,3]}\n'),
        ("blob_07_html", b"<!doctype html><html><body><h1>Hi</h1></body></html>\n"),
        ("blob_08_kotlin", b"package a\nfun main() { println(\"hi\") }\n"),
        ("blob_09_shell", b"#!/bin/sh\necho prism perf\n"),
        ("blob_10_sql", b"SELECT id, name FROM files WHERE size > 1024 ORDER BY id;\n"),
    ]
    for rep in range(3):
        for name, data in samples:
            (unk / f"{name}_{rep}").write_bytes(data)

    # Duplicates + partial-hash collisions
    dups = ensure_dir(root / "duplicates")
    payload = b"A" * 65536 + b"MIDDLE_REAL_ONE_" * 1024 + b"Z" * 65536
    collision = b"A" * 65536 + b"MIDDLE_DIFF_TWO_" * 1024 + b"Z" * 65536
    (dups / "orig_a.bin").write_bytes(payload)
    (dups / "copy_a1.bin").write_bytes(payload)
    (dups / "copy_a2.bin").write_bytes(payload)
    (dups / "collide_b.bin").write_bytes(collision)

    # Thumbnails stress folder (50 mixed real files)
    thumbs = ensure_dir(root / "thumbnails_50")
    pick_keys = [k for k in ["png", "jpg_12mp", "gif", "svg", "avif", "heic", "jp2", "tiff", "psd", "bmp", "pdf_1p", "docx", "pptx", "xlsx_50k", "cbz", "epub", "mp3", "mp4_1080p"] if k in assets]
    for i in range(50):
        src = assets[pick_keys[i % len(pick_keys)]]
        shutil.copy2(src, thumbs / f"thumb_{i:02d}_{src.name}")


def main() -> int:
    parser = argparse.ArgumentParser()
    parser.add_argument("--out", default="build/perf-corpus", help="Host output directory")
    parser.add_argument("--push", action="store_true", help="Push corpus to /sdcard/PrismPerfCorpus/")
    parser.add_argument("--serial", default=None, help="ADB device serial")
    args = parser.parse_args()

    out_dir = Path(args.out).resolve()
    if out_dir.exists():
        shutil.rmtree(out_dir)
    ensure_dir(out_dir)

    print(f"Generating corpus in {out_dir} ...", flush=True)
    assets: dict[str, Path] = {}
    assets.update(generate_images(out_dir))
    print(f"  images done ({len(assets)} items)", flush=True)
    assets.update(generate_documents_and_spreadsheets(out_dir, assets))
    print(f"  docs/sheets done ({len(assets)} items)", flush=True)
    assets.update(generate_media(out_dir, assets))
    print(f"  media done ({len(assets)} items)", flush=True)
    assets.update(generate_archives_and_comics(out_dir, assets))
    print(f"  archives/comics done ({len(assets)} items)", flush=True)
    assets.update(generate_books_and_markup(out_dir, assets))
    print(f"  books/markup done ({len(assets)} items)", flush=True)
    assets.update(generate_models(out_dir))
    print(f"  models done ({len(assets)} items)", flush=True)
    generate_dirs(out_dir, assets)
    print("  dirs/magika/duplicates/thumbnails done", flush=True)

    total_bytes = sum(p.stat().st_size for p in out_dir.rglob("*") if p.is_file())
    total_files = sum(1 for p in out_dir.rglob("*") if p.is_file())
    print(f"Corpus ready: {total_files} files, {total_bytes / (1024 * 1024):.1f} MB")

    manifest = {k: str(v.relative_to(out_dir)) for k, v in sorted(assets.items())}
    (out_dir / "manifest.json").write_text(json.dumps(manifest, indent=2) + "\n", encoding="utf-8")

    if args.push:
        adb = ["adb"] + (["-s", args.serial] if args.serial else [])
        print("Pushing corpus via tar over adb (much faster for 25k small files) ...")
        tar_path = out_dir.parent / "prism_perf_corpus.tar"
        env = os.environ.copy()
        env["COPYFILE_DISABLE"] = "1"
        subprocess.run(["tar", "--no-xattrs", "-cf", str(tar_path), "-C", str(out_dir), "."], check=True, env=env)
        run(adb + ["shell", "rm -rf /sdcard/PrismPerfCorpus /sdcard/.prism_perf_corpus.tar && mkdir -p /sdcard/PrismPerfCorpus"])
        run(adb + ["push", str(tar_path), "/sdcard/.prism_perf_corpus.tar"])
        run(adb + ["shell", "tar -xf /sdcard/.prism_perf_corpus.tar -C /sdcard/PrismPerfCorpus && rm -f /sdcard/.prism_perf_corpus.tar"])
        tar_path.unlink()
        print("Push complete: /sdcard/PrismPerfCorpus")
    return 0


if __name__ == "__main__":
    sys.exit(main())
