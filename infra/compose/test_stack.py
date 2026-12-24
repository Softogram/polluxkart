"""Starts the whole shop in containers of its own and asks it the way a browser does.

Run it from the repository root, with Docker running:

    python3 -m unittest discover -s infra/compose

The first run takes a few minutes, because it builds the two images. It builds them as make images
does, which checks every layer, and the shop starts from those images: what is tested here is what
would go to a server (#86).
"""

from __future__ import annotations

import base64
import errno
import http.client
import json
import os
import random
import socket
import ssl
import subprocess
import sys
import time
import unittest
import urllib.error
import urllib.request
from pathlib import Path

COMPOSE_FILE = Path(__file__).with_name("compose.yml")
ROOT = Path(__file__).resolve().parents[2]
# Where the real shop is. Only there may search engines list it.
ADDRESS = json.loads((ROOT / "shop.json").read_text())["address"]
WEBSITE = ROOT / "web"
LIMIT = 40


# The system lends ports from 49152 up (on Linux from 32768) to every connection that goes out. A port
# chosen there could be taken by one while the images are built, which happened on 2026-12-21. The ports
# of `make up`, 14000 to 19999 and 28000 to 29999, stay clear too.
CHOICES = range(20000, 28000)


def free_ports(how_many: int) -> list[int]:
    """Free at both addresses that localhost can mean. Programs ask ::1 first, so another program that
    listens there would get what is meant for our shop on 127.0.0.1."""
    ports = [port for port in random.sample(CHOICES, 200) if is_free(port)][:how_many]
    if len(ports) < how_many:
        raise AssertionError("fewer than %d free ports from %s" % (how_many, CHOICES))
    return ports


def is_free(port: int) -> bool:
    for family, host in ((socket.AF_INET, "127.0.0.1"), (socket.AF_INET6, "::1")):
        with socket.socket(family) as probe:
            try:
                probe.bind((host, port))
            except OSError as error:
                # A computer without ::1 cannot give it to anybody else either.
                if error.errno == errno.EADDRINUSE:
                    return False
    return True


def knock(host: str, port: int) -> str:
    """The status of an address that the door itself answers, or what went wrong."""
    try:
        with urllib.request.urlopen("http://%s:%d/internal" % (host, port), timeout=10) as answer:
            return str(answer.status)
    except urllib.error.HTTPError as refused:
        with refused:
            return str(refused.code)
    except (OSError, http.client.HTTPException) as error:
        return repr(error)


