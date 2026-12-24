#!/usr/bin/env python3
"""Checks that the English and the French pages of the static site stay in step.

Each page of site/, except one marked noindex, has the same page in site/fr/, and the reverse. For each pair:
- the same sections: the same ids, in the same order, so a link to a section works in both languages;
- the same links, and the same code blocks, character by character;
- no inline code of the English page is missing from the French one, which may name more;
- <html lang> says the language, and the two pages link to each other (<a hreflang="fr">, <a hreflang="en">);
- both load site/js/language.js, which sends a French browser to the French page, and no other script;
- both give search engines the same three addresses: hreflang "en", "fr", and "x-default", which is the English page. They
  are ignored when only one side gives them.

The French page also says which English text it translates: <meta name="translation-of" content="...">, a fingerprint of
the words, links and code of the English page. A later change to the English page fails the check until the French one
follows. Once it does, record the new fingerprint with --accept: that is a statement that a person makes, not the script.

French typography, outside code: a no-break space before : ; ? ! and inside « », no straight quote or apostrophe, and
nothing that the site's fonts lack: the narrow no-break space, and œ in a heading.

Run from the repository root:  python3 scripts/check-site-languages.py   (exit code 1 lists every difference)
After updating a French page:  python3 scripts/check-site-languages.py --accept idea.html
"""

import hashlib
import importlib
import re
import sys
from collections import Counter
from html.parser import HTMLParser

sys.dont_write_bytecode = True  # the two scripts imported below would leave a __pycache__ in scripts/
site_links = importlib.import_module("check-site-links")
site_text = importlib.import_module("check-site-text")

SITE = site_links.SITE
FRENCH = "fr/"
LANGUAGE_SCRIPT = "js/language.js"
FINGERPRINT = re.compile(r'(<meta name="translation-of" content=")([^"]*)(">)')
FINGERPRINT_LENGTH = 12
HEADING = re.compile(r"h[1-6]")
READ_ATTRIBUTES = ("alt", "aria-label")
READ_META = ("description", "og:title", "og:description", "og:image:alt")
CODE = "\N{OBJECT REPLACEMENT CHARACTER}"  # stands for a piece of code in the text around it
TYPOGRAPHY = (
    ("no no-break space before it", re.compile(r"(?<![\u00a0?!])[:;?!](?!//)")),
    ("no no-break space inside the quotation marks", re.compile(r"«(?!\u00a0)|(?<!\u00a0)»")),
    ("straight quote or apostrophe", re.compile(r"[\"']")),
    ("narrow no-break space, which the fonts lack", re.compile(r"\u202f")),
)
EXCERPT = 30


class PairScan(HTMLParser):
    """Collects what the two versions of a page must have in common, and the text a reader sees."""

    def __init__(self):
        super().__init__(convert_charrefs=True)
        self.language = None
        self.ids = []
        self.links = Counter()
        self.to_other_language = []
        self.alternates = []
        self.scripts = []
        self.blocks = []
        self.inline_code = Counter()
        self.headings = []
        self.texts = []
        self._block = None
        self._inline = None
        self._text = []
        self._heading = False

    def _end_text(self):
        text = "".join(self._text)
        self._text = []
        if text.strip():
            self.texts.append(text)
            if self._heading:
                self.headings.append(text)

    def handle_starttag(self, tag, attrs):
        values = dict(attrs)
        if tag not in site_text.INLINE:
            self._end_text()
        if values.get("id"):
            self.ids.append(values["id"])
        if tag == "html":
            self.language = values.get("lang")
        elif tag == "link" and values.get("rel") == "alternate":
            self.alternates.append((values.get("hreflang"), values.get("href")))
        elif tag == "meta" and (values.get("name") or values.get("property")) in READ_META:
            self.texts.append(values.get("content", ""))
        elif tag == "script":
            self.scripts.append(values.get("src", ""))
        elif tag == "a" and values.get("hreflang") and not site_links.EXTERNAL.match(values.get("href", "")):
            self.to_other_language.append((values["hreflang"], values.get("href", "")))
        elif tag in ("a", "img"):
            self.links[values.get("href") or values.get("src") or ""] += 1
        elif tag == "pre":
            self._block = []
        elif tag == "code" and self._block is None:
            self._inline = []
        self.texts.extend(values[name] for name in READ_ATTRIBUTES if values.get(name))
        if HEADING.fullmatch(tag):
            self._heading = True

    def handle_endtag(self, tag):
        if tag == "pre":
            self.blocks.append("".join(self._block))
            self._block = None
        elif tag == "code" and self._inline is not None:
            self.inline_code["".join(self._inline)] += 1
            self._inline = None
            self._text.append(CODE)
        if tag not in site_text.INLINE:
            self._end_text()
        if HEADING.fullmatch(tag):
            self._heading = False

    def handle_data(self, data):
        if self._block is not None:
            self._block.append(data)
        elif self._inline is not None:
            self._inline.append(data)
        else:
            self._text.append(data)


def read(name):
    return (SITE / name).read_text(encoding="utf-8")


def pair_scan(name):
    result = PairScan()
    result.feed(read(name))
    result.close()
    return result


def fingerprint(english):
    """Of the English words, links and code: a change of markup or style alone does not ask for a new translation."""
    texts = "\n".join(site_text.scan(read(english)).blocks)
    return hashlib.sha256(texts.encode("utf-8")).hexdigest()[:FINGERPRINT_LENGTH]


