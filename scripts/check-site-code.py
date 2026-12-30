#!/usr/bin/env python3
"""Checks that the code examples of the static site still say what the code says.

An example is a <pre> followed by its caption, <p class="caption">, whose first link leads to a file of the repository.
Each line of the example must be in that file, in the same order. A renamed class or a changed parameter then fails the
build until the page follows, in English and in French.

- Spaces, line breaks and a comma at the end of a line do not count, so a long line may be wrapped on the page.
- "..." stands for whatever the page leaves out: the parts around it must be in the file.
- Comments of the page (// ...) are not compared: some speak to the reader.

An example without such a caption is counted, not compared: a command, or the code a reader writes in an exercise. The
sentences around the examples are not checked either.

Run from the repository root:  python3 scripts/check-site-code.py   (exit code 1 lists every line that is not in its file)
"""

import importlib
import re
import sys
from html.parser import HTMLParser
from pathlib import Path
from urllib.parse import unquote

sys.dont_write_bytecode = True  # the script imported below would leave a __pycache__ in scripts/
site_links = importlib.import_module("check-site-links")

SITE = site_links.SITE
COMMENT = re.compile(r"(?<!:)//.*")  # not the // of an address
LEFT_OUT = re.compile(r"\.\.\.|…")
TOKEN = re.compile(r"\w+|[^\w\s]")


class ExampleScan(HTMLParser):
    """Collects the examples of a page: the line each starts at, its text, and the file its caption leads to."""

    def __init__(self):
        super().__init__(convert_charrefs=True)
        self.examples = []
        self._in_example = False
        self._after_example = False
        self._in_caption = False

    def handle_starttag(self, tag, attrs):
        values = dict(attrs)
        if tag == "pre":
            self.examples.append({"line": self.getpos()[0], "text": "", "source": None})
            self._in_example = True
        elif self._in_caption and tag == "a":
            link = site_links.REPO_LINK.match(values.get("href") or "")
            if link and link.group(1) == "blob":
                self.examples[-1]["source"] = unquote(link.group("path"))
                self._in_caption = False
        elif self._after_example:
            self._in_caption = tag == "p" and "caption" in (values.get("class") or "").split()
            self._after_example = False

    def handle_endtag(self, tag):
        if tag == "pre":
            self._in_example = False
            self._after_example = True
        elif tag == "p":
            self._in_caption = False

    def handle_data(self, data):
        if self._in_example:
            self.examples[-1]["text"] += data


def tokens(code):
    """The words and signs of a piece of code, each between two spaces, so that a name never matches part of another."""
    return " " + "".join(token + " " for token in TOKEN.findall(code))


def outdated_lines(text, source):
    """What is wrong in an example, as (offset, problem, line). The first line in another order ends the comparison:
    the lines after it would only repeat the same difference."""
    outdated = []
    position = 0
    for offset, line in enumerate(text.split("\n")):
        for part in LEFT_OUT.split(COMMENT.sub("", line).rstrip().removesuffix(",")):
            wanted = tokens(part)
            if not wanted.strip():
                continue
            found = source.find(wanted, position)
            if found < 0 and wanted in source:
                return [*outdated, (offset, "in another order in", line.strip())]
            if found < 0:
                outdated.append((offset, "not in", line.strip()))
                break
            position = found + len(wanted) - 1
    return outdated


def main():
    if hasattr(sys.stdout, "reconfigure"):
        sys.stdout.reconfigure(encoding="utf-8")
    sources = {}
    problems = []
    compared = others = 0
    for name in site_links.site_pages():
        scan = ExampleScan()
        scan.feed((SITE / name).read_text(encoding="utf-8"))
        for example in scan.examples:
            path = example["source"]
            if path is None:
                others += 1
                continue
            compared += 1
            if path not in sources:
                file = Path(path)
                sources[path] = tokens(file.read_text(encoding="utf-8")) if file.is_file() else None
            if sources[path] is None:
                problems.append(f"site/{name}:{example['line']}: its source does not exist: {path}")
                continue
            for offset, problem, line in outdated_lines(example["text"], sources[path]):
                problems.append(f"site/{name}:{example['line'] + offset}: {problem} {Path(path).name}: {line}")

    for problem in problems:
        print(problem)
    print(f"{compared} examples compared with their source, {len(problems)} problems; {others} without a source.")
    return 1 if problems or not compared else 0


if __name__ == "__main__":
    sys.exit(main())
