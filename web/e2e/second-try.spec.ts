import { execFile } from 'node:child_process'
import { readFile } from 'node:fs/promises'
import { fileURLToPath } from 'node:url'
import { promisify } from 'node:util'
import type { JSONReport, JSONReportSuite, JSONReportTestResult } from '@playwright/test/reporter'
import { expect, NO_SECOND_TRY, test } from './second-try'
import { RAN } from './tries/stand-in'

const WEB = fileURLToPath(new URL('..', import.meta.url))

/**
 * Only a test during which Chrome dropped a request because the network of this computer changed gets a second
 * try, and every other failure still fails (#370). The tries of e2e/tries/ run with the shop's own settings, in a
 * Playwright of their own, so that the second tries can be counted from outside.
 */
test('only a test that lost a request when the network changed gets a second try', async ({}, testInfo) => {
  test.setTimeout(300_000)
  const tries = await triesOf(testInfo)

  expect(
    Object.fromEntries([...tries].map(([title, results]) => [title, results.map(said)])),
  ).toEqual({
    'a page whose request Chrome dropped when the network changed': ['failed', 'passed'],
    'a page that the network spoils twice': ['failed', 'failed'],
    'a second person whose request Chrome dropped': ['failed', 'passed'],
    'a page whose request the shop refused': ['failed', 'refused'],
    'a page that nobody answers': ['failed', 'refused'],
    // Playwright fails the test that ran the setup, and runs the others of the group only in their second try.
    'a group whose setup lost a request when the network changed › its first test': [
      'failed',
      'passed',
    ],
    'a group whose setup lost a request when the network changed › its second test': [
      'not run',
      'passed',
    ],
    'a group whose setup lost a request that did not matter › its test that passes': ['passed'],
    'a group whose setup lost a request that did not matter › its test that fails for a reason of its own':
      ['failed', 'refused'],
    // Its setup is refused a second try, and the test that ran it shows that.
    'a group whose setup failed for a reason of its own › its first test': ['failed', 'refused'],
    'a group whose setup failed for a reason of its own › its second test': ['not run', 'passed'],
  })
  expect(
    firstError(tries, 'a group whose setup failed for a reason of its own › its first test'),
  ).toMatch(/a setup that passes only sometimes/)
  // The first try's own reason is still there to read.
  expect(firstError(tries, 'a page whose request the shop refused')).toMatch(
    /the server responded with a status of 4\d\d/,
  )
  expect(firstError(tries, 'a page that nobody answers')).toMatch(/net::ERR_CONNECTION_REFUSED/)
  // And a second try says why it runs.
  expect(
    textOf(tries.get('a page whose request Chrome dropped when the network changed')![1]!),
  ).toMatch(
    /A second try, because Chrome dropped https:\/\/localhost:\d+\/api\/v1\/cart when the network/,
  )
})

/** Each try of each test, by the titles of the test and its group. */
async function triesOf(testInfo: { outputPath(name: string): string }) {
  const report = testInfo.outputPath('tries.json')
  const env: NodeJS.ProcessEnv = {
    ...process.env,
    POLLUXKART_TRIES_OUTPUT: testInfo.outputPath('tries'),
    POLLUXKART_TRIES_REPORT: report,
  }
  // A Playwright of its own, not a worker of this one.
  for (const name of Object.keys(env)) if (/^(TEST_|PW_)/.test(name)) delete env[name]
  const ran = await promisify(execFile)(
    'node_modules/.bin/playwright',
    ['test', '--config', 'e2e/tries/playwright.config.ts'],
    { cwd: WEB, env, timeout: 240_000 },
  ).catch((failed: { stdout: string; stderr: string }) => failed)
  const json = await readFile(report, 'utf8').catch(() => {
    throw new Error(`The tries wrote no report:\n${ran.stdout}\n${ran.stderr}`)
  })
  const tries = new Map<string, JSONReportTestResult[]>()
  const walk = (suite: JSONReportSuite, group: string[]) => {
    for (const spec of suite.specs)
      tries.set(
        [...group, spec.title].join(' › '),
        spec.tests.flatMap(({ results }) => results),
      )
    for (const inner of suite.suites ?? []) walk(inner, [...group, inner.title])
  }
  const reported = JSON.parse(json) as JSONReport
  // A mistake in the tries themselves stops their run before any test.
  expect(reported.errors.map(({ message }) => message)).toEqual([])
  for (const file of reported.suites) walk(file, [])
  return tries
}

/** What became of one try: whether it ran its own lines, and whether the rule refused it. */
function said(result: JSONReportTestResult): string {
  const ran = textOf(result).includes(RAN)
  if (result.errors.some(({ message }) => message.includes(NO_SECOND_TRY)))
    return ran ? 'refused, but ran' : 'refused'
  if (result.status === 'skipped') return ran ? 'skipped, but ran' : 'not run'
  return result.status ?? 'unknown'
}

const textOf = (result: JSONReportTestResult) =>
  result.stdout
    .map((entry) => ('text' in entry ? entry.text : Buffer.from(entry.buffer, 'base64').toString()))
    .join('')

const firstError = (tries: Map<string, JSONReportTestResult[]>, title: string) =>
  tries
    .get(title)![0]!
    .errors.map(({ message }) => message)
    .join('\n')
