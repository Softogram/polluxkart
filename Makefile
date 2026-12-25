# One command for every check a pull request must pass.
# The logic is in tools/checks/; see tools/checks/README.md.
#
# Every target describes itself with a "## " comment, and make help prints
# them. A target without one fails the checks, so the list cannot go stale.

PYTHON ?= python3

.DEFAULT_GOAL := help
.PHONY: help up down db-reset admin pincodes images shop logo gen-api ci ci-docs ci-tooling ci-web ci-api ci-e2e ci-heavy doctor pr-check board-check rulesets-check rulesets-apply rulesets-apply-dry-run

help: ## list every target
	@$(PYTHON) tools/checks/make_help.py Makefile

up: ## start the whole shop in containers and print its address
	@$(PYTHON) infra/compose/commands.py up

down: ## stop the shop and keep its data
	@$(PYTHON) infra/compose/commands.py down

db-reset: ## delete the local database, create it again and start the shop
	@$(PYTHON) infra/compose/commands.py db-reset

admin: ## make an admin of somebody with an account in the local shop: make admin EMAIL=priya@example.com
	@$(PYTHON) infra/compose/commands.py admin "$(EMAIL)"

pincodes: ## bring a file of the India Post directory into the local shop: make pincodes FILE=infra/compose/sample-pincodes.csv
	@$(PYTHON) infra/compose/commands.py pincodes "$(FILE)"

images: ## build the images of the API and the website for the servers, named after the commit, and check them
	@$(PYTHON) tools/images/images.py build

shop: ## bring the shop's name and web address from shop.json into the API and the website, after a change there
	@$(PYTHON) tools/shop/shop.py write

logo: ## write every copy of the logo again (browser tab, emails, invoices, Razorpay's window, docs), after a change of its drawing in web/src/components/brand/Logo.tsx
	cd web && WRITE_LOGO=1 pnpm exec vitest run tests/logo-files.test.tsx

gen-api: ## write the API's description and the website's types again, after a change in api/
	cd api && ./mvnw -B -q test -pl app -am -Dtest=ApiDescriptionTest -Dsurefire.failIfNoSpecifiedTests=false -Dapi.description=write
	cd web && pnpm install --frozen-lockfile --prefer-offline && pnpm gen-api

doctor: ## check this machine has the tools the checks need
	@$(PYTHON) tools/checks/doctor.py

ci: ## run every light check on this laptop. The heavy ones run on GitHub: make ci-heavy
	@$(PYTHON) tools/checks/checks.py

ci-docs: ## run only the docs checks (the docs workflow)
	@$(PYTHON) tools/checks/checks.py --group docs

ci-tooling: ## run only the tooling checks (the tooling-tests workflow)
	@$(PYTHON) tools/checks/checks.py --group tooling

ci-web: ## run only the website checks (the web workflow)
	@$(PYTHON) tools/checks/checks.py --group web

ci-heavy: ## run the backend checks and the whole shop in browsers on GitHub, for the pushed commit, and wait for them
	@$(PYTHON) tools/pull_requests/heavy.py

ci-api: ## what the api workflow runs on GitHub: only the backend checks. Heavy, so never on a laptop
	@$(PYTHON) tools/checks/checks.py --group api

ci-e2e: ## what the e2e workflow runs on GitHub: only the whole shop in containers. Heavy, so never on a laptop
	@$(PYTHON) tools/checks/checks.py --group e2e

pr-check: ## check one pull request's ticket, tests and branch before it is merged: make pr-check PR=305
	@$(PYTHON) tools/pull_requests/check.py $(PR)

board-check: ## check the live PolluxKart project board against stage labels
	@$(PYTHON) tools/board/check.py

rulesets-check: ## compare live GitHub branch rules with the files
	@$(PYTHON) tools/rulesets/rulesets.py check

rulesets-apply: ## create or update GitHub branch rules (admin login)
## pass RULESETS='development' to apply only the rulesets named
	@$(PYTHON) tools/rulesets/rulesets.py apply $(RULESETS)

rulesets-apply-dry-run: ## print the planned ruleset writes and change nothing
	@$(PYTHON) tools/rulesets/rulesets.py apply --dry-run $(RULESETS)
