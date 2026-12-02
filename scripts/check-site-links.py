#!/usr/bin/env python3
"""Checks every link of the static site in site/.

For each href and src in site/*.html:
- a page, stylesheet or image of the site: the file exists, and so does the #anchor of a page link;
- a link into the repository (<repository>/blob/<branch>/<path> or /tree/<branch>/<path>): git tracks that file or
  folder, so a renamed or deleted source file breaks the build instead of a reader's click;
- any other address (https, mailto): not fetched, so a site that is down does not fail the build.

The repository address may still be REPO_URL_PLACEHOLDER (before the public repository is named) or a GitHub address.
Run from the repository root:  python3 scripts/check-site-links.py   (exit code 1 lists every broken link)
"""

import re
import subprocess
import sys
from html.parser import HTMLParser
from pathlib import Path
from urllib.parse import unquote

SITE = Path("site")
REPO_LINK = re.compile(r"^(?:REPO_URL_PLACEHOLDER|https://github\.com/[^/]+/[^/]+)/(blob|tree)/[^/]+/(?P<path>[^#?]+)")
REPO_ROOT = re.compile(r"^(?:REPO_URL_PLACEHOLDER|https://github\.com/[^/]+/[^/]+)/?$")
EXTERNAL = re.compile(r"^(?:[a-z][a-z0-9+.-]*:|//)", re.IGNORECASE)


class PageScan(HTMLParser):
    """Collects the ids of a page and the links it makes, with their line numbers."""

    def __init__(self):
        super().__init__(convert_charrefs=True)
        self.ids = set()
        self.links = []

    def handle_starttag(self, tag, attrs):
        for name, value in attrs:
            if name == "id" and value:
                self.ids.add(value)
            if name in ("href", "src") and value:
                self.links.append((self.getpos()[0], value))


def tracked_paths():
    """The files git tracks, and every folder that holds one."""
    output = subprocess.run(["git", "ls-files", "-z"], capture_output=True, check=True).stdout
    files = {name for name in output.decode("utf-8").split("\0") if name}
    folders = {str(Path(name).parent.as_posix()) for name in files}
    expanded = set()
    for folder in folders:
        parts = folder.split("/")
        expanded.update("/".join(parts[:i]) for i in range(1, len(parts) + 1))
    return files, expanded


def main():
    if hasattr(sys.stdout, "reconfigure"):
        sys.stdout.reconfigure(encoding="utf-8")
    pages = {}
    for page in sorted(SITE.glob("*.html")):
        scan = PageScan()
        scan.feed(page.read_text(encoding="utf-8"))
        pages[page.name] = scan
    files, folders = tracked_paths()

    broken = []
    checked = 0
    for name, scan in pages.items():
        for line, link in scan.links:
            checked += 1
            where = f"site/{name}:{line}: {link}"
            repo = REPO_LINK.match(link)
            if repo:
                path = unquote(repo.group("path")).rstrip("/")
                if path not in files and path not in folders:
                    broken.append(f"{where}  (not tracked by git: {path})")
            elif REPO_ROOT.match(link) or EXTERNAL.match(link):
                continue
            else:
                target, _, anchor = link.partition("#")
                target_name = target or name
                if target and not (SITE / unquote(target)).is_file():
                    broken.append(f"{where}  (no such file in site/)")
                elif anchor and target_name.endswith(".html"):
                    target_scan = pages.get(target_name)
                    if target_scan is None or anchor not in target_scan.ids:
                        broken.append(f"{where}  (no id \"{anchor}\" in {target_name})")

    for line in broken:
        print(line)
    print(f"{len(pages)} pages, {checked} links checked, {len(broken)} broken.")
    return 1 if broken else 0


if __name__ == "__main__":
    sys.exit(main())
