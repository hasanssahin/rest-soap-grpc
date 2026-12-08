#!/usr/bin/env python3
"""Renders docs/ARASTIRMA.md to docs/ARASTIRMA.pdf.

    .venv/bin/pip install markdown
    .venv/bin/python scripts/make_pdf.py

Converts the Markdown to a styled HTML page and prints it with headless Chrome, so the PDF
contains the charts, tables and working links from the table of contents.
"""
import shutil
import subprocess
import sys
from pathlib import Path

import markdown
from markdown.extensions.toc import slugify_unicode

ROOT = Path(__file__).resolve().parent.parent
SOURCE = ROOT / "docs" / "ARASTIRMA.md"
HTML = ROOT / "docs" / "ARASTIRMA.html"
PDF = ROOT / "docs" / "ARASTIRMA.pdf"

CHROME_CANDIDATES = [
    "/Applications/Google Chrome.app/Contents/MacOS/Google Chrome",
    "/Applications/Chromium.app/Contents/MacOS/Chromium",
    "/Applications/Microsoft Edge.app/Contents/MacOS/Microsoft Edge",
    "google-chrome",
    "chromium",
]

CSS = """
@page { size: A4; margin: 20mm 17mm 20mm 17mm; }
* { box-sizing: border-box; }
body {
  font-family: -apple-system, "Helvetica Neue", "Segoe UI", Arial, sans-serif;
  font-size: 10.5pt; line-height: 1.55; color: #191919; margin: 0;
}
h1 { font-size: 22pt; line-height: 1.25; margin: 0 0 14pt; }
h2 { font-size: 15pt; margin: 26pt 0 8pt; padding-bottom: 4pt; border-bottom: 1px solid #c2c2c2;
     break-after: avoid; }
h3 { font-size: 12pt; margin: 18pt 0 6pt; break-after: avoid; }
p, li { orphans: 3; widows: 3; }
a { color: #1b64be; text-decoration: none; }
hr { display: none; }
blockquote { margin: 10pt 0; padding: 6pt 12pt; border-left: 3px solid #c2c2c2; color: #444;
             background: #f7f7f7; }
blockquote p { margin: 4pt 0; }
code { font-family: "SF Mono", Menlo, Consolas, monospace; font-size: 9pt; background: #f2f2f2;
       padding: 1pt 3pt; border-radius: 3px; }
pre { background: #f6f6f6; border: 1px solid #e7e7e7; border-radius: 4px; padding: 8pt 10pt;
      font-size: 8.3pt; line-height: 1.4; white-space: pre-wrap; word-break: break-word;
      break-inside: avoid; }
pre code { background: none; padding: 0; font-size: inherit; }
table { border-collapse: collapse; width: 100%; margin: 10pt 0; font-size: 9pt;
        break-inside: avoid; }
th, td { border: 1px solid #d9d9d9; padding: 4pt 6pt; vertical-align: top; }
th { background: #f2f2f2; text-align: left; }
img { max-width: 100%; display: block; margin: 10pt auto; break-inside: avoid; }
"""


def find_chrome():
    for candidate in CHROME_CANDIDATES:
        if Path(candidate).exists():
            return candidate
        found = shutil.which(candidate)
        if found:
            return found
    sys.exit("Chrome, Chromium or Edge is required to print the PDF.")


def main():
    body = markdown.markdown(
        SOURCE.read_text(encoding="utf-8"),
        extensions=["tables", "fenced_code", "toc", "sane_lists"],
        extension_configs={"toc": {"slugify": slugify_unicode}},
    )
    title = SOURCE.read_text(encoding="utf-8").splitlines()[0].lstrip("# ").strip()
    HTML.write_text(
        f'<!DOCTYPE html><html lang="tr"><head><meta charset="utf-8"><title>{title}</title>'
        f"<style>{CSS}</style></head><body>{body}</body></html>",
        encoding="utf-8",
    )
    try:
        subprocess.run(
            [find_chrome(), "--headless", "--disable-gpu", "--no-pdf-header-footer",
             f"--print-to-pdf={PDF}", HTML.as_uri()],
            check=True, capture_output=True, timeout=120,
        )
    finally:
        HTML.unlink(missing_ok=True)
    print(f"Wrote {PDF}")


if __name__ == "__main__":
    main()
