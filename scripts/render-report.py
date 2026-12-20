#!/usr/bin/env python3
"""Render the Markdown report with Pandoc, Chrome and Poppler."""
import argparse
import base64
import html
import re
import shutil
import subprocess
import tempfile
from pathlib import Path
from urllib.parse import quote, unquote, urlsplit

ROOT = Path(__file__).resolve().parents[1]
DOCS = ROOT / "docs"
REPOSITORY_FILES = "https://github.com/MuteeUllah007/Smart-Traffic-Agent/blob/main/"
TOC_MARKER = "<!-- REPORT_TOC -->"
HEADING = re.compile(r'<h([12])\b[^>]*\bid="([^"]+)"[^>]*>(.*?)</h\1>', re.DOTALL)


def run(*args):
    return subprocess.check_output(args, text=True, cwd=ROOT)


def markdown(path):
    return run("pandoc", "-f", "markdown", "-t", "html5", str(path))


def embed_figure(match):
    path = DOCS / match.group(1)
    asset = base64.b64encode(path.read_bytes()).decode("ascii")
    return f'src="data:image/svg+xml;base64,{asset}"'


def style_numbered_heading(match):
    tag, attrs, label = match.groups()
    if re.match(r"^\d+(?:\.\d+)*\.?\s", label):
        attrs += ' class="numbered-subsection"'
    return f"<{tag}{attrs}>{label}</{tag}>"


def repository_href(match):
    href = html.unescape(match.group(1))
    url = urlsplit(href)
    if href.startswith("#") or url.scheme in {"https", "http", "mailto"}:
        return match.group(0)
    if url.scheme or url.netloc or not url.path or url.path.startswith("/"):
        raise ValueError(f"Nonportable report link: {href}")

    path = (DOCS / unquote(url.path)).resolve().relative_to(ROOT)
    # Link to the repository document itself because local heading anchors can
    # differ from the published revision. Markdown retains its relative anchors.
    return f'href="{REPOSITORY_FILES}{quote(path.as_posix())}"'


def page_html(body, title):
    body = re.sub(r'src="(figures/[a-z0-9-]+\.svg)"', embed_figure, body)
    body = re.sub(r'<(h[2-6])([^>]*)>(.*?)</\1>', style_numbered_heading, body,
                  flags=re.DOTALL)
    body = re.sub(r'href="([^"]+)"', repository_href, body)
    stylesheet = (DOCS / "report-style.css").read_text()
    return f"""<!doctype html>
<html lang="en"><head><meta charset="utf-8">
<title>{html.escape(title)}</title>
<style>{stylesheet}</style>
</head><body>
{body}
</body></html>
"""


def contents(headings, pages):
    entries = ['<nav class="report-toc" aria-label="Table of Contents">',
               '<h1>Table of Contents</h1>']
    for level, anchor, label in headings:
        kind = "main" if level == "1" else "sub"
        entries.append(
            f'<div class="toc-entry {kind}"><a href="#{anchor}">{label}</a>'
            f'<span class="toc-leader"></span><span class="toc-page">'
            f'{pages.get(anchor, "00")}</span></div>'
        )
    return "\n".join([*entries, "</nav>"])


def print_pdf(chrome, profile, html_file, pdf):
    subprocess.run(
        [chrome, "--headless", "--disable-dev-shm-usage", "--disable-gpu",
         "--disable-background-networking", "--no-first-run",
         f"--user-data-dir={profile}", "--no-pdf-header-footer",
         f"--print-to-pdf={pdf}", html_file.as_uri()],
        check=True, timeout=90,
    )
    if not pdf.is_file():
        raise RuntimeError(f"Chrome did not create {pdf}")


def heading_pages(pdf, headings):
    pages = run("pdftotext", "-layout", str(pdf), "-").split("\f")
    result = {}
    for _, anchor, label in headings:
        label = html.unescape(re.sub("<[^>]*>", "", label))
        section_number = "Appendix A." if label.startswith("Appendix A.") else label.split(maxsplit=1)[0]
        # Ignore the title and contents pages, which repeat every heading.
        pattern = re.compile(r"^\s*" + re.escape(section_number) + r"\s+", re.MULTILINE)
        matches = [n for n, page in enumerate(pages, 1) if n > 2 and pattern.search(page)]
        if len(matches) != 1:
            raise RuntimeError(f"Could not locate heading {label!r} uniquely: {matches}")
        result[anchor] = matches[0]
    return result


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--chrome", default="google-chrome")
    parser.add_argument("--output", type=Path, default=ROOT / "target" / "report-preview")
    args = parser.parse_args()
    output = args.output.resolve()
    output.mkdir(parents=True, exist_ok=True)
    source = markdown(DOCS / "report.md")
    headings = HEADING.findall(source)
    if source.count(TOC_MARKER) != 1 or not headings:
        raise RuntimeError("Expected a report contents marker and numbered headings")

    pdf = output / "smarttraffic-final-report.pdf"
    title = "SmartTraffic Agent — Final Technical Report"
    with tempfile.TemporaryDirectory(prefix="smarttraffic-report-") as name:
        temp = Path(name)
        draft = temp / "draft.html"
        draft_pdf = temp / "draft.pdf"
        profile = temp / "browser"
        draft.write_text(page_html(source.replace(TOC_MARKER, contents(headings, {})), title))
        print_pdf(args.chrome, profile, draft, draft_pdf)
        pages = heading_pages(draft_pdf, headings)
        report = temp / "report.html"
        rendered_pdf = temp / "report.pdf"
        report.write_text(page_html(source.replace(TOC_MARKER, contents(headings, pages)), title))
        print_pdf(args.chrome, profile, report, rendered_pdf)
        if heading_pages(rendered_pdf, headings) != pages:
            raise RuntimeError("The printed contents no longer matches the heading pagination")

        shutil.copyfile(rendered_pdf, pdf)

    print(f"Verified {len(pages)} contents entries in {pdf}")


if __name__ == "__main__":
    main()
