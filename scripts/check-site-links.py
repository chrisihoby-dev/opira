#!/usr/bin/env python3
"""Checks every link of the static site in site/, and what its pages tell search engines.

For each href, src and srcset in the pages of site/, the French ones in site/fr/ included:
- a page, stylesheet or image of the site: the file exists, and so does the #anchor of a page link;
- a link into the repository (<repository>/blob/<branch>/<path> or /tree/<branch>/<path>): git tracks that file or
  folder, so a renamed or deleted source file breaks the build instead of a reader's click;
- any other address (https, mailto): not fetched, so a site that is down does not fail the build.

For each page, except one marked noindex:
- its title and its description exist, and no other page has the same;
- its canonical address and og:url are its published address, og:title is its title without " | Opira", and
  og:description is its description, so that the text shown for a shared link never falls behind the page;
- its og:image is a file of the site.
site/sitemap.xml lists exactly the canonical addresses of these pages.

GitHub Pages shows site/404.html at any address that does not exist, however deep, so each link of that page to the site
must start with /opira/.

The repository address may still be REPO_URL_PLACEHOLDER (before the public repository is named) or a GitHub address.
Run from the repository root:  python3 scripts/check-site-links.py   (exit code 1 lists every broken link)
"""

import posixpath
import re
import subprocess
import sys
import xml.etree.ElementTree as ElementTree
from html.parser import HTMLParser
from pathlib import Path
from urllib.parse import unquote

SITE = Path("site")
PUBLISHED = "https://chrisihoby-dev.github.io/opira/"
SITE_PATH = "/opira/"
NOT_FOUND = "404.html"
TITLE_END = " | Opira"
SITEMAP_ADDRESS = "{http://www.sitemaps.org/schemas/sitemap/0.9}loc"
REPO_LINK = re.compile(r"^(?:REPO_URL_PLACEHOLDER|https://github\.com/[^/]+/[^/]+)/(blob|tree)/[^/]+/(?P<path>[^#?]+)")
REPO_ROOT = re.compile(r"^(?:REPO_URL_PLACEHOLDER|https://github\.com/[^/]+/[^/]+)/?$")
EXTERNAL = re.compile(r"^(?:[a-z][a-z0-9+.-]*:|//)", re.IGNORECASE)


class PageScan(HTMLParser):
    """Collects the ids of a page, the links it makes with their line numbers, and what its head says."""

    def __init__(self):
        super().__init__(convert_charrefs=True)
        self.ids = set()
        self.links = []
        self.title = ""
        self.head_title = ""
        self.canonical = []
        self.meta = {}
        self._in_title = False

    def handle_starttag(self, tag, attrs):
        values = dict(attrs)
        if tag == "title":
            self._in_title = True
        if tag == "link" and values.get("rel") == "canonical":
            self.canonical.append(values.get("href"))
        if tag == "meta" and (values.get("name") or values.get("property")):
            self.meta[values.get("name") or values.get("property")] = values.get("content", "")
        for name, value in attrs:
            if name == "id" and value:
                self.ids.add(value)
            if name in ("href", "src") and value:
                self.links.append((self.getpos()[0], value))
            if name == "srcset" and value:
                # "small.webp 640w, large.webp 1600w": the address is the first word of each part.
                self.links.extend((self.getpos()[0], part.split()[0]) for part in value.split(",") if part.strip())

    def handle_endtag(self, tag):
        # The title of a page is in its head; an SVG figure has a <title> of its own.
        if tag in ("title", "head"):
            self._in_title = False
        if tag == "head":
            self.head_title = self.title

    def handle_data(self, data):
        if self._in_title:
            self.title += data


def site_pages():
    """The pages of the site, as paths from site/: "idea.html", "fr/idea.html"."""
    return sorted(page.relative_to(SITE).as_posix() for page in SITE.rglob("*.html"))


def address_of(name):
    """The address a page is published at. An index.html is known by the address of its folder."""
    return PUBLISHED + (name.removesuffix("index.html") if posixpath.basename(name) == "index.html" else name)


