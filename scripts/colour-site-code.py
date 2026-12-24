#!/usr/bin/env python3
"""Colours the code blocks of the static site in site/, by writing the colours into the pages.

The site has no JavaScript and no build step, so run this after editing a code block. It removes the colours it wrote
before and writes them again, so running it twice changes nothing. A block marked class="cmd" is a shell command, any
other block is Kotlin. The words of the code never change.

Run from the repository root:  python3 scripts/colour-site-code.py
"""

import re
import sys
from pathlib import Path

SITE = Path("site")
BLOCK = re.compile(r"(<pre(?P<cmd> class=\"cmd\")?[^>]*><code>)(?P<code>.*?)(</code></pre>)", re.DOTALL)
COLOURED = re.compile(r"<span class=\"t-\w\">(.*?)</span>", re.DOTALL)
KEYWORDS = (
    r"package|import|class|interface|fun|val|var|suspend|operator|sealed|object|enum|if|else|when|is|return|private"
    r"|override|null|true|false|data(?= class)|expect(?= fun)|context(?=\()"
)
# The group names are the classes in site.css: comment or "...", string, keyword or annotation, declared name, type.
KOTLIN = re.compile(
    r"&#?\w+;"
    r"|(?P<c>//[^\r\n]*|\.\.\.)"
    r"|(?P<s>\"[^\"\n]*\")"
    rf"|(?P<k>@\w+|\b(?:{KEYWORDS})\b)"
    r"|(?P<f>(?<=fun )(?:`[^`\n]*`|[a-z]\w*))"
    r"|(?P<t>\b[A-Z][A-Za-z0-9]*\b)"
    r"|\w+"
)
SHELL = re.compile(r"(?P<s>\"[^\"\n]*\")|(?P<t>^\S+)|\S+")


def colour(block):
    code = COLOURED.sub(r"\1", block.group("code"))
    if "<" in code:
        raise ValueError(f"unexpected markup in a code block: {code[:60]!r}")
    language = SHELL if block.group("cmd") else KOTLIN
    coloured = language.sub(
        lambda token: f'<span class="t-{token.lastgroup}">{token.group()}</span>' if token.lastgroup else token.group(),
        code,
    )
    return block.group(1) + coloured + block.group(4)


def main():
    changed = 0
    for page in sorted(SITE.rglob("*.html")):
        before = page.read_bytes().decode("utf-8")
        after = BLOCK.sub(colour, before)
        if after != before:
            page.write_bytes(after.encode("utf-8"))
            changed += 1
    print(f"{changed} pages changed.")
    return 0


if __name__ == "__main__":
    sys.exit(main())
