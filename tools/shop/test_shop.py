"""Tests of shop.py, each in a small made-up repository. git is the real one.

    python3 -m unittest discover -s tools/shop

Test plan: docs/design/test/issue-352-name-and-address.md
"""

from __future__ import annotations

import io
import json
import subprocess
import sys
import tempfile
import unittest
from contextlib import redirect_stderr, redirect_stdout
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parent))

import shop  # noqa: E402

PAGE = "web/src/app/about/page.tsx"
EMAIL = "api/notification/src/main/resources/email/hello.txt"
CLASS = "api/order/src/main/java/com/polluxkart/order/Order.java"


class ShopTest(unittest.TestCase):
    def setUp(self) -> None:
        folder = tempfile.TemporaryDirectory()
        self.addCleanup(folder.cleanup)
        self.root = Path(folder.name)
        subprocess.run(["git", "init", "--quiet", str(self.root)], check=True)
        for copy in (shop.WEBSITE, shop.API):
            (self.root / copy).parent.mkdir(parents=True)
        self.set("Voltbay", "https://voltbay.example")
        shop.write(self.root)

    def set(self, name: object, address: object, **more: object) -> None:
        self.file(shop.SETTING, json.dumps({"name": name, "address": address, **more}))

    def file(self, path: str, text: str) -> None:
        file = self.root / path
        file.parent.mkdir(parents=True, exist_ok=True)
        file.write_text(text, encoding="utf-8")

    def found(self, path: str, text: str) -> list[str]:
        """What the check says when this one file is there too."""
        self.file(path, text)
        try:
            return shop.check(self.root)
        finally:
            (self.root / path).unlink()

    def run_main(self, *argv: str) -> tuple[int, str]:
        said = io.StringIO()
        with redirect_stdout(said), redirect_stderr(said):
            code = shop.main(list(argv), self.root)
        return code, said.getvalue()


class TheCopies(ShopTest):
    def test_both_hold_the_name_and_the_address(self) -> None:
        website = (self.root / shop.WEBSITE).read_text(encoding="utf-8")
        api = (self.root / shop.API).read_text(encoding="utf-8")

        self.assertIn("SHOP_NAME = 'Voltbay'", website)
        self.assertIn("SHOP_ADDRESS = 'https://voltbay.example'", website)
        self.assertIn('NAME = "Voltbay"', api)
        self.assertIn('LETTERS = "VO"', api)
        self.assertIn('ADDRESS = "https://voltbay.example"', api)
        self.assertEqual(shop.check(self.root), [])

    def test_a_second_write_changes_nothing(self) -> None:
        self.assertEqual(shop.write(self.root), [])
        self.assertIn("nothing changed", self.run_main("write")[1])

    def test_a_copy_that_is_behind_is_refused_until_make_shop_ran(self) -> None:
        self.set("Sparkhouse", "https://voltbay.example")
        self.assertEqual(
            shop.check(self.root),
            [
                "web/src/lib/shop.ts is not what shop.json says. Run make shop",
                shop.API + " is not what shop.json says. Run make shop",
            ],
        )
        self.assertEqual(shop.write(self.root), [shop.WEBSITE, shop.API])
        self.assertEqual(shop.check(self.root), [])

    def test_a_copy_that_somebody_changed_by_hand_or_deleted_is_refused(self) -> None:
        file = self.root / shop.API
        file.write_text(file.read_text(encoding="utf-8").replace("VO", "XX"), encoding="utf-8")
        (self.root / shop.WEBSITE).unlink()
        self.assertEqual(len(shop.check(self.root)), 2)

    def test_the_second_colour_and_the_letters_of_an_order_number(self) -> None:
        for name, colours, letters in (
            ("PolluxKart", ("Pollux", "Kart"), "PK"),
            ("Voltbay", ("Voltbay", ""), "VO"),
            ("Volt Bay", ("Volt ", "Bay"), "VB"),
            ("Volt & Co", ("Volt & ", "Co"), "VC"),
            ("ACME", ("ACME", ""), "AC"),
            ("voltbay", ("voltbay", ""), "VO"),
            ("OneTwoThree", ("OneTwo", "Three"), "OT"),
            ("9to5", ("9to5", ""), "TO"),
        ):
            with self.subTest(name):
                made = shop.Shop(name, "https://voltbay.example")
                self.assertEqual(made.two_colours, colours)
                self.assertEqual("".join(made.two_colours), name)
                self.assertEqual(made.letters, letters)
                self.assertRegex(made.letters, "^[A-Z]{2}$")