class StackTest(unittest.TestCase):
    @classmethod
    def setUpClass(cls) -> None:
        port, https_port, mail_port, db_port, smtp_port, google_port, razorpay_port, razorpay_https_port = (
            free_ports(8)
        )
        cls.shop = "http://localhost:%d" % port
        cls.shop_with_https = "https://localhost:%d" % https_port
        cls.inbox = "http://localhost:%d" % mail_port
        cls.razorpay = "http://localhost:%d" % razorpay_port
        cls.razorpay_with_https = "https://localhost:%d" % razorpay_https_port
        name = "polluxkart-test-%d" % os.getpid()
        cls.images = {"api": name + "-api:latest", "web": name + "-web:latest"}
        cls.environment = {
            **os.environ,
            # Its own name and ports, so it never touches a stack that somebody works with.
            "COMPOSE_PROJECT_NAME": name,
            "POLLUXKART_API_IMAGE": cls.images["api"],
            "POLLUXKART_WEB_IMAGE": cls.images["web"],
            "POLLUXKART_PORT": str(port),
            "POLLUXKART_HTTPS_PORT": str(https_port),
            "POLLUXKART_DB_PORT": str(db_port),
            "POLLUXKART_MAIL_PORT": str(mail_port),
            "POLLUXKART_SMTP_PORT": str(smtp_port),
            "POLLUXKART_GOOGLE_PORT": str(google_port),
            "POLLUXKART_RAZORPAY_PORT": str(razorpay_port),
            "POLLUXKART_RAZORPAY_HTTPS_PORT": str(razorpay_https_port),
            "POLLUXKART_LIMITS_REQUESTS_PER_MINUTE": str(LIMIT),
        }
        # Last, after the containers that use them are gone.
        cls.addClassCleanup(
            subprocess.run, ["docker", "image", "rm", *cls.images.values()],
            stdin=subprocess.DEVNULL, capture_output=True,
        )
        cls.addClassCleanup(cls.compose, "down", "--volumes")
        built = subprocess.run(
            [sys.executable, str(ROOT / "tools" / "images" / "images.py"), "build",
             "--api", cls.images["api"], "--web", cls.images["web"]],
            stdin=subprocess.DEVNULL,
        )
        if built.returncode != 0:
            raise AssertionError("the images did not build, or may not go to a server, see above")
        started = cls.compose("up", "--no-build", "--wait", "--wait-timeout", "180", "--quiet-pull")
        if started.returncode != 0:
            logs = cls.compose("logs", "--tail", "40").stdout
            raise AssertionError("the shop did not start\n%s\n%s" % (started.stderr[-3000:], logs))
        cls.check_the_door(port)

    @classmethod
    def check_the_door(cls, port: int) -> None:
        """Every test would fail with a dead door, and none could say where the connection ends."""
        if knock("localhost", port) == "404":
            return
        inside = "fetch('http://caddy/internal').then((a) => console.log(a.status), console.log)"
        raise AssertionError(
            "nobody answers at the door of the shop, port %d\n127.0.0.1: %s\n::1: %s\ninside Docker: %s\n%s"
            % (
                port,
                knock("127.0.0.1", port),
                knock("[::1]", port),
                cls.compose("exec", "--no-TTY", "web", "node", "-e", inside).stdout.strip(),
                cls.compose("logs", "--tail", "40", "caddy").stdout,
            )
        )

    @classmethod
    def compose(cls, *arguments: str) -> subprocess.CompletedProcess:
        return subprocess.run(
            ["docker", "compose", "--file", str(COMPOSE_FILE), *arguments],
            env=cls.environment,
            stdin=subprocess.DEVNULL,
            capture_output=True,
            text=True,
        )

    def ask(self, path: str, method: str = "GET", headers=None, body=None):
        request = urllib.request.Request(
            self.shop + path, method=method, headers=headers or {}, data=body
        )
        try:
            with urllib.request.urlopen(request, timeout=30) as answer:
                return answer.status, answer.read().decode()
        except urllib.error.HTTPError as refused:
            with refused:
                return refused.code, refused.read().decode()

    def inside(self, service: str, *command: str) -> subprocess.CompletedProcess:
        return self.compose("exec", "--no-TTY", service, *command)

    def sql(self, query: str) -> str:
        return self.inside(
            "db", "psql", "--username", "postgres", "--dbname", "polluxkart", "--tuples-only",
            "--no-align", "--quiet", "--command", query,
        ).stdout.strip()

    def test_a_page_shows_what_the_api_said(self) -> None:
        status, page = self.ask("/")
        self.assertEqual(status, 200)
        # With and without products. When the API gives no answer, the page says neither.
        self.assertRegex(page, "New in the shop|Our first products are coming")

    def test_the_api_answers_at_the_same_address(self) -> None:
        status, answer = self.ask("/api/v1/health")
        self.assertEqual((status, json.loads(answer)), (200, {"status": "UP"}))

    def test_https_here_does_not_change_the_other_programs_of_this_computer(self) -> None:
        # On a server, this header tells browsers to use HTTPS for the whole name, here localhost.
        anybody = ssl._create_unverified_context()
        with urllib.request.urlopen(self.shop_with_https, timeout=30, context=anybody) as answer:
            self.assertEqual(answer.status, 200)
            self.assertIsNone(answer.headers["Strict-Transport-Security"])

    def test_addresses_for_our_own_servers_are_closed(self) -> None:
        secret = self.inside("web", "printenv", "REVALIDATE_SECRET").stdout.strip()
        self.assertGreaterEqual(len(secret), 32)
        headers = {"Authorization": "Bearer " + secret, "Content-Type": "application/json"}
        for path in (
            "/internal/revalidate",
            "/internal",
            "/INTERNAL/revalidate",
            "//internal/revalidate",
            "/%69nternal/revalidate",
            "/about/../internal/revalidate",
            "/about/%2e%2e/internal/revalidate",
        ):
            with self.subTest(path):
                status, _ = self.ask(path, "POST", headers, b'{"tags":["home"]}')
                self.assertEqual(status, 404)

        # The same request from inside works, so the refusals above came from the door and not the secret.
        request = (
            "fetch('http://web:3000/internal/revalidate', {method: 'POST', body: '{\"tags\":[\"home\"]}',"
            " headers: {Authorization: 'Bearer ' + process.env.REVALIDATE_SECRET}})"
            ".then((answer) => console.log(answer.status))"
        )
        self.assertEqual(self.inside("web", "node", "-e", request).stdout.strip(), "204")

    def test_a_browser_gets_pictures_from_the_shop_and_never_runs_what_is_in_them(self) -> None:
        made = self.inside("api", "sh", "-c", "printf '<script>1</script>' > /var/tmp/made-up.jpg")
        self.assertEqual(made.returncode, 0, made.stderr)
        with urllib.request.urlopen(self.shop + "/pictures/made-up.jpg", timeout=30) as answer:
            self.assertEqual(answer.headers["Content-Type"], "image/jpeg")
            self.assertEqual(answer.headers["X-Content-Type-Options"], "nosniff")
            self.assertIn("immutable", answer.headers["Cache-Control"])

        # No list of all pictures, and a picture that comes later is not missing for a year.
        for path in ("/pictures/", "/pictures/unknown.jpg"):
            with self.subTest(path), self.assertRaises(urllib.error.HTTPError) as refused:
                urllib.request.urlopen(self.shop + path, timeout=30)
            with refused.exception as answer:
                self.assertEqual(answer.code, 404)
                self.assertIsNone(answer.headers["Cache-Control"])

    def test_the_detailed_health_checks_stay_inside_the_api(self) -> None:
        request = (
            "fetch(new URL('/actuator/health', 'http://api:8081'))"
            ".then(() => console.log('open'), (error) => console.log(error.cause.code))"
        )
        self.assertEqual(self.inside("web", "node", "-e", request).stdout.strip(), "ECONNREFUSED")

    def test_the_running_api_cannot_change_tables(self) -> None:
        names = self.inside("api", "printenv").stdout
        self.assertIn("POLLUXKART_DATABASE_APP_PASSWORD", names)
        self.assertNotIn("MIGRATOR", names)

    def test_somebody_becomes_an_admin_with_a_command(self) -> None:
        address = "made.up.for.this.test@example.com"

        def make_admin() -> subprocess.CompletedProcess:
            return subprocess.run(
                [sys.executable, str(COMPOSE_FILE.with_name("commands.py")), "admin", address],
                env=self.environment, stdin=subprocess.DEVNULL, capture_output=True, text=True,
            )

        refused = make_admin()
        self.assertNotEqual(refused.returncode, 0)
        self.assertIn("No account has this address.", refused.stderr)

        self.sql("INSERT INTO identity.users (email, created_at) VALUES ('%s', now())" % address)
        done = make_admin()
        self.assertEqual(done.returncode, 0, done.stderr)
        self.assertIn("Done.", done.stdout)
        self.assertEqual(
            self.sql("SELECT role FROM identity.users WHERE email = '%s'" % address), "ADMIN"
        )

    def test_our_programs_are_not_the_administrator_of_their_container(self) -> None:
        for service in ("api", "web", "razorpay"):
            with self.subTest(service):
                self.assertNotIn(self.inside(service, "id", "-u").stdout.strip(), ("", "0"))

    def test_shoppers_can_use_it_in_a_real_browser(self) -> None:
        environment = {
            **self.environment,
            # Safari refuses our cookies without HTTPS.
            "POLLUXKART_SHOP": self.shop_with_https,
            "POLLUXKART_MAIL": self.inbox,
            "POLLUXKART_RAZORPAY": self.razorpay,
            "POLLUXKART_RAZORPAY_HTTPS": self.razorpay_with_https,
        }
        for command in ("install --frozen-lockfile --prefer-offline", "browsers", "e2e"):
            # pnpm takes its own version from the folder that it is started in.
            done = subprocess.run(
                ["pnpm", *command.split()], cwd=WEBSITE, env=environment, stdin=subprocess.DEVNULL
            )
            self.assertEqual(done.returncode, 0, "pnpm %s failed, see above" % command)
        self.check_that_the_website_heard_of_every_change()

    def check_that_the_website_heard_of_every_change(self) -> None:
        """An admin in the browser put a product on sale. The website answers the API only when the address
        and the secret in compose.yml are right, and otherwise shoppers would go on seeing old prices."""
        states = (
            "SELECT DISTINCT status FROM platform.event_publication"
            " WHERE listener_id = 'catalog.tell_website'"
        )
        until = time.monotonic() + 20
        while self.sql(states) != "COMPLETED" and time.monotonic() < until:
            time.sleep(1)
        self.assertEqual(self.sql(states), "COMPLETED", self.compose("logs", "--tail", "20", "api").stdout)

    def test_the_stand_in_for_razorpay_takes_payments_and_tells_the_api(self) -> None:
        key = base64.b64encode(b"rzp_test_StandInOnly000:only-for-the-stand-in-of-razorpay").decode()

        def razorpay(path: str, body=None, method="POST", headers=None):
            request = urllib.request.Request(
                self.razorpay + path, method=method, data=json.dumps(body).encode() if body else None,
                headers={"Content-Type": "application/json", **(headers or {})},
            )
            with urllib.request.urlopen(request, timeout=30) as answer:
                return json.loads(answer.read())

        order = razorpay("/v1/orders", {"amount": 129900, "currency": "INR"}, headers={"Authorization": "Basic " + key})
        payment = razorpay("/_stub/orders/%s/payments" % order["id"], {"outcome": "captured"})["payment"]

        # Each message goes to the API's door for them by itself, signed with the webhook secret that both
        # share in compose.yml, and the API keeps it (#140). A wrong secret would show as 400 here.
        def first_tries():
            events = razorpay("/_stub/events?payment_id=" + payment["id"], method="GET")
            return [event["deliveries"][0] for event in events if event["deliveries"]]

        until = time.monotonic() + 20
        while len(first_tries()) < 3 and time.monotonic() < until:
            time.sleep(0.5)
        tries = first_tries()
        self.assertEqual(len(tries), 3, tries)
        for delivery in tries:
            self.assertIsNone(delivery["error"], delivery)
            self.assertEqual(delivery["status"], 200, delivery)

        # K1 of #140: the order was made at the stand-in alone, so no attempt of the shop is paid by it.
        def outcomes():
            return self.sql(
                "SELECT outcome FROM payment.payment_events WHERE razorpay_payment_id = '%s' ORDER BY received_at"
                % payment["id"]
            ).split()

        until = time.monotonic() + 20
        while outcomes().count("NOT_OURS") < 3 and time.monotonic() < until:
            time.sleep(0.5)
        self.assertEqual(outcomes(), ["NOT_OURS"] * 3)

        # The API will call it by the name that it has inside Docker's network.
        asked = "fetch('http://razorpay:8070/_stub/health').then((answer) => console.log(answer.status))"
        self.assertEqual(self.inside("web", "node", "-e", asked).stdout.strip(), "200")

        # Browsers get its script and window over HTTPS, as they get Razorpay's.
        anybody = ssl._create_unverified_context()
        with urllib.request.urlopen(self.razorpay_with_https + "/v1/checkout.js", timeout=30, context=anybody) as answer:
            self.assertEqual(answer.status, 200)
            self.assertTrue(answer.headers["Content-Type"].startswith("application/javascript"))
            self.assertIsNone(answer.headers["Strict-Transport-Security"])

    def start_another(self, service: str, settings: dict) -> str:
        """A second container of the same image next to the shop, with other settings: as on another server."""
        name = "%s-%s-%d" % (self.environment["COMPOSE_PROJECT_NAME"], service, len(settings) + random.randrange(10**6))
        given = [part for key, value in settings.items() for part in ("--env", "%s=%s" % (key, value))]
        started = self.compose("run", "--detach", "--no-deps", "--name", name, *given, service)
        self.assertEqual(started.returncode, 0, started.stderr)
        self.addCleanup(subprocess.run, ["docker", "rm", "--force", name], stdin=subprocess.DEVNULL, capture_output=True)
        return name

    def health(self, container: str, until_seconds: int = 120) -> str:
        """healthy, unhealthy, or how it ended, once it is no longer starting."""
        until = time.monotonic() + until_seconds
        while True:
            state = subprocess.run(
                ["docker", "inspect", "--format", "{{.State.Status}} {{.State.Health.Status}}", container],
                stdin=subprocess.DEVNULL, capture_output=True, text=True,
            ).stdout.split()
            if state[:1] == ["exited"]:
                return "exited"
            if state[1:] != ["starting"] or time.monotonic() > until:
                return state[1] if len(state) > 1 else "gone"
            time.sleep(1)

    def in_container(self, container: str, script: str) -> str:
        done = subprocess.run(
            ["docker", "exec", container, "node", "--input-type=module", "-e", script],
            stdin=subprocess.DEVNULL, capture_output=True, text=True,
        )
        self.assertEqual(done.returncode, 0, done.stderr)
        return done.stdout.strip()

    def test_no_coupon_code_is_in_the_files_that_the_website_serves(self) -> None:
        # The first version kept its codes in the browser's code (legacy/frontend/src/pages/CartPage.jsx), where anybody
        # could read them. Now only the API knows codes (#162). The search reads every file of the image but its
        # packages, and it must find the field of the checkout, so that it is known to look in the right files.
        search = (
            "import { readdirSync, readFileSync } from 'node:fs';"
            " const files = readdirSync('/web', { recursive: true, withFileTypes: true })"
            "   .filter((entry) => entry.isFile() && !entry.parentPath.includes('node_modules'))"
            "   .map((entry) => entry.parentPath + '/' + entry.name);"
            " const found = {};"
            " for (const word of ['SUMMER50', 'NEW15', 'FREESHIP', 'Coupon code'])"
            "   found[word] = files.filter((file) => readFileSync(file).includes(word)).length;"
            " console.log(JSON.stringify(found))"
        )
        web = self.compose("ps", "--quiet", "web").stdout.strip()
        found = json.loads(self.in_container(web, search))
        self.assertEqual({word: found[word] for word in ("SUMMER50", "NEW15", "FREESHIP")}, {
            "SUMMER50": 0, "NEW15": 0, "FREESHIP": 0,
        })
        self.assertGreater(found["Coupon code"], 0, "the search did not reach the code of the checkout")

    def test_the_same_website_image_starts_with_the_settings_of_staging_and_of_production(self) -> None:
        asked = (
            "const robots = await (await fetch('http://127.0.0.1:3000/robots.txt')).text();"
            " const page = await fetch('http://127.0.0.1:3000/');"
            " console.log(JSON.stringify([robots, page.headers.get('content-security-policy')]))"
        )
        keys = "import { readFileSync } from 'node:fs'; console.log(readFileSync('/tmp/polluxkart-web/preview-props.json', 'utf8'))"
        here = self.compose("ps", "--quiet", "web").stdout.strip()
        seen = {self.in_container(here, keys)}
        for site, media, robots in (
            ("https://staging.shop.test", "https://media.staging.shop.test", "Disallow: /\n"),
            (ADDRESS, "https://media.shop.test", "Sitemap: %s/sitemap.xml" % ADDRESS),
        ):
            with self.subTest(site):
                web = self.start_another("web", {
                    "SITE_PUBLIC_URL": site,
                    "MEDIA_ADDRESS": media,
                    "RAZORPAY_CHECKOUT": "https://checkout.razorpay.com/v1/checkout.js",
                })
                self.assertEqual(self.health(web), "healthy", subprocess.run(["docker", "logs", web], capture_output=True, text=True).stderr)
                answer, policy = json.loads(self.in_container(web, asked))
                self.assertIn(robots, answer)
                self.assertIn("img-src 'self' %s" % media, policy)
                # Razorpay's script joins the page that pays an order, and no other (#138).
                self.assertNotIn("razorpay", policy)
                # Each start makes keys of its own, and the image holds none (web/keys.mjs).
                seen.add(self.in_container(web, keys))
        self.assertEqual(len(seen), 3)

    def test_the_same_api_image_starts_with_the_settings_of_production_and_reads_them_when_it_starts(self) -> None:
        production = {
            "POLLUXKART_SITE_PUBLIC_URL": ADDRESS,
            "POLLUXKART_MEDIA_ADDRESS": "https://media.shop.test",
        }
        api = self.start_another("api", production)
        self.assertEqual(self.health(api), "healthy", subprocess.run(["docker", "logs", api], capture_output=True, text=True).stdout[-3000:])

        # A wrong one stops it at once, named as whoever deploys sets it, so nothing was decided when the
        # image was built.
        wrong = self.start_another("api", {**production, "POLLUXKART_SITE_PUBLIC_URL": "http://shop.test"})
        self.assertEqual(self.health(wrong), "exited")
        said = subprocess.run(["docker", "logs", wrong], stdin=subprocess.DEVNULL, capture_output=True, text=True)
        self.assertIn("POLLUXKART_SITE_PUBLIC_URL must look like https://example.com", said.stdout + said.stderr)

    def test_a_visitor_cannot_claim_another_address(self) -> None:
        # Somebody who could would lock others out, and never be locked out. The API counts per address,
        # but never its own machine, and that is what this computer looks like to it.
        claim = {"X-Forwarded-For": "203.0.113.9"}
        answers = {self.ask("/api/v1/health", headers=claim)[0] for _ in range(LIMIT + 1)}
        self.assertEqual(answers, {200})

        # Past the door the claim is believed, and so it is refused in the end.
        request = (
            "for (let i = 0; i <= %d; i++) { const answer = await fetch('http://api:8080/api/v1/health',"
            " {headers: {'X-Forwarded-For': '203.0.113.9'}}); if (i === %d) console.log(answer.status) }"
        ) % (LIMIT, LIMIT)
        last = self.inside("web", "node", "--input-type=module", "-e", request).stdout.strip()
        self.assertEqual(last, "429")


if __name__ == "__main__":
    unittest.main()
