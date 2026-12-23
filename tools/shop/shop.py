#!/usr/bin/env python3
"""The shop's name and its web address stand in shop.json, and nowhere else.

    shop.py write    what make shop runs: brings both into the API and the website
    shop.py check    a part of make ci: refuses copies that are behind shop.json, and every file that
                     writes the name or the address itself where shoppers or admins would see it

The API and the website are built from their own folders alone, so each holds a copy, and this program
writes both. Nobody changes a copy by hand.

Design: docs/design/low-level/issue-352-name-and-address.md
"""

from __future__ import annotations

import json
import re
import subprocess
import sys
from pathlib import Path

ROOT = Path(__file__).resolve().parents[2]
SETTING = "shop.json"
WEBSITE = "web/src/lib/shop.ts"
API = "api/shared-kernel/src/main/java/com/polluxkart/shared/OurShop.java"

# Letters, digits, and between two words a space, "&" or "-". Anything else needs care in an email's
# sender, in an address or in code, so whoever needs it has to look at those first.
NAME = re.compile(r"[A-Za-z0-9]+(?:(?: & | |-|&)[A-Za-z0-9]+)*")
# As many of the widest letters fit into the preview picture of a link.
LONGEST = 16
# Only a real address: the main name, without www, and with nothing after it. The same as in the
# API's SiteSettings, without the address of a developer's machine.
ADDRESS = re.compile(r"https://[a-z0-9-]+(?:\.[a-z0-9-]+)+")

# The first name and address, for ever. The shop keeps both (owner decision, 2026-12-23), and if the
# setting ever changes, old text must not stay behind. The words with capitals are the name. Names of
# code, such as PolluxKartApplication and POLLUXKART_SITE_PUBLIC_URL, keep it (2026-12-22).
FIRST_NAME = re.compile(r"\b(?:Pollux(?:\s*Kart)?|POLLUX(?:\s*KART)?)\b")
FIRST_ADDRESS = re.compile(r"\bpolluxkart\.com\b", re.I)
# In the website and in emails small letters are the name too, such as in the name of a file to download.
SMALL = re.compile(r"\bpollux\s*kart\b")
# And these are the names of code there.
CODE = re.compile(r"polluxkart\.wish-after-sign-in|polluxkart-web|com\.polluxkart")

TESTS = re.compile(r"^web/(?:e2e|tests|src/test)/|\.test\.tsx?$|^api/[^/]+/src/test/")


class Wrong(Exception):
    """shop.json cannot be used, and the message says why."""


class Shop:
    def __init__(self, name: str, address: str) -> None:
        self.name = name
        self.address = address

    @property
    def two_colours(self) -> tuple[str, str]:
        """The logo writes the second part in the second colour. It begins at the last capital letter: Pollux, Kart."""
        capitals = [at for at, letter in enumerate(self.name) if at > 0 and letter.isupper()]
        # In a name of capitals only, such as ACME, the last one begins nothing.
        if not capitals or self.name[capitals[-1] - 1].isupper():
            return self.name, ""
        return self.name[: capitals[-1]], self.name[capitals[-1] :]

    @property
    def letters(self) -> str:
        """The two letters that order numbers begin with: PK."""
        capitals = [letter for letter in self.name if letter.isupper()]
        letters = capitals if len(capitals) > 1 else [letter for letter in self.name if letter.isalpha()]
        return "".join(letters[:2]).upper()


def read(root: Path) -> Shop:
    try:
        setting = json.loads((root / SETTING).read_text(encoding="utf-8"))
    except (OSError, ValueError) as problem:
        raise Wrong("%s cannot be read: %s" % (SETTING, problem))
    if not isinstance(setting, dict) or set(setting) != {"name", "address"}:
        raise Wrong('%s holds "name" and "address", and nothing else' % SETTING)
    name, address = setting["name"], setting["address"]
    if not isinstance(name, str) or not NAME.fullmatch(name) or len(name) > LONGEST or sum(map(str.isalpha, name)) < 2:
        raise Wrong('the name in %s must be words of letters and digits, with a space, "&" or "-" between them, and at most %d long' % (SETTING, LONGEST))
    if not isinstance(address, str) or not ADDRESS.fullmatch(address):
        raise Wrong("the address in %s must look like https://example.com, with nothing after the name" % SETTING)
    return Shop(name, address)