class TheSetting(ShopTest):
    def test_names_that_would_break_an_email_or_the_code_are_refused(self) -> None:
        for name in ("", " Volt", "Volt ", "Volt  Bay", "Volt's", 'Volt"', "Volt<b>", "Volt\\", "Volt\nBcc", "Völt", "$Volt", "V", "42", "V" * 17, None, 7):
            with self.subTest(name):
                self.set(name, "https://voltbay.example")
                self.assertEqual(len(shop.check(self.root)), 1)
                self.assertIn("the name in shop.json must be", shop.check(self.root)[0])

    def test_names_that_fit(self) -> None:
        for name in ("Volt", "Volt Bay", "Volt & Bay", "Volt-Bay", "A&B", "V" * 16):
            with self.subTest(name):
                self.set(name, "https://voltbay.example")
                shop.write(self.root)
                self.assertEqual(shop.check(self.root), [])

    def test_only_an_https_address_with_nothing_after_the_name(self) -> None:
        for address in ("voltbay.example", "http://voltbay.example", "https://voltbay.example/", "https://voltbay", "https://Voltbay.example", "https://voltbay.example\n", None):
            with self.subTest(address):
                self.set("Voltbay", address)
                self.assertIn("the address in shop.json must look like", shop.check(self.root)[0])

    def test_a_file_that_is_missing_broken_or_holds_more(self) -> None:
        self.set("Voltbay", "https://voltbay.example", phone="1")
        self.assertIn("nothing else", shop.check(self.root)[0])
        self.file(shop.SETTING, "{")
        self.assertIn("cannot be read", shop.check(self.root)[0])
        (self.root / shop.SETTING).unlink()
        self.assertIn("cannot be read", shop.check(self.root)[0])
        code, said = self.run_main("write")
        self.assertEqual(code, 1)
        self.assertIn("cannot be read", said)