def shared_links(name, scan):
    """The links of a page with their count. A page of the site is named as in English, whatever the language."""
    result = Counter()
    for link, count in scan.links.items():
        if not site_links.EXTERNAL.match(link):
            target, _, anchor = link.partition("#")
            link = site_links.file_of(name, target).removeprefix(FRENCH) + (f"#{anchor}" if anchor else "")
        result[link] += count
    return result


def missing(kind, wanted, found):
    return [f"{kind} missing: {item}" + (f" ({count} times)" if count > 1 else "") for item, count in (wanted - found).items()]


def pair_problems(english):
    """What differs between an English page and its French version, as (page, problem) pairs."""
    french = FRENCH + english
    names = {"en": english, "fr": french}
    scans = {language: pair_scan(name) for language, name in names.items()}
    problems = []

    alternates = [(language, site_links.address_of(name)) for language, name in names.items()]
    alternates.append(("x-default", site_links.address_of(english)))
    for language, scan in scans.items():
        name = names[language]
        other = "fr" if language == "en" else "en"
        if scan.language != language:
            problems.append((name, f'<html lang> is "{scan.language}", expected "{language}"'))
        if sorted(scan.alternates, key=str) != sorted(alternates):
            problems.append((name, f"hreflang addresses are {scan.alternates}, expected {alternates}"))
        scripts = [site_links.file_of(name, script) if script else "a script in the page" for script in scan.scripts]
        if scripts != [LANGUAGE_SCRIPT]:
            problems.append((name, f"loads {scripts}, expected only site/{LANGUAGE_SCRIPT}"))
        targets = {(hreflang, site_links.file_of(name, href)) for hreflang, href in scan.to_other_language}
        if targets != {(other, names[other])}:
            problems.append((name, f'no link to site/{names[other]} with hreflang="{other}", or another one: {sorted(targets)}'))

    if scans["en"].ids != scans["fr"].ids:
        differing = next(
            (pair for pair in zip(scans["en"].ids, scans["fr"].ids) if pair[0] != pair[1]),
            (f"{len(scans['en'].ids)} ids", f"{len(scans['fr'].ids)} ids"),
        )
        problems.append((french, f"other sections than in English, first {differing[1]} for {differing[0]}"))
    links = {language: shared_links(names[language], scan) for language, scan in scans.items()}
    problems += [(french, line) for line in missing("link", links["en"], links["fr"])]
    problems += [(english, line) for line in missing("link", links["fr"], links["en"])]
    if scans["en"].blocks != scans["fr"].blocks:
        problems.append((french, "a code block is not the one of the English page"))
    problems += [(french, line) for line in missing("inline code", scans["en"].inline_code, scans["fr"].inline_code)]

    recorded = FINGERPRINT.search(read(french))
    if recorded is None:
        problems.append((french, 'no <meta name="translation-of" content="">'))
    elif recorded.group(2) != fingerprint(english):
        problems.append((french, f"site/{english} has changed since it was translated: update the French, then --accept {english}"))

    for text in scans["fr"].texts:
        for rule, wrong in TYPOGRAPHY:
            for found in wrong.finditer(text):
                around = text[max(0, found.start() - EXCERPT) : found.end() + EXCERPT]
                around = re.sub(r"[ \r\n\t]+", " ", around).strip(" ")
                problems.append((french, f'{rule}: "{around}"'))
    problems += [(french, f"œ in a heading, which its font lacks: {text.strip()}") for text in scans["fr"].headings if "œ" in text]
    return problems


def accept(names):
    for name in names:
        french = SITE / FRENCH / name
        if not french.is_file() or not (SITE / name).is_file():
            print(f"site/{name} and site/{FRENCH}{name} must both exist.")
            return 1
        before = french.read_bytes().decode("utf-8")
        after, count = FINGERPRINT.subn(rf"\g<1>{fingerprint(name)}\g<3>", before)
        if count != 1:
            print(f'site/{FRENCH}{name}: expected one <meta name="translation-of" content="">, found {count}')
            return 1
        french.write_bytes(after.encode("utf-8"))
        print(f"site/{FRENCH}{name}: {'now translates' if after != before else 'already translated'} the present site/{name}.")
    return 0


def main():
    if hasattr(sys.stdout, "reconfigure"):
        sys.stdout.reconfigure(encoding="utf-8")
    if sys.argv[1:2] == ["--accept"] and sys.argv[2:]:
        return accept(sys.argv[2:])
    if sys.argv[1:]:
        print("Usage: check-site-languages.py [--accept page.html ...]")
        return 1

    names = site_links.site_pages()
    french = {name.removeprefix(FRENCH) for name in names if name.startswith(FRENCH)}
    english = {name for name in names if not name.startswith(FRENCH)}
    for name in sorted(english - french):
        scan = site_links.PageScan()
        scan.feed(read(name))
        if "noindex" in scan.meta.get("robots", ""):
            english.remove(name)
    problems = [(name, f"no French version, site/{FRENCH}{name}") for name in sorted(english - french)]
    problems += [(FRENCH + name, f"no English version, site/{name}") for name in sorted(french - english)]
    pairs = sorted(english & french)
    for name in pairs:
        problems += pair_problems(name)
    for name, problem in problems:
        print(f"site/{name}: {problem}")
    print(f"{len(pairs)} pages compared in English and French, {len(problems)} problems.")
    return 1 if problems else 0


if __name__ == "__main__":
    sys.exit(main())