def copies(shop: Shop) -> dict[str, str]:
    """What each copy must hold, by its path."""
    start, end = shop.two_colours
    website = f"""\
// make shop writes this file from shop.json. Change the name and the address there.

/** What shoppers and admins know the shop by. */
export const SHOP_NAME = '{shop.name}'

/** The name as the logo writes it: the second part, if there is one, has the second colour. */
export const SHOP_NAME_IN_COLOURS: readonly [string, string] = ['{start}', '{end}']

/** Where the real shop is. Every copy of it, such as staging, has another SITE_PUBLIC_URL. */
export const SHOP_ADDRESS = '{shop.address}'
"""
    api = f"""\
package com.polluxkart.shared;

/** {{@code make shop}} writes this file from {{@code shop.json}}. Change the name and the address there. */
public final class OurShop {{

  /** What shoppers and admins know the shop by. */
  public static final String NAME = "{shop.name}";

  /** The name as the logo writes it, up to where its second colour begins. */
  public static final String NAME_START = "{start}";

  /** The rest of the name, in the second colour. Empty when the name has one colour. */
  public static final String NAME_END = "{end}";

  /** What order numbers begin with. */
  public static final String LETTERS = "{shop.letters}";

  /** Where the real shop is. Every copy of it, such as staging, has another public address in its settings. */
  public static final String ADDRESS = "{shop.address}";

  private OurShop() {{}}
}}
"""
    return {WEBSITE: website, API: api}


def write(root: Path) -> list[str]:
    """The paths of the copies that changed."""
    changed = []
    for path, text in copies(read(root)).items():
        file = root / path
        if not file.exists() or file.read_text(encoding="utf-8") != text:
            file.write_text(text, encoding="utf-8")
            changed.append(path)
    return changed


def is_shown(path: str) -> bool:
    """Whether a file can hold something that shoppers or admins see."""
    if path in (WEBSITE, API) or TESTS.search(path) or path.endswith(".md"):
        return False
    return path.startswith("web/") or re.match(r"api/[^/]+/src/main/", path) is not None


def files(root: Path) -> list[str]:
    """Every file that git knows, or would take."""
    listed = subprocess.run(
        ["git", "ls-files", "-z", "--cached", "--others", "--exclude-standard"],
        cwd=root, check=True, capture_output=True, text=True,
    ).stdout
    return sorted({path for path in listed.split("\0") if path and (root / path).is_file()})


def mistakes_in(path: str, text: str, shop: Shop) -> list[str]:
    java = path.startswith("api/")
    address = re.compile(r"\b%s\b" % re.escape(shop.address.removeprefix("https://")), re.I)
    # A whole word: a name such as Spark stands in no longer word.
    name = re.compile(r"(?<![\w-])%s(?![\w-])" % re.escape(shop.name))
    # "a" before the setting reads wrong once the name begins with a vowel.
    before = re.compile(r"\b[Aa] (?:\$\{SHOP_NAME\}|\{SHOP_NAME\}|\[\[\$\{shop\}\]\]|\[\(\$\{shop\}\)\])")
    instead_of_name = "OurShop.NAME, or ${shop} in an email" if java else "SHOP_NAME from @/lib/shop"
    instead_of_address = "OurShop.ADDRESS" if java else "SHOP_ADDRESS from @/lib/shop"
    small = not java or "/resources/email/" in path

    found = []
    for number, line in enumerate(text.splitlines(), start=1):
        at = "%s:%d" % (path, number)
        rest = CODE.sub("", line)
        if address.search(rest) or FIRST_ADDRESS.search(rest):
            found.append("%s writes the shop's web address. Take %s" % (at, instead_of_address))
            rest = FIRST_ADDRESS.sub("", address.sub("", rest))
        if name.search(rest) or FIRST_NAME.search(rest) or (small and SMALL.search(rest)):
            found.append("%s writes the shop's name. Take %s" % (at, instead_of_name))
        if shop.name[0] in "AEIOaeio" and before.search(line):
            found.append('%s says "a" before the shop\'s name, which begins with a vowel now' % at)
    return found


def check(root: Path) -> list[str]:
    try:
        shop = read(root)
    except Wrong as problem:
        return [str(problem)]
    found = []
    for path, text in copies(shop).items():
        file = root / path
        if not file.exists() or file.read_text(encoding="utf-8") != text:
            found.append("%s is not what %s says. Run make shop" % (path, SETTING))
    for path in filter(is_shown, files(root)):
        try:
            text = (root / path).read_text(encoding="utf-8")
        except UnicodeDecodeError:
            continue  # A picture or a font. What it shows, nobody can read here.
        found += mistakes_in(path, text, shop)
    return found


def main(argv: list[str], root: Path = ROOT) -> int:
    if argv == ["write"]:
        try:
            changed = write(root)
        except Wrong as problem:
            print(problem, file=sys.stderr)
            return 1
        print("\n".join("wrote %s" % path for path in changed) or "nothing changed: both copies say what %s says" % SETTING)
        return 0
    if argv == ["check"]:
        found = check(root)
        for line in found:
            print(line)
        if found:
            print("The name and the address stand only in %s: docs/design/low-level/issue-352-name-and-address.md" % SETTING)
        return 1 if found else 0
    print("usage: shop.py write | check", file=sys.stderr)
    return 2


if __name__ == "__main__":
    sys.exit(main(sys.argv[1:]))