class WhoeverWritesThemElsewhere(ShopTest):
    def test_the_name_of_today(self) -> None:
        self.assertEqual(
            self.found(PAGE, "export default () => (\n  <h1>About Voltbay</h1>\n)\n"),
            [PAGE + ":2 writes the shop's name. Take SHOP_NAME from @/lib/shop"],
        )
        self.assertEqual(
            self.found(EMAIL, "Subject: Welcome to Voltbay\n"),
            [EMAIL + ":1 writes the shop's name. Take OurShop.NAME, or ${shop} in an email"],
        )
        self.assertEqual(len(self.found(CLASS, 'String s = "Voltbay asks";\n')), 1)

    def test_the_address_of_today_also_of_a_part_of_it(self) -> None:
        self.assertEqual(
            self.found(PAGE, "const a = 'https://voltbay.example/about'\n"),
            [PAGE + ":1 writes the shop's web address. Take SHOP_ADDRESS from @/lib/shop"],
        )
        self.assertEqual(
            self.found(CLASS, '"media.voltbay.example"\n'),
            [CLASS + ":1 writes the shop's web address. Take OurShop.ADDRESS"],
        )

    def test_the_first_name_and_address_for_ever(self) -> None:
        for text in ("PolluxKart", "Pollux Kart", "POLLUXKART", "polluxkart", "Pollux", "<b>Pollux</b><i>Kart</i>", "polluxkart.com", "www.PolluxKart.com"):
            with self.subTest(text):
                self.assertEqual(len(self.found(PAGE, "<p>%s</p>\n" % text)), 1)
                self.assertEqual(len(self.found(EMAIL, text + "\n")), 1)

    def test_names_of_code_may_keep_it(self) -> None:
        for path, text in (
            (CLASS, "package com.polluxkart.order;\nimport com.polluxkart.shared.OurShop;\n"),
            (CLASS, "@ConfigurationProperties(\"polluxkart.site\")\n// POLLUXKART_SITE_PUBLIC_URL, PolluxKartApplication\n"),
            (PAGE, "const KEPT = 'polluxkart.wish-after-sign-in'\n"),
            ("web/package.json", '{ "name": "polluxkart-web" }\n'),
        ):
            with self.subTest(text):
                self.assertEqual(self.found(path, text), [])

    def test_a_longer_word_that_holds_the_name(self) -> None:
        self.assertEqual(self.found(PAGE, "Voltbays, Voltbay-like, myVoltbay\n"), [])

    def test_tests_documents_and_the_rest_of_the_repository_may_write_them(self) -> None:
        for path in (
            "web/src/app/about/page.test.tsx", "web/src/lib/a.test.ts", "web/e2e/a.spec.ts", "web/tests/a.test.ts", "web/src/test/a.ts",
            "api/order/src/test/java/com/polluxkart/order/OrderTest.java", "web/README.md", "docs/a.md", "legacy/a.js", "infra/compose/compose.yml",
        ):
            with self.subTest(path):
                self.assertEqual(self.found(path, "PolluxKart Voltbay polluxkart.com\n"), [])

    def test_every_other_file_of_the_website_and_the_api_counts(self) -> None:
        for path in ("web/next.config.ts", "web/public/manifest.webmanifest", "web/src/styles/globals.css", "web/src/latest.ts", "api/app/src/main/resources/application.yml"):
            with self.subTest(path):
                self.assertEqual(len(self.found(path, "Voltbay\n")), 1)

    def test_a_file_that_git_does_not_take_is_not_read(self) -> None:
        self.file(".gitignore", "node_modules/\n")
        self.assertEqual(self.found("web/node_modules/a.js", "Voltbay\n"), [])

    def test_a_picture_is_passed_over(self) -> None:
        (self.root / "web/public").mkdir(parents=True)
        (self.root / "web/public/a.png").write_bytes(b"\x89PNG\xff Voltbay")
        self.assertEqual(shop.check(self.root), [])

    def test_a_before_a_name_that_begins_with_a_vowel(self) -> None:
        texts = ((PAGE, "`You have a ${SHOP_NAME} account`\n"), (PAGE, "<p>A {SHOP_NAME} account</p>\n"), (EMAIL, "a [(${shop})] account\n"), (EMAIL, "a [[${shop}]] account\n"))
        for path, text in texts:
            with self.subTest(text):
                self.assertEqual(self.found(path, text), [])
        self.set("Orbit", "https://orbit.example")
        shop.write(self.root)
        for path, text in texts:
            with self.subTest(text):
                self.assertEqual(self.found(path, text), ['%s:1 says "a" before the shop\'s name, which begins with a vowel now' % path])
        self.assertEqual(self.found(PAGE, "`your ${SHOP_NAME} account, an ${SHOP_NAME} account`\n"), [])


class TheCommand(ShopTest):
    def test_check_answers_0_or_1_and_says_where_to_read_on(self) -> None:
        self.assertEqual(self.run_main("check"), (0, ""))
        self.file(PAGE, "Voltbay\n")
        code, said = self.run_main("check")
        self.assertEqual(code, 1)
        self.assertIn(PAGE + ":1", said)
        self.assertIn("issue-352-name-and-address.md", said)

    def test_anything_else_shows_how_to_use_it(self) -> None:
        self.assertEqual(self.run_main(), (2, "usage: shop.py write | check\n"))
        self.assertEqual(self.run_main("chek")[0], 2)


if __name__ == "__main__":
    unittest.main()
