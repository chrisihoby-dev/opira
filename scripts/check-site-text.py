#!/usr/bin/env python3
"""Says whether a restyle of the static site in site/ changed any of its words.

Compares each page of the working tree with the same page at a git reference (default: develop), and ignores markup:
- the text, in order; code blocks are compared character by character, other text with its spaces collapsed;
- the texts a reader may not see: title, description, alt, aria-label;
- where each link goes.

An element marked data-ui is left out: it is a control or a list of links built from existing headings, not content.
Each one is listed, so nothing hides behind the mark. A contents list (class "toc") marked data-ui must repeat the
headings it points to, word for word.

Run from the repository root:  python3 scripts/check-site-text.py [reference]   (exit code 1 shows each difference)
"""

import difflib
import re
import subprocess
import sys
from html.parser import HTMLParser
from pathlib import Path

SITE = Path("site")
VOID = {"area", "base", "br", "col", "embed", "hr", "img", "input", "link", "meta", "source", "track", "wbr"}
INLINE = {"a", "abbr", "b", "code", "em", "i", "kbd", "mark", "small", "span", "strong", "sub", "sup", "wbr"}
READ_ATTRIBUTES = ("alt", "aria-label")
SHOWN_DIFFERENCES = 12


class TextScan(HTMLParser):
    """Turns a page into a list of its texts, one per block, without its markup."""

    def __init__(self):
        super().__init__(convert_charrefs=True)
        self.blocks = []
        self.ignored = []
        self.headings = {}
        self.contents = []
        self._text = []
        self._open = []
        self._heading = None
        self._entry = None

    def _flush(self):
        text = "".join(self._text)
        self._text = []
        if any(tag == "pre" for tag, _ in self._open):
            self.blocks.append("code: " + text)
        elif text.strip():
            self.blocks.append(re.sub(r"\s+", " ", text).strip())

    def _in_ui(self):
        return any(ui for _, ui in self._open)

    def handle_starttag(self, tag, attrs):
        values = dict(attrs)
        ui = "data-ui" in values
        if tag not in INLINE and not self._in_ui():
            self._flush()
        if ui and not self._in_ui():
            self._flush()
            self.ignored.append([f"<{tag} class=\"{values.get('class', '')}\">", ""])
        if not self._in_ui() and not ui:
            for name in READ_ATTRIBUTES:
                if values.get(name):
                    self.blocks.append(f"{name}: {values[name]}")
            if tag == "meta" and values.get("name") == "description":
                self.blocks.append("description: " + values.get("content", ""))
            if tag == "a":
                self._text.append(f"[{values.get('href', '')}]")
        if re.fullmatch(r"h[1-6]", tag) and values.get("id"):
            self._heading = values["id"]
            self.headings[self._heading] = ""
        if tag == "a" and self._in_ui() and values.get("href", "").startswith("#"):
            self._entry = [values["href"][1:], ""]
            self.contents.append(self._entry)
        if tag not in VOID:
            self._open.append((tag, ui))

    def handle_endtag(self, tag):
        if tag in VOID:
            return
        if tag not in INLINE and not self._in_ui():
            self._flush()
        if re.fullmatch(r"h[1-6]", tag):
            self._heading = None
        if tag == "a":
            self._entry = None
        while self._open:
            if self._open.pop()[0] == tag:
                break

    def handle_data(self, data):
        if self._heading:
            self.headings[self._heading] += data
        if self._in_ui():
            self.ignored[-1][1] += data
            if self._entry:
                self._entry[1] += data
        else:
            self._text.append(data)


def words(text):
    return re.sub(r"\s+", " ", text).strip()


def scan(html):
    result = TextScan()
    result.feed(html)
    result.close()
    result._flush()
    return result


def at_reference(reference, name):
    shown = subprocess.run(["git", "show", f"{reference}:site/{name}"], capture_output=True)
    return shown.stdout.decode("utf-8") if shown.returncode == 0 else None


def main():
    if hasattr(sys.stdout, "reconfigure"):
        sys.stdout.reconfigure(encoding="utf-8")
    reference = sys.argv[1] if len(sys.argv) > 1 else "develop"
    if subprocess.run(["git", "rev-parse", "--verify", "--quiet", reference], capture_output=True).returncode:
        print(f"No such git reference: {reference}")
        return 1
    tree = ["git", "ls-tree", "-r", "--name-only", f"{reference}:site"]
    listed = subprocess.run(tree, capture_output=True, check=True)
    before_names = {name for name in listed.stdout.decode("utf-8").split() if name.endswith(".html")}
    after_names = {page.relative_to(SITE).as_posix() for page in SITE.rglob("*.html")}

    problems = 0
    for name in sorted(before_names ^ after_names):
        problems += 1
        print(f"site/{name}: {'added' if name in after_names else 'removed'} since {reference}")
    for name in sorted(before_names & after_names):
        before = scan(at_reference(reference, name))
        after = scan((SITE / name).read_text(encoding="utf-8"))
        changes = [
            line
            for line in difflib.unified_diff(before.blocks, after.blocks, lineterm="", n=0)
            if line[:1] in "+-" and line[:3] not in ("---", "+++")
        ]
        if changes:
            problems += 1
            print(f"site/{name}: {len(changes)} changed texts")
            for line in changes[:SHOWN_DIFFERENCES]:
                print(f"  {line}")
        for target, text in after.contents:
            heading = re.sub(r"^\d+\.\s*", "", words(after.headings.get(target, "")))
            if words(text) != heading:
                problems += 1
                print(f"site/{name}: contents entry \"{words(text)}\" differs from its heading \"{heading}\"")
        for element, text in after.ignored:
            print(f"site/{name}: left out {element} \"{words(text)}\"")

    print(f"{len(after_names)} pages compared with {reference}: {problems or 'no'} problem{'' if problems == 1 else 's'}.")
    return 1 if problems else 0


if __name__ == "__main__":
    sys.exit(main())