def file_of(name, target):
    """The file that a link of the page `name` leads to, as a path from site/. A folder stands for its index.html."""
    if not target:
        return name
    if target.startswith(SITE_PATH):
        path = target.removeprefix(SITE_PATH)
    else:
        path = posixpath.join(posixpath.dirname(name), target)
    if not path or path.endswith("/"):
        path += "index.html"
    return posixpath.normpath(unquote(path))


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


def search_problems(pages):
    """What the pages and the sitemap tell search engines and sharing previews, where it is wrong."""
    problems = []
    listed = {name: scan for name, scan in pages.items() if "noindex" not in scan.meta.get("robots", "")}
    addresses = {name: address_of(name) for name in listed}
    seen = {}
    for name, scan in listed.items():
        title = scan.head_title
        description = scan.meta.get("description", "")
        for kind, text in (("title", title), ("description", description)):
            if not text:
                problems.append(f"site/{name}: no {kind}")
            elif (kind, text) in seen:
                problems.append(f"site/{name}: same {kind} as site/{seen[kind, text]}")
            seen.setdefault((kind, text), name)
        if scan.canonical != [addresses[name]]:
            problems.append(f"site/{name}: canonical is {scan.canonical}, expected one, {addresses[name]}")
        expected = {
            "og:url": addresses[name],
            "og:title": title.removesuffix(TITLE_END),
            "og:description": description,
        }
        for key, value in expected.items():
            if scan.meta.get(key) != value:
                problems.append(f"site/{name}: {key} is {scan.meta.get(key)!r}, expected {value!r}")
        image = scan.meta.get("og:image")
        if not image:
            problems.append(f"site/{name}: no og:image")
        elif not (image.startswith(PUBLISHED) and (SITE / image[len(PUBLISHED):]).is_file()):
            problems.append(f"site/{name}: og:image is not a file of the site: {image}")

    sitemap = SITE / "sitemap.xml"
    if not sitemap.is_file():
        return [*problems, "site/sitemap.xml: missing"]
    in_sitemap = [(loc.text or "").strip() for loc in ElementTree.parse(sitemap).iter(SITEMAP_ADDRESS)]
    for address in sorted(set(addresses.values()) - set(in_sitemap)):
        problems.append(f"site/sitemap.xml: {address} is missing")
    for address in sorted(set(in_sitemap) - set(addresses.values())):
        problems.append(f"site/sitemap.xml: {address} is not the canonical address of a page")
    if len(in_sitemap) != len(set(in_sitemap)):
        problems.append("site/sitemap.xml: an address is listed twice")
    return problems


def main():
    if hasattr(sys.stdout, "reconfigure"):
        sys.stdout.reconfigure(encoding="utf-8")
    pages = {}
    for name in site_pages():
        scan = PageScan()
        scan.feed((SITE / name).read_text(encoding="utf-8"))
        pages[name] = scan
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
                if target and name == NOT_FOUND and not target.startswith(SITE_PATH):
                    broken.append(f"{where}  (must start with {SITE_PATH}: this page is shown at any address)")
                    continue
                target_name = file_of(name, target)
                if target_name.startswith(("../", "/")):
                    broken.append(f"{where}  (outside of site/)")
                elif not (SITE / target_name).is_file():
                    broken.append(f"{where}  (no such file in site/)")
                elif anchor and target_name.endswith(".html"):
                    target_scan = pages.get(target_name)
                    if target_scan is None or anchor not in target_scan.ids:
                        broken.append(f"{where}  (no id \"{anchor}\" in {target_name})")

    wrong = search_problems(pages)
    for line in broken + wrong:
        print(line)
    print(f"{len(pages)} pages, {checked} links checked, {len(broken)} broken; {len(wrong)} problems for search engines.")
    return 1 if broken or wrong else 0


if __name__ == "__main__":
    sys.exit(main())
